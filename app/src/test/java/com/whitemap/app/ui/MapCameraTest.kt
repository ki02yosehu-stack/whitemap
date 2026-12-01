package com.whitemap.app.ui

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MapCameraTest {
    private val screen = Size(1080f, 2400f)

    private fun assertNear(expected: Offset, actual: Offset, tol: Float = 0.01f) {
        assertEquals(expected.x, actual.x, tol)
        assertEquals(expected.y, actual.y, tol)
    }

    @Test
    fun screenAndWorldRoundTripWhenRotated() {
        val cam = MapCamera(120.0, -40.0, 3f, rotation = 37f)
        for (p in listOf(Offset(0f, 0f), Offset(200f, 1800f), Offset(1080f, 2400f))) {
            val w = cam.screenToWorld(p, screen)
            assertNear(p, cam.worldToScreen(w.x, w.y, screen))
        }
    }

    @Test
    fun rotatingClockwiseTurnsNorthToTheRight() {
        val cam = MapCamera(0.0, 0.0, 1f, rotation = 90f)
        // 地図の北（y が負の方向）100m の地点は、時計回りに 90° 回すと画面の右に来る
        val p = cam.worldToScreen(0.0, -100.0, screen)
        assertNear(Offset(540f + 100f, 1200f), p)
    }

    @Test
    fun pointUnderFingersStaysUnderFingersWhileTwistingAndZooming() {
        val cam = MapCamera(0.0, 0.0, 2f, rotation = 10f)
        val fingers = Offset(300f, 900f)
        val under = cam.screenToWorld(fingers, screen)
        cam.transform(fingers, Offset.Zero, zoom = 1.7f, rotationDeg = 25f, size = screen)
        assertNear(fingers, cam.worldToScreen(under.x, under.y, screen))
        assertEquals(35f, cam.rotation, 1e-4f)
        assertEquals(3.4f, cam.scale, 1e-4f)
        // 指を動かしたら、その地点も同じだけ動く
        cam.transform(fingers, Offset(50f, -20f), zoom = 1f, rotationDeg = 0f, size = screen)
        assertNear(fingers + Offset(50f, -20f), cam.worldToScreen(under.x, under.y, screen))
    }

    @Test
    fun rotationWrapsAroundAndKnowsNorthUp() {
        val cam = MapCamera(0.0, 0.0, 1f, rotation = 170f)
        cam.transform(Offset(540f, 1200f), Offset.Zero, 1f, 30f, screen)
        assertEquals(-160f, cam.rotation, 1e-4f)
        assertFalse(cam.isNorthUp)
        cam.transform(Offset(540f, 1200f), Offset.Zero, 1f, 160.2f, screen)
        assertTrue(cam.isNorthUp)
        assertEquals(-90f, MapCamera.normalizeDegrees(270f), 1e-4f)
        assertEquals(180f, MapCamera.normalizeDegrees(-180f), 1e-4f)
    }

    @Test
    fun fitShowsWholeRangeInsidePaddingEvenWhenRotated() {
        for (rotation in listOf(0f, 30f, 90f, -135f)) {
            val cam = MapCamera(0.0, 0.0, 1f, rotation = rotation)
            val pad = MapCamera.Padding(left = 50f, top = 400f, right = 50f, bottom = 500f)
            val (x, y, s) = cam.fit(1000.0, 2000.0, 1800.0, 2300.0, screen, pad, maxScale = 30f)
            cam.x = x; cam.y = y; cam.scale = s
            val corners = listOf(1000.0 to 2000.0, 1800.0 to 2000.0, 1000.0 to 2300.0, 1800.0 to 2300.0)
                .map { (wx, wy) -> cam.worldToScreen(wx, wy, screen) }
            for (c in corners) {
                assertTrue("rot=$rotation $c", c.x >= pad.left - 0.5f && c.x <= screen.width - pad.right + 0.5f)
                assertTrue("rot=$rotation $c", c.y >= pad.top - 0.5f && c.y <= screen.height - pad.bottom + 0.5f)
            }
            // ぴったり収まる（どちらかの辺が余白に接している）
            val touches = corners.any { it.x <= pad.left + 1 || it.x >= screen.width - pad.right - 1 } ||
                corners.any { it.y <= pad.top + 1 || it.y >= screen.height - pad.bottom - 1 }
            assertTrue("rot=$rotation", touches)
        }
    }

    @Test
    fun fitDoesNotZoomInTooFarOnATinyRange() {
        val cam = MapCamera(0.0, 0.0, 1f)
        val (_, _, s) = cam.fit(0.0, 0.0, 2.0, 2.0, screen, MapCamera.Padding(0f, 0f, 0f, 0f), maxScale = 6f)
        assertEquals(6f, s, 0f)
    }
}
