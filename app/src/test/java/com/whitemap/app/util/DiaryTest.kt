package com.whitemap.app.util

import com.whitemap.app.data.PointEntity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import kotlin.math.cos

class DiaryTest {
    private val tokyo = ZoneId.of("Asia/Tokyo")
    private val lat0 = 35.6812
    private val lon0 = 139.7671
    private val dLon = 1 / (111_319.0 * cos(Math.toRadians(lat0)))

    private fun at(y: Int, mo: Int, d: Int, h: Int, mi: Int, s: Int = 0) =
        LocalDateTime.of(y, mo, d, h, mi, s).atZone(tokyo).toInstant().toEpochMilli()

    /** 東へ 5m ずつ、5 秒ごとに歩く。 */
    private fun walk(track: Long, start: Long, count: Int, eastStart: Double = 0.0) = (0 until count).map { i ->
        PointEntity(trackId = track, lat = lat0, lon = lon0 + (eastStart + i * 5) * dLon, time = start + i * 5_000L, accuracy = 5f)
    }

    @Test
    fun groupsByLocalDateNewestFirst() {
        val points = walk(1, at(2026, 11, 28, 9, 0), 21) +
            walk(2, at(2026, 11, 30, 8, 0), 41) +
            walk(3, at(2026, 11, 30, 18, 30), 11)
        val days = Diary.days(points, tokyo)
        assertEquals(listOf(LocalDate.of(2026, 11, 30), LocalDate.of(2026, 11, 28)), days.map { it.date })

        val nov30 = days[0]
        assertEquals(2, nov30.trips)
        assertEquals(200.0 + 50.0, nov30.meters, 1.0)
        assertEquals(at(2026, 11, 30, 8, 0), nov30.firstTime)
        assertEquals(at(2026, 11, 30, 18, 30) + 50_000, nov30.lastTime)

        val nov28 = days[1]
        assertEquals(1, nov28.trips)
        assertEquals(100.0, nov28.meters, 1.0)
    }

    @Test
    fun tripAcrossMidnightIsSplitIntoBothDays() {
        // 23:58 から 4 分間歩く → 2 分ずつ両方の日に入る
        val points = walk(1, at(2026, 11, 30, 23, 58), 48)
        val days = Diary.days(points, tokyo)
        assertEquals(listOf(LocalDate.of(2026, 12, 1), LocalDate.of(2026, 11, 30)), days.map { it.date })
        assertEquals(1, days[0].trips)
        assertEquals(1, days[1].trips)
        val inDec = Diary.pointsOn(points, LocalDate.of(2026, 12, 1), tokyo)
        assertEquals(24, inDec.size)
        assertTrue(inDec.all { it.time >= at(2026, 12, 1, 0, 0) })
        // 日付の境目の 1 区間（5m）だけは、どちらの日にも数えない
        assertEquals(47 * 5.0 - 5.0, days.sumOf { it.meters }, 1.0)
    }

    @Test
    fun dateDependsOnTimeZone() {
        // 東京の 12/1 08:00 は、ロンドンでは 11/30 23:00
        val points = walk(1, at(2026, 12, 1, 8, 0), 3)
        assertEquals(LocalDate.of(2026, 12, 1), Diary.days(points, tokyo).single().date)
        assertEquals(LocalDate.of(2026, 11, 30), Diary.days(points, ZoneId.of("Europe/London")).single().date)
    }

    @Test
    fun boundsCoverTheDay() {
        val points = walk(1, at(2026, 11, 30, 8, 0), 41, eastStart = -100.0) +
            listOf(PointEntity(trackId = 1, lat = lat0 + 0.001, lon = lon0, time = at(2026, 11, 30, 8, 5), accuracy = 5f))
        val day = Diary.days(points, tokyo).single()
        assertEquals(lat0, day.minLat, 1e-9)
        assertEquals(lat0 + 0.001, day.maxLat, 1e-9)
        assertEquals(lon0 - 100 * dLon, day.minLon, 1e-9)
        assertEquals(lon0 + 100 * dLon, day.maxLon, 1e-9)
    }

    @Test
    fun thumbnailFitsInUnitSquareAndKeepsShape() {
        // 東西 400m の道を歩いた日 → 横長の線が 0〜1 の範囲に収まる
        val day = Diary.days(walk(1, at(2026, 11, 30, 8, 0), 81, eastStart = -200.0), tokyo).single()
        val xs = day.thumbnail.flatMap { a -> a.filterIndexed { i, _ -> i % 2 == 0 } }
        val ys = day.thumbnail.flatMap { a -> a.filterIndexed { i, _ -> i % 2 == 1 } }
        assertTrue(xs.all { it in 0f..1f } && ys.all { it in 0f..1f })
        assertEquals(0f, xs.minOrNull()!!, 0.01f)
        assertEquals(1f, xs.maxOrNull()!!, 0.01f)
        assertTrue("縦には広がらない", ys.all { it in 0.49f..0.51f })
    }

    @Test
    fun thumbnailIsDownsampledForLongDays() {
        val day = Diary.days(walk(1, at(2026, 11, 30, 6, 0), 3_000), tokyo).single()
        val total = day.thumbnail.sumOf { it.size / 2 }
        assertTrue("点の数 $total", total in 100..200)
    }

    @Test
    fun noPointsNoDays() {
        assertTrue(Diary.days(emptyList(), tokyo).isEmpty())
    }
}
