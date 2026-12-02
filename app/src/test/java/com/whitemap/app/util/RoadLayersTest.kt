package com.whitemap.app.util

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.sin

class RoadLayersTest {
    @Test
    fun simplifyKeepsEndsAndDropsTinyWiggles() {
        // 1m ごとの直線に ±0.1m のぶれ
        val n = 200
        val c = FloatArray(n * 2) { i -> if (i % 2 == 0) (i / 2).toFloat() else (if ((i / 2) % 2 == 0) 0.1f else -0.1f) }
        val s = RoadLayers.simplify(c, 0.25f)
        assertEquals(4, s.size)
        assertArrayEquals(floatArrayOf(0f, 0.1f, 199f, -0.1f), s, 0f)
        // 許すずれより小さくしたら、何も省かない
        assertSame(c, RoadLayers.simplify(c, 0.05f))
    }

    @Test
    fun simplifiedLineStaysWithinTolerance() {
        val n = 500
        val c = FloatArray(n * 2) { i -> if (i % 2 == 0) (i / 2) * 2f else (30 * sin((i / 2) / 20.0)).toFloat() }
        for (tol in RoadLayers.TOLERANCES.filter { it > 0f }) {
            val s = RoadLayers.simplify(c, tol)
            // 元の各点から、簡略化した折れ線までの距離が tolerance 以内
            for (i in 0 until n) {
                val px = c[i * 2]
                val py = c[i * 2 + 1]
                var best = Float.MAX_VALUE
                for (j in 0 until s.size / 2 - 1) {
                    best = minOf(best, segDist(px, py, s[j * 2], s[j * 2 + 1], s[j * 2 + 2], s[j * 2 + 3]))
                }
                assertTrue("tol=$tol i=$i d=$best", best <= tol + 1e-3f)
            }
        }
    }

    private fun segDist(px: Float, py: Float, ax: Float, ay: Float, bx: Float, by: Float): Float {
        val dx = bx - ax
        val dy = by - ay
        val len2 = dx * dx + dy * dy
        val t = if (len2 == 0f) 0f else (((px - ax) * dx + (py - ay) * dy) / len2).coerceIn(0f, 1f)
        val ex = px - (ax + t * dx)
        val ey = py - (ay + t * dy)
        return kotlin.math.sqrt(ex * ex + ey * ey)
    }

    @Test
    fun tilesCoverEveryVertexWithoutGaps() {
        // 3km の直線（区画をいくつもまたぐ）
        val c = FloatArray(3001 * 2) { i -> if (i % 2 == 0) (i / 2).toFloat() - 1500f else 10f }
        val layers = RoadLayers.build(listOf(RoadStroke(2, c)))
        val lod0 = layers.lods[0]
        assertTrue(lod0.buckets.size > 1)
        assertEquals(setOf(2), lod0.buckets.map { it.level }.toSet())
        // 区画の境目の点は両側に入るので、つなぎ目がない
        val xs = lod0.buckets.flatMap { b -> b.lines.flatMap { l -> (l.indices step 2).map { l[it] } } }.toSet()
        assertEquals((0..3000).map { it - 1500f }.toSet(), xs)
        // 範囲は実際の線を囲む
        for (b in lod0.buckets) for (l in b.lines) for (i in l.indices step 2) {
            assertTrue(l[i] in b.minX..b.maxX && l[i + 1] in b.minY..b.maxY)
        }
    }

    @Test
    fun picksCoarserDetailWhenZoomedOut() {
        val layers = RoadLayers.build(listOf(RoadStroke(1, floatArrayOf(0f, 0f, 1f, 1f))))
        assertEquals(0f, layers.lodFor(30f).tolerance)
        assertEquals(0f, layers.lodFor(5f).tolerance)
        assertEquals(0.25f, layers.lodFor(3f).tolerance)
        assertEquals(1f, layers.lodFor(0.5f).tolerance)
        assertEquals(1024f, layers.lodFor(0.0008f).tolerance)
    }

    @Test
    fun levelsAreCappedAndSortedLightToDark() {
        val strokes = listOf(
            RoadStroke(7, floatArrayOf(0f, 0f, 5f, 0f)),
            RoadStroke(1, floatArrayOf(0f, 1f, 5f, 1f)),
            RoadStroke(3, floatArrayOf(0f, 2f, 5f, 2f)),
        )
        val levels = RoadLayers.build(strokes).lods[0].buckets.map { it.level }
        assertEquals(listOf(1, 3, 4), levels)
    }

    @Test
    fun joinsTouchingStrokesThatLookTheSame() {
        // 4 回・5 回・6 回…はどれも同じ黒なので 1 本に。3 回のところは別の色なので分かれたまま
        val strokes = listOf(
            RoadStroke(5, floatArrayOf(10f, 0f, 20f, 0f)),
            RoadStroke(4, floatArrayOf(0f, 0f, 5f, 0f, 10f, 0f)),
            RoadStroke(6, floatArrayOf(20f, 0f, 30f, 0f)),
            RoadStroke(3, floatArrayOf(30f, 0f, 40f, 0f)),
            RoadStroke(4, floatArrayOf(40f, 0f, 50f, 0f)),
        )
        val joined = RoadLayers.join(strokes)
        assertEquals(3, joined.size)
        assertArrayEquals(floatArrayOf(0f, 0f, 5f, 0f, 10f, 0f, 20f, 0f, 30f, 0f), joined.single { it.level == 4 && it.coords[0] == 0f }.coords, 0f)
        assertArrayEquals(floatArrayOf(30f, 0f, 40f, 0f), joined.single { it.level == 3 }.coords, 0f)
    }
}
