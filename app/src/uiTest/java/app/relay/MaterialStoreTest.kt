package app.relay

import app.relay.practice.*
import java.io.File
import java.util.UUID
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk=[34])
class MaterialStoreTest {
    @Test fun restartRenameHiddenFileUndoAndPurge() {
        val root = File(RuntimeEnvironment.getApplication().noBackupFilesDir,"test-materials")
        val store = MaterialStore(root)
        val info = MaterialInfo(UUID.randomUUID().toString(),"Звук",200,2,1,160,true)
        val pcm = ShortArray(3200) { (it * 1531).toShort() }
        val doc = Material(info,listOf(Fragment("А",0,110,pause=5),Fragment("Б",110,200,pause=MATCH_LENGTH)))
        store.write(doc,pcm)
        val again = MaterialStore(root)
        assertEquals(doc,again.read(info.id))
        assertArrayEquals(pcm,again.audio(info))
        again.rename(info.id,"Новое имя")
        assertEquals("Новое имя",again.list().single().title)
        again.hide(info.id)
        assertTrue(again.list().isEmpty())
        again.restore(info.id)
        assertEquals(doc.parts,again.read(info.id).parts)
        again.hide(info.id)
        again.purge(info.id)
        assertTrue(root.listFiles()!!.isEmpty())
    }

    @Test fun catalogExceedsThreeFilesAndAcceptsLongUnicode() {
        val store = MaterialStore(File(RuntimeEnvironment.getApplication().noBackupFilesDir,"test-many"))
        val text = "ё".repeat(50000)
        repeat(5) {
            val info = MaterialInfo(UUID.randomUUID().toString(),"Текст $it",0,1,0,0,false)
            store.write(Material(info,listOf(Fragment(text))))
            assertEquals(text,store.read(info.id).parts.single().text)
        }
        assertEquals(5,store.list().size)
    }
}
