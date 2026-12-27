package app.relay.ui

import android.content.*
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.relocation.*
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.*
import androidx.compose.ui.res.stringResource as label
import app.relay.R
import android.provider.Settings
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.*
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.*
import app.relay.BuildConfig
import app.relay.bluetooth.Output
import app.relay.practice.*
import app.relay.session.SessionState
import kotlin.math.roundToInt

private val groups = listOf(
    "Звук и связь" to listOf(
        Triple(Page.Transmission,"Микрофон и наушники",Icons.Default.Info),
        Triple(Page.Profiles,"Режимы голоса",Icons.Default.Star),
        Triple(Page.Behavior,"Поведение сеанса",Icons.Default.Lock)),
    "Озвучка и интерфейс" to listOf(
        Triple(Page.Voice,"Озвучка и паузы",Icons.Default.PlayArrow),
        Triple(Page.Protection,"Управление",Icons.Default.Build),
        Triple(Page.Appearance,"Внешний вид",Icons.Default.Edit),
        Triple(Page.Performance,"Производительность",Icons.Default.Settings)),
    "Данные и система" to listOf(
        Triple(Page.Storage,"Хранилище и кеш",Icons.Default.Delete),
        Triple(Page.Data,"Твои данные",Icons.Default.Share),
        Triple(Page.Permissions,"Разрешения",Icons.Default.Check),
        Triple(Page.Privacy,"Конфиденциальность",Icons.Default.Lock),
        Triple(Page.Advanced,"Расширенные",Icons.Default.MoreVert))
)
private val hints = mapOf(Page.Transmission to "Bluetooth и задержка звука",Page.Profiles to "Шумоподавление, усиление",
    Page.Behavior to "Если наушники отключатся",Page.Voice to "Скорость, таймер, черновики",Page.Protection to "Пульт, кнопки, вибрация и батарея",
    Page.Appearance to "Цвет, текст, значок и снег",Page.Performance to "Анимации и 120 Гц",Page.Storage to "Записи и временные файлы",
    Page.Data to "Экспорт и импорт настроек",Page.Permissions to "Доступ к устройствам и окнам", Page.Privacy to "Как Relay хранит информацию",
    Page.Advanced to "Диагностика, отчёт и печать")

private val keywords = mapOf(
    Page.Transmission to "передача наушники блютуз a2dp le audio",
    Page.Profiles to "профиль пресеты шумно шёпот громкость тихо",
    Page.Behavior to "восстановление отключение защита динамик сеанс",
    Page.Voice to "голос синтез речи tts чтение диктор по строкам вручную",
    Page.Protection to "мини-пульт в фоне батарея плитка шторка экран",
    Page.Appearance to "шрифт масштаб размер палитра иконка градиент тема",
    Page.Performance to "облегчённый плавность fps частота",
    Page.Data to "резервная копия json сброс удалить",
    Page.Permissions to "микрофон уведомления Bluetooth поверх других окон",
    Page.Advanced to "технические данные принтер задержка проверить звук"
)

private fun String.searchable() = lowercase().replace('ё','е')

