package com.whitemap.app.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.whitemap.app.data.MapEntity
import com.whitemap.app.data.PenColors

/** ペンの色の小さな丸。 */
@Composable
fun PenDot(color: Int, modifier: Modifier = Modifier, size: Dp = 10.dp) {
    Box(modifier.size(size).background(Color(color), CircleShape))
}

/**
 * 地図の一覧（色の点＋名前）。押すとその地図に切りかわる。
 * 鉛筆で名前と色を変えられ、いちばん下から新しい地図を作れる。
 */
@Composable
fun MapListDialog(
    maps: List<MapEntity>,
    selectedId: Long?,
    onSelect: (MapEntity) -> Unit,
    onEdit: (MapEntity) -> Unit,
    onCreate: () -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("地図をえらぶ", style = MaterialTheme.typography.titleMedium) },
        text = {
            Column(Modifier.heightIn(max = 420.dp).verticalScroll(rememberScrollState())) {
                for (map in maps) {
                    val selected = map.id == selectedId
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .selectable(selected = selected, role = Role.RadioButton, onClick = { onSelect(map) })
                            .padding(vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        PenDot(map.color, Modifier.padding(start = 4.dp), size = 14.dp)
                        Spacer(Modifier.width(14.dp))
                        Text(
                            map.name,
                            style = MaterialTheme.typography.bodyLarge,
                            color = MapColors.Ink,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f),
                        )
                        if (selected) {
                            Icon(Icons.Filled.Check, contentDescription = "えらんでいる地図", tint = MapColors.Ink)
                        }
                        IconButton(onClick = { onEdit(map) }) {
                            Icon(
                                Icons.Outlined.Edit, contentDescription = "「${map.name}」を編集",
                                tint = Color(0xFF8A8A8A), modifier = Modifier.size(20.dp),
                            )
                        }
                    }
                }
                HorizontalDivider(Modifier.padding(vertical = 4.dp), color = Color(0xFFEEEEEE))
                Row(
                    Modifier.fillMaxWidth().clickable(onClick = onCreate).padding(vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(Icons.Filled.Add, contentDescription = null, tint = MapColors.InkSoft, modifier = Modifier.size(22.dp))
                    Spacer(Modifier.width(10.dp))
                    Text("新しい地図", style = MaterialTheme.typography.bodyLarge, color = MapColors.InkSoft)
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("とじる") } },
    )
}

/** 地図を作る（[map] が null）か、名前と色を変える。 */
@Composable
fun MapEditDialog(
    map: MapEntity?,
    canDelete: Boolean,
    /** 新しく作るときに、はじめに選んでおく色。 */
    newColor: Int,
    onSave: (name: String, color: Int) -> Unit,
    onDelete: () -> Unit,
    onDismiss: () -> Unit,
) {
    var name by rememberSaveable(map?.id) { mutableStateOf(map?.name.orEmpty()) }
    var color by rememberSaveable(map?.id) {
        mutableIntStateOf(map?.color ?: newColor)
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (map == null) "新しい地図" else "地図の名前と色", style = MaterialTheme.typography.titleMedium) },
        text = {
            Column {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it.replace('\n', ' ').take(MAP_NAME_MAX_LENGTH) },
                    label = { Text("名前") },
                    placeholder = { Text("例：旅行、通勤") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                    modifier = Modifier.fillMaxWidth(),
                )
                Spacer(Modifier.height(16.dp))
                Text(
                    "ペンの色 · ${PenColors.nameOf(color) ?: ""}",
                    style = MaterialTheme.typography.labelLarge,
                    color = MapColors.InkSoft,
                )
                Spacer(Modifier.height(8.dp))
                PenPalette(selected = color, onSelect = { color = it })
                Spacer(Modifier.height(12.dp))
                PenPreview(color)
            }
        },
        confirmButton = {
            TextButton(onClick = { onSave(name, color) }, enabled = name.isNotBlank()) {
                Text(if (map == null) "作る" else "保存")
            }
        },
        dismissButton = {
            Row {
                if (map != null && canDelete) {
                    TextButton(onClick = onDelete) { Text("消す", color = Color(0xFFC04040)) }
                }
                TextButton(onClick = onDismiss) { Text("やめる") }
            }
        },
    )
}

/** ペンの色を選ぶ丸の列。 */
@Composable
fun PenPalette(selected: Int, onSelect: (Int) -> Unit, modifier: Modifier = Modifier) {
    Row(modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        for (pen in PenColors.all) {
            val isSelected = pen.argb == selected
            Box(
                Modifier
                    .size(32.dp)
                    .clip(CircleShape)
                    .selectable(selected = isSelected, role = Role.RadioButton, onClick = { onSelect(pen.argb) })
                    .semantics { contentDescription = pen.name }
                    .border(2.dp, if (isSelected) Color(pen.argb) else Color.Transparent, CircleShape)
                    .padding(4.dp)
                    .background(Color(pen.argb), CircleShape),
            )
        }
    }
}

