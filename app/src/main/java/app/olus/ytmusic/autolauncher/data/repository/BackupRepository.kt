package app.olus.ytmusic.autolauncher.data.repository

import app.olus.ytmusic.autolauncher.data.local.dao.LibraryDao
import app.olus.ytmusic.autolauncher.data.local.entity.PlaylistEntity
import app.olus.ytmusic.autolauncher.data.local.entity.PlaylistTrackEntity
import app.olus.ytmusic.autolauncher.data.local.entity.TrackEntity
import app.olus.ytmusic.autolauncher.data.preferences.AppSettings
import app.olus.ytmusic.autolauncher.data.remote.innertube.InnerTubeClient
import app.olus.ytmusic.autolauncher.domain.model.PlaylistSourceType
import app.olus.ytmusic.autolauncher.domain.model.TrackSource
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import javax.inject.Inject
import javax.inject.Singleton

data class BackupPayload(
    val schemaVersion: Int,
    val createdAt: Long,
    val playlists: List<PlaylistEntity>,
    val tracks: List<TrackEntity>,
    val playlistTracks: List<PlaylistTrackEntity>,
    val settings: BackupSettingsData? = null
)

data class BackupSettingsData(
    val quickSavePlaylistId: Long = -1L,
    val aaAutoResume: Boolean = false,
    val aaGridPlaylists: Boolean = true,
    val autoRadioEnabled: Boolean = true,
    val audioCacheSizeMb: Long = 1024L,
    val jellyfinEnabled: Boolean = false
)

object BackupSerializer {

    fun encodeV3(payload: BackupPayload): String {
        val root = JSONObject()
        root.put("schemaVersion", 3)
        root.put("appId", "app.olus.ytmusic.autolauncher")
        root.put("createdAt", payload.createdAt)

        val playlistsArr = JSONArray()
        payload.playlists.forEach { p ->
            playlistsArr.put(
                JSONObject().apply {
                    put("id", p.id)
                    put("title", p.title)
                    put("description", p.description)
                    put("customCoverUrl", p.customCoverUrl ?: JSONObject.NULL)
                    put("coverVersion", p.coverVersion)
                    put("sourceType", p.sourceType)
                    put("remotePlaylistId", p.remotePlaylistId ?: JSONObject.NULL)
                    put("remoteUrl", p.remoteUrl ?: JSONObject.NULL)
                    put("isSystemFavorites", p.isSystemFavorites)
                    put("isOfflinePinned", p.isOfflinePinned)
                    put("sortOrder", p.sortOrder)
                    put("createdAt", p.createdAt)
                    put("updatedAt", p.updatedAt)
                }
            )
        }
        root.put("playlists", playlistsArr)

        val tracksArr = JSONArray()
        payload.tracks.forEach { t ->
            tracksArr.put(
                JSONObject().apply {
                    put("trackId", t.trackId)
                    put("source", t.source)
                    put("sourceItemId", t.sourceItemId)
                    put("title", t.title)
                    put("artist", t.artist)
                    put("album", t.album ?: JSONObject.NULL)
                    put("durationMs", t.durationMs)
                    put("thumbnailUrl", t.thumbnailUrl ?: JSONObject.NULL)
                }
            )
        }
        root.put("catalogTracks", tracksArr)

        val refsArr = JSONArray()
        payload.playlistTracks.forEach { ref ->
            refsArr.put(
                JSONObject().apply {
                    put("playlistId", ref.playlistId)
                    put("trackId", ref.trackId)
                    put("position", ref.position)
                    put("addedAt", ref.addedAt)
                }
            )
        }
        root.put("playlistTracks", refsArr)

        payload.settings?.let { s ->
            root.put(
                "settings",
                JSONObject().apply {
                    put("quickSavePlaylistId", s.quickSavePlaylistId)
                    put("aaAutoResume", s.aaAutoResume)
                    put("aaGridPlaylists", s.aaGridPlaylists)
                    put("autoRadioEnabled", s.autoRadioEnabled)
                    put("audioCacheSizeMb", s.audioCacheSizeMb)
                    put("jellyfinEnabled", s.jellyfinEnabled)
                }
            )
        }

        return root.toString(2)
    }

    /**
     * Parses both v3 backups AND legacy v1/v2 AA-YT-Playlists backups.
     */
    fun decode(jsonString: String): BackupPayload? = runCatching {
        val root = JSONObject(jsonString)
        val schemaVersion = root.optInt("schemaVersion", 0)
        if (schemaVersion >= 3 || root.has("catalogTracks")) {
            decodeV3(root)
        } else {
            decodeLegacyV2(root)
        }
    }.getOrNull()

