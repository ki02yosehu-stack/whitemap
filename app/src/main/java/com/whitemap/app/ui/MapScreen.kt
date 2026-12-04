package com.whitemap.app.ui

import android.Manifest
import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.FiberManualRecord
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.MyLocation
import androidx.compose.material.icons.filled.Navigation
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.outlined.AutoStories
import androidx.compose.material.icons.outlined.LocationSearching
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SmallFloatingActionButton
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.unit.toSize
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.LifecycleStartEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.whitemap.app.data.LandmarkEntity
import com.whitemap.app.data.MapEntity
import com.whitemap.app.data.PenColors
import com.whitemap.app.data.SavedCamera
import com.whitemap.app.location.CurrentLocation
import com.whitemap.app.location.TrackingService
import com.whitemap.app.location.hasLocationPermission
import com.whitemap.app.location.requestLocationUpdates
import com.whitemap.app.util.TrackGeometry
import com.whitemap.app.util.WorldPoint
import kotlinx.coroutines.launch
import java.time.LocalDate

private val locationPermissions = buildList {
    add(Manifest.permission.ACCESS_FINE_LOCATION)
    add(Manifest.permission.ACCESS_COARSE_LOCATION)
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) add(Manifest.permission.POST_NOTIFICATIONS)
}.toTypedArray()

