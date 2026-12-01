package com.whitemap.app.ui

import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateCentroid
import androidx.compose.foundation.gestures.calculateCentroidSize
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateRotation
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.PointerInputScope
import androidx.compose.ui.input.pointer.positionChanged
import kotlin.math.PI
import kotlin.math.abs

/**
 * 回転を始めるのに必要なひねりの角度（度）。
 * 拡大・縮小するつもりの指の動きで、地図が少しずつ傾いてしまわないようにする。
 */
const val ROTATION_START_THRESHOLD_DEG = 12f

/**
 * 1本指で移動、2本指で拡大・縮小と回転。
 * detectTransformGestures とほぼ同じだが、回転は 1 回のジェスチャーの中で
 * [ROTATION_START_THRESHOLD_DEG] 以上ひねってから効き始める。
 */
suspend fun PointerInputScope.detectMapGestures(
    onGesture: (centroid: Offset, pan: Offset, zoom: Float, rotation: Float) -> Unit,
) {
    awaitEachGesture {
        var zoomSinceStart = 1f
        var rotationSinceStart = 0f
        var panSinceStart = Offset.Zero
        var pastTouchSlop = false
        var rotating = false
        val touchSlop = viewConfiguration.touchSlop

        awaitFirstDown(requireUnconsumed = false)
        do {
            val event = awaitPointerEvent()
            val canceled = event.changes.any { it.isConsumed }
            if (!canceled) {
                val zoomChange = event.calculateZoom()
                val rotationChange = event.calculateRotation()
                val panChange = event.calculatePan()

                zoomSinceStart *= zoomChange
                rotationSinceStart += rotationChange
                panSinceStart += panChange

                if (!pastTouchSlop) {
                    val centroidSize = event.calculateCentroidSize(useCurrent = false)
                    val zoomMotion = abs(1 - zoomSinceStart) * centroidSize
                    val rotationMotion = abs(rotationSinceStart * PI.toFloat() * centroidSize / 180f)
                    val panMotion = panSinceStart.getDistance()
                    pastTouchSlop = zoomMotion > touchSlop || rotationMotion > touchSlop || panMotion > touchSlop
                }
                if (!rotating && abs(rotationSinceStart) > ROTATION_START_THRESHOLD_DEG) rotating = true

                if (pastTouchSlop) {
                    val centroid = event.calculateCentroid(useCurrent = false)
                    val appliedRotation = if (rotating) rotationChange else 0f
                    if (zoomChange != 1f || appliedRotation != 0f || panChange != Offset.Zero) {
                        onGesture(centroid, panChange, zoomChange, appliedRotation)
                    }
                    event.changes.forEach { if (it.positionChanged()) it.consume() }
                }
            }
        } while (!canceled && event.changes.any { it.pressed })
    }
}
