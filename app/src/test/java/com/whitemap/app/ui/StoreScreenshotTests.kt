package com.whitemap.app.ui

import android.Manifest
import android.app.Application
import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.Build
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.core.graphics.Insets
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.lifecycle.Lifecycle
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import com.whitemap.app.MainActivity
import com.whitemap.app.WhiteMapApp
import com.whitemap.app.data.DiaryNoteEntity
import com.whitemap.app.data.LandmarkEntity
import com.whitemap.app.data.PointEntity
import com.whitemap.app.data.SavedCamera
import com.whitemap.app.data.TrackEntity
import kotlinx.coroutines.runBlocking
import org.junit.After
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
 * Google Play の掲載用スクリーンショットを撮る（docs/play/README.md を参照）。
 *
 * - 本物の MainActivity（端から端までの表示の設定を含む）を、Android 16（API 36 = いまの targetSdk）で動かす。
 *   新しい Android の動作変更で、ボタンがステータスバーやナビゲーションバーに重なっていないかも確かめる。
 * - Play の条件（縦横比 2:1 以内）に合うよう、411×800dp（xxhdpi で 1233×2400px、縦横比 1.95）で描く。
 * - 出力先: app/build/outputs/store-screenshots/ 以下の PNG
 * - 端末の状態がテストの間で残らないよう、ほかの画面テストと同じく 1 クラス 1 テストにしている。
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = "w411dp-h800dp-xxhdpi")
abstract class StoreScreenshotBase {
    @get:Rule val compose = createEmptyComposeRule()

    protected val app get() = ApplicationProvider.getApplicationContext<WhiteMapApp>()
    protected var scenario: ActivityScenario<MainActivity>? = null

    private val lat0 = 35.6812
    private val lon0 = 139.7671
    private val dLat = 1 / 111_133.0
    private val dLon = 1 / (111_319.0 * cos(Math.toRadians(lat0)))

    @Before
    fun setUp() {
        app.deleteDatabase("whitemap.db")
        shadowOf(ApplicationProvider.getApplicationContext<Application>()).grantPermissions(
            Manifest.permission.ACCESS_FINE_LOCATION,
            Manifest.permission.ACCESS_COARSE_LOCATION,
            Manifest.permission.POST_NOTIFICATIONS,
        )
        app.prefs.setOrigin(lat0, lon0)
    }

    @After
    fun tearDown() {
        scenario?.close()
    }

    // ---- ここから下は道具 ----

    protected fun launch() {
        scenario = ActivityScenario.launch(MainActivity::class.java).also {
            it.moveToState(Lifecycle.State.RESUMED)
        }
        fakeSystemBars()
        compose.waitForIdle()
    }

    /**
     * Robolectric の画面にはステータスバーもナビゲーションバーもないので、ふつうのスマホと同じ大きさの
     * バーがあることにして、画面の部品に伝える（ステータスバー 40dp、3 ボタンのナビゲーションバー 48dp）。
     * スクリーンショットでは、バーのぶんは白い余白になる。
     */
    private fun fakeSystemBars() {
        scenario!!.onActivity { activity ->
            val density = activity.resources.displayMetrics.density
            val insets = WindowInsetsCompat.Builder()
                .setInsets(WindowInsetsCompat.Type.statusBars(), Insets.of(0, (STATUS_BAR_DP * density).toInt(), 0, 0))
                .setInsets(WindowInsetsCompat.Type.navigationBars(), Insets.of(0, 0, 0, (NAV_BAR_DP * density).toInt()))
                .build()
            ViewCompat.dispatchApplyWindowInsets(activity.window.decorView, insets)
        }
    }

