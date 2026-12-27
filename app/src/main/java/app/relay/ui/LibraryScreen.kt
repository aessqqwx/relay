package app.relay.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.relay.bluetooth.Output
import app.relay.practice.LibraryItem
import app.relay.practice.Practice

@Composable
internal fun LibraryScreen(practice: Practice, selected: Output?, open: () -> Unit, choose: () -> Unit) {
    var deleting by remember { mutableStateOf<LibraryItem?>(null) }
    var warning by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(practice) { practice.loadCatalog() }
    DisposableEffect(practice) {
        onDispose { if (practice.phrase != null) practice.stop() }
    }
    val ready = !practice.busy && !practice.libraryWorking
    val slots = practice.openTitles
    val entries = practice.catalog
    val scroll = androidx.compose.foundation.lazy.rememberLazyListState()
    val context = androidx.compose.ui.platform.LocalContext.current
    val prefs = remember { context.getSharedPreferences("public",0) }
    var editing by remember { mutableStateOf(false) }
    var phraseText by remember { mutableStateOf(prefs.getString("phrases",defaultPhrases).orEmpty()) }
    val phrases = remember(phraseText) { phraseText.lines().map(String::trim).filter(String::isNotEmpty) }
    val oneColumn = androidx.compose.ui.platform.LocalDensity.current.fontScale > 1.15f ||
        androidx.compose.ui.platform.LocalConfiguration.current.screenWidthDp < 350 ||
        phrases.any { it.length > 12 }
    if (editing) {
        var input by remember { mutableStateOf(phraseText) }
        AlertDialog(onDismissRequest={ editing=false }, title={ Text("Быстрые фразы") }, text={
            Column {
                Detail("Введи по одной фразе на строку. Нажатие на фразу озвучит её в наушниках.")
                OutlinedTextField(input, { if(it.length <= 1000) input=it }, Modifier.fillMaxWidth(),
                    minLines=3, maxLines=6, shape=RoundedCornerShape(16.dp),
                    supportingText={ Text("${input.length} / 1000") })
            }
        }, confirmButton={
            TextButton({ phraseText=input; prefs.edit().putString("phrases",input).apply(); editing=false }) { Text("Сохранить") }
        }, dismissButton={ TextButton({editing=false}) { Text("Отмена") } })
    }
    Collapsing("Библиотека",{ if(scroll.firstVisibleItemIndex>0) 1000f else scroll.firstVisibleItemScrollOffset.toFloat() }) {
    LazyColumn(Modifier.fillMaxSize(),state=scroll, contentPadding = PaddingValues(18.dp, 12.dp, 18.dp, 30.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item {
            Primary(if (practice.draft) "Продолжить черновик" else "Добавить материал", ready) {
                if (practice.draft) open()
                else if (practice.count >= 3) warning = "Закрой один из трёх открытых файлов."
                else { practice.add(); open() }
            }
        }
        item {
            Glass(Modifier.fillMaxWidth()) {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Row(verticalAlignment=Alignment.CenterVertically) {
                        Text("Быстрые фразы", Modifier.weight(1f), fontWeight = FontWeight.Bold, fontSize = 18.sp)
                        IconButton({editing=true}, enabled=ready) { Icon(Icons.Default.Edit,"Изменить быстрые фразы", tint=Accent) }
                    }
                    if (phrases.isEmpty()) {
                        Detail("Нажми на карандаш и впиши фразы, которые хочешь озвучивать.")
                    } else if (selected == null) {
                        Detail("Выбери наушники, чтобы озвучивать фразы одним нажатием.")
                        Secondary("Выбрать наушники", click=choose)
                    } else {
                        Detail("Нажми на фразу, чтобы её услышать.")
                        Text(selected.name, color = Accent, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    val saying = practice.phrase
                    if (saying != null) {
                        Secondary("Прервать · $saying") { practice.stop() }
                    } else {
                        for (row in phrases.chunked(if (oneColumn) 1 else 2)) {
                            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                for (value in row) {
                                    TextButton(
                                        onClick = { selected?.let { practice.say(it, value) } },
                                        enabled = selected != null && !practice.busy,
                                        modifier = Modifier.weight(1f).heightIn(min = 48.dp),
                                        colors = ButtonDefaults.textButtonColors(containerColor = Plate,
                                            contentColor = Paper, disabledContentColor = Faint, disabledContainerColor = Plate),
                                        shape = RoundedCornerShape(14.dp),
                                        contentPadding = PaddingValues(4.dp)
                                    ) {
                                        Icon(Icons.Default.PlayArrow, null, Modifier.size(18.dp))
                                        Spacer(Modifier.width(4.dp))
                                        Text(value, fontSize = 13.sp, maxLines=2, overflow=TextOverflow.Ellipsis)
                                    }
                                }
                            }
                        }
                    }
                    if (practice.message != 0) Detail(stringResource(practice.message), Coral)
                }
            }
        }
        if (slots.isNotEmpty()) item {
            Text("Открыто сейчас", fontWeight = FontWeight.Bold)
            slots.forEachIndexed { index, title ->
                Row(Modifier.fillMaxWidth().clickable(enabled = ready) {
                    if (practice.draft) warning = "Сначала заверши черновик в разделе «По строкам»."
                    else { practice.switchTo(index); open() }
                }.padding(vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text("%02d".format(index + 1), color = Accent)
                    Text(title, Modifier.weight(1f).padding(horizontal = 12.dp), maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null, tint = Faint)
                }
                HorizontalDivider(color = Line)
            }
        }
        item {
            Text("Сохранённые материалы", fontWeight = FontWeight.Bold)
            if (practice.libraryWorking) LinearProgressIndicator(Modifier.fillMaxWidth())
            practice.notice?.let { Detail(it) }
            if (entries?.isEmpty() == true) {
                Spacer(Modifier.height(8.dp))
                Detail("Открой текст или аудио в разделе «По строкам» и нажми «В библиотеку».")
            }
        }
        items(entries.orEmpty(), key = { it.id }) { item ->
            Surface(color = Plate, shape = RoundedCornerShape(18.dp)) {
                Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 4.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f).clickable(enabled = ready) {
                        if (practice.openFromLibrary(item)) open()
                        else warning = if (practice.draft) "Сначала заверши черновик в разделе «По строкам»."
                            else "Закрой один из трёх открытых файлов."
                    }.padding(vertical = 14.dp)) {
                        Text(item.name, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        val kind = if (item.source == null) "Текст" else "Аудио · %d:%02d".format(item.duration / 60000,
                            item.duration / 1000 % 60)
                        Text("$kind   /   Фрагментов · ${item.size}", fontSize = 13.sp, color = Faint)
                    }
                    IconButton(onClick = { deleting = item }, enabled = ready) {
                        Icon(Icons.Default.Delete, "Удалить из библиотеки", tint = Faint)
                    }
                }
            }
        }
        if (entries.orEmpty().any { it.source != null }) item {
            Detail("Для аудио Relay хранит ссылку на файл. Оставь оригинал на месте.")
        }
    }
    }
    warning?.let {
        AlertDialog(onDismissRequest = { warning = null }, text = { Text(it) },
            confirmButton = { TextButton({ warning = null; open() }) { Text("К строкам") } },
            dismissButton = { TextButton({ warning = null }) { Text("Отмена") } })
    }
    deleting?.let { entry ->
        AlertDialog(onDismissRequest = { deleting = null }, title = { Text("Удалить из библиотеки?") },
            text = { Text("«${entry.name}» и сохранённая разметка исчезнут из библиотеки. Исходный файл останется на телефоне.") },
            confirmButton = { TextButton({ practice.deleteFromLibrary(entry); deleting = null }) { Text("Удалить") } },
            dismissButton = { TextButton({ deleting = null }) { Text("Отмена") } })
    }
}

@Composable
internal fun LibrarySave(practice: Practice) {
    var editing by remember { mutableStateOf(false) }
    if (practice.inMemoryRecording) {
        Detail("Диктофон · только в памяти до закрытия записи или приложения.")
    } else {
        Secondary(if (practice.libraryId == null) "В библиотеку" else "Обновить в библиотеке",
            enabled = !practice.libraryWorking) { editing = true }
        practice.notice?.let { Detail(it) }
    }
    if (editing) {
        var title by remember { mutableStateOf(practice.name.take(100)) }
        AlertDialog(onDismissRequest = { editing = false }, title = { Text("Сохранить материал") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedTextField(title, { title = it.take(100) }, singleLine = true,
                        shape = RoundedCornerShape(16.dp), label = { Text("Название") })
                    Detail(if (practice.hasAudio) "Relay запомнит текст, границы и доступ к выбранному файлу. Не перемещай оригинал."
                        else "Текст и расстановка пауз сохранятся на этом телефоне.")
                }
            },
            confirmButton = {
                TextButton({ practice.saveToLibrary(title); editing = false }, enabled = title.isNotBlank()) { Text("Сохранить") }
            },
            dismissButton = { TextButton({ editing = false }) { Text("Отмена") } })
    }
}
