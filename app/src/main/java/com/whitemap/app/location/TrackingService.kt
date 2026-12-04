package com.whitemap.app.location

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.location.Location
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import com.whitemap.app.MainActivity
import com.whitemap.app.R
import com.whitemap.app.WhiteMapApp
import com.whitemap.app.data.PointEntity
import com.whitemap.app.data.TrackEntity
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * 画面を消していても、通った道を記録し続けるフォアグラウンドサービス。
 */
class TrackingService : Service() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val writeLock = Mutex()
    private var stopUpdates: (() -> Unit)? = null
    @Volatile private var trackId: Long? = null
    /** いま記録している旅の地図。 */
    @Volatile private var trackMapId: Long? = null
    private var recordJob: Job? = null
    private val filter = LocationFilter()

    private val dao by lazy { (application as WhiteMapApp).database.mapDao() }
    private val prefs by lazy { (application as WhiteMapApp).prefs }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            stopTracking()
            return START_NOT_STICKY
        }
        if (_isRecording.value) return START_STICKY
        if (!hasLocationPermission()) {
            stopSelf()
            return START_NOT_STICKY
        }
        try {
            startInForeground()
        } catch (e: Exception) {
            // 位置情報の権限がない、バックグラウンドから起動できない等
            stopSelf()
            return START_NOT_STICKY
        }
        startTracking()
        return START_STICKY
    }

    private fun startInForeground() {
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        nm.createNotificationChannel(
            NotificationChannel(
                CHANNEL_ID,
                getString(R.string.notification_channel_name),
                NotificationManager.IMPORTANCE_LOW,
            )
        )
        val openApp = PendingIntent.getActivity(
            this, 0,
            Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_IMMUTABLE,
        )
        val stop = PendingIntent.getService(
            this, 1,
            Intent(this, TrackingService::class.java).setAction(ACTION_STOP),
            PendingIntent.FLAG_IMMUTABLE,
        )
        val notification = NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(getString(R.string.notification_title))
            .setContentText(getString(R.string.notification_text))
            .setContentIntent(openApp)
            .addAction(0, getString(R.string.notification_stop), stop)
            .setOngoing(true)
            .setSilent(true)
            .build()
        val type = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION
        } else 0
        ServiceCompat.startForeground(this, NOTIFICATION_ID, notification, type)
    }

    private fun startTracking() {
        _isRecording.value = true
        filter.reset()
        recordJob = scope.launch {
            // 選んでいる地図に旅を作る。記録の途中で地図を変えたら、そこで旅を区切って新しい地図に続ける
            var started = false
            prefs.selectedMapId.collect { mapId ->
                writeLock.withLock {
                    if (!_isRecording.value) return@withLock
                    val now = System.currentTimeMillis()
                    trackId?.let { dao.finishTrack(it, now) }
                    trackId = dao.insertTrack(TrackEntity(startTime = now, mapId = mapId))
                    trackMapId = mapId
                }
                if (!started) {
                    started = true
                    launch(Dispatchers.Main) {
                        if (!_isRecording.value) return@launch
                        stopUpdates = requestLocationUpdates(
                            intervalMillis = 2_000,
                            minDistanceMeters = 3f,
                            onLocation = ::onLocation,
                        )
                    }
                }
            }
        }
    }

    private fun onLocation(location: Location) {
        CurrentLocation.update(location)
        val id = trackId ?: return
        val fix = LocationFilter.Fix(
            lat = location.latitude,
            lon = location.longitude,
            time = location.time,
            accuracy = if (location.hasAccuracy()) location.accuracy else null,
            speed = if (location.hasSpeed()) location.speed else null,
        )
        if (!filter.accept(fix)) return
        val point = PointEntity(
            trackId = id,
            lat = location.latitude,
            lon = location.longitude,
            time = location.time,
            accuracy = location.accuracy,
            // そのとき持っているペンの色（持ち替えても旅は区切らない。区切ると道が途切れてしまうため）
            color = trackMapId?.let { prefs.penFor(it) },
        )
        scope.launch { writeLock.withLock { dao.insertPoint(point) } }
    }

    private fun stopTracking() {
        stopUpdates?.invoke()
        stopUpdates = null
        _isRecording.value = false
        recordJob?.cancel()
        recordJob = null
        scope.launch {
            writeLock.withLock {
                val id = trackId
                trackId = null
                if (id != null) dao.finishTrack(id, System.currentTimeMillis())
            }
        }
        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    override fun onDestroy() {
        stopUpdates?.invoke()
        _isRecording.value = false
        recordJob?.cancel()
        trackId?.let { id ->
            runBlocking(Dispatchers.IO) { runCatching { dao.finishTrack(id, System.currentTimeMillis()) } }
        }
        scope.cancel()
        super.onDestroy()
    }

    companion object {
        private const val CHANNEL_ID = "tracking"
        private const val NOTIFICATION_ID = 1
        private const val ACTION_STOP = "com.whitemap.app.STOP"

        private val _isRecording = MutableStateFlow(false)
        val isRecording: StateFlow<Boolean> = _isRecording.asStateFlow()

        fun start(context: Context) {
            ContextCompat.startForegroundService(context, Intent(context, TrackingService::class.java))
        }

        fun stop(context: Context) {
            context.startService(Intent(context, TrackingService::class.java).setAction(ACTION_STOP))
        }
    }
}
