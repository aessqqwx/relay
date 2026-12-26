package app.relay.ui

import androidx.annotation.StringRes
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.animation.*
import androidx.compose.foundation.clickable
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.draw.rotate
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource as label
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.relay.BuildConfig
import app.relay.R

enum class AccentTone(@StringRes val label: Int, val color: Color) {
    Sage(R.string.tone_sage, Color(0xFFA8DFBA)),
    Ice(R.string.tone_ice, Color(0xFFA1D5FF)),
    Ember(R.string.tone_ember, Color(0xFFFFB38D)),
}

data class Appearance @JvmOverloads constructor(
    val accent: AccentTone = AccentTone.Ember,
    val snow: Boolean = true,
    val motion: Boolean = true,
    val blur: Boolean = true,
    val fast: Boolean = true,
    val scale: Float = 1f,
)

@Composable
fun SettingsScreen(
    appearance: Appearance,
    onAppearance: (Appearance) -> Unit,
    onPermissions: () -> Unit,
    onPrivacy: () -> Unit,
    onSource: () -> Unit,
    setup: () -> Unit,
    school: () -> Unit,
    controls: () -> Unit,
) = Body {
    Title(label(R.string.prefs_title))
    var search by rememberSaveable { mutableStateOf("") }
    var expanded by rememberSaveable { mutableStateOf("") }
    OutlinedTextField(search,{ search=it },Modifier.fillMaxWidth(),singleLine=true,
        leadingIcon={ Icon(Icons.Default.Search,null) },placeholder={ Text("Поиск в настройках") },
        shape=RoundedCornerShape(24.dp))
    val entries = listOf(
        Triple("Начальная настройка","Повторить приветствие и выбор класса",Icons.Default.Person),
        Triple("Внешний вид","Цвет, размер текста, снег и размытие",Icons.Default.Edit),
        Triple("Производительность","Анимации и частота экрана до 120 Гц",Icons.Default.Settings),
        Triple("Разрешения","Bluetooth, микрофон, уведомления",Icons.Default.Lock),
        Triple("Конфиденциальность","Файлы и данные на устройстве",Icons.Default.Info),
        Triple("Исходный код","GitHub · Relay ${BuildConfig.VERSION_NAME}",Icons.Default.Share),
        Triple("Учёба","Оценки, расписание и справочник",Icons.Default.DateRange),
        Triple("Управление","Мини-пульт, вибрация, кнопки, батарея и XOS",Icons.Default.PlayArrow)
    )
    val matches=listOf(7,1,2,6,0,3,4,5).filter { (entries[it].first+" "+entries[it].second).contains(search.trim(),true) }
    if (matches.isEmpty()) Detail("Такой настройки нет")
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(26.dp)), verticalArrangement = Arrangement.spacedBy(3.dp)) {
        for (i in matches) {
            val (title,subtitle,icon)=entries[i]
            val opened = expanded == title
            val top = if (i == matches.first() || i == 3 || i == 6) 26.dp else 6.dp
            val bottom = if (i == matches.last() || i == 2 || i == 0) 26.dp else 6.dp
            Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(top,top,bottom,bottom)).background(Plate)) {
                Row(Modifier.fillMaxWidth().clickable {
                    when(i) {
                        0 -> setup()
                        3 -> onPermissions()
                        4 -> onPrivacy()
                        5 -> onSource()
                        6 -> school()
                        7 -> controls()
                        else -> expanded = if (opened) "" else title
                    }
                }.padding(16.dp),verticalAlignment=Alignment.CenterVertically,
                    horizontalArrangement=Arrangement.spacedBy(12.dp)) {
                    Box(Modifier.size(36.dp).background(Accent.copy(alpha = if (opened) .22f else .09f), CircleShape),
                        contentAlignment = Alignment.Center) {
                        Icon(icon, null, Modifier.size(20.dp), tint = Accent)
                    }
                    Column(Modifier.weight(1f)) {
                        Text(title,fontWeight=FontWeight.Bold)
                        Text(subtitle,color=Faint,fontSize=13.sp,lineHeight=18.sp)
                    }
                    Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight,null,Modifier.rotate(if(opened)90f else 0f),tint=Faint)
                }
                AnimatedVisibility(opened,enter=if(appearance.motion) expandVertically()+fadeIn() else EnterTransition.None,
                    exit=if(appearance.motion) shrinkVertically()+fadeOut() else ExitTransition.None) {
                    Column(Modifier.padding(16.dp),verticalArrangement=Arrangement.spacedBy(12.dp)) {
                        if(i==1) {
                            Palette(appearance,onAppearance, preview = true)
                            Detail("Размер текста · ${(appearance.scale * 100).toInt()} %")
                            Slider(appearance.scale,{ onAppearance(appearance.copy(scale=it)) },valueRange=.9f..1.2f,steps=5)
                            Setting("Снег","Анимация на фоне",appearance.snow) {
                                onAppearance(appearance.copy(snow=it,motion=it || appearance.motion))
                            }
                            Setting("Градиент и размытие","Мягкое свечение панелей",appearance.blur) {
                                onAppearance(appearance.copy(blur=it))
                            }
                        } else if (i==2) {
                            Setting("До 120 Гц","Если поддерживает экран",appearance.fast) {
                                onAppearance(appearance.copy(fast=it))
                            }
                            Setting("Анимации","Переходы и движение снега",appearance.motion) {
                                onAppearance(appearance.copy(motion=it))
                            }
                        }
                    }
                }
            }
        }
    }
    Secondary("Сбросить оформление") { onAppearance(Appearance()) }
}

