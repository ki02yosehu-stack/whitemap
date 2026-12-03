package com.whitemap.app.ui

import android.Manifest
import android.app.Application
import android.graphics.Bitmap
import android.graphics.Canvas
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.lifecycle.ViewModelProvider
import androidx.test.core.app.ApplicationProvider
import com.whitemap.app.WhiteMapApp
import com.whitemap.app.data.DiaryNoteEntity
import com.whitemap.app.data.DEFAULT_MAP_ID
import com.whitemap.app.data.LandmarkEntity
import com.whitemap.app.data.MapEntity
import com.whitemap.app.data.PenColors
import com.whitemap.app.data.PointEntity
import com.whitemap.app.data.SavedCamera
import com.whitemap.app.data.TrackEntity
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.time.LocalDate
import java.time.ZoneId
import kotlin.math.cos
import kotlin.math.sin

/**
 * 実際の MapScreen を描画して PNG に保存する（目視確認用 + 描画が壊れていないかの確認）。
 * 出力先: app/build/outputs/render/ 以下の PNG
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w411dp-h891dp-xxhdpi")
abstract class MapRenderTestBase {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    protected val app get() = ApplicationProvider.getApplicationContext<WhiteMapApp>()

    @Before
    fun cleanDatabase() {
        app.deleteDatabase("whitemap.db")
    }

    protected fun grant() {
        shadowOf(ApplicationProvider.getApplicationContext<Application>()).grantPermissions(
            Manifest.permission.ACCESS_FINE_LOCATION,
            Manifest.permission.ACCESS_COARSE_LOCATION,
            Manifest.permission.POST_NOTIFICATIONS,
        )
    }

    protected val lat0 = 35.6812
    protected val lon0 = 139.7671
    private val dLat = 1 / 111_133.0
    private val dLon = 1 / (111_319.0 * cos(Math.toRadians(lat0)))

    /**
     * 3 日分の散歩を入れる（おととい・昨日・今日。どの日も朝 9 時から）。
     * - おととい: 大通り + 南の路地
     * - 昨日: 大通り + 川沿い
     * - 今日: 大通り + 北へ抜ける道
     */
    protected fun seedThreeDays() {
        app.prefs.setOrigin(lat0, lon0)
        val zone = ZoneId.systemDefault()
        val today = LocalDate.now(zone)
        val mainStreet = (0..40).map { -200.0 + it * 10 to -40.0 }
        val alley = (0..25).map { -120.0 to -40.0 - it * 7 } + (1..15).map { -120.0 + it * 9 to -215.0 }
        val river = (0..60).map { val a = it / 60.0 * Math.PI; -150.0 + it * 6 to 120 + 60 * sin(a * 2) }
        val north = (0..30).map { 20.0 to -40.0 + it * 8 } + (1..20).map { 20.0 + it * 6 to 200.0 - it * 4 }
        val plan = listOf(
            2L to listOf(mainStreet, alley),
            1L to listOf(river, mainStreet.reversed()),
            0L to listOf(mainStreet, north),
        )
        runBlocking {
            val dao = app.database.mapDao()
            for ((daysAgo, trips) in plan) {
                var t = today.minusDays(daysAgo).atTime(9, 0).atZone(zone).toInstant().toEpochMilli()
                for (coords in trips) {
                    val id = dao.insertTrack(TrackEntity(startTime = t))
                    for ((east, northM) in coords) {
                        t += 4_000
                        dao.insertPoint(
                            PointEntity(trackId = id, lat = lat0 + northM * dLat, lon = lon0 + east * dLon, time = t, accuracy = 5f)
                        )
                    }
                    t += 3 * 3_600_000L // 次の散歩は 3 時間後
                }
            }
            dao.insertLandmark(LandmarkEntity(lat = lat0 - 40 * dLat, lon = lon0 + 20 * dLon, name = "パン屋", createdAt = 1))
            dao.putNote(DiaryNoteEntity(today.minusDays(1).toString(), "川沿いの銀杏が黄色かった", 1))
        }
    }

    /** グレーの画素を、明るさごとに数える。 */
    protected fun countGray(bmp: Bitmap, range: IntRange): Int {
        var n = 0
        for (x in 0 until bmp.width step 2) for (y in 0 until bmp.height step 2) {
            val c = bmp.getPixel(x, y)
            val r = (c shr 16) and 0xFF
            val g = (c shr 8) and 0xFF
            val b = c and 0xFF
            if (r == g && g == b && r in range) n++
        }
        return n
    }

    /** 地図に道が出るまで（合計距離が 0 m でなくなるまで）待つ。データの読みこみは別スレッドで進むため。 */
    protected fun waitForRoads() {
        waitReally {
            compose.onAllNodesWithText("旅", substring = true).fetchSemanticsNodes().isNotEmpty() &&
                compose.onAllNodesWithText("0 m").fetchSemanticsNodes().isEmpty()
        }
    }

    /** その文字が出るまで待つ。日記の日の切り替えなどは別スレッドで計算するので、waitForIdle だけでは待ちきれない。 */
    protected fun waitForText(text: String, substring: Boolean = false) {
        waitReally {
            compose.onAllNodesWithText(text, substring = substring).fetchSemanticsNodes().isNotEmpty()
        }
    }

    /**
     * ViewModel の値などが変わるまで、実際の時間で待つ。
     * データベースの読み書きは別のスレッドで進むが、waitUntil は Robolectric の時計で測るので待ちきれないことがある。
     */
    protected fun waitReally(timeoutMs: Long = 10_000, condition: () -> Boolean) {
        val end = System.currentTimeMillis() + timeoutMs
        while (true) {
            compose.waitForIdle()
            if (condition()) return
            check(System.currentTimeMillis() < end) { "condition not met in $timeoutMs ms" }
            Thread.sleep(50)
        }
    }

    /** そのボタンが出るまで待つ。 */
    protected fun waitForDescription(description: String) {
        waitReally {
            compose.onAllNodesWithContentDescription(description).fetchSemanticsNodes().isNotEmpty()
        }
    }

    /** 画面の上に開いているダイアログの窓（開いた順）。 */
    private fun dialogRoots(activityRoot: android.view.View): List<android.view.View> {
        val global = Class.forName("android.view.WindowManagerGlobal")
        val instance = global.getMethod("getInstance").invoke(null)
        val field = global.getDeclaredField("mViews").apply { isAccessible = true }
        @Suppress("UNCHECKED_CAST")
        val views = (field.get(instance) as List<android.view.View>).toList()
        return views.filter { it !== activityRoot && it.isShown && it.width > 0 }
    }

    protected fun save(name: String): Bitmap {
        compose.waitForIdle()
        val view = compose.activity.window.decorView
        val bmp = Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        view.draw(canvas)
        // ダイアログは別の窓なので、上に重ねて描く（画面を少し暗くしてから）
        for (root in dialogRoots(view)) {
            canvas.drawColor(0x52000000)
            val at = IntArray(2).also { root.getLocationOnScreen(it) }
            val origin = IntArray(2).also { view.getLocationOnScreen(it) }
            canvas.save()
            // Robolectric は窓を左上に置くので、実機と同じように真ん中に寄せる
            val x = if (at[0] == origin[0]) (view.width - root.width) / 2 else at[0] - origin[0]
            val y = if (at[1] == origin[1]) (view.height - root.height) / 2 else at[1] - origin[1]
            canvas.translate(x.toFloat(), y.toFloat())
            root.draw(canvas)
            canvas.restore()
        }
        val dir = File("build/outputs/render").apply { mkdirs() }
        File(dir, "$name.png").outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
        return bmp
    }
}

