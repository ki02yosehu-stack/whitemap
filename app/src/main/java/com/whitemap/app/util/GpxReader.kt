package com.whitemap.app.util

import org.xml.sax.Attributes
import org.xml.sax.helpers.DefaultHandler
import java.io.InputStream
import java.time.OffsetDateTime
import javax.xml.parsers.SAXParserFactory

/** GPX ファイルから読み取った内容。 */
data class GpxData(
    val tracks: List<List<GpxPoint>>,
    val waypoints: List<GpxWaypoint>,
    /** このアプリが書き出した日記のメモ。 */
    val notes: List<GpxNote> = emptyList(),
    /** このアプリが書き出した地図（名前とペンの色）。 */
    val maps: List<GpxMap> = emptyList(),
    /** 旅ごとの地図の key（[tracks] と同じ順。地図の情報がない旅は null）。空なら、どの旅にも地図の情報はない。 */
    val trackMapKeys: List<String?> = emptyList(),
) {
    /** i 番目の旅の地図の key。 */
    fun trackMapKey(i: Int): String? = trackMapKeys.getOrNull(i)
}

/** @property pen ペンの色（ARGB）。このアプリが地図のペン以外の色で記録した点だけ。 */
data class GpxPoint(val lat: Double, val lon: Double, val time: Long?, val pen: Int? = null)

data class GpxWaypoint(
    val lat: Double,
    val lon: Double,
    val name: String,
    val time: Long?,
    /** どの地図の目印か（このアプリが書き出したファイルのみ）。 */
    val mapKey: String? = null,
)

/** 地図の名前とペンの色（ARGB）。key はファイルの中で旅・目印から地図を指すための値。 */
data class GpxMap(val key: String, val name: String, val color: Int)

/** 日記のメモ。date は "2026-12-01" の形。 */
data class GpxNote(val date: String, val text: String)

/**
 * GPX 1.1 を読む。このアプリが書き出したファイルのほか、他のアプリの GPX（trk / wpt）も読める。
 * trk 1 つを「1 回の旅」として扱う。
 */
