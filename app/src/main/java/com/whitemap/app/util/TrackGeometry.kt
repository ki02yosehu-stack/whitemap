package com.whitemap.app.util

import com.whitemap.app.data.PointEntity
import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.sqrt

/**
 * 描画用の 1 本の線。
 * @property level その道を通った回数（1 = 1回だけ）。多いほど濃く描く。
 * @property coords 座標列 [x0, y0, x1, y1, ...]（ローカル座標、メートル）。
 * @property color ペンの色（ARGB）。[DEFAULT_PEN] なら地図のペンの色。
 */
class RoadStroke(val level: Int, val coords: FloatArray, val color: Int = DEFAULT_PEN) {
    companion object {
        /** 「地図のペンの色で描く」を表す値（ARGB の 0 = 透明は、ペンの色には使わない）。 */
        const val DEFAULT_PEN = 0
    }
}

/** 描画用に組み立てた「道」のデータ。 */
data class RoadNetwork(
    val strokes: List<RoadStroke>,
    /** 記録した道の総延長（メートル）。 */
    val totalMeters: Double,
) {
    val isEmpty: Boolean get() = strokes.isEmpty()

    /** 描画用に、細かさと区画ごとに分けたもの。時間がかかるので、画面の外（裏のスレッド）で先に作っておく。 */
    val layers: RoadLayers by lazy { RoadLayers.build(strokes) }

    companion object {
        val EMPTY = RoadNetwork(emptyList(), 0.0)
    }
}

object TrackGeometry {
    /** これ以上離れた点同士は、時間も空いていれば線でつながない（GPSが長く途切れた、など）。 */
    const val MAX_JOIN_DISTANCE_M = 300.0

    /**
     * この時間以内に続けて取れた点なら、離れていてもつなぐ。
     * 電車や車では数秒で数百 m 進むので、距離だけで区切ると道がバラバラの点になってしまう。
     */
    const val MAX_JOIN_GAP_MS = 120_000L

    /** これより近い点は描画上まとめる。 */
    const val MIN_STEP_M = 1.0

    /**
     * 「同じ場所」とみなすマス目の大きさ（メートル）。
     * 通った点のまわり 3×3 マスに印をつけるので、GPS のずれが ±10m 前後あっても同じ道として数えられる。
     */
    const val CELL_M = 8.0

    /** 同じ旅の中で、いったん離れてからこの時間以上たって戻ってきたら「もう一度通った」と数える。 */
    const val REVISIT_GAP_MS = 90_000L

