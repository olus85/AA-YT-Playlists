package app.olus.ytmusic.autolauncher.media

import android.content.ComponentName
import android.content.Context
import android.os.Bundle
import androidx.annotation.OptIn
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import app.olus.ytmusic.autolauncher.core.logging.AppLogger
import app.olus.ytmusic.autolauncher.data.preferences.AppSettings
import app.olus.ytmusic.autolauncher.data.remote.innertube.InnerTubeClient
import app.olus.ytmusic.autolauncher.data.repository.LibraryRepository
import app.olus.ytmusic.autolauncher.domain.model.DomainTrack
import app.olus.ytmusic.autolauncher.domain.model.TrackSource
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.guava.await
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import javax.inject.Inject
import javax.inject.Singleton

data class NowPlayingUiState(
    val currentTrack: DomainTrack? = null,
    val queue: List<DomainTrack> = emptyList(),
    val currentIndex: Int = -1,
    val isPlaying: Boolean = false,
    val isBuffering: Boolean = false,
    val positionMs: Long = 0L,
    val durationMs: Long = 0L,
    val shuffleEnabled: Boolean = false,
    val repeatMode: Int = Player.REPEAT_MODE_OFF
) {
    val progress: Float
        get() = if (durationMs <= 0L) 0f else (positionMs.toFloat() / durationMs).coerceIn(0f, 1f)
}