@Composable
private fun InfoRow(@StringRes title: Int, @StringRes hint: Int, granted: Boolean? = null) {
    Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
        Text(label(title), fontWeight = FontWeight.Medium, fontSize = 17.sp)
        if (granted != null) {
            if (granted) Detail(label(R.string.prefs_granted), Accent)
            else Detail(label(R.string.prefs_blocked))
        }
        Detail(label(hint))
    }
}

@Composable
fun PrivacyScreen(onAppSettings: () -> Unit) = Body {
    Title(label(R.string.prefs_privacy))
    InfoRow(R.string.prefs_voice, R.string.prefs_voice_info)
    HorizontalDivider(color = Line)
    InfoRow(R.string.prefs_storage, R.string.prefs_storage_info)
    if (BuildConfig.PRACTICE) {
        HorizontalDivider(color = Line)
        InfoRow(R.string.practice, R.string.prefs_training_info)
    }
    HorizontalDivider(color = Line)
    InfoRow(R.string.prefs_external, R.string.prefs_external_info)
    Secondary(label(R.string.prefs_android), click = onAppSettings)
}

@Composable
fun PermissionsScreen(
    bluetooth: Boolean,
    microphone: Boolean,
    notifications: Boolean,
    onAppSettings: () -> Unit,
) = Body {
    Title(label(R.string.prefs_permissions))
    InfoRow(R.string.nearby, R.string.nearby_info, bluetooth)
    HorizontalDivider(color = Line)
    InfoRow(R.string.mic, R.string.mic_info, microphone)
    HorizontalDivider(color = Line)
    InfoRow(R.string.notif, R.string.notif_info, notifications)
    if (BuildConfig.PRACTICE) Detail(label(R.string.practice_access))
    Secondary(label(R.string.prefs_android), click = onAppSettings)
}

@Composable
internal fun Palette(appearance: Appearance, onAppearance: (Appearance) -> Unit, preview: Boolean = false) {
    Detail(label(R.string.prefs_accent))
    Row(Modifier.fillMaxWidth().background(Plate, RoundedCornerShape(18.dp))
        .padding(4.dp).selectableGroup()) {
        for (tone in AccentTone.entries) {
            val active = appearance.accent == tone
            Column(
                Modifier.weight(1f).clip(RoundedCornerShape(14.dp))
                    .background(if (active) tone.color.copy(alpha = 0.13f) else Color.Transparent)
                    .selectable(active, role = Role.RadioButton) { onAppearance(appearance.copy(accent = tone)) }
                    .padding(vertical = 9.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                if (preview) {
                    Column(Modifier.fillMaxWidth().padding(horizontal = 5.dp)
                        .background(Ink, RoundedCornerShape(12.dp)).padding(8.dp),
                        verticalArrangement = Arrangement.spacedBy(5.dp)) {
                        Box(Modifier.fillMaxWidth(.65f).height(5.dp).background(tone.color, CircleShape))
                        Box(Modifier.fillMaxWidth(.85f).height(3.dp).background(Faint, CircleShape))
                        Row(Modifier.fillMaxWidth().background(tone.color.copy(.16f), CircleShape).padding(3.dp),
                            horizontalArrangement = Arrangement.End) {
                            Box(Modifier.size(18.dp).background(tone.color, CircleShape), contentAlignment = Alignment.Center) {
                                if (active) Icon(Icons.Default.Check, null, Modifier.size(14.dp), tint = Ink)
                            }
                        }
                    }
                } else Box(Modifier.size(22.dp).background(tone.color, CircleShape), contentAlignment = Alignment.Center) {
                    if (active) Icon(Icons.Default.Check, null, Modifier.size(16.dp), tint = Ink)
                }
                Text(label(tone.label), fontSize = 14.sp, fontWeight = FontWeight.Medium)
            }
        }
    }
}