    /**
     * points は trackId → time の順に並んでいること。
     * 旅（track）が変わるか、点の間隔が大きく空いたところで線を区切り、
     * 各区間に「その場所を何回通ったか」を付ける。
     */
    fun build(points: List<PointEntity>, projection: LocalProjection): RoadNetwork {
        if (points.isEmpty()) return RoadNetwork.EMPTY

        // 1) 連続した区間（run）に分け、近すぎる点を間引く
        val (runs, total) = splitRuns(points)

        val projected = runs.map { run ->
            DoubleArray(run.size * 2).also { a ->
                run.forEachIndexed { i, p ->
                    a[i * 2] = projection.x(p.lon)
                    a[i * 2 + 1] = projection.y(p.lat)
                }
            }
        }

        // 2) 何回通ったかを「マス目 × 道の向き」ごとに数える（いちばん最後に通ったときのペンの色も覚える）
        val visits = VisitCounter()
        val bins = projected.map { xy -> IntArray(xy.size / 2) { orientationBin(xy, it) } }
        val pens = runs.map { run -> IntArray(run.size) { run[it].color ?: RoadStroke.DEFAULT_PEN } }
        runs.forEachIndexed { r, run ->
            val xy = projected[r]
            val bin = bins[r]
            val pen = pens[r]
            val track = run[0].trackId
            visits.touch(xy[0], xy[1], track, run[0].time, bin[0], pen[0])
            for (i in 1 until run.size) {
                // 点の間を細かく区切って、飛ばされるマスが出ないようにする
                val x0 = xy[i * 2 - 2]
                val y0 = xy[i * 2 - 1]
                val x1 = xy[i * 2]
                val y1 = xy[i * 2 + 1]
                val t0 = run[i - 1].time
                val t1 = run[i].time
                val steps = ceil(length(x1 - x0, y1 - y0) / (CELL_M / 2)).toInt().coerceAtLeast(1)
                for (k in 1..steps) {
                    val f = k.toDouble() / steps
                    visits.touch(
                        x0 + (x1 - x0) * f, y0 + (y1 - y0) * f,
                        track, t0 + ((t1 - t0) * f).toLong(), bin[i], pen[i],
                    )
                }
            }
        }

        // 3) 何度も通った道は、毎回の GPS のずれを平均して 1 本の線にまとめ、
        //    通った回数とペンの色が同じところごとに線をまとめる。
        //    色は、ほかの旅（または同じ旅でいったん離れてから）でそこを最後に通ったときの色にする（上から描き重ねるように）
        val strokes = ArrayList<RoadStroke>()
        projected.forEachIndexed { r, xy ->
            val n = xy.size / 2
            val bin = bins[r]
            val run = runs[r]
            val levels = IntArray(n) { visits.count(xy[it * 2], xy[it * 2 + 1], bin[it]).coerceAtLeast(1) }
            val colors = IntArray(n) {
                visits.colorAt(xy[it * 2], xy[it * 2 + 1], bin[it], run[it].trackId, run[it].time, pens[r][it])
            }
            val shown = FloatArray(n * 2)
            for (i in 0 until n) {
                val x = xy[i * 2]
                val y = xy[i * 2 + 1]
                if (levels[i] >= 2 && n >= 2) {
                    // 進行方向はそのまま、横方向のずれだけを平均に寄せる
                    val (dx, dy) = direction(xy, i)
                    val (mx, my) = visits.mean(x, y, bin[i])
                    val off = (mx - x) * -dy + (my - y) * dx
                    shown[i * 2] = (x - dy * off).toFloat()
                    shown[i * 2 + 1] = (y + dx * off).toFloat()
                } else {
                    shown[i * 2] = x.toFloat()
                    shown[i * 2 + 1] = y.toFloat()
                }
            }
            if (n == 1) {
                // 単独の点も小さな丸として残す
                strokes.add(RoadStroke(levels[0], floatArrayOf(shown[0], shown[1], shown[0], shown[1]), colors[0]))
                return@forEachIndexed
            }
            val line = FloatList()
            var lineLevel = -1
            var lineColor = RoadStroke.DEFAULT_PEN
            for (i in 1 until n) {
                val level = minOf(levels[i - 1], levels[i])
                // 点 i - 1 → i の区間は、点 i のペンで描いたものとする
                val color = colors[i]
                if (level != lineLevel || color != lineColor) {
                    if (line.size >= 4) strokes.add(RoadStroke(lineLevel, line.toArray(), lineColor))
                    line.clear()
                    line.add(shown[i * 2 - 2], shown[i * 2 - 1])
                    lineLevel = level
                    lineColor = color
                }
                line.add(shown[i * 2], shown[i * 2 + 1])
            }
            if (line.size >= 4) strokes.add(RoadStroke(lineLevel, line.toArray(), lineColor))
        }
        // 薄い線を先に、濃い線を後から描けるよう並べておく
        strokes.sortBy { it.level }
        return RoadNetwork(strokes, total)
    }

