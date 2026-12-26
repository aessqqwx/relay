package app.relay.audio

import java.nio.ByteBuffer

internal object NativeEngine {
    init { System.loadLibrary("relay_engine") }
    external fun create(mode: Int): Long
    external fun process(handle: Long, input: ByteBuffer, output: ByteBuffer): Int
    external fun voice(handle: Long): Int
    external fun prepareReset()
    external fun tune(handle:Long, threshold:Int, reduction:Int):Int
    external fun reset(handle: Long, mode: Int): Int
    external fun destroy(handle: Long)
}
