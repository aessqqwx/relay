package app.relay.ui

import androidx.activity.compose.BackHandler
import androidx.compose.animation.*
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

@Composable
internal fun Welcome(look: Appearance, update: (Appearance) -> Unit, finish: (Boolean) -> Unit) {
    val context = LocalContext.current
    val prefs = remember { context.getSharedPreferences("school",0) }
    var step by rememberSaveable { mutableIntStateOf(0) }
    var grade by rememberSaveable { mutableIntStateOf(prefs.getInt("class",9)) }
    var quarter by rememberSaveable { mutableIntStateOf(prefs.getInt("quarter",0)) }
    BackHandler(step > 0) { step-- }
    Column(Modifier.fillMaxSize().padding(horizontal = 16.dp),verticalArrangement=Arrangement.spacedBy(10.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            repeat(4) { LinearProgressIndicator(progress={ if (it <= step) 1f else 0f },modifier=Modifier.weight(1f)) }
        }
        AnimatedContent(step,Modifier.weight(1f),transitionSpec={
            val move = if (targetState > initialState) 1 else -1
            if (look.motion) (slideInHorizontally { it*move/3 } + fadeIn(tween(190)))
                .togetherWith(slideOutHorizontally { -it*move/3 } + fadeOut(tween(150)))
            else EnterTransition.None togetherWith ExitTransition.None
        }, label="setup") { page ->
            when (page) {
                0 -> Body {
                    Glass(Modifier.fillMaxWidth()) { GlyphField(Modifier.fillMaxWidth().height(160.dp)) }
                    Text("Welcome to Relay",fontSize=40.sp,lineHeight=43.sp,letterSpacing=(-1.8).sp,fontWeight=FontWeight.Black)
                    Detail("Голосовая связь, чтение по строкам и школьный дневник. Выбери оформление, остальное можно настроить позже.")
                    Palette(look,update)
                    Setting("Снег","Анимация на фоне",look.snow) { update(look.copy(snow=it)) }
                }
                1 -> Body {
                    Title("Твой класс")
                    Detail("Класс и четверть для дневника. Справочник ОГЭ доступен в любом классе.")
                    Options((5..11).map { it.toString() },grade-5) { grade=it+5 }
                    Detail("Четверть")
                    Options(listOf("I","II","III","IV"),quarter) { quarter=it }
                }
                2 -> Column(Modifier.fillMaxSize(),verticalArrangement=Arrangement.spacedBy(8.dp)) {
                    Title("Расписание")
                    Schedule()
                }
                else -> Body {
                    Title("Разрешения")
                    Detail("Bluetooth нужен для выбора наушников. Микрофон используется для связи, диктофона и ответа голосом.")
                    Detail("Уведомления позволяют управлять сессией в шторке. Для дневника разрешения не требуются.")
                }
            }
        }
        Primary(listOf("Начать","Сохранить и продолжить","Продолжить","Настроить разрешения")[step]) {
            if (step==1) prefs.edit().putInt("class",grade).putInt("quarter",quarter).apply()
            if (step==3) finish(true) else step++
        }
        Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween) {
            if (step>0) TextButton({ step-- }) { Text("Назад") }
            TextButton({ if (step==0 || step==3) finish(false) else step++ }) {
                Text(if (step==0) "Пропустить настройку" else "Пропустить")
            }
        }
    }
}

@Composable
internal fun IdleMic() {
    val ink = Faint
    val rows = listOf("    .::: .    ","   :#####:.   ","   +##=##+    ","   +##=##+    ",
        " : +##=##+ :  "," + +#####+ +  "," +  :###:  +  ","  +.     .+   ","   :+++++:    ","      #       ","   .++#++.    ")
    Box(Modifier.fillMaxWidth(),contentAlignment=androidx.compose.ui.Alignment.Center) {
        Text(rows.joinToString("\n"),color=ink,fontFamily=androidx.compose.ui.text.font.FontFamily.Monospace,
            fontSize=13.sp,lineHeight=11.sp,letterSpacing=0.sp,softWrap=false)
    }
}