    /**
     * 点の列を、1 本の線としてつながる区間（run）に分け、近すぎる点を間引く。
     * 戻り値は (区間のリスト, 総延長 m)。points は trackId → time の順に並んでいること。
     */
    fun splitRuns(points: List<PointEntity>): Pair<List<List<PointEntity>>, Double> {
        if (points.isEmpty()) return emptyList<List<PointEntity>>() to 0.0
        val runs = ArrayList<List<PointEntity>>()
        var current = ArrayList<PointEntity>()
        var total = 0.0
        var prev: PointEntity? = null
        for (p in points) {
            val last = prev
            if (last != null) {
                val d = Geo.distanceMeters(last.lat, last.lon, p.lat, p.lon)
                if (last.trackId != p.trackId || !isContinuous(d, p.time - last.time)) {
                    runs.add(current)
                    current = ArrayList()
                } else if (d < MIN_STEP_M) {
                    continue
                } else {
                    total += d
                }
            }
            current.add(p)
            prev = p
        }
        runs.add(current)
        return runs to total
    }

    /** 2 点を 1 本の線としてつないでよいか。近いか、短い時間で（ありえる速さで）移動していればつなぐ。 */
    fun isContinuous(distanceM: Double, elapsedMs: Long): Boolean {
        if (distanceM <= MAX_JOIN_DISTANCE_M) return true
        if (elapsedMs !in 1..MAX_JOIN_GAP_MS) return false
        return distanceM / (elapsedMs / 1000.0) < Geo.MAX_PLAUSIBLE_SPEED_MPS
    }

    /** Math.hypot より速い（ここではオーバーフローの心配がない）。 */
    private fun length(dx: Double, dy: Double): Double = sqrt(dx * dx + dy * dy)

    /** 道の向きを区別する数（180° を [ORIENTATION_BINS] 等分。行きと帰りは同じ向き扱い）。 */
    const val ORIENTATION_BINS = 8

    /** i 番目の点での進行方向（単位ベクトル）。前後の点を結んだ向き。 */
    private fun direction(xy: DoubleArray, i: Int): Pair<Double, Double> {
        val n = xy.size / 2
        val a = maxOf(i - 1, 0)
        val b = minOf(i + 1, n - 1)
        val dx = xy[b * 2] - xy[a * 2]
        val dy = xy[b * 2 + 1] - xy[a * 2 + 1]
        val len = length(dx, dy)
        return if (len == 0.0) 1.0 to 0.0 else dx / len to dy / len
    }

    private fun orientationBin(xy: DoubleArray, i: Int): Int {
        val (dx, dy) = direction(xy, i)
        var angle = atan2(dy, dx)
        if (angle < 0) angle += PI
        return (angle / PI * ORIENTATION_BINS).toInt().coerceIn(0, ORIENTATION_BINS - 1)
    }

    /** 縮尺バー用に 1, 2, 5 × 10^n のきりのいい距離を選ぶ。 */
    fun niceDistance(maxMeters: Double): Double {
        if (maxMeters <= 0) return 1.0
        var base = 1.0
        while (base * 10 <= maxMeters) base *= 10
        while (base > maxMeters) base /= 10
        return when {
            base * 5 <= maxMeters -> base * 5
            base * 2 <= maxMeters -> base * 2
            else -> base
        }
    }

    fun formatDistance(meters: Double): String = when {
        meters >= 10_000 -> "%.0f km".format(meters / 1000)
        meters >= 1_000 -> "%.1f km".format(meters / 1000)
        else -> "%.0f m".format(meters)
    }
}

/**
 * 「マス目 × 道の向き」ごとに、何回通ったかを数える。
 *
 * 通った点のまわり 3×3 マス・前後の向きにも印をつけるので、GPS のずれや少しの角度の違いは同じ道として扱う。
 * 向きを見るので、交差点で横切っただけの道は濃くならない。
 *
 * 新しく 1 回と数えるのは次のとき:
 * - 別の旅で来た
 * - 同じ旅でも、直前の地点ではそこにいなかった（＝いったん離れた）うえに、前回から [TrackGeometry.REVISIT_GAP_MS] 以上たっている
 *
 * そのため、立ち止まっていたり GPS が少しふらついたりしても回数は増えず、
 * 行って戻ってきた道や、別の日にまた歩いた道は濃くなる。
 */
