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
                val catalog by produceState<List<List<String>>>(emptyList()) {
                    value = withContext(Dispatchers.IO) {
                        context.assets.open("lessons.txt").bufferedReader().useLines { rows ->
                            rows.map { it.split('|') }.filter { it.size == 5 }.toList()
                        }
                    }
                }
    var tab by rememberSaveable { mutableIntStateOf(0) }
    Column(Modifier.fillMaxSize().padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Title("Учёба")
        Options(listOf("Правила","Оценки","Расписание"), tab) { tab = it }
        when (tab) {
            0 -> {
                var quarter by rememberSaveable { mutableIntStateOf(prefs.getInt("quarter",0)) }
                var subject by rememberSaveable { mutableStateOf("") }
                var custom by rememberSaveable { mutableStateOf("") }
                Detail("Справочник ОГЭ   /   Четверть")
                Options(listOf("I","II","III","IV"),quarter) {
                    quarter = it
                    prefs.edit().putInt("quarter",it).apply()
                }
                var query by rememberSaveable { mutableStateOf("") }
                OutlinedTextField(query,{query=it.take(80)},singleLine=true,modifier=Modifier.fillMaxWidth(),
                    placeholder={ Text("Поиск по всем четвертям") })
                Detail(if(query.isBlank()) "Четверти примерные. Нажми на предмет для всех правил." else "Результаты за весь год")
                if (query.isNotBlank()) {
                    val results = remember(query,catalog) {
                        catalog.flatMap { row -> (1..4).flatMap { q ->
                            row[q].split('§').filter { it.contains(query.trim(),true) || row.first().contains(query.trim(),true) }
                                .map { row.first()+"  ·  "+q+" четв." to it }
                        }}
                    }
                    if (results.isEmpty()) Detail("Ничего не найдено")
                    LazyColumn(verticalArrangement=Arrangement.spacedBy(12.dp)) {
                        items(results) { (title,rule) ->
                            Detail(title,Accent)
                            Text(rule)
                            HorizontalDivider(color=Line)
                        }
                    }
                    return@Column
                }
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
                                val rules = row[quarter+1].split('§')
                                if (rules.first().isNotBlank()) Text(rules.first(),color = Paper, fontSize = 15.sp)
                                if (subject != row.first() && rules.size>1) Detail("Ещё тем · ${rules.size-1}", Accent)
                                if (subject == row.first()) {
                                    for (rule in rules.drop(1)) {
                                        HorizontalDivider(color=Line)
                                        Text(rule,color=Paper,fontSize=15.sp)
                                    }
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
            1 -> Marks(catalog.map { it.first() } + prefs.getStringSet("extra",emptySet()).orEmpty() +
                timetable(prefs.getString("week","").orEmpty()).map { it.text.replaceFirst(Regex("""^\d{1,2}:\d{2}(?:[-–]\d{1,2}:\d{2})?\s+"""),"") }.distinct())
            else -> Schedule()
        }
    }
}

@Composable
internal fun Schedule() {
    val context = LocalContext.current
    val prefs = remember { context.getSharedPreferences("school", 0) }
                val scope = rememberCoroutineScope()
                var saved by remember { mutableStateOf(prefs.getString("week","").orEmpty()) }
                var draft by remember { mutableStateOf(saved) }
                var editing by remember { mutableStateOf(false) }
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
    var day by rememberSaveable { mutableIntStateOf(0) }
    var slot by remember { mutableIntStateOf(0) }
    if (slot > 0) {
        var lesson by remember { mutableStateOf(rows.firstOrNull { it.day==day && it.number==slot }?.text.orEmpty()) }
        AlertDialog(onDismissRequest={ slot=0 }, title={ Text("${days[day]}   /   Урок $slot") },
            text={ OutlinedTextField(lesson,{lesson=it.take(100)},singleLine=true,label={Text("Время и предмет")},placeholder={Text("08:30 Алгебра")}) },
            confirmButton={ TextButton({
                val next=rows.filterNot { it.day==day && it.number==slot }.toMutableList()
                if(lesson.isNotBlank()) next += Lesson(day,slot,lesson.trim())
                saved=next.joinToString("\n") { "${days[it.day]};${it.number};${it.text.replace(';',' ')}" }
                prefs.edit().putString("week",saved).apply()
                draft=saved
                slot=0
            }) { Text(if(lesson.isBlank()) "Удалить" else "Сохранить") } },
            dismissButton={TextButton({slot=0}) {Text("Отмена")}})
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
                            Secondary("Отмена") { draft = saved; editing = false }
                        } else Secondary("Импорт или вставка текста") { editing = true }
                    }
                    if (editing) {
                        items(rows) { Detail("${days[it.day]} · ${it.number}   ${it.text}") }
                    } else {
                        item { Options(days,day) { day=it } }
                        val today = rows.filter { it.day==day }
                        if (today.isEmpty()) item {
                            Glass(Modifier.fillMaxWidth()) {
                                Column {
                                    Text("Расписание пустое",fontWeight=FontWeight.Bold)
                                    Detail("Нажми на свободное место и введи время и предмет.")
                                }
                            }
                        }
                        items(maxOf(8,today.maxOfOrNull { it.number } ?: 0)) { i ->
                            val current=today.firstOrNull { it.number==i+1 }
                            OutlinedButton({ slot=i+1 },Modifier.fillMaxWidth().heightIn(min=54.dp)) {
                                Text("${i+1}    ${current?.text ?: "+   Свободно"}",Modifier.fillMaxWidth())
                            }
                        }
                    }
                }
}
