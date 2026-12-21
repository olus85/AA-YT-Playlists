package app.olus.ytmusic.autolauncher.data.preferences

import android.content.Context
import android.content.SharedPreferences
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONObject
import javax.inject.Inject
import javax.inject.Singleton

data class QueueSnapshot(
    val trackIds: List<String>,
    val currentIndex: Int,
    val positionMs: Long,
    val shuffleEnabled: Boolean
)

@Singleton
class AppSettings @Inject constructor(
    @ApplicationContext context: Context
) {
    private val prefs: SharedPreferences =
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    private val _quickSavePlaylistId = MutableStateFlow(prefs.getLong(KEY_QUICKSAVE_PLAYLIST_ID, -1L))
    val quickSavePlaylistId: StateFlow<Long> = _quickSavePlaylistId.asStateFlow()

    private val _aaAutoResumeOnConnect = MutableStateFlow(prefs.getBoolean(KEY_AA_AUTO_RESUME, false))
    val aaAutoResumeOnConnect: StateFlow<Boolean> = _aaAutoResumeOnConnect.asStateFlow()

    private val _aaGridPlaylists = MutableStateFlow(prefs.getBoolean(KEY_AA_GRID_PLAYLISTS, true))
    val aaGridPlaylists: StateFlow<Boolean> = _aaGridPlaylists.asStateFlow()

    private val _autoRadioEnabled = MutableStateFlow(prefs.getBoolean(KEY_AUTO_RADIO, true))
    val autoRadioEnabled: StateFlow<Boolean> = _autoRadioEnabled.asStateFlow()

    private val _audioCacheSizeMb = MutableStateFlow(prefs.getLong(KEY_CACHE_SIZE_MB, 1024L))
    val audioCacheSizeMb: StateFlow<Long> = _audioCacheSizeMb.asStateFlow()

    private val _jellyfinEnabled = MutableStateFlow(prefs.getBoolean(KEY_JELLYFIN_ENABLED, false))
    val jellyfinEnabled: StateFlow<Boolean> = _jellyfinEnabled.asStateFlow()

    private val _libraryGridMode = MutableStateFlow(prefs.getBoolean(KEY_LIBRARY_GRID_MODE, true))
    val libraryGridMode: StateFlow<Boolean> = _libraryGridMode.asStateFlow()

    private val _lastUsedPlaylistId = MutableStateFlow(prefs.getLong(KEY_LAST_USED_PLAYLIST_ID, -1L))
    val lastUsedPlaylistId: StateFlow<Long> = _lastUsedPlaylistId.asStateFlow()

    fun setQuickSavePlaylistId(id: Long) {
        prefs.edit().putLong(KEY_QUICKSAVE_PLAYLIST_ID, id).apply()
        _quickSavePlaylistId.value = id
    }

    fun setAaAutoResumeOnConnect(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_AA_AUTO_RESUME, enabled).apply()
        _aaAutoResumeOnConnect.value = enabled
    }

    fun setAaGridPlaylists(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_AA_GRID_PLAYLISTS, enabled).apply()
        _aaGridPlaylists.value = enabled
    }

    fun setAutoRadioEnabled(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_AUTO_RADIO, enabled).apply()
        _autoRadioEnabled.value = enabled
    }

    fun setAudioCacheSizeMb(sizeMb: Long) {
        prefs.edit().putLong(KEY_CACHE_SIZE_MB, sizeMb).apply()
        _audioCacheSizeMb.value = sizeMb
    }

    fun setJellyfinEnabled(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_JELLYFIN_ENABLED, enabled).apply()
        _jellyfinEnabled.value = enabled
    }

    fun setLibraryGridMode(grid: Boolean) {
        prefs.edit().putBoolean(KEY_LIBRARY_GRID_MODE, grid).apply()
        _libraryGridMode.value = grid
    }

    fun setLastUsedPlaylistId(id: Long) {
        prefs.edit().putLong(KEY_LAST_USED_PLAYLIST_ID, id).apply()
        _lastUsedPlaylistId.value = id
    }

    fun saveQueueSnapshot(snapshot: QueueSnapshot) {
        val json = JSONObject().apply {
            put("trackIds", JSONArray(snapshot.trackIds.take(150)))
            put("currentIndex", snapshot.currentIndex)
            put("positionMs", snapshot.positionMs)
            put("shuffleEnabled", snapshot.shuffleEnabled)
        }
        prefs.edit().putString(KEY_QUEUE_SNAPSHOT, json.toString()).apply()
    }

    fun loadQueueSnapshot(): QueueSnapshot? {
        val raw = prefs.getString(KEY_QUEUE_SNAPSHOT, null) ?: return null
        return try {
            val json = JSONObject(raw)
            val arr = json.optJSONArray("trackIds") ?: return null
            val ids = (0 until arr.length()).mapNotNull { arr.optString(it).takeIf { s -> s.isNotBlank() } }
            if (ids.isEmpty()) return null
            QueueSnapshot(
                trackIds = ids,
                currentIndex = json.optInt("currentIndex", 0).coerceIn(0, ids.lastIndex),
                positionMs = json.optLong("positionMs", 0L).coerceAtLeast(0L),
                shuffleEnabled = json.optBoolean("shuffleEnabled", false)
            )
        } catch (_: Exception) {
            null
        }
    }

    companion object {
        private const val PREFS_NAME = "autobeats_settings_v3"
        private const val KEY_QUICKSAVE_PLAYLIST_ID = "quicksave_playlist_id"
        private const val KEY_AA_AUTO_RESUME = "aa_auto_resume"
        private const val KEY_AA_GRID_PLAYLISTS = "aa_grid_playlists"
        private const val KEY_AUTO_RADIO = "auto_radio_enabled"
        private const val KEY_CACHE_SIZE_MB = "audio_cache_size_mb"
        private const val KEY_JELLYFIN_ENABLED = "jellyfin_enabled"
        private const val KEY_LIBRARY_GRID_MODE = "library_grid_mode"
        private const val KEY_LAST_USED_PLAYLIST_ID = "last_used_playlist_id"
        private const val KEY_QUEUE_SNAPSHOT = "last_queue_snapshot"
    }
}
