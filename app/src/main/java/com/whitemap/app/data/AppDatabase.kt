package com.whitemap.app.data

import android.content.Context
import androidx.room.AutoMigration
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase

/**
 * 保存形式を変えるときは、必ず version を上げて移行（autoMigrations か Migration）を足すこと。
 * 移行がないとアプリが起動時に止まる（記録を消して作り直す設定にはしていない）。
 *
 * - 1: 旅・地点・目印（0.1.0〜0.3.0）
 * - 2: 日記の一言メモ（diary_notes）を追加（0.4.0〜）
 */
@Database(
    entities = [TrackEntity::class, PointEntity::class, LandmarkEntity::class, DiaryNoteEntity::class],
    version = 2,
    exportSchema = true,
    autoMigrations = [AutoMigration(from = 1, to = 2)],
)
abstract class AppDatabase : RoomDatabase() {
    abstract fun mapDao(): MapDao

    companion object {
        fun create(context: Context): AppDatabase =
            Room.databaseBuilder(context, AppDatabase::class.java, "whitemap.db").build()
    }
}
