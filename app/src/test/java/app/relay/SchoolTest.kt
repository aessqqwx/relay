package app.relay

import app.relay.practice.*
import app.relay.school.*
import org.junit.Assert.*
import org.junit.Test

class SchoolTest {
    @Test fun weightedScores() {
        val scores = listOf(Mark(4,1),Mark(5,3))
        assertEquals(4.75,average(scores)!!,0.0001)
        assertEquals(1,need(scores,4.8,5,1))
        assertNull(need(scores,5.0,5,1))
        assertEquals(0,need(scores,4.5,5,1))
    }

    @Test fun gradeBoundaries() {
        assertEquals(4.5, grades("4, 5;4 5",5)!!.average(),0.001)
        assertNull(grades("6",5))
        assertEquals(listOf(6,12),grades("6;12",12))
        assertNull(grades("0",12))
    }

    @Test fun tableKeepsEmptyPeriodsAndTime() {
        val rows = timetable("№;Время;Пн;Вт\n1;08:30;Физика;\n2;09:20;Алгебра;История")
        assertEquals(3, rows.size)
        assertEquals(Lesson(1,2,"09:20 История"), rows.last())
    }

    @Test fun listsAndRows() {
        val rows = timetable("Понедельник:\n1. Физика\n2. Русский язык\nВт;1;Геометрия")
        assertEquals(listOf("Физика","Русский язык","Геометрия"), rows.map { it.text })
        assertTrue(timetable("чужой документ").isEmpty())
    }

    @Test fun manualLinesAndBoundaries() {
        val lines = userLines("Название\n\nСтрока. Ещё фраза!\nФинал", 13000)
        assertEquals(3,lines.size)
        assertTrue(lines[1].newStanza)
        assertEquals(13000,lines.last().end)
        val edited = trimLine(lines,1,1000,11000,13000)
        assertEquals(1000,edited.first().end)
        assertEquals(11000,edited.last().start)
        assertTrue(edited.zipWithNext().all { (a,b) -> a.end == b.start })
        assertTrue(runCatching { userLines("a\nb",150) }.isFailure)
    }
}
