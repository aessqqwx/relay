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
import androidx.compose.ui.res.stringResource
import app.relay.R

internal fun changeIcon(ctx:Context,index:Int) {
    val pm=ctx.packageManager
    fun set(i:Int,enable:Boolean) = pm.setComponentEnabledSetting(ComponentName(ctx,ctx.packageName+".Icon"+i),
        if(enable) PackageManager.COMPONENT_ENABLED_STATE_ENABLED else PackageManager.COMPONENT_ENABLED_STATE_DISABLED,
        PackageManager.DONT_KILL_APP)
    set(index,true)
    for(i in 0..2) if(i!=index) set(i,false)
}
@Composable
internal fun IconChoice() {
    val ctx=LocalContext.current
    fun current()=(1..2).firstOrNull {ctx.packageManager.getComponentEnabledSetting(ComponentName(ctx,ctx.packageName+".Icon"+it))==PackageManager.COMPONENT_ENABLED_STATE_ENABLED} ?: 0
    var index by remember { mutableIntStateOf(current()) }
    Detail("Значок приложения")
    Options(listOf("Тёмный","Моно","Янтарь"),index) { changeIcon(ctx,it);index=it }
}

@Composable
internal fun DataTools(page:Page,p:Practice,free:Boolean,look:Appearance,applyLook:(Appearance)->Unit,
                       exportTexts: (() -> Unit)?) {
    val ctx=LocalContext.current
    val prefs=remember {ctx.getSharedPreferences("public",0)}
    val scope=rememberCoroutineScope()
    var status by androidx.compose.runtime.saveable.rememberSaveable {mutableStateOf("")}
    var confirm by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(false) }
    var working by remember { mutableStateOf(false) }
    val ready=free && !working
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
                    if (reading) checkNotNull(ctx.contentResolver.openInputStream(uri)).use(::readSettings)
                    else {
                        val bytes = encodeSettings(look, prefs.all)
                        checkNotNull(ctx.contentResolver.openOutputStream(uri, "wt")).use { it.write(bytes) }
                        null
                    }
                }
                if (restored != null) {
                    val editor = prefs.edit()
                    restored.values.forEach { (key, value) ->
                        when (value) {
                            is Boolean -> editor.putBoolean(key, value)
                            is Int -> editor.putInt(key, value)
                        }
                    }
                    editor.apply()
                    applyLook(restored.look)
                }
                status = if (reading) "Настройки восстановлены" else "Настройки сохранены"
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                status = "Проверь формат, размер файла и доступ к нему."
            } finally { working = false }
        }
    }
    val export=rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { transfer(it,false) }
    val importFile=rememberLauncherForActivityResult(LocalDocument()) {transfer(it,true)}
    if(page==Page.Storage) {
        val used=p.recordingBytes
        Detail("Диктофон · %.2f МБ из 9,6 МБ".format(used/1e6))
        LinearProgressIndicator(progress={ used/9600000f },modifier=Modifier.fillMaxWidth())
        Detail(stringResource(R.string.player_storage))
        var minutes by remember { mutableIntStateOf(prefs.getInt("minutes",5)) }
        Detail("Лимит новой записи")
        Options(listOf("1 мин","3 мин","5 мин"),(minutes-1)/2) { minutes=it*2+1; prefs.edit().putInt("minutes",minutes).apply() }
        Toggle(prefs,"eraseOnPlay","Удалять после прослушивания","Очищать только несохранённую запись после полного воспроизведения.",false)
        Secondary("Удалить несохранённую запись",ready && used>0) { confirm=true }
        Detail("Кеш озвучки · %.2f МБ".format(size/1e6))
        Detail("Озвучка удаляется после каждого фрагмента. Очистка убирает файлы, оставшиеся после сбоя.")
        Secondary("Очистить кеш аудио",ready) {scope.launch { withContext(Dispatchers.IO){Narrator.cleanCache(ctx)};rev++;status="Кеш проверен" }}
        Secondary("Удалить текст черновика",ready) {prefs.edit().remove("draftText").apply();if(p.draft)p.editText("");status="Текст удалён"}
    } else {
        if (exportTexts != null) {
            Detail(stringResource(R.string.text_export_hint))
            Secondary(stringResource(R.string.text_export), ready, exportTexts)
            HorizontalDivider(color = Line)
        }
        Detail("В JSON сохраняются оформление и настройки звука и печати. При импорте из старой копии тексты и фразы пропускаются. До 4 МБ.")
        Secondary("Экспорт JSON",ready){export.launch("Relay.json")}
        Secondary("Импорт JSON",ready){importFile.launch(arrayOf("application/json","text/plain"))}
        Secondary("Удалить данные Relay",ready){confirm=true}
    }
    if(!free) Detail("Сначала останови сеанс.")
    if(working) LinearProgressIndicator()
    if(status.isNotEmpty()) Detail(status,Accent)
    if(confirm) RelayDialog(onDismissRequest={confirm=false},title={Text("Подтверди удаление")},
        text={Text(if(page==Page.Storage) "Несохранённая запись будет потеряна." else "Android удалит настройки, тексты, записи, копии аудио и разметку Relay. Исходные файлы останутся.")},
        confirmButton={TextButton({
            confirm=false
            if(page==Page.Storage) p.clearRecordings() else {
                changeIcon(ctx,0)
                ctx.getSystemService(android.app.ActivityManager::class.java).clearApplicationUserData()
            }
        },enabled=ready){Text("Удалить",color=Coral)}},dismissButton={TextButton({confirm=false}){Text("Отмена")}})
}
