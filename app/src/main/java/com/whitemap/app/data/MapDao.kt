package com.whitemap.app.data

import androidx.room.Dao
import androidx.room.Delete
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

@Dao
interface MapDao {
    // --- maps ---
    @Query("SELECT * FROM maps ORDER BY createdAt, id")
    fun observeMaps(): Flow<List<MapEntity>>

    @Query("SELECT * FROM maps ORDER BY createdAt, id")
    suspend fun allMaps(): List<MapEntity>

    @Insert
    suspend fun insertMap(map: MapEntity): Long

    @Update
    suspend fun updateMap(map: MapEntity)

    @Query("DELETE FROM maps WHERE id = :mapId")
    suspend fun deleteMapRow(mapId: Long)

    /** その地図の旅・地点・目印を消す（地図そのものは残す）。 */
    @Transaction
    suspend fun clearMap(mapId: Long) {
        deletePointsOfMap(mapId)
        deleteTracksOfMap(mapId)
        deleteLandmarksOfMap(mapId)
    }

    /** 地図を、その旅・地点・目印ごと消す。 */
    @Transaction
    suspend fun deleteMap(mapId: Long) {
        clearMap(mapId)
        deleteMapRow(mapId)
    }

    @Query("SELECT COUNT(*) FROM tracks WHERE mapId = :mapId AND id IN (SELECT DISTINCT trackId FROM points)")
    suspend fun tripCountOf(mapId: Long): Int

    @Query("SELECT COUNT(*) FROM landmarks WHERE mapId = :mapId")
    suspend fun landmarkCountOf(mapId: Long): Int

    // --- tracks ---
    @Insert
    suspend fun insertTrack(track: TrackEntity): Long

    @Query("UPDATE tracks SET endTime = :endTime WHERE id = :id")
    suspend fun finishTrack(id: Long, endTime: Long)

    @Query("SELECT * FROM tracks ORDER BY startTime")
    suspend fun allTracks(): List<TrackEntity>

    @Query("SELECT COUNT(*) FROM tracks WHERE mapId = :mapId AND id IN (SELECT DISTINCT trackId FROM points)")
    fun observeTripCount(mapId: Long): Flow<Int>

    // --- points ---
    @Insert
    suspend fun insertPoint(point: PointEntity)

    @Insert
    suspend fun insertPoints(points: List<PointEntity>)

    @Query(
        "SELECT COUNT(*) FROM points JOIN tracks ON points.trackId = tracks.id " +
            "WHERE tracks.mapId = :mapId AND points.time BETWEEN :fromTime AND :toTime " +
            "AND points.lat = :lat AND points.lon = :lon"
    )
    suspend fun countPointsNear(mapId: Long, fromTime: Long, toTime: Long, lat: Double, lon: Double): Int

    /** 点が増えたり消えたりするたびに流れる（中身は軽い値。全部の点を読み直すかどうかは受け取る側で決める）。 */
    @Query("SELECT MAX(id) FROM points")
    fun observePointsChanged(): Flow<Long?>

    @Query("SELECT * FROM points ORDER BY trackId, time, id")
    suspend fun allPoints(): List<PointEntity>

    /** その地図の点（旅 → 時刻の順）。 */
    @Query(
        "SELECT points.* FROM points JOIN tracks ON points.trackId = tracks.id " +
            "WHERE tracks.mapId = :mapId ORDER BY points.trackId, points.time, points.id"
    )
    suspend fun pointsOf(mapId: Long): List<PointEntity>

    /**
     * その地図の、時刻が from〜to（ミリ秒、to は含まない）の点のペンの色を塗りかえる。color が null なら地図の色に戻す。
     * @return 塗りかえた点の数
     */
    @Query(
        "UPDATE points SET color = :color WHERE time >= :fromTime AND time < :toTime " +
            "AND trackId IN (SELECT id FROM tracks WHERE mapId = :mapId)"
    )
    suspend fun recolorPoints(mapId: Long, fromTime: Long, toTime: Long, color: Int?): Int

    /** すべての地図の点（どの地図にも属さない点は除く）。 */
    @Query(
        "SELECT points.* FROM points JOIN tracks ON points.trackId = tracks.id " +
            "ORDER BY points.trackId, points.time, points.id"
    )
    suspend fun pointsOfAllMaps(): List<PointEntity>

    @Query("DELETE FROM points WHERE trackId IN (SELECT id FROM tracks WHERE mapId = :mapId)")
    suspend fun deletePointsOfMap(mapId: Long)

    @Query("DELETE FROM tracks WHERE mapId = :mapId")
    suspend fun deleteTracksOfMap(mapId: Long)

    @Query("SELECT * FROM points ORDER BY id LIMIT 1")
    suspend fun firstPoint(): PointEntity?

    // --- landmarks ---
    @Query("SELECT * FROM landmarks WHERE mapId = :mapId ORDER BY createdAt")
    fun observeLandmarks(mapId: Long): Flow<List<LandmarkEntity>>

    @Query("SELECT * FROM landmarks ORDER BY createdAt")
    suspend fun allLandmarks(): List<LandmarkEntity>

    @Query("SELECT * FROM landmarks WHERE mapId = :mapId ORDER BY createdAt")
    suspend fun landmarksOf(mapId: Long): List<LandmarkEntity>

    @Query("DELETE FROM landmarks WHERE mapId = :mapId")
    suspend fun deleteLandmarksOfMap(mapId: Long)

    @Insert
    suspend fun insertLandmark(landmark: LandmarkEntity): Long

    @Query("SELECT COUNT(*) FROM landmarks WHERE mapId = :mapId AND lat = :lat AND lon = :lon AND name = :name")
    suspend fun countLandmarksAt(mapId: Long, lat: Double, lon: Double, name: String): Int

    @Update
    suspend fun updateLandmark(landmark: LandmarkEntity)

    @Delete
    suspend fun deleteLandmark(landmark: LandmarkEntity)

    // --- diary notes ---
    @Query("SELECT * FROM diary_notes")
    fun observeNotes(): Flow<List<DiaryNoteEntity>>

    @Query("SELECT * FROM diary_notes ORDER BY date")
    suspend fun allNotes(): List<DiaryNoteEntity>

    @Query("SELECT * FROM diary_notes WHERE date = :date")
    suspend fun note(date: String): DiaryNoteEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun putNote(note: DiaryNoteEntity)

    @Query("DELETE FROM diary_notes WHERE date = :date")
    suspend fun deleteNote(date: String)

    // --- reset ---
    @Query("DELETE FROM points")
    suspend fun deleteAllPoints()

    @Query("DELETE FROM tracks")
    suspend fun deleteAllTracks()

    @Query("DELETE FROM landmarks")
    suspend fun deleteAllLandmarks()

    @Query("DELETE FROM diary_notes")
    suspend fun deleteAllNotes()

    @Transaction
    suspend fun clearAll() {
        deleteAllPoints()
        deleteAllTracks()
        deleteAllLandmarks()
        deleteAllNotes()
    }
}
