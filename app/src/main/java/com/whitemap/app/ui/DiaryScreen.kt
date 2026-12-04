package com.whitemap.app.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ChevronLeft
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.EditNote
import androidx.compose.material.icons.outlined.Palette
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.whitemap.app.util.DiaryDay
import com.whitemap.app.util.TrackGeometry
import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/** 日記の日付や時刻の表示。 */
object DiaryFormat {
    private val dayOfYear = DateTimeFormatter.ofPattern("M月d日（E）", Locale.JAPAN)
    private val fullDay = DateTimeFormatter.ofPattern("yyyy年M月d日（E）", Locale.JAPAN)
    private val month = DateTimeFormatter.ofPattern("yyyy年M月", Locale.JAPAN)
    private val clock = DateTimeFormatter.ofPattern("H:mm", Locale.JAPAN)

    fun date(date: LocalDate, today: LocalDate): String {
        val base = if (date.year == today.year) dayOfYear.format(date) else fullDay.format(date)
        return when (date) {
            today -> "今日 · $base"
            today.minusDays(1) -> "昨日 · $base"
            else -> base
        }
    }

    fun month(ym: YearMonth): String = month.format(ym)

    fun timeRange(first: Long, last: Long, zone: ZoneId): String {
        val a = clock.format(Instant.ofEpochMilli(first).atZone(zone))
        val b = clock.format(Instant.ofEpochMilli(last).atZone(zone))
        return if (a == b) a else "$a〜$b"
    }

    fun summary(day: DiaryDay, zone: ZoneId): String =
        "${TrackGeometry.formatDistance(day.meters)} · ${timeRange(day.firstTime, day.lastTime, zone)}"
}

/** 日記の一覧。記録のある日を新しい順に並べる。 */
@Composable
fun DiaryList(
    days: List<DiaryDay>,
    notes: Map<LocalDate, String>,
    onOpen: (LocalDate) -> Unit,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
    zone: ZoneId = ZoneId.systemDefault(),
    today: LocalDate = LocalDate.now(zone),
) {
    Surface(modifier.fillMaxSize(), color = Color.White) {
        Column(Modifier.safeDrawingPadding()) {
            Row(
                Modifier.fillMaxWidth().padding(start = 20.dp, end = 8.dp, top = 8.dp, bottom = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("日記", style = MaterialTheme.typography.titleLarge, color = MapColors.Ink)
                Spacer(Modifier.width(10.dp))
                Text("${days.size} 日分", style = MaterialTheme.typography.bodySmall, color = MapColors.InkSoft)
                Spacer(Modifier.weight(1f))
                IconButton(onClick = onClose) { Icon(Icons.Filled.Close, contentDescription = "とじる") }
            }
            if (days.isEmpty()) {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Text(
                        "まだ記録がありません。\n「道をつくる」で出かけると、\nその日の道がここに残ります。",
                        color = Color(0xFF9A9A9A),
                        fontSize = 15.sp,
                        lineHeight = 24.sp,
                        textAlign = TextAlign.Center,
                    )
                }
                return@Column
            }
            val rows = remember(days) {
                buildList {
                    var lastMonth: YearMonth? = null
                    for (day in days) {
                        val ym = YearMonth.from(day.date)
                        if (ym != lastMonth) add(DiaryRow.Month(ym))
                        add(DiaryRow.Day(day))
                        lastMonth = ym
                    }
                }
            }
            LazyColumn(contentPadding = PaddingValues(bottom = 24.dp)) {
                items(rows, key = { it.key }) { row ->
                    when (row) {
                        is DiaryRow.Month -> Text(
                            DiaryFormat.month(row.ym),
                            modifier = Modifier.padding(start = 20.dp, top = 20.dp, bottom = 6.dp),
                            style = MaterialTheme.typography.labelLarge,
                            color = MapColors.InkSoft,
                        )
                        is DiaryRow.Day -> {
                            DiaryDayRow(row.day, notes[row.day.date], zone, today, onClick = { onOpen(row.day.date) })
                            HorizontalDivider(Modifier.padding(start = 100.dp), color = Color(0xFFF0F0F0))
                        }
                    }
                }
            }
        }
    }
}

private sealed interface DiaryRow {
    val key: String

    data class Month(val ym: YearMonth) : DiaryRow {
        override val key = "m$ym"
    }

    data class Day(val day: DiaryDay) : DiaryRow {
        override val key = "d${day.date}"
    }
}

@Composable
private fun DiaryDayRow(day: DiaryDay, note: String?, zone: ZoneId, today: LocalDate, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 20.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        RouteThumbnail(day, Modifier.size(64.dp))
        Spacer(Modifier.width(16.dp))
        Column(Modifier.weight(1f)) {
            Text(
                DiaryFormat.date(day.date, today),
                style = MaterialTheme.typography.titleMedium,
                color = MapColors.Ink,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.height(2.dp))
            Text(DiaryFormat.summary(day, zone), style = MaterialTheme.typography.bodyMedium, color = MapColors.InkSoft)
            Text("旅 ${day.trips} 回", style = MaterialTheme.typography.bodySmall, color = MapColors.InkSoft)
            if (!note.isNullOrBlank()) {
                Spacer(Modifier.height(4.dp))
                NoteText(note, maxLines = 2)
            }
        }
        Icon(Icons.Filled.ChevronRight, contentDescription = null, tint = Color(0xFFBBBBBB))
    }
}