    private fun decodeV3(root: JSONObject): BackupPayload {
        val playlistsArr = root.optJSONArray("playlists") ?: JSONArray()
        val playlists = (0 until playlistsArr.length()).map { i ->
            val o = playlistsArr.getJSONObject(i)
            PlaylistEntity(
                id = o.optLong("id", 0L),
                title = o.optString("title", "Playlist"),
                description = o.optString("description", ""),
                customCoverUrl = o.optNullableString("customCoverUrl"),
                coverVersion = o.optInt("coverVersion", 1),
                sourceType = o.optString("sourceType", PlaylistSourceType.LOCAL.value),
                remotePlaylistId = o.optNullableString("remotePlaylistId"),
                remoteUrl = o.optNullableString("remoteUrl"),
                isSystemFavorites = o.optBoolean("isSystemFavorites", false),
                isOfflinePinned = o.optBoolean("isOfflinePinned", false),
                sortOrder = o.optInt("sortOrder", i),
                createdAt = o.optLong("createdAt", System.currentTimeMillis()),
                updatedAt = o.optLong("updatedAt", System.currentTimeMillis())
            )
        }

        val tracksArr = root.optJSONArray("catalogTracks") ?: JSONArray()
        val tracks = (0 until tracksArr.length()).map { i ->
            val o = tracksArr.getJSONObject(i)
            TrackEntity(
                trackId = o.getString("trackId"),
                source = o.optString("source", TrackSource.YOUTUBE.value),
                sourceItemId = o.optString("sourceItemId", ""),
                title = o.optString("title", ""),
                artist = o.optString("artist", ""),
                album = o.optNullableString("album"),
                durationMs = o.optLong("durationMs", 0L),
                thumbnailUrl = o.optNullableString("thumbnailUrl")
            )
        }

        val refsArr = root.optJSONArray("playlistTracks") ?: JSONArray()
        val refs = (0 until refsArr.length()).map { i ->
            val o = refsArr.getJSONObject(i)
            PlaylistTrackEntity(
                entryId = 0L,
                playlistId = o.getLong("playlistId"),
                trackId = o.getString("trackId"),
                position = o.optInt("position", i),
                addedAt = o.optLong("addedAt", System.currentTimeMillis())
            )
        }

        val s = root.optJSONObject("settings")
        val settings = s?.let {
            BackupSettingsData(
                quickSavePlaylistId = it.optLong("quickSavePlaylistId", -1L),
                aaAutoResume = it.optBoolean("aaAutoResume", false),
                aaGridPlaylists = it.optBoolean("aaGridPlaylists", true),
                autoRadioEnabled = it.optBoolean("autoRadioEnabled", true),
                audioCacheSizeMb = it.optLong("audioCacheSizeMb", 1024L),
                jellyfinEnabled = it.optBoolean("jellyfinEnabled", false)
            )
        }

        return BackupPayload(
            schemaVersion = 3,
            createdAt = root.optLong("createdAt", System.currentTimeMillis()),
            playlists = playlists,
            tracks = tracks,
            playlistTracks = refs,
            settings = settings
        )
    }