private class VisitCounter {
    // マスごとの値は、オブジェクトを作らずに配列で持つ（点が数万あるとマスは数十万になるため）
    private val index = LongIntMap()
    private var count = IntArray(INITIAL)
    private var lastTrack = LongArray(INITIAL)
    private var lastTime = LongArray(INITIAL)
    private var lastSample = LongArray(INITIAL)
    // そのマス・その向きで実際に通った位置の合計（平均の線を出すため）
    private var sumX = DoubleArray(INITIAL)
    private var sumY = DoubleArray(INITIAL)
    private var samples = IntArray(INITIAL)
    // そのマス・その向きをいちばん最後に通ったときの時刻・旅・ペンの色
    private var newestTime = LongArray(INITIAL) { Long.MIN_VALUE }
    private var newestTrack = LongArray(INITIAL)
    private var newestPen = IntArray(INITIAL)
    private var size = 0
    private var sample = 0L

    private fun cellOf(key: Long): Int {
        val found = index.get(key)
        if (found >= 0) return found
        if (size == count.size) grow()
        val c = size++
        index.put(key, c)
        return c
    }

    private fun grow() {
        val n = count.size * 2
        count = count.copyOf(n)
        lastTrack = lastTrack.copyOf(n)
        lastTime = lastTime.copyOf(n)
        lastSample = lastSample.copyOf(n)
        sumX = sumX.copyOf(n)
        sumY = sumY.copyOf(n)
        samples = samples.copyOf(n)
        val oldSize = newestTime.size
        newestTime = newestTime.copyOf(n).also { it.fill(Long.MIN_VALUE, oldSize, n) }
        newestTrack = newestTrack.copyOf(n)
        newestPen = newestPen.copyOf(n)
    }

    // 直前に調べたマスのまわり 27 マスの番号。続く点はたいてい同じマスにあるので、表を引き直さずに済む
    private val near = IntArray(27)
    private var nearKey = Long.MIN_VALUE

    private fun neighborsForWrite(cx: Int, cy: Int, bin: Int): IntArray {
        val k = key(cx, cy, bin)
        if (k != nearKey) {
            var j = 0
            for (dx in -1..1) for (dy in -1..1) for (db in -1..1) near[j++] = cellOf(key(cx + dx, cy + dy, bin + db))
            nearKey = k
        }
        return near
    }

    fun touch(x: Double, y: Double, track: Long, time: Long, bin: Int, pen: Int) {
        sample++
        val cx = cellIndex(x)
        val cy = cellIndex(y)
        val cells = neighborsForWrite(cx, cy, bin)
        for (c in cells) {
            val isNewVisit = count[c] == 0 ||
                lastTrack[c] != track ||
                (lastSample[c] != sample - 1 && time - lastTime[c] >= TrackGeometry.REVISIT_GAP_MS)
            if (isNewVisit) count[c]++
            lastTrack[c] = track
            lastTime[c] = time
            lastSample[c] = sample
            // 旅は記録した順に並ぶとは限らない（読みこんだ古い GPX など）ので、時刻でくらべる
            if (time >= newestTime[c]) {
                newestTime[c] = time
                newestTrack[c] = track
                newestPen[c] = pen
            }
        }
        val c = cells[13] // 真ん中（dx = dy = db = 0）
        sumX[c] += x
        sumY[c] += y
        samples[c]++
    }

    /**
     * (track, time) の点を描くペンの色。そこをあとから別の旅で（または同じ旅でいったん離れてから）通っていれば、
     * そのいちばん最後の色。そうでなければ、その点を記録したときのペン [own]。
     * （同じ旅の続きでは自分の色を使う。まわりのマスまで印をつけているため、持ち替えた色が少し手前ににじまないように）
     */
    fun colorAt(x: Double, y: Double, bin: Int, track: Long, time: Long, own: Int): Int {
        val c = index.get(key(cellIndex(x), cellIndex(y), bin))
        if (c < 0) return own
        val sameVisit = newestTrack[c] == track && newestTime[c] - time < TrackGeometry.REVISIT_GAP_MS
        return if (sameVisit) own else newestPen[c]
    }

