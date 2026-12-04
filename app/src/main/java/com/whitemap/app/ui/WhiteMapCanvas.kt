package com.whitemap.app.ui

import android.location.Location
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.unit.toSize
import com.whitemap.app.data.LandmarkEntity
import com.whitemap.app.data.PenColors
import com.whitemap.app.util.LocalProjection
import com.whitemap.app.util.RoadLayers
import com.whitemap.app.util.RoadNetwork
import com.whitemap.app.util.RoadStroke
import com.whitemap.app.util.TrackGeometry
import com.whitemap.app.util.WorldPoint
import kotlin.math.ceil
import kotlin.math.floor

object MapColors {
    val Paper = Color(0xFFFFFFFF)
    val Grid = Color(0xFFF4F4F2)
    val Ink = Color(0xFF222222)
    val InkSoft = Color(0xFF555555)
    val Me = Color(0xFF2B6CB0)
    val MeHalo = Color(0x222B6CB0)
}

/**
 * 道の見た目。地図ごとのペンの色の単線で、同じところを通った回数が多いほど濃く・少し太くなる。
 * index = 通った回数 - 1（それ以上は最後の値）。
 */
object RoadStyle {
    /**
     * 通った回数ごとに、ペンの色をどれだけ白に寄せるか（0 = ペンの色そのまま）。
     * 墨（黒）なら 0.4.0 までと同じ #5A5A5A, #383838, #1C1C1C, #000000 になる。
     */
    private val towardWhite = floatArrayOf(90 / 255f, 56 / 255f, 28 / 255f, 0f)

    /** 線の太さ（dp）。拡大・縮小しても画面上の太さは変わらない。 */
    val widthsDp = listOf(2.0f, 2.4f, 2.8f, 3.2f)

    /** ペンの色（ARGB）から、通った回数ごとの色（1 回, 2 回, 3 回, 4 回以上）を作る。 */
    fun shades(penArgb: Int): List<Color> = towardWhite.map { Color(mixWithWhite(penArgb, it)) }

    /** sRGB のまま白と混ぜる（Compose の lerp は別の色空間で混ぜるので、墨の値がずれる）。 */
    fun mixWithWhite(argb: Int, amount: Float): Int {
        fun ch(shift: Int): Int {
            val c = (argb shr shift) and 0xFF
            return (c + (255 - c) * amount + 0.5f).toInt().coerceIn(0, 255) shl shift
        }
        return (0xFF shl 24) or ch(16) or ch(8) or ch(0)
    }

    fun index(level: Int): Int = (level - 1).coerceIn(0, towardWhite.size - 1)

    /** 日記で 1 日を見ているとき：その日以外の道（薄いグレーで細く）。その日の道はペンの色で描く。 */
    val fadedColor = Color(0xFFDDDDDD)
    const val FADED_WIDTH_DP = 1.6f
    const val DAY_WIDTH_DP = 3.2f
}

/** 日記で選んだ 1 日の道と、その日の出発・到着地点。 */
class DayHighlight(val roads: RoadNetwork, val start: WorldPoint?, val end: WorldPoint?)

/**
 * 区画ごとの Path を、はじめて画面に入ったときに作って取っておく。
 * 道全体を一度に Path にすると、記録が増えるたびに画面が固まるため。
 */
private class PathCache(val layers: RoadLayers) {
    private val paths = java.util.IdentityHashMap<RoadLayers.Bucket, Path>()

    fun pathOf(bucket: RoadLayers.Bucket): Path = paths.getOrPut(bucket) {
        Path().apply {
            for (c in bucket.lines) {
                moveTo(c[0], c[1])
                var i = 2
                while (i < c.size) {
                    lineTo(c[i], c[i + 1])
                    i += 2
                }
            }
        }
    }
}

/** ペンの色ごとの濃淡を、使うたびに作らないよう取っておく。 */
private class ShadeCache(private val mapPen: Int) {
    private val cache = HashMap<Int, List<Color>>()

    fun of(color: Int): List<Color> = cache.getOrPut(color) {
        RoadStyle.shades(if (color == RoadStroke.DEFAULT_PEN) mapPen else color)
    }
}

/** 画面に見えている範囲（ローカル座標、m）。回転していても全体が入る長方形。 */
private class WorldRect(val minX: Double, val minY: Double, val maxX: Double, val maxY: Double)