/** 何も記録していないときの真っ白な地図。 */
class EmptyMapRenderTest : MapRenderTestBase() {
    @Test
    fun rendersEmptyMap() {
        grant()
        app.prefs.setOrigin(35.6812, 139.7671)
        compose.setContent { MapScreen() }
        save("empty")
    }
}

/** 歩いた道と目印が描かれた地図。 */
class RoadsMapRenderTest : MapRenderTestBase() {
    @Test
    fun rendersWalkedRoads() {
        grant()
        val lat0 = 35.6812
        val lon0 = 139.7671
        app.prefs.setOrigin(lat0, lon0)
        val dLat = 1 / 111_133.0
        val dLon = 1 / (111_319.0 * cos(Math.toRadians(lat0)))
        runBlocking {
            val dao = app.database.mapDao()
            var t = 0L
            fun walk(track: Long, coords: List<Pair<Double, Double>>) = coords.map { (east, north) ->
                t += 3_000 // 3 秒ごとに 1 点
                PointEntity(trackId = track, lat = lat0 + north * dLat, lon = lon0 + east * dLon, time = t, accuracy = 5f)
            }
            // GPS のずれを再現する、毎回少しずつ違うオフセット
            fun jitter(trip: Int, i: Int) = ((trip * 7 + i * 3) % 9 - 4) * 0.8
            val mainStreet = { trip: Int -> (0..40).map { -200.0 + it * 10 to -40.0 + jitter(trip, it) } }
            val riverPath = { trip: Int ->
                (0..60).map { val a = it / 60.0 * Math.PI; -150.0 + it * 6 to 120 + 60 * sin(a * 2) + jitter(trip, it) }
            }
            // 散歩の記録：駅前の大通りは毎日（4回）、川沿いは2回、そのほかは1回
            val trips = listOf(
                mainStreet(0), mainStreet(1), mainStreet(2), mainStreet(3),
                riverPath(0), riverPath(1),
                (0..30).map { 20.0 to -40.0 + it * 8 },
                (0..20).map { 20.0 + it * 6 to 200.0 - it * 4 },
                (0..25).map { -120.0 to -40.0 - it * 7 },
                (0..15).map { -120.0 + it * 9 to -215.0 },
            )
            trips.forEachIndexed { i, coords ->
                val id = dao.insertTrack(TrackEntity(startTime = i.toLong()))
                walk(id, coords).forEach { dao.insertPoint(it) }
            }
            dao.insertLandmark(LandmarkEntity(lat = lat0 + 120 * dLat, lon = lon0 - 150 * dLon, name = "川沿いのベンチ", createdAt = 1))
            dao.insertLandmark(LandmarkEntity(lat = lat0 - 40 * dLat, lon = lon0 + 20 * dLon, name = "パン屋", createdAt = 2))
        }
        compose.setContent { MapScreen() }
        waitForRoads()
        val bmp = save("roads")
        // 薄い道（1回）と真っ黒な道（4回）の両方が描かれていること
        var light = 0
        var black = 0
        for (x in 0 until bmp.width step 2) for (y in 0 until bmp.height step 2) {
            val c = bmp.getPixel(x, y)
            val r = (c shr 16) and 0xFF
            val g = (c shr 8) and 0xFF
            val b = c and 0xFF
            if (r != g || g != b) continue
            if (r in 0x50..0x64) light++
            if (r < 0x08) black++
        }
        assertTrue("once-walked roads should be drawn (px=$light)", light > 100)
        assertTrue("often-walked roads should be black (px=$black)", black > 100)
    }
}

