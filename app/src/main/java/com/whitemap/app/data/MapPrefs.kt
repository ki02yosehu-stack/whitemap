package com.whitemap.app.data

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * 地図の原点（ローカル座標系の基準点）とカメラ位置を保存する。
 * 原点は最初に位置を取得した場所で固定し、以後変えない（すべての地図で共通）。
 * 選んでいる地図も覚えておき、次に開いたときもその地図にする。
 */
class MapPrefs(context: Context) {
    private val prefs = context.getSharedPreferences("whitemap", Context.MODE_PRIVATE)

    fun origin(): Pair<Double, Double>? {
        if (!prefs.contains(KEY_ORIGIN_LAT)) return null
        return Double.fromBits(prefs.getLong(KEY_ORIGIN_LAT, 0)) to
            Double.fromBits(prefs.getLong(KEY_ORIGIN_LON, 0))
    }

    fun setOrigin(lat: Double, lon: Double) {
        prefs.edit()
            .putLong(KEY_ORIGIN_LAT, lat.toRawBits())
            .putLong(KEY_ORIGIN_LON, lon.toRawBits())
            .apply()
    }

    private val _selectedMapId = MutableStateFlow(prefs.getLong(KEY_MAP_ID, DEFAULT_MAP_ID))

    /** いま選んでいる地図。記録もこの地図に入る（記録中に変えると、そこから先は新しい地図に入る）。 */
    val selectedMapId: StateFlow<Long> = _selectedMapId.asStateFlow()

    fun setSelectedMapId(id: Long) {
        prefs.edit().putLong(KEY_MAP_ID, id).apply()
        _selectedMapId.value = id
    }

    private val _pens = MutableStateFlow(
        prefs.all.mapNotNull { (key, value) ->
            val id = key.removePrefix(KEY_PEN_PREFIX).takeIf { key.startsWith(KEY_PEN_PREFIX) }?.toLongOrNull()
            if (id != null && value is Int) id to value else null
        }.toMap()
    )

    /**
     * 地図ごとに、いま持っているペンの色（ARGB）。地図の id がなければ、その地図のペンの色を使う。
     * 記録中に持ち替えると、そこから先の道がその色になる。
     */
    val pens: StateFlow<Map<Long, Int>> = _pens.asStateFlow()

    /** その地図で持っているペン。null なら地図のペンの色。 */
    fun penFor(mapId: Long): Int? = _pens.value[mapId]

    /** ペンを持ち替える。null で地図のペンの色に戻す。 */
    fun setPen(mapId: Long, color: Int?) {
        val key = KEY_PEN_PREFIX + mapId
        if (color == null) prefs.edit().remove(key).apply() else prefs.edit().putInt(key, color).apply()
        _pens.value = if (color == null) _pens.value - mapId else _pens.value + (mapId to color)
    }

    fun camera(): SavedCamera? {
        if (!prefs.contains(KEY_CAM_X)) return null
        return SavedCamera(
            x = Double.fromBits(prefs.getLong(KEY_CAM_X, 0)),
            y = Double.fromBits(prefs.getLong(KEY_CAM_Y, 0)),
            scale = prefs.getFloat(KEY_CAM_SCALE, 1f),
            follow = prefs.getBoolean(KEY_CAM_FOLLOW, true),
            rotation = prefs.getFloat(KEY_CAM_ROTATION, 0f),
        )
    }

    fun setCamera(camera: SavedCamera) {
        prefs.edit()
            .putLong(KEY_CAM_X, camera.x.toRawBits())
            .putLong(KEY_CAM_Y, camera.y.toRawBits())
            .putFloat(KEY_CAM_SCALE, camera.scale)
            .putBoolean(KEY_CAM_FOLLOW, camera.follow)
            .putFloat(KEY_CAM_ROTATION, camera.rotation)
            .apply()
    }

    private companion object {
        const val KEY_ORIGIN_LAT = "origin_lat"
        const val KEY_ORIGIN_LON = "origin_lon"
        const val KEY_CAM_X = "cam_x"
        const val KEY_CAM_Y = "cam_y"
        const val KEY_CAM_SCALE = "cam_scale"
        const val KEY_CAM_FOLLOW = "cam_follow"
        const val KEY_CAM_ROTATION = "cam_rotation"
        const val KEY_MAP_ID = "map_id"
        const val KEY_PEN_PREFIX = "pen_"
    }
}

data class SavedCamera(
    val x: Double,
    val y: Double,
    val scale: Float,
    val follow: Boolean,
    /** 地図の回転（度、時計回り）。0.2.0 以前の保存データにはないので 0（北が上）になる。 */
    val rotation: Float = 0f,
)
