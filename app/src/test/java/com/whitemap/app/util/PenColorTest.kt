package com.whitemap.app.util

import com.whitemap.app.data.PointEntity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.cos

/** 1 枚の地図の中でペンを持ち替えたときの道の色。 */
class PenColorTest {
    private val lat0 = 35.6812
    private val lon0 = 139.7671
    private val proj = LocalProjection(lat0, lon0)
    private val dLon = 1 / (111_319.0 * cos(Math.toRadians(lat0)))
    private val red = 0xFFB8402A.toInt()
    private val blue = 0xFF1F3F73.toInt()

    /** 東へ 4m ごとに歩く（x = 0〜4×(n-1) m）。pen(i) がその点のペン。 */
    private fun walk(track: Long, start: Long, n: Int, pen: (Int) -> Int?): List<PointEntity> =
        (0 until n).map { i ->
            PointEntity(trackId = track, lat = lat0, lon = lon0 + i * 4 * dLon, time = start + i * 3_000L, accuracy = 5f, color = pen(i))
        }

    /** 道の色ごとの長さ（m）。 */
    private fun metersByColor(net: RoadNetwork): Map<Int, Double> =
        net.strokes.groupBy { it.color }.mapValues { (_, s) ->
            s.sumOf { st -> (2 until st.coords.size step 2).sumOf { i -> RoadLayersTestHelp.len(st.coords, i) } }
        }

    @Test
    fun withoutPensEverythingUsesTheMapPen() {
        val net = TrackGeometry.build(walk(1, 0, 50) { null }, proj)
        assertTrue(net.strokes.all { it.color == RoadStroke.DEFAULT_PEN })
    }

    @Test
    fun switchingPenMidWalkSplitsTheColorWithoutAGapOrDarkening() {
        // 100m 歩いたところで赤 → 青に持ち替える（旅は続いたまま）
        val net = TrackGeometry.build(walk(1, 0, 51) { if (it < 25) red else blue }, proj)
        val byColor = metersByColor(net)
        assertEquals(setOf(red, blue), byColor.keys)
        assertEquals(96.0, byColor.getValue(red), 4.5)
        assertEquals(104.0, byColor.getValue(blue), 4.5)
        // 1 回しか通っていないので、持ち替えたところも濃くならない
        assertTrue(net.strokes.all { it.level == 1 })
        // 赤の終わりと青の始まりがつながっている
        val redEnd = net.strokes.filter { it.color == red }.maxOf { it.coords[it.coords.size - 2] }
        val blueStart = net.strokes.filter { it.color == blue }.minOf { it.coords[0] }
        assertEquals(redEnd, blueStart, 0.01f)
    }

    @Test
    fun theLastColorWinsWhereRoadsOverlap() {
        // 1 日目に赤で、2 日目に同じ道を青で歩くと、重なったところは青（2 回通ったので濃い）
        val day1 = walk(1, 0, 40) { red }
        val day2 = walk(2, 86_400_000L, 40) { blue }
        val net = TrackGeometry.build(day1 + day2, proj)
        assertEquals(setOf(blue), net.strokes.map { it.color }.toSet())
        assertTrue(net.strokes.all { it.level >= 2 })
    }

    @Test
    fun lastMeansLatestInTimeEvenIfImportedLater() {
        // 古い記録（赤）をあとから読みこんだので旅の番号は大きいが、時刻は青より前 → 青のまま
        val newer = walk(1, 86_400_000L, 40) { blue }
        val olderImported = walk(2, 0, 40) { red }
        val net = TrackGeometry.build(newer + olderImported, proj)
        assertEquals(setOf(blue), net.strokes.map { it.color }.toSet())
    }

    @Test
    fun onlyTheOverlappingPartTakesTheNewColor() {
        // 赤で 200m、そのあと青で前半の 100m だけ歩く → 後半 100m は赤のまま。
        // 青は 1 日目の前半と 2 日目の 2 本ぶん（同じ所に重なって描く）で約 200m
        val net = TrackGeometry.build(walk(1, 0, 51) { red } + walk(2, 86_400_000L, 26) { blue }, proj)
        val byColor = metersByColor(net)
        assertTrue("$byColor", byColor.getValue(red) in 80.0..110.0)
        assertTrue("$byColor", byColor.getValue(blue) in 180.0..230.0)
        // 赤い部分は 1 回しか通っていないので薄いまま、青い重なりは濃い
        assertTrue(net.strokes.filter { it.color == red }.all { it.level == 1 })
        assertTrue(net.strokes.any { it.color == blue && it.level >= 2 })
    }

    @Test
    fun layersKeepColorsApart() {
        val net = TrackGeometry.build(walk(1, 0, 51) { if (it < 25) red else blue }, proj)
        val joined = RoadLayers.join(net.strokes)
        assertEquals(setOf(red, blue), joined.map { it.color }.toSet())
        val buckets = net.layers.lods[0].buckets
        assertEquals(setOf(red, blue), buckets.map { it.color }.toSet())
    }
}

internal object RoadLayersTestHelp {
    fun len(c: FloatArray, i: Int): Double {
        val dx = (c[i] - c[i - 2]).toDouble()
        val dy = (c[i + 1] - c[i - 1]).toDouble()
        return kotlin.math.sqrt(dx * dx + dy * dy)
    }
}
