package com.whitemap.app.util

import com.whitemap.app.data.DiaryNoteEntity
import com.whitemap.app.data.LandmarkEntity
import com.whitemap.app.data.MapEntity
import com.whitemap.app.data.PointEntity
import java.io.Writer
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

/**
 * 記録した道と目印を GPX 1.1 形式で書き出す。
 * 日記のメモと地図（名前・ペンの色）は、GPX の拡張（extensions）として入れる（他のアプリは読み飛ばす）。
 *
 * 地図を渡したときは、ファイルの最後に地図の一覧（`<wm:map key="1" name="旅行" color="#B8402A"/>`）を書き、
 * 旅と目印にはどの地図のものか（`<wm:mapRef>1</wm:mapRef>`）を添える。読みこむと地図ごとに戻せる。
 */
object GpxWriter {
    /** 日記のメモを入れる拡張の名前空間。 */
    const val NAMESPACE = "urn:whitemap:gpx:1"

    fun write(
        out: Writer,
        points: List<PointEntity>,
        landmarks: List<LandmarkEntity>,
        notes: List<DiaryNoteEntity> = emptyList(),
        /** 書き出す地図。空なら地図の情報は書かない。 */
        maps: List<MapEntity> = emptyList(),
        /** 旅の id → 地図の id。 */
        trackMapIds: Map<Long, Long> = emptyMap(),
    ) {
        val mapKeys = maps.map { it.id }.toSet()
        fun mapRef(mapId: Long?): String =
            if (mapId != null && mapId in mapKeys) "<extensions><wm:mapRef>$mapId</wm:mapRef></extensions>" else ""
        val iso = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", Locale.US).apply {
            timeZone = TimeZone.getTimeZone("UTC")
        }
        out.appendLine("""<?xml version="1.0" encoding="UTF-8"?>""")
        out.appendLine(
            """<gpx version="1.1" creator="WhiteMap" xmlns="http://www.topografix.com/GPX/1/1" xmlns:wm="$NAMESPACE">"""
        )
        for (l in landmarks) {
            out.appendLine("""  <wpt lat="${l.lat}" lon="${l.lon}">""")
            out.appendLine("""    <time>${iso.format(Date(l.createdAt))}</time>""")
            out.appendLine("""    <name>${escape(l.name)}</name>""")
            mapRef(l.mapId).takeIf { it.isNotEmpty() }?.let { out.appendLine("    $it") }
            out.appendLine("""  </wpt>""")
        }
        points.groupBy { it.trackId }.forEach { (trackId, pts) ->
            out.appendLine("""  <trk><name>trip $trackId</name>${mapRef(trackMapIds[trackId])}""")
            // ペンを持ち替えたところで trkseg を分け、地図のペン以外の色は <wm:pen> で添える
            var start = 0
            while (start < pts.size) {
                var end = start
                while (end + 1 < pts.size && pts[end + 1].color == pts[start].color) end++
                out.appendLine("""   <trkseg>""")
                for (i in start..end) {
                    val p = pts[i]
                    out.appendLine(
                        """    <trkpt lat="${p.lat}" lon="${p.lon}"><time>${iso.format(Date(p.time))}</time></trkpt>"""
                    )
                }
                pts[start].color?.let { out.appendLine("""    <extensions><wm:pen>${hex(it)}</wm:pen></extensions>""") }
                out.appendLine("""   </trkseg>""")
                start = end + 1
            }
            out.appendLine("""  </trk>""")
        }
        val written = notes.filter { it.text.isNotBlank() }
        if (written.isNotEmpty() || maps.isNotEmpty()) {
            out.appendLine("""  <extensions>""")
            for (m in maps) {
                out.appendLine("""    <wm:map key="${m.id}" name="${escape(m.name)}" color="${hex(m.color)}"/>""")
            }
            for (n in written) {
                out.appendLine("""    <wm:note xmlns:wm="$NAMESPACE" date="${escape(n.date)}">${escape(n.text)}</wm:note>""")
            }
            out.appendLine("""  </extensions>""")
        }
        out.appendLine("</gpx>")
        out.flush()
    }

    /** ARGB を "#RRGGBB" にする。 */
    fun hex(argb: Int): String = "#%06X".format(argb and 0xFFFFFF)

    fun escape(s: String): String = buildString {
        for (c in s) when (c) {
            '&' -> append("&amp;")
            '<' -> append("&lt;")
            '>' -> append("&gt;")
            '"' -> append("&quot;")
            '\'' -> append("&apos;")
            else -> append(c)
        }
    }
}
