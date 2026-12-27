package app.relay.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource as label
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.relay.BuildConfig
import app.relay.R

// One direction, one phone. The illustration has no controls or simulated readings.
@Composable
private fun AudioPath(modifier: Modifier) {
    val ink = Accent
    Canvas(modifier) {
        scale(minOf(size.width / 296f, size.height / 114f), pivot = center) {
            fun pt(x: Int, y: Int) = center + Offset(x.toFloat(), y.toFloat())
            val stroke = Stroke(width = 3.2f, cap = StrokeCap.Round)
            drawRoundRect(ink, pt(-139,-43), Size(50f,86f), CornerRadius(10f), style = stroke)
            drawLine(ink, pt(-120,-35), pt(-108,-35), 3f, StrokeCap.Round)
            drawLine(ink, pt(-122,35), pt(-106,35), 3f, StrokeCap.Round)
            listOf(4,10,16,8,4).forEachIndexed { i, h ->
                val x = -126 + i * 6
                drawLine(ink,pt(x,-h),pt(x,h),3.5f,StrokeCap.Round)
            }
            val bars = listOf(0,0,1,1,2,4,3,1,2,4,6,5,3,1,2,3,2,1,0,0,0)
            for ((i, h) in bars.withIndex()) {
                for (j in -h..h) {
                    drawCircle(ink.copy(alpha = 1f - kotlin.math.abs(j) * .10f),
                        if (j == 0) 2f else 1.65f, pt(i * 6 - 72, j * 6))
                }
            }
            drawLine(ink, pt(45,-8), pt(54,0), 3f, StrokeCap.Round)
            drawLine(ink, pt(45,8), pt(54,0), 3f, StrokeCap.Round)
            drawArc(ink, 180f, 180f, false, pt(71,-35), Size(68f,68f), style = stroke)
            for (x in listOf(71,139)) {
                drawLine(ink, pt(x,-1), pt(x,18), 3.2f, StrokeCap.Round)
                drawRoundRect(ink,pt(if (x == 71) 71 else 123,4),Size(16f,30f),CornerRadius(7f),style=stroke)
            }
        }
    }
}

@Composable
internal fun Welcome(continueSetup: () -> Unit, skip: () -> Unit) {
    val compact = LocalDensity.current.fontScale > 1.25f ||
        androidx.compose.ui.platform.LocalConfiguration.current.screenHeightDp <= 660
    Column(Modifier.fillMaxSize().padding(horizontal = 24.dp, vertical = 16.dp),
        horizontalAlignment = Alignment.CenterHorizontally) {
        Column(Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()),
            horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(painterResource(R.drawable.signal),null,Modifier.size(42.dp),tint=Accent)
                Text(" Relay", fontSize = if (compact) 28.sp else 39.sp, lineHeight = 48.sp,
                    letterSpacing = (-1.6).sp, fontWeight = FontWeight.Black)
            }
            Spacer(Modifier.height(if(compact) 12.dp else 32.dp))
            AudioPath(Modifier.fillMaxWidth().height(if(compact) 76.dp else 116.dp))
            Spacer(Modifier.height(if(compact) 14.dp else 28.dp))
            Text("Говори в телефон", textAlign = TextAlign.Center,
                fontSize = if (compact) 21.sp else 26.sp, lineHeight = 32.sp,
                fontWeight = FontWeight.ExtraBold, letterSpacing = (-.8).sp)
            Spacer(Modifier.height(10.dp))
            Text("Другой человек услышит твой голос в Bluetooth-наушниках, подключённых к этому же телефону.",
                textAlign = TextAlign.Center, color = Paper)
            if (BuildConfig.PRACTICE) {
                Spacer(Modifier.height(16.dp))
                Text("Ещё Relay читает текст по строкам с паузами для повтора.",
                    textAlign = TextAlign.Center, color = Faint, fontSize = 15.sp, lineHeight = 21.sp)
            }
            Spacer(Modifier.height(if(compact) 14.dp else 28.dp))
        }
        Primary("Продолжить", click = continueSetup)
        TextButton(skip, Modifier.fillMaxWidth()) { Text("Пропустить", textAlign=TextAlign.Center) }
    }
}

