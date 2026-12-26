package app.relay.ui

import androidx.annotation.StringRes
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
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
    val snow: Boolean = false,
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
) = Body {
    Title(label(R.string.prefs_title))
    Palette(appearance, onAppearance)
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Icon(Icons.Default.Settings,null,Modifier.size(20.dp),tint = Accent)
        Text("Отображение",fontWeight = FontWeight.Bold)
    }
    Glass(Modifier.fillMaxWidth()) {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Detail("Размер текста · ${(appearance.scale * 100).toInt()} %")
            androidx.compose.material3.Slider(appearance.scale, { onAppearance(appearance.copy(scale = it)) },
                valueRange = .9f..1.2f, steps = 5)
            Setting("До 120 Гц", "Если поддерживает экран", appearance.fast) {
                onAppearance(appearance.copy(fast = it))
            }
            Setting(label(R.string.prefs_motion), label(R.string.prefs_motion_hint), appearance.motion) {
                onAppearance(appearance.copy(motion = it))
            }
            Setting(label(R.string.prefs_blur), label(R.string.prefs_blur_hint), appearance.blur) {
                onAppearance(appearance.copy(blur = it))
            }
            Setting(label(R.string.prefs_snow), label(R.string.prefs_snow_hint), appearance.snow) {
                onAppearance(appearance.copy(snow = it))
            }
        }
    }
    Secondary("Сбросить оформление") { onAppearance(Appearance()) }
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Icon(Icons.Default.Lock,null,Modifier.size(20.dp),tint = Accent)
        Text("Данные и доступ",fontWeight = FontWeight.Bold)
    }
    HorizontalDivider(color = Line)
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Entry(label(R.string.prefs_permissions), label(R.string.prefs_access_hint), click = onPermissions)
        Entry(label(R.string.prefs_privacy), label(R.string.prefs_privacy_hint), click = onPrivacy)
        Entry(label(R.string.prefs_source), label(R.string.prefs_version, BuildConfig.VERSION_NAME,
            BuildConfig.BUILD_TYPE, BuildConfig.VERSION_CODE), click = onSource)
    }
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
internal fun Palette(appearance: Appearance, onAppearance: (Appearance) -> Unit) {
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
                Box(Modifier.size(22.dp).background(tone.color, CircleShape), contentAlignment = Alignment.Center) {
                    if (active) Icon(Icons.Default.Check, null, Modifier.size(16.dp), tint = Ink)
                }
                Text(label(tone.label), fontSize = 14.sp, fontWeight = FontWeight.Medium)
            }
        }
    }
}
