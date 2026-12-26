use nnnoiseless::{DenoiseState, RnnModel};
use std::sync::{Mutex, OnceLock};

pub const SAMPLES: usize = DenoiseState::FRAME_SIZE;
pub const BYTES: usize = SAMPLES * 2;
const LIMIT: f32 = 23197.0;
const THRESHOLD: f32 = 4125.0;
static MODEL: OnceLock<RnnModel> = OnceLock::new();
// Relay owns one live stream. The control thread can donate a fresh filter before
// publishing a mode change. Only empty states ever enter this slot.
static SPARE: Mutex<Option<Box<DenoiseState<'static>>>> = Mutex::new(None);

fn fresh_filter() -> Box<DenoiseState<'static>> {
    DenoiseState::with_model(MODEL.get_or_init(RnnModel::default))
}

pub fn prepare_reset() {
    if let Ok(mut spare) = SPARE.try_lock() {
        spare.get_or_insert_with(fresh_filter);
    }
}

// 31-tap Hamming low-pass before 48 kHz -> 16 kHz decimation.
// Retain history across 10 ms boundaries instead of padding each frame.
#[derive(Default)]
struct Recorder {
    history: [i16; 30],
}

impl Recorder {
    fn convert(&mut self, pcm: &mut [u8]) {
        const FIR: [i32; 31] = [
            9, -43, -96, -100, 21, 262, 451, 310, -297, -1105, -1434, -551, 1786, 4978, 7761, 8865,
            7761, 4978, 1786, -551, -1434, -1105, -297, 310, 451, 262, 21, -100, -96, -43, 9,
        ];
        let mut frame = [0i16; SAMPLES + 30];
        frame[..30].copy_from_slice(&self.history);
        for (sample, bytes) in frame[30..].iter_mut().zip(pcm.chunks_exact(2)) {
            *sample = i16::from_le_bytes([bytes[0], bytes[1]]);
        }
        self.history.copy_from_slice(&frame[SAMPLES..]);
        for (bytes, window) in pcm.chunks_exact_mut(2).zip(frame.windows(31).step_by(3)) {
            let sum: i32 = window.iter().zip(FIR).map(|(&x, c)| i32::from(x) * c).sum();
            let y = (sum >> 15).clamp(-23197, 23197) as i16;
            bytes.copy_from_slice(&y.to_le_bytes());
        }
        pcm[BYTES / 3..].fill(0);
    }
}

#[test]
fn recorder_filters_aliases_and_keeps_history() {
    let mut resampler = Recorder::default();
    let mut pcm = [0u8; BYTES];
    for i in 0..3 {
        for (j, bytes) in pcm.chunks_exact_mut(2).enumerate() {
            let x: i16 = if i == 2 && j % 2 == 0 { -4000 } else { 4000 };
            bytes.copy_from_slice(&x.to_le_bytes());
        }
        resampler.convert(&mut pcm);
        let sample = |n: usize| i16::from_le_bytes([pcm[n * 2], pcm[n * 2 + 1]]);
        if i == 1 {
            assert!((sample(0) - 4000).abs() < 5);
        }
        if i == 2 {
            assert!(sample(159).abs() < 20);
        }
        assert_eq!(sample(160), 0);
    }
}

pub struct Engine {
    recorder: Option<Recorder>,
    denoiser: Box<DenoiseState<'static>>,
    class: bool,
    previous: f32,
    high_pass: f32,
    envelope: f32,
    fade_in: bool,
    pub speech: f32,
}

impl Engine {
    pub fn new(class: bool) -> Self {
        // easyfft builds its transform plans and scratch buffers lazily, per
        // thread. Run silence on the owning audio thread before Android capture
        // starts, even if the user will enable the classroom filter later.
        let mut denoiser = fresh_filter();
        denoiser.process_frame(&mut [0.0; SAMPLES], &[0.0; SAMPLES]);
        Self::with_filter(class, denoiser)
    }

    pub fn recorder() -> Self {
        let mut engine = Self::new(false);
        engine.recorder = Some(Recorder::default());
        engine
    }

    pub fn reset(&mut self, class: bool) {
        let filter = SPARE
            .try_lock()
            .ok()
            .and_then(|mut slot| slot.take())
            .unwrap_or_else(fresh_filter);
        *self = Self::with_filter(class, filter);
    }

    fn with_filter(class: bool, denoiser: Box<DenoiseState<'static>>) -> Self {
        Self {
            recorder: None,
            denoiser,
            class,
            previous: 0.0,
            high_pass: 0.0,
            envelope: 0.0,
            fade_in: true,
            speech: 0.0,
        }
    }

