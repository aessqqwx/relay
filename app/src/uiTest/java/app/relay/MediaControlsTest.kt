package app.relay

import android.content.Intent
import android.media.session.MediaSession
import android.media.session.PlaybackState
import app.relay.practice.*
import kotlinx.coroutines.channels.Channel
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.*
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.util.ReflectionHelpers

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class MediaControlsTest {
    @Test fun manualWaitAndStaleNotificationOnFastRestart() {
        val app = RuntimeEnvironment.getApplication()
        val p = Practice(app)
        val service = Robolectric.buildService(PlayerService::class.java).create()
        // Substitute only the audio worker. The service, intents and notification are real app code.
        fun set(method: String, type: Class<*>, value: Any) {
            Practice::class.java.getDeclaredMethod(method, type).apply { isAccessible = true }.invoke(p, value)
        }
        val command = Channel<Boolean>(1)
        set("setParts",List::class.java,listOf(Fragment("Один"),Fragment("Два")))
        set("setBusy",Boolean::class.javaPrimitiveType!!,true)
        set("setBackground",Boolean::class.javaPrimitiveType!!,true)
        set("setWaiting",Boolean::class.javaPrimitiveType!!,true)
        ReflectionHelpers.setField(p,"commands",command)
        try {
            val host = service.get()
            fun start(id: Int) {
                PlayerService.begin(app,p)
                val intent = shadowOf(app).nextStartedService
                host.onStartCommand(intent,0,id)
            }
            start(1)
            val media = ReflectionHelpers.getField<MediaSession>(host,"media")
            assertTrue(media.isActive)
            assertEquals(PlaybackState.STATE_PAUSED,ReflectionHelpers.getField<PlaybackState>(media,"mPlaybackState").state)
            val note = shadowOf(host).lastForegroundNotification
            assertEquals("Дальше",note.actions.first().title)
            assertEquals("app.relay.OPEN_PLAYER",shadowOf(note.contentIntent).savedIntent.action)
            val action = shadowOf(note.actions.first().actionIntent).savedIntent
            host.onStartCommand(action,0,2)
            assertEquals(false,command.tryReceive().getOrNull())
            PlayerService.finish(p)
            assertFalse(media.isActive)
            start(3)
            host.onStartCommand(Intent(action),0,4)
            assertTrue(command.tryReceive().isFailure)
            val fresh = shadowOf(host).lastForegroundNotification.actions.first().actionIntent
            host.onStartCommand(shadowOf(fresh).savedIntent,0,5)
            assertEquals(false,command.tryReceive().getOrNull())
        } finally {
            PlayerService.finish(p)
            service.destroy()
            command.close()
        }
    }
}
