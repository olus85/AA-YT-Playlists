package app.olus.ytmusic.autolauncher.data.remote.innertube

import app.olus.ytmusic.autolauncher.core.logging.AppLogger
import app.olus.ytmusic.autolauncher.core.util.DurationFormatter
import app.olus.ytmusic.autolauncher.core.util.SearchQueryNormalizer
import app.olus.ytmusic.autolauncher.domain.model.DomainTrack
import app.olus.ytmusic.autolauncher.domain.model.PlaylistSourceType
import app.olus.ytmusic.autolauncher.domain.model.RemoteCollectionSummary
import app.olus.ytmusic.autolauncher.domain.model.RemoteCollectionType
import app.olus.ytmusic.autolauncher.domain.model.RemotePlaylistDetail
import app.olus.ytmusic.autolauncher.domain.model.TrackSource
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.net.URI
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class InnerTubeClient @Inject constructor(
    private val okHttpClient: OkHttpClient,
    private val authProvider: YouTubeAuthHeaderProvider
) {

    suspend fun getSearchSuggestions(input: String): List<String> = withContext(Dispatchers.IO) {
        if (input.isBlank()) return@withContext emptyList()
        val json = post("music/get_search_suggestions", JSONObject().put("input", input.trim()))
        parseSearchSuggestions(json)
    }

    suspend fun searchSongs(query: String, limit: Int = 25): List<DomainTrack> = withContext(Dispatchers.IO) {
        if (query.isBlank()) return@withContext emptyList()
        val payload = JSONObject()
            .put("query", query.trim())
            .put("params", SEARCH_PARAMS_SONGS)
        val json = post("search", payload)
        parseSongSearchResults(json, limit)
    }

    suspend fun searchVideos(query: String, limit: Int = 20): List<DomainTrack> = withContext(Dispatchers.IO) {
        if (query.isBlank()) return@withContext emptyList()
        val payload = JSONObject()
            .put("query", query.trim())
            .put("params", SEARCH_PARAMS_VIDEOS)
        val json = post("search", payload)
        parseSongSearchResults(json, limit)
    }

    /**
     * Searches both official YouTube Music songs ("Titel") AND videos/uploads in parallel,
     * deduplicates by videoId, and ranks exact/all-token matches (e.g. "Kool Savas - Die Eins") first.
     */
    suspend fun searchSongsAndVideos(query: String, limit: Int = 30): List<DomainTrack> = coroutineScope {
        val trimmed = query.trim()
        if (trimmed.isBlank()) return@coroutineScope emptyList()

        val songsDef = async(Dispatchers.IO) {
            runCatching { searchSongs(trimmed, limit = 20) }
                .onFailure { AppLogger.w(TAG, "Song search failed for '$trimmed'", it) }
                .getOrDefault(emptyList())
        }
        val videosDef = async(Dispatchers.IO) {
            runCatching { searchVideos(trimmed, limit = 20) }
                .onFailure { AppLogger.w(TAG, "Video search failed for '$trimmed'", it) }
                .getOrDefault(emptyList())
        }

        val songs = songsDef.await()
        val videos = videosDef.await()
        mergeAndRankTracks(trimmed, songs, videos, limit)
    }

    suspend fun searchPlaylistsAndAlbums(
        query: String,
        filterType: RemoteCollectionType,
        limit: Int = 20
    ): List<RemoteCollectionSummary> = withContext(Dispatchers.IO) {
        if (query.isBlank()) return@withContext emptyList()
        val params = when (filterType) {
            RemoteCollectionType.PLAYLIST -> SEARCH_PARAMS_PLAYLISTS
            RemoteCollectionType.ALBUM -> SEARCH_PARAMS_ALBUMS
        }
        val payload = JSONObject()
            .put("query", query.trim())
            .put("params", params)
        val json = post("search", payload)
        parseCollectionSearchResults(json, filterType, limit)
    }

    suspend fun fetchPlaylistOrAlbum(
        idOrUrl: String,
        maxPages: Int = 15,
        fallbackTitle: String? = null,
        fallbackThumbnailUrl: String? = null
    ): RemotePlaylistDetail =
        withContext(Dispatchers.IO) {
            val browseId = extractBrowseId(idOrUrl)
                ?: throw IllegalArgumentException("Ungültige YouTube-Playlist- oder Album-URL: $idOrUrl")

            val firstJson = post("browse", JSONObject().put("browseId", browseId))
            val parsed = parsePlaylistOrAlbumInitialPage(browseId, firstJson)
            val allTracks = parsed.tracks.toMutableList()
            val seenIds = allTracks.mapTo(mutableSetOf()) { it.trackId }

            var continuationToken = parsed.continuationToken
            var pagesLoaded = 1
            while (!continuationToken.isNullOrBlank() && pagesLoaded < maxPages) {
                try {
                    val nextJson = post("browse", JSONObject().put("continuation", continuationToken))
                    val page = parsePlaylistContinuationPage(
                        nextJson,
                        fallbackArtist = parsed.author,
                        fallbackThumb = parsed.thumbnailUrl ?: fallbackThumbnailUrl
                    )
                    for (track in page.tracks) {
                        if (seenIds.add(track.trackId)) {
                            allTracks.add(track)
                        }
                    }
                    continuationToken = page.continuationToken
                    pagesLoaded++
                } catch (e: Exception) {
                    AppLogger.w(TAG, "Continuation page $pagesLoaded failed for $browseId", e)
                    break
                }
            }

            val rawId = browseId.removePrefix("VL")
            val remoteUrl = if (browseId.startsWith("MPREb_")) {
                "https://music.youtube.com/browse/$browseId"
            } else {
                "https://music.youtube.com/playlist?list=$rawId"
            }

            val resolvedTitle = parsed.title
                .ifBlank { fallbackTitle.orEmpty() }
                .ifBlank { runCatching { fetchWebPlaylistTitle(browseId) }.getOrNull().orEmpty() }
                .ifBlank { "YouTube Playlist" }

            RemotePlaylistDetail(
                browseId = browseId,
                rawId = rawId,
                title = resolvedTitle,
                description = parsed.description,
                author = parsed.author,
                thumbnailUrl = parsed.thumbnailUrl ?: fallbackThumbnailUrl,
                tracks = allTracks,
                remoteUrl = remoteUrl,
                sourceType = PlaylistSourceType.YOUTUBE
            )
        }

    suspend fun fetchAccountPlaylists(): List<RemoteCollectionSummary> = withContext(Dispatchers.IO) {
        if (!authProvider.isLoggedIn) return@withContext emptyList()
        val results = linkedMapOf<String, RemoteCollectionSummary>()
        var loggedInFlag: String? = null

        for (browseId in listOf("FEmusic_liked_playlists", "FEmusic_library_landing")) {
            val json = runCatching { post("browse", JSONObject().put("browseId", browseId)) }
                .onFailure { AppLogger.w(TAG, "Browse $browseId failed", it) }
                .getOrNull() ?: continue
            val flag = extractLoggedInFlag(json)
            if (flag != null) loggedInFlag = flag

            val parsed = parseAccountPlaylists(json, includeLikedMusicFallback = false)
            AppLogger.i(TAG, "$browseId: logged_in=$flag, parsed=${parsed.size}")
            parsed.forEach { results.putIfAbsent(it.browseId, it) }

            // Follow continuation tokens on liked playlists if present
            if (browseId == "FEmusic_liked_playlists") {
                var cont = extractFirstContinuationToken(json)
                var page = 1
                while (!cont.isNullOrBlank() && page < 5) {
                    val nextJson = runCatching { post("browse", JSONObject().put("continuation", cont)) }.getOrNull() ?: break
                    val more = parseAccountPlaylists(nextJson, includeLikedMusicFallback = false)
                    more.forEach { results.putIfAbsent(it.browseId, it) }
                    cont = extractFirstContinuationToken(nextJson)
                    page++
                }
            }
        }

        if (loggedInFlag == "0") {
            throw IOException("YouTube hat die Anmeldung nicht akzeptiert (logged_in=0). Bitte abmelden und neu anmelden.")
        }

        if ("VLLM" !in results) {
            results["VLLM"] = RemoteCollectionSummary(
                browseId = "VLLM",
                rawId = "LM",
                type = RemoteCollectionType.PLAYLIST,
                title = "Mag ich-Songs",
                subtitle = "YouTube Music",
                thumbnailUrl = null,
                source = TrackSource.YOUTUBE
            )
        }
        AppLogger.i(TAG, "fetchAccountPlaylists total unique playlists: ${results.size}")
        results.values.toList()
    }

    suspend fun fetchRadioQueue(videoId: String, limit: Int = 35): List<DomainTrack> = withContext(Dispatchers.IO) {
        val payload = JSONObject()
            .put("videoId", videoId)
            .put("playlistId", "RDAMVM$videoId")
            .put("isAudioOnly", true)
        val json = post("next", payload)
        parseRadioQueue(json, excludeVideoId = videoId, limit = limit)
    }

    private fun fetchWebPlaylistTitle(browseId: String): String? {
        val payload = JSONObject()
            .put(
                "context",
                JSONObject().put(
                    "client",
                    JSONObject()
                        .put("clientName", "WEB")
                        .put("clientVersion", "2.20241218.01.00")
                        .put("hl", "de")
                        .put("gl", "DE")
                )
            )
            .put("browseId", browseId)
        val req = Request.Builder()
            .url("https://www.youtube.com/youtubei/v1/browse?prettyPrint=false")
            .post(payload.toString().toRequestBody(JSON_MEDIA_TYPE))
            .header("Content-Type", "application/json; charset=UTF-8")
            .header("User-Agent", WEB_USER_AGENT)
            .build()
        okHttpClient.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) return null
            val json = JSONObject(resp.body?.string().orEmpty())
            val raw = json.optJSONObject("metadata")
                ?.optJSONObject("playlistMetadataRenderer")
                ?.optString("title")
                ?.takeIf { it.isNotBlank() }
                ?: json.optJSONObject("microformat")
                    ?.optJSONObject("microformatDataRenderer")
                    ?.optString("title")
                    ?.takeIf { it.isNotBlank() }
                ?: return null
            return raw.replace(ALBUM_PREFIX_REGEX, "").trim().takeIf { it.isNotBlank() }
        }
    }

    private fun post(endpoint: String, bodyPayload: JSONObject): JSONObject {
        val clientObj = JSONObject()
            .put("clientName", "WEB_REMIX")
            .put("clientVersion", CLIENT_VERSION)
            .put("hl", "de")
            .put("gl", "DE")

        val contextObj = JSONObject().put("client", clientObj)
        if (authProvider.isLoggedIn) {
            val userObj = JSONObject()
            val onBehalfOfUser = authProvider.pageId ?: authProvider.dataSyncId
            if (!onBehalfOfUser.isNullOrBlank()) {
                userObj.put("onBehalfOfUser", onBehalfOfUser)
                contextObj.put("user", userObj)
            }
        }

        val fullPayload = JSONObject().apply {
            put("context", contextObj)
            val keys = bodyPayload.keys()
            while (keys.hasNext()) {
                val key = keys.next()
                put(key, bodyPayload.get(key))
            }
        }

        val requestBuilder = Request.Builder()
            .url("$BASE_URL/$endpoint?prettyPrint=false")
            .post(fullPayload.toString().toRequestBody(JSON_MEDIA_TYPE))
            .header("Content-Type", "application/json; charset=UTF-8")
            .header("User-Agent", WEB_USER_AGENT)
            .header("Origin", YouTubeAuthHeaderProvider.YT_MUSIC_ORIGIN)
            .header("X-Origin", YouTubeAuthHeaderProvider.YT_MUSIC_ORIGIN)
            .header("X-Youtube-Client-Name", "67")
            .header("X-Youtube-Client-Version", CLIENT_VERSION)

        if (authProvider.isLoggedIn) {
            authProvider.buildAuthHeaders().forEach { (k, v) ->
                requestBuilder.header(k, v)
            }
        }

        okHttpClient.newCall(requestBuilder.build()).execute().use { response ->
            val body = response.body?.string().orEmpty()
            if (!response.isSuccessful) {
                throw IOException("InnerTube $endpoint failed: HTTP ${response.code}")
            }
            return JSONObject(body)
        }
    }

    data class ParsedPlaylistPage(
        val title: String,
        val description: String,
        val author: String,
        val thumbnailUrl: String?,
        val tracks: List<DomainTrack>,
        val continuationToken: String?
    )

    data class ParsedContinuationPage(
        val tracks: List<DomainTrack>,
        val continuationToken: String?
    )

    companion object {
        private const val TAG = "InnerTubeClient"
        private const val BASE_URL = "https://music.youtube.com/youtubei/v1"
        private const val CLIENT_VERSION = "1.20241218.01.00"
        private const val WEB_USER_AGENT =
            "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36"
        private val JSON_MEDIA_TYPE = "application/json; charset=utf-8".toMediaType()

        const val SEARCH_PARAMS_SONGS = "EgWKAQIIAWoKEAkQBRAKEAMQBA=="
        const val SEARCH_PARAMS_VIDEOS = "EgWKAQIQAWoKEAkQBRAKEAMQBA=="
        const val SEARCH_PARAMS_ALBUMS = "EgWKAQIYAWoKEAkQBRAKEAMQBA=="
        const val SEARCH_PARAMS_PLAYLISTS = "EgeKAQQoAEABagoQAxAEEAoQCRAF"

        fun mergeAndRankTracks(
            query: String,
            songs: List<DomainTrack>,
            videos: List<DomainTrack>,
            limit: Int = 30
        ): List<DomainTrack> {
            data class Scored(val track: DomainTrack, val score: Int, val isOfficialSong: Boolean, val originalIndex: Int)
            val seen = mutableSetOf<String>()
            val merged = mutableListOf<Scored>()

            songs.forEachIndexed { idx, track ->
                if (seen.add(track.trackId)) {
                    val relevance = SearchQueryNormalizer.scoreMatch(query, track.title, track.artist, track.album)
                    // Small bonus for official audio tracks and earlier YT rank
                    val rankBonus = (20 - idx).coerceAtLeast(0)
                    merged.add(Scored(track, relevance + 12 + rankBonus, true, idx))
                }
            }
            videos.forEachIndexed { idx, track ->
                if (seen.add(track.trackId)) {
                    val relevance = SearchQueryNormalizer.scoreMatch(query, track.title, track.artist, track.album)
                    val rankBonus = (20 - idx).coerceAtLeast(0)
                    merged.add(Scored(track, relevance + rankBonus, false, idx))
                }
            }

            return merged
                .sortedWith(
                    compareByDescending<Scored> { it.score }
                        .thenByDescending { it.isOfficialSong }
                        .thenBy { it.originalIndex }
                )
                .take(limit)
                .map { it.track }
        }

        private val DURATION_REGEX = Regex("^\\d+(:\\d{2})+$")
        private val GOOGLE_THUMB_SIZE_REGEX = Regex("=w\\d+-h\\d+[^/?#]*$")
        private val GOOGLE_S_THUMB_REGEX = Regex("=s\\d+[^/?#]*$")
        private val ALBUM_PREFIX_REGEX = Regex("^(?i)album[\\s\\u00A0]*[–—-][\\s\\u00A0]*")

        fun upgradeThumbnail(url: String?, videoId: String? = null): String? {
            if (!url.isNullOrBlank()) {
                val trimmed = url.trim()
                return when {
                    trimmed.contains("googleusercontent.com") -> {
                        when {
                            GOOGLE_THUMB_SIZE_REGEX.containsMatchIn(trimmed) ->
                                trimmed.replace(GOOGLE_THUMB_SIZE_REGEX, "=w600-h600-l90-rj")
                            GOOGLE_S_THUMB_REGEX.containsMatchIn(trimmed) ->
                                trimmed.replace(GOOGLE_S_THUMB_REGEX, "=s600-l90-rj")
                            else -> trimmed
                        }
                    }
                    trimmed.contains("ytimg.com") -> trimmed
                    else -> trimmed
                }
            }
            return videoId?.takeIf { it.isNotBlank() }?.let {
                "https://i.ytimg.com/vi/$it/hqdefault.jpg"
            }
        }

        fun extractBrowseId(input: String): String? {
            val trimmed = input.trim()
            if (trimmed.isEmpty()) return null

            if (trimmed == "LM" || trimmed == "VLLM") return "VLLM"
            if (trimmed.startsWith("MPREb_")) return trimmed
            if (trimmed.startsWith("VL") && trimmed.length > 4) return trimmed

            if (trimmed.startsWith("http://") || trimmed.startsWith("https://") ||
                trimmed.contains("youtube.com") || trimmed.contains("youtu.be")
            ) {
                val normalized = if (trimmed.startsWith("http")) trimmed else "https://$trimmed"
                return try {
                    val uri = URI(normalized)
                    val path = uri.path.orEmpty()
                    if (path.contains("/browse/")) {
                        val id = path.substringAfter("/browse/").substringBefore("/")
                        return id.takeIf { it.isNotBlank() }
                    }
                    val query = uri.rawQuery.orEmpty()
                    val listId = query.split("&")
                        .firstOrNull { it.startsWith("list=") }
                        ?.substringAfter("list=")
                        ?.trim()
                    when {
                        listId.isNullOrBlank() -> null
                        listId.startsWith("VL") -> listId
                        listId.startsWith("MPREb_") -> listId
                        else -> "VL$listId"
                    }
                } catch (_: Exception) {
                    null
                }
            }

            if (Regex("^[A-Za-z0-9_-]{8,}$").matches(trimmed)) {
                return if (trimmed.startsWith("VL")) trimmed else "VL$trimmed"
            }
            return null
        }

        fun parseSearchSuggestions(json: JSONObject): List<String> {
            val results = mutableListOf<String>()
            val renderers = findAllObjectsByKey(json, "searchSuggestionRenderer")
            for (r in renderers) {
                val directQuery = r.optJSONObject("navigationEndpoint")
                    ?.optJSONObject("searchEndpoint")
                    ?.optString("query")
                    ?.takeIf { it.isNotBlank() }
                val text = directQuery ?: joinRuns(r.optJSONObject("suggestion")?.optJSONArray("runs"))
                if (!text.isNullOrBlank() && text !in results) {
                    results.add(text)
                }
            }
            return results.take(10)
        }

        fun parseSongSearchResults(json: JSONObject, limit: Int = 25): List<DomainTrack> {
            val shelf = findFirstMusicShelf(json) ?: return emptyList()
            val contents = shelf.optJSONArray("contents") ?: return emptyList()
            val tracks = mutableListOf<DomainTrack>()
            val seen = mutableSetOf<String>()

            for (i in 0 until contents.length()) {
                val renderer = contents.optJSONObject(i)
                    ?.optJSONObject("musicResponsiveListItemRenderer") ?: continue
                val track = parseResponsiveTrackItem(renderer) ?: continue
                if (seen.add(track.trackId)) {
                    tracks.add(track)
                    if (tracks.size >= limit) break
                }
            }
            return tracks
        }

        fun parseCollectionSearchResults(
            json: JSONObject,
            type: RemoteCollectionType,
            limit: Int = 20
        ): List<RemoteCollectionSummary> {
            val shelf = findFirstMusicShelf(json) ?: return emptyList()
            val contents = shelf.optJSONArray("contents") ?: return emptyList()
            val results = mutableListOf<RemoteCollectionSummary>()
            val seen = mutableSetOf<String>()

            for (i in 0 until contents.length()) {
                val renderer = contents.optJSONObject(i)
                    ?.optJSONObject("musicResponsiveListItemRenderer") ?: continue
                val browseId = renderer.optJSONObject("navigationEndpoint")
                    ?.optJSONObject("browseEndpoint")
                    ?.optString("browseId")
                    ?.takeIf { it.isNotBlank() } ?: continue

                if (type == RemoteCollectionType.PLAYLIST && !browseId.startsWith("VL")) continue
                if (type == RemoteCollectionType.ALBUM && !browseId.startsWith("MPREb_")) continue
                if (!seen.add(browseId)) continue

                val flex = renderer.optJSONArray("flexColumns")
                val title = flex?.optJSONObject(0)
                    ?.optJSONObject("musicResponsiveListItemFlexColumnRenderer")
                    ?.optJSONObject("text")
                    ?.optJSONArray("runs")
                    ?.let { joinRuns(it) }
                    ?.takeIf { it.isNotBlank() } ?: continue

                val subtitle = flex.optJSONObject(1)
                    ?.optJSONObject("musicResponsiveListItemFlexColumnRenderer")
                    ?.optJSONObject("text")
                    ?.optJSONArray("runs")
                    ?.let { joinRuns(it) }
                    .orEmpty()

                val thumb = extractBestThumbnail(renderer.optJSONObject("thumbnail"))

                results.add(
                    RemoteCollectionSummary(
                        browseId = browseId,
                        rawId = browseId.removePrefix("VL"),
                        type = type,
                        title = title,
                        subtitle = subtitle,
                        thumbnailUrl = upgradeThumbnail(thumb),
                        source = TrackSource.YOUTUBE
                    )
                )
                if (results.size >= limit) break
            }
            return results
        }

        fun parsePlaylistOrAlbumInitialPage(browseId: String, json: JSONObject): ParsedPlaylistPage {
            val editableRoot = findFirstObjectByKey(json, "musicEditablePlaylistDetailHeaderRenderer")
            val editableHeader = editableRoot
                ?.optJSONObject("header")
                ?.optJSONObject("musicResponsiveHeaderRenderer")
            val editTitle = editableRoot
                ?.optJSONObject("editHeader")
                ?.optJSONObject("musicPlaylistEditHeaderRenderer")
                ?.optJSONObject("title")
                ?.optJSONArray("runs")
                ?.let { joinRuns(it) }
                .orEmpty()
            val header = editableHeader
                ?: findFirstObjectByKey(json, "musicResponsiveHeaderRenderer")
                ?: findFirstObjectByKey(json, "musicDetailHeaderRenderer")

            val microTitle = json.optJSONObject("microformat")
                ?.optJSONObject("microformatDataRenderer")
                ?.optString("title")
                ?.removeSuffix(" - YouTube Music")
                ?.trim()
                .orEmpty()

            val title = header?.optJSONObject("title")?.optJSONArray("runs")?.let { joinRuns(it) }
                ?.takeIf { it.isNotBlank() }
                ?: editTitle.takeIf { it.isNotBlank() }
                ?: microTitle
            val description = header?.optJSONObject("description")
                ?.optJSONObject("musicDescriptionShelfRenderer")
                ?.optJSONObject("description")
                ?.optJSONArray("runs")
                ?.let { joinRuns(it) }
                .orEmpty()

            val straplineArtist = header?.optJSONObject("straplineTextOne")
                ?.optJSONArray("runs")
                ?.let { joinRuns(it) }
                .orEmpty()
            val subtitleRuns = header?.optJSONObject("subtitle")?.optJSONArray("runs")
            val author = straplineArtist.ifBlank {
                extractAuthorFromSubtitleRuns(subtitleRuns)
            }
            val thumbnailUrl = upgradeThumbnail(extractBestThumbnail(header?.optJSONObject("thumbnail")))

            val shelf = findFirstObjectByKey(json, "musicPlaylistShelfRenderer")
                ?: findFirstObjectByKey(json, "musicShelfRenderer")

            val tracks = mutableListOf<DomainTrack>()
            var continuationToken: String? = null
            val contents = shelf?.optJSONArray("contents")
            if (contents != null) {
                for (i in 0 until contents.length()) {
                    val item = contents.optJSONObject(i) ?: continue
                    val contToken = extractContinuationTokenFromItem(item)
                    if (contToken != null) {
                        continuationToken = contToken
                        continue
                    }
                    val renderer = item.optJSONObject("musicResponsiveListItemRenderer") ?: continue
                    val track = parseResponsiveTrackItem(
                        renderer = renderer,
                        fallbackArtist = author,
                        fallbackAlbum = if (browseId.startsWith("MPREb_")) title else null,
                        fallbackThumbnailUrl = thumbnailUrl
                    )
                    if (track != null) tracks.add(track)
                }
            }

            if (continuationToken == null) {
                continuationToken = shelf?.optJSONArray("continuations")
                    ?.optJSONObject(0)
                    ?.optJSONObject("nextContinuationData")
                    ?.optString("continuation")
                    ?.takeIf { it.isNotBlank() }
            }

            val inferredAlbumTitle = if (browseId.startsWith("VLOLAK5uy_") || browseId.startsWith("MPREb_")) {
                tracks.mapNotNull { it.album?.trim()?.takeIf { a -> a.isNotEmpty() } }
                    .groupingBy { it }
                    .eachCount()
                    .maxByOrNull { it.value }
                    ?.key
                    .orEmpty()
            } else {
                ""
            }
            val resolvedTitle = title.ifBlank { inferredAlbumTitle }
            val resolvedThumb = thumbnailUrl ?: if (browseId.startsWith("VLOLAK5uy_")) {
                tracks.firstOrNull { !it.thumbnailUrl.isNullOrBlank() }?.thumbnailUrl
            } else {
                null
            }

            return ParsedPlaylistPage(
                title = resolvedTitle,
                description = description,
                author = author,
                thumbnailUrl = resolvedThumb,
                tracks = tracks,
                continuationToken = continuationToken
            )
        }

        fun parsePlaylistContinuationPage(
            json: JSONObject,
            fallbackArtist: String = "",
            fallbackThumb: String? = null
        ): ParsedContinuationPage {
            val itemsArray = json.optJSONArray("onResponseReceivedActions")
                ?.optJSONObject(0)
                ?.optJSONObject("appendContinuationItemsAction")
                ?.optJSONArray("continuationItems")
                ?: json.optJSONObject("continuationContents")
                    ?.optJSONObject("musicPlaylistShelfContinuation")
                    ?.optJSONArray("contents")

            val tracks = mutableListOf<DomainTrack>()
            var nextToken: String? = null

            if (itemsArray != null) {
                for (i in 0 until itemsArray.length()) {
                    val item = itemsArray.optJSONObject(i) ?: continue
                    val cont = extractContinuationTokenFromItem(item)
                    if (cont != null) {
                        nextToken = cont
                        continue
                    }
                    val renderer = item.optJSONObject("musicResponsiveListItemRenderer") ?: continue
                    val track = parseResponsiveTrackItem(
                        renderer = renderer,
                        fallbackArtist = fallbackArtist,
                        fallbackThumbnailUrl = fallbackThumb
                    )
                    if (track != null) tracks.add(track)
                }
            }

            if (nextToken == null) {
                nextToken = json.optJSONObject("continuationContents")
                    ?.optJSONObject("musicPlaylistShelfContinuation")
                    ?.optJSONArray("continuations")
                    ?.optJSONObject(0)
                    ?.optJSONObject("nextContinuationData")
                    ?.optString("continuation")
                    ?.takeIf { it.isNotBlank() }
            }

            return ParsedContinuationPage(tracks = tracks, continuationToken = nextToken)
        }

        fun extractLoggedInFlag(json: JSONObject): String? {
            val services = json.optJSONObject("responseContext")?.optJSONArray("serviceTrackingParams") ?: return null
            for (i in 0 until services.length()) {
                val params = services.optJSONObject(i)?.optJSONArray("params") ?: continue
                for (j in 0 until params.length()) {
                    val p = params.optJSONObject(j) ?: continue
                    if (p.optString("key") == "logged_in") return p.optString("value")
                }
            }
            return null
        }

        fun extractFirstContinuationToken(json: JSONObject): String? {
            val contItems = findAllObjectsByKey(json, "continuationItemRenderer")
            for (ci in contItems) {
                val t = ci.optJSONObject("continuationEndpoint")
                    ?.optJSONObject("continuationCommand")
                    ?.optString("token")
                    ?.takeIf { it.isNotBlank() }
                if (t != null) return t
            }
            val nextCont = findFirstObjectByKey(json, "nextContinuationData")
            return nextCont?.optString("continuation")?.takeIf { it.isNotBlank() }
        }

        fun parseAccountPlaylists(
            json: JSONObject,
            includeLikedMusicFallback: Boolean = true
        ): List<RemoteCollectionSummary> {
            val results = mutableListOf<RemoteCollectionSummary>()
            val seen = mutableSetOf<String>()
            // Grid layout (musicTwoRowItemRenderer) AND list layout (musicResponsiveListItemRenderer)
            val cards = findAllObjectsByKey(json, "musicTwoRowItemRenderer") +
                findAllObjectsByKey(json, "musicResponsiveListItemRenderer")

            for (card in cards) {
                val watchPlaylistId = findFirstObjectByKey(
                    card.optJSONObject("thumbnailOverlay") ?: card.optJSONObject("overlay"),
                    "watchPlaylistEndpoint"
                )?.optString("playlistId")?.takeIf { it.isNotBlank() }

                val rawBrowseId = (
                    card.optJSONObject("navigationEndpoint")
                        ?.optJSONObject("browseEndpoint")
                        ?.optString("browseId")
                        ?: findFirstObjectByKey(card.optJSONObject("title") ?: card.optJSONArray("flexColumns"), "browseEndpoint")
                            ?.optString("browseId")
                    )?.takeIf { it.startsWith("VL") }
                    ?: watchPlaylistId?.let { if (it.startsWith("VL")) it else "VL$it" }
                    ?: continue

                if (rawBrowseId == "VLSE" || rawBrowseId == "VLSS") continue // skip Episodes / Samples
                if (!seen.add(rawBrowseId)) continue

                val flex = card.optJSONArray("flexColumns")
                val title = (
                    card.optJSONObject("title")?.optJSONArray("runs")?.let { joinRuns(it) }
                        ?: flex?.optJSONObject(0)
                            ?.optJSONObject("musicResponsiveListItemFlexColumnRenderer")
                            ?.optJSONObject("text")?.optJSONArray("runs")?.let { joinRuns(it) }
                    )?.takeIf { it.isNotBlank() } ?: continue
                val subtitle = (
                    card.optJSONObject("subtitle")?.optJSONArray("runs")?.let { joinRuns(it) }
                        ?: flex?.optJSONObject(1)
                            ?.optJSONObject("musicResponsiveListItemFlexColumnRenderer")
                            ?.optJSONObject("text")?.optJSONArray("runs")?.let { joinRuns(it) }
                    ).orEmpty()
                val thumb = extractBestThumbnail(card.optJSONObject("thumbnailRenderer"))
                    ?: extractBestThumbnail(card.optJSONObject("thumbnail"))

                results.add(
                    RemoteCollectionSummary(
                        browseId = rawBrowseId,
                        rawId = rawBrowseId.removePrefix("VL"),
                        type = RemoteCollectionType.PLAYLIST,
                        title = title,
                        subtitle = subtitle,
                        thumbnailUrl = upgradeThumbnail(thumb),
                        source = TrackSource.YOUTUBE
                    )
                )
            }

            if (includeLikedMusicFallback && "VLLM" !in seen) {
                results.add(
                    0,
                    RemoteCollectionSummary(
                        browseId = "VLLM",
                        rawId = "LM",
                        type = RemoteCollectionType.PLAYLIST,
                        title = "Mag ich-Songs",
                        subtitle = "YouTube Music",
                        thumbnailUrl = null,
                        source = TrackSource.YOUTUBE
                    )
                )
            }

            return results
        }

        fun parseRadioQueue(
            json: JSONObject,
            excludeVideoId: String? = null,
            limit: Int = 35
        ): List<DomainTrack> {
            val panel = findFirstObjectByKey(json, "playlistPanelRenderer") ?: return emptyList()
            val contents = panel.optJSONArray("contents") ?: return emptyList()
            val tracks = mutableListOf<DomainTrack>()
            val seen = mutableSetOf<String>()

            for (i in 0 until contents.length()) {
                val rawItem = contents.optJSONObject(i) ?: continue
                val renderer = rawItem.optJSONObject("playlistPanelVideoRenderer")
                    ?: rawItem.optJSONObject("playlistPanelVideoWrapperRenderer")
                        ?.optJSONObject("primaryRenderer")
                        ?.optJSONObject("playlistPanelVideoRenderer")
                    ?: continue

                val videoId = renderer.optString("videoId").takeIf { it.isNotBlank() } ?: continue
                if (videoId == excludeVideoId || !seen.add(videoId)) continue

                val title = renderer.optJSONObject("title")?.optJSONArray("runs")?.let { joinRuns(it) }
                    ?.takeIf { it.isNotBlank() } ?: continue

                val bylineRuns = renderer.optJSONObject("longBylineText")?.optJSONArray("runs")
                    ?: renderer.optJSONObject("shortBylineText")?.optJSONArray("runs")
                val (artist, album, _) = parseMetadataRuns(bylineRuns)

                val durationText = renderer.optJSONObject("lengthText")?.optJSONArray("runs")
                    ?.optJSONObject(0)?.optString("text")
                val durationMs = DurationFormatter.parseToMs(durationText)
                val thumb = extractBestThumbnail(renderer.optJSONObject("thumbnail"))

                tracks.add(
                    DomainTrack.youtube(
                        videoId = videoId,
                        title = title,
                        artist = artist.ifBlank { "YouTube Music" },
                        album = album,
                        durationMs = durationMs,
                        thumbnailUrl = upgradeThumbnail(thumb, videoId)
                    )
                )
                if (tracks.size >= limit) break
            }
            return tracks
        }

        private fun parseResponsiveTrackItem(
            renderer: JSONObject,
            fallbackArtist: String = "",
            fallbackAlbum: String? = null,
            fallbackThumbnailUrl: String? = null
        ): DomainTrack? {
            val flexColumns = renderer.optJSONArray("flexColumns") ?: return null
            val titleRuns = flexColumns.optJSONObject(0)
                ?.optJSONObject("musicResponsiveListItemFlexColumnRenderer")
                ?.optJSONObject("text")
                ?.optJSONArray("runs")

            val videoId = renderer.optJSONObject("playlistItemData")?.optString("videoId")?.takeIf { it.isNotBlank() }
                ?: titleRuns?.optJSONObject(0)
                    ?.optJSONObject("navigationEndpoint")
                    ?.optJSONObject("watchEndpoint")
                    ?.optString("videoId")
                    ?.takeIf { it.isNotBlank() }
                ?: renderer.optJSONObject("overlay")
                    ?.optJSONObject("musicItemThumbnailOverlayRenderer")
                    ?.optJSONObject("content")
                    ?.optJSONObject("musicPlayButtonRenderer")
                    ?.optJSONObject("playNavigationEndpoint")
                    ?.optJSONObject("watchEndpoint")
                    ?.optString("videoId")
                    ?.takeIf { it.isNotBlank() }
                ?: return null

            val title = joinRuns(titleRuns)?.takeIf { it.isNotBlank() } ?: return null

            val secondaryRuns = flexColumns.optJSONObject(1)
                ?.optJSONObject("musicResponsiveListItemFlexColumnRenderer")
                ?.optJSONObject("text")
                ?.optJSONArray("runs")
            val tertiaryRuns = flexColumns.optJSONObject(2)
                ?.optJSONObject("musicResponsiveListItemFlexColumnRenderer")
                ?.optJSONObject("text")
                ?.optJSONArray("runs")

            val (parsedArtist, parsedAlbum, parsedDuration) = parseMetadataRuns(secondaryRuns)
            val (_, tertiaryAlbum, _) = parseMetadataRuns(tertiaryRuns)

            val fixedDurationText = renderer.optJSONArray("fixedColumns")
                ?.optJSONObject(0)
                ?.optJSONObject("musicResponsiveListItemFixedColumnRenderer")
                ?.optJSONObject("text")
                ?.optJSONArray("runs")
                ?.optJSONObject(0)
                ?.optString("text")
            val durationMs = DurationFormatter.parseToMs(fixedDurationText).takeIf { it > 0L } ?: parsedDuration

            val thumb = extractBestThumbnail(renderer.optJSONObject("thumbnail"))
            val resolvedThumb = upgradeThumbnail(thumb, if (fallbackThumbnailUrl == null) videoId else null)
                ?: fallbackThumbnailUrl
                ?: upgradeThumbnail(null, videoId)

            return DomainTrack.youtube(
                videoId = videoId,
                title = title,
                artist = parsedArtist.ifBlank { fallbackArtist.ifBlank { "YouTube Music" } },
                album = parsedAlbum ?: tertiaryAlbum ?: fallbackAlbum,
                durationMs = durationMs,
                thumbnailUrl = resolvedThumb
            )
        }

        private data class MetadataRunsResult(
            val artist: String,
            val album: String?,
            val durationMs: Long
        )

        private fun parseMetadataRuns(runs: JSONArray?): MetadataRunsResult {
            if (runs == null || runs.length() == 0) return MetadataRunsResult("", null, 0L)
            val artists = mutableListOf<String>()
            var album: String? = null
            var durationMs = 0L
            val plainSegments = mutableListOf<String>()

            for (i in 0 until runs.length()) {
                val run = runs.optJSONObject(i) ?: continue
                val text = run.optString("text", "").trim()
                if (text.isEmpty() || text == "•" || text == "·" || text == "&" || text == ",") continue

                if (DURATION_REGEX.matches(text)) {
                    durationMs = DurationFormatter.parseToMs(text)
                    continue
                }

                val pageType = run.optJSONObject("navigationEndpoint")
                    ?.optJSONObject("browseEndpoint")
                    ?.optJSONObject("browseEndpointContextSupportedConfigs")
                    ?.optJSONObject("browseEndpointContextMusicConfig")
                    ?.optString("pageType")

                when (pageType) {
                    "MUSIC_PAGE_TYPE_ARTIST", "MUSIC_PAGE_TYPE_USER_CHANNEL" -> artists.add(text)
                    "MUSIC_PAGE_TYPE_ALBUM" -> if (album == null) album = text
                    else -> {
                        if (!text.contains("Aufrufe", ignoreCase = true) &&
                            !text.contains("views", ignoreCase = true) &&
                            !text.contains("Wiedergaben", ignoreCase = true) &&
                            !text.matches(Regex("^\\d{4}$"))
                        ) {
                            plainSegments.add(text)
                        }
                    }
                }
            }

            val artist = if (artists.isNotEmpty()) {
                artists.distinct().joinToString(", ")
            } else {
                plainSegments.firstOrNull().orEmpty()
            }
            if (album == null && artists.isEmpty() && plainSegments.size >= 2) {
                album = plainSegments[1]
            }
            return MetadataRunsResult(artist, album, durationMs)
        }

        private fun extractAuthorFromSubtitleRuns(runs: JSONArray?): String {
            if (runs == null) return ""
            val parts = mutableListOf<String>()
            for (i in 0 until runs.length()) {
                val text = runs.optJSONObject(i)?.optString("text", "").orEmpty().trim()
                if (text.isEmpty() || text == "•" || text == "·") continue
                if (text.equals("Playlist", ignoreCase = true) ||
                    text.equals("Album", ignoreCase = true) ||
                    text.equals("Single", ignoreCase = true) ||
                    text.equals("EP", ignoreCase = true) ||
                    text.matches(Regex("^\\d{4}$"))
                ) continue
                parts.add(text)
            }
            return parts.firstOrNull().orEmpty()
        }

        private fun extractContinuationTokenFromItem(item: JSONObject): String? =
            item.optJSONObject("continuationItemRenderer")
                ?.optJSONObject("continuationEndpoint")
                ?.optJSONObject("continuationCommand")
                ?.optString("token")
                ?.takeIf { it.isNotBlank() }

        private fun extractBestThumbnail(obj: JSONObject?): String? {
            if (obj == null) return null
            val arr = obj.optJSONObject("musicThumbnailRenderer")
                ?.optJSONObject("thumbnail")
                ?.optJSONArray("thumbnails")
                ?: obj.optJSONObject("croppedSquareThumbnailRenderer")
                    ?.optJSONObject("thumbnail")
                    ?.optJSONArray("thumbnails")
                ?: obj.optJSONArray("thumbnails")
                ?: return null
            if (arr.length() == 0) return null
            return arr.optJSONObject(arr.length() - 1)?.optString("url")?.takeIf { it.isNotBlank() }
        }

        private fun joinRuns(runs: JSONArray?): String? {
            if (runs == null || runs.length() == 0) return null
            val sb = StringBuilder()
            for (i in 0 until runs.length()) {
                sb.append(runs.optJSONObject(i)?.optString("text", "").orEmpty())
            }
            return sb.toString().trim().takeIf { it.isNotEmpty() }
        }

        private fun findFirstMusicShelf(root: JSONObject): JSONObject? =
            findFirstObjectByKey(root, "musicShelfRenderer")

        private fun findFirstObjectByKey(node: Any?, key: String): JSONObject? {
            when (node) {
                is JSONObject -> {
                    val direct = node.optJSONObject(key)
                    if (direct != null) return direct
                    val keys = node.keys()
                    while (keys.hasNext()) {
                        val found = findFirstObjectByKey(node.opt(keys.next()), key)
                        if (found != null) return found
                    }
                }
                is JSONArray -> {
                    for (i in 0 until node.length()) {
                        val found = findFirstObjectByKey(node.opt(i), key)
                        if (found != null) return found
                    }
                }
            }
            return null
        }

        private fun findAllObjectsByKey(
            node: Any?,
            key: String,
            out: MutableList<JSONObject> = mutableListOf()
        ): List<JSONObject> {
            when (node) {
                is JSONObject -> {
                    node.optJSONObject(key)?.let { out.add(it) }
                    val keys = node.keys()
                    while (keys.hasNext()) {
                        findAllObjectsByKey(node.opt(keys.next()), key, out)
                    }
                }
                is JSONArray -> {
                    for (i in 0 until node.length()) {
                        findAllObjectsByKey(node.opt(i), key, out)
                    }
                }
            }
            return out
        }
    }
}