    fun count(x: Double, y: Double, bin: Int): Int {
        val c = index.get(key(cellIndex(x), cellIndex(y), bin))
        return if (c < 0) 0 else count[c]
    }

    private var meanKey = Long.MIN_VALUE
    private var meanSx = 0.0
    private var meanSy = 0.0
    private var meanN = 0

    /** まわりで同じ向きに通った位置の平均。数え終わってから呼ぶこと（直前の結果を使い回すため）。 */
    fun mean(x: Double, y: Double, bin: Int): Pair<Double, Double> {
        val cx = cellIndex(x)
        val cy = cellIndex(y)
        val k = key(cx, cy, bin)
        if (k != meanKey) {
            var sx = 0.0
            var sy = 0.0
            var n = 0
            for (dx in -1..1) for (dy in -1..1) for (db in -1..1) {
                val c = index.get(key(cx + dx, cy + dy, bin + db))
                if (c < 0) continue
                sx += sumX[c]
                sy += sumY[c]
                n += samples[c]
            }
            meanKey = k
            meanSx = sx
            meanSy = sy
            meanN = n
        }
        return if (meanN == 0) x to y else meanSx / meanN to meanSy / meanN
    }

    private fun cellIndex(v: Double): Int = floor(v / TrackGeometry.CELL_M).toInt()

    /** マス目の x, y（各 24bit）と向き（3bit）を 1 つの Long にまとめる。 */
    private fun key(cx: Int, cy: Int, bin: Int): Long {
        val b = Math.floorMod(bin, TrackGeometry.ORIENTATION_BINS).toLong()
        return ((cx.toLong() and 0xFFFFFF) shl 27) or ((cy.toLong() and 0xFFFFFF) shl 3) or b
    }

    private companion object {
        const val INITIAL = 1024
    }
}

/** Long → Int（0 以上）の表。ボクシングをしない、開番地法のハッシュ表。見つからなければ -1。 */
private class LongIntMap {
    private var keys = LongArray(2048)
    private var values = IntArray(2048) { -1 }
    private var used = 0

    fun get(key: Long): Int {
        val mask = keys.size - 1
        var i = mix(key) and mask
        while (true) {
            val v = values[i]
            if (v < 0) return -1
            if (keys[i] == key) return v
            i = (i + 1) and mask
        }
    }

    fun put(key: Long, value: Int) {
        if ((used + 1) * 2 > keys.size) rehash()
        val mask = keys.size - 1
        var i = mix(key) and mask
        while (values[i] >= 0) {
            if (keys[i] == key) {
                values[i] = value
                return
            }
            i = (i + 1) and mask
        }
        keys[i] = key
        values[i] = value
        used++
    }

    private fun rehash() {
        val oldKeys = keys
        val oldValues = values
        keys = LongArray(oldKeys.size * 2)
        values = IntArray(oldKeys.size * 2) { -1 }
        used = 0
        for (i in oldKeys.indices) if (oldValues[i] >= 0) put(oldKeys[i], oldValues[i])
    }

    private fun mix(key: Long): Int {
        var h = key * -0x61c8864680b583ebL
        h = h xor (h ushr 32)
        return h.toInt() xor (h.toInt() ushr 16)
    }
}

/** ボクシングを避ける簡易 FloatArray ビルダー。 */
private class FloatList {
    private var data = FloatArray(256)
    var size = 0
        private set

    fun add(a: Float, b: Float) {
        if (size + 2 > data.size) data = data.copyOf(data.size * 2)
        data[size++] = a
        data[size++] = b
    }

    fun clear() {
        size = 0
    }

    fun toArray(): FloatArray = data.copyOf(size)
}
