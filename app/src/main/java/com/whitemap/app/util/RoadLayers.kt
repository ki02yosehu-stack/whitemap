package com.whitemap.app.util

import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min

/**
 * 描画を軽くするために、道を「細かさ（LOD）」と「区画（タイル）」ごとに分けておいたもの。
 *
 * - 縮小して広い範囲を見ているときは、画面上で 1px にも満たない曲がりを省いた、点の少ない線を描く。
 * - 画面に入っている区画の線だけを描く。
 *
 * どちらも毎フレームの描画で扱う点の数を減らすためで、見た目はほとんど変わらない。
 */
class RoadLayers private constructor(val lods: List<Lod>) {

    /**
     * ひとまとまりの線。同じ区画・同じ濃さ（[level]）・同じペン（[color]）の線をまとめている。
     * minX〜maxY はこのまとまりが実際に描く範囲（ローカル座標、m）。
     */
    class Bucket(
        val level: Int,
        /** ペンの色（ARGB）。[RoadStroke.DEFAULT_PEN] なら地図のペンの色。 */
        val color: Int,
        val minX: Float,
        val minY: Float,
        val maxX: Float,
        val maxY: Float,
        val lines: List<FloatArray>,
    ) {
        val vertexCount: Int get() = lines.sumOf { it.size / 2 }

        fun intersects(x0: Double, y0: Double, x1: Double, y1: Double): Boolean =
            maxX >= x0 && minX <= x1 && maxY >= y0 && minY <= y1
    }

    /** 1 つの細かさ。tolerance（m）以内のずれは省いてある。buckets は薄い（level の小さい）順。 */
    class Lod(val tolerance: Float, val tileSize: Double, val buckets: List<Bucket>)

    /** 1m を scale ピクセルで描くとき、見た目が変わらない範囲でいちばん粗い細かさ。 */
    fun lodFor(scale: Float, maxErrorPx: Float = MAX_ERROR_PX): Lod {
        var chosen = lods[0]
        for (lod in lods) if (lod.tolerance * scale <= maxErrorPx) chosen = lod
        return chosen
    }