/** 日記の一覧。 */
class DiaryListRenderTest : MapRenderTestBase() {
    @Test
    fun rendersDiaryList() {
        grant()
        seedThreeDays()
        compose.setContent { MapScreen() }
        waitForRoads()
        compose.onNodeWithContentDescription("日記").performClick()
        compose.waitForIdle()
        compose.onNodeWithText("3 日分").assertExists()
        compose.onNodeWithText("今日", substring = true).assertExists()
        compose.onNodeWithText("昨日", substring = true).assertExists()
        assertEquals(3, compose.onAllNodesWithText("旅 2 回").fetchSemanticsNodes().size)
        compose.onNodeWithText("川沿いの銀杏が黄色かった").assertExists()
        save("diary-list")
    }
}

/** 日記から 1 日を開いたところ。 */
class DiaryDayRenderTest : MapRenderTestBase() {
    @Test
    fun rendersOneDayOverFadedMap() {
        grant()
        seedThreeDays()
        compose.setContent { MapScreen() }
        waitForRoads()
        compose.onNodeWithContentDescription("日記").performClick()
        compose.waitForIdle()
        compose.onNodeWithText("昨日", substring = true).performClick()
        waitForDescription("日記をとじる")
        waitForText("川沿いの銀杏が黄色かった")
        compose.mainClock.advanceTimeBy(1_000)
        val bmp = save("diary-day")
        // その日の道（黒）と、ほかの日の道（薄いグレー）の両方がある
        val black = countGray(bmp, 0..0x08)
        val faded = countGray(bmp, 0xD4..0xE4)
        assertTrue("black=$black", black > 300)
        assertTrue("faded=$faded", faded > 100)

        // 前の日へ
        compose.onNodeWithContentDescription("前の日").performClick()
        waitForText("一言メモを書く")
        compose.mainClock.advanceTimeBy(1_000)
        save("diary-day-older")
        // とじると、ふだんの地図に戻る
        compose.onNodeWithContentDescription("日記をとじる").performClick()
        waitForText("旅 6 回", substring = true)
    }
}

