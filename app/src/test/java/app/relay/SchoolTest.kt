package app.relay

import app.relay.practice.*
import app.relay.school.*
import org.junit.Assert.*
import org.junit.Test

class SchoolTest {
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

    @Test fun titleDoesNotIncludeLongSilence() {
        val audio = ShortArray(PRACTICE_RATE * 12) { if (it / PRACTICE_RATE in 1..9) 0 else 6000 }
        val lines = alignRecording(audio,listOf(Fragment("Название",0,10000),Fragment("Первая строка",10000,12000)), "")
        assertTrue(lines.first().end in 1000..1300)
        val marked = alignRecording(audio,emptyList(),"Название\nПервая строка")
        assertEquals(2,marked.size)
        assertTrue(marked.first().end < marked.last().start)
    }

    @Test fun alignmentKeepsOrderWithoutSilence() {
        val lines = alignRecording(ShortArray(160000){1200},emptyList(),"А\nБ\nВ\nГ")
        assertEquals(4,lines.size)
        assertTrue(lines.zipWithNext().all { (a,b) -> a.end <= b.start && a.end > a.start })
    }
}