@Composable
internal fun PermissionPage(step: PermissionStep, purpose: AccessPurpose, denied: Boolean,
    bluetooth: Boolean, microphone: Boolean, notifications: Boolean, request: () -> Unit,
    settings: () -> Unit, later: () -> Unit) = Column(Modifier.fillMaxSize()) {
    val intro = purpose == AccessPurpose.Welcome
    Box(Modifier.weight(1f)) {
        Body {
            Title(if (intro) "Разрешения" else "Доступ к устройству")
            Detail(when (purpose) {
                AccessPurpose.Devices -> "Для выбора наушников нужен только Bluetooth."
                AccessPurpose.Measurement -> "Для замера Relay отправит сигнал в наушники и примет его микрофоном телефона."
                else -> "Android спросит о каждом разрешении отдельно. Микрофон включится только по твоей команде."
            })
            val items = when (purpose) {
                AccessPurpose.Devices -> listOf(PermissionStep.Bluetooth)
                AccessPurpose.Measurement -> listOf(PermissionStep.Bluetooth, PermissionStep.Microphone)
                else -> listOf(PermissionStep.Bluetooth, PermissionStep.Microphone, PermissionStep.Notification)
            }
            Column(Modifier.fillMaxWidth().background(Plate, androidx.compose.foundation.shape.RoundedCornerShape(22.dp))
                .padding(horizontal = 16.dp)) {
                items.forEachIndexed { i, item ->
                    val ready = when(item) {
                        PermissionStep.Bluetooth -> bluetooth
                        PermissionStep.Microphone -> microphone
                        else -> notifications
                    }
                    val now = step == item || step == PermissionStep.Settings && item == PermissionStep.Notification
                    if (i > 0) HorizontalDivider(color=Line)
                    Row(Modifier.padding(vertical = 14.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        Box(Modifier.size(27.dp).background(if (ready || now) Accent else Line, CircleShape),
                            contentAlignment=Alignment.Center) {
                            if (ready) Icon(Icons.Default.Check,"Разрешено",Modifier.size(18.dp), tint=Ink)
                            else Text("${i+1}", color=if (now) Ink else Paper, fontSize=13.sp,lineHeight=16.sp,fontWeight=FontWeight.Bold)
                        }
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                            Text(if (item == PermissionStep.Bluetooth) "Bluetooth" else label(item.title),
                                fontWeight=FontWeight.Bold, color=if(now) Accent else Paper)
                            Detail(label(item.hint))
                            if (ready || now && denied) {
                                Text(if (ready) "Разрешено" else "Нет доступа", fontSize=13.sp,
                                    color=if(ready) Accent else Coral)
                            }
                        }
                    }
                }
            }
            if (step == PermissionStep.Settings) Detail(label(R.string.notifications_error), Coral)
            else if (denied) Detail("Доступ можно дать в настройках Android или вернуться к этому позже.", Coral)
        }
    }
    Column(Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 6.dp)) {
        if (step == PermissionStep.Settings || denied) Primary("Открыть настройки", click = settings)
        else Primary(when (step) {
            PermissionStep.Bluetooth -> "Разрешить Bluetooth"
            PermissionStep.Microphone -> "Разрешить микрофон"
            else -> "Включить уведомления"
        }, click = request)
        TextButton(later, Modifier.fillMaxWidth()) { Text(if (intro) "Настроить позже" else "Вернуться") }
    }
}

@Composable
internal fun Guide(navigate: (Page) -> Unit) = Body {
    Title("Как пользоваться")
    Detail("Один телефон, одни Bluetooth-наушники. Звук идёт от телефона к слушателю.")
    Entry("Передать голос", "Подключи наушники в Android и выбери их в Relay. Нажми «Начать передачу» и говори в телефон.") {
        navigate(Page.Home)
    }
    if (BuildConfig.PRACTICE) {
        Entry("Слушать по строкам", "Вставь текст, подготовь озвучку и запусти её в наушниках. Нажимай «Дальше» после каждой строки.") {
            navigate(Page.Practice)
        }
        Entry("Открыть библиотеку", "Найди сохранённый материал или озвучь быструю фразу одним нажатием.") {
            navigate(Page.Library)
        }
    }
    Entry("Открыть утилиты", "Проверь звук, измерь задержку, открой ChatGPT или распечатай текст.") {
        navigate(Page.Utilities)
    }
    Detail("Чтобы закончить передачу, нажми «Остановить» в Relay или в уведомлении. При сворачивании связь продолжается.")
}
