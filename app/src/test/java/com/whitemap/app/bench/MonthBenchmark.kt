package com.whitemap.app.bench

import com.whitemap.app.data.PointEntity
import com.whitemap.app.util.Diary
import com.whitemap.app.util.LocalProjection
import com.whitemap.app.util.TrackGeometry
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneId
import kotlin.math.cos
import kotlin.random.Random

/** 1 か月分（30 日 × 1.5 時間）の散歩で、各処理にかかる時間を測る。 */
class MonthBenchmark {
    private val lat0 = 35.6812
    private val lon0 = 139.7671
    private val dLat = 1 / 111_133.0
    private val dLon = 1 / (111_319.0 * cos(Math.toRadians(lat0)))
    private val zone = ZoneId.of("Asia/Tokyo")

    /** 100m 間隔の碁盤の目の街を、交差点ごとに曲がりながら歩く。GPS のずれ ±4m、2.3 秒ごとに 1 点。 */
    fun month(): List<PointEntity> {
        val rnd = Random(42)
        val out = ArrayList<PointEntity>()
        var id = 1L
        for (day in 0 until 30) {
            var t = LocalDate.of(2026, 11, 1).plusDays(day.toLong()).atTime(8, 0).atZone(zone).toInstant().toEpochMilli()
            repeat(3) { // 1 日 3 回、30 分ずつ
                var x = 0.0
                var y = 0.0
                var dir = rnd.nextInt(4)
                var traveled = 0.0
                for (i in 0 until 780) {
                    val step = 3.0
                    when (dir) { 0 -> x += step; 1 -> y += step; 2 -> x -= step; else -> y -= step }
                    traveled += step
                    if (traveled >= 99.0) { traveled = 0.0; dir = (dir + listOf(0, 1, 3)[rnd.nextInt(3)]) % 4 }
                    t += 2_300
                    out += PointEntity(
                        trackId = id, lat = lat0 + (y + rnd.nextDouble(-4.0, 4.0)) * dLat,
                        lon = lon0 + (x + rnd.nextDouble(-4.0, 4.0)) * dLon, time = t, accuracy = 6f,
                    )
                }
                id++
                t += 3 * 3_600_000L
            }
        }
        return out
    }

    private inline fun <T> time(label: String, repeat: Int = 15, block: () -> T): T {
        var result: T = block() // 1 回目は JIT のための空回し
        val ms = (0 until repeat).map {
            val start = System.nanoTime()
            result = block()
            (System.nanoTime() - start) / 1_000_000.0
        }.sorted()
        println("BENCH %-28s median %7.1f ms  min %7.1f ms".format(label, ms[ms.size / 2], ms.first()))
        return result
    }

    @Test
    fun measure() {
        val points = month()
        println("BENCH points=${points.size}")
        val proj = LocalProjection(lat0, lon0)
        val net = time("TrackGeometry.build") { TrackGeometry.build(points, proj) }
        println("BENCH strokes=${net.strokes.size} vertices=${net.strokes.sumOf { it.coords.size / 2 }} levels=${net.strokes.groupingBy { it.level.coerceAtMost(4) }.eachCount()}")
        println("BENCH checksum=" + net.strokes.fold(17L) { h, st -> st.coords.fold(h * 31 + st.level) { a, f -> a * 31 + f.toRawBits() } })
        val layers = time("RoadLayers.build") { com.whitemap.app.util.RoadLayers.build(net.strokes) }
        println("BENCH joined strokes=${com.whitemap.app.util.RoadLayers.join(net.strokes).size}")
        // 1080×2400 の画面で、それぞれの縮尺のとき 1 フレームに描く点の数（前は縮尺に関係なく全部）
        for (scale in listOf(3.0f, 1f, 0.3f, 0.1f, 0.03f)) {
            val lod = layers.lodFor(scale)
            val hw = 540 / scale.toDouble()
            val hh = 1200 / scale.toDouble()
            val visible = lod.buckets.filter { it.intersects(-hw, -hh, hw, hh) }
            println("BENCH scale=%5.2f px/m  lod=%6.2f m  buckets=%4d  vertices drawn=%6d (all=%d)".format(
                scale, lod.tolerance, visible.size, visible.sumOf { it.vertexCount }, net.strokes.sumOf { it.coords.size / 2 }))
        }
        time("Diary.days") { Diary.days(points, zone) }
        time("Diary.pointsOn (1 day)") { Diary.pointsOn(points, LocalDate.of(2026, 11, 15), zone) }
    }
}
