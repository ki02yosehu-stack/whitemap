package com.whitemap.app.ui

import android.app.Application
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.whitemap.app.WhiteMapApp
import com.whitemap.app.data.DiaryNoteEntity
import com.whitemap.app.data.GpxImporter
import com.whitemap.app.data.ImportResult
import com.whitemap.app.data.LandmarkEntity
import com.whitemap.app.data.MapEntity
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
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.shareIn
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.transform
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.LocalDate
import java.time.ZoneId

@OptIn(ExperimentalCoroutinesApi::class)
class MapViewModel(application: Application) : AndroidViewModel(application) {
    private val app = application as WhiteMapApp
    private val dao = app.database.mapDao()
    private val prefs = app.prefs

    private val _projection = MutableStateFlow(prefs.origin()?.let { LocalProjection(it.first, it.second) })
    /** 地図の座標系。最初の位置が分かるまでは null（何も描けない）。 */
    val projection: StateFlow<LocalProjection?> = _projection.asStateFlow()

    // ---- 地図（用途別） ----

    /** 選んでいる地図の id。次に開いたときも覚えている。 */
    private val selectedMapId: StateFlow<Long> = prefs.selectedMapId

    /** すべての地図（作った順）。 */
    val maps: StateFlow<List<MapEntity>> =
        dao.observeMaps().stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    /** 選んでいる地図。読みこむまでは null。 */
    val currentMap: StateFlow<MapEntity?> =
        combine(maps, selectedMapId) { maps, id -> maps.firstOrNull { it.id == id } ?: maps.firstOrNull() }
            .stateIn(viewModelScope, SharingStarted.Eagerly, null)

    // ---- ペン（1 枚の地図の中で色を使い分ける） ----

    /** いま持っているペンの色（ARGB）。地図のペンの色のままなら null。地図ごとに覚えておく。 */
    val currentPen: StateFlow<Int?> =
        combine(selectedMapId, prefs.pens) { id, pens -> pens[id] }
            .stateIn(viewModelScope, SharingStarted.Eagerly, null)

    /** ペンを持ち替える。記録中なら、そこから先の道がこの色になる。地図の色を選ぶと「地図の色」に戻る。 */
    fun choosePen(color: Int) {
        val map = currentMap.value ?: return
        prefs.setPen(map.id, color.takeIf { it != map.color })
    }

    /**
     * その日にこの地図で記録した道を、すべてそのペンの色に塗りかえる。地図の色を選ぶと「地図の色」に戻す。
     * 日付は端末のタイムゾーンで区切る（日記と同じ）。
     */
    fun recolorDay(date: LocalDate, color: Int) {
        val map = currentMap.value ?: return
        val zone = ZoneId.systemDefault()
        val from = date.atStartOfDay(zone).toInstant().toEpochMilli()
        val to = date.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli()
        viewModelScope.launch { dao.recolorPoints(map.id, from, to, color.takeIf { it != map.color }) }
    }

    fun selectMap(id: Long) {
        if (id == selectedMapId.value) return
        closeDay()
        prefs.setSelectedMapId(id)
    }

    /** 地図を作って、その地図に切りかえる。 */
    fun createMap(name: String, color: Int) {
        val clean = name.trim().take(MAP_NAME_MAX_LENGTH).ifEmpty { return }
        viewModelScope.launch {
            val id = dao.insertMap(MapEntity(name = clean, color = color, createdAt = System.currentTimeMillis()))
            selectMap(id)
        }
    }

    /** 名前と色を変える（道の組み立て直しは起きない。描くときの色が変わるだけ）。 */
    fun updateMap(map: MapEntity, name: String, color: Int) {
        val clean = name.trim().take(MAP_NAME_MAX_LENGTH).ifEmpty { map.name }
        viewModelScope.launch { dao.updateMap(map.copy(name = clean, color = color)) }
    }

    /** その地図の旅の回数と目印の数（消す前の確認用）。 */
    suspend fun countsOf(map: MapEntity): Pair<Int, Int> = dao.tripCountOf(map.id) to dao.landmarkCountOf(map.id)

    /** 地図を、旅・地点・目印ごと消す。最後の 1 枚は消せない。 */
    fun deleteMap(map: MapEntity) {
        viewModelScope.launch {
            val rest = dao.allMaps().filter { it.id != map.id }
            if (rest.isEmpty()) return@launch
            if (selectedMapId.value == map.id) selectMap(rest.first().id)
            dao.deleteMap(map.id)
        }
    }

