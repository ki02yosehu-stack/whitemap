package com.whitemap.app.util

import com.whitemap.app.data.PointEntity
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import kotlin.math.ceil
import kotlin.math.max

/**
 * 日記の 1 日分。
 * @property thumbnail その日の軌跡の形（縦横比を保ったまま 0〜1 の範囲に収めた座標列。y は下向き）。
 */
data class DiaryDay(
    val date: LocalDate,
    val meters: Double,
    val firstTime: Long,
    val lastTime: Long,
    val trips: Int,
    val minLat: Double,
    val maxLat: Double,
    val minLon: Double,
    val maxLon: Double,
    val thumbnail: List<FloatArray>,
)

/** 記録を日ごとにまとめる。日付はその端末のタイムゾーンで区切る（日付をまたぐ旅は日ごとに分かれる）。 */
object Diary {
    /** サムネイル 1 日分の点の数の上限。 */
    private const val THUMBNAIL_MAX_POINTS = 160

    /** サムネイルの範囲の最小幅（m）。ほとんど動かなかった日が、GPS のぶれで大きく描かれないように。 */
    private const val THUMBNAIL_MIN_EXTENT_M = 150.0

    fun dateOf(time: Long, zone: ZoneId): LocalDate = Instant.ofEpochMilli(time).atZone(zone).toLocalDate()

    /** 記録のある日を、新しい日から順に返す。points は trackId → time の順に並んでいること。 */
    fun days(points: List<PointEntity>, zone: ZoneId): List<DiaryDay> =
        groupByDate(points, zone).map { (date, dayPoints) -> summarize(date, dayPoints) }
            .sortedByDescending { it.date }

    /** その日の点だけを取り出す（並び順は保つ）。 */
    fun pointsOn(points: List<PointEntity>, date: LocalDate, zone: ZoneId): List<PointEntity> =
        points.filter { dateOf(it.time, zone) == date }

    private fun groupByDate(points: List<PointEntity>, zone: ZoneId): Map<LocalDate, List<PointEntity>> {
        val byDate = LinkedHashMap<LocalDate, MutableList<PointEntity>>()
        for (p in points) byDate.getOrPut(dateOf(p.time, zone)) { ArrayList() }.add(p)
        return byDate
    }

    private fun summarize(date: LocalDate, points: List<PointEntity>): DiaryDay {
        val (runs, meters) = TrackGeometry.splitRuns(points)
        return DiaryDay(
            date = date,
            meters = meters,
            firstTime = points.minOf { it.time },
            lastTime = points.maxOf { it.time },
            trips = points.distinctBy { it.trackId }.size,
            minLat = points.minOf { it.lat },
            maxLat = points.maxOf { it.lat },
            minLon = points.minOf { it.lon },
            maxLon = points.maxOf { it.lon },
            thumbnail = thumbnail(runs),
        )
    }

    private fun thumbnail(runs: List<List<PointEntity>>): List<FloatArray> {
        val all = runs.flatten()
        val minLat = all.minOf { it.lat }
        val maxLat = all.maxOf { it.lat }
        val minLon = all.minOf { it.lon }
        val maxLon = all.maxOf { it.lon }
        val proj = LocalProjection((minLat + maxLat) / 2, (minLon + maxLon) / 2)
        // 中心が (0, 0)。縦横のうち長いほうが 0〜1 に収まるようにする
        val extent = max(
            THUMBNAIL_MIN_EXTENT_M,
            max(proj.x(maxLon) - proj.x(minLon), proj.y(minLat) - proj.y(maxLat)),
        )
        val step = max(1, ceil(all.size.toDouble() / THUMBNAIL_MAX_POINTS).toInt())
        return runs.map { run ->
            val picked = run.filterIndexed { i, _ -> i % step == 0 || i == run.lastIndex }
            FloatArray(picked.size * 2).also { a ->
                picked.forEachIndexed { i, p ->
                    a[i * 2] = (0.5 + proj.x(p.lon) / extent).toFloat()
                    a[i * 2 + 1] = (0.5 + proj.y(p.lat) / extent).toFloat()
                }
            }
        }
    }
}
