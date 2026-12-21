package app.olus.ytmusic.autolauncher.media

import android.content.Context
import android.net.Uri
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.util.UnstableApi
import androidx.media3.database.StandaloneDatabaseProvider
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.ResolvingDataSource
import androidx.media3.datasource.cache.CacheDataSource
import androidx.media3.datasource.cache.CacheWriter
import androidx.media3.datasource.cache.LeastRecentlyUsedCacheEvictor
import androidx.media3.datasource.cache.SimpleCache
import androidx.media3.datasource.okhttp.OkHttpDataSource
import app.olus.ytmusic.autolauncher.core.logging.AppLogger
import app.olus.ytmusic.autolauncher.data.preferences.AppSettings
import app.olus.ytmusic.autolauncher.data.remote.extractor.StreamResolver
import app.olus.ytmusic.autolauncher.data.remote.jellyfin.JellyfinClient
import app.olus.ytmusic.autolauncher.data.repository.LibraryRepository
import app.olus.ytmusic.autolauncher.domain.model.PlaylistDownloadProgress
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import okhttp3.OkHttpClient
import java.io.File
import java.io.IOException
import javax.inject.Inject
import javax.inject.Singleton

const val AUTOBEATS_SCHEME = "autobeats"

fun buildInternalTrackUri(trackId: String): Uri =
    Uri.parse("$AUTOBEATS_SCHEME://track/$trackId")

@OptIn(UnstableApi::class)
@Singleton
class AudioCacheHolder @Inject constructor(
    @ApplicationContext private val context: Context,
    private val appSettings: AppSettings
) {
    private val lock = Any()
    private var cache: SimpleCache? = null
    private var currentLimitBytes: Long = 0L

    private val cacheDir: File
        get() = File(context.filesDir, "audio_cache_v3")

    fun getCache(): SimpleCache {
        val targetBytes = appSettings.audioCacheSizeMb.value.coerceAtLeast(250L) * 1024L * 1024L
        synchronized(lock) {
            val existing = cache
            if (existing != null && currentLimitBytes == targetBytes) return existing
            if (existing != null && currentLimitBytes != targetBytes) {
                runCatching { existing.release() }
                cache = null
            }
            val dbProvider = StandaloneDatabaseProvider(context)
            val created = try {
                SimpleCache(cacheDir, LeastRecentlyUsedCacheEvictor(targetBytes), dbProvider)
            } catch (e: Exception) {
                AppLogger.e(TAG, "SimpleCache init failed, recreating directory", e)
                cacheDir.deleteRecursively()
                SimpleCache(cacheDir, LeastRecentlyUsedCacheEvictor(targetBytes), dbProvider)
            }
            cache = created
            currentLimitBytes = targetBytes
            return created
        }
    }

    fun getCacheUsageBytes(): Long = synchronized(lock) {
        cache?.cacheSpace ?: directorySize(cacheDir)
    }

    fun isTrackCached(trackId: String): Boolean = runCatching {
        getCache().getCachedBytes(trackId, 0L, C.LENGTH_UNSET.toLong()) > 0L
    }.getOrDefault(false)

    fun removeTrack(trackId: String) {
        runCatching { getCache().removeResource(trackId) }
            .onFailure { AppLogger.w(TAG, "Failed to remove cached track $trackId", it) }
    }

    fun clearAll() = synchronized(lock) {
        runCatching { cache?.release() }
        cache = null
        currentLimitBytes = 0L
        cacheDir.deleteRecursively()
    }

    private fun directorySize(dir: File): Long {
        if (!dir.exists()) return 0L
        return dir.walkTopDown().filter { it.isFile }.sumOf { it.length() }
    }

    companion object {
        private const val TAG = "AudioCacheHolder"
    }
}