    private fun decodeLegacyV2(root: JSONObject): BackupPayload {
        val playlistsArr = root.optJSONArray("playlists") ?: JSONArray()
        val playlistSourceMap = mutableMapOf<Long, String>()
        val playlists = (0 until playlistsArr.length()).map { i ->
            val o = playlistsArr.getJSONObject(i)
            val id = o.optLong("id", (i + 1).toLong())
            val source = o.optString("source", "YOUTUBE").uppercase()
            playlistSourceMap[id] = source
            val url = o.optNullableString("url")
            val externalId = o.optNullableString("externalId")
                ?: url?.let { InnerTubeClient.extractBrowseId(it)?.removePrefix("VL") }
            PlaylistEntity(
                id = id,
                title = o.optString("title", "Playlist"),
                description = o.optNullableString("duration").orEmpty(),
                customCoverUrl = o.optNullableString("imageUrl"),
                coverVersion = 1,
                sourceType = if (source == "JELLYFIN") PlaylistSourceType.JELLYFIN.value else PlaylistSourceType.YOUTUBE.value,
                remotePlaylistId = externalId,
                remoteUrl = url,
                isSystemFavorites = false,
                isOfflinePinned = false,
                sortOrder = o.optInt("position", i)
            )
        }

        val tracksArr = root.optJSONArray("tracks") ?: JSONArray()
        val trackMap = linkedMapOf<String, TrackEntity>()
        val refs = mutableListOf<PlaylistTrackEntity>()
        for (i in 0 until tracksArr.length()) {
            val o = tracksArr.getJSONObject(i)
            val pid = o.optLong("playlistId", 0L)
            val rawId = o.optString("videoId").takeIf { it.isNotBlank() } ?: continue
            val isJf = playlistSourceMap[pid] == "JELLYFIN"
            val trackId = if (isJf) "jf_$rawId" else "yt_$rawId"
            trackMap.putIfAbsent(
                trackId,
                TrackEntity(
                    trackId = trackId,
                    source = if (isJf) TrackSource.JELLYFIN.value else TrackSource.YOUTUBE.value,
                    sourceItemId = rawId,
                    title = o.optString("title", "Unbekannt"),
                    artist = o.optString("author", if (isJf) "Jellyfin" else "YouTube Music"),
                    album = null,
                    durationMs = 0L,
                    thumbnailUrl = if (isJf) null else InnerTubeClient.upgradeThumbnail(null, rawId)
                )
            )
            refs.add(
                PlaylistTrackEntity(
                    entryId = 0L,
                    playlistId = pid,
                    trackId = trackId,
                    position = o.optInt("position", i)
                )
            )
        }

        val cacheLimitMb = root.optJSONObject("settings")?.optLong("audio_cache_limit_mb", 1024L) ?: 1024L

        return BackupPayload(
            schemaVersion = 2,
            createdAt = root.optLong("timestamp", System.currentTimeMillis()),
            playlists = playlists,
            tracks = trackMap.values.toList(),
            playlistTracks = refs,
            settings = BackupSettingsData(
                audioCacheSizeMb = cacheLimitMb.coerceAtLeast(250L),
                jellyfinEnabled = playlists.any { it.sourceType == "JELLYFIN" }
            )
        )
    }

    private fun JSONObject.optNullableString(key: String): String? {
        if (isNull(key)) return null
        val value = optString(key, "")
        return value.takeIf { it.isNotBlank() && it != "null" }
    }
}

@Singleton
class BackupRepository @Inject constructor(
    private val libraryDao: LibraryDao,
    private val appSettings: AppSettings
) {
    suspend fun exportJson(): String = withContext(Dispatchers.IO) {
        val payload = BackupPayload(
            schemaVersion = 3,
            createdAt = System.currentTimeMillis(),
            playlists = libraryDao.getAllPlaylistsOnce(),
            tracks = libraryDao.getAllTracksOnce(),
            playlistTracks = libraryDao.getAllPlaylistTrackEntitiesOnce(),
            settings = BackupSettingsData(
                quickSavePlaylistId = appSettings.quickSavePlaylistId.value,
                aaAutoResume = appSettings.aaAutoResumeOnConnect.value,
                aaGridPlaylists = appSettings.aaGridPlaylists.value,
                autoRadioEnabled = appSettings.autoRadioEnabled.value,
                audioCacheSizeMb = appSettings.audioCacheSizeMb.value,
                jellyfinEnabled = appSettings.jellyfinEnabled.value
            )
        )
        BackupSerializer.encodeV3(payload)
    }

    suspend fun importJson(jsonString: String): Result<Int> = withContext(Dispatchers.IO) {
        runCatching {
            val payload = BackupSerializer.decode(jsonString)
                ?: throw IllegalArgumentException("Ungültiges Backup-Format")

            libraryDao.deleteAllPlaylists()
            libraryDao.upsertTracks(payload.tracks)

            val idMap = mutableMapOf<Long, Long>()
            payload.playlists.forEach { playlist ->
                val insertedId = libraryDao.insertPlaylist(playlist.copy(id = 0L))
                idMap[playlist.id] = insertedId
            }

            val mappedRefs = payload.playlistTracks.mapNotNull { ref ->
                val newPid = idMap[ref.playlistId] ?: return@mapNotNull null
                ref.copy(entryId = 0L, playlistId = newPid)
            }
            if (mappedRefs.isNotEmpty()) {
                libraryDao.insertPlaylistTracks(mappedRefs)
            }

            payload.settings?.let { s ->
                val mappedQuickSave = idMap[s.quickSavePlaylistId] ?: -1L
                if (mappedQuickSave > 0L) appSettings.setQuickSavePlaylistId(mappedQuickSave)
                appSettings.setAaAutoResumeOnConnect(s.aaAutoResume)
                appSettings.setAaGridPlaylists(s.aaGridPlaylists)
                appSettings.setAutoRadioEnabled(s.autoRadioEnabled)
                appSettings.setAudioCacheSizeMb(s.audioCacheSizeMb)
                appSettings.setJellyfinEnabled(s.jellyfinEnabled)
            }

            payload.playlists.size
        }
    }
}