@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun SettingsScreen(
    source: () -> Unit, expanded: Page?, expand: (Page?) -> Unit,
    search: String, onSearch: (String) -> Unit, section: @Composable (Page) -> Unit,
) {
    val scroll = rememberScrollState()
    val motion = LocalMotion.current
    val height = with(LocalDensity.current) { 390.dp.toPx() }
    var reveal by rememberSaveable { mutableStateOf(expanded) }
    fun matches(query: String) = groups.map { (group, entries) ->
        group to entries.filter { (id,title,_) ->
            (BuildConfig.PRACTICE || id != Page.Voice) &&
                listOf(group,title,hints[id],keywords[id]).joinToString(" ").searchable().contains(query.trim().searchable())
        }
    }.filter { it.second.isNotEmpty() }
    fun updateQuery(value: String) {
        onSearch(value)
        expand(if (value.isBlank()) null else matches(value).firstOrNull()?.second?.firstOrNull()?.first)
        reveal = null
    }
    val results = matches(search)
    val expandedLabel = label(R.string.expanded)
    val collapsedLabel = label(R.string.collapsed)
    Collapsing(label(R.string.prefs_title), { scroll.value.toFloat() }) {
        Column(Modifier.fillMaxSize().verticalScroll(scroll).padding(horizontal=16.dp,vertical=6.dp),
            verticalArrangement=Arrangement.spacedBy(12.dp)) {
            OutlinedTextField(search,{updateQuery(it.take(100))},Modifier.fillMaxWidth(),singleLine=true,
                leadingIcon={Icon(Icons.Default.Search,null)},
                trailingIcon=if (search.isEmpty()) null else { { IconButton(onClick={ updateQuery("") }) {
                    Icon(Icons.Default.Close,label(R.string.clear_search))
                } } },
                placeholder={Text(label(R.string.search_settings),maxLines=1,overflow=androidx.compose.ui.text.style.TextOverflow.Ellipsis)},
                shape=CardShape)
            for ((group,entries) in results) {
                Detail(group,Accent)
                Column(Modifier.clip(CardShape).background(Plate)) {
                    entries.forEachIndexed { index,(page,title,icon) -> key(page) {
                        val open = expanded == page
                        val bring = remember { BringIntoViewRequester() }
                        val angle by animateFloatAsState(if (open) 90f else 0f, label="section")
                        if(index>0) HorizontalDivider(Modifier.padding(start=56.dp),color=Line)
                        Row(Modifier.fillMaxWidth().bringIntoViewRequester(bring)
                            .semantics { stateDescription = if(open) expandedLabel else collapsedLabel }
                            .clickable(role=Role.Button) {
                                reveal = if (open) null else page
                                expand(reveal)
                            }.padding(horizontal=14.dp,vertical=13.dp),
                            verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(12.dp)) {
                            Icon(icon,null,tint=if(open) Accent else Paper,modifier=Modifier.size(21.dp))
                            Column(Modifier.weight(1f)) {
                                Text(title,fontSize=15.sp,lineHeight=20.sp,fontWeight=FontWeight.SemiBold)
                                if (!open) Text(hints[page].orEmpty(),fontSize=12.sp,lineHeight=17.sp,color=Faint)
                            }
                            Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight,null,Modifier.rotate(if (motion) angle else if (open) 90f else 0f),tint=Faint)
                        }
                        if (open) {
                            Column(Modifier.fillMaxWidth().padding(start=14.dp,end=14.dp,bottom=18.dp),
                                verticalArrangement=Arrangement.spacedBy(12.dp)) { section(page) }
                            if (reveal == page) LaunchedEffect(page) {
                                withFrameNanos { }
                                bring.bringIntoView(Rect(0f,0f,1f,height))
                                reveal = null
                            }
                        }
                    } }
                }
            }
            if(results.isEmpty()) Detail(label(R.string.no_settings))
            Entry("Relay "+BuildConfig.VERSION_NAME,"Исходный код на GitHub",click=source)
            Detail("Relay передаёт голос с телефона в Bluetooth-наушники. Для работы не нужен аккаунт.")
            Spacer(Modifier.height(20.dp))
        }
    }
}

@Composable
internal fun Collapsing(title:String, offset:()->Float, content:@Composable ColumnScope.()->Unit) {
    val density = androidx.compose.ui.platform.LocalDensity.current.density
    val motion=LocalMotion.current
    val amount by remember(motion,density,offset) { derivedStateOf { if(motion) (offset()/density/90).coerceIn(0f,1f) else 0f } }
    Column(Modifier.fillMaxSize()) {
        Text(title,Modifier.padding(horizontal=16.dp,vertical=(11-6*amount).dp),fontSize=(30-10*amount).sp,lineHeight=(36-9*amount).sp,
            fontWeight=FontWeight.ExtraBold,letterSpacing=(-.7).sp)
        content()
    }
}

