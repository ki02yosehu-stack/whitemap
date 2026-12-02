package com.whitemap.app.util

import com.whitemap.app.data.DiaryNoteEntity
import com.whitemap.app.data.LandmarkEntity
import com.whitemap.app.data.PointEntity
import java.io.Writer
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

/**
 * 記録した道と目印を GPX 1.1 形式で書き出す。
 * 日記のメモは、GPX の拡張（extensions）としてファイルの最後に入れる（他のアプリは読み飛ばす）。
 */
object GpxWriter {
    /** 日記のメモを入れる拡張の名前空間。 */
    const val NAMESPACE = "urn:whitemap:gpx:1"

    fun write(
        out: Writer,
        points: List<PointEntity>,
        landmarks: List<LandmarkEntity>,
        notes: List<DiaryNoteEntity> = emptyList(),
    ) {
        val iso = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", Locale.US).apply {
            timeZone = TimeZone.getTimeZone("UTC")
        }
        out.appendLine("""<?xml version="1.0" encoding="UTF-8"?>""")
        out.appendLine(
            """<gpx version="1.1" creator="WhiteMap" xmlns="http://www.topografix.com/GPX/1/1">"""
        )
        for (l in landmarks) {
            out.appendLine("""  <wpt lat="${l.lat}" lon="${l.lon}">""")
            out.appendLine("""    <time>${iso.format(Date(l.createdAt))}</time>""")
            out.appendLine("""    <name>${escape(l.name)}</name>""")
            out.appendLine("""  </wpt>""")
        }
        points.groupBy { it.trackId }.forEach { (trackId, pts) ->
            out.appendLine("""  <trk><name>trip $trackId</name><trkseg>""")
            for (p in pts) {
                out.appendLine(
                    """    <trkpt lat="${p.lat}" lon="${p.lon}"><time>${iso.format(Date(p.time))}</time></trkpt>"""
                )
            }
            out.appendLine("""  </trkseg></trk>""")
        }
        val written = notes.filter { it.text.isNotBlank() }
        if (written.isNotEmpty()) {
            out.appendLine("""  <extensions>""")
            for (n in written) {
                out.appendLine("""    <wm:note xmlns:wm="$NAMESPACE" date="${escape(n.date)}">${escape(n.text)}</wm:note>""")
            }
            out.appendLine("""  </extensions>""")
        }
        out.appendLine("</gpx>")
        out.flush()
    }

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
