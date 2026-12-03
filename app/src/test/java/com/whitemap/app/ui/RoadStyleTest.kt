package com.whitemap.app.ui

import androidx.compose.ui.graphics.toArgb
import com.whitemap.app.data.PenColors
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class RoadStyleTest {
    @Test
    fun inkKeepsTheColorsOfEarlierVersions() {
        // 墨は 0.4.0 までの黒い道と同じ色になる
        assertEquals(
            listOf(0xFF5A5A5A, 0xFF383838, 0xFF1C1C1C, 0xFF000000).map { it.toInt() },
            RoadStyle.shades(PenColors.INK.argb).map { it.toArgb() },
        )
    }

    @Test
    fun everyPenGetsDarkerWithMoreVisits() {
        for (pen in PenColors.all) {
            val shades = RoadStyle.shades(pen.argb).map { it.toArgb() }
            fun lightness(c: Int) = ((c shr 16) and 0xFF) + ((c shr 8) and 0xFF) + (c and 0xFF)
            assertEquals(pen.name, pen.argb, shades.last())
            assertTrue(pen.name, shades.zipWithNext().all { (a, b) -> lightness(a) > lightness(b) })
        }
    }

    @Test
    fun penColorsAreDistinctAndNamed() {
        assertTrue(PenColors.all.size in 6..8)
        assertEquals(PenColors.all.size, PenColors.all.map { it.argb }.toSet().size)
        assertEquals("墨", PenColors.nameOf(0xFF000000.toInt()))
    }
}
