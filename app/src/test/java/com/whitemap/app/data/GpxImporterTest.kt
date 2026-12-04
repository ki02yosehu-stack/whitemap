package com.whitemap.app.data

import androidx.test.core.app.ApplicationProvider
import com.whitemap.app.WhiteMapApp
import com.whitemap.app.util.GpxWriter
import com.whitemap.app.util.LocalProjection
import com.whitemap.app.util.TrackGeometry
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.StringWriter
import kotlin.math.cos

/** 書き出し → アプリを入れ直す → 読みこみ で、地図が元どおりになること。 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class GpxImporterTest {
    private val app get() = ApplicationProvider.getApplicationContext<WhiteMapApp>()
    private val dao get() = app.database.mapDao()

    private val lat0 = 35.6812
    private val lon0 = 139.7671
    private val proj = LocalProjection(lat0, lon0)
    private val dLon = 1 / (111_319.0 * cos(Math.toRadians(lat0)))

    @Before
    fun cleanDatabase() {
        app.deleteDatabase("whitemap.db")
    }

    @After
    fun close() {
        app.database.close()
    }

    /** 同じ道を 3 回（徒歩）と、電車 1 回、目印 2 つ。時刻はミリ秒つき。 */
    private suspend fun recordSomeTrips() {
        var clock = 1_700_000_000_123L
        repeat(3) { trip ->
            val id = dao.insertTrack(TrackEntity(startTime = clock))
            for (i in 0..60) {
                clock += 3_217
                dao.insertPoint(
                    PointEntity(trackId = id, lat = lat0 + trip * 0.00003, lon = lon0 + i * 4 * dLon, time = clock, accuracy = 8f)
                )
            }
            dao.finishTrack(id, clock)
            clock += 86_400_000
        }
        val train = dao.insertTrack(TrackEntity(startTime = clock))
        for (i in 0..30) {
            clock += 12_000
            dao.insertPoint(
                PointEntity(trackId = train, lat = lat0 + 0.01, lon = lon0 + i * 333 * dLon, time = clock, accuracy = 60f)
            )
        }
        dao.insertLandmark(LandmarkEntity(lat = lat0 + 0.001, lon = lon0, name = "パン屋", createdAt = clock))
        dao.insertLandmark(LandmarkEntity(lat = lat0, lon = lon0 + 0.001, name = "川沿いのベンチ", createdAt = clock))
        dao.putNote(DiaryNoteEntity("2023-11-15", "はじめての散歩 <晴れ> & 風が強い", clock))
        dao.putNote(DiaryNoteEntity("2023-11-17", "電車で \"となり町\" へ", clock))
    }

    private suspend fun export(): String {
        val out = StringWriter()
        GpxWriter.write(out, dao.allPoints(), dao.allLandmarks(), dao.allNotes())
        return out.toString()
    }

    /** 地図に描かれる内容（線ごとの濃さと点の数、総延長、目印）。 */
    private suspend fun mapSummary(): String {
        val net = TrackGeometry.build(dao.allPoints(), proj)
        return "strokes=" + net.strokes.map { "level${it.level}x${it.coords.size}" } +
            " meters=%.1f".format(net.totalMeters) +
            " landmarks=" + dao.allLandmarks().map { Triple(it.lat, it.lon, it.name) } +
            " notes=" + dao.allNotes().map { it.date to it.text }
    }

    @Test
    fun exportThenImportIntoFreshAppRestoresTheSameMap() = runBlocking {
        recordSomeTrips()
        val before = mapSummary()
        val gpx = export()
        assertTrue("3 回通った道があるはず: $before", before.contains("level3"))

        dao.clearAll() // アンインストール → 入れ直し
        assertEquals(0, dao.allPoints().size)

        val result = GpxImporter(app.database).import(gpx.byteInputStream())
        assertEquals(4, result.trips)
        assertEquals(2, result.landmarks)
        assertEquals(0, result.skipped)
        assertEquals(lat0 to lon0, result.firstPoint)
        assertEquals(2, result.notes)
        assertTrue(before, before.contains("はじめての散歩 <晴れ> & 風が強い"))
        assertEquals(before, mapSummary())
    }

    @Test
    fun importingTwiceDoesNotDuplicateOrDarkenRoads() = runBlocking {
        recordSomeTrips()
        val gpx = export()
        dao.clearAll()
        GpxImporter(app.database).import(gpx.byteInputStream())
        val once = mapSummary()

        val again = GpxImporter(app.database).import(gpx.byteInputStream())
        assertEquals(0, again.trips)
        assertEquals(0, again.landmarks)
        assertEquals(6, again.skipped)
        assertEquals(0, again.notes)
        assertEquals(once, mapSummary())
    }

    @Test
    fun importingOwnExportWithoutReinstallingDoesNotDuplicate() = runBlocking {
        // 入れ直さずに、書き出したファイルをそのまま読みこんでも二重にならない
        recordSomeTrips()
        val before = mapSummary()
        val result = GpxImporter(app.database).import(export().byteInputStream())
        assertEquals(0, result.trips)
        assertEquals(6, result.skipped)
        assertEquals(before, mapSummary())
    }

    @Test
    fun importAddsToExistingRecords() = runBlocking {
        recordSomeTrips()
        val countBefore = dao.allPoints().size
        val other = """<gpx><trk><trkseg>
            <trkpt lat="36.0" lon="140.0"/><trkpt lat="36.0001" lon="140.0"/>
        </trkseg></trk></gpx>"""
        val result = GpxImporter(app.database).import(other.byteInputStream(), now = 5_000)
        assertEquals(1, result.trips)
        assertEquals(countBefore + 2, dao.allPoints().size)
        // 時刻のない点は 1 秒ごとに並ぶ
        assertEquals(listOf(5_000L, 6_000L), dao.allPoints().filter { it.lat >= 36.0 }.map { it.time })
    }

    @Test
    fun eachMapKeepsItsOwnTripsAndLandmarks() = runBlocking {
        // いつもの地図に記録してから、同じファイルを「旅行」に読みこむと、旅行の地図にも入る
        recordSomeTrips()
        val gpx = export()
        val trip = dao.insertMap(MapEntity(name = "旅行", color = PenColors.all[2].argb, createdAt = 1))
        val result = GpxImporter(app.database).import(gpx.byteInputStream(), mapId = trip)
        assertEquals(4, result.trips)
        assertEquals(2, result.landmarks)
        assertEquals(0, result.skipped)
        assertEquals(dao.pointsOf(DEFAULT_MAP_ID).size, dao.pointsOf(trip).size)
        assertEquals(2, dao.landmarksOf(trip).size)
        assertEquals(4, dao.tripCountOf(trip))
        // 同じ地図に 2 回目は飛ばす
        assertEquals(6, GpxImporter(app.database).import(gpx.byteInputStream(), mapId = trip).skipped)

        // 書き出しは地図ごと：旅行の地図に 1 つだけ足した目印は、いつもの地図の書き出しには入らない
        dao.insertLandmark(LandmarkEntity(lat = 36.0, lon = 140.0, name = "温泉", createdAt = 9, mapId = trip))
        val out = StringWriter()
        GpxWriter.write(out, dao.pointsOf(DEFAULT_MAP_ID), dao.landmarksOf(DEFAULT_MAP_ID))
        assertTrue(!out.toString().contains("温泉"))

        // 地図を消すと、その地図の旅・地点・目印だけが消える
        val usualPoints = dao.pointsOf(DEFAULT_MAP_ID).size
        dao.deleteMap(trip)
        assertEquals(0, dao.pointsOf(trip).size)
        assertEquals(0, dao.landmarksOf(trip).size)
        assertEquals(usualPoints, dao.allPoints().size)
        assertEquals(2, dao.allLandmarks().size)
        assertEquals(listOf(DEFAULT_MAP_ID), dao.allMaps().map { it.id })
    }

    /** 地図ごとの中身（地図の名前・色 → 旅の回数・点の数・目印）。 */
    private suspend fun mapsSummary(): Map<Pair<String, Int>, Triple<Int, Int, List<String>>> =
        dao.allMaps().associate { m ->
            (m.name to m.color) to Triple(dao.tripCountOf(m.id), dao.pointsOf(m.id).size, dao.landmarksOf(m.id).map { it.name })
        }

    private suspend fun exportAllMaps(): String {
        val out = StringWriter()
        GpxWriter.write(
            out, dao.pointsOfAllMaps(), dao.allLandmarks(), dao.allNotes(),
            dao.allMaps(), dao.allTracks().associate { it.id to it.mapId },
        )
        return out.toString()
    }

    @Test
    fun exportingAllMapsRestoresEachMapWithItsNameAndColor() = runBlocking {
        recordSomeTrips() // いつもの地図
        val red = PenColors.all[2].argb
        val trip = dao.insertMap(MapEntity(name = "旅行 <夏>", color = red, createdAt = 1))
        val t = dao.insertTrack(TrackEntity(startTime = 1_800_000_000_000, mapId = trip))
        dao.insertPoints((0..20).map { PointEntity(trackId = t, lat = 36.0 + it * 0.0001, lon = 140.0, time = 1_800_000_000_000 + it * 3_000L, accuracy = 5f) })
        dao.insertLandmark(LandmarkEntity(lat = 36.0, lon = 140.0, name = "温泉", createdAt = 9, mapId = trip))
        dao.insertMap(MapEntity(name = "通勤", color = PenColors.all[1].argb, createdAt = 2)) // 空の地図
        val before = mapsSummary()
        val gpx = exportAllMaps()

        // アンインストール → 入れ直し（最初の地図だけがある状態）
        dao.clearAll()
        dao.allMaps().filter { it.id != DEFAULT_MAP_ID }.forEach { dao.deleteMap(it.id) }
        assertEquals(1, dao.allMaps().size)

        val result = GpxImporter(app.database).import(gpx.byteInputStream(), mapId = DEFAULT_MAP_ID)
        assertEquals(2, result.maps) // 旅行と通勤を作る（いつもの地図は名前が同じなのでそこへ）
        assertEquals(5, result.trips)
        assertEquals(3, result.landmarks)
        assertEquals(before, mapsSummary())

        // もう一度読みこんでも、地図も旅も増えない
        val again = GpxImporter(app.database).import(gpx.byteInputStream(), mapId = DEFAULT_MAP_ID)
        assertEquals(0, again.maps)
        assertEquals(0, again.trips)
        assertEquals(before, mapsSummary())
    }

    @Test
    fun oneMapExportGoesBackToThatMapEvenIfAnotherIsSelected() = runBlocking {
        val trip = dao.insertMap(MapEntity(name = "旅行", color = PenColors.all[2].argb, createdAt = 1))
        val t = dao.insertTrack(TrackEntity(startTime = 1_800_000_000_000, mapId = trip))
        dao.insertPoints((0..5).map { PointEntity(trackId = t, lat = 36.0 + it * 0.0001, lon = 140.0, time = 1_800_000_000_000 + it * 3_000L, accuracy = 5f) })
        val out = StringWriter()
        GpxWriter.write(
            out, dao.pointsOf(trip), dao.landmarksOf(trip), emptyList(),
            dao.allMaps().filter { it.id == trip }, dao.allTracks().associate { it.id to it.mapId },
        )
        dao.deleteMap(trip)

        // いつもの地図を選んだまま読みこんでも、「旅行」の地図ができてそこに入る
        val result = GpxImporter(app.database).import(out.toString().byteInputStream(), mapId = DEFAULT_MAP_ID)
        assertEquals(1, result.maps)
        val restored = dao.allMaps().single { it.name == "旅行" }
        assertEquals(PenColors.all[2].argb, restored.color)
        assertEquals(6, dao.pointsOf(restored.id).size)
        assertEquals(0, dao.pointsOf(DEFAULT_MAP_ID).size)
    }

    @Test
    fun penColorsComeBackAfterReinstalling() = runBlocking {
        // 1 回目は途中で朱に持ち替え、2 回目は同じ道を藍で
        val red = PenColors.all[2].argb
        val blue = PenColors.all[1].argb
        var clock = 1_700_000_000_000L
        for ((trip, pen) in listOf<(Int) -> Int?>({ if (it < 30) null else red }, { blue }).withIndex()) {
            val id = dao.insertTrack(TrackEntity(startTime = clock))
            for (i in 0..(if (trip == 0) 60 else 20)) {
                clock += 3_000
                dao.insertPoint(PointEntity(trackId = id, lat = lat0, lon = lon0 + i * 4 * dLon, time = clock, accuracy = 8f, color = pen(i)))
            }
            dao.finishTrack(id, clock)
            clock += 86_400_000
        }
        fun summary(points: List<PointEntity>) = TrackGeometry.build(points, proj).strokes
            .map { "level${it.level}/${Integer.toHexString(it.color)}x${it.coords.size}" }
        val before = summary(dao.allPoints())
        assertTrue(before.toString(), before.any { it.contains(Integer.toHexString(blue)) } && before.any { it.contains(Integer.toHexString(red)) })
        val gpx = export()

        dao.clearAll()
        GpxImporter(app.database).import(gpx.byteInputStream())
        assertEquals(before, summary(dao.allPoints()))
        assertEquals(30, dao.allPoints().count { it.color == null })
    }
}
