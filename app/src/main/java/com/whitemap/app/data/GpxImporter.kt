package com.whitemap.app.data

import androidx.room.withTransaction
import com.whitemap.app.util.GpxData
import com.whitemap.app.util.GpxReader
import java.io.InputStream

/** 読みこみの結果。 */
data class ImportResult(
    val trips: Int,
    val landmarks: Int,
    /** すでに地図にあったので飛ばした数（旅と目印の合計）。 */
    val skipped: Int,
    /** 読みこんだ最初の地点（地図の基準点が未設定のときに使う）。 */
    val firstPoint: Pair<Double, Double>?,
    /** 足した日記のメモの数（その日にもうメモがあれば、いまあるほうを残す）。 */
    val notes: Int = 0,
)

/**
 * GPX ファイルの道と目印を、[mapId] の地図に足す。いまある記録は消さない。
 * 同じファイルを同じ地図に 2 回読みこんでも二重にならないよう、その地図にすでにある旅・目印は飛ばす
 * （二重になると、通った回数が増えて道が濃くなってしまう）。
 */
class GpxImporter(private val database: AppDatabase) {
    private val dao = database.mapDao()

    suspend fun import(
        input: InputStream,
        mapId: Long = DEFAULT_MAP_ID,
        now: Long = System.currentTimeMillis(),
    ): ImportResult = import(GpxReader.read(input), mapId, now)

    suspend fun import(
        data: GpxData,
        mapId: Long = DEFAULT_MAP_ID,
        now: Long = System.currentTimeMillis(),
    ): ImportResult =
        database.withTransaction {
            var trips = 0
            var landmarks = 0
            var skipped = 0
            var firstPoint: Pair<Double, Double>? = null
            var fallbackTime = now

            for (track in data.tracks) {
                val first = track.first()
                val firstTime = first.time
                // 書き出すと時刻が秒単位に丸められるので、前後 1 秒の幅で探す
                if (firstTime != null &&
                    dao.countPointsNear(mapId, firstTime - 1_000, firstTime + 1_000, first.lat, first.lon) > 0
                ) {
                    skipped++
                    continue
                }
                // 時刻のない GPX（他のアプリで作った経路など）は 1 秒ごとに通ったことにする
                val times = track.map { it.time ?: fallbackTime.also { fallbackTime += 1_000 } }
                val trackId = dao.insertTrack(TrackEntity(startTime = times.first(), endTime = times.last(), mapId = mapId))
                dao.insertPoints(
                    track.mapIndexed { i, p ->
                        PointEntity(trackId = trackId, lat = p.lat, lon = p.lon, time = times[i], accuracy = 0f)
                    }
                )
                if (firstPoint == null) firstPoint = first.lat to first.lon
                trips++
            }

            for (w in data.waypoints) {
                val name = w.name.ifBlank { "目印" }
                if (dao.countLandmarksAt(mapId, w.lat, w.lon, name) > 0) {
                    skipped++
                    continue
                }
                dao.insertLandmark(LandmarkEntity(lat = w.lat, lon = w.lon, name = name, createdAt = w.time ?: now, mapId = mapId))
                if (firstPoint == null) firstPoint = w.lat to w.lon
                landmarks++
            }
            var notes = 0
            for (n in data.notes) {
                if (dao.note(n.date) != null) continue
                dao.putNote(DiaryNoteEntity(n.date, n.text, now))
                notes++
            }
            ImportResult(trips, landmarks, skipped, firstPoint, notes)
        }
}
