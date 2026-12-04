package com.whitemap.app.data

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import androidx.room.AutoMigration
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

/**
 * 保存形式を変えるときは、必ず version を上げて移行（autoMigrations か Migration）を足すこと。
 * 移行がないとアプリが起動時に止まる（記録を消して作り直す設定にはしていない）。
 *
 * - 1: 旅・地点・目印（0.1.0〜0.3.0）
 * - 2: 日記の一言メモ（diary_notes）を追加（0.4.0）
 * - 3: 地図を用途別に分ける（maps を追加し、旅と目印に mapId を足す）（0.5.0）
 * - 4: 1 枚の地図でペンを持ち替える（points に color を足す。null は地図のペンの色）（0.6.0〜）
 */
@Database(
    entities = [
        MapEntity::class, TrackEntity::class, PointEntity::class, LandmarkEntity::class, DiaryNoteEntity::class,
    ],
    version = 4,
    exportSchema = true,
    autoMigrations = [AutoMigration(from = 1, to = 2), AutoMigration(from = 3, to = 4)],
)
abstract class AppDatabase : RoomDatabase() {
    abstract fun mapDao(): MapDao

    companion object {
        const val DEFAULT_MAP_NAME = "いつもの地図"

        fun create(context: Context): AppDatabase =
            Room.databaseBuilder(context, AppDatabase::class.java, "whitemap.db")
                .addMigrations(MIGRATION_2_3)
                .addCallback(object : Callback() {
                    // 新しく入れたときも、最初の地図を 1 枚用意しておく
                    override fun onCreate(db: SupportSQLiteDatabase) = insertDefaultMap(db)
                })
                .build()

        private fun insertDefaultMap(db: SupportSQLiteDatabase) {
            db.insert(
                "maps", SQLiteDatabase.CONFLICT_IGNORE,
                ContentValues().apply {
                    put("id", DEFAULT_MAP_ID)
                    put("name", DEFAULT_MAP_NAME)
                    put("color", PenColors.INK.argb)
                    put("createdAt", 0L)
                },
            )
        }

        /**
         * 2 → 3: 地図の表を作り、「いつもの地図」（墨）を 1 枚入れる。
         * いままでの旅と目印は、足した列の既定値（1）によってすべて「いつもの地図」に入る。
         * 表の形は schemas/.../3.json と同じにすること（違うと起動時に止まる）。
         */
        val MIGRATION_2_3 = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `maps` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                        "`name` TEXT NOT NULL, `color` INTEGER NOT NULL, `createdAt` INTEGER NOT NULL)"
                )
                insertDefaultMap(db)
                db.execSQL("ALTER TABLE `tracks` ADD COLUMN `mapId` INTEGER NOT NULL DEFAULT 1")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_tracks_mapId` ON `tracks` (`mapId`)")
                db.execSQL("ALTER TABLE `landmarks` ADD COLUMN `mapId` INTEGER NOT NULL DEFAULT 1")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_landmarks_mapId` ON `landmarks` (`mapId`)")
            }
        }
    }
}
