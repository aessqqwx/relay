package app.relay.ui

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource as label
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.relay.R
import app.relay.bluetooth.Output
import app.relay.practice.*

internal fun clockText(ms: Int) = "%d:%02d".format(ms / 60000, ms / 1000 % 60)

@Composable
internal fun OutputChip(route: Output?, choose: () -> Unit) {
    Surface(onClick = choose, color = Plate, contentColor = Accent, shape = CircleShape) {
        Row(Modifier.heightIn(min = 48.dp).padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            ToolGlyph(Tool.Headphones)
            Text(route?.name ?: label(R.string.choose), maxLines = 1, overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f, fill = false), fontWeight = FontWeight.SemiBold)
            Icon(Icons.Default.KeyboardArrowDown, null, Modifier.size(18.dp))
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun MaterialsScreen(p: Practice, selected: Output?, choose: () -> Unit, file: (Boolean) -> Unit) {
    var renaming by rememberSaveable { mutableStateOf<String?>(null) }
    var menu by rememberSaveable { mutableStateOf<String?>(null) }
    p.catalog.firstOrNull { it.id == menu }?.let { info ->
        val sheet = androidx.compose.foundation.shape.RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp)
        ModalBottomSheet(
            onDismissRequest = { menu = null },
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
            shape = sheet, containerColor = Color.Transparent, contentColor = Paper,
            tonalElevation = 0.dp, dragHandle = null,
        ) {
            // The pane must travel with the sheet, inside Material's offset and clip.
            Column(Modifier.fillMaxWidth().frost(sheet, opacity = .84f).padding(bottom = 16.dp)) {
                BottomSheetDefaults.DragHandle(Modifier.align(Alignment.CenterHorizontally))
                Text(info.title, Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                    fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                DropdownMenuItem({ Text(label(R.string.rename)) }, { menu = null; renaming = info.id })
                DropdownMenuItem({ Text(label(R.string.pauses)) }, { menu = null; p.open(info) })
                DropdownMenuItem({ Text(label(R.string.delete),color = Coral) }, { menu = null; p.delete(info) })
            }
        }
    }
    val item = p.catalog.firstOrNull { it.id == renaming }
    if (item != null) {
        var title by rememberSaveable(item.id) { mutableStateOf(item.title) }
        RelayDialog(onDismissRequest = { renaming = null }, title = { Text(label(R.string.rename)) },
            text = { OutlinedTextField(title, { title = it.take(120) }, singleLine = true) },
            confirmButton = { TextButton({ p.rename(item,title); renaming = null }, enabled = title.isNotBlank()) { Text(label(R.string.save)) } },
            dismissButton = { TextButton({ renaming = null }) { Text(label(R.string.cancel)) } })
    }
    Column(Modifier.fillMaxSize()) {
        LazyColumn(Modifier.weight(1f).fillMaxWidth(), contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)) {
            item {
                Title(label(R.string.practice))
                Spacer(Modifier.height(12.dp))
                OutputChip(selected, choose)
            }
            item {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    ToolTile(Tool.Audio, Modifier.weight(1f), !p.saving) { file(true) }
                    ToolTile(Tool.Record, Modifier.weight(1f), !p.saving) { p.draftSource = DraftSource.Recorder }
                    ToolTile(Tool.Text, Modifier.weight(1f), !p.saving) { p.draftSource = DraftSource.Text }
                }
            }
            item {
                if (p.message != 0) Detail(label(p.message),Coral)
                Text(label(R.string.my_materials), Modifier.padding(top = 12.dp).semantics { heading() },
                    fontWeight = FontWeight.Bold, fontSize = 21.sp)
            }
            if (p.catalog.isEmpty()) item {
                Glass(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(6.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text(label(R.string.no_materials), fontWeight = FontWeight.SemiBold)
                        Detail(label(R.string.add_material))
                    }
                }
            }
            items(p.catalog, key = { it.id }) { info ->
                Row(Modifier.fillMaxWidth().frost().padding(start = 8.dp, end = 2.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    FilledIconButton({ p.open(info,selected) }, enabled = !p.saving) {
                        Icon(Icons.Default.PlayArrow,label(R.string.play_named, info.title))
                    }
                    Column(Modifier.weight(1f).clickable(enabled = !p.saving) { p.open(info) }
                        .padding(vertical = 14.dp, horizontal = 8.dp)) {
                        Text(info.title, maxLines = 1, overflow = TextOverflow.Ellipsis, fontWeight = FontWeight.Bold)
                        val count = androidx.compose.ui.res.pluralStringResource(
                            if (info.duration > 0) R.plurals.pieces else R.plurals.lines, info.count,info.count)
                        Detail(if (info.duration == 0) count else clockText(info.duration) + " · " + count)
                    }
                    IconButton({ menu = info.id }, enabled = !p.saving) {
                        Icon(Icons.Default.MoreVert,label(R.string.menu_named, info.title))
                    }
                }
            }
            item { Detail(label(R.string.player_storage)) }
        }
        if (p.deleted != null) Snackbar(Modifier.padding(horizontal = 16.dp),
            action = { TextButton(p::undoDelete) { Text(label(R.string.undo)) } }) { Text(label(R.string.removed)) }
    }
}

internal enum class Tool(val title: Int) {
    Audio(R.string.audio_tile), Record(R.string.record_tile), Text(R.string.text_tile), Headphones(R.string.headphones),
    Play(R.string.listen), Cut(R.string.cut_piece), Join(R.string.join_piece), Pause(R.string.pause), Delete(R.string.delete)
}

@Composable
internal fun ToolTile(tool: Tool, modifier: Modifier, enabled: Boolean, click: () -> Unit) {
    Surface(onClick = click, enabled = enabled, shape = CardShape, color = Color.Transparent, contentColor = Paper, modifier = modifier.frost()) {
        Column(Modifier.heightIn(min = 90.dp).padding(vertical = 12.dp, horizontal = 2.dp),
            horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
            CompositionLocalProvider(LocalContentColor provides if (!enabled) Faint.copy(.45f)
                else if (tool == Tool.Delete) Coral else Accent) { ToolGlyph(tool) }
            Spacer(Modifier.height(9.dp))
            Text(label(tool.title), fontSize = 13.sp, lineHeight = 17.sp, fontWeight = FontWeight.SemiBold,
                color = if (enabled) Paper else Faint.copy(.6f))
        }
    }
}

@Composable
private fun ToolGlyph(tool: Tool) {
    val ink = LocalContentColor.current
    Canvas(Modifier.size(24.dp)) {
        val u = size.width/24f
        fun point(x: Int,y: Int) = androidx.compose.ui.geometry.Offset(x*u,y*u)
        val cap = androidx.compose.ui.graphics.StrokeCap.Round
        val stroke = androidx.compose.ui.graphics.drawscope.Stroke(2*u,cap=cap)
        fun line(x: Int,y: Int,xx: Int,yy: Int) = drawLine(ink,point(x,y),point(xx,yy),2*u,cap)
        when(tool) {
            Tool.Audio -> listOf(3,7,10,5,8,2).forEachIndexed { i,h -> line(2+i*4,12-h,2+i*4,12+h) }
            Tool.Record -> { drawCircle(ink,10*u,style=stroke); drawCircle(ink,6*u) }
            Tool.Text -> { line(4,4,20,4); line(4,4,4,8); line(20,4,20,8); line(12,4,12,20); line(9,20,15,20) }
            Tool.Headphones -> {
                drawArc(ink,180f,180f,false,point(3,3),androidx.compose.ui.geometry.Size(18*u,18*u),style=stroke)
                line(3,12,3,18); line(21,12,21,18)
                for(x in listOf(6,18)) drawLine(ink,point(x,14),point(x,19),4*u,cap)
            }
            Tool.Play -> drawPath(androidx.compose.ui.graphics.Path().apply {
                moveTo(6*u,3*u); lineTo(21*u,12*u); lineTo(6*u,21*u); close()
            },ink)
            Tool.Cut -> {
                drawCircle(ink,3*u,point(5,6),style=stroke); drawCircle(ink,3*u,point(5,18),style=stroke)
                line(8,8,21,20); line(8,16,21,4)
            }
            Tool.Join -> {
                for (i in listOf(1,-1)) {
                    line(12+i*10,12,12+i*3,12); line(12+i*7,8,12+i*3,12); line(12+i*7,16,12+i*3,12)
                }
                line(12,4,12,20)
            }
            Tool.Pause -> { line(8,4,8,20); line(16,4,16,20) }
            Tool.Delete -> {
                line(3,6,21,6); line(9,3,15,3); line(6,6,7,21); line(18,6,17,21); line(7,21,17,21)
                line(10,10,10,17); line(14,10,14,17)
            }
        }
    }
}
