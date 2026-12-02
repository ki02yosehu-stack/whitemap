package com.whitemap.app.data

import android.database.sqlite.SQLiteDatabase
import androidx.test.core.app.ApplicationProvider
import com.whitemap.app.WhiteMapApp
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

/**
 * 0.3.0 以前（保存形式 1）の記録が入った端末に、新しいアプリを上書きインストールしたとき、
 * 記録が消えずにそのまま読めて、メモも書けること。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class DatabaseUpgradeTest {
    private val app get() = ApplicationProvider.getApplicationContext<WhiteMapApp>()

    @Before
    fun clean() {
        app.deleteDatabase("whitemap.db")
    }

    /** 書き出してある保存形式 1 の設計図（schemas/.../1.json）どおりに、古いデータベースを作る。 */
    private fun createVersion1Database() {
        val schema = JSONObject(File("schemas/com.whitemap.app.data.AppDatabase/1.json").readText())
            .getJSONObject("database")
        assertEquals(1, schema.getInt("version"))
        val file = app.getDatabasePath("whitemap.db").apply { parentFile?.mkdirs() }
        SQLiteDatabase.openOrCreateDatabase(file, null).use { db ->
            val entities = schema.getJSONArray("entities")
            for (i in 0 until entities.length()) {
                val e = entities.getJSONObject(i)
                val table = e.getString("tableName")
                db.execSQL(e.getString("createSql").replace("\${TABLE_NAME}", table))
                val indices = e.optJSONArray("indices")
                for (j in 0 until (indices?.length() ?: 0)) {
                    db.execSQL(indices!!.getJSONObject(j).getString("createSql").replace("\${TABLE_NAME}", table))
                }
            }
            val setup = schema.getJSONArray("setupQueries")
            for (i in 0 until setup.length()) db.execSQL(setup.getString(i))
            // 0.3.0 で記録した旅・地点・目印
            db.execSQL("INSERT INTO tracks (id, startTime, endTime) VALUES (1, 1764547200000, 1764550800000)")
            for (k in 0 until 50) {
                db.execSQL(
                    "INSERT INTO points (trackId, lat, lon, time, accuracy) VALUES (1, ?, 139.7671, ?, 5.0)",
                    arrayOf(35.6812 + k * 0.0001, 1764547200000 + k * 3000L),
                )
            }
            db.execSQL("INSERT INTO landmarks (lat, lon, name, createdAt) VALUES (35.68, 139.76, 'パン屋', 1764547300000)")
            db.version = 1
        }
    }

    @Test
    fun upgradeKeepsEverythingAndAddsNotes() = runBlocking {
        createVersion1Database()

        val dao = app.database.mapDao() // ここで新しいアプリがデータベースを開き、保存形式 2 に移行する
        val points = dao.allPoints()
        assertEquals(50, points.size)
        assertEquals(35.6812, points.first().lat, 1e-12)
        assertEquals(1764547200000, points.first().time)
        assertEquals(1, dao.allTracks().single().id)
        assertEquals("パン屋", dao.allLandmarks().single().name)

        // 新しく増えたメモも使える
        assertNull(dao.note("2026-12-01"))
        dao.putNote(DiaryNoteEntity("2026-12-01", "川沿いの銀杏が黄色かった", 1))
        assertEquals("川沿いの銀杏が黄色かった", dao.note("2026-12-01")!!.text)
        assertEquals(2, app.database.openHelper.readableDatabase.version)
    }
}
