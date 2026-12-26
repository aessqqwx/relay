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
import org.json.*
import java.util.UUID

private const val defaults="Повтори\nМедленнее\nПропусти\nСтоп"
@Composable
internal fun localPhrases():List<String> = LocalContext.current.getSharedPreferences("public",0)
    .getString("phrases",defaults).orEmpty().lines().filter { it.isNotBlank() }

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
    Options(listOf("Relay","Моно","Янтарь"),index) { changeIcon(ctx,it);index=it }
}

private fun backup(ctx:Context, look:Appearance):String {
    val prefs=ctx.getSharedPreferences("public",0)
    val library=Library(ctx)
    val texts=JSONArray()
    library.list().forEach { item ->
        val lines=library.read(item).filter { it.text.isNotBlank() }
        if(lines.isNotEmpty()) texts.put(JSONObject().put("name",item.name).put("text",lines.joinToString("\n"){it.text}))
    }
    val options=JSONObject()
    for(key in keys) prefs.all[key]?.let { options.put(key,it) }
    return JSONObject().put("relay",1).put("texts",texts).put("options",options)
        .put("phrases",prefs.getString("phrases",defaults)).put("accent",look.accent.name)
        .put("motion",look.motion).put("snow",look.snow).put("fast",look.fast).put("scale",look.scale)
        .put("lite",look.lite).put("blur",look.blur).put("technical",look.technical).toString()
}
private val keys=listOf("threshold1","threshold3","reduction","gain0","gain1","gain3","buffer","speed","mono","recover","systemVoice")
private fun restore(ctx:Context,bytes:ByteArray):Appearance {
    require(bytes.size<=4_000_000)
    val obj=JSONObject(bytes.toString(Charsets.UTF_8))
    require(obj.getInt("relay")==1)
    val list=obj.getJSONArray("texts")
    val phrases=obj.getString("phrases")
    require(phrases.length<=1000 && list.length()<=300)
    val look=Appearance(AccentTone.valueOf(obj.getString("accent")),obj.getBoolean("snow"),obj.getBoolean("motion"),
        obj.getBoolean("blur"),obj.getBoolean("fast"),obj.getDouble("scale").toFloat().coerceIn(.9f,1.2f),
        obj.getBoolean("lite"),obj.getBoolean("technical"))
    val editor=ctx.getSharedPreferences("public",0).edit().putString("phrases",phrases)
    val options=obj.getJSONObject("options")
    for(key in keys) if(options.has(key)) {
        val range=when(key) { "threshold1","threshold3"-> -30..-12; "reduction"->0..12; "buffer"->0..2; "speed"->60..160; "mono","recover","systemVoice"->null;else->25..100 }
        if(range==null) editor.putBoolean(key,options.getBoolean(key))
        else editor.putInt(key,options.getInt(key).coerceIn(range))
    }
    val docs=List(list.length()) { i ->
        val doc=list.getJSONObject(i)
        val name=doc.getString("name")
        val text=doc.getString("text")
        require(name.isNotBlank() && name.length<=100 && text.isNotBlank() && text.length<=MAX_TEXT)
        name to text
    }
    val library=Library(ctx)
    for ((name,text) in docs) {
        val lines=userLines(text)
        library.save(LibraryItem(UUID.randomUUID().toString(),name,null,0,lines.size,0),lines)
    }
    editor.apply()
    return look
}

@Composable
internal fun DataTools(page:Page,p:Practice,free:Boolean,look:Appearance,applyLook:(Appearance)->Unit) {
    val ctx=LocalContext.current
    val prefs=remember {ctx.getSharedPreferences("public",0)}
    val scope=rememberCoroutineScope()
    var status by remember {mutableStateOf("")}
    var confirm by remember { mutableStateOf(false) }
    var working by remember { mutableStateOf(false) }
    val ready=free && !working && !p.libraryWorking
    var phrases by remember {mutableStateOf(prefs.getString("phrases",defaults).orEmpty())}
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
                    if(reading) restore(ctx,checkNotNull(ctx.contentResolver.openInputStream(uri)).use {input -> val bytes=ByteArray(4_000_001); var n=0; while(n<bytes.size){val k=input.read(bytes,n,bytes.size-n); if(k<0)break;require(k>0);n+=k};bytes.copyOf(n)})
                    else {
                        val bytes=backup(ctx,look).toByteArray()
                        require(bytes.size<=4_000_000)
                        checkNotNull(ctx.contentResolver.openOutputStream(uri,"wt")).use { it.write(bytes) }
                        null
                    }
                }
                if(restored!=null) {
                    applyLook(restored)
                    p.reloadLibrary()
                    phrases=prefs.getString("phrases",defaults).orEmpty()
                }
                status=if(reading) "Импорт завершён" else "Копия сохранена"
            } catch(_:Exception) { status="Проверь формат, размер файла и доступ к нему." }
            finally {working=false}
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
        Secondary("Удалить записи диктофона",ready && used>0) { confirm=true }
        Detail("Кеш озвучки · %.2f МБ".format(size/1e6))
        Detail("Озвучка удаляется после каждого фрагмента. Очистка убирает файлы, оставшиеся после сбоя.")
        Secondary("Очистить кеш аудио",ready) {scope.launch { withContext(Dispatchers.IO){Narrator.cleanCache(ctx)};rev++;status="Кеш проверен" }}
        Secondary("Удалить текст черновика",ready) {prefs.edit().remove("draftText").apply();if(p.draft)p.editText("");status="Текст удалён"}
    } else {
        Detail("Быстрые фразы · по одной на строку")
        OutlinedTextField(phrases,{phrases=it.take(1000)},Modifier.fillMaxWidth(),minLines=3,maxLines=6)
        Secondary("Сохранить фразы",ready){ prefs.edit().putString("phrases",phrases).apply();status="Фразы сохранены" }
        Detail("JSON · оформление, параметры звука, фразы и тексты. Без аудио и адресов устройств. Импорт добавляет тексты и заменяет эти настройки. До 4 МБ.")
        Secondary("Экспорт JSON",ready){export.launch("Relay.json")}
        Secondary("Импорт JSON",ready){importFile.launch(arrayOf("application/json","text/plain"))}
        Secondary("Удалить данные Relay",ready){confirm=true}
    }
    if(!free) Detail("Сначала останови сеанс.")
    if(working) LinearProgressIndicator()
    if(status.isNotEmpty()) Detail(status,Accent)
    if(confirm) AlertDialog(onDismissRequest={confirm=false},title={Text("Подтверди удаление")},
        text={Text(if(page==Page.Storage) "Все временные записи диктофона будут потеряны." else "Android очистит настройки, библиотеку и все локальные данные приложения. Исходные файлы останутся.")},
        confirmButton={TextButton({
            confirm=false
            if(page==Page.Storage) p.clearRecordings() else {
                changeIcon(ctx,0)
                ctx.getSystemService(android.app.ActivityManager::class.java).clearApplicationUserData()
            }
        },enabled=ready){Text("Удалить",color=Coral)}},dismissButton={TextButton({confirm=false}){Text("Отмена")}})
}
