package com.whitemap.app.util

import com.whitemap.app.data.LandmarkEntity
import com.whitemap.app.data.MapEntity
import com.whitemap.app.data.PointEntity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.StringWriter

class GpxReaderTest {
    private fun read(xml: String) = GpxReader.read(xml.byteInputStream())

    @Test
    fun readsBackWhatTheAppExports() {
        val points = listOf(
            PointEntity(trackId = 1, lat = 35.6812, lon = 139.7671, time = 1_700_000_000_000, accuracy = 5f),
            PointEntity(trackId = 1, lat = 35.68130001, lon = 139.76720002, time = 1_700_000_002_400, accuracy = 5f),
            PointEntity(trackId = 2, lat = 35.7, lon = 139.8, time = 1_700_100_000_000, accuracy = 5f),
        )
        val landmarks = listOf(
            LandmarkEntity(lat = 35.69, lon = 139.77, name = "パン屋 <A&B> \"1\"", createdAt = 1_700_000_500_000),
        )
        val out = StringWriter()
        GpxWriter.write(out, points, landmarks)

        val data = read(out.toString())
        assertEquals(2, data.tracks.size)
        assertEquals(2, data.tracks[0].size)
        // 位置は 1 桁も変わらない。時刻は秒単位に丸められる
        assertEquals(35.68130001, data.tracks[0][1].lat, 0.0)
        assertEquals(139.76720002, data.tracks[0][1].lon, 0.0)
        assertEquals(1_700_000_002_000, data.tracks[0][1].time)
        assertEquals(1_700_100_000_000, data.tracks[1][0].time)
        assertEquals(GpxWaypoint(35.69, 139.77, "パン屋 <A&B> \"1\"", 1_700_000_500_000), data.waypoints.single())
    }

    @Test
    fun readsGpxFromOtherApps() {
        val data = read(
            """<?xml version="1.0"?>
            <gpx version="1.1" creator="other" xmlns="http://www.topografix.com/GPX/1/1">
              <metadata><name>ignored</name><time>2020-01-01T00:00:00Z</time></metadata>
              <wpt lat="35.1" lon="139.1"><ele>12</ele></wpt>
              <trk><name>morning</name>
                <trkseg>
                  <trkpt lat="35.0" lon="139.0"><ele>3.5</ele><time>2026-11-08T10:00:00.250+09:00</time></trkpt>
                  <trkpt lat="35.001" lon="139.0"></trkpt>
                </trkseg>
                <trkseg><trkpt lat="35.002" lon="139.0"/></trkseg>
              </trk>
              <trk><trkseg></trkseg></trk>
            </gpx>"""
        )
        assertEquals("中身のない trk は無視、trkseg はまとめて 1 回の旅", 1, data.tracks.size)
        assertEquals(3, data.tracks[0].size)
        assertEquals(GpxReader.parseTime("2026-11-08T01:00:00.250Z"), data.tracks[0][0].time)
        assertNull(data.tracks[0][1].time)
        assertEquals("", data.waypoints.single().name)
    }

    @Test
    fun skipsBrokenPositions() {
        val data = read(
            """<gpx><trk><trkseg>
                <trkpt lat="abc" lon="139.0"/><trkpt lon="139.0"/><trkpt lat="95" lon="139"/>
                <trkpt lat="35.0" lon="139.0"/>
            </trkseg></trk></gpx>"""
        )
        assertEquals(1, data.tracks.single().size)
    }

    @Test
    fun rejectsFilesThatAreNotGpx() {
        assertTrue(runCatching { read("this is not xml") }.isFailure)
        val other = read("<html><body>hello</body></html>")
        assertTrue(other.tracks.isEmpty() && other.waypoints.isEmpty())
    }

