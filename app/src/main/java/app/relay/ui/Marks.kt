package app.relay.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.relay.school.*
import kotlin.math.roundToInt

@Composable
internal fun Marks(subjects: List<String>) {
    val prefs = LocalContext.current.getSharedPreferences("school",0)
    var scale by remember { mutableIntStateOf(prefs.getInt("scale",5)) }
    val quarter = prefs.getInt("quarter",0)
    val grade = prefs.getInt("class",9)
    var chosen by rememberSaveable { mutableStateOf("") }
    fun key(name: String) = "marks.$grade.$quarter.$scale.$name"
    fun load(name: String) = prefs.getString(key(name),"").orEmpty().split(",").mapNotNull { item ->
        val n = item.substringBefore('/').toIntOrNull() ?: return@mapNotNull null
        Mark(n,item.substringAfter('/').toIntOrNull() ?: 1)
    }
    BackHandler(chosen.isNotBlank()) { chosen = "" }
    if (chosen.isBlank()) {
        Detail("$grade класс   /   ${quarter+1} четверть   ·   Выбери предмет")
        Options(listOf("5 баллов","12 баллов"),if(scale == 5) 0 else 1) {
            scale = if (it==0) 5 else 12
            prefs.edit().putInt("scale",scale).apply()
        }
        LazyColumn(verticalArrangement=Arrangement.spacedBy(8.dp)) {
            items(subjects.distinct()) { name ->
                val data = load(name)
                Surface({ chosen=name },shape=RoundedCornerShape(22.dp),color=Ink,border=BorderStroke(1.dp,Accent.copy(.4f))) {
                    Row(Modifier.fillMaxWidth().padding(16.dp),verticalAlignment=Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(name,color=Paper,fontWeight=FontWeight.Bold)
                            Detail(if(data.isEmpty()) "Добавить оценки" else "Оценок · ${data.size}")
                        }
                        Text(average(data)?.let { "%.2f".format(it) } ?: "+",color=Accent,fontSize=22.sp)
                    }
                }
            }
        }
        return
    }
    var data by remember(chosen) { mutableStateOf(load(chosen)) }
    var weight by remember { mutableIntStateOf(1) }
    var target by remember { mutableStateOf(if (scale==5) "4,5" else "10") }
    val mean = average(data)
    fun save(new: List<Mark>) {
        data = new
        prefs.edit().putString(key(chosen),new.joinToString(",") { "${it.grade}/${it.weight}" }).apply()
    }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()),verticalArrangement=Arrangement.spacedBy(12.dp)) {
        Row(verticalAlignment=Alignment.CenterVertically) {
            BackButton { chosen="" }
            Text(chosen, fontWeight=FontWeight.Bold,fontSize=20.sp)
        }
        Row(Modifier.fillMaxWidth().border(1.dp,Accent,RoundedCornerShape(24.dp)).padding(18.dp),
            verticalAlignment=Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Detail("СРЕДНИЙ БАЛЛ")
                Text(mean?.let { "%.2f".format(it) } ?: "—",fontWeight=FontWeight.Bold,color=Accent,fontSize=44.sp,lineHeight=50.sp)
                Detail("Оценок · ${data.size}")
            }
            Column(horizontalAlignment=Alignment.CenterHorizontally) {
                Box(Modifier.size(62.dp).border(1.dp,Accent,CircleShape),contentAlignment=Alignment.Center) {
                    Text(mean?.roundToInt()?.toString() ?: "—",color=Accent,fontSize=26.sp)
                }
                Detail("Округл.")
            }
        }
        if (data.isNotEmpty()) {
            Detail("Нажми на оценку, чтобы удалить")
            androidx.compose.foundation.lazy.LazyRow(horizontalArrangement=Arrangement.spacedBy(6.dp),reverseLayout=true) {
                items(data.size) { i ->
                    val n = data.lastIndex-i
                    val item = data[n]
                    OutlinedButton({save(data.filterIndexed { idx,_ -> idx!=n })},contentPadding=PaddingValues(10.dp)) {
                        Text(if(item.weight==1) "${item.grade}" else "${item.grade} ×${item.weight}")
                    }
                }
            }
        }
        Detail("Вес новой оценки")
        Options((1..4).map { "×$it" },weight-1) { weight=it+1 }
        Detail("Добавить оценку   ·   под кнопкой новый средний")
        for (row in (scale downTo 1).toList().chunked(if(scale==5) 5 else 4)) {
            Row(horizontalArrangement=Arrangement.spacedBy(5.dp)) {
                for (n in row) {
                    val mark=Mark(n,weight)
                    Column(Modifier.weight(1f),horizontalAlignment=Alignment.CenterHorizontally) {
                        Button({save(data+mark)},contentPadding=PaddingValues(0.dp),modifier=Modifier.fillMaxWidth()) { Text("+$n") }
                        Text("%.2f".format(average(data+mark)),fontSize=12.sp,color=Faint)
                    }
                }
            }
        }
        OutlinedTextField(target,{ target=it.take(5) },Modifier.fillMaxWidth(),singleLine=true,label={Text("Цель · точный средний балл")})
        val goal=target.replace(',','.').toDoubleOrNull()
        if (goal!=null && goal in 1.0..scale.toDouble()) {
            val count=need(data,goal,scale,weight)
            Detail(when(count) {
                null -> "После более низкой оценки точный максимум уже недостижим."
                0 -> "Цель достигнута"
                else -> "Нужно получить $scale с весом ×$weight ещё $count раз."
            },Accent)
        } else Detail("Введи число от 1 до $scale",Coral)
        Spacer(Modifier.height(20.dp))
    }
}
