package com.whitemap.app.ui

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.tween
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableDoubleStateOf
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import com.whitemap.app.util.WorldPoint
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/**
 * 地図の視点。
 * - x, y: 画面中央に来る地点（ローカル座標、メートル）
 * - scale: 1メートルあたりのピクセル数
 * - rotation: 地図の回転（度、時計回り）。0 のとき北が上。
 */
@Stable
class MapCamera(x: Double, y: Double, scale: Float, rotation: Float = 0f) {
    var x by mutableDoubleStateOf(x)
    var y by mutableDoubleStateOf(y)
    var scale by mutableFloatStateOf(scale.coerceIn(MIN_SCALE, MAX_SCALE))
    var rotation by mutableFloatStateOf(normalizeDegrees(rotation))

    /** 北が上を向いているか（わずかなずれは無視）。 */
    val isNorthUp: Boolean get() = abs(rotation) < 0.5f

    fun screenToWorld(p: Offset, size: Size): WorldPoint {
        val (dx, dy) = unrotate((p.x - size.width / 2).toDouble(), (p.y - size.height / 2).toDouble())
        return WorldPoint(x + dx / scale, y + dy / scale)
    }

    fun worldToScreen(wx: Double, wy: Double, size: Size): Offset {
        val (sx, sy) = rotate((wx - x) * scale, (wy - y) * scale)
        return Offset((sx + size.width / 2).toFloat(), (sy + size.height / 2).toFloat())
    }

    /**
     * 指の動きを地図に反映する。centroid の下にあった地点が、拡大・回転したあとも pan だけ動いた指の下に来る。
     */
    fun transform(centroid: Offset, pan: Offset, zoom: Float, rotationDeg: Float, size: Size) {
        val anchor = screenToWorld(centroid, size)
        scale = (scale * zoom).coerceIn(MIN_SCALE, MAX_SCALE)
        rotation = normalizeDegrees(rotation + rotationDeg)
        placeAt(anchor, centroid + pan, size)
    }

    /** focus（画面座標）の下にある地点を動かさずに拡大・縮小する。 */
    fun zoomAround(focus: Offset, factor: Float, size: Size) = transform(focus, Offset.Zero, factor, 0f, size)

    /** world の地点が画面の screen の位置に来るよう、中心を動かす。 */
    private fun placeAt(world: WorldPoint, screen: Offset, size: Size) {
        val (dx, dy) = unrotate((screen.x - size.width / 2).toDouble(), (screen.y - size.height / 2).toDouble())
        x = world.x - dx / scale
        y = world.y - dy / scale
    }

    suspend fun animateTo(
        tx: Double,
        ty: Double,
        targetScale: Float = scale,
        targetRotation: Float = rotation,
        durationMillis: Int = 450,
    ) {
        val sx = x
        val sy = y
        val logStart = ln(scale)
        val logEnd = ln(targetScale.coerceIn(MIN_SCALE, MAX_SCALE))
        val r0 = rotation
        // 遠回りしないよう、-180〜180° の範囲で回す
        val dr = normalizeDegrees(targetRotation - r0)
        animate(0f, 1f, animationSpec = tween(durationMillis, easing = FastOutSlowInEasing)) { t, _ ->
            x = sx + (tx - sx) * t
            y = sy + (ty - sy) * t
            scale = exp(logStart + (logEnd - logStart) * t)
            rotation = normalizeDegrees(r0 + dr * t)
        }
    }

    /** 中心はそのままで、北が上になるよう回転を戻す。 */
    suspend fun animateNorthUp() = animateTo(x, y, targetRotation = 0f, durationMillis = 300)

    /**
     * 指定した範囲（ローカル座標の長方形）が、いまの回転のまま画面の内側（余白を除いた部分）に収まる視点を返す。
     * @return (中心 x, 中心 y, scale)
     */
    fun fit(
        minX: Double, minY: Double, maxX: Double, maxY: Double,
        size: Size, padding: Padding, maxScale: Float,
    ): Triple<Double, Double, Float> {
        val cx = (minX + maxX) / 2
        val cy = (minY + maxY) / 2
        // 回転したあとの、範囲の縦横の半分の長さ
        var halfW = 0.0
        var halfH = 0.0
        for ((wx, wy) in listOf(minX to minY, maxX to minY, minX to maxY, maxX to maxY)) {
            val (rx, ry) = rotate(wx - cx, wy - cy)
            halfW = max(halfW, abs(rx))
            halfH = max(halfH, abs(ry))
        }
        val availW = max(1f, size.width - padding.left - padding.right)
        val availH = max(1f, size.height - padding.top - padding.bottom)
        val fitScale = min(availW / (2 * max(halfW, 1e-6)), availH / (2 * max(halfH, 1e-6))).toFloat()
        val s = min(fitScale, maxScale).coerceIn(MIN_SCALE, MAX_SCALE)
        // 余白が上下・左右で違うときは、見える部分の中心に範囲の中心が来るよう、中心をずらす
        val shiftX = (padding.left - padding.right) / 2.0
        val shiftY = (padding.top - padding.bottom) / 2.0
        val (dx, dy) = unrotate(shiftX, shiftY)
        return Triple(cx - dx / s, cy - dy / s, s)
    }

    private fun rotate(dx: Double, dy: Double): Pair<Double, Double> {
        val r = Math.toRadians(rotation.toDouble())
        val c = cos(r)
        val s = sin(r)
        return (dx * c - dy * s) to (dx * s + dy * c)
    }

    private fun unrotate(dx: Double, dy: Double): Pair<Double, Double> {
        val r = Math.toRadians(rotation.toDouble())
        val c = cos(r)
        val s = sin(r)
        return (dx * c + dy * s) to (-dx * s + dy * c)
    }

    /** 画面の端からの余白（px）。 */
    data class Padding(val left: Float, val top: Float, val right: Float, val bottom: Float)

    companion object {
        /** 約 1px = 1.25km（日本列島が画面に収まる程度）。 */
        const val MIN_SCALE = 0.0008f
        /** 約 1m = 30px（路地の細部まで）。 */
        const val MAX_SCALE = 30f

        /** 角度を -180〜180° にそろえる。 */
        fun normalizeDegrees(deg: Float): Float {
            var d = deg % 360f
            if (d > 180f) d -= 360f
            if (d <= -180f) d += 360f
            return d
        }
    }
}
