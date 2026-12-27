package app.relay

import android.os.Looper
import app.relay.practice.*
import app.relay.ui.*
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.util.UUID

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class PersistenceTest {
    private val app get() = RuntimeEnvironment.getApplication()
    private val prefs get() = app.getSharedPreferences("public",0)

    @Test fun backupRoundTripPreservesLinesAndExcludesPrivateState() {
        val store = Library(app)
        val rows = userLines("Первая\n\nТретья")
        val item = LibraryItem(UUID.randomUUID().toString(),"Пример",null,0,rows.size,1)
        store.save(item, rows)
        prefs.edit().putString("phrases","Ещё раз").putInt("speed",115)
            .putString("draftText","Секрет черновика").apply()
        val look = Appearance(accent=AccentTone.Ice, scale=1.1f, motion=false)
        val copy = backup(app,look)
        assertFalse(copy.decodeToString().contains("Секрет черновика"))
        store.remove(item)
        prefs.edit().clear().apply()
        assertEquals(look, restore(app, copy))
        assertEquals(rows, store.read(store.list().single()))
        assertEquals(115,prefs.getInt("speed",0))
        assertEquals("Ещё раз",prefs.getString("phrases",null))
    }

    @Test fun rejectInvalidSecondDocumentWithoutAddingTheFirst() {
        val root = JSONObject(backup(app, Appearance()).decodeToString())
        root.getJSONArray("texts")
            .put(JSONObject().put("name","Материал").put("text","Строка"))
            .put(JSONObject().put("name","Другой").put("text"," "))
        prefs.edit().putString("phrases","Не менять").apply()
        assertThrows(IllegalArgumentException::class.java) { restore(app, root.toString().toByteArray()) }
        assertEquals("Не менять",prefs.getString("phrases",null))
        assertTrue(Library(app).list().isEmpty())
    }

    @Test fun limitsApplyInBothDirections() {
        assertThrows(BackupLimit::class.java) { readBackup(ByteArray(4_000_001).inputStream()) }
        val row = Fragment("а".repeat(MAX_TEXT + 1))
        val item = LibraryItem(UUID.randomUUID().toString(),"Тест",null,0,1,0)
        Library(app).save(item,listOf(row))
        assertThrows(BackupLimit::class.java) { backup(app,Appearance()) }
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
