package app.olus.ytmusic.autolauncher.data.remote.jellyfin

import android.content.Context
import android.content.SharedPreferences
import android.os.Build
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey
import app.olus.ytmusic.autolauncher.core.logging.AppLogger
import app.olus.ytmusic.autolauncher.domain.model.DomainTrack
import app.olus.ytmusic.autolauncher.domain.model.RemoteCollectionSummary
import app.olus.ytmusic.autolauncher.domain.model.RemoteCollectionType
import app.olus.ytmusic.autolauncher.domain.model.TrackSource
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.io.IOException
import java.net.URLEncoder
import javax.inject.Inject
import javax.inject.Singleton

data class JellyfinStreamSpec(
    val url: String,
    val headers: Map<String, String>
)

@Singleton
class JellyfinClient @Inject constructor(
    @ApplicationContext private val context: Context,
    private val okHttpClient: OkHttpClient
) {
    private val deviceId = "AutoBeats-${Build.MODEL.replace(Regex("[^A-Za-z0-9_-]"), "_")}"

    private val prefs: SharedPreferences by lazy {
        try {
            val masterKey = MasterKey.Builder(context)
                .setKeyScheme(MasterKey.KeyScheme.AES256_GCM)
                .build()
            EncryptedSharedPreferences.create(
                context,
                PREFS_NAME,
                masterKey,
                EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
                EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM
            )
        } catch (e: Exception) {
            AppLogger.w(TAG, "EncryptedSharedPreferences fallback for Jellyfin", e)
            context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        }
    }

    var serverUrl: String
        get() = prefs.getString(KEY_SERVER_URL, "").orEmpty()
        private set(value) = prefs.edit().putString(KEY_SERVER_URL, value.trimEnd('/')).apply()

    var accessToken: String
        get() = prefs.getString(KEY_ACCESS_TOKEN, "").orEmpty()
        private set(value) = prefs.edit().putString(KEY_ACCESS_TOKEN, value).apply()

    var userId: String
        get() = prefs.getString(KEY_USER_ID, "").orEmpty()
        private set(value) = prefs.edit().putString(KEY_USER_ID, value).apply()

    var username: String
        get() = prefs.getString(KEY_USERNAME, "").orEmpty()
        private set(value) = prefs.edit().putString(KEY_USERNAME, value).apply()

    private val _isConfiguredFlow = MutableStateFlow(computeIsConfigured())
    val isConfiguredFlow: StateFlow<Boolean> = _isConfiguredFlow.asStateFlow()

    val isConfigured: Boolean
        get() = computeIsConfigured()

    private fun computeIsConfigured(): Boolean =
        serverUrl.isNotBlank() && accessToken.isNotBlank() && userId.isNotBlank()

    suspend fun authenticate(server: String, user: String, password: String): Result<Unit> =
        withContext(Dispatchers.IO) {
            try {
                val base = server.trim().trimEnd('/')
                val payload = JSONObject()
                    .put("Username", user.trim())
                    .put("Pw", password)
                val req = Request.Builder()
                    .url("$base/Users/AuthenticateByName")
                    .post(payload.toString().toRequestBody(JSON_MEDIA_TYPE))
                    .header("Content-Type", "application/json")
                    .header("X-Emby-Authorization", buildAuthHeader(null))
                    .build()

                okHttpClient.newCall(req).execute().use { response ->
                    val body = response.body?.string().orEmpty()
                    if (!response.isSuccessful) {
                        return@withContext Result.failure(IOException("Login fehlgeschlagen (HTTP ${response.code})"))
                    }
                    val json = JSONObject(body)
                    val token = json.optString("AccessToken")
                    val uid = json.optJSONObject("User")?.optString("Id").orEmpty()
                    if (token.isBlank() || uid.isBlank()) {
                        return@withContext Result.failure(IOException("Ungültige Jellyfin-Antwort"))
                    }
                    serverUrl = base
                    accessToken = token
                    userId = uid
                    username = user.trim()
                    _isConfiguredFlow.value = true
                    AppLogger.i(TAG, "Authenticated to Jellyfin as ${user.trim()}")
                    Result.success(Unit)
                }
            } catch (e: Exception) {
                AppLogger.e(TAG, "Jellyfin login failed", e)
                Result.failure(e)
            }
        }

    suspend fun testConnection(): Boolean = withContext(Dispatchers.IO) {
        if (!isConfigured) return@withContext false
        runCatching {
            val req = Request.Builder()
                .url("$serverUrl/Users/$userId")
                .header("X-Emby-Authorization", buildAuthHeader(accessToken))
                .get()
                .build()
            okHttpClient.newCall(req).execute().use { it.isSuccessful }
        }.getOrDefault(false)
    }

    fun disconnect() {
        prefs.edit()
            .remove(KEY_ACCESS_TOKEN)
            .remove(KEY_USER_ID)
            .remove(KEY_USERNAME)
            .apply()
        _isConfiguredFlow.value = false
    }

    suspend fun getAlbumsAndPlaylists(): List<RemoteCollectionSummary> = withContext(Dispatchers.IO) {
        if (!isConfigured) return@withContext emptyList()
        val result = mutableListOf<RemoteCollectionSummary>()
        val playlists = fetchItemsJson(
            "$serverUrl/Users/$userId/Items?IncludeItemTypes=Playlist&Recursive=true&SortBy=SortName&SortOrder=Ascending&Limit=200"
        )
        playlists.forEach { item ->
            val id = item.optString("Id")
            val name = item.optString("Name")
            if (id.isNotBlank() && name.isNotBlank()) {
                result.add(
                    RemoteCollectionSummary(
                        browseId = id,
                        rawId = id,
                        type = RemoteCollectionType.PLAYLIST,
                        title = name,
                        subtitle = "Jellyfin Playlist",
                        thumbnailUrl = getArtworkUrl(id),
                        source = TrackSource.JELLYFIN
                    )
                )
            }
        }
        val albums = fetchItemsJson(
            "$serverUrl/Users/$userId/Items?IncludeItemTypes=MusicAlbum&Recursive=true&SortBy=SortName&SortOrder=Ascending&Limit=200"
        )
        albums.forEach { item ->
            val id = item.optString("Id")
            val name = item.optString("Name")
            val artist = item.optString("AlbumArtist")
                .ifBlank { item.optJSONArray("Artists")?.optString(0).orEmpty() }
            if (id.isNotBlank() && name.isNotBlank()) {
                result.add(
                    RemoteCollectionSummary(
                        browseId = id,
                        rawId = id,
                        type = RemoteCollectionType.ALBUM,
                        title = name,
                        subtitle = artist.ifBlank { "Jellyfin Album" },
                        thumbnailUrl = getArtworkUrl(id),
                        source = TrackSource.JELLYFIN
                    )
                )
            }
        }
        result
    }

    suspend fun getItemTracks(itemId: String): List<DomainTrack> = withContext(Dispatchers.IO) {
        if (!isConfigured) return@withContext emptyList()
        val url = "$serverUrl/Users/$userId/Items?ParentId=$itemId&Fields=AlbumArtist,Artists,Album,RunTimeTicks&SortBy=ParentIndexNumber,IndexNumber,SortName&SortOrder=Ascending"
        fetchItemsJson(url).mapNotNull { mapToDomainTrack(it) }
    }

    suspend fun searchTracks(query: String, limit: Int = 20): List<DomainTrack> = withContext(Dispatchers.IO) {
        if (!isConfigured || query.isBlank()) return@withContext emptyList()
        val encoded = URLEncoder.encode(query.trim(), "UTF-8")
        val url = "$serverUrl/Users/$userId/Items?SearchTerm=$encoded&IncludeItemTypes=Audio&Recursive=true&Fields=AlbumArtist,Artists,Album,RunTimeTicks&Limit=$limit"
        fetchItemsJson(url).mapNotNull { mapToDomainTrack(it) }
    }

    fun getStreamSpec(itemId: String): JellyfinStreamSpec {
        val url = "$serverUrl/Audio/$itemId/universal" +
            "?UserId=$userId&DeviceId=$deviceId&MaxStreamingBitrate=320000" +
            "&Container=opus,mp3,aac,flac,ogg&TranscodingContainer=aac&AudioCodec=aac" +
            "&api_key=$accessToken"
        return JellyfinStreamSpec(url = url, headers = getAuthHeaders())
    }

    fun getArtworkUrl(itemId: String): String? {
        if (!isConfigured) return null
        return "$serverUrl/Items/$itemId/Images/Primary?maxWidth=600&quality=90&api_key=$accessToken"
    }

    fun getAuthHeaders(): Map<String, String> =
        if (accessToken.isNotBlank()) mapOf("X-Emby-Authorization" to buildAuthHeader(accessToken)) else emptyMap()

    private fun fetchItemsJson(url: String): List<JSONObject> {
        val req = Request.Builder()
            .url(url)
            .header("X-Emby-Authorization", buildAuthHeader(accessToken))
            .get()
            .build()
        return runCatching {
            okHttpClient.newCall(req).execute().use { response ->
                if (!response.isSuccessful) {
                    AppLogger.w(TAG, "Jellyfin request failed HTTP ${response.code}: $url")
                    return emptyList()
                }
                val body = response.body?.string().orEmpty()
                val arr = JSONObject(body).optJSONArray("Items") ?: return emptyList()
                (0 until arr.length()).mapNotNull { arr.optJSONObject(it) }
            }
        }.onFailure {
            AppLogger.e(TAG, "Jellyfin fetchItems error", it)
        }.getOrDefault(emptyList())
    }

    private fun mapToDomainTrack(item: JSONObject): DomainTrack? {
        val id = item.optString("Id").takeIf { it.isNotBlank() } ?: return null
        val name = item.optString("Name").takeIf { it.isNotBlank() } ?: return null
        val artist = item.optJSONArray("Artists")?.optString(0)
            ?.takeIf { it.isNotBlank() }
            ?: item.optString("AlbumArtist").ifBlank { "Jellyfin" }
        val album = item.optString("Album").takeIf { it.isNotBlank() }
        val durationMs = item.optLong("RunTimeTicks", 0L) / 10_000L
        return DomainTrack.jellyfin(
            itemId = id,
            title = name,
            artist = artist,
            album = album,
            durationMs = durationMs.coerceAtLeast(0L),
            thumbnailUrl = getArtworkUrl(id)
        )
    }

    private fun buildAuthHeader(token: String?): String = buildString {
        append("MediaBrowser Client=\"AutoBeats\"")
        append(", Device=\"Android\"")
        append(", DeviceId=\"$deviceId\"")
        append(", Version=\"3.0.0\"")
        if (!token.isNullOrBlank()) {
            append(", Token=\"$token\"")
        }
    }

    companion object {
        private const val TAG = "JellyfinClient"
        private const val PREFS_NAME = "autobeats_jellyfin_prefs"
        private const val KEY_SERVER_URL = "server_url"
        private const val KEY_ACCESS_TOKEN = "access_token"
        private const val KEY_USER_ID = "user_id"
        private const val KEY_USERNAME = "username"
        private val JSON_MEDIA_TYPE = "application/json; charset=utf-8".toMediaType()
    }
}
