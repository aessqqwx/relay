mod dsp;

use dsp::{Engine, LiveMode, BYTES};
use jni::{
    objects::{JByteBuffer, JMethodID, JObject},
    signature::{Primitive, ReturnType},
    JNIEnv,
};
use std::{
    cell::RefCell,
    panic::{catch_unwind, AssertUnwindSafe},
    sync::atomic::{AtomicI64, Ordering},
    sync::OnceLock,
};

// One engine per audio thread. An opaque generation avoids dereferencing Java-provided pointers.
thread_local! {
    static SLOT: RefCell<Option<(i64, Engine)>> = const { RefCell::new(None) };
}
static NEXT: AtomicI64 = AtomicI64::new(1);
static IS_READ_ONLY: OnceLock<JMethodID> = OnceLock::new();

fn with_engine(handle: i64, run: impl FnOnce(&mut Engine) -> i32) -> i32 {
    catch_unwind(AssertUnwindSafe(|| {
        SLOT.with_borrow_mut(|slot| match slot {
            Some((id, engine)) if *id == handle => run(engine),
            _ => -1,
        })
    }))
    .unwrap_or(-2)
}

#[no_mangle]
pub extern "system" fn Java_app_relay_audio_NativeEngine_create(
    mut env: JNIEnv,
    _: JObject,
    mode: i32,
) -> i64 {
    catch_unwind(move || {
        SLOT.with_borrow_mut(|slot| {
            if slot.is_some() {
                return 0;
            }
            // Resolve once, outside the audio loop. Buffer belongs to the boot
            // class loader and stays loaded for the lifetime of the VM.
            if IS_READ_ONLY.get().is_none() {
                let Ok(method) = env.get_method_id("java/nio/Buffer", "isReadOnly", "()Z") else {
                    return 0;
                };
                let _ = IS_READ_ONLY.set(method);
            }
            let id = NEXT.fetch_add(1, Ordering::Relaxed);
            *slot = Some((
                id,
                if mode == 2 {
                    Engine::recorder()
                } else if let Some(live) = LiveMode::from_id(mode) {
                    Engine::new(live)
                } else {
                    return 0;
                },
            ));
            id
        })
    })
    .unwrap_or(0)
}

#[no_mangle]
pub extern "system" fn Java_app_relay_audio_NativeEngine_process(
    mut env: JNIEnv,
    _: JObject,
    handle: i64,
    input: JByteBuffer,
    output: JByteBuffer,
) -> i32 {
    with_engine(handle, |engine| {
        if env.get_direct_buffer_capacity(&input).ok() != Some(BYTES)
            || env.get_direct_buffer_capacity(&output).ok() != Some(BYTES)
        {
            return -1;
        }
        let (Ok(src), Ok(dst)) = (
            env.get_direct_buffer_address(&input),
            env.get_direct_buffer_address(&output),
        ) else {
            return -1;
        };
        if (src as usize).abs_diff(dst as usize) < BYTES {
            return -1;
        }
        let Some(method) = IS_READ_ONLY.get() else {
            return -2;
        };
        // SAFETY: the JNI signature enforces ByteBuffer, a subclass of Buffer.
        // The cached method takes no arguments and returns a primitive boolean.
        let read_only = unsafe {
            env.call_method_unchecked(
                &output,
                *method,
                ReturnType::Primitive(Primitive::Boolean),
                &[],
            )
        };
        match read_only.and_then(|value| value.z()) {
            Ok(false) => {}
            Ok(true) => return -1,
            Err(_) => return -2,
        }
        // SAFETY: Kotlin owns these disjoint direct buffers exclusively on this
        // thread. The destination permits writes. JNI references keep both
        // allocations live until return. No slice escapes the call.
        unsafe {
            engine.process(
                std::slice::from_raw_parts(src, BYTES),
                std::slice::from_raw_parts_mut(dst, BYTES),
            )
        }
    })
}

#[no_mangle]
pub extern "system" fn Java_app_relay_audio_NativeEngine_voice(
    _: JNIEnv,
    _: JObject,
    handle: i64,
) -> i32 {
    with_engine(handle, |engine| (engine.speech * 1000.0).round() as i32)
}

#[no_mangle]
pub extern "system" fn Java_app_relay_audio_NativeEngine_prepareReset(_: JNIEnv, _: JObject) {
    let _ = catch_unwind(dsp::prepare_reset);
}

#[no_mangle]
pub extern "system" fn Java_app_relay_audio_NativeEngine_tune(
    _: JNIEnv,
    _: JObject,
    handle: i64,
    threshold: i32,
    reduction: i32,
) -> i32 {
    with_engine(handle, |engine| engine.tune(threshold, reduction))
}

#[no_mangle]
pub extern "system" fn Java_app_relay_audio_NativeEngine_reset(
    _: JNIEnv,
    _: JObject,
    handle: i64,
    mode: i32,
) -> i32 {
    let Some(mode) = LiveMode::from_id(mode) else {
        return -1;
    };
    with_engine(handle, |engine| {
        engine.reset(mode);
        0
    })
}

#[no_mangle]
pub extern "system" fn Java_app_relay_audio_NativeEngine_destroy(
    _: JNIEnv,
    _: JObject,
    handle: i64,
) {
    let _ = catch_unwind(|| {
        SLOT.with_borrow_mut(|slot| {
            if slot.as_ref().is_some_and(|(id, _)| *id == handle) {
                *slot = None;
            }
        })
    });
}
