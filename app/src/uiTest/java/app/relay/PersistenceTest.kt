package app.relay

import android.os.Looper
import app.relay.practice.*
import app.relay.ui.*
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import org.robolectric.Robolectric
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.io.*
import java.util.concurrent.TimeUnit

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class PersistenceTest {
    private val app get() = RuntimeEnvironment.getApplication()
    private val prefs get() = app.getSharedPreferences("public",0)

    @Test fun exportReadableTextsAndReportDamagedFiles() {
        val context = RuntimeEnvironment.getApplication()
        val dir = File(context.noBackupFilesDir, "library-v1")
        dir.mkdirs()
        fun write(name: String, data: String) {
            DataOutputStream(File(dir, "$name.relay").outputStream()).use {
                it.writeUTF(name); it.writeUTF(""); it.writeInt(0); it.writeInt(1); it.writeInt(0)
                it.writeInt(0); it.writeInt(0); it.writeBoolean(false)
                it.writeInt(data.toByteArray().size); it.write(data.toByteArray())
            }
        }
        write("1", "Добрый день")
        write("2", "Второй текст")
        val writer = StringWriter()
        check(scanLegacyTexts(context) == TextScan(2, 0))
        check(scanLegacyTexts(context, writer) == TextScan(2, 0))
        check(writer.toString() == "1\n\nДобрый день\n\n———\n\n2\n\nВторой текст")
        File(dir,"3.relay").writeText("broken")
        check(scanLegacyTexts(context) == TextScan(2, 1))
        check(dir.list()!!.size == 3)
    }

    @Test fun cancellationAndWriteFailureAllowRetry() {
        val dir = File(app.noBackupFilesDir, "library-v1")
        dir.mkdirs()
        val original = File(dir, "1.relay")
        DataOutputStream(original.outputStream()).use {
            it.writeUTF("Стих"); it.writeUTF(""); it.writeInt(0); it.writeInt(1); it.writeInt(0)
            it.writeInt(0); it.writeInt(0); it.writeBoolean(false)
            val bytes = "Первая строка".toByteArray()
            it.writeInt(bytes.size); it.write(bytes)
        }
        val controller = Robolectric.buildActivity(ComponentActivity::class.java).setup()
        val a = controller.get()
        var export: (() -> Unit)? = null
        a.setContent { export = rememberTextExport(false) }
        fun settle() {
            repeat(10) {
                Thread.sleep(25)
                shadowOf(Looper.getMainLooper()).idleFor(100, TimeUnit.MILLISECONDS)
            }
        }
        fun finish(result: Int, uri: android.net.Uri? = null) {
            val request = shadowOf(a).nextStartedActivityForResult
            check(request.intent.action == android.content.Intent.ACTION_CREATE_DOCUMENT)
            check(request.intent.type == "text/plain")
            a.activityResultRegistry.dispatchResult(request.requestCode, result, android.content.Intent().setData(uri))
            settle()
        }
        settle()
        checkNotNull(export).invoke()
        finish(android.app.Activity.RESULT_CANCELED)
        check(!prefs.getBoolean("textsExported",false))
        check(prefs.getBoolean("textOfferShown",false))
        val uri = android.net.Uri.parse("content://tests/data")
        shadowOf(app.contentResolver).registerOutputStream(uri, object : OutputStream() {
            override fun write(b: Int) { throw IOException() }
        })
        checkNotNull(export).invoke()
        finish(android.app.Activity.RESULT_OK,uri)
        check(!prefs.getBoolean("textsExported",false))
        val out = ByteArrayOutputStream()
        shadowOf(app.contentResolver).registerOutputStream(uri,out)
        checkNotNull(export).invoke()
        finish(android.app.Activity.RESULT_OK,uri)
        check(out.toString("UTF-8") == "Стих\n\nПервая строка")
        check(prefs.getBoolean("textsExported",false))
        check(export == null)
        check(original.exists())
        controller.pause().stop().destroy()
    }

    @Test fun draftRejectsOversizeInputAndStaysClearedAfterReset() {
        prefs.edit().putBoolean("draft",true).apply()
        val p = Practice(app)
        p.editText("Сохрани")
        p.editText("т".repeat(MAX_TEXT + 1))
        assertEquals("Сохрани",p.text)
        assertEquals(R.string.too_long,p.message)
        p.leaveScreen()
        assertEquals("Сохрани",Practice(app).text)
        p.reset()
        assertEquals("", Practice(app).text)
    }

    @Test fun openingWholeDoesNotLoseTextAndEmptyFilesDoNotClearIt() {
        val p = Practice(app)
        p.editText("Сохрани")
        p.openWhole()
        assertTrue(p.parts.isEmpty())
        val file = java.io.File.createTempFile("empty", ".txt", app.cacheDir)
        try {
            p.import(android.net.Uri.fromFile(file),false)
            val deadline = System.nanoTime() + 3_000_000_000L
            while (p.busy && System.nanoTime() < deadline) shadowOf(Looper.getMainLooper()).idle()
            assertFalse(p.busy)
            assertEquals("Сохрани",p.text)
            assertEquals(R.string.empty_text,p.message)
        } finally { file.delete() }
    }
}
