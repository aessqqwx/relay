package app.relay.audio;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;

/** Exercise the actual JNI exports on the host with the same direct-buffer contract as Kotlin. */
class NativeEngine {
    native long create(int mode);
    native int process(long id, ByteBuffer input, ByteBuffer output);
    native int reset(long id, int mode);
    native void prepareReset();
    native int tune(long id, int db, int reduction);
    native int voice(long id);
    native void destroy(long id);

    static void require(boolean valid) {
        if (!valid) throw new AssertionError("JNI contract failed");
    }

    public static void main(String[] args) throws Exception {
        System.loadLibrary("relay_engine");
        var api = new NativeEngine();
        require(api.create(-1) == 0 && api.create(4) == 0);
        long handle = api.create(0);
        require(handle != 0 && api.create(1) == 0);
        var input = ByteBuffer.allocateDirect(960).order(ByteOrder.LITTLE_ENDIAN);
        var output = ByteBuffer.allocateDirect(960).order(ByteOrder.LITTLE_ENDIAN);
        var storage = ByteBuffer.allocateDirect(962);
        require(api.process(handle, input, input) == -1);
        require(api.process(handle, storage.slice(0, 960), storage.slice(2, 960)) == -1);
        require(api.process(handle, null, output) == -1);
        require(api.process(handle, input, null) == -1);
        require(api.process(handle, ByteBuffer.allocate(960), output) == -1);
        require(api.process(handle, input, output.asReadOnlyBuffer()) == -1);
        require(api.process(handle, input, ByteBuffer.allocateDirect(958)) == -1);
        require(api.process(handle, input.asReadOnlyBuffer(), output) == 0);
        require(api.reset(handle, -1) == -1 && api.reset(handle, 2) == -1 && api.reset(handle, 4) == -1);
        var foreign = new java.util.concurrent.FutureTask<>(() -> api.process(handle, input, output));
        new Thread(foreign).start();
        require(foreign.get() == -1);
        input.putShort(0, (short) 16000);
        require(api.process(handle, input, output) == 16000 && output.getShort(0) == 16000);
        for (int mode : new int[]{3, 0, 1, 3, 1, 0}) {
            api.prepareReset();
            require(api.reset(handle, mode) == 0);
            require(api.tune(handle,-18,0)==0 && api.tune(handle,-42,0)==-1 && api.tune(handle,-18,13)==-1);
            require(api.tune(handle,-20,6)==0);
            require(api.process(handle, input, output) == 16000);
            require(api.voice(handle) >= 0 && api.voice(handle) <= 1000);
        }
        api.destroy(handle);
        api.destroy(handle);
        require(api.process(handle, input, output) == -1);
        long fresh = api.create(1);
        require(fresh != 0 && fresh != handle);
        require(api.voice(handle) == -1 && api.voice(fresh) == 0);
        api.destroy(fresh);
        long whisper = api.create(3);
        require(whisper != 0);
        for (int i = 0; i < 480; ++i) {
            input.putShort(2 * i, (short) Math.round(500 * Math.sin(i * 2 * Math.PI / 48)));
        }
        for (int i = 0; i < 50; ++i) require(api.process(whisper, input, output) == 500);
        int peak = 0;
        for (int i = 0; i < 960; i += 2) peak = Math.max(peak, Math.abs(output.getShort(i)));
        require(peak > 900 && peak < 1200 && api.voice(whisper) == 0);
        api.destroy(whisper);
        long recorder = api.create(2);
        require(recorder != 0);
        for (int i = 0; i < 960; i += 2) input.putShort(i, (short) 4000);
        require(api.process(recorder, input, output) == 4000);
        require(api.process(recorder, input, output) == 4000);
        require(Math.abs(output.getShort(318) - 4000) < 5 && output.getShort(320) == 0);
        api.destroy(recorder);
        System.out.println("JNI smoke test passed");
    }
}