/** その日の軌跡の形を小さく描く。 */
@Composable
fun RouteThumbnail(day: DiaryDay, modifier: Modifier = Modifier) {
    Canvas(
        modifier
            .clip(RoundedCornerShape(10.dp))
            .background(Color.White)
            .border(1.dp, Color(0xFFE6E6E6), RoundedCornerShape(10.dp))
    ) {
        val pad = 8.dp.toPx()
        val side = size.minDimension - pad * 2
        val origin = Offset((size.width - side) / 2, (size.height - side) / 2)
        val path = Path()
        for (run in day.thumbnail) {
            path.moveTo(origin.x + run[0] * side, origin.y + run[1] * side)
            var i = 0
            while (i < run.size) {
                path.lineTo(origin.x + run[i] * side, origin.y + run[i + 1] * side)
                i += 2
            }
        }
        drawPath(
            path, MapColors.Ink,
            style = Stroke(width = 1.6.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round),
        )
    }
}

/** 日記で 1 日を見ているときに、画面の上に出すカード。 */
@Composable
fun DayCard(
    day: DiaryDay,
    note: String?,
    onEditNote: () -> Unit,
    onRecolor: () -> Unit,
    onOlder: (() -> Unit)?,
    onNewer: (() -> Unit)?,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
    zone: ZoneId = ZoneId.systemDefault(),
    today: LocalDate = LocalDate.now(zone),
) {
    Surface(modifier, shape = RoundedCornerShape(14.dp), color = Color.White.copy(alpha = 0.95f), shadowElevation = 2.dp) {
        Column {
            Row(Modifier.padding(horizontal = 2.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = { onOlder?.invoke() }, enabled = onOlder != null) {
                    Icon(Icons.Filled.ChevronLeft, contentDescription = "前の日")
                }
                Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(
                        DiaryFormat.date(day.date, today),
                        style = MaterialTheme.typography.titleMedium,
                        color = MapColors.Ink,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        DiaryFormat.summary(day, zone) + " · 旅 ${day.trips} 回",
                        style = MaterialTheme.typography.bodySmall,
                        color = MapColors.InkSoft,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                IconButton(onClick = { onNewer?.invoke() }, enabled = onNewer != null) {
                    Icon(Icons.Filled.ChevronRight, contentDescription = "次の日")
                }
                Box(Modifier.width(1.dp).height(28.dp).background(Color(0xFFEAEAEA)))
                IconButton(onClick = onRecolor) {
                    Icon(Icons.Outlined.Palette, contentDescription = "この日の道の色を塗りかえる", tint = MapColors.InkSoft)
                }
                IconButton(onClick = onClose) { Icon(Icons.Filled.Close, contentDescription = "日記をとじる") }
            }
            HorizontalDivider(Modifier.padding(horizontal = 14.dp), color = Color(0xFFF0F0F0))
            // 一言メモ。押すと書ける
            Row(
                Modifier
                    .fillMaxWidth()
                    .clickable(onClickLabel = "一言メモを書く", onClick = onEditNote)
                    .padding(start = 16.dp, end = 14.dp, top = 10.dp, bottom = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (note.isNullOrBlank()) {
                    Icon(
                        Icons.Outlined.EditNote, contentDescription = null,
                        tint = Color(0xFF9A9A9A), modifier = Modifier.size(20.dp),
                    )
                    Spacer(Modifier.width(8.dp))
                    Text("一言メモを書く", style = MaterialTheme.typography.bodyMedium, color = Color(0xFF9A9A9A))
                } else {
                    Box(Modifier.weight(1f)) { NoteText(note, maxLines = 3) }
                    Spacer(Modifier.width(8.dp))
                    Icon(
                        Icons.Outlined.Edit, contentDescription = "メモを書きなおす",
                        tint = Color(0xFFAAAAAA), modifier = Modifier.size(18.dp),
                    )
                }
            }
        }
    }
}

/** 一言メモ。手書きのメモのように、左に細い線を引いて添える。 */
@Composable
fun NoteText(note: String, maxLines: Int, modifier: Modifier = Modifier) {
    Row(modifier.height(IntrinsicSize.Min)) {
        Box(Modifier.width(2.dp).fillMaxHeight().background(Color(0xFFD8D8D8), RoundedCornerShape(1.dp)))
        Spacer(Modifier.width(8.dp))
        Text(
            note,
            style = MaterialTheme.typography.bodyMedium,
            color = MapColors.Ink,
            maxLines = maxLines,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/** 一言メモを書くダイアログ。空にして保存すると消える。 */
@Composable
fun NoteDialog(
    date: LocalDate,
    initial: String,
    onSave: (String) -> Unit,
    onDismiss: () -> Unit,
    maxLength: Int,
    today: LocalDate = LocalDate.now(),
) {
    var text by rememberSaveable(date) { mutableStateOf(initial) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(DiaryFormat.date(date, today), style = MaterialTheme.typography.titleMedium) },
        text = {
            Column {
                OutlinedTextField(
                    value = text,
                    onValueChange = { text = it.replace('\n', ' ').take(maxLength) },
                    placeholder = { Text("例：川沿いの銀杏が黄色かった") },
                    maxLines = 3,
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                    keyboardActions = KeyboardActions(onDone = { onSave(text) }),
                    modifier = Modifier.fillMaxWidth(),
                )
                Text(
                    "${text.length} / $maxLength",
                    style = MaterialTheme.typography.bodySmall,
                    color = MapColors.InkSoft,
                    textAlign = TextAlign.End,
                    modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
                )
            }
        },
        confirmButton = { TextButton(onClick = { onSave(text) }) { Text("保存") } },
        dismissButton = {
            Row {
                if (initial.isNotBlank()) {
                    TextButton(onClick = { onSave("") }) { Text("消す", color = Color(0xFFC04040)) }
                }
                TextButton(onClick = onDismiss) { Text("やめる") }
            }
        },
    )
}