@Composable
internal fun Preferences(page:Page, look:Appearance, update:(Appearance)->Unit, practice:Practice, auto:(Boolean)->Unit,
    output:Output?, mode:Int, setMode:(Int)->Unit, session:SessionState, exportTexts: (() -> Unit)?, go:(Page)->Unit) {
    val context=LocalContext.current
    val prefs=remember { context.getSharedPreferences("public",0) }
    val selected=session.route ?: output
    val free=!session.active && !practice.busy
    when(page) {
        Page.Transmission -> {
            Detail("Микрофон телефона", Accent)
            Text(if (look.technical) "Встроенный микрофон · моно · 48 кГц PCM" else "Говори рядом с телефоном.")
            Detail("Наушники", Accent)
            Text(selected?.let { if (look.technical) it.name + " · " + profile(it) else it.name }
                ?: "Наушники не выбраны")
            if (look.technical) Detail("Кодек выбирают Android и наушники. Частота PCM относится к обработке внутри Relay. Профиль звонков SCO отключён.")
            var buffer by remember { mutableIntStateOf(prefs.getInt("buffer",1)) }
            Detail(if (look.technical) "Буфер передачи" else "Запас для плавной передачи", Accent)
            Options(listOf("20 мс","40 мс","80 мс"),buffer) { buffer=it; prefs.edit().putInt("buffer",it).apply() }
            Detail("Если звук прерывается, увеличь запас. Задержка немного вырастет. Изменение вступит в силу при следующем запуске связи.")
        }
        Page.Profiles -> {
            VoiceModes(mode, setMode, look.technical)
            var level by remember(mode) { mutableIntStateOf(prefs.getInt("gain$mode",100)) }
            Detail("Громкость голоса · $level %")
            Slider(level.toFloat(),{level=it.roundToInt(); prefs.edit().putInt("gain$mode",level).apply()},valueRange=25f..100f)
            if(mode!=0) {
                var db by remember(mode){ mutableIntStateOf(prefs.getInt("threshold$mode",-18)) }
                Detail(if (look.technical) "Порог компрессора · $db дБFS"
                    else "Сглаживание громких звуков · ${(-12 - db) * 100 / 18} %")
                val direction = if (look.technical) 1 else -1
                Slider((db * direction).toFloat(), {
                    db = it.roundToInt() * direction
                    prefs.edit().putInt("threshold$mode", db).apply()
                }, valueRange = if (look.technical) -30f..-12f else 12f..30f, steps = 17)
            }
            if(mode==1) {
                var cut by remember { mutableIntStateOf(prefs.getInt("reduction",0)) }
                Detail(if (look.technical) "Дополнительное подавление фона · $cut дБ"
                    else "Приглушение фона · ${cut * 100 / 12} %")
                Slider(cut.toFloat(),{cut=it.roundToInt();prefs.edit().putInt("reduction",cut).apply()},valueRange=0f..12f,steps=11)
            }
            Detail("Изменения громкости и обработки вступят в силу при следующем запуске связи.")
            if (look.technical) Detail("Защитный лимитер всегда включён.")
        }
        Page.Behavior -> {
            Toggle(prefs,"recover","Ждать повторного подключения","До 30 секунд для тех же наушников. Если выключить, сеанс завершится при отключении.",true)
            Detail("Если наушники отключатся, Relay прервёт передачу. Звук не перейдёт на динамик. Если другое приложение займёт звук, сеанс завершится.")
        }
        Page.Voice -> {
            if(practice.busy) Detail("Сначала останови воспроизведение.")
            else {
                Detail("Когда читать следующую строку", Accent)
                Options(listOf("Вручную","Таймер","Голос"),if(practice.timer>0) 1 else if(practice.automatic) 2 else 0) {
                    if (it == 2) auto(true) else {
                        auto(false)
                        practice.setDelay(if (it == 1) practice.timer.takeIf { seconds -> seconds > 0 } ?: 4 else 0)
                    }
                }
                if(practice.timer>0) {
                    Detail("Пауза · ${practice.timer} с")
                    Slider(practice.timer.toFloat(),{practice.setDelay(it.roundToInt())},valueRange=1f..20f,steps=18)
                    Detail("После этой паузы чтение продолжится даже с заблокированным экраном.")
                } else if(practice.automatic) Detail("После ответа вслух. Держи телефон рядом и оставь экран открытым. Настройка действует до закрытия приложения.")
                else Detail("После каждой строки нажимай «Дальше» или «Повторить». Микрофон не нужен.")
            }
            var speed by remember { mutableIntStateOf(prefs.getInt("speed",100)) }
            Detail("Скорость синтеза речи · $speed %")
            Slider(speed.toFloat(),{ speed=it.roundToInt(); prefs.edit().putInt("speed",speed).apply() },valueRange=60f..160f,steps=19)
            Toggle(prefs,"systemVoice","Голос Android","Предпочитать выбранный системный голос, если установлен офлайн для языка текста.",true)
            Secondary("Синтез речи Android") {
                runCatching { context.startActivity(Intent("com.android.settings.TTS_SETTINGS")) }.onFailure { context.startActivity(Intent(Settings.ACTION_SETTINGS)) }
            }
            Toggle(prefs,"draft","Сохранять черновик","Сохранять введённый текст до подготовки озвучки. Готовые материалы хранятся отдельно.",false) {
                if(it) practice.saveDraft() else prefs.edit().remove("draftText").apply()
            }
        }
        Page.Appearance -> {
            Palette(look,update,true)
            Detail("Размер текста · ${(look.scale*100).roundToInt()} %")
            Slider(look.scale,{update(look.copy(scale=it))},valueRange=.9f..1.2f,steps=5)
            Setting("Снег","Частицы на фоне",look.snow) { update(look.copy(snow=it)) }
            Setting("Градиент и размытие","Мягкое свечение панелей",look.blur) { update(look.copy(blur=it)) }
            if(look.lite || !look.motion) Detail("Для движения снега включи анимации и отключи облегчённый режим.")
            IconChoice()
            Secondary("Сбросить оформление") { update(Appearance()); changeIcon(context,0) }
        }
        Page.Performance -> {
            Setting("До 120 Гц","Системный выбор доступной частоты",look.fast){ update(look.copy(fast=it)) }
            Setting("Анимации","Переходы и движение снега",look.motion){ update(look.copy(motion=it)) }
            Setting("Облегчённый режим","Отключает переходы, свечение, снег и запрос высокой частоты",look.lite){ update(look.copy(lite=it)) }
        }
        Page.Advanced -> {
            Setting("Технические данные","Профиль, номер выхода и время обработки",look.technical){ update(look.copy(technical=it)) }
            Toggle(prefs,"mono","Чёрно-белая печать","Запрашивать в системном диалоге",false)
            Secondary("Измерить задержку",free){ go(Page.Latency) }
            Secondary("Проверить звук"){ go(Page.Utilities) }
            val report="Relay "+BuildConfig.VERSION_NAME+" · Android "+android.os.Build.VERSION.RELEASE+"\n"+session.phase+
                " · mode "+mode+" · error "+session.error+"\n"+(session.meter?.toString() ?: "Нет активных измерений")
            Detail("Снимок диагностики без имён и адресов")
            if (look.technical) Text(report,fontSize=13.sp)
            Secondary("Поделиться отчётом"){ context.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT,report),null)) }
        }
        Page.Storage,Page.Data -> DataTools(page,practice,free,look,update,exportTexts)
        else -> Unit
    }
}

@Composable
internal fun Toggle(prefs:SharedPreferences,key:String,title:String,description:String,default:Boolean,after:(Boolean)->Unit={}) {
    var value by remember(key) { mutableStateOf(prefs.getBoolean(key,default)) }
    Setting(title,description,value) { value=it; prefs.edit().putBoolean(key,it).apply(); after(it) }
}