@OptIn(UnstableApi::class)
@Singleton
class ResolvingAudioSource @Inject constructor(
    private val okHttpClient: OkHttpClient,
    private val streamResolver: StreamResolver,
    private val jellyfinClient: JellyfinClient,
    private val audioCacheHolder: AudioCacheHolder
) {
    fun createDataSourceFactory(): CacheDataSource.Factory {
        val httpFactory = OkHttpDataSource.Factory(okHttpClient)
            .setDefaultRequestProperties(mapOf("User-Agent" to "AutoBeats/3.0"))

        val resolvingFactory = ResolvingDataSource.Factory(httpFactory) { spec ->
            if (spec.uri.scheme != AUTOBEATS_SCHEME) {
                return@Factory spec
            }
            val trackId = spec.uri.lastPathSegment
                ?: throw IOException("Ungültige Track-URI: ${spec.uri}")

            when {
                trackId.startsWith("yt_") -> {
                    val videoId = trackId.removePrefix("yt_")
                    val resolved = streamResolver.resolveBlocking(videoId)
                    spec.buildUpon()
                        .setUri(Uri.parse(resolved.url))
                        .setKey(trackId)
                        .setHttpRequestHeaders(resolved.headers)
                        .build()
                }
                trackId.startsWith("jf_") -> {
                    val itemId = trackId.removePrefix("jf_")
                    val jfSpec = jellyfinClient.getStreamSpec(itemId)
                    spec.buildUpon()
                        .setUri(Uri.parse(jfSpec.url))
                        .setKey(trackId)
                        .setHttpRequestHeaders(jfSpec.headers)
                        .build()
                }
                else -> throw IOException("Unbekannte Track-Quelle: $trackId")
            }
        }

        return CacheDataSource.Factory()
            .setCache(audioCacheHolder.getCache())
            .setUpstreamDataSourceFactory(resolvingFactory)
            .setCacheKeyFactory { spec ->
                spec.key ?: spec.uri.lastPathSegment ?: spec.uri.toString()
            }
            .setFlags(CacheDataSource.FLAG_IGNORE_CACHE_ON_ERROR)
    }
}

@OptIn(UnstableApi::class)
@Singleton
class OfflineDownloadManager @Inject constructor(
    private val libraryRepository: LibraryRepository,
    private val audioCacheHolder: AudioCacheHolder,
    private val resolvingAudioSource: ResolvingAudioSource
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val activeJobs = mutableMapOf<Long, Job>()
    private val concurrency = Semaphore(2)

    private val _downloadStates = MutableStateFlow<Map<Long, PlaylistDownloadProgress>>(emptyMap())
    val downloadStates: StateFlow<Map<Long, PlaylistDownloadProgress>> = _downloadStates.asStateFlow()

    fun refreshPlaylistStatus(playlistId: Long) {
        scope.launch {
            val items = libraryRepository.getPlaylistTracksOnce(playlistId)
            val cachedCount = items.count { audioCacheHolder.isTrackCached(it.track.trackId) }
            val current = _downloadStates.value[playlistId]
            if (current?.isDownloading == true) return@launch
            _downloadStates.update {
                it + (playlistId to PlaylistDownloadProgress(
                    playlistId = playlistId,
                    cachedTracks = cachedCount,
                    totalTracks = items.size,
                    isDownloading = false
                ))
            }
        }
    }

    fun downloadPlaylist(playlistId: Long) {
        if (activeJobs[playlistId]?.isActive == true) return
        val job = scope.launch {
            libraryRepository.setOfflinePinned(playlistId, true)
            val items = libraryRepository.getPlaylistTracksOnce(playlistId)
            if (items.isEmpty()) {
                _downloadStates.update {
                    it + (playlistId to PlaylistDownloadProgress(playlistId, 0, 0, false))
                }
                return@launch
            }

            var cachedCount = items.count { audioCacheHolder.isTrackCached(it.track.trackId) }
            var failedCount = 0
            _downloadStates.update {
                it + (playlistId to PlaylistDownloadProgress(playlistId, cachedCount, items.size, true, 0))
            }

            val cacheDsFactory = resolvingAudioSource.createDataSourceFactory()
            items.forEach { item ->
                val trackId = item.track.trackId
                if (audioCacheHolder.isTrackCached(trackId)) return@forEach

                concurrency.withPermit {
                    try {
                        val ds = cacheDsFactory.createDataSource()
                        val dataSpec = DataSpec.Builder()
                            .setUri(buildInternalTrackUri(trackId))
                            .setKey(trackId)
                            .build()
                        CacheWriter(ds, dataSpec, null, null).cache()
                        cachedCount++
                    } catch (e: Exception) {
                        AppLogger.w(TAG, "Offline download failed for $trackId", e)
                        failedCount++
                    }
                    _downloadStates.update {
                        it + (playlistId to PlaylistDownloadProgress(
                            playlistId = playlistId,
                            cachedTracks = cachedCount,
                            totalTracks = items.size,
                            isDownloading = true,
                            failedTracks = failedCount
                        ))
                    }
                }
            }

            _downloadStates.update {
                it + (playlistId to PlaylistDownloadProgress(
                    playlistId = playlistId,
                    cachedTracks = cachedCount,
                    totalTracks = items.size,
                    isDownloading = false,
                    failedTracks = failedCount
                ))
            }
        }
        activeJobs[playlistId] = job
    }

    fun cancelAndUnpin(playlistId: Long) {
        activeJobs.remove(playlistId)?.cancel()
        scope.launch {
            libraryRepository.setOfflinePinned(playlistId, false)
            refreshPlaylistStatus(playlistId)
        }
    }

    companion object {
        private const val TAG = "OfflineDownloadManager"
    }
}