/** 回転した地図。 */
class RotatedMapRenderTest : MapRenderTestBase() {
    @Test
    fun rendersRotatedMapAndResetsToNorthUp() {
        grant()
        seedThreeDays()
        // xxhdpi なので 1.2dp/m = 3.6px/m（ふだんの初期表示と同じ縮尺）
        app.prefs.setCamera(SavedCamera(x = -40.0, y = 0.0, scale = 3.6f, follow = false, rotation = 30f))
        compose.setContent { MapScreen() }
        waitForRoads()
        compose.onNodeWithContentDescription("北を上にする").assertExists()
        save("rotated")

        compose.onNodeWithContentDescription("北を上にする").performClick()
        compose.waitForIdle()
        compose.mainClock.advanceTimeBy(1_000)
        compose.onNodeWithContentDescription("北を上にする").assertDoesNotExist()
        save("rotated-reset")
    }
}

/**
 * 日記の 1 日に、一言メモを書く。
 * （書きこむダイアログは Robolectric の中では入力欄つきのダイアログが落ち着かず試せないので、保存する処理を直接呼ぶ）
 */
class DiaryNoteRenderTest : MapRenderTestBase() {
    @Test
    fun writesNoteForADay() {
        grant()
        seedThreeDays()
        compose.setContent { MapScreen() }
        waitForRoads()
        compose.onNodeWithContentDescription("日記").performClick()
        compose.waitForIdle()
        compose.onNodeWithText("今日", substring = true).performClick()
        waitForText("一言メモを書く")

        val vm = ViewModelProvider(compose.activity)[MapViewModel::class.java]
        val today = LocalDate.now()
        // 改行は空白に、前後の空白は取る
        vm.setNote(today, "  はじめて北の坂を\nのぼった ")
        compose.waitUntil(5_000) {
            compose.onAllNodesWithText("はじめて北の坂を のぼった").fetchSemanticsNodes().isNotEmpty()
        }
        compose.mainClock.advanceTimeBy(1_000)
        save("note-day")
        assertEquals("はじめて北の坂を のぼった", runBlocking { app.database.mapDao().note(today.toString()) }?.text)
        compose.onNodeWithContentDescription("メモを書きなおす").assertExists()

        // 空にすると消える
        vm.setNote(today, "   ")
        compose.waitUntil(5_000) {
            compose.onAllNodesWithText("一言メモを書く").fetchSemanticsNodes().isNotEmpty()
        }
        assertEquals(null, runBlocking { app.database.mapDao().note(today.toString()) })
    }
}

/** 大きく縮小したとき（点を省いた粗い線で描く）でも、道が描かれる。 */
class ZoomedOutRenderTest : MapRenderTestBase() {
    @Test
    fun rendersRoadsWhenZoomedOut() {
        grant()
        seedThreeDays()
        app.prefs.setCamera(SavedCamera(x = 0.0, y = 0.0, scale = 0.4f, follow = false))
        compose.setContent { MapScreen() }
        waitForRoads()
        compose.mainClock.advanceTimeBy(500)
        val bmp = save("zoomed-out")
        val dark = countGray(bmp, 0..0x60)
        assertTrue("roads should be visible when zoomed out (px=$dark)", dark > 40)
    }
}

/**
 * 地図を用途別に分ける。いつもの地図（墨）と旅行（朱）を切りかえ、旅行の色を藍に変える。
 * 名前を入れるダイアログは Robolectric の中では落ち着かないので、保存する処理は ViewModel を直接呼ぶ。
 */