    pub fn process(&mut self, input: &[u8], output: &mut [u8]) -> i32 {
        let mut peak = 0;
        let mut frame = [0f32; SAMPLES];
        for (sample, bytes) in frame.iter_mut().zip(input.chunks_exact(2)) {
            let value = i16::from_le_bytes([bytes[0], bytes[1]]);
            peak = peak.max(i32::from(value).abs());
            let x = f32::from(value);
            if self.class {
                // DC blocker, fc = 90 Hz at 48 kHz.
                self.high_pass = 0.98829 * (self.high_pass + x - self.previous);
                self.previous = x;
                *sample = self.high_pass;
            } else {
                *sample = x;
            }
        }

        let mut cleaned = [0f32; SAMPLES];
        if self.class {
            self.speech = self.denoiser.process_frame(&mut cleaned, &frame);
        }
        let source = if self.class { cleaned } else { frame };
        for (i, (value, bytes)) in source.iter().zip(output.chunks_exact_mut(2)).enumerate() {
            let mut y = *value;
            if self.class {
                // Envelope attack 10 ms, release 150 ms. Above threshold use a 2:1 ratio.
                let rate = if y.abs() > self.envelope {
                    0.002081
                } else {
                    0.00013888
                };
                self.envelope += rate * (y.abs() - self.envelope);
                if self.envelope > THRESHOLD {
                    y *= (THRESHOLD / self.envelope).sqrt();
                }
            }
            if self.fade_in {
                y *= (i + 1) as f32 / SAMPLES as f32;
            }
            let sample = y.clamp(-LIMIT, LIMIT).round() as i16;
            bytes.copy_from_slice(&sample.to_le_bytes());
        }
        if let Some(recorder) = &mut self.recorder {
            recorder.convert(output);
        }
        self.fade_in = false;
        peak
    }
}

#[cfg(test)]
mod tests {
    use super::*;
    use std::alloc::{GlobalAlloc, Layout, System};
    use std::cell::Cell;

    // Measure just this test thread. Other tests may create engines in parallel.
    thread_local! {
        static ALLOCS: Cell<usize> = const { Cell::new(0) };
    }

    #[global_allocator]
    static ALLOCATOR: CountAllocations = CountAllocations;
    struct CountAllocations;

    // SAFETY: all allocations and deallocations use the original System layout
    // and pointer. The thread-local counter is a const cell; it never allocates.
    unsafe impl GlobalAlloc for CountAllocations {
        unsafe fn alloc(&self, layout: Layout) -> *mut u8 {
            let _ = ALLOCS.try_with(|count| count.set(count.get().wrapping_add(1)));
            unsafe { System.alloc(layout) }
        }

        unsafe fn dealloc(&self, ptr: *mut u8, layout: Layout) {
            unsafe { System.dealloc(ptr, layout) }
        }
    }

    #[test]
    fn no_heap_allocations_from_first_audio_block() {
        for class in [true, false] {
            let mut engine = Engine::new(class);
            let mut out = [0; BYTES];
            let input = std::array::from_fn::<_, BYTES, _>(|i| i.wrapping_mul(37) as u8);
            ALLOCS.set(0);
            for _ in 0..16 {
                std::hint::black_box(engine.process(&input, &mut out));
            }
            assert_eq!(ALLOCS.get(), 0, "class = {class}");
        }
    }

    #[test]
    fn prepared_switch_never_replays_previous_voice() {
        let mut engine = Engine::new(true);
        let mut out = [0; BYTES];
        for _ in 0..8 {
            engine.process(&[0x35; BYTES], &mut out);
        }
        for class in [false, true, true] {
            prepare_reset();
            ALLOCS.set(0);
            engine.reset(class);
            engine.process(&[0; BYTES], &mut out);
            assert_eq!(ALLOCS.get(), 0);
            assert_eq!(out, [0; BYTES]);
            assert_eq!(engine.speech, 0.0);
        }
    }

    #[test]
    fn silence_and_boundary() {
        let mut out = [1; BYTES];
        let mut engine = Engine::new(false);
        assert_eq!(engine.process(&[0; BYTES], &mut out), 0);
        assert_eq!(out, [0; BYTES]);
        for _ in 0..3 {
            engine.process(&[9; BYTES], &mut out);
            assert_eq!(out, [9; BYTES]);
        }
    }

    #[test]
    fn peak_handles_minimum_and_output_is_bounded() {
        for class in [false, true] {
            let mut engine = Engine::new(class);
            let mut out = [0; BYTES];
            let clipped = [0, 128, 255, 127].repeat(SAMPLES / 2);
            for _ in 0..8 {
                assert_eq!(engine.process(&clipped, &mut out), 32768);
                assert!(out
                    .chunks_exact(2)
                    .all(|s| i16::from_le_bytes([s[0], s[1]]).unsigned_abs() <= LIMIT as u16));
            }
            let mut reset = Engine::new(class);
            reset.process(&[0; BYTES], &mut out);
            assert_eq!(out, [0; BYTES]);
        }
    }
}