@OptIn(UnstableApi::class)
@Singleton
class PlayerController @Inject constructor(
    @ApplicationContext private val context: Context,
    private val browseTreeBuilder: BrowseTreeBuilder,
    private val libraryRepository: LibraryRepository,
    private val innerTubeClient: InnerTubeClient,
    private val appSettings: AppSettings
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var controller: MediaController? = null
    private var connectJob: Job? = null
    private var progressJob: Job? = null

    private val _state = MutableStateFlow(NowPlayingUiState())
    val state: StateFlow<NowPlayingUiState> = _state.asStateFlow()

    fun ensureConnected() {
        if (controller != null || connectJob?.isActive == true) return
        connectJob = scope.launch {
            try {
                val token = SessionToken(context, ComponentName(context, PlaybackService::class.java))
                val built = MediaController.Builder(context, token).buildAsync().await()
                controller = built
                built.addListener(playerListener)
                syncState()
                startProgressTicker()
                AppLogger.i(TAG, "PlayerController connected to PlaybackService")
            } catch (e: Exception) {
                AppLogger.e(TAG, "Failed connecting MediaController", e)
            }
        }
    }

    private suspend fun awaitController(): MediaController? {
        controller?.let { return it }
        ensureConnected()
        connectJob?.join()
        return controller
    }

    fun playPlaylist(playlistId: Long, startIndex: Int = 0, shuffle: Boolean = false) {
        scope.launch {
            val ctrl = awaitController() ?: return@launch
            val entries = withContext(Dispatchers.IO) { libraryRepository.getPlaylistTracksOnce(playlistId) }
            if (entries.isEmpty()) return@launch
            val ordered = if (shuffle) entries.shuffled() else entries
            val mediaItems = ordered.map { browseTreeBuilder.trackToPlayableMediaItem(it.track) }
            val safeStart = if (shuffle) 0 else startIndex.coerceIn(0, mediaItems.lastIndex)
            ctrl.setMediaItems(mediaItems, safeStart, 0L)
            ctrl.shuffleModeEnabled = shuffle
            ctrl.prepare()
            ctrl.play()
        }
    }

    fun playPlaylistFromTrack(playlistId: Long, trackId: String) {
        scope.launch {
            val ctrl = awaitController() ?: return@launch
            val entries = withContext(Dispatchers.IO) { libraryRepository.getPlaylistTracksOnce(playlistId) }
            if (entries.isEmpty()) return@launch
            val startIndex = entries.indexOfFirst { it.track.trackId == trackId }.coerceAtLeast(0)
            val mediaItems = entries.map { browseTreeBuilder.trackToPlayableMediaItem(it.track) }
            ctrl.setMediaItems(mediaItems, startIndex, 0L)
            ctrl.shuffleModeEnabled = false
            ctrl.prepare()
            ctrl.play()
        }
    }

    fun playTracks(tracks: List<DomainTrack>, startIndex: Int = 0, shuffle: Boolean = false) {
        if (tracks.isEmpty()) return
        scope.launch {
            val ctrl = awaitController() ?: return@launch
            withContext(Dispatchers.IO) {
                tracks.forEach { libraryRepository.upsertTrack(it) }
            }
            val ordered = if (shuffle) tracks.shuffled() else tracks
            val items = ordered.map { browseTreeBuilder.trackToPlayableMediaItem(it) }
            val idx = if (shuffle) 0 else startIndex.coerceIn(0, items.lastIndex)
            ctrl.setMediaItems(items, idx, 0L)
            ctrl.shuffleModeEnabled = shuffle
            ctrl.prepare()
            ctrl.play()
        }
    }

    fun playTrackWithRadio(track: DomainTrack) {
        scope.launch {
            val ctrl = awaitController() ?: return@launch
            withContext(Dispatchers.IO) { libraryRepository.upsertTrack(track) }
            val item = browseTreeBuilder.trackToPlayableMediaItem(track)
            ctrl.setMediaItems(listOf(item), 0, 0L)
            ctrl.shuffleModeEnabled = false
            ctrl.prepare()
            ctrl.play()

            if (track.source == TrackSource.YOUTUBE && appSettings.autoRadioEnabled.value) {
                ctrl.sendCustomCommand(PlaybackService.COMMAND_START_RADIO, Bundle.EMPTY)
            }
        }
    }

    fun startRadioForCurrent() {
        val current = _state.value.currentTrack ?: return
        if (current.source != TrackSource.YOUTUBE) return
        scope.launch {
            val radio = withContext(Dispatchers.IO) {
                runCatching { innerTubeClient.fetchRadioQueue(current.sourceItemId, limit = 30) }
                    .getOrDefault(emptyList())
            }
            if (radio.isEmpty()) return@launch
            val ctrl = awaitController() ?: return@launch
            val existingIds = (0 until ctrl.mediaItemCount).map {
                ctrl.getMediaItemAt(it).localConfiguration?.customCacheKey ?: ctrl.getMediaItemAt(it).mediaId
            }.toSet()
            val newItems = radio.filter { it.trackId !in existingIds }.map {
                browseTreeBuilder.trackToPlayableMediaItem(it)
            }
            if (newItems.isNotEmpty()) ctrl.addMediaItems(newItems)
        }
    }

    fun playNext(track: DomainTrack) {
        scope.launch {
            val ctrl = awaitController() ?: return@launch
            withContext(Dispatchers.IO) { libraryRepository.upsertTrack(track) }
            val item = browseTreeBuilder.trackToPlayableMediaItem(track)
            if (ctrl.mediaItemCount == 0) {
                ctrl.setMediaItems(listOf(item), 0, 0L)
                ctrl.prepare()
                ctrl.play()
            } else {
                ctrl.addMediaItem((ctrl.currentMediaItemIndex + 1).coerceAtMost(ctrl.mediaItemCount), item)
            }
        }
    }

    fun addToQueue(track: DomainTrack) {
        scope.launch {
            val ctrl = awaitController() ?: return@launch
            withContext(Dispatchers.IO) { libraryRepository.upsertTrack(track) }
            val item = browseTreeBuilder.trackToPlayableMediaItem(track)
            if (ctrl.mediaItemCount == 0) {
                ctrl.setMediaItems(listOf(item), 0, 0L)
                ctrl.prepare()
                ctrl.play()
            } else {
                ctrl.addMediaItem(item)
            }
        }
    }

    fun addTracksToQueue(tracks: List<DomainTrack>) {
        if (tracks.isEmpty()) return
        scope.launch {
            val ctrl = awaitController() ?: return@launch
            withContext(Dispatchers.IO) { tracks.forEach { libraryRepository.upsertTrack(it) } }
            val items = tracks.map { browseTreeBuilder.trackToPlayableMediaItem(it) }
            if (ctrl.mediaItemCount == 0) {
                ctrl.setMediaItems(items, 0, 0L)
                ctrl.prepare()
                ctrl.play()
            } else {
                ctrl.addMediaItems(items)
            }
        }
    }

    fun skipToQueueIndex(index: Int) {
        val ctrl = controller ?: return
        if (index in 0 until ctrl.mediaItemCount) {
            ctrl.seekToDefaultPosition(index)
            ctrl.play()
        }
    }

    fun moveQueueItem(fromIndex: Int, toIndex: Int) {
        val ctrl = controller ?: return
        if (fromIndex in 0 until ctrl.mediaItemCount && toIndex in 0 until ctrl.mediaItemCount && fromIndex != toIndex) {
            ctrl.moveMediaItem(fromIndex, toIndex)
            syncState()
        }
    }

    fun removeQueueItem(index: Int) {
        val ctrl = controller ?: return
        if (index in 0 until ctrl.mediaItemCount) {
            ctrl.removeMediaItem(index)
            syncState()
        }
    }

    fun togglePlayPause() {
        val ctrl = controller ?: return
        if (ctrl.isPlaying) {
            ctrl.pause()
        } else {
            if (ctrl.playbackState == Player.STATE_IDLE) ctrl.prepare()
            ctrl.play()
        }
    }

    fun skipNext() {
        controller?.seekToNextMediaItem()
    }

    fun skipPrevious() {
        val ctrl = controller ?: return
        if (ctrl.currentPosition > 3500L) ctrl.seekTo(0L) else ctrl.seekToPreviousMediaItem()
    }

    fun seekTo(positionMs: Long) {
        controller?.seekTo(positionMs.coerceAtLeast(0L))
        _state.value = _state.value.copy(positionMs = positionMs.coerceAtLeast(0L))
    }

    fun toggleShuffle() {
        val ctrl = controller ?: return
        ctrl.shuffleModeEnabled = !ctrl.shuffleModeEnabled
        syncState()
    }

    fun cycleRepeat() {
        val ctrl = controller ?: return
        ctrl.repeatMode = when (ctrl.repeatMode) {
            Player.REPEAT_MODE_OFF -> Player.REPEAT_MODE_ALL
            Player.REPEAT_MODE_ALL -> Player.REPEAT_MODE_ONE
            else -> Player.REPEAT_MODE_OFF
        }
        syncState()
    }

    private val playerListener = object : Player.Listener {
        override fun onEvents(player: Player, events: Player.Events) {
            syncState()
        }
    }

    private fun startProgressTicker() {
        progressJob?.cancel()
        progressJob = scope.launch {
            while (isActive) {
                val ctrl = controller
                if (ctrl != null && ctrl.isPlaying) {
                    val dur = ctrl.duration.takeIf { it > 0L } ?: _state.value.durationMs
                    _state.value = _state.value.copy(
                        positionMs = ctrl.currentPosition.coerceAtLeast(0L),
                        durationMs = dur
                    )
                }
                delay(500L)
            }
        }
    }

    private fun syncState() {
        val ctrl = controller ?: return
        val queue = (0 until ctrl.mediaItemCount).mapNotNull { i ->
            mediaItemToTrack(ctrl.getMediaItemAt(i))
        }
        val currentIdx = ctrl.currentMediaItemIndex.takeIf { it in queue.indices } ?: -1
        val currentTrack = queue.getOrNull(currentIdx)
        val dur = ctrl.duration.takeIf { it > 0L } ?: currentTrack?.durationMs ?: 0L

        _state.value = NowPlayingUiState(
            currentTrack = currentTrack,
            queue = queue,
            currentIndex = currentIdx,
            isPlaying = ctrl.isPlaying,
            isBuffering = ctrl.playbackState == Player.STATE_BUFFERING,
            positionMs = ctrl.currentPosition.coerceAtLeast(0L),
            durationMs = dur,
            shuffleEnabled = ctrl.shuffleModeEnabled,
            repeatMode = ctrl.repeatMode
        )
    }

    private fun mediaItemToTrack(item: MediaItem): DomainTrack? {
        val extras = item.mediaMetadata.extras
        val trackId = extras?.getString(BrowseTreeBuilder.EXTRA_TRACK_ID)
            ?.takeIf { it.isNotBlank() }
            ?: item.localConfiguration?.customCacheKey?.takeIf { it.isNotBlank() }
            ?: item.mediaId.takeIf { it.isNotBlank() }
            ?: return null
        val source = if (trackId.startsWith("jf_")) TrackSource.JELLYFIN else TrackSource.YOUTUBE
        val sourceItemId = extras?.getString(BrowseTreeBuilder.EXTRA_SOURCE_ITEM_ID)
            ?.takeIf { it.isNotBlank() }
            ?: trackId.removePrefix("yt_").removePrefix("jf_")
        val thumb = extras?.getString(BrowseTreeBuilder.EXTRA_THUMBNAIL_URL)?.takeIf { it.isNotBlank() }
            ?: item.mediaMetadata.artworkUri?.toString()
        val dur = extras?.getLong(BrowseTreeBuilder.EXTRA_DURATION_MS, 0L)
            ?: item.mediaMetadata.durationMs ?: 0L

        return DomainTrack(
            trackId = trackId,
            source = source,
            sourceItemId = sourceItemId,
            title = item.mediaMetadata.title?.toString().orEmpty().ifBlank { "Unbekannt" },
            artist = item.mediaMetadata.artist?.toString().orEmpty().ifBlank { "AutoBeats" },
            album = item.mediaMetadata.albumTitle?.toString(),
            durationMs = dur,
            thumbnailUrl = thumb
        )
    }

    companion object {
        private const val TAG = "PlayerController"
    }
}