@Composable
fun MapScreen(vm: MapViewModel = viewModel()) {
    val context = LocalContext.current
    val density = LocalDensity.current
    val scope = rememberCoroutineScope()
    val snackbar = remember { SnackbarHostState() }

    val roads by vm.roads.collectAsStateWithLifecycle()
    val landmarks by vm.landmarks.collectAsStateWithLifecycle()
    val tripCount by vm.tripCount.collectAsStateWithLifecycle()
    val projection by vm.projection.collectAsStateWithLifecycle()
    val isRecording by vm.isRecording.collectAsStateWithLifecycle()
    val location by vm.currentLocation.collectAsStateWithLifecycle()
    val diaryDays by vm.diaryDays.collectAsStateWithLifecycle()
    val dayView by vm.dayView.collectAsStateWithLifecycle()
    val notes by vm.notes.collectAsStateWithLifecycle()
    var editingNote by rememberSaveable { mutableStateOf<LocalDate?>(null) }
    val maps by vm.maps.collectAsStateWithLifecycle()
    val currentMap by vm.currentMap.collectAsStateWithLifecycle()
    val currentPen by vm.currentPen.collectAsStateWithLifecycle()
    // 日記で、色を塗りかえている日
    var recoloringDay by rememberSaveable { mutableStateOf<LocalDate?>(null) }
    val penColor = currentMap?.color ?: PenColors.INK.argb
    // 地図の一覧・編集
    var showMapList by remember { mutableStateOf(false) }
    var creatingMap by remember { mutableStateOf(false) }
    var editingMap by remember { mutableStateOf<MapEntity?>(null) }
    var deletingMap by remember { mutableStateOf<Triple<MapEntity, Int, Int>?>(null) }

    val camera = remember {
        val saved = vm.savedCamera
        MapCamera(
            saved?.x ?: 0.0,
            saved?.y ?: 0.0,
            saved?.scale ?: with(density) { 1.2.dp.toPx() },
            saved?.rotation ?: 0f,
        )
    }
    var mapSize by remember { mutableStateOf(Size.Zero) }
    var follow by rememberSaveable { mutableStateOf(vm.savedCamera?.follow ?: true) }

    var hasPermission by remember { mutableStateOf(context.hasLocationPermission()) }
    var startAfterGrant by remember { mutableStateOf(false) }
    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) {
        hasPermission = context.hasLocationPermission()
        if (startAfterGrant && hasPermission) TrackingService.start(context)
        startAfterGrant = false
    }
    LaunchedEffect(Unit) {
        if (!hasPermission) permissionLauncher.launch(locationPermissions)
    }

    // 画面を見ている間は現在地を表示する（記録していなくても）
    LifecycleStartEffect(hasPermission) {
        val stop = context.requestLocationUpdates(3_000, 0f) { CurrentLocation.update(it) }
        onStopOrDispose { stop() }
    }
    LifecycleEventEffect(Lifecycle.Event.ON_STOP) {
        vm.saveCamera(SavedCamera(camera.x, camera.y, camera.scale, follow, camera.rotation))
    }

    // 追従モード：現在地が動いたら地図もついていく
    LaunchedEffect(follow, location, projection) {
        val loc = location ?: return@LaunchedEffect
        val proj = projection ?: return@LaunchedEffect
        if (follow) camera.animateTo(proj.x(loc.longitude), proj.y(loc.latitude))
    }

    // 日記：一覧を開いているか。選んだ日は ViewModel が持つ
    var showDiary by rememberSaveable { mutableStateOf(false) }
    BackHandler(enabled = showDiary) { showDiary = false }
    BackHandler(enabled = !showDiary && dayView != null) { vm.closeDay() }

    // 日記で日を選んだら、その日に通った範囲が見えるように地図を動かす（回転はそのまま）
    val openedDate = dayView?.day?.date
    LaunchedEffect(openedDate, mapSize) {
        val view = dayView ?: return@LaunchedEffect
        if (mapSize == Size.Zero) return@LaunchedEffect
        follow = false
        val padding = with(density) {
            MapCamera.Padding(left = 32.dp.toPx(), top = 150.dp.toPx(), right = 32.dp.toPx(), bottom = 170.dp.toPx())
        }
        val (x, y, scale) = camera.fit(
            view.minX, view.minY, view.maxX, view.maxY, mapSize, padding,
            maxScale = with(density) { 2.5.dp.toPx() },
        )
        camera.animateTo(x, y, scale, durationMillis = 600)
    }

    var newLandmarkAt by remember { mutableStateOf<WorldPoint?>(null) }
    var editing by remember { mutableStateOf<LandmarkEntity?>(null) }
    var confirmClear by remember { mutableStateOf(false) }
    var showAbout by remember { mutableStateOf(false) }

    // 書き出すのが「すべての地図」か「選んでいる地図」か（ファイルの場所を選ぶ画面から戻ったときに使う）
    var exportAllMaps by rememberSaveable { mutableStateOf(false) }
    val exportLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/gpx+xml")
    ) { uri ->
        if (uri != null) scope.launch {
            val ok = vm.exportGpx(uri, allMaps = exportAllMaps)
            snackbar.showSnackbar(if (ok) "GPXファイルに書き出しました" else "書き出しに失敗しました")
        }
    }

    val importLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) scope.launch {
            val result = vm.importGpx(uri)
            snackbar.showSnackbar(
                when {
                    result == null -> "読みこめませんでした（GPXファイルではないようです）"
                    result.trips == 0 && result.landmarks == 0 && result.maps == 0 && result.skipped > 0 ->
                        "すべて、すでに地図にあります"
                    result.trips == 0 && result.landmarks == 0 && result.maps == 0 -> "道も目印も入っていないファイルでした"
                    else -> (if (result.maps > 0) "地図 ${result.maps} 枚と、" else "") +
                        "旅 ${result.trips} 回・目印 ${result.landmarks} 個を読みこみました" +
                        if (result.skipped > 0) "（すでにある ${result.skipped} 件は飛ばしました）" else ""
                }
            )
        }
    }

    Box(
        Modifier
            .fillMaxSize()
            .background(MapColors.Paper)
            .onSizeChanged { mapSize = it.toSize() }
    ) {
        WhiteMapCanvas(
            camera = camera,
            roads = roads,
            landmarks = landmarks,
            projection = projection,
            currentLocation = location,
            highlight = dayView?.highlight,
            penColor = penColor,
            onUserGesture = { follow = false },
            onLongPress = { if (projection != null) newLandmarkAt = it },
            onLandmarkTap = { editing = it },
            modifier = Modifier.fillMaxSize(),
        )

        // 何もないときのひとこと
        val hint = when {
            !hasPermission -> "位置情報を許可すると、\n地図づくりを始められます。"
            projection == null -> "現在地をさがしています…"
            dayView != null -> null
            roads.isEmpty && !isRecording -> "まだ、なにもない。\n歩いた道が、あなたの地図になる。"
            else -> null
        }
        if (hint != null) {
            Text(
                hint,
                modifier = Modifier.align(Alignment.Center).padding(top = 120.dp),
                color = Color(0xFF9A9A9A),
                fontSize = 15.sp,
                lineHeight = 24.sp,
                textAlign = TextAlign.Center,
            )
        }

        Box(Modifier.fillMaxSize().safeDrawingPadding().padding(12.dp)) {
            // 上：記録のまとめ（日記で日を見ているときは、その日のカード）とメニュー。その下に方位
            Column(Modifier.align(Alignment.TopStart).fillMaxWidth()) {
                val view = dayView
                if (view != null) {
                    val index = diaryDays.indexOfFirst { it.date == view.day.date }
                    val older = diaryDays.getOrNull(index + 1)
                    val newer = if (index > 0) diaryDays[index - 1] else null
                    DayCard(
                        day = view.day,
                        note = notes[view.day.date],
                        onEditNote = { editingNote = view.day.date },
                        onRecolor = { recoloringDay = view.day.date },
                        onOlder = older?.let { { vm.openDay(it.date) } },
                        onNewer = newer?.let { { vm.openDay(it.date) } },
                        onClose = { vm.closeDay() },
                        modifier = Modifier.fillMaxWidth(),
                    )
                } else Row(
                    Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.Top,
                ) {
                    StatsCard(
                        mapName = currentMap?.name.orEmpty(),
                        penColor = penColor,
                        meters = roads.totalMeters,
                        trips = tripCount,
                        landmarks = landmarks.size,
                        recording = isRecording,
                        onClick = { showMapList = true },
                    )
                    Spacer(Modifier.weight(1f))
                    Surface(shape = CircleShape, color = Color.White, shadowElevation = 2.dp) {
                        IconButton(onClick = { showDiary = true }) {
                            Icon(Icons.Outlined.AutoStories, contentDescription = "日記")
                        }
                    }
                    Spacer(Modifier.width(8.dp))
                    var menuOpen by remember { mutableStateOf(false) }
                    Box {
                        Surface(shape = CircleShape, color = Color.White, shadowElevation = 2.dp) {
                            IconButton(onClick = { menuOpen = true }) {
                                Icon(Icons.Filled.MoreVert, contentDescription = "メニュー")
                            }
                        }
                        DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                            DropdownMenuItem(
                                text = { Text("日記") },
                                onClick = { menuOpen = false; showDiary = true },
                            )
                            DropdownMenuItem(
                                text = { Text("この地図をGPXで書き出す") },
                                onClick = {
                                    menuOpen = false
                                    exportAllMaps = false
                                    exportLauncher.launch(gpxFileName(currentMap?.name))
                                },
                            )
                            if (maps.size > 1) DropdownMenuItem(
                                text = { Text("すべての地図をGPXで書き出す") },
                                onClick = {
                                    menuOpen = false
                                    exportAllMaps = true
                                    exportLauncher.launch(gpxFileName(null))
                                },
                            )
                            DropdownMenuItem(
                                text = { Text("GPXから読みこむ") },
                                // GPX は端末によってファイルの種類がうまく判別されないので、すべてのファイルから選べるようにする
                                onClick = { menuOpen = false; importLauncher.launch(arrayOf("*/*")) },
                            )
                            DropdownMenuItem(
                                text = { Text("この地図をまっさらにする") },
                                onClick = { menuOpen = false; confirmClear = true },
                            )
                            DropdownMenuItem(
                                text = { Text("使いかた") },
                                onClick = { menuOpen = false; showAbout = true },
                            )
                        }
                    }
                }
                Spacer(Modifier.height(10.dp))
                // 地図を回したときだけ出る方位。押すと北が上に戻る
                CompassButton(camera, Modifier.align(Alignment.End))
            }

            // 左下：縮尺
            ScaleBar(camera, Modifier.align(Alignment.BottomStart).padding(bottom = 76.dp))

            // 右下：現在地
            SmallFloatingActionButton(
                onClick = {
                    if (!hasPermission) permissionLauncher.launch(locationPermissions) else follow = true
                },
                modifier = Modifier.align(Alignment.BottomEnd).padding(bottom = 76.dp),
                containerColor = Color.White,
                contentColor = if (follow) MapColors.Me else MapColors.InkSoft,
            ) {
                Icon(
                    if (follow) Icons.Filled.MyLocation else Icons.Outlined.LocationSearching,
                    contentDescription = "現在地",
                )
            }

            // 下：ペンと記録ボタン
            Row(Modifier.align(Alignment.BottomCenter), verticalAlignment = Alignment.CenterVertically) {
                PenButton(
                    pen = currentPen ?: penColor,
                    mapColor = penColor,
                    onChoose = { vm.choosePen(it) },
                )
                Spacer(Modifier.width(12.dp))
                ExtendedFloatingActionButton(
                    onClick = {
                        when {
                            isRecording -> TrackingService.stop(context)
                            hasPermission -> {
                                follow = true
                                TrackingService.start(context)
                            }
                            else -> {
                                startAfterGrant = true
                                permissionLauncher.launch(locationPermissions)
                            }
                        }
                    },
                    containerColor = if (isRecording) Color.White else MapColors.Ink,
                    contentColor = if (isRecording) MapColors.Ink else Color.White,
                    icon = {
                        Icon(
                            if (isRecording) Icons.Filled.Stop else Icons.Filled.FiberManualRecord,
                            contentDescription = null,
                            tint = if (isRecording) MapColors.Ink else Color(0xFFE05050),
                        )
                    },
                    text = { Text(if (isRecording) "記録をとめる" else "道をつくる") },
                )
            }
        }

        SnackbarHost(snackbar, Modifier.align(Alignment.BottomCenter).safeDrawingPadding().padding(bottom = 80.dp))

        if (showDiary) {
            DiaryList(
                days = diaryDays,
                notes = notes,
                onOpen = { date ->
                    vm.openDay(date)
                    showDiary = false
                },
                onClose = { showDiary = false },
            )
        }
    }

    newLandmarkAt?.let { at ->
        LandmarkDialog(
            title = "目印を書きこむ",
            initialName = "",
            onConfirm = { name ->
                projection?.let { vm.addLandmark(it.lat(at.y), it.lon(at.x), name) }
                newLandmarkAt = null
            },
            onDismiss = { newLandmarkAt = null },
        )
    }
    editing?.let { lm ->
        LandmarkDialog(
            title = "目印",
            initialName = lm.name,
            onConfirm = { name -> vm.renameLandmark(lm, name); editing = null },
            onDelete = { vm.deleteLandmark(lm); editing = null },
            onDismiss = { editing = null },
        )
    }
    editingNote?.let { date ->
        NoteDialog(
            date = date,
            initial = notes[date].orEmpty(),
            onSave = { text -> vm.setNote(date, text); editingNote = null },
            onDismiss = { editingNote = null },
            maxLength = NOTE_MAX_LENGTH,
        )
    }
    recoloringDay?.let { date ->
        RecolorDayDialog(
            date = date,
            mapColor = penColor,
            onRecolor = { color -> vm.recolorDay(date, color); recoloringDay = null },
            onDismiss = { recoloringDay = null },
        )
    }
    if (showMapList) {
        MapListDialog(
            maps = maps,
            selectedId = currentMap?.id,
            onSelect = { vm.selectMap(it.id); showMapList = false },
            onEdit = { editingMap = it },
            onCreate = { creatingMap = true },
            onDismiss = { showMapList = false },
        )
    }
    if (creatingMap || editingMap != null) {
        val target = editingMap
        val close = { creatingMap = false; editingMap = null }
        MapEditDialog(
            map = target,
            canDelete = maps.size > 1,
            newColor = PenColors.all.firstOrNull { pen -> maps.none { it.color == pen.argb } }?.argb
                ?: PenColors.all[1].argb,
            onSave = { name, color ->
                if (target == null) {
                    vm.createMap(name, color)
                    showMapList = false
                } else {
                    vm.updateMap(target, name, color)
                }
                close()
            },
            onDelete = {
                if (target != null) scope.launch {
                    val (trips, marks) = vm.countsOf(target)
                    deletingMap = Triple(target, trips, marks)
                }
            },
            onDismiss = close,
        )
    }
    deletingMap?.let { (map, trips, marks) ->
        DeleteMapDialog(
            map = map, trips = trips, landmarks = marks,
            onConfirm = {
                vm.deleteMap(map)
                deletingMap = null
                editingMap = null
            },
            onDismiss = { deletingMap = null },
        )
    }
    if (confirmClear) {
        AlertDialog(
            onDismissRequest = { confirmClear = false },
            title = { Text("「${currentMap?.name.orEmpty()}」をまっさらにしますか？") },
            text = { Text("この地図に記録した道と目印がすべて消えます。ほかの地図と日記のメモは残ります。元に戻せません。") },
            confirmButton = {
                TextButton(onClick = { vm.clearCurrentMap(); confirmClear = false }) { Text("消す") }
            },
            dismissButton = { TextButton(onClick = { confirmClear = false }) { Text("やめる") } },
        )
    }
    if (showAbout) {
        val versionName = remember {
            runCatching { context.packageManager.getPackageInfo(context.packageName, 0).versionName }.getOrNull() ?: "?"
        }
        AlertDialog(
            onDismissRequest = { showAbout = false },
            title = { Text("白紙の地図") },
            text = {
                Text(
                    "この地図は、はじめは真っ白です。\n\n" +
                        "・「道をつくる」を押して出かけると、通ったところが道になります（画面を消していても記録します）。\n" +
                        "・同じところを何度も通ると、その道はだんだん濃くなります。\n" +
                        "・左上のカードを押すと、地図を切りかえられます（いつもの地図、旅行、通勤など）。地図ごとにペンの色を選べ、記録はそのとき選んでいる地図に入ります。\n" +
                        "・「道をつくる」の左の丸でペンを持ちかえると、1 枚の地図の中でも色を使い分けられます（記録の途中でも）。同じ道を違う色で通ったときは、最後に通った色になります。日記の日のカードのパレットから、その日の道の色をあとから塗りかえることもできます。\n" +
                        "・地図を長押しすると、そこに目印を書きこめます。目印をタップすると名前の変更・削除ができます。\n" +
                        "・2本指で拡大・縮小、2本指をひねると回転、ダブルタップで拡大。回したときは右上の矢印で北が上に戻ります。\n" +
                        "・右上の本のボタンで日記を開くと、日ごとに歩いた道を見返せます。その日のカードの下を押すと、一言メモを残せます。\n" +
                        "・記録は端末の中だけに保存されます。メニューの「すべての地図をGPXで書き出す」で控えを取り、「GPXから読みこむ」で戻せます（地図の名前とペンの色も戻ります。機種変更や入れ直しのときに）。\n\n" +
                        "バージョン $versionName"
                )
            },
            confirmButton = { TextButton(onClick = { showAbout = false }) { Text("とじる") } },
        )
    }
}

