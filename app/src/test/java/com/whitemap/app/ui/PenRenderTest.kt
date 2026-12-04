package com.whitemap.app.ui

import android.graphics.Bitmap
import android.os.Looper
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.lifecycle.ViewModelProvider
import com.whitemap.app.data.MapEntity
import com.whitemap.app.data.PenColors
import com.whitemap.app.data.PointEntity
import com.whitemap.app.data.SavedCamera
import com.whitemap.app.data.TrackEntity
import com.whitemap.app.util.RoadStroke
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.robolectric.Shadows.shadowOf
import java.time.Duration
import java.time.LocalDate
import java.time.ZoneId
import kotlin.math.cos
import kotlin.math.sin

/** 1 枚の地図の中で、ペンを持ち替えて色を使い分ける。 */
class PenRenderTest : MapRenderTestBase() {
    private val vermilion = PenColors.all.first { it.name == "朱" }.argb
    private val indigo = PenColors.all.first { it.name == "藍" }.argb
    private val green = PenColors.all.first { it.name == "深緑" }.argb
    private val dLat = 1 / 111_133.0
    private val dLon = 1 / (111_319.0 * cos(Math.toRadians(lat0)))

    private fun countReddish(bmp: Bitmap) = countWhere(bmp) { r, g, b -> r > g + 60 && r > b + 60 }
    private fun countBluish(bmp: Bitmap) = countWhere(bmp) { r, g, b -> b > r + 40 && b > g + 20 && b < 0xE0 }
    private fun countGreenish(bmp: Bitmap) = countWhere(bmp) { r, g, b -> g > r + 30 && g > b + 10 && g < 0xE0 }

    private inline fun countWhere(bmp: Bitmap, test: (Int, Int, Int) -> Boolean): Int {
        var n = 0
        for (x in 0 until bmp.width step 2) for (y in (bmp.height * 0.15).toInt() until (bmp.height * 0.8).toInt() step 2) {
            val c = bmp.getPixel(x, y)
            if (test((c shr 16) and 0xFF, (c shr 8) and 0xFF, c and 0xFF)) n++
        }
        return n
    }

    /**
     * 旅行の地図（朱）：4 日前に半径 150 m の輪を 1 周（ペンは地図の色のまま）、
     * 3 日前に同じ輪の上半分を藍のペンで歩いた。
     */
    private fun seed(): Long = runBlocking {
        val dao = app.database.mapDao()
        val trip = dao.insertMap(MapEntity(name = "旅行", color = vermilion, createdAt = 10))
        val zone = ZoneId.systemDefault()
        for ((daysAgo, last, pen) in listOf(Triple(4L, 90, null), Triple(3L, 45, indigo))) {
            var t = LocalDate.now(zone).minusDays(daysAgo).atTime(10, 0).atZone(zone).toInstant().toEpochMilli()
            val id = dao.insertTrack(TrackEntity(startTime = t, mapId = trip))
            for (i in 0..last) {
                val a = i / 90.0 * 2 * Math.PI
                t += 4_000
                dao.insertPoint(
                    PointEntity(
                        trackId = id, lat = lat0 + 150 * sin(a) * dLat, lon = lon0 + 150 * cos(a) * dLon,
                        time = t, accuracy = 5f, color = pen,
                    )
                )
            }
        }
        app.prefs.setSelectedMapId(trip)
        trip
    }

    @Test
    fun usesSeveralPensOnOneMap() {
        grant()
        app.prefs.setOrigin(lat0, lon0)
        val trip = seed()
        app.prefs.setCamera(SavedCamera(x = 0.0, y = 0.0, scale = 3.0f, follow = false))
        compose.setContent { MapScreen() }
        waitForText("旅 2 回 · 目印 0")
        val vm = ViewModelProvider(compose.activity)[MapViewModel::class.java]
        waitReally { vm.roads.value.strokes.any { it.color == indigo } }
        compose.mainClock.advanceTimeBy(500)

        // 上半分は最後に通った藍、下半分は地図の色（朱）のまま
        var bmp = save("pen-two-colors")
        assertTrue("藍の道", countBluish(bmp) > 200)
        assertTrue("朱の道", countReddish(bmp) > 200)

        // 「道をつくる」の横のボタンで、ペンを持ち替える
        compose.onNodeWithContentDescription("ペンを持ちかえる").performClick()
        waitForText("記録の途中でも持ちかえられます", substring = true)
        waitForText("ペン · 朱（この地図の色）")
        save("pen-menu")
        compose.onNodeWithContentDescription("藍").performClick()
        waitReally { app.prefs.penFor(trip) == indigo }
        assertEquals(indigo, vm.currentPen.value)
        // 地図の色を選び直すと、「地図の色に従う」に戻る
        vm.choosePen(vermilion)
        waitReally { vm.currentPen.value == null }
        assertNull(app.prefs.penFor(trip))

        // 日記で、藍で歩いた日の道を深緑に塗りかえる
        compose.onNodeWithContentDescription("日記").performClick()
        waitForText("2 日分")
        compose.onAllNodesWithText("旅 1 回")[0].performClick()
        waitForDescription("この日の道の色を塗りかえる")
        compose.mainClock.advanceTimeBy(1_000)
        bmp = save("pen-day-indigo")
        assertTrue("その日の道は藍", countBluish(bmp) > 100)

        compose.onNodeWithContentDescription("この日の道の色を塗りかえる").performClick()
        waitForText("この日の道の色")
        compose.onNodeWithContentDescription("深緑").performClick()
        waitForText("ペンの色 · 深緑")
        save("pen-recolor-dialog")
        compose.onNodeWithText("塗りかえる").performClick()
        waitReally {
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(100))
            vm.roads.value.strokes.any { it.color == green }
        }
        compose.mainClock.advanceTimeBy(1_000)
        bmp = save("pen-day-green")
        assertTrue("深緑に塗りかわった", countGreenish(bmp) > 100)
        assertEquals(0, countBluish(bmp))
        runBlocking {
            val points = app.database.mapDao().pointsOf(trip)
            assertEquals(46, points.count { it.color == green })
            assertEquals(91, points.count { it.color == null }) // ほかの日はそのまま
        }

        // 地図の色に塗りかえると、色を持たない（地図の色に従う）道に戻る
        vm.recolorDay(LocalDate.now(ZoneId.systemDefault()).minusDays(3), vermilion)
        // 道の読み直しは 0.3 秒おき（メインスレッドの時計）なので、その時計も進めながら待つ
        waitReally {
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(100))
            vm.roads.value.strokes.all { it.color == RoadStroke.DEFAULT_PEN }
        }
        compose.onNodeWithContentDescription("日記をとじる").performClick()
        compose.mainClock.advanceTimeBy(1_000)
        bmp = save("pen-all-vermilion")
        assertEquals(0, countGreenish(bmp))
        assertTrue(countReddish(bmp) > 200)
    }
}
