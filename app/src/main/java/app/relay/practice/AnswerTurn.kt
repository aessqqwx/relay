package app.relay.practice

import kotlinx.coroutines.*
import kotlinx.coroutines.channels.ReceiveChannel
import kotlinx.coroutines.selects.select

// true means replay. The detector owns the mic until it exits its finally block.
internal suspend fun awaitReply(
    actions: ReceiveChannel<Boolean>,
    canListen: Boolean,
    manual: () -> Unit,
    detect: suspend CoroutineScope.() -> Boolean,
): Boolean = coroutineScope {
    if (!canListen) {
        manual()
        return@coroutineScope actions.receive()
    }
    val listening = async(Dispatchers.IO) {
        try {
            detect()
        } catch (cancel: CancellationException) {
            throw cancel
        } catch (_: LinkageError) {
            false
        } catch (_: Exception) {
            false
        }
    }
    select {
        actions.onReceive { replay ->
            listening.cancelAndJoin()
            replay
        }
        listening.onAwait { finished ->
            if (finished) false else {
                manual()
                actions.receive()
            }
        }
    }
}

// A reply belongs to exactly one fragment, including the final one.
internal suspend fun playSequence(
    first: Int,
    last: Int,
    play: suspend (Int) -> Unit,
    awaitReplay: suspend () -> Boolean,
) {
    for (position in first..last) {
        do {
            currentCoroutineContext().ensureActive()
            play(position)
        } while (awaitReplay())
    }
}