class MapSwitchRenderTest : MapRenderTestBase() {
    private val vermilion = PenColors.all.first { it.name == "朱" }.argb
    private val indigo = PenColors.all.first { it.name == "藍" }.argb

    /** 黒〜濃いグレーの画素（墨の道）の数。 */
    private fun countDark(bmp: Bitmap) = countWhere(bmp) { r, g, b -> r == g && g == b && r <= 0x60 }

    /** 赤みの強い画素（朱の道）の数。 */
    private fun countReddish(bmp: Bitmap) = countWhere(bmp) { r, g, b -> r > g + 60 && r > b + 60 }

    /** 青みの強い画素（藍の道）の数。 */
    private fun countBluish(bmp: Bitmap) = countWhere(bmp) { r, g, b -> b > r + 40 && b > g + 20 && b < 0xE0 }

    /** 上のカードと下のボタン（記録ボタンの赤い丸など）を除いた、地図の部分だけを数える。 */
    private inline fun countWhere(bmp: Bitmap, test: (Int, Int, Int) -> Boolean): Int {
        var n = 0
        for (x in 0 until bmp.width step 2) for (y in (bmp.height * 0.15).toInt() until (bmp.height * 0.8).toInt() step 2) {
            val c = bmp.getPixel(x, y)
            if (test((c shr 16) and 0xFF, (c shr 8) and 0xFF, c and 0xFF)) n++
        }
        return n
    }

    private val dLat = 1 / 111_133.0
    private val dLon = 1 / (111_319.0 * cos(Math.toRadians(lat0)))

    /** 旅行の地図：大きな輪を 2 周（2 日）と、目印 1 つ。 */
    private fun seedTripMap(): Long = runBlocking {
        val dao = app.database.mapDao()
        val trip = dao.insertMap(MapEntity(name = "旅行", color = vermilion, createdAt = 10))
        val zone = ZoneId.systemDefault()
        for (daysAgo in listOf(5L, 4L)) {
            var t = LocalDate.now(zone).minusDays(daysAgo).atTime(10, 0).atZone(zone).toInstant().toEpochMilli()
            val id = dao.insertTrack(TrackEntity(startTime = t, mapId = trip))
            for (i in 0..90) {
                val a = i / 90.0 * 2 * Math.PI
                t += 4_000
                dao.insertPoint(
                    PointEntity(
                        trackId = id, lat = lat0 + 150 * sin(a) * dLat, lon = lon0 + 150 * cos(a) * dLon,
                        time = t, accuracy = 5f,
                    )
                )
            }
        }
        dao.insertLandmark(LandmarkEntity(lat = lat0 + 150 * dLat, lon = lon0, name = "温泉", createdAt = 1, mapId = trip))
        trip
    }