    /**
     * 端から端まで描く表示（Android 15 以降は必須）で、ボタンなどが
     * ステータスバー・ナビゲーションバーの下にもぐっていないか。
     * 地図そのものは画面いっぱいに描くので、文字のある部品だけを見る。
     */
    protected fun checkButtonsClearOfSystemBars() {
        fakeSystemBars()
        compose.waitForIdle()
        var top = 0
        var bottom = 0
        var height = 0
        scenario!!.onActivity { activity ->
            val density = activity.resources.displayMetrics.density
            top = (STATUS_BAR_DP * density).toInt()
            bottom = (NAV_BAR_DP * density).toInt()
            height = activity.window.decorView.height
        }
        val nodes = compose.onAllNodesWithText("", substring = true).fetchSemanticsNodes() +
            compose.onAllNodesWithContentDescription("", substring = true).fetchSemanticsNodes()
        assertTrue("some buttons and texts should be on screen", nodes.isNotEmpty())
        for (node in nodes) {
            val r = node.boundsInRoot
            if (r.width >= 1000f || r.height >= 1000f) continue // 地図（画面いっぱい）や地図上の地名は除く
            if (node.config.getOrNull(SemanticsProperties.Text)?.any { it.text in mapLabels } == true) continue
            assertTrue("${node.config} overlaps the status bar: $r (top=$top)", r.top >= top)
            assertTrue("${node.config} overlaps the navigation bar: $r (bottom=$bottom)", r.bottom <= height - bottom)
        }
    }

    /** 地図に描いた地名（地図といっしょに画面の端まで動くので、バーに重なってよい）。 */
    private val mapLabels = setOf("パン屋", "川沿いのベンチ", "公園")

    protected fun waitForRoads() {
        compose.waitUntil(10_000) {
            compose.onAllNodesWithText("旅", substring = true).fetchSemanticsNodes().isNotEmpty() &&
                compose.onAllNodesWithText("0 m").fetchSemanticsNodes().isEmpty()
        }
    }

    protected fun waitForText(text: String, substring: Boolean = false) {
        compose.waitUntil(10_000) {
            compose.onAllNodesWithText(text, substring = substring).fetchSemanticsNodes().isNotEmpty()
        }
    }

    protected fun waitForDescription(description: String) {
        compose.waitUntil(10_000) {
            compose.onAllNodesWithContentDescription(description).fetchSemanticsNodes().isNotEmpty()
        }
    }

    protected fun save(name: String): Bitmap {
        compose.waitForIdle()
        lateinit var bmp: Bitmap
        scenario!!.onActivity { activity ->
            val view = activity.window.decorView
            bmp = Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888)
            view.draw(Canvas(bmp))
        }
        val dir = File("build/outputs/store-screenshots").apply { mkdirs() }
        File(dir, "$name.png").outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
        return bmp
    }

    /**
     * 1 週間ぶんの散歩（毎朝 9 時から）。駅前の大通りは毎日通るので真っ黒に、
     * 川沿いは 2 回で中くらいに、そのほかの道は 1 回だけなので薄く描かれる。
     */
    protected companion object {
        const val STATUS_BAR_DP = 40
        const val NAV_BAR_DP = 48
    }

    protected fun seedWeekOfWalks() {
        val zone = ZoneId.systemDefault()
        val today = LocalDate.now(zone)
        fun jitter(trip: Int, i: Int) = ((trip * 7 + i * 3) % 9 - 4) * 0.8
        val mainStreet = { trip: Int -> (0..40).map { -200.0 + it * 10 to -40.0 + jitter(trip, it) } }
        val river = { trip: Int ->
            (0..60).map { val a = it / 60.0 * Math.PI; -150.0 + it * 6 to 120 + 60 * sin(a * 2) + jitter(trip, it) }
        }
        val north = (0..30).map { 20.0 to -40.0 + it * 8 } + (1..20).map { 20.0 + it * 6 to 200.0 - it * 4 }
        val alley = (0..25).map { -120.0 to -40.0 - it * 7 } + (1..15).map { -120.0 + it * 9 to -215.0 }
        val park = (0..48).map { val a = it / 48.0 * 2 * Math.PI; 120 + 45 * cos(a) to -150 + 35 * sin(a) }
        val toPark = (0..14).map { 200.0 - it * 6 to -40.0 - it * 5 }
        val hill = (0..30).map { -200.0 - it * 3 to -40.0 + it * 9 + 10 * sin(it / 5.0) }
        val plan = listOf(
            6L to listOf(mainStreet(0), alley),
            5L to listOf(mainStreet(1), toPark, park),
            4L to listOf(mainStreet(2), hill),
            3L to listOf(river(0)),
            2L to listOf(mainStreet(3), toPark),
            1L to listOf(river(1), mainStreet(4)),
            0L to listOf(mainStreet(5), north),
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
                    t += 3 * 3_600_000L
                }
            }
            dao.insertLandmark(LandmarkEntity(lat = lat0 - 40 * dLat, lon = lon0 + 20 * dLon, name = "パン屋", createdAt = 1))
            dao.insertLandmark(LandmarkEntity(lat = lat0 + 120 * dLat, lon = lon0 - 150 * dLon, name = "川沿いのベンチ", createdAt = 2))
            dao.insertLandmark(LandmarkEntity(lat = lat0 - 150 * dLat, lon = lon0 + 120 * dLon, name = "公園", createdAt = 3))
            dao.putNote(DiaryNoteEntity(today.minusDays(1).toString(), "川沿いの銀杏が黄色かった", 1))
            dao.putNote(DiaryNoteEntity(today.minusDays(4).toString(), "坂の上から海が見えた", 2))
        }
    }
}

