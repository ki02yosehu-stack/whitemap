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
    // --- tracks ---
    @Insert
    suspend fun insertTrack(track: TrackEntity): Long

    @Query("UPDATE tracks SET endTime = :endTime WHERE id = :id")
    suspend fun finishTrack(id: Long, endTime: Long)

    @Query("SELECT * FROM tracks ORDER BY startTime")
    suspend fun allTracks(): List<TrackEntity>

    @Query("SELECT COUNT(DISTINCT trackId) FROM points")
    fun observeTripCount(): Flow<Int>

    // --- points ---
    @Insert
    suspend fun insertPoint(point: PointEntity)

    @Insert
    suspend fun insertPoints(points: List<PointEntity>)

    @Query("SELECT COUNT(*) FROM points WHERE time BETWEEN :fromTime AND :toTime AND lat = :lat AND lon = :lon")
    suspend fun countPointsNear(fromTime: Long, toTime: Long, lat: Double, lon: Double): Int

    /** 点が増えたり消えたりするたびに流れる（中身は軽い値。全部の点を読み直すかどうかは受け取る側で決める）。 */
    @Query("SELECT MAX(id) FROM points")
    fun observePointsChanged(): Flow<Long?>

    @Query("SELECT * FROM points ORDER BY trackId, time, id")
    suspend fun allPoints(): List<PointEntity>

    @Query("SELECT * FROM points ORDER BY id LIMIT 1")
    suspend fun firstPoint(): PointEntity?

    // --- landmarks ---
    @Query("SELECT * FROM landmarks ORDER BY createdAt")
    fun observeLandmarks(): Flow<List<LandmarkEntity>>

    @Query("SELECT * FROM landmarks ORDER BY createdAt")
    suspend fun allLandmarks(): List<LandmarkEntity>

    @Insert
    suspend fun insertLandmark(landmark: LandmarkEntity): Long

    @Query("SELECT COUNT(*) FROM landmarks WHERE lat = :lat AND lon = :lon AND name = :name")
    suspend fun countLandmarksAt(lat: Double, lon: Double, name: String): Int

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