/** 書き出すファイルの名前。ファイル名に使えない文字は _ にする。null ならすべての地図。 */
internal fun gpxFileName(mapName: String?): String {
    val name = mapName?.replace(Regex("""[\\/:*?"<>|\s]+"""), "_")?.trim('_')?.ifEmpty { null }
    return if (name == null) "whitemap-all.gpx" else "whitemap-$name.gpx"
}

@Composable
private fun StatsCard(
    mapName: String,
    penColor: Int,
    meters: Double,
    trips: Int,
    landmarks: Int,
    recording: Boolean,
    onClick: () -> Unit,
) {
    // 押すと地図の一覧が出る
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(14.dp),
        color = Color.White.copy(alpha = 0.92f),
        shadowElevation = 2.dp,
    ) {
        Column(Modifier.padding(horizontal = 14.dp, vertical = 10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                PenDot(penColor)
                Spacer(Modifier.width(6.dp))
                Text(
                    mapName,
                    style = MaterialTheme.typography.labelLarge,
                    color = MapColors.Ink,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.widthIn(max = 160.dp),
                )
                Icon(
                    Icons.Filled.ArrowDropDown, contentDescription = null,
                    tint = MapColors.InkSoft, modifier = Modifier.size(18.dp),
                )
            }
            Spacer(Modifier.height(2.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (recording) {
                    Box(Modifier.size(8.dp).background(Color(0xFFE05050), CircleShape))
                    Spacer(Modifier.width(6.dp))
                }
                Text(
                    TrackGeometry.formatDistance(meters),
                    style = MaterialTheme.typography.titleMedium,
                    color = MapColors.Ink,
                )
                Text("  の道", style = MaterialTheme.typography.bodySmall, color = MapColors.InkSoft)
            }
            Spacer(Modifier.height(2.dp))
            Text(
                "旅 $trips 回 · 目印 $landmarks",
                style = MaterialTheme.typography.bodySmall,
                color = MapColors.InkSoft,
            )
        }
    }
}

