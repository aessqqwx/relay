package app.relay.school

internal val days = listOf("Пн","Вт","Ср","Чт","Пт","Сб","Вс")
private val names = listOf("пн понедельник понеділок","вт вторник вівторок","ср среда середа",
    "чт четверг четвер","пт пятница п’ятниця п'ятниця","сб суббота субота","вс воскресенье неділя")
private fun day(value: String) = names.indexOfFirst { value.lowercase().trim(' ','.',':') in it.split(' ') }
private val period = Regex("""^(\d{1,2})[.)\s:-]+(.+)$""")
private val time = Regex("""(?<!\d)\d{1,2}:\d{2}(?:\s*[-–]\s*\d{1,2}:\d{2})?""")
internal data class Lesson(val day: Int, val number: Int, val text: String)

internal fun timetable(input: String): List<Lesson> {
    val result = mutableListOf<Lesson>()
    var active = -1
    var columns = emptyMap<Int, Int>()
    var number = 0
    var separator = ';'
    fun add(d: Int, n: Int, text: String) {
        if (d >= 0 && text.isNotBlank() && text != "-" && text != "—" && n in 1..30)
            result += Lesson(d,n,text)
    }
    for (line in input.removePrefix("\uFEFF").lineSequence().map { it.trim(' ','\r') }.filter { it.isNotBlank() }) {
        if (columns.isEmpty()) separator = listOf(';','\t','|',',').firstOrNull { it in line } ?: ';'
        val cells = line.split(separator).map { it.trim().trim('"') }
        val header = cells.indices.associateWith { day(cells[it]) }.filterValues { it >= 0 }
        if (header.size >= 2) { columns = header; number = 0; continue }
        if (columns.isNotEmpty()) {
            number = if (0 !in columns) cells.first().trimEnd('.').toIntOrNull() ?: (number+1) else number+1
            val clock = time.find(cells.take(columns.keys.min()).joinToString(" "))?.value
            for ((i,d) in columns) {
                val subject = cells.getOrNull(i).orEmpty()
                if (subject.isNotBlank() && subject !in listOf("-","—"))
                    add(d,number,listOfNotNull(clock,subject).joinToString(" "))
            }
            continue
        }
        var rest = line.trim()
        val key = rest.takeWhile { it !in " :;|,\t" }
        val d = day(key)
        if (d >= 0) {
            if (active != d) number = 0
            active = d
            rest = rest.drop(key.length).trimStart(' ',':',';',',','|','\t')
        }
        if (rest.isEmpty()) continue
        val row = rest.split(separator).map { it.trim().trim('"') }
        if (row.size >= 2 && row.first().toIntOrNull() != null) {
            number = row.first().toInt()
            add(active,number,row.drop(1).joinToString(" "))
        } else {
            for (item in row) {
                val match = if (time.find(item)?.range?.first == 0) null else period.matchEntire(item)
                number = match?.groupValues?.get(1)?.toInt() ?: (number+1)
                add(active,number,match?.groupValues?.get(2) ?: item)
            }
        }
    }
    return result.sortedWith(compareBy(Lesson::day,Lesson::number))
}

internal fun grades(input: String, scale: Int): List<Int>? {
    if (input.isBlank()) return emptyList()
    return input.trim().split(Regex("[,;\\s]+")).map {
        it.toIntOrNull()?.takeIf { grade -> grade in 1..scale } ?: return null
    }
}

internal data class Mark(val grade: Int, val weight: Int)
internal fun average(marks: List<Mark>): Double? =
    if (marks.isEmpty()) null else marks.sumOf { it.grade * it.weight }.toDouble() / marks.sumOf { it.weight }

internal fun need(marks: List<Mark>, goal: Double, scale: Int, weight: Int): Int? {
    val deficit = goal * marks.sumOf { it.weight } - marks.sumOf { it.grade * it.weight }
    if (marks.isEmpty()) return 1
    if (deficit <= 0.000001) return 0
    if (goal >= scale) return null
    return kotlin.math.ceil(deficit / ((scale - goal) * weight) - 1e-8).toInt()
}
