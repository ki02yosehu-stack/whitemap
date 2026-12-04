package com.whitemap.app.data

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

/** 最初からある地図（0.4.0 以前の記録はすべてここに入る）の id。 */
const val DEFAULT_MAP_ID = 1L

/**
 * 用途ごとの地図（いつもの地図、旅行、通勤など）。旅と目印はどれか 1 つの地図に入る。
 * @property color ペンの色（ARGB）。何度も通った道ほどこの色に近く、1 回だけの道は薄く描く。
 */
@Entity(tableName = "maps")
data class MapEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val color: Int,
    val createdAt: Long,
)

/** 1回の「旅」（記録開始〜停止）。 */
@Entity(tableName = "tracks", indices = [Index("mapId")])
data class TrackEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val startTime: Long,
    val endTime: Long? = null,
    /** どの地図の旅か。保存形式 2 からの移行では、すべて「いつもの地図」になる。 */
    @ColumnInfo(defaultValue = "1") val mapId: Long = DEFAULT_MAP_ID,
)

/** 実際に通った地点。これがつながって道になる。 */
@Entity(tableName = "points", indices = [Index("trackId")])
data class PointEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val trackId: Long,
    val lat: Double,
    val lon: Double,
    val time: Long,
    val accuracy: Float,
    /**
     * この点を記録したときのペンの色（ARGB）。null なら地図のペンの色で描く
     * （0.5.0 以前の記録はすべて null。地図の色を変えると、いっしょに変わる）。
     */
    val color: Int? = null,
)

/** 自分で書き込む目印（お気に入りの店、景色のいい場所など）。 */
@Entity(tableName = "landmarks", indices = [Index("mapId")])
data class LandmarkEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val lat: Double,
    val lon: Double,
    val name: String,
    val createdAt: Long,
    /** どの地図の目印か。 */
    @ColumnInfo(defaultValue = "1") val mapId: Long = DEFAULT_MAP_ID,
)

/**
 * 日記の一言メモ。1 日に 1 つ。
 * @property date その日の日付（"2026-12-01" の形）。端末のタイムゾーンでの日付。
 */
@Entity(tableName = "diary_notes")
data class DiaryNoteEntity(
    @PrimaryKey val date: String,
    val text: String,
    val updatedAt: Long,
)