    @Test
    fun switchesMapsAndPenColors() {
        grant()
        seedThreeDays()
        val trip = seedTripMap()
        app.prefs.setCamera(SavedCamera(x = 0.0, y = 0.0, scale = 3.0f, follow = false))
        compose.setContent { MapScreen() }
        waitForRoads()
        waitForText("いつもの地図")
        waitForText("旅 6 回 · 目印 1")
        var bmp = save("maps-usual")
        val usualDark = countDark(bmp)
        assertTrue("いつもの地図は墨", usualDark > 300)
        assertEquals(0, countReddish(bmp))

        // 左上のカードを押すと地図の一覧
        compose.onNodeWithText("いつもの地図").performClick()
        waitForText("地図をえらぶ")
        compose.onNodeWithText("新しい地図").assertExists()
        save("maps-list")


        // 旅行を選ぶと、旅行の道だけが朱で描かれ、統計も旅行の分になる
        compose.onNodeWithText("旅行").performClick()
        waitForText("旅 2 回 · 目印 1")
        // 道は裏のスレッドで組み立てるので、旅行の道（半径 150 m の輪を 2 周、約 1.9 km）になるまで待つ
        val vm = ViewModelProvider(compose.activity)[MapViewModel::class.java]
        waitReally { vm.roads.value.totalMeters in 1_700.0..2_000.0 }
        compose.mainClock.advanceTimeBy(500)
        bmp = save("maps-trip-vermilion")
        assertTrue("旅行は朱", countReddish(bmp) > 200)
        // 黒っぽいのは目印の点と名前だけ
        val tripDark = countDark(bmp)
        assertTrue("いつもの地図の道は描かない ($tripDark / $usualDark)", tripDark < usualDark / 4)
        compose.onNodeWithText("温泉").assertDoesNotExist() // 目印はキャンバスに描くので、文字の部品はない
        assertEquals(trip, app.prefs.selectedMapId.value)

        // 色を藍に変える：道の組み立て直しはせず、色だけ変わる
        val roadsBefore = vm.roads.value
        vm.updateMap(vm.currentMap.value!!, "旅行", indigo)
        waitReally { vm.currentMap.value?.color == indigo }
        compose.mainClock.advanceTimeBy(500)
        bmp = save("maps-trip-indigo")
        assertTrue("藍に変わった", countBluish(bmp) > 200)
        assertEquals(0, countReddish(bmp))
        assertTrue("道は作り直していない", roadsBefore === vm.roads.value)

        // 目印は選んでいる地図に入る
        vm.addLandmark(lat0, lon0, "駅")
        waitReally { compose.onAllNodesWithText("旅 2 回 · 目印 2").fetchSemanticsNodes().isNotEmpty() }

        // 日記も旅行の分だけ。その日の道はペンの色、ほかは薄いグレー
        compose.onNodeWithContentDescription("日記").performClick()
        waitForText("2 日分")
        compose.onAllNodesWithText("旅 1 回").fetchSemanticsNodes().size.let { assertEquals(2, it) }
        compose.onAllNodesWithText("旅 1 回")[0].performClick()
        waitForDescription("日記をとじる")
        compose.mainClock.advanceTimeBy(1_000)
        bmp = save("maps-trip-diary-day")
        assertTrue("その日の道は藍", countBluish(bmp) > 200)
        assertTrue("ほかの日の道は薄いグレー", countGray(bmp, 0xD4..0xE4) > 100)
        compose.onNodeWithContentDescription("日記をとじる").performClick()

        // 次に開いたときも旅行のまま（設定に覚えている）
        assertEquals(trip, com.whitemap.app.data.MapPrefs(app).selectedMapId.value)

        // 旅行を消すと、いつもの地図に戻り、旅行の記録も消える
        vm.deleteMap(vm.currentMap.value!!)
        waitReally { compose.onAllNodesWithText("旅 6 回 · 目印 1").fetchSemanticsNodes().isNotEmpty() }
        assertEquals(DEFAULT_MAP_ID, app.prefs.selectedMapId.value)
        waitReally { runBlocking { app.database.mapDao().allMaps().size == 1 } }
        runBlocking {
            assertEquals(0, app.database.mapDao().pointsOf(trip).size)
            assertEquals(0, app.database.mapDao().landmarksOf(trip).size)
        }
        // 最後の 1 枚は消せない
        vm.deleteMap(vm.currentMap.value!!)
        Thread.sleep(500)
        compose.waitForIdle()
        assertEquals(1, runBlocking { app.database.mapDao().allMaps() }.size)
    }
}

/** 新しい地図を作ると、その地図（まだ真っ白）に切りかわる。 */
class NewMapRenderTest : MapRenderTestBase() {
    @Test
    fun createsANewMapAndSwitchesToIt() {
        grant()
        seedThreeDays()
        compose.setContent { MapScreen() }
        waitForRoads()
        val vm = ViewModelProvider(compose.activity)[MapViewModel::class.java]
        vm.createMap("  通勤  ", PenColors.all.first { it.name == "深緑" }.argb)
        waitReally { compose.onAllNodesWithText("通勤").fetchSemanticsNodes().isNotEmpty() }
        // 距離・旅の回数・目印は別々に読みこむので、すべて新しい地図の分になるまで待つ
        waitReally {
            compose.onAllNodesWithText("0 m").fetchSemanticsNodes().isNotEmpty() &&
                compose.onAllNodesWithText("旅 0 回 · 目印 0").fetchSemanticsNodes().isNotEmpty()
        }
        save("maps-new-empty")
    }
}