/**
 * 地図を回したときだけ出る方位。押すと北が上に戻る。
 * 回転の角度は毎フレーム変わるので、読むのはこの中だけにする（画面全体を作り直さないように）。
 */
@Composable
private fun CompassButton(camera: MapCamera, modifier: Modifier = Modifier) {
    if (camera.isNorthUp) return
    val scope = rememberCoroutineScope()
    SmallFloatingActionButton(
        onClick = { scope.launch { camera.animateNorthUp() } },
        modifier = modifier,
        containerColor = Color.White,
        contentColor = MapColors.Ink,
    ) {
        Icon(
            Icons.Filled.Navigation,
            contentDescription = "北を上にする",
            modifier = Modifier.graphicsLayer { rotationZ = camera.rotation },
        )
    }
}

@Composable
private fun ScaleBar(camera: MapCamera, modifier: Modifier = Modifier) {
    val density = LocalDensity.current
    val maxPx = with(density) { 96.dp.toPx() }
    val meters = TrackGeometry.niceDistance(maxPx / camera.scale.toDouble())
    val barDp = with(density) { (meters * camera.scale).toFloat().toDp() }
    Column(modifier, horizontalAlignment = Alignment.Start, verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(TrackGeometry.formatDistance(meters), fontSize = 11.sp, color = MapColors.InkSoft)
        Canvas(Modifier.width(barDp).height(6.dp)) {
            val stroke = 1.5.dp.toPx()
            val y = size.height
            drawLine(MapColors.InkSoft, Offset(0f, y), Offset(size.width, y), stroke)
            drawLine(MapColors.InkSoft, Offset(0f, 0f), Offset(0f, y), stroke)
            drawLine(MapColors.InkSoft, Offset(size.width, 0f), Offset(size.width, y), stroke)
        }
    }
}

@Composable
private fun LandmarkDialog(
    title: String,
    initialName: String,
    onConfirm: (String) -> Unit,
    onDismiss: () -> Unit,
    onDelete: (() -> Unit)? = null,
) {
    var name by rememberSaveable { mutableStateOf(initialName) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            OutlinedTextField(
                value = name,
                onValueChange = { name = it.take(40) },
                singleLine = true,
                placeholder = { Text("例：お気に入りのパン屋") },
            )
        },
        confirmButton = {
            TextButton(
                onClick = { onConfirm(name.ifBlank { "目印" }) },
            ) { Text("保存") }
        },
        dismissButton = {
            Row {
                if (onDelete != null) TextButton(onClick = onDelete) { Text("削除", color = Color(0xFFC04040)) }
                TextButton(onClick = onDismiss) { Text("やめる") }
            }
        },
    )
}
