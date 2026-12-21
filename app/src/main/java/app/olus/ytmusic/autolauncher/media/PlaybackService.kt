package app.olus.ytmusic.autolauncher.media

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Intent
import android.os.Bundle
import androidx.annotation.OptIn
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.HttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.session.CommandButton
import androidx.media3.session.LibraryResult
import androidx.media3.session.MediaLibraryService
import androidx.media3.session.MediaSession
import androidx.media3.session.SessionCommand
import androidx.media3.session.SessionError
import androidx.media3.session.SessionResult
import app.olus.ytmusic.autolauncher.R
import app.olus.ytmusic.autolauncher.core.logging.AppLogger
import app.olus.ytmusic.autolauncher.core.util.SearchQueryCleaner
import app.olus.ytmusic.autolauncher.data.preferences.AppSettings
import app.olus.ytmusic.autolauncher.data.preferences.QueueSnapshot
import app.olus.ytmusic.autolauncher.data.remote.extractor.StreamResolver
import app.olus.ytmusic.autolauncher.data.remote.innertube.InnerTubeClient
import app.olus.ytmusic.autolauncher.data.remote.jellyfin.JellyfinClient
import app.olus.ytmusic.autolauncher.data.repository.LibraryRepository
import app.olus.ytmusic.autolauncher.domain.model.DomainTrack
import app.olus.ytmusic.autolauncher.domain.model.TrackSource
import app.olus.ytmusic.autolauncher.ui.MainActivity
import com.google.common.collect.ImmutableList
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.cancel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.guava.future
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong
import javax.inject.Inject

@OptIn(UnstableApi::class)
@AndroidEntryPoint
class PlaybackService : MediaLibraryService() {

    @Inject lateinit var resolvingAudioSource: ResolvingAudioSource
    @Inject lateinit var audioCacheHolder: AudioCacheHolder
    @Inject lateinit var streamResolver: StreamResolver
    @Inject lateinit var browseTreeBuilder: BrowseTreeBuilder
    @Inject lateinit var libraryRepository: LibraryRepository
    @Inject lateinit var innerTubeClient: InnerTubeClient
    @Inject lateinit var jellyfinClient: JellyfinClient
    @Inject lateinit var appSettings: AppSettings

    private lateinit var player: ExoPlayer
    private var mediaLibrarySession: MediaLibrarySession? = null
    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private val searchResultsCache = ConcurrentHashMap<String, List<MediaItem>>()
    private val ephemeralTrackCache = ConcurrentHashMap<String, DomainTrack>()
    private val retryCountByTrackId = ConcurrentHashMap<String, Int>()
    private val queueGeneration = AtomicLong(0L)
    @Volatile
    private var radioJob: Job? = null