object GpxReader {
    fun read(input: InputStream): GpxData {
        val factory = SAXParserFactory.newInstance().apply { isNamespaceAware = true }
        // 外部ファイルを読みに行くような XML は受け付けない（対応していないパーサーでは無視）
        runCatching { factory.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true) }
        runCatching { factory.setFeature("http://xml.org/sax/features/external-general-entities", false) }
        runCatching { factory.setFeature("http://xml.org/sax/features/external-parameter-entities", false) }
        val handler = Handler()
        factory.newSAXParser().parse(input, handler)
        return GpxData(
            handler.tracks, handler.waypoints, handler.notes, handler.maps,
            if (handler.trackMapKeys.any { it != null }) handler.trackMapKeys else emptyList(),
        )
    }

    /** "#RRGGBB" を ARGB（不透明）にする。 */
    fun parseColor(text: String?): Int? {
        val hex = text?.trim()?.removePrefix("#") ?: return null
        if (hex.length != 6) return null
        return hex.toIntOrNull(16)?.let { it or 0xFF000000.toInt() }
    }

    fun parseTime(text: String): Long? =
        runCatching { OffsetDateTime.parse(text.trim()).toInstant().toEpochMilli() }.getOrNull()

    private class Handler : DefaultHandler() {
        val tracks = ArrayList<List<GpxPoint>>()
        val waypoints = ArrayList<GpxWaypoint>()
        val notes = ArrayList<GpxNote>()
        val maps = ArrayList<GpxMap>()
        val trackMapKeys = ArrayList<String?>()
        private var noteDate: String? = null
        private var inMapRef = false
        private var inPen = false
        private var segmentStart = -1
        private var segmentPen: Int? = null
        private var trackMapKey: String? = null
        private var waypointMapKey: String? = null

        private var track: ArrayList<GpxPoint>? = null
        private var inPoint = false
        private var inWaypoint = false
        private var lat = 0.0
        private var lon = 0.0
        private var valid = false
        private var time: Long? = null
        private var name: String? = null
        private val text = StringBuilder()

        private fun tag(localName: String?, qName: String?): String =
            (if (localName.isNullOrEmpty()) qName.orEmpty() else localName).substringAfter(':')

        override fun startElement(uri: String?, localName: String?, qName: String?, attrs: Attributes) {
            text.setLength(0)
            when (tag(localName, qName)) {
                "trk" -> {
                    track = ArrayList()
                    trackMapKey = null
                }
                "trkpt" -> if (track != null) {
                    inPoint = true
                    readPosition(attrs)
                }
                "wpt" -> {
                    inWaypoint = true
                    readPosition(attrs)
                }
                // ほかのアプリが同じ名前の拡張を使っていても、このアプリのメモだけを読む
                "note" -> if (uri == GpxWriter.NAMESPACE) noteDate = attrs.getValue("date")?.trim()
                "mapRef" -> inMapRef = uri == GpxWriter.NAMESPACE
                "trkseg" -> if (track != null) {
                    segmentStart = track!!.size
                    segmentPen = null
                }
                "pen" -> inPen = uri == GpxWriter.NAMESPACE
                "map" -> if (uri == GpxWriter.NAMESPACE) readMap(attrs)
            }
        }

        private fun readMap(attrs: Attributes) {
            val key = attrs.getValue("key")?.trim().orEmpty()
            val name = attrs.getValue("name")?.trim().orEmpty()
            if (key.isEmpty() || name.isEmpty()) return
            val color = parseColor(attrs.getValue("color")) ?: return
            if (maps.none { it.key == key }) maps.add(GpxMap(key, name, color))
        }

        private fun readPosition(attrs: Attributes) {
            val la = attrs.getValue("lat")?.toDoubleOrNull()
            val lo = attrs.getValue("lon")?.toDoubleOrNull()
            valid = la != null && lo != null && la in -90.0..90.0 && lo in -180.0..180.0
            lat = la ?: 0.0
            lon = lo ?: 0.0
            time = null
            name = null
            waypointMapKey = null
        }

        override fun characters(ch: CharArray, start: Int, length: Int) {
            text.append(ch, start, length)
        }

        override fun endElement(uri: String?, localName: String?, qName: String?) {
            when (tag(localName, qName)) {
                "time" -> if (inPoint || inWaypoint) time = parseTime(text.toString())
                "name" -> if (inWaypoint) name = text.toString().trim()
                "trkpt" -> {
                    if (inPoint && valid) track?.add(GpxPoint(lat, lon, time))
                    inPoint = false
                }
                "pen" -> if (inPen) {
                    if (segmentStart >= 0) segmentPen = parseColor(text.toString())
                    inPen = false
                }
                // ペンの色は trkseg の最後に書いてあるので、終わったところでその区間の点に付ける
                "trkseg" -> {
                    val t = track
                    val pen = segmentPen
                    if (t != null && pen != null && segmentStart >= 0) {
                        for (i in segmentStart until t.size) t[i] = t[i].copy(pen = pen)
                    }
                    segmentStart = -1
                    segmentPen = null
                }
                "mapRef" -> if (inMapRef) {
                    val key = text.toString().trim().ifEmpty { null }
                    if (inWaypoint) waypointMapKey = key else if (track != null) trackMapKey = key
                    inMapRef = false
                }
                "wpt" -> {
                    if (valid) waypoints.add(GpxWaypoint(lat, lon, name.orEmpty(), time, waypointMapKey))
                    inWaypoint = false
                }
                "trk" -> {
                    track?.takeIf { it.isNotEmpty() }?.let {
                        tracks.add(it)
                        trackMapKeys.add(trackMapKey)
                    }
                    track = null
                }
                "note" -> {
                    val date = noteDate
                    val body = text.toString().trim()
                    if (date != null && body.isNotEmpty() &&
                        runCatching { java.time.LocalDate.parse(date) }.isSuccess
                    ) notes.add(GpxNote(date, body))
                    noteDate = null
                }
            }
            text.setLength(0)
        }
    }
}
