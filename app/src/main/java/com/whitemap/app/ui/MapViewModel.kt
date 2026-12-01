package com.whitemap.app.ui

import android.app.Application
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.whitemap.app.WhiteMapApp
import com.whitemap.app.data.GpxImporter
import com.whitemap.app.data.ImportResult
import com.whitemap.app.data.LandmarkEntity
import com.whitemap.app.data.SavedCamera
import com.whitemap.app.location.CurrentLocation
import com.whitemap.app.location.TrackingService
import com.whitemap.app.util.Diary
import com.whitemap.app.util.DiaryDay
import com.whitemap.app.util.GpxWriter
import com.whitemap.app.util.LocalProjection
import com.whitemap.app.util.RoadNetwork
import com.whitemap.app.util.TrackGeometry
import com.whitemap.app.util.WorldPoint
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.shareIn
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.LocalDate
import java.time.ZoneId

class MapViewModel(application: Application) : AndroidViewModel(application) {
    private val app = application as WhiteMapApp
    private val dao = app.database.mapDao()
    private val prefs = app.prefs

    private val _projection = MutableStateFlow(prefs.origin()?.let { LocalProjection(it.first, it.second) })
    /** 地図の座標系。最初の位置が分かるまでは null（何も描けない）。 */
    val projection: StateFlow<LocalProjection?> = _projection.asStateFlow()

    /** 記録したすべての点（道・日記の両方で使うので 1 回だけ読む）。 */
    private val points = dao.observePoints()
        .shareIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), replay = 1)

    val roads: StateFlow<RoadNetwork> =
        combine(points, _projection.filterNotNull()) { points, proj ->
            TrackGeometry.build(points, proj)
        }
            .flowOn(Dispatchers.Default)
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), RoadNetwork.EMPTY)

    // ---- 日記 ----

    /** 記録のある日（新しい順）。 */
    val diaryDays: StateFlow<List<DiaryDay>> =
        points.map { Diary.days(it, ZoneId.systemDefault()) }
            .flowOn(Dispatchers.Default)
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    private val selectedDate = MutableStateFlow<LocalDate?>(null)

    /** 日記で見ている日。null ならふだんの地図。 */
    val dayView: StateFlow<DayView?> =
        combine(points, _projection, selectedDate, diaryDays) { points, proj, date, days ->
            if (date == null || proj == null) return@combine null
            val day = days.firstOrNull { it.date == date } ?: return@combine null
            val dayPoints = Diary.pointsOn(points, date, ZoneId.systemDefault())
            val first = dayPoints.minByOrNull { it.time }
            val last = dayPoints.maxByOrNull { it.time }
            DayView(
                day = day,
                highlight = DayHighlight(
                    roads = TrackGeometry.build(dayPoints, proj),
                    start = first?.let { WorldPoint(proj.x(it.lon), proj.y(it.lat)) },
                    end = last?.let { WorldPoint(proj.x(it.lon), proj.y(it.lat)) },
                ),
                minX = proj.x(day.minLon), maxX = proj.x(day.maxLon),
                minY = proj.y(day.maxLat), maxY = proj.y(day.minLat),
            )
        }
            .flowOn(Dispatchers.Default)
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    fun openDay(date: LocalDate) {
        selectedDate.value = date
    }

    fun closeDay() {
        selectedDate.value = null
    }

    val landmarks: StateFlow<List<LandmarkEntity>> =
        dao.observeLandmarks().stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val tripCount: StateFlow<Int> =
        dao.observeTripCount().stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), 0)

    val isRecording: StateFlow<Boolean> = TrackingService.isRecording
    val currentLocation = CurrentLocation.location

    val savedCamera: SavedCamera? = prefs.camera()

    init {
        // 原点が未設定なら、記録済みの最初の点か、最初に取れた現在地を原点にする
        if (_projection.value == null) {
            viewModelScope.launch {
                val first = dao.firstPoint()
                if (first != null) {
                    setOrigin(first.lat, first.lon)
                } else {
                    val loc = CurrentLocation.location.filterNotNull().first()
                    setOrigin(loc.latitude, loc.longitude)
                }
            }
        }
    }

    private fun setOrigin(lat: Double, lon: Double) {
        if (_projection.value != null) return
        prefs.setOrigin(lat, lon)
        _projection.value = LocalProjection(lat, lon)
    }

    fun saveCamera(camera: SavedCamera) = prefs.setCamera(camera)

    fun addLandmark(lat: Double, lon: Double, name: String) {
        viewModelScope.launch {
            dao.insertLandmark(
                LandmarkEntity(lat = lat, lon = lon, name = name.trim(), createdAt = System.currentTimeMillis())
            )
        }
    }

    fun renameLandmark(landmark: LandmarkEntity, name: String) {
        viewModelScope.launch { dao.updateLandmark(landmark.copy(name = name.trim())) }
    }

    fun deleteLandmark(landmark: LandmarkEntity) {
        viewModelScope.launch { dao.deleteLandmark(landmark) }
    }

    fun clearAll() {
        viewModelScope.launch { dao.clearAll() }
    }

    /** GPX ファイルとして書き出す。成功したら true。 */
    suspend fun exportGpx(uri: Uri): Boolean = withContext(Dispatchers.IO) {
        runCatching {
            val points = dao.allPoints()
            val landmarks = dao.allLandmarks()
            app.contentResolver.openOutputStream(uri)?.bufferedWriter(Charsets.UTF_8)?.use { w ->
                GpxWriter.write(w, points, landmarks)
            } ?: error("cannot open $uri")
        }.isSuccess
    }

    /** GPX ファイルの道と目印を地図に足す。読めなかったら null。 */
    suspend fun importGpx(uri: Uri): ImportResult? = withContext(Dispatchers.IO) {
        runCatching {
            val result = app.contentResolver.openInputStream(uri)?.use { GpxImporter(app.database).import(it) }
                ?: error("cannot open $uri")
            // 入れ直した直後など、地図の基準点がまだないときは読みこんだ場所を基準にする
            result.firstPoint?.let { setOrigin(it.first, it.second) }
            result
        }.getOrNull()
    }
}

/** 日記で見ている 1 日。minX〜maxY はその日に通った範囲（ローカル座標）。 */
class DayView(
    val day: DiaryDay,
    val highlight: DayHighlight,
    val minX: Double,
    val maxX: Double,
    val minY: Double,
    val maxY: Double,
)
