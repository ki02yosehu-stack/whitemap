package com.whitemap.app.data

import android.database.sqlite.SQLiteDatabase
import androidx.test.core.app.ApplicationProvider
import com.whitemap.app.WhiteMapApp
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

/**
 * 古いアプリの記録が入った端末に、新しいアプリを上書きインストールしたとき、
 * 記録が消えずにそのまま読めること。
 * - 保存形式 1（0.1.0〜0.3.0）→ 4
 * - 保存形式 2（0.4.0）→ 4：旅と目印はすべて「いつもの地図」（墨）に入る
 * - 保存形式 3（0.5.0）→ 4：これまでの道は色を持たず、地図のペンの色で描く
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class DatabaseUpgradeTest {
    private val app get() = ApplicationProvider.getApplicationContext<WhiteMapApp>()

    @Before
    fun clean() {
        app.deleteDatabase("whitemap.db")
    }

    /** 書き出してある保存形式 [version] の設計図（schemas/.../N.json）どおりに、古いデータベースを作る。 */
    private fun createOldDatabase(version: Int, fill: (SQLiteDatabase) -> Unit) {
        val schema = JSONObject(File("schemas/com.whitemap.app.data.AppDatabase/$version.json").readText())
            .getJSONObject("database")
        assertEquals(version, schema.getInt("version"))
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
            fill(db)
            db.version = version
        }
    }

    private fun createVersion1Database() = createOldDatabase(1) { db ->
        // 0.3.0 で記録した旅・地点・目印
        db.execSQL("INSERT INTO tracks (id, startTime, endTime) VALUES (1, 1764547200000, 1764550800000)")
        for (k in 0 until 50) {
            db.execSQL(
                "INSERT INTO points (trackId, lat, lon, time, accuracy) VALUES (1, ?, 139.7671, ?, 5.0)",
                arrayOf(35.6812 + k * 0.0001, 1764547200000 + k * 3000L),
            )
        }
        db.execSQL("INSERT INTO landmarks (lat, lon, name, createdAt) VALUES (35.68, 139.76, 'パン屋', 1764547300000)")
    }

    @Test
    fun upgradeFromVersion1KeepsEverything() = runBlocking {
        createVersion1Database()

        val dao = app.database.mapDao() // ここで新しいアプリがデータベースを開き、保存形式 2 → 3 と続けて移行する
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
        assertEquals(4, app.database.openHelper.readableDatabase.version)
        // 記録は「いつもの地図」に入っている
        assertEquals(listOf(DEFAULT_MAP_ID), dao.allTracks().map { it.mapId })
        assertEquals(50, dao.pointsOf(DEFAULT_MAP_ID).size)
    }

    /** 0.4.0（保存形式 2）：旅 2 回・目印 2 つ・メモ 1 つ。 */
    private fun createVersion2Database() = createOldDatabase(2) { db ->
        for (track in 1..2) {
            val start = 1764547200000 + track * 86_400_000L
            db.execSQL("INSERT INTO tracks (id, startTime, endTime) VALUES ($track, $start, ${start + 3_600_000})")
            for (k in 0 until 30) {
                db.execSQL(
                    "INSERT INTO points (trackId, lat, lon, time, accuracy) VALUES ($track, ?, 139.7671, ?, 5.0)",
                    arrayOf(35.6812 + k * 0.0001, start + k * 3000L),
                )
            }
        }
        db.execSQL("INSERT INTO landmarks (lat, lon, name, createdAt) VALUES (35.68, 139.76, 'パン屋', 1764547300000)")
        db.execSQL("INSERT INTO landmarks (lat, lon, name, createdAt) VALUES (35.69, 139.77, '川沿いのベンチ', 1764547400000)")
        db.execSQL("INSERT INTO diary_notes (date, text, updatedAt) VALUES ('2026-12-01', '銀杏が黄色かった', 1)")
    }

    @Test
    fun upgradeFromVersion2PutsEverythingIntoTheUsualMap() = runBlocking {
        createVersion2Database()

        val dao = app.database.mapDao() // 保存形式 2 → 3 → 4 に移行する
        assertEquals(4, app.database.openHelper.readableDatabase.version)

        // 「いつもの地図」（墨）が 1 枚だけでき、選ばれている
        val map = dao.allMaps().single()
        assertEquals(DEFAULT_MAP_ID, map.id)
        assertEquals("いつもの地図", map.name)
        assertEquals(PenColors.INK.argb, map.color)
        assertEquals(DEFAULT_MAP_ID, app.prefs.selectedMapId.value)

        // 旅・地点・目印・メモは 1 つも欠けず、すべていつもの地図に入っている
        assertEquals(listOf(1L, 2L), dao.allTracks().map { it.id })
        assertTrue(dao.allTracks().all { it.mapId == DEFAULT_MAP_ID })
        assertEquals(60, dao.allPoints().size)
        assertEquals(60, dao.pointsOf(DEFAULT_MAP_ID).size)
        assertEquals(1764547200000 + 86_400_000L, dao.pointsOf(DEFAULT_MAP_ID).first().time)
        assertEquals(listOf("パン屋", "川沿いのベンチ"), dao.landmarksOf(DEFAULT_MAP_ID).map { it.name })
        assertEquals(2, dao.tripCountOf(DEFAULT_MAP_ID))
        assertEquals("銀杏が黄色かった", dao.note("2026-12-01")!!.text)

        // 新しい地図を作って記録できる。移行後に足した旅は、元の旅と番号がぶつからない
        val trip = dao.insertMap(MapEntity(name = "旅行", color = PenColors.all[2].argb, createdAt = 2))
        val t = dao.insertTrack(TrackEntity(startTime = 3, mapId = trip))
        assertEquals(3L, t)
        dao.insertPoint(PointEntity(trackId = t, lat = 36.0, lon = 140.0, time = 4, accuracy = 5f))
        assertEquals(1, dao.pointsOf(trip).size)
        assertEquals(60, dao.pointsOf(DEFAULT_MAP_ID).size)
    }

    @Test
    fun freshInstallStartsWithTheUsualMap() = runBlocking {
        val map = app.database.mapDao().allMaps().single()
        assertEquals(DEFAULT_MAP_ID, map.id)
        assertEquals("いつもの地図", map.name)
    }

    /** 0.5.0（保存形式 3）：いつもの地図と旅行、それぞれに旅 1 回。 */
    private fun createVersion3Database() = createOldDatabase(3) { db ->
        db.execSQL("INSERT INTO maps (id, name, color, createdAt) VALUES (1, 'いつもの地図', ${PenColors.INK.argb}, 0)")
        db.execSQL("INSERT INTO maps (id, name, color, createdAt) VALUES (2, '旅行', ${PenColors.all[2].argb}, 1)")
        for (track in 1..2) {
            val start = 1764547200000 + track * 86_400_000L
            db.execSQL("INSERT INTO tracks (id, startTime, endTime, mapId) VALUES ($track, $start, ${start + 3_600_000}, $track)")
            for (k in 0 until 20) {
                db.execSQL(
                    "INSERT INTO points (trackId, lat, lon, time, accuracy) VALUES ($track, ?, 139.7671, ?, 5.0)",
                    arrayOf(35.6812 + k * 0.0001, start + k * 3000L),
                )
            }
        }
        db.execSQL("INSERT INTO landmarks (lat, lon, name, createdAt, mapId) VALUES (35.68, 139.76, '温泉', 1, 2)")
    }

    @Test
    fun upgradeFromVersion3KeepsMapsAndDrawsOldRoadsWithTheMapPen() = runBlocking {
        createVersion3Database()

        val dao = app.database.mapDao() // 保存形式 3 → 4 に移行する
        assertEquals(4, app.database.openHelper.readableDatabase.version)
        assertEquals(listOf("いつもの地図", "旅行"), dao.allMaps().map { it.name })
        assertEquals(20, dao.pointsOf(1).size)
        assertEquals(20, dao.pointsOf(2).size)
        assertEquals("温泉", dao.landmarksOf(2).single().name)
        // これまでの道は、地図のペンの色で描く（色を持たない）
        assertTrue(dao.allPoints().all { it.color == null })

        // 色つきの点を足せて、日ごとに塗りかえられる
        val red = PenColors.all[2].argb
        dao.insertPoint(PointEntity(trackId = 1, lat = 36.0, lon = 140.0, time = 5, accuracy = 5f, color = red))
        assertEquals(red, dao.pointsOf(1).first { it.time == 5L }.color)
        val day = 1764547200000 + 86_400_000L
        assertEquals(20, dao.recolorPoints(1, day, day + 86_400_000L, PenColors.all[1].argb))
        assertEquals(0, dao.recolorPoints(2, day, day + 86_400_000L, null)) // 別の地図は塗りかえない
        assertTrue(dao.pointsOf(1).filter { it.time >= day }.all { it.color == PenColors.all[1].argb })
    }
}