private fun visibleWorld(camera: MapCamera, screen: Size, marginPx: Float): WorldRect {
    val corners = listOf(
        Offset(-marginPx, -marginPx), Offset(screen.width + marginPx, -marginPx),
        Offset(-marginPx, screen.height + marginPx), Offset(screen.width + marginPx, screen.height + marginPx),
    ).map { camera.screenToWorld(it, screen) }
    return WorldRect(corners.minOf { it.x }, corners.minOf { it.y }, corners.maxOf { it.x }, corners.maxOf { it.y })
}

/** 見えている区画の線だけを、いまの縮尺に合った細かさで描く。 */
private inline fun DrawScope.drawRoads(
    cache: PathCache,
    scale: Float,
    view: WorldRect,
    styleOf: (level: Int, color: Int) -> Pair<Color, Stroke>,
) {
    val lod = cache.layers.lodFor(scale)
    for (bucket in lod.buckets) {
        if (!bucket.intersects(view.minX, view.minY, view.maxX, view.maxY)) continue
        val (color, stroke) = styleOf(bucket.level, bucket.color)
        drawPath(cache.pathOf(bucket), color, style = stroke)
    }
}

@Composable
fun WhiteMapCanvas(
    camera: MapCamera,
    roads: RoadNetwork,
    landmarks: List<LandmarkEntity>,
    projection: LocalProjection?,
    currentLocation: Location?,
    highlight: DayHighlight?,
    onUserGesture: () -> Unit,
    onLongPress: (WorldPoint) -> Unit,
    onLandmarkTap: (LandmarkEntity) -> Unit,
    modifier: Modifier = Modifier,
    /** ペンの色（ARGB）。変えても道の組み立て直しや Path の作り直しは起きず、描く色だけが変わる。 */
    penColor: Int = PenColors.INK.argb,
) {
    // 道の Path は、画面に入った区画の分だけ必要になったときに作る
    val roadCache = remember(roads) { PathCache(roads.layers) }
    val dayCache = remember(highlight) { highlight?.let { PathCache(it.roads.layers) } }
    // ペンの色ごとの濃淡（4 段階）。地図のペン（DEFAULT_PEN）は penColor で描く
    val shades = remember(penColor) { ShadeCache(penColor) }
    val textMeasurer = rememberTextMeasurer()
    val labelStyle = remember {
        TextStyle(color = MapColors.Ink, fontSize = 12.sp, fontWeight = FontWeight.Medium)
    }
    val labels = remember(landmarks) {
        landmarks.associate { it.id to textMeasurer.measure(it.name, labelStyle) }
    }

    val currentLandmarks by rememberUpdatedState(landmarks)
    val currentProjection by rememberUpdatedState(projection)
    val gestureCallback by rememberUpdatedState(onUserGesture)
    val longPressCallback by rememberUpdatedState(onLongPress)
    val landmarkTapCallback by rememberUpdatedState(onLandmarkTap)

    Canvas(
        modifier = modifier
            .pointerInput(camera) {
                detectMapGestures { centroid, pan, zoom, rotation ->
                    gestureCallback()
                    camera.transform(centroid, pan, zoom, rotation, size.toSize())
                }
            }
            .pointerInput(camera) {
                detectTapGestures(
                    onDoubleTap = { p ->
                        gestureCallback()
                        camera.zoomAround(p, 2f, size.toSize())
                    },
                    onLongPress = { p -> longPressCallback(camera.screenToWorld(p, size.toSize())) },
                    onTap = { p ->
                        val proj = currentProjection ?: return@detectTapGestures
                        val s = size.toSize()
                        val hitRadius = 28.dp.toPx()
                        currentLandmarks
                            .map { it to (camera.worldToScreen(proj.x(it.lon), proj.y(it.lat), s) - p).getDistance() }
                            .filter { it.second < hitRadius }
                            .minByOrNull { it.second }
                            ?.let { landmarkTapCallback(it.first) }
                    },
                )
            },
    ) {
        drawRect(MapColors.Paper)

        // --- 方眼と道（地図といっしょに拡大・回転する） ---
        val s = camera.scale
        withTransform({
            translate(size.width / 2, size.height / 2)
            rotate(camera.rotation, pivot = Offset.Zero)
            scale(s, s, pivot = Offset.Zero)
            translate(-camera.x.toFloat(), -camera.y.toFloat())
        }) {
            drawGrid(camera)
            val round = { widthDp: Float ->
                Stroke(width = widthDp.dp.toPx() / s, cap = StrokeCap.Round, join = StrokeJoin.Round)
            }
            // 線の太さの分だけ広めに見る（画面の端で線が途切れないように）
            val view = visibleWorld(camera, size, marginPx = 8.dp.toPx())
            if (dayCache == null) {
                // ペンの色の単線。何度も通ったところほど濃く
                val widths = RoadStyle.widthsDp.map { round(it) }
                drawRoads(roadCache, s, view) { level, color ->
                    val i = RoadStyle.index(level)
                    shades.of(color)[i] to widths[i]
                }
            } else {
                // 日記：これまでの地図は薄く残し、その日の道だけをはっきり
                val faded = RoadStyle.fadedColor to round(RoadStyle.FADED_WIDTH_DP)
                val dayStroke = round(RoadStyle.DAY_WIDTH_DP)
                drawRoads(roadCache, s, view) { _, _ -> faded }
                // その日の道は、それぞれのペンのいちばん濃い色で
                drawRoads(dayCache, s, view) { _, color -> shades.of(color).last() to dayStroke }
            }
        }

        // --- その日の出発（白丸）と到着（黒丸） ---
        if (highlight != null) {
            highlight.start?.let {
                val p = camera.worldToScreen(it.x, it.y, size)
                drawCircle(MapColors.Ink, radius = 6.dp.toPx(), center = p)
                drawCircle(Color.White, radius = 4.dp.toPx(), center = p)
            }
            highlight.end?.let {
                val p = camera.worldToScreen(it.x, it.y, size)
                drawCircle(Color.White, radius = 7.dp.toPx(), center = p)
                drawCircle(MapColors.Ink, radius = 5.dp.toPx(), center = p)
            }
        }

        if (projection == null) return@Canvas

        // --- 目印 ---
        for (lm in landmarks) {
            val p = camera.worldToScreen(projection.x(lm.lon), projection.y(lm.lat), size)
            if (p.x < -200 || p.y < -200 || p.x > size.width + 200 || p.y > size.height + 200) continue
            drawCircle(Color.White, radius = 7.dp.toPx(), center = p)
            drawCircle(MapColors.Ink, radius = 5.dp.toPx(), center = p)
            val layout = labels[lm.id] ?: continue
            if (layout.size.width == 0) continue
            val topLeft = Offset(p.x - layout.size.width / 2f, p.y + 9.dp.toPx())
            val pad = 3.dp.toPx()
            drawRoundRect(
                Color.White.copy(alpha = 0.85f),
                topLeft = topLeft - Offset(pad, pad / 2),
                size = Size(layout.size.width + pad * 2, layout.size.height + pad),
                cornerRadius = CornerRadius(pad, pad),
            )
            drawText(layout, topLeft = topLeft)
        }

        // --- 現在地 ---
        if (currentLocation != null) {
            val p = camera.worldToScreen(
                projection.x(currentLocation.longitude), projection.y(currentLocation.latitude), size,
            )
            val accPx = currentLocation.accuracy * camera.scale
            if (accPx > 10.dp.toPx()) drawCircle(MapColors.MeHalo, radius = accPx, center = p)
            drawCircle(Color.White, radius = 9.dp.toPx(), center = p)
            drawCircle(MapColors.Me, radius = 6.dp.toPx(), center = p)
        }
    }
}