    companion object {
        /** 省いてよいずれ（画面上の px）。線の太さ（2〜3.2dp ≒ 5〜8px）よりずっと小さい。 */
        const val MAX_ERROR_PX = 1f

        /** 各細かさで省くずれ（m）。0 は記録したまま。 */
        val TOLERANCES = floatArrayOf(0f, 0.25f, 1f, 4f, 16f, 64f, 256f, 1024f)

        /** level はこれ以上を同じに扱う（描くときの濃さは 4 段階）。 */
        const val MAX_LEVEL = 4

        val EMPTY = RoadLayers(TOLERANCES.map { Lod(it, tileSizeFor(it), emptyList()) })

        /** その細かさで使う区画の大きさ（m）。その細かさで見る画面の幅より少し小さいくらい。 */
        private fun tileSizeFor(tolerance: Float): Double = max(250.0, tolerance * 1000.0)

        fun build(strokes: List<RoadStroke>): RoadLayers {
            if (strokes.isEmpty()) return EMPTY
            val joined = join(strokes)
            return RoadLayers(TOLERANCES.map { tol -> buildLod(joined, tol) })
        }

        /**
         * 同じ濃さ・同じペンで描く線どうしが端でつながっていれば、1 本にまとめる。
         * 道は通った回数が変わるところで切れているが、4 回以上はどれも同じ黒なので、切れたままだと
         * 短い線が何万本にもなり、縮小しても描く点が減らない。つなぐ点がまったく同じ位置なので、見た目は変わらない。
         */
        fun join(strokes: List<RoadStroke>): List<RoadStroke> {
            val out = ArrayList<RoadStroke>()
            val groups = strokes.groupBy { min(it.level, MAX_LEVEL) to it.color }
            for ((style, group) in groups.entries.sortedBy { it.key.first }) {
                val (level, color) = style
                val startsAt = HashMap<Long, ArrayDeque<Int>>()
                val endPoints = HashSet<Long>()
                group.forEachIndexed { i, st ->
                    val c = st.coords
                    startsAt.getOrPut(pointKey(c[0], c[1])) { ArrayDeque() }.add(i)
                    endPoints.add(pointKey(c[c.size - 2], c[c.size - 1]))
                }
                val used = BooleanArray(group.size)
                fun chainFrom(first: Int) {
                    val line = FloatBuilder(group[first].coords)
                    used[first] = true
                    while (true) {
                        val queue = startsAt[line.endKey()] ?: break
                        while (queue.isNotEmpty() && used[queue.first()]) queue.removeFirst()
                        val next = queue.removeFirstOrNull() ?: break
                        used[next] = true
                        line.appendSkippingFirst(group[next].coords)
                    }
                    out.add(RoadStroke(level, line.toArray(), color))
                }
                // 線の始まり（ほかの線の終わりにつながっていない線）から先につなぐ
                group.forEachIndexed { i, st ->
                    if (!used[i] && pointKey(st.coords[0], st.coords[1]) !in endPoints) chainFrom(i)
                }
                for (i in group.indices) if (!used[i]) chainFrom(i)
            }
            return out
        }

        private fun pointKey(x: Float, y: Float): Long =
            (x.toRawBits().toLong() shl 32) or (y.toRawBits().toLong() and 0xFFFFFFFFL)

        private class FloatBuilder(first: FloatArray) {
            private var data = first.copyOf(max(first.size * 2, 16))
            private var size = first.size

            fun endKey(): Long = pointKey(data[size - 2], data[size - 1])

            fun appendSkippingFirst(c: FloatArray) {
                val add = c.size - 2
                if (size + add > data.size) data = data.copyOf(max(data.size * 2, size + add))
                System.arraycopy(c, 2, data, size, add)
                size += add
            }

            fun toArray(): FloatArray = data.copyOf(size)
        }

        private fun buildLod(strokes: List<RoadStroke>, tolerance: Float): Lod {
            val tile = tileSizeFor(tolerance)
            // ペンの色 → (区画, 濃さ) → 線
            val groups = HashMap<Int, HashMap<Long, Group>>()
            for (stroke in strokes) {
                val level = stroke.level
                val byTile = groups.getOrPut(stroke.color) { HashMap() }
                val coords = if (tolerance > 0f) simplify(stroke.coords, tolerance) else stroke.coords
                splitIntoTiles(coords, tile) { tx, ty, piece ->
                    byTile.getOrPut(groupKey(tx, ty, level)) { Group(level, stroke.color) }.add(piece)
                }
            }
            val buckets = groups.values.flatMap { it.values }
                .map { it.toBucket() }
                .sortedBy { it.level }
            return Lod(tolerance, tile, buckets)
        }

        private fun groupKey(tx: Int, ty: Int, level: Int): Long =
            ((tx.toLong() and 0xFFFFFFF) shl 32) or ((ty.toLong() and 0xFFFFFFF) shl 4) or level.toLong()

        /**
         * 線を区画ごとに切り分ける。区画をまたぐ点は両方に入れるので、切れ目はできない。
         * 区画は各部分の最初の点で決める（長い直線が区画をはみ出しても、範囲は実際の線から計算する）。
         */
        private inline fun splitIntoTiles(c: FloatArray, tile: Double, emit: (Int, Int, FloatArray) -> Unit) {
            val n = c.size / 2
            var start = 0
            var tx = floor(c[0] / tile).toInt()
            var ty = floor(c[1] / tile).toInt()
            for (i in 1 until n) {
                val ix = floor(c[i * 2] / tile).toInt()
                val iy = floor(c[i * 2 + 1] / tile).toInt()
                if (ix != tx || iy != ty) {
                    // start..i（区画の外に出た点まで）を 1 本にする
                    emit(tx, ty, c.copyOfRange(start * 2, i * 2 + 2))
                    start = i
                    tx = ix
                    ty = iy
                }
            }
            val piece = if (start == 0) c else c.copyOfRange(start * 2, c.size)
            // 1 点だけ残ったら、点（丸）として描けるよう同じ点を 2 つ並べる
            emit(tx, ty, if (piece.size >= 4) piece else floatArrayOf(piece[0], piece[1], piece[0], piece[1]))
        }

        /**
         * Douglas–Peucker 法で、tolerance（m）以内のずれしかない点を省く。最初と最後の点は残す。
         */
        fun simplify(c: FloatArray, tolerance: Float): FloatArray {
            val n = c.size / 2
            if (n <= 2) return c
            val keep = BooleanArray(n)
            keep[0] = true
            keep[n - 1] = true
            val stack = IntArray(n * 2)
            var sp = 0
            stack[sp++] = 0
            stack[sp++] = n - 1
            val tol2 = tolerance.toDouble() * tolerance
            while (sp > 0) {
                val b = stack[--sp]
                val a = stack[--sp]
                if (b - a < 2) continue
                val ax = c[a * 2].toDouble()
                val ay = c[a * 2 + 1].toDouble()
                val dx = c[b * 2] - ax
                val dy = c[b * 2 + 1] - ay
                val len2 = dx * dx + dy * dy
                var worst = -1.0
                var worstAt = -1
                for (i in a + 1 until b) {
                    val px = c[i * 2] - ax
                    val py = c[i * 2 + 1] - ay
                    // 線分（端点が同じなら点）からの距離の 2 乗
                    val d2 = if (len2 == 0.0) {
                        px * px + py * py
                    } else {
                        val t = ((px * dx + py * dy) / len2).coerceIn(0.0, 1.0)
                        val ex = px - t * dx
                        val ey = py - t * dy
                        ex * ex + ey * ey
                    }
                    if (d2 > worst) {
                        worst = d2
                        worstAt = i
                    }
                }
                if (worst > tol2) {
                    keep[worstAt] = true
                    stack[sp++] = a
                    stack[sp++] = worstAt
                    stack[sp++] = worstAt
                    stack[sp++] = b
                }
            }
            var kept = 0
            for (k in keep) if (k) kept++
            if (kept == n) return c
            val out = FloatArray(kept * 2)
            var j = 0
            for (i in 0 until n) if (keep[i]) {
                out[j++] = c[i * 2]
                out[j++] = c[i * 2 + 1]
            }
            return out
        }
    }

    private class Group(val level: Int, val color: Int) {
        val lines = ArrayList<FloatArray>()
        var minX = Float.POSITIVE_INFINITY
        var minY = Float.POSITIVE_INFINITY
        var maxX = Float.NEGATIVE_INFINITY
        var maxY = Float.NEGATIVE_INFINITY

        fun add(line: FloatArray) {
            lines.add(line)
            var i = 0
            while (i < line.size) {
                minX = min(minX, line[i])
                maxX = max(maxX, line[i])
                minY = min(minY, line[i + 1])
                maxY = max(maxY, line[i + 1])
                i += 2
            }
        }

        fun toBucket() = Bucket(level, color, minX, minY, maxX, maxY, lines)
    }
}
