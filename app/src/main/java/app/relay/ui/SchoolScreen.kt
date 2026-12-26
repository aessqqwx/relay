package app.relay.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.relay.LocalDocument
import app.relay.school.*
import kotlinx.coroutines.*

@Composable
internal fun Options(values: List<String>, index: Int, select: (Int) -> Unit) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        values.forEachIndexed { i, name ->
            TextButton({ select(i) }, Modifier.weight(1f), contentPadding = PaddingValues(2.dp),
                colors = ButtonDefaults.textButtonColors(containerColor = if (index == i) Accent else Plate,
                    contentColor = if (index == i) Ink else Paper)) {
                Text(name, fontSize = 12.sp)
            }
        }
    }
}

@Composable
internal fun SchoolScreen() {
    val context = LocalContext.current
    val prefs = remember { context.getSharedPreferences("school", 0) }
    var tab by rememberSaveable { mutableIntStateOf(0) }
    Column(Modifier.fillMaxSize().padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Title("Учёба")
        Options(listOf("Правила","Оценки","Расписание"), tab) { tab = it }
        when (tab) {
            0 -> {
                val catalog by produceState<List<List<String>>>(emptyList()) {
                    value = withContext(Dispatchers.IO) {
                        context.assets.open("lessons.txt").bufferedReader().useLines { rows ->
                            rows.map { it.split('|') }.filter { it.size == 5 }.toList()
                        }
                    }
                }
                var quarter by rememberSaveable { mutableIntStateOf(prefs.getInt("quarter",0)) }
                var subject by rememberSaveable { mutableStateOf("") }
                var custom by rememberSaveable { mutableStateOf("") }
                Detail("9 класс   /   Четверть")
                Options(listOf("I","II","III","IV"),quarter) {
                    quarter = it
                    prefs.edit().putInt("quarter",it).apply()
                }
                Detail("Примерный порядок тем. Нажми на предмет, чтобы добавить формулу или правило.")
                var extra by remember { mutableStateOf(prefs.getStringSet("extra", emptySet()).orEmpty()) }
                LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(catalog + extra.sorted().map { listOf(it,"","","","") }, key = { it.first() }) { row ->
                        val key = "note.${row.first()}.$quarter"
                        var note by remember(key) { mutableStateOf(prefs.getString(key,"").orEmpty()) }
                        Surface(onClick = { subject = if (subject == row.first()) "" else row.first() },
                            color = Plate, shape = MaterialTheme.shapes.extraLarge) {
                            Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Row {
                                    Text(row.first(), Modifier.weight(1f), color = Accent, fontWeight = FontWeight.Bold)
                                    Text(if (subject == row.first()) "−" else "+", color = Paper)
                                }
                                if (row[quarter+1].isNotBlank()) Text(row[quarter+1],color = Paper, fontSize = 15.sp)
                                if (subject == row.first()) {
                                    OutlinedTextField(note, {
                                        note = it.take(4000)
                                        prefs.edit().putString(key,note).apply()
                                    }, Modifier.fillMaxWidth(), label = { Text("Мои формулы и правила") })
                                } else if (note.isNotBlank()) Detail(note)
                            }
                        }
                    }
                    item {
                        OutlinedTextField(custom, { custom = it.take(40) }, Modifier.fillMaxWidth(), label = { Text("Свой предмет") })
                        Secondary("Добавить предмет", custom.isNotBlank() && custom.trim() !in extra &&
                            catalog.isNotEmpty() && catalog.none { it.first() == custom.trim() }) {
                            subject = custom.trim()
                            extra = extra + subject
                            prefs.edit().putStringSet("extra",extra).apply()
                            custom = ""
                        }
                    }
                }
            }
            1 -> {
                var scale by remember { mutableIntStateOf(prefs.getInt("scale",5)) }
                var input by remember { mutableStateOf(prefs.getString("grades","").orEmpty()) }
                Options(listOf("5 баллов","12 баллов"), if (scale == 5) 0 else 1) {
                    scale = if (it == 0) 5 else 12
                    prefs.edit().putInt("scale",scale).apply()
                }
                val scores = remember(input,scale) { grades(input,scale) }
                Glass(Modifier.fillMaxWidth()) {
                    Column {
                        Detail("Средний балл   /   ${scores?.size ?: 0} оценок")
                        Title(if (scores.isNullOrEmpty()) "—" else "%.2f".format(scores.average()))
                    }
                }
                OutlinedTextField(input, {
                    input = it.take(1500)
                    prefs.edit().putString("grades",input).apply()
                }, Modifier.fillMaxWidth(), label = { Text("Оценки через пробел или запятую") },maxLines = 5,isError = scores == null)
                if (scores == null) Detail("Допустимы целые числа от 1 до $scale", Coral)
                Secondary("Очистить",input.isNotEmpty()) { input = ""; prefs.edit().remove("grades").apply() }
            }
            else -> {
                val scope = rememberCoroutineScope()
                var saved by remember { mutableStateOf(prefs.getString("week","").orEmpty()) }
                var draft by remember { mutableStateOf(saved) }
                var editing by remember { mutableStateOf(saved.isBlank()) }
                var error by remember { mutableStateOf(false) }
                val picker = rememberLauncherForActivityResult(LocalDocument()) { uri ->
                    if (uri != null) scope.launch {
                        val raw = withContext(Dispatchers.IO) {
                            runCatching {
                                context.contentResolver.openInputStream(uri)!!.bufferedReader().use { reader ->
                                    val buf = CharArray(32001)
                                    var n = 0
                                    while (n < buf.size) {
                                        val count = reader.read(buf,n,buf.size-n)
                                        if (count < 0) break
                                        n += count
                                    }
                                    require(n in 1..32000)
                                    String(buf,0,n)
                                }
                            }.getOrNull()
                        }
                        error = raw == null
                        if (raw != null) draft = raw
                    }
                }
                var rows by remember(draft) { mutableStateOf(emptyList<Lesson>()) }
                LaunchedEffect(draft) {
                    rows = withContext(Dispatchers.Default) { timetable(draft) }
                }
                LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    item {
                        if (editing) {
                            Secondary("Открыть TXT, CSV или TSV") {
                                runCatching { picker.launch(arrayOf("text/*","application/csv","application/vnd.ms-excel")) }.onFailure { error = true }
                            }
                            Detail("Вставь список по дням или таблицу с днями недели в первой строке. Проверь результат перед сохранением.")
                            OutlinedTextField(draft, { draft = it.take(32000); error = false },Modifier.fillMaxWidth(),
                                minLines=3,maxLines=5,placeholder={ Text("Пн\n1. Алгебра\n2. Физика") })
                            if (error || (draft.isNotBlank() && rows.isEmpty())) Detail("Проверь формат и названия дней. Нужен текст UTF-8 до 32 000 знаков.", Coral)
                            Primary("Сохранить · ${rows.size} ур.",rows.isNotEmpty()) {
                                saved = draft
                                prefs.edit().putString("week", saved).apply()
                                editing = false
                            }
                            if (saved.isNotBlank()) Secondary("Отмена") { draft = saved; editing = false }
                        } else Secondary("Изменить расписание") { editing = true }
                    }
                    for ((day, lessons) in rows.groupBy { it.day }) {
                        item { Text(days[day], color = Accent, fontWeight = FontWeight.Bold) }
                        items(lessons) { lesson ->
                            Text("${lesson.number}.   ${lesson.text}", Modifier.padding(vertical = 5.dp))
                            HorizontalDivider(color = Line)
                        }
                    }
                }
            }
        }
    }
}