    @Test
    fun readsDiaryNotesAndIgnoresOtherExtensions() {
        val data = read(
            """<gpx xmlns="http://www.topografix.com/GPX/1/1" xmlns:other="urn:other">
              <trk><extensions><other:note date="2026-01-01">ほかのアプリの拡張</other:note></extensions>
                <trkseg><trkpt lat="35.0" lon="139.0"/></trkseg></trk>
              <extensions>
                <wm:note xmlns:wm="urn:whitemap:gpx:1" date="2026-12-01">銀杏 &amp; 焼き芋</wm:note>
                <wm:note xmlns:wm="urn:whitemap:gpx:1" date="not-a-date">壊れた日付</wm:note>
                <wm:note xmlns:wm="urn:whitemap:gpx:1" date="2026-12-02">   </wm:note>
              </extensions>
            </gpx>"""
        )
        assertEquals(1, data.tracks.size)
        // このアプリのメモだけを読む。空のメモ・壊れた日付は捨てる
        assertEquals(listOf(GpxNote("2026-12-01", "銀杏 & 焼き芋")), data.notes)
    }

    @Test
    fun readsMapsAndWhichMapEachTripAndLandmarkBelongsTo() {
        val data = read(
            """<gpx xmlns="http://www.topografix.com/GPX/1/1" xmlns:wm="urn:whitemap:gpx:1">
              <wpt lat="35.0" lon="139.0"><name>温泉</name><extensions><wm:mapRef>7</wm:mapRef></extensions></wpt>
              <wpt lat="35.1" lon="139.0"><name>地図なし</name></wpt>
              <trk><name>a</name><extensions><wm:mapRef>7</wm:mapRef></extensions><trkseg><trkpt lat="35.0" lon="139.0"/></trkseg></trk>
              <trk><name>b</name><trkseg><trkpt lat="35.0" lon="139.1"/></trkseg></trk>
              <extensions>
                <wm:map key="7" name="旅行 &lt;夏&gt;" color="#B8402A"/>
                <wm:map key="8" name="" color="#000000"/>
                <wm:map key="9" name="色がこわれている" color="red"/>
              </extensions>
            </gpx>"""
        )
        assertEquals(listOf(GpxMap("7", "旅行 <夏>", 0xFFB8402A.toInt())), data.maps)
        assertEquals("7", data.trackMapKey(0))
        assertNull(data.trackMapKey(1))
        assertEquals(listOf("7", null), data.waypoints.map { it.mapKey })
    }

    @Test
    fun writesMapColorsAsHex() {
        val out = StringWriter()
        GpxWriter.write(
            out, emptyList(), emptyList(), emptyList(),
            listOf(MapEntity(id = 3, name = "藍", color = 0xFF1F3F73.toInt(), createdAt = 0)),
        )
        assertTrue(out.toString(), out.toString().contains("""<wm:map key="3" name="藍" color="#1F3F73"/>"""))
        assertEquals(0xFF1F3F73.toInt(), read(out.toString()).maps.single().color)
    }

    @Test
    fun keepsPenColorsWithinOneTrip() {
        val red = 0xFFB8402A.toInt()
        val points = (0 until 6).map { i ->
            PointEntity(trackId = 1, lat = 35.68 + i * 1e-4, lon = 139.76, time = 1_700_000_000_000 + i * 1000L, accuracy = 5f,
                color = if (i in 2..3) red else null)
        }
        val out = StringWriter()
        GpxWriter.write(out, points, emptyList())
        val xml = out.toString()
        // 旅は 1 つのまま、色が変わるところで区間（trkseg）を分ける
        assertEquals(1, Regex("<trk>").findAll(xml).count())
        assertEquals(3, Regex("<trkseg>").findAll(xml).count())
        assertTrue(xml, xml.contains("<wm:pen>#B8402A</wm:pen>"))

        val data = read(xml)
        assertEquals(1, data.tracks.size)
        assertEquals(listOf(null, null, red, red, null, null), data.tracks[0].map { it.pen })
    }

    @Test
    fun ignoresBrokenPenColors() {
        val data = read(
            """<gpx xmlns:wm="urn:whitemap:gpx:1"><trk><trkseg>
              <trkpt lat="35" lon="139"/>
              <extensions><wm:pen>ぺん</wm:pen></extensions>
            </trkseg></trk></gpx>""",
        )
        assertNull(data.tracks.single().single().pen)
    }
}