    override fun onCreate() {
        super.onCreate()
        ensureNotificationChannel()

        val mediaSourceFactory = DefaultMediaSourceFactory(resolvingAudioSource.createDataSourceFactory())
        player = ExoPlayer.Builder(this)
            .setMediaSourceFactory(mediaSourceFactory)
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(C.USAGE_MEDIA)
                    .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC)
                    .build(),
                /* handleAudioFocus = */ true
            )
            .setHandleAudioBecomingNoisy(true)
            .setWakeMode(C.WAKE_MODE_NETWORK)
            .build()

        player.addListener(playerListener)

        val sessionActivityIntent = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            },
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )

        mediaLibrarySession = MediaLibrarySession.Builder(this, player, libraryCallback)
            .setSessionActivity(sessionActivityIntent)
            .setCustomLayout(buildCustomLayout(isSaved = false, targetName = "Favoriten"))
            .build()

        serviceScope.launch {
            libraryRepository.ensureDefaultQuickSavePlaylist()
            restoreLastQueueSnapshot()
            refreshCustomLayout()
        }

        // Keep Android Auto browse tree synchronized with phone edits
        serviceScope.launch {
            libraryRepository.observePlaylists()
                .distinctUntilChanged()
                .collect {
                    withContext(Dispatchers.Main) {
                        mediaLibrarySession?.notifyChildrenChanged(
                            BrowseTreeBuilder.TAB_PLAYLISTS,
                            Int.MAX_VALUE,
                            null
                        )
                        mediaLibrarySession?.notifyChildrenChanged(
                            BrowseTreeBuilder.TAB_QUICKSTART,
                            Int.MAX_VALUE,
                            null
                        )
                    }
                    refreshCustomLayout()
                }
        }

        serviceScope.launch {
            appSettings.quickSavePlaylistId.collect {
                refreshCustomLayout()
            }
        }

        AppLogger.i(TAG, "PlaybackService created with MediaLibrarySession")
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaLibrarySession? =
        mediaLibrarySession

    override fun onTaskRemoved(rootIntent: Intent?) {
        persistQueueSnapshot()
        if (!player.playWhenReady || player.mediaItemCount == 0 || player.playbackState == Player.STATE_ENDED) {
            stopSelf()
        }
    }

    override fun onDestroy() {
        persistQueueSnapshot()
        player.removeListener(playerListener)
        mediaLibrarySession?.release()
        mediaLibrarySession = null
        player.release()
        serviceScope.cancel()
        AppLogger.i(TAG, "PlaybackService destroyed")
        super.onDestroy()
    }

    private val playerListener = object : Player.Listener {

        override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
            mediaItem ?: return
            persistQueueSnapshot()
            val track = extractDomainTrack(mediaItem)
            if (track != null) {
                serviceScope.launch {
                    libraryRepository.recordPlayedTrack(track)
                    refreshCustomLayout()
                }
            }
        }

        override fun onShuffleModeEnabledChanged(shuffleModeEnabled: Boolean) {
            serviceScope.launch { refreshCustomLayout() }
        }

        override fun onIsPlayingChanged(isPlaying: Boolean) {
            if (isPlaying) {
                val trackId = player.currentMediaItem?.let {
                    it.localConfiguration?.customCacheKey ?: it.mediaId
                }
                if (!trackId.isNullOrBlank()) {
                    retryCountByTrackId.remove(trackId)
                }
            } else {
                persistQueueSnapshot()
            }
        }

        override fun onPlayerError(error: PlaybackException) {
            val currentItem = player.currentMediaItem
            val trackId = currentItem?.localConfiguration?.customCacheKey ?: currentItem?.mediaId.orEmpty()
            AppLogger.e(TAG, "ExoPlayer error for $trackId: ${error.errorCodeName}", error)

            val httpCause = findHttpStatusCause(error)
            val attempt = retryCountByTrackId.getOrDefault(trackId, 0) + 1
            if ((httpCause == 403 || httpCause == 410) && trackId.startsWith("yt_") && attempt <= MAX_STREAM_RETRIES) {
                val videoId = trackId.removePrefix("yt_")
                retryCountByTrackId[trackId] = attempt
                streamResolver.invalidate(videoId, markCurrentFailed = true)
                audioCacheHolder.removeTrack(trackId)
                AppLogger.i(TAG, "Retrying $trackId (attempt $attempt/$MAX_STREAM_RETRIES) after HTTP $httpCause")
                player.prepare()
                player.play()
                return
            }
            retryCountByTrackId.remove(trackId)
            if (trackId.startsWith("yt_")) {
                streamResolver.resetFailures(trackId.removePrefix("yt_"))
            }
        }
    }

    private fun findHttpStatusCause(error: Throwable?): Int? {
        var cur = error
        while (cur != null) {
            if (cur is HttpDataSource.InvalidResponseCodeException) return cur.responseCode
            cur = cur.cause
        }
        return null
    }

    private val libraryCallback = object : MediaLibrarySession.Callback {

        override fun onConnect(
            session: MediaSession,
            controller: MediaSession.ControllerInfo
        ): MediaSession.ConnectionResult {
            val sessionCommands = MediaSession.ConnectionResult.DEFAULT_SESSION_AND_LIBRARY_COMMANDS
                .buildUpon()
                .add(COMMAND_TOGGLE_SHUFFLE)
                .add(COMMAND_TOGGLE_QUICKSAVE)
                .add(COMMAND_START_RADIO)
                .build()

            if (isAutoClient(controller.packageName) && appSettings.aaAutoResumeOnConnect.value) {
                serviceScope.launch {
                    withContext(Dispatchers.Main) {
                        if (player.mediaItemCount > 0 && !player.isPlaying) {
                            player.prepare()
                            player.play()
                        }
                    }
                }
            }

            return MediaSession.ConnectionResult.AcceptedResultBuilder(session)
                .setAvailableSessionCommands(sessionCommands)
                .setAvailablePlayerCommands(MediaSession.ConnectionResult.DEFAULT_PLAYER_COMMANDS)
                .build()
        }

        override fun onGetLibraryRoot(
            session: MediaLibrarySession,
            browser: MediaSession.ControllerInfo,
            params: LibraryParams?
        ): ListenableFuture<LibraryResult<MediaItem>> {
            val isSuggested = params?.isSuggested == true
            val rootItem = browseTreeBuilder.buildRootItem(suggested = isSuggested)
            return Futures.immediateFuture(LibraryResult.ofItem(rootItem, params))
        }

        override fun onGetChildren(
            session: MediaLibrarySession,
            browser: MediaSession.ControllerInfo,
            parentId: String,
            page: Int,
            pageSize: Int,
            params: LibraryParams?
        ): ListenableFuture<LibraryResult<ImmutableList<MediaItem>>> = serviceScope.future {
            val items = when {
                parentId == BrowseTreeBuilder.ROOT_ID -> browseTreeBuilder.buildTopTabs()
                parentId == BrowseTreeBuilder.ROOT_SUGGESTED -> browseTreeBuilder.buildQuickStartItems(8)
                parentId == BrowseTreeBuilder.TAB_PLAYLISTS -> browseTreeBuilder.buildPlaylistsItems()
                parentId == BrowseTreeBuilder.TAB_QUICKSTART -> browseTreeBuilder.buildQuickStartItems(15)
                parentId == BrowseTreeBuilder.TAB_HISTORY -> browseTreeBuilder.buildHistoryItems()
                parentId.startsWith(BrowseTreeBuilder.PREFIX_PLAYLIST) -> {
                    val playlistId = parentId.removePrefix(BrowseTreeBuilder.PREFIX_PLAYLIST).toLongOrNull()
                    if (playlistId != null) browseTreeBuilder.buildPlaylistChildren(playlistId) else emptyList()
                }
                else -> emptyList()
            }
            LibraryResult.ofItemList(items, params)
        }

        override fun onGetItem(
            session: MediaLibrarySession,
            browser: MediaSession.ControllerInfo,
            mediaId: String
        ): ListenableFuture<LibraryResult<MediaItem>> = serviceScope.future {
            val item = resolveSingleBrowseItem(mediaId)
            if (item != null) LibraryResult.ofItem(item, null)
            else LibraryResult.ofError(SessionError.ERROR_BAD_VALUE)
        }

        override fun onSearch(
            session: MediaLibrarySession,
            browser: MediaSession.ControllerInfo,
            query: String,
            params: LibraryParams?
        ): ListenableFuture<LibraryResult<Void>> = serviceScope.future {
            val cleaned = SearchQueryCleaner.cleanVoiceQuery(query).ifBlank { query.trim() }
            val results = executeUnifiedSearch(cleaned)
            searchResultsCache[cleaned.lowercase()] = results
            withContext(Dispatchers.Main) {
                session.notifySearchResultChanged(browser, query, results.size, params)
            }
            LibraryResult.ofVoid()
        }

        override fun onGetSearchResult(
            session: MediaLibrarySession,
            browser: MediaSession.ControllerInfo,
            query: String,
            page: Int,
            pageSize: Int,
            params: LibraryParams?
        ): ListenableFuture<LibraryResult<ImmutableList<MediaItem>>> = serviceScope.future {
            val cleaned = SearchQueryCleaner.cleanVoiceQuery(query).ifBlank { query.trim() }
            val cached = searchResultsCache[cleaned.lowercase()]
            val results = cached ?: executeUnifiedSearch(cleaned).also {
                searchResultsCache[cleaned.lowercase()] = it
            }
            LibraryResult.ofItemList(results, params)
        }

        override fun onAddMediaItems(
            mediaSession: MediaSession,
            controller: MediaSession.ControllerInfo,
            mediaItems: List<MediaItem>
        ): ListenableFuture<List<MediaItem>> = serviceScope.future {
            mediaItems.mapNotNull { resolveToPlayableItem(it) }
        }

        override fun onSetMediaItems(
            mediaSession: MediaSession,
            controller: MediaSession.ControllerInfo,
            mediaItems: List<MediaItem>,
            startIndex: Int,
            startPositionMs: Long
        ): ListenableFuture<MediaSession.MediaItemsWithStartPosition> = serviceScope.future {
            val first = mediaItems.firstOrNull()
                ?: return@future MediaSession.MediaItemsWithStartPosition(emptyList(), 0, 0L)

            // 1. Voice Search (Google Assistant / AA playFromSearch)
            val searchQuery = first.requestMetadata.searchQuery
            if (!searchQuery.isNullOrBlank()) {
                cancelPendingRadio()
                return@future handleVoiceSearchPlay(searchQuery)
            }

            // 2. Single item expansion (Android Auto tap on Playlist Shuffle, Playlist Track, Search Hit)
            if (mediaItems.size == 1) {
                val id = first.mediaId
                when {
                    id.startsWith(BrowseTreeBuilder.PREFIX_PLAYLIST_SHUFFLE) -> {
                        cancelPendingRadio()
                        val pid = id.removePrefix(BrowseTreeBuilder.PREFIX_PLAYLIST_SHUFFLE).toLongOrNull()
                            ?: return@future MediaSession.MediaItemsWithStartPosition(emptyList(), 0, 0L)
                        val entries = libraryRepository.getPlaylistTracksOnce(pid)
                        val shuffled = entries.shuffled().map { browseTreeBuilder.trackToPlayableMediaItem(it.track) }
                        AppLogger.i(TAG, "Playlist shuffle started: playlistId=$pid (${shuffled.size} tracks)")
                        withContext(Dispatchers.Main) { player.shuffleModeEnabled = true }
                        return@future MediaSession.MediaItemsWithStartPosition(shuffled, 0, 0L)
                    }
                    id.startsWith(BrowseTreeBuilder.PREFIX_PLAYLIST_TRACK) -> {
                        cancelPendingRadio()
                        val rest = id.removePrefix(BrowseTreeBuilder.PREFIX_PLAYLIST_TRACK)
                        val parts = rest.split(":")
                        val pid = parts.getOrNull(0)?.toLongOrNull()
                        val entryId = parts.getOrNull(1)?.toLongOrNull()
                        if (pid != null) {
                            val entries = libraryRepository.getPlaylistTracksOnce(pid)
                            val targetIdx = entries.indexOfFirst { it.entryId == entryId }.coerceAtLeast(0)
                            val queue = entries.map { browseTreeBuilder.trackToPlayableMediaItem(it.track) }
                            AppLogger.i(TAG, "Playlist started: playlistId=$pid, startIdx=$targetIdx (${queue.size} tracks)")
                            withContext(Dispatchers.Main) { player.shuffleModeEnabled = false }
                            return@future MediaSession.MediaItemsWithStartPosition(queue, targetIdx, 0L)
                        }
                    }
                    id.startsWith(BrowseTreeBuilder.PREFIX_HISTORY_TRACK) -> {
                        cancelPendingRadio()
                        val trackId = id.removePrefix(BrowseTreeBuilder.PREFIX_HISTORY_TRACK)
                        val recents = libraryRepository.getRecentTracksOnce(40)
                        val idx = recents.indexOfFirst { it.trackId == trackId }.coerceAtLeast(0)
                        val queue = recents.map { browseTreeBuilder.trackToPlayableMediaItem(it) }
                        return@future MediaSession.MediaItemsWithStartPosition(queue, idx, 0L)
                    }
                    id.startsWith(BrowseTreeBuilder.PREFIX_YT_SEARCH) -> {
                        cancelPendingRadio()
                        val videoId = id.removePrefix(BrowseTreeBuilder.PREFIX_YT_SEARCH)
                        val track = resolveToDomainTrack("yt_$videoId", first)
                        if (track != null) {
                            libraryRepository.upsertTrack(track)
                            if (appSettings.autoRadioEnabled.value) {
                                enqueueRadioContinuation(videoId)
                            }
                            return@future MediaSession.MediaItemsWithStartPosition(
                                listOf(browseTreeBuilder.trackToPlayableMediaItem(track)),
                                0,
                                0L
                            )
                        }
                    }
                    id.startsWith(BrowseTreeBuilder.PREFIX_JF_SEARCH) -> {
                        cancelPendingRadio()
                        val itemId = id.removePrefix(BrowseTreeBuilder.PREFIX_JF_SEARCH)
                        val track = resolveToDomainTrack("jf_$itemId", first)
                        if (track != null) {
                            libraryRepository.upsertTrack(track)
                            return@future MediaSession.MediaItemsWithStartPosition(
                                listOf(browseTreeBuilder.trackToPlayableMediaItem(track)),
                                0,
                                0L
                            )
                        }
                    }
                }
            }

            // 3. Direct multi-item list (from Phone UI)
            cancelPendingRadio()
            val resolved = mediaItems.mapNotNull { resolveToPlayableItem(it) }
            val safeIndex = startIndex.coerceIn(0, (resolved.size - 1).coerceAtLeast(0))
            MediaSession.MediaItemsWithStartPosition(resolved, safeIndex, startPositionMs.coerceAtLeast(0L))
        }

        override fun onCustomCommand(
            session: MediaSession,
            controller: MediaSession.ControllerInfo,
            customCommand: SessionCommand,
            args: Bundle
        ): ListenableFuture<SessionResult> = serviceScope.future {
            when (customCommand.customAction) {
                CMD_TOGGLE_SHUFFLE -> {
                    withContext(Dispatchers.Main) {
                        player.shuffleModeEnabled = !player.shuffleModeEnabled
                    }
                    refreshCustomLayout()
                    SessionResult(SessionResult.RESULT_SUCCESS)
                }
                CMD_TOGGLE_QUICKSAVE -> {
                    val current = withContext(Dispatchers.Main) { player.currentMediaItem }
                    val track = current?.let { extractDomainTrack(it) }
                    if (track != null) {
                        val (added, _) = libraryRepository.toggleTrackInQuickSave(track)
                        val targetId = appSettings.quickSavePlaylistId.value
                        withContext(Dispatchers.Main) {
                            mediaLibrarySession?.notifyChildrenChanged(
                                "${BrowseTreeBuilder.PREFIX_PLAYLIST}$targetId",
                                Int.MAX_VALUE,
                                null
                            )
                        }
                        AppLogger.i(TAG, "QuickSave headunit toggle: ${track.title} -> added=$added")
                        refreshCustomLayout()
                        SessionResult(SessionResult.RESULT_SUCCESS)
                    } else {
                        SessionResult(SessionError.ERROR_BAD_VALUE)
                    }
                }
                CMD_START_RADIO -> {
                    val current = withContext(Dispatchers.Main) { player.currentMediaItem }
                    val trackId = current?.localConfiguration?.customCacheKey ?: current?.mediaId.orEmpty()
                    if (trackId.startsWith("yt_")) {
                        enqueueRadioContinuation(trackId.removePrefix("yt_"))
                    }
                    SessionResult(SessionResult.RESULT_SUCCESS)
                }
                else -> SessionResult(SessionError.ERROR_NOT_SUPPORTED)
            }
        }
    }

    private suspend fun executeUnifiedSearch(cleanedQuery: String): List<MediaItem> = coroutineScope {
        if (cleanedQuery.isBlank()) return@coroutineScope emptyList()

        val localPlaylistsDef = async {
            val q = cleanedQuery.lowercase()
            libraryRepository.getPlaylistsOnce()
                .filter { it.title.lowercase().contains(q) && it.trackCount > 0 }
                .take(4)
                .map { browseTreeBuilder.playlistToSearchItem(it, "Deine Playlisten") }
        }
        val localTracksDef = async {
            libraryRepository.searchLocalTracks(cleanedQuery)
                .distinctBy { it.track.trackId }
                .take(10)
        }
        val ytDef = async {
            runCatching { innerTubeClient.searchSongsAndVideos(cleanedQuery, limit = 20) }
                .onFailure { AppLogger.w(TAG, "AA YT search failed for '$cleanedQuery'", it) }
                .getOrDefault(emptyList())
        }
        val jfDef = async {
            if (appSettings.jellyfinEnabled.value && jellyfinClient.isConfigured) {
                runCatching { jellyfinClient.searchTracks(cleanedQuery, limit = 8) }
                    .getOrDefault(emptyList())
                    .map { track ->
                        ephemeralTrackCache[track.trackId] = track
                        browseTreeBuilder.trackToBrowseItem(
                            mediaId = "${BrowseTreeBuilder.PREFIX_JF_SEARCH}${track.sourceItemId}",
                            track = track,
                            groupTitle = "Jellyfin"
                        )
                    }
            } else {
                emptyList()
            }
        }

        val playlistMap = libraryRepository.getPlaylistsOnce().associateBy { it.id }
        val localEntries = localTracksDef.await()
        val localTrackIds = localEntries.mapTo(mutableSetOf()) { it.track.trackId }
        val localTrackItems = localEntries.map { entry ->
            val plTitle = playlistMap[entry.playlistId]?.title ?: "Playlist"
            browseTreeBuilder.trackToBrowseItem(
                mediaId = "${BrowseTreeBuilder.PREFIX_PLAYLIST_TRACK}${entry.playlistId}:${entry.entryId}",
                track = entry.track,
                groupTitle = "In deinen Playlisten",
                subtitleOverride = "${entry.track.artist} • $plTitle"
            )
        }
        val ytItems = ytDef.await()
            .filter { it.trackId !in localTrackIds }
            .take(15)
            .map { track ->
                ephemeralTrackCache[track.trackId] = track
                browseTreeBuilder.trackToBrowseItem(
                    mediaId = "${BrowseTreeBuilder.PREFIX_YT_SEARCH}${track.sourceItemId}",
                    track = track,
                    groupTitle = "YouTube Music"
                )
            }

        buildList {
            addAll(localPlaylistsDef.await())
            addAll(localTrackItems)
            addAll(jfDef.await())
            addAll(ytItems)
        }
    }

    private suspend fun handleVoiceSearchPlay(rawQuery: String): MediaSession.MediaItemsWithStartPosition {
        val cleaned = SearchQueryCleaner.cleanVoiceQuery(rawQuery).ifBlank { rawQuery.trim() }
        AppLogger.i(TAG, "Voice play request: raw='$rawQuery' -> cleaned='$cleaned'")

        // 1. Exact/partial local playlist match
        val matchedPlaylist = libraryRepository.getPlaylistsOnce().firstOrNull {
            it.trackCount > 0 && it.title.equals(cleaned, ignoreCase = true)
        } ?: libraryRepository.getPlaylistsOnce().firstOrNull {
            it.trackCount > 0 && cleaned.length >= 4 && it.title.contains(cleaned, ignoreCase = true)
        }
        if (matchedPlaylist != null) {
            val tracks = libraryRepository.getPlaylistTracksOnce(matchedPlaylist.id)
                .shuffled()
                .map { browseTreeBuilder.trackToPlayableMediaItem(it.track) }
            withContext(Dispatchers.Main) { player.shuffleModeEnabled = true }
            return MediaSession.MediaItemsWithStartPosition(tracks, 0, 0L)
        }

        // 2. Local playlist track match (prioritize user's own playlists)
        val localTrackHit = libraryRepository.searchLocalTracks(cleaned).firstOrNull()
        if (localTrackHit != null) {
            val entries = libraryRepository.getPlaylistTracksOnce(localTrackHit.playlistId)
            val idx = entries.indexOfFirst { it.entryId == localTrackHit.entryId }.coerceAtLeast(0)
            val queue = entries.map { browseTreeBuilder.trackToPlayableMediaItem(it.track) }
            withContext(Dispatchers.Main) { player.shuffleModeEnabled = false }
            return MediaSession.MediaItemsWithStartPosition(queue, idx, 0L)
        }

        // 3. Jellyfin optional hit
        if (appSettings.jellyfinEnabled.value && jellyfinClient.isConfigured) {
            val jfHit = runCatching { jellyfinClient.searchTracks(cleaned, limit = 1).firstOrNull() }.getOrNull()
            if (jfHit != null) {
                libraryRepository.upsertTrack(jfHit)
                return MediaSession.MediaItemsWithStartPosition(
                    listOf(browseTreeBuilder.trackToPlayableMediaItem(jfHit)),
                    0,
                    0L
                )
            }
        }

        // 4. YouTube Music InnerTube search (Songs + Videos) + Radio continuation
        val ytHit = runCatching { innerTubeClient.searchSongsAndVideos(cleaned, limit = 5).firstOrNull() }
            .onFailure { AppLogger.e(TAG, "Voice YT search failed", it) }
            .getOrNull()
        if (ytHit != null) {
            ephemeralTrackCache[ytHit.trackId] = ytHit
            libraryRepository.upsertTrack(ytHit)
            if (appSettings.autoRadioEnabled.value) {
                enqueueRadioContinuation(ytHit.sourceItemId)
            }
            return MediaSession.MediaItemsWithStartPosition(
                listOf(browseTreeBuilder.trackToPlayableMediaItem(ytHit)),
                0,
                0L
            )
        }

        return MediaSession.MediaItemsWithStartPosition(emptyList(), 0, 0L)
    }

    private fun cancelPendingRadio() {
        queueGeneration.incrementAndGet()
        radioJob?.cancel()
        radioJob = null
    }

    private fun enqueueRadioContinuation(seedVideoId: String) {
        radioJob?.cancel()
        val gen = queueGeneration.incrementAndGet()
        radioJob = serviceScope.launch {
            val radioTracks = runCatching { innerTubeClient.fetchRadioQueue(seedVideoId, limit = 30) }
                .onFailure { AppLogger.w(TAG, "Radio queue fetch failed for $seedVideoId", it) }
                .getOrDefault(emptyList())
            if (radioTracks.isEmpty() || queueGeneration.get() != gen) return@launch
            radioTracks.forEach { ephemeralTrackCache[it.trackId] = it }
            val items = radioTracks.map { browseTreeBuilder.trackToPlayableMediaItem(it) }
            withContext(Dispatchers.Main) {
                if (queueGeneration.get() != gen) return@withContext
                val existingIds = (0 until player.mediaItemCount).map {
                    player.getMediaItemAt(it).localConfiguration?.customCacheKey ?: player.getMediaItemAt(it).mediaId
                }.toSet()
                val newItems = items.filter { (it.localConfiguration?.customCacheKey ?: it.mediaId) !in existingIds }
                if (newItems.isNotEmpty()) {
                    player.addMediaItems(newItems)
                    AppLogger.i(TAG, "Appended ${newItems.size} radio tracks for $seedVideoId (gen=$gen)")
                }
            }
        }
    }

    private suspend fun resolveSingleBrowseItem(mediaId: String): MediaItem? {
        if (mediaId.startsWith("yt_") || mediaId.startsWith("jf_")) {
            val track = ephemeralTrackCache[mediaId] ?: libraryRepository.getTrackById(mediaId)
            return track?.let { browseTreeBuilder.trackToPlayableMediaItem(it) }
        }
        return null
    }

    private suspend fun resolveToPlayableItem(item: MediaItem): MediaItem? {
        if (item.localConfiguration != null && item.localConfiguration?.uri?.scheme == AUTOBEATS_SCHEME) {
            return item
        }
        val track = resolveToDomainTrack(item.localConfiguration?.customCacheKey ?: item.mediaId, item) ?: return null
        libraryRepository.upsertTrack(track)
        return browseTreeBuilder.trackToPlayableMediaItem(track)
    }

    private suspend fun resolveToDomainTrack(rawId: String, item: MediaItem): DomainTrack? {
        val normalizedId = when {
            rawId.startsWith(BrowseTreeBuilder.PREFIX_YT_SEARCH) -> "yt_${rawId.removePrefix(BrowseTreeBuilder.PREFIX_YT_SEARCH)}"
            rawId.startsWith(BrowseTreeBuilder.PREFIX_JF_SEARCH) -> "jf_${rawId.removePrefix(BrowseTreeBuilder.PREFIX_JF_SEARCH)}"
            rawId.startsWith(BrowseTreeBuilder.PREFIX_HISTORY_TRACK) -> rawId.removePrefix(BrowseTreeBuilder.PREFIX_HISTORY_TRACK)
            else -> rawId
        }
        ephemeralTrackCache[normalizedId]?.let { return it }
        libraryRepository.getTrackById(normalizedId)?.let { return it }
        return extractDomainTrack(item)
    }

    private fun extractDomainTrack(item: MediaItem): DomainTrack? {
        val extras = item.mediaMetadata.extras
        val trackId = extras?.getString(BrowseTreeBuilder.EXTRA_TRACK_ID)
            ?.takeIf { it.isNotBlank() }
            ?: item.localConfiguration?.customCacheKey?.takeIf { it.isNotBlank() }
            ?: item.mediaId.takeIf { it.startsWith("yt_") || it.startsWith("jf_") }
            ?: return null
        val source = when {
            trackId.startsWith("jf_") -> TrackSource.JELLYFIN
            else -> TrackSource.YOUTUBE
        }
        val sourceItemId = extras?.getString(BrowseTreeBuilder.EXTRA_SOURCE_ITEM_ID)
            ?.takeIf { it.isNotBlank() }
            ?: trackId.removePrefix("yt_").removePrefix("jf_")
        val title = item.mediaMetadata.title?.toString()?.takeIf { it.isNotBlank() } ?: return null
        val artist = item.mediaMetadata.artist?.toString().orEmpty().ifBlank { "AutoBeats" }
        val album = item.mediaMetadata.albumTitle?.toString()
        val thumb = extras?.getString(BrowseTreeBuilder.EXTRA_THUMBNAIL_URL)?.takeIf { it.isNotBlank() }
        val dur = extras?.getLong(BrowseTreeBuilder.EXTRA_DURATION_MS, 0L)
            ?: item.mediaMetadata.durationMs ?: 0L

        return DomainTrack(
            trackId = trackId,
            source = source,
            sourceItemId = sourceItemId,
            title = title,
            artist = artist,
            album = album,
            durationMs = dur,
            thumbnailUrl = thumb
        )
    }

    private suspend fun refreshCustomLayout() {
        val targetId = appSettings.quickSavePlaylistId.value
        val targetPlaylist = if (targetId > 0L) libraryRepository.getPlaylistById(targetId) else null
        val targetName = targetPlaylist?.title ?: "Favoriten"
        val currentTrackId = withContext(Dispatchers.Main) {
            player.currentMediaItem?.let { it.localConfiguration?.customCacheKey ?: it.mediaId }
        }
        val isSaved = if (targetId > 0L && !currentTrackId.isNullOrBlank()) {
            libraryRepository.isTrackInPlaylist(targetId, currentTrackId)
        } else {
            false
        }
        withContext(Dispatchers.Main) {
            mediaLibrarySession?.setCustomLayout(buildCustomLayout(isSaved, targetName))
        }
    }

    private fun buildCustomLayout(isSaved: Boolean, targetName: String): ImmutableList<CommandButton> {
        val shuffleEnabled = if (::player.isInitialized) player.shuffleModeEnabled else false
        val shuffleBtn = CommandButton.Builder()
            .setSessionCommand(COMMAND_TOGGLE_SHUFFLE)
            .setDisplayName(if (shuffleEnabled) "Shuffle an" else "Shuffle aus")
            .setIconResId(if (shuffleEnabled) R.drawable.ic_shuffle_on else R.drawable.ic_shuffle_off)
            .build()

        val saveBtn = CommandButton.Builder()
            .setSessionCommand(COMMAND_TOGGLE_QUICKSAVE)
            .setDisplayName(if (isSaved) "In $targetName" else "Zu $targetName")
            .setIconResId(if (isSaved) R.drawable.ic_heart_filled else R.drawable.ic_heart_outline)
            .build()

        return ImmutableList.of(saveBtn, shuffleBtn)
    }

    private suspend fun restoreLastQueueSnapshot() {
        val snapshot = appSettings.loadQueueSnapshot() ?: return
        val tracks = libraryRepository.getTracksByIds(snapshot.trackIds)
        if (tracks.isEmpty()) return
        val mediaItems = tracks.map { browseTreeBuilder.trackToPlayableMediaItem(it) }
        val safeIdx = snapshot.currentIndex.coerceIn(0, mediaItems.lastIndex)
        withContext(Dispatchers.Main) {
            if (player.mediaItemCount == 0) {
                player.setMediaItems(mediaItems, safeIdx, snapshot.positionMs)
                player.shuffleModeEnabled = snapshot.shuffleEnabled
                player.prepare()
                player.playWhenReady = false
            }
        }
    }

    private fun persistQueueSnapshot() {
        if (!::player.isInitialized || player.mediaItemCount == 0) return
        val ids = (0 until player.mediaItemCount).mapNotNull { idx ->
            player.getMediaItemAt(idx).localConfiguration?.customCacheKey ?: player.getMediaItemAt(idx).mediaId.takeIf { it.isNotBlank() }
        }
        if (ids.isEmpty()) return
        appSettings.saveQueueSnapshot(
            QueueSnapshot(
                trackIds = ids,
                currentIndex = player.currentMediaItemIndex.coerceIn(0, ids.lastIndex),
                positionMs = player.currentPosition.coerceAtLeast(0L),
                shuffleEnabled = player.shuffleModeEnabled
            )
        )
    }

    private fun isAutoClient(pkg: String): Boolean =
        pkg.contains("gearhead") || pkg.contains("projection.gearhead") || pkg.contains("car")

    private fun ensureNotificationChannel() {
        val nm = getSystemService(NotificationManager::class.java) ?: return
        val channel = NotificationChannel(
            CHANNEL_ID,
            getString(R.string.notification_channel_name),
            NotificationManager.IMPORTANCE_LOW
        ).apply {
            description = getString(R.string.notification_channel_desc)
            setShowBadge(false)
        }
        nm.createNotificationChannel(channel)
    }

    companion object {
        private const val TAG = "PlaybackService"
        private const val CHANNEL_ID = "autobeats_playback"
        private const val MAX_STREAM_RETRIES = 2

        const val CMD_TOGGLE_SHUFFLE = "app.olus.ytmusic.autolauncher.CMD_TOGGLE_SHUFFLE"
        const val CMD_TOGGLE_QUICKSAVE = "app.olus.ytmusic.autolauncher.CMD_TOGGLE_QUICKSAVE"
        const val CMD_START_RADIO = "app.olus.ytmusic.autolauncher.CMD_START_RADIO"

        val COMMAND_TOGGLE_SHUFFLE = SessionCommand(CMD_TOGGLE_SHUFFLE, Bundle.EMPTY)
        val COMMAND_TOGGLE_QUICKSAVE = SessionCommand(CMD_TOGGLE_QUICKSAVE, Bundle.EMPTY)
        val COMMAND_START_RADIO = SessionCommand(CMD_START_RADIO, Bundle.EMPTY)
    }
}
