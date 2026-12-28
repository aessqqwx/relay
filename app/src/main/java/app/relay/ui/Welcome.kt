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
            Text(label(R.string.say_phone), textAlign = TextAlign.Center,
                fontSize = if (compact) 21.sp else 26.sp, lineHeight = 32.sp,
                fontWeight = FontWeight.Black, letterSpacing = (-.8).sp)
            Spacer(Modifier.height(10.dp))
            Text(label(R.string.welcome_receiver),
                textAlign = TextAlign.Center, color = Paper)
            if (BuildConfig.PRACTICE) {
                Spacer(Modifier.height(16.dp))
                Text(label(R.string.welcome_player),
                    textAlign = TextAlign.Center, color = Accent, fontSize = 21.sp, lineHeight = 24.sp,
                    fontFamily = cormorant, fontWeight = FontWeight.Medium, fontStyle = androidx.compose.ui.text.font.FontStyle.Italic)
            }
            Spacer(Modifier.height(if(compact) 14.dp else 28.dp))
        }
        Primary(label(R.string.live_continue), click = continueSetup)
        TextButton(skip, Modifier.fillMaxWidth()) { Text(label(R.string.skip), textAlign=TextAlign.Center) }
    }
}

@Composable
internal fun PermissionPage(step: PermissionStep, purpose: AccessPurpose, denied: Boolean,
    bluetooth: Boolean, microphone: Boolean, notifications: Boolean, request: () -> Unit,
    settings: () -> Unit, later: () -> Unit) = Column(Modifier.fillMaxSize()) {
    val intro = purpose == AccessPurpose.Welcome
    Box(Modifier.weight(1f)) {
        Body {
            Title(if (intro) label(R.string.prefs_permissions) else label(R.string.access_device))
            Detail(when (purpose) {
                AccessPurpose.Devices -> label(R.string.devices_bluetooth)
                AccessPurpose.Measurement -> label(R.string.measure_sound)
                else -> label(R.string.ask_separately)
            })
            val items = when (purpose) {
                AccessPurpose.Devices -> listOf(PermissionStep.Bluetooth)
                AccessPurpose.Measurement -> listOf(PermissionStep.Bluetooth, PermissionStep.Microphone)
                else -> listOf(PermissionStep.Bluetooth, PermissionStep.Microphone, PermissionStep.Notification)
            }
            Column(Modifier.fillMaxWidth().frost()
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
                            if (ready) Icon(Icons.Default.Check,label(R.string.allowed_access),Modifier.size(18.dp), tint=Ink)
                            else Text("${i+1}", color=if (now) Ink else Paper, fontSize=13.sp,lineHeight=16.sp,fontWeight=FontWeight.Bold)
                        }
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                            Text(if (item == PermissionStep.Bluetooth) "Bluetooth" else label(item.title),
                                fontWeight=FontWeight.Bold, color=if(now) Accent else Paper)
                            Detail(label(item.hint))
                            if (ready || now && denied) {
                                Text(if (ready) label(R.string.allowed_access) else label(R.string.denied), fontSize=13.sp,
                                    color=if(ready) Accent else Coral)
                            }
                        }
                    }
                }
            }
            if (step == PermissionStep.Settings) Detail(label(R.string.notifications_error), Coral)
            else if (denied) Detail(label(R.string.allow_later), Coral)
        }
    }
    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp)) {
        if (step == PermissionStep.Settings || denied) Primary(label(R.string.open_settings), click = settings)
        else Primary(when (step) {
            PermissionStep.Bluetooth -> label(R.string.allow_bluetooth)
            PermissionStep.Microphone -> label(R.string.allow_mic)
            else -> label(R.string.turn_on_notifications)
        }, click = request)
        TextButton(later, Modifier.fillMaxWidth()) { Text(if (intro) label(R.string.configure_later) else label(R.string.return_to_page)) }
    }
}

@Composable
internal fun Guide(navigate: (Page) -> Unit) = Body {
    Title(label(R.string.guide))
    Detail(label(R.string.guide_intro))
    Entry(label(R.string.transmit), label(R.string.guide_transmit)) {
        navigate(Page.Home)
    }
    if (BuildConfig.PRACTICE) {
        Entry(label(R.string.listen_by_line), label(R.string.guide_lines)) {
            navigate(Page.Practice)
        }
    }
    Entry(label(R.string.open_tools), label(R.string.guide_tools)) {
        navigate(Page.Utilities)
    }
    Detail(label(R.string.guide_chat))
    Detail(label(R.string.guide_end))
}
