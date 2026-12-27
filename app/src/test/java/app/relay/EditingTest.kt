package app.relay

import app.relay.practice.*
import org.junit.Assert.*
import org.junit.Test

class EditingTest {
    private val source = Revision(listOf(Fragment("",0,127000)),0,43000)

    @Test fun splitKeepsBothEndsAndRejoinsWithoutMovingTheCursor() {
        val split = source.split()
        assertEquals(43000,split.lines[0].end)
        assertEquals(43000,split.lines[1].start)
        assertEquals(source,split.copy(index=0).join())
        assertThrows(IllegalArgumentException::class.java) { source.copy(cursor=0).split() }
        assertThrows(IllegalArgumentException::class.java) { source.copy(cursor=127000).split() }
    }

    @Test fun boundaryIsClampedAndOneUndoRestoresTheWholeDrag() {
        val cut = source.split()
        val h = History()
        h.save(source)
        h.save(cut)
        val moved = cut.boundary(0,false,200000)
        assertEquals(126999,moved.lines.first().end)
        assertEquals(126999,moved.lines.last().start)
        assertEquals(cut,h.undo(moved))
        assertEquals(source,h.undo(cut))
        assertEquals(cut,h.redo(source))
        h.save(cut)
        assertFalse(h.canRedo)
        assertEquals(43000,cut.remove().lines.single().end)
    }

    @Test fun pausesDoNotChangePlayerPreferences() {
        val line = Fragment("",1300,3850)
        assertEquals(5000,line.delayMs(5,0))
        assertEquals(0,line.copy(pause=WAIT_FOR_NEXT).delayMs(5,0))
        assertEquals(2550,line.copy(pause=MATCH_LENGTH).delayMs(5,0))
        assertEquals(2700,Fragment("Привет",pause=MATCH_LENGTH).delayMs(5,2700))
        assertEquals(12000,line.copy(pause=12).delayMs(5,0))
    }

    @Test fun onlyMediaExtensionsAreRemoved() {
        assertEquals("part.07",displayTitle("part.07.MP3"))
        assertEquals("поле.музыка",displayTitle("поле.музыка"))
        assertEquals("Голос 1",displayTitle("Голос\n1.wav"))
    }
}
