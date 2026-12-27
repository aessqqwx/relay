package app.relay.ui

import androidx.activity.compose.BackHandler
import androidx.compose.animation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.relay.BuildConfig
import app.relay.R

@Composable
internal fun Welcome(bt:Boolean, mic:Boolean, notifications:Boolean, finish:(Boolean)->Unit) {
    val motion = LocalMotion.current
    var permissions by rememberSaveable { mutableStateOf(false) }
    BackHandler(permissions) { permissions=false }
    Column(Modifier.fillMaxSize().padding(24.dp), horizontalAlignment=Alignment.CenterHorizontally) {
        AnimatedContent(permissions, Modifier.weight(1f),transitionSpec={ horizontal(if(targetState) 1 else -1, motion) },label="intro") { second ->
            Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()),verticalArrangement=Arrangement.Center,
                horizontalAlignment=Alignment.CenterHorizontally) {
                if (!second) {
                    GlyphField(Modifier.fillMaxWidth().height(170.dp))
                    Row(verticalAlignment=Alignment.CenterVertically) {
                        Icon(painterResource(R.drawable.signal),null,Modifier.size(54.dp),tint=Accent)
                        Text(" Relay",fontSize=50.sp,lineHeight=60.sp,letterSpacing=(-2).sp,fontWeight=FontWeight.Black)
                    }
                    Spacer(Modifier.height(18.dp))
                    Text(if (BuildConfig.PRACTICE) "Передавай голос в наушники и слушай текст по строкам."
                        else "Передавай голос с телефона в наушники.", textAlign = TextAlign.Center, color = Faint)
                } else {
                    Title("Разрешения")
                    for ((name, hint, ready) in listOf(Triple("Bluetooth","Выбор наушников",bt),
                        Triple("Микрофон","Передача голоса и диктофон",mic),Triple("Уведомления","Управление из шторки",notifications))) {
                        Spacer(Modifier.height(18.dp))
                        Glass(Modifier.fillMaxWidth()) { Column {
                            Text(name,fontWeight=FontWeight.Bold)
                            Detail(hint)
                            Text(if(ready) "Разрешено" else "Нет доступа",color=if(ready) Accent else Faint,fontSize=13.sp)
                        } }
                    }
                }
            }
        }
        Primary(if(!permissions) "Продолжить" else if(bt && mic && notifications) "Открыть Relay" else "Настроить разрешения") {
            if(permissions) finish(true) else permissions=true
        }
        TextButton({finish(false)}) { Text("Пропустить") }
    }
}