/**
 * ほとんど見えないくらいの方眼。真っ白な紙の上でも、動かしたり回したりしていることが分かるように。
 * 地図の座標（メートル）で描くので、回転すると方眼も一緒に回る。
 */
private fun DrawScope.drawGrid(camera: MapCamera) {
    val scale = camera.scale
    // DrawScope の size は変換前の画面の大きさ
    val screen = size
    val spacingM = TrackGeometry.niceDistance(160.dp.toPx() / scale.toDouble())
    if (spacingM * scale < 8f) return
    // 画面の四隅が地図のどこに当たるかから、描く範囲を決める
    val corners = listOf(
        Offset.Zero, Offset(screen.width, 0f), Offset(0f, screen.height), Offset(screen.width, screen.height),
    ).map { camera.screenToWorld(it, screen) }
    val minX = floor(corners.minOf { it.x } / spacingM) * spacingM
    val maxX = ceil(corners.maxOf { it.x } / spacingM) * spacingM
    val minY = floor(corners.minOf { it.y } / spacingM) * spacingM
    val maxY = ceil(corners.maxOf { it.y } / spacingM) * spacingM
    val stroke = 1.dp.toPx() / scale
    var gx = minX
    while (gx <= maxX) {
        drawLine(MapColors.Grid, Offset(gx.toFloat(), minY.toFloat()), Offset(gx.toFloat(), maxY.toFloat()), stroke)
        gx += spacingM
    }
    var gy = minY
    while (gy <= maxY) {
        drawLine(MapColors.Grid, Offset(minX.toFloat(), gy.toFloat()), Offset(maxX.toFloat(), gy.toFloat()), stroke)
        gy += spacingM
    }
}
