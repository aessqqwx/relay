package app.relay.ui

import android.content.*
import android.content.pm.PackageManager
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import app.relay.LocalDocument
import app.relay.practice.*
import kotlinx.coroutines.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.unit.dp

internal const val defaultPhrases = "Повтори\nМедленнее\nПропусти\nСтоп"

internal fun changeIcon(ctx:Context,index:Int) {
    val pm=ctx.packageManager
    fun set(i:Int,enable:Boolean) = pm.setComponentEnabledSetting(ComponentName(ctx,ctx.packageName+".Icon"+i),
        if(enable) PackageManager.COMPONENT_ENABLED_STATE_ENABLED else PackageManager.COMPONENT_ENABLED_STATE_DISABLED,
        PackageManager.DONT_KILL_APP)
    set(index,true)
    for(i in 0..2) if(i!=index) set(i,false)
}
@Composable
internal fun IconChoice(resetLook: () -> Unit) {
    val ctx=LocalContext.current
    fun current()=(1..2).firstOrNull {ctx.packageManager.getComponentEnabledSetting(ComponentName(ctx,ctx.packageName+".Icon"+it))==PackageManager.COMPONENT_ENABLED_STATE_ENABLED} ?: 0
    var index by remember { mutableIntStateOf(current()) }
    Detail("Значок приложения")
    Options(listOf("Relay","Моно","Янтарь"),index) { changeIcon(ctx,it);index=it }
    Secondary("Сбросить оформление") {
        changeIcon(ctx,0)
        index = 0
        resetLook()
    }
}

@Composable
internal fun DataTools(page:Page,p:Practice,free:Boolean,look:Appearance,applyLook:(Appearance)->Unit) {
    val ctx=LocalContext.current
    val prefs=remember {ctx.getSharedPreferences("public",0)}
    val scope=rememberCoroutineScope()
    var status by remember {mutableStateOf("")}
    var confirm by remember { mutableStateOf(false) }
    var clearDraft by remember { mutableStateOf(false) }
    var working by remember { mutableStateOf(false) }
    val ready=free && !working && !p.libraryWorking
    var phrases by remember {mutableStateOf(prefs.getString("phrases",defaultPhrases).orEmpty())}
    var size by remember { mutableLongStateOf(0L) }
    var rev by remember { mutableIntStateOf(0) }
    LaunchedEffect(rev) {
        size=withContext(Dispatchers.IO) { ctx.cacheDir.listFiles().orEmpty().filter { it.name.startsWith("relay-voice-") }.sumOf {it.length()} }
    }
    fun transfer(uri:Uri?,reading:Boolean) {
        if(uri==null || !ready) return
        working=true
        scope.launch {
            try {
                val restored=withContext(Dispatchers.IO) {
                    if (reading) {
                        val bytes = checkNotNull(ctx.contentResolver.openInputStream(uri)).use(::readBackup)
                        restore(ctx, bytes)
                    } else {
                        val bytes = backup(ctx, look)
                        checkNotNull(ctx.contentResolver.openOutputStream(uri,"wt")).use { it.write(bytes) }
                        null
                    }
                }
                if(restored!=null) {
                    applyLook(restored)
                    p.reloadLibrary()
                    phrases=prefs.getString("phrases",defaultPhrases).orEmpty()
                }
                status=if(reading) "Импорт завершён" else "Копия сохранена"
            } catch (e: CancellationException) {
                throw e
            } catch (_: BackupLimit) {
                status="Превышен лимит копии. До 4 МБ, 300 материалов и 50 000 знаков в тексте."
            } catch (_: Exception) {
                status="Проверь формат файла, доступ к нему и свободное место."
            } finally { working=false }
        }
    }
    val export=rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { transfer(it,false) }
    val importFile=rememberLauncherForActivityResult(LocalDocument()) {transfer(it,true)}
    if(page==Page.Storage) {
        val used=p.recordingBytes
        Detail("Диктофон · %.2f МБ из 28,8 МБ".format(used/1e6))
        LinearProgressIndicator(progress={ used/28800000f },modifier=Modifier.fillMaxWidth())
        Detail("До трёх записей по пять минут. Хранятся в оперативной памяти до закрытия материала или процесса.")
        var minutes by remember { mutableIntStateOf(prefs.getInt("minutes",5)) }
        Detail("Лимит новой записи")
        Options(listOf("1 мин","3 мин","5 мин"),(minutes-1)/2) { minutes=it*2+1; prefs.edit().putInt("minutes",minutes).apply() }
        Toggle(prefs,"eraseOnPlay","Удалять после прослушивания","Удалять запись диктофона после полного воспроизведения.",false)
        Secondary("Удалить записи диктофона",ready && used>0) { clearDraft=false; confirm=true }
        Detail("Кеш озвучки · %.2f МБ".format(size/1e6))
        Detail("Озвучка удаляется после каждого фрагмента. Очистка убирает файлы, оставшиеся после сбоя.")
        Secondary("Очистить кеш аудио",ready) {scope.launch { withContext(Dispatchers.IO){Narrator.cleanCache(ctx)};rev++;status="Кеш проверен" }}
        Secondary("Удалить текст черновика",ready && ((p.draft && p.text.isNotEmpty()) ||
            !prefs.getString("draftText",null).isNullOrEmpty())) { clearDraft=true; confirm=true }
    } else {
        Detail("Быстрые фразы · по одной на строку")
        OutlinedTextField(phrases,{ if (it.length<=1000) phrases=it },Modifier.fillMaxWidth(),
            minLines=3,maxLines=6, shape=RoundedCornerShape(16.dp),
            supportingText={Text("${phrases.length} / 1000")})
        Secondary("Сохранить фразы",ready){ prefs.edit().putString("phrases",phrases).apply();status="Фразы сохранены" }
        Detail("Резервная копия", Accent)
        Detail("В JSON входят тексты из библиотеки, фразы, оформление и параметры звука. Аудио, временные записи и границы фрагментов в копию не входят.")
        Detail("Импорт добавит тексты и заменит перечисленные настройки. До 4 МБ, 300 материалов и 50 000 знаков на текст.")
        Secondary("Экспорт JSON",ready){export.launch("Relay.json")}
        Secondary("Импорт JSON",ready){importFile.launch(arrayOf("application/json","text/plain"))}
        Secondary("Удалить данные Relay",ready){confirm=true}
    }
    if(!free) Detail("Сначала останови сеанс.")
    if(working) LinearProgressIndicator()
    if(status.isNotEmpty()) Detail(status,Accent)
    if(confirm) AlertDialog(onDismissRequest={confirm=false},title={Text("Подтверди удаление")},
        text={Text(if(clearDraft) "Текст черновика будет удалён с телефона. Сохранённые в библиотеке материалы останутся."
            else if(page==Page.Storage) "Все временные записи диктофона будут потеряны." else "Android очистит настройки, библиотеку и все локальные данные приложения. Исходные файлы останутся.")},
        confirmButton={TextButton({
            confirm=false
            if (clearDraft) {
                prefs.edit().remove("draftText").apply()
                if (p.draft) p.editText("")
                status="Текст удалён"
            } else if(page==Page.Storage) p.clearRecordings() else {
                changeIcon(ctx,0)
                ctx.getSystemService(android.app.ActivityManager::class.java).clearApplicationUserData()
            }
        },enabled=ready){Text("Удалить",color=Coral)}},dismissButton={TextButton({confirm=false}){Text("Отмена")}})
}