/** 選んだ色で、通った回数ごとの線の濃さを見せる（左から 1 回, 2 回, 3 回, 4 回以上）。 */
@Composable
private fun PenPreview(color: Int) {
    val shades = remember(color) { RoadStyle.shades(color) }
    Canvas(
        Modifier
            .fillMaxWidth()
            .height(28.dp)
            .background(MapColors.Paper, RoundedCornerShape(6.dp))
            .border(1.dp, Color(0xFFEEEEEE), RoundedCornerShape(6.dp))
    ) {
        val n = shades.size
        val gap = 10.dp.toPx()
        val w = (size.width - gap * (n + 1)) / n
        for (i in 0 until n) {
            val x = gap + i * (w + gap)
            drawLine(
                shades[i], Offset(x, size.height / 2), Offset(x + w, size.height / 2),
                strokeWidth = RoadStyle.widthsDp[i].dp.toPx(), cap = StrokeCap.Round,
            )
        }
    }
}

/** 地図を消す前の確認。 */
@Composable
fun DeleteMapDialog(map: MapEntity, trips: Int, landmarks: Int, onConfirm: () -> Unit, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("「${map.name}」を消しますか？") },
        text = {
            Text(
                "この地図の旅 $trips 回と目印 $landmarks 個も、いっしょに消えます。元に戻せません。\n" +
                    "（日記のメモは残ります）"
            )
        },
        confirmButton = { TextButton(onClick = onConfirm) { Text("消す", color = Color(0xFFC04040)) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("やめる") } },
    )
}

/**
 * ペンを持ち替えるボタン。いま持っているペンの色の丸で、押すとパレットが出る。
 * 記録中に持ち替えると、そこから先の道がその色になる。
 */
@Composable
fun PenButton(pen: Int, mapColor: Int, onChoose: (Int) -> Unit, modifier: Modifier = Modifier) {
    var open by remember { mutableStateOf(false) }
    Box(modifier) {
        Surface(
            onClick = { open = true },
            shape = CircleShape,
            color = Color.White,
            shadowElevation = 3.dp,
            modifier = Modifier.size(48.dp).semantics { contentDescription = "ペンを持ちかえる" },
        ) {
            Box(contentAlignment = Alignment.Center) {
                Box(
                    Modifier
                        .size(26.dp)
                        .border(1.dp, Color(0xFFE0E0E0), CircleShape)
                        .padding(3.dp)
                        .background(Color(pen), CircleShape),
                )
            }
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            Column(Modifier.padding(horizontal = 16.dp, vertical = 8.dp).width(280.dp)) {
                Text(
                    "ペン · ${PenColors.nameOf(pen) ?: ""}" + if (pen == mapColor) "（この地図の色）" else "",
                    style = MaterialTheme.typography.labelLarge,
                    color = MapColors.InkSoft,
                )
                Spacer(Modifier.height(10.dp))
                PenPalette(selected = pen, onSelect = { onChoose(it); open = false })
                Spacer(Modifier.height(8.dp))
                Text(
                    "記録の途中でも持ちかえられます。同じ道を違う色で通ったときは、最後に通った色になります。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MapColors.InkSoft,
                )
            }
        }
    }
}

/** 日記の 1 日の道を、選んだペンの色に塗りかえる。 */
@Composable
fun RecolorDayDialog(
    date: java.time.LocalDate,
    mapColor: Int,
    onRecolor: (Int) -> Unit,
    onDismiss: () -> Unit,
) {
    var color by rememberSaveable(date) { mutableIntStateOf(mapColor) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("この日の道の色", style = MaterialTheme.typography.titleMedium) },
        text = {
            Column {
                Text(
                    "${DiaryFormat.date(date, java.time.LocalDate.now())} にこの地図で記録した道を、すべてこの色にします。",
                    style = MaterialTheme.typography.bodyMedium,
                )
                Spacer(Modifier.height(16.dp))
                Text(
                    "ペンの色 · ${PenColors.nameOf(color) ?: ""}" + if (color == mapColor) "（この地図の色）" else "",
                    style = MaterialTheme.typography.labelLarge,
                    color = MapColors.InkSoft,
                )
                Spacer(Modifier.height(8.dp))
                PenPalette(selected = color, onSelect = { color = it })
                Spacer(Modifier.height(12.dp))
                PenPreview(color)
            }
        },
        confirmButton = { TextButton(onClick = { onRecolor(color) }) { Text("塗りかえる") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("やめる") } },
    )
}
