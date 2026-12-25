import app.relay.audio.NativeEngine;
import app.relay.practice.Answer;
import app.relay.practice.SpeechGate;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;

/** Host regression using the same Kotlin gate and JNI calls as a practice session. */
class CheckSpeech {
    private static final NativeEngine engine = NativeEngine.INSTANCE;

    public static void main(String[] args) throws Exception {
        byte[] raw = System.in.readAllBytes();
        short[] original = new short[raw.length / 2];
        if (original.length < 48_000) throw new IllegalArgumentException("Expected 48 kHz mono PCM16 LE");
        ByteBuffer.wrap(raw).order(ByteOrder.LITTLE_ENDIAN).asShortBuffer().get(original);
        run("Near voice", original, true, false);
        run("Near voice and background", original, true, true);
        run("Background alone", original, false, true);
    }

    private static void run(String name, short[] original, boolean near, boolean background) {
        long handle = engine.create(1);
        if (handle == 0) throw new AssertionError("Engine initialization");
        try {
            var gate = new SpeechGate();
            var input = ByteBuffer.allocateDirect(960).order(ByteOrder.LITTLE_ENDIAN);
            var output = ByteBuffer.allocateDirect(960);
            var samples = new short[480];
            for (int i = 0; i <= 1500; i++) {
                for (int j = 0; j < samples.length; j++) {
                    int offset = i * samples.length + j;
                    int speech = near && offset < original.length ? original[offset] : 0;
                    if (background) {
                        // Two quieter, time-shifted copies of the speech sample.
                        speech += (original[(offset + 148001) % original.length]
                                 + original[(offset + 215113) % original.length]) / 10;
                    }
                    samples[j] = (short) Math.max(-32768, Math.min(32767, speech));
                    input.putShort(j * 2, samples[j]);
                }
                if (engine.process(handle, input, output) < 0) throw new AssertionError("DSP");
                var answer = gate.observe(samples, i * 10L, engine.voice(handle));
                if (answer != Answer.Done && answer != Answer.Manual) continue;
                System.out.printf("%s: %s at %d ms%n", name, answer, i * 10);
                if (answer != (near ? Answer.Done : Answer.Manual)) throw new AssertionError(name);
                return;
            }
            throw new AssertionError("No decision for " + name);
        } finally {
            engine.destroy(handle);
        }
    }
}