/** Android 16（API 36）・targetSdk 36 で動いていること。 */
class TargetSdkTest : StoreScreenshotBase() {
    @Test
    fun runsOnTargetSdk() {
        assertEquals(36, Build.VERSION.SDK_INT)
        assertEquals(36, app.applicationInfo.targetSdkVersion)
    }
}

/** 1 枚目：はじめは真っ白。 */
class EmptyMapStoreScreenshot : StoreScreenshotBase() {
    @Test
    fun emptyMap() {
        launch()
        waitForText("まだ、なにもない", substring = true)
        checkButtonsClearOfSystemBars()
        save("1-empty")
    }
}

/** 2 枚目：歩いた道が地図になる（よく通る道ほど濃い）。 */
class RoadsStoreScreenshot : StoreScreenshotBase() {
    @Test
    fun walkedRoads() {
        seedWeekOfWalks()
        // xxhdpi なので 3px = 1dp。町内（約 440m 四方）が収まる縮尺
        app.prefs.setCamera(SavedCamera(x = -25.0, y = -10.0, scale = 2.8f, follow = false))
        launch()
        waitForRoads()
        compose.mainClock.advanceTimeBy(1_000)
        checkButtonsClearOfSystemBars()
        val bmp = save("2-roads")
        var dark = 0
        for (x in 0 until bmp.width step 2) for (y in 0 until bmp.height step 2) {
            if ((bmp.getPixel(x, y) and 0xFF) < 0x40) dark++
        }
        assertTrue("roads should be drawn (px=$dark)", dark > 300)
    }
}

/** 3・4 枚目：日記の一覧と、その日の道。戻る操作でとじる。 */
class DiaryStoreScreenshot : StoreScreenshotBase() {
    @Test
    fun diaryListAndDay() {
        seedWeekOfWalks()
        launch()
        waitForRoads()
        compose.onNodeWithContentDescription("日記").performClick()
        waitForText("日分", substring = true)
        compose.mainClock.advanceTimeBy(1_000)
        save("3-diary")

        compose.onNodeWithText("昨日", substring = true).performClick()
        waitForDescription("日記をとじる")
        waitForText("川沿いの銀杏が黄色かった")
        compose.mainClock.advanceTimeBy(1_000)
        checkButtonsClearOfSystemBars()
        save("4-day")

        // 戻る操作（Android 16 では予測型の「戻る」が標準）で日記の 1 日がとじ、ふだんの地図に戻る
        scenario!!.onActivity { it.onBackPressedDispatcher.onBackPressed() }
        compose.waitUntil(10_000) {
            compose.onAllNodesWithContentDescription("日記をとじる").fetchSemanticsNodes().isEmpty()
        }
        compose.onNodeWithContentDescription("日記").assertExists()
    }
}

/** 5 枚目：回転した地図。 */
class RotatedStoreScreenshot : StoreScreenshotBase() {
    @Test
    fun rotatedMap() {
        seedWeekOfWalks()
        app.prefs.setCamera(SavedCamera(x = -40.0, y = 20.0, scale = 3.3f, follow = false, rotation = 28f))
        launch()
        waitForRoads()
        compose.onNodeWithContentDescription("北を上にする").assertExists()
        compose.mainClock.advanceTimeBy(1_000)
        checkButtonsClearOfSystemBars()
        save("5-rotated")
    }
}