    /**
     * 選んでいる地図の点（道・日記の両方で使うので 1 回だけ読む）。
     *
     * 記録中は数秒ごとに点が増えるが、そのたびに地図全体を組み立て直すと重くなるので、
     * 記録中は [RECORDING_REFRESH_MS] に 1 回までにまとめる。待っている間に増えた点は、
     * 待ち終わったときに 1 回でまとめて読みこむ。
     */
    private val points = selectedMapId
        .flatMapLatest { mapId ->
            dao.observePointsChanged()
                .conflate()
                .transform {
                    emit(dao.pointsOf(mapId))
                    delay(if (TrackingService.isRecording.value) RECORDING_REFRESH_MS else IDLE_REFRESH_MS)
                }
        }
        .shareIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), replay = 1)

    val roads: StateFlow<RoadNetwork> =
        combine(points, _projection.filterNotNull()) { points, proj ->
            // 描画用の区画分けもここ（裏のスレッド）で済ませておく
            TrackGeometry.build(points, proj).also { it.layers }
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
                    roads = TrackGeometry.build(dayPoints, proj).also { it.layers },
                    start = first?.let { WorldPoint(proj.x(it.lon), proj.y(it.lat)) },
                    end = last?.let { WorldPoint(proj.x(it.lon), proj.y(it.lat)) },
                ),
                minX = proj.x(day.minLon), maxX = proj.x(day.maxLon),
                minY = proj.y(day.maxLat), maxY = proj.y(day.minLat),
            )
        }
            .flowOn(Dispatchers.Default)
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    /** 日記の一言メモ（日付 → メモ）。 */
    val notes: StateFlow<Map<LocalDate, String>> =
        dao.observeNotes()
            .map { list -> list.associate { LocalDate.parse(it.date) to it.text } }
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyMap())

    /** メモを書く。空にすると消す。 */
    fun setNote(date: LocalDate, text: String) {
        val clean = text.replace('\n', ' ').trim().take(NOTE_MAX_LENGTH)
        viewModelScope.launch {
            if (clean.isEmpty()) dao.deleteNote(date.toString())
            else dao.putNote(DiaryNoteEntity(date.toString(), clean, System.currentTimeMillis()))
        }
    }

    fun openDay(date: LocalDate) {
        selectedDate.value = date
    }

    fun closeDay() {
        selectedDate.value = null
    }

    val landmarks: StateFlow<List<LandmarkEntity>> =
        selectedMapId.flatMapLatest { dao.observeLandmarks(it) }
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val tripCount: StateFlow<Int> =
        selectedMapId.flatMapLatest { dao.observeTripCount(it) }
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), 0)

    val isRecording: StateFlow<Boolean> = TrackingService.isRecording
    val currentLocation = CurrentLocation.location

    val savedCamera: SavedCamera? = prefs.camera()

    init {
        // 選んでいた地図が見つからなければ（消したなど）、最初の地図にする
        viewModelScope.launch {
            maps.collect { list ->
                if (list.isNotEmpty() && list.none { it.id == selectedMapId.value }) prefs.setSelectedMapId(list.first().id)
            }
        }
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
                LandmarkEntity(
                    lat = lat, lon = lon, name = name.trim(), createdAt = System.currentTimeMillis(),
                    mapId = selectedMapId.value,
                )
            )
        }
    }

    fun renameLandmark(landmark: LandmarkEntity, name: String) {
        viewModelScope.launch { dao.updateLandmark(landmark.copy(name = name.trim())) }
    }

    fun deleteLandmark(landmark: LandmarkEntity) {
        viewModelScope.launch { dao.deleteLandmark(landmark) }
    }

    /** 選んでいる地図の道と目印を消す（地図そのものと、日記のメモは残す）。 */
    fun clearCurrentMap() {
        val mapId = selectedMapId.value
        viewModelScope.launch { dao.clearMap(mapId) }
    }

    /**
     * GPX ファイルとして書き出す。成功したら true。
     * @param allMaps true ならすべての地図を、false なら選んでいる地図だけを書き出す。
     *   どちらも地図の名前とペンの色を入れるので、読みこむと元の地図に戻る。
     */
    suspend fun exportGpx(uri: Uri, allMaps: Boolean = false): Boolean = withContext(Dispatchers.IO) {
        runCatching {
            val mapId = selectedMapId.value
            val maps = dao.allMaps().filter { allMaps || it.id == mapId }
            val points = if (allMaps) dao.pointsOfAllMaps() else dao.pointsOf(mapId)
            val landmarks = if (allMaps) dao.allLandmarks().filter { l -> maps.any { it.id == l.mapId } } else dao.landmarksOf(mapId)
            val trackMapIds = dao.allTracks().associate { it.id to it.mapId }
            val notes = dao.allNotes()
            app.contentResolver.openOutputStream(uri)?.bufferedWriter(Charsets.UTF_8)?.use { w ->
                GpxWriter.write(w, points, landmarks, notes, maps, trackMapIds)
            } ?: error("cannot open $uri")
        }.isSuccess
    }

    /** GPX ファイルの道と目印を、選んでいる地図に足す。読めなかったら null。 */
    suspend fun importGpx(uri: Uri): ImportResult? = withContext(Dispatchers.IO) {
        runCatching {
            val result = app.contentResolver.openInputStream(uri)?.use { GpxImporter(app.database).import(it, selectedMapId.value) }
                ?: error("cannot open $uri")
            // 入れ直した直後など、地図の基準点がまだないときは読みこんだ場所を基準にする
            result.firstPoint?.let { setOrigin(it.first, it.second) }
            result
        }.getOrNull()
    }
}

/** 地図の名前の長さの上限（文字）。 */
const val MAP_NAME_MAX_LENGTH = 20

/** 一言メモの長さの上限（文字）。 */
const val NOTE_MAX_LENGTH = 80

/** 記録中に地図を組み立て直す間隔の下限（ミリ秒）。 */
private const val RECORDING_REFRESH_MS = 5_000L

/** 記録していないとき（GPX の読みこみや目印の追加など）。続けて変わったときにまとめる程度。 */
private const val IDLE_REFRESH_MS = 300L

/** 日記で見ている 1 日。minX〜maxY はその日に通った範囲（ローカル座標）。 */
class DayView(
    val day: DiaryDay,
    val highlight: DayHighlight,
    val minX: Double,
    val maxX: Double,
    val minY: Double,
    val maxY: Double,
)
