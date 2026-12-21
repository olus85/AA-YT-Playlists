package app.olus.ytmusic.autolauncher.data.repository

import app.olus.ytmusic.autolauncher.core.logging.AppLogger
import app.olus.ytmusic.autolauncher.core.util.SearchQueryNormalizer
import app.olus.ytmusic.autolauncher.data.local.dao.HistoryDao
import app.olus.ytmusic.autolauncher.data.local.dao.LibraryDao
import app.olus.ytmusic.autolauncher.data.local.dao.PlaylistTrackJoinedRow
import app.olus.ytmusic.autolauncher.data.local.entity.PlaybackHistoryEntity
import app.olus.ytmusic.autolauncher.data.local.entity.PlaylistEntity
import app.olus.ytmusic.autolauncher.data.local.entity.PlaylistTrackEntity
import app.olus.ytmusic.autolauncher.data.local.entity.SearchHistoryEntity
import app.olus.ytmusic.autolauncher.data.local.entity.TrackEntity
import app.olus.ytmusic.autolauncher.data.preferences.AppSettings
import app.olus.ytmusic.autolauncher.data.remote.innertube.InnerTubeClient
import app.olus.ytmusic.autolauncher.data.remote.jellyfin.JellyfinClient
import app.olus.ytmusic.autolauncher.domain.model.DomainTrack
import app.olus.ytmusic.autolauncher.domain.model.PlaylistSourceType
import app.olus.ytmusic.autolauncher.domain.model.PlaylistSummary
import app.olus.ytmusic.autolauncher.domain.model.PlaylistTrackItem
import app.olus.ytmusic.autolauncher.domain.model.RemoteCollectionSummary
import app.olus.ytmusic.autolauncher.domain.model.TrackSource
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class LibraryRepository @Inject constructor(
    private val libraryDao: LibraryDao,
    private val historyDao: HistoryDao,
    private val appSettings: AppSettings,
    private val innerTubeClient: InnerTubeClient,
    private val jellyfinClient: JellyfinClient
) {

    fun observePlaylists(): Flow<List<PlaylistSummary>> = combine(
        libraryDao.observePlaylistsWithStats(),
        libraryDao.observeAllPlaylistThumbs()
    ) { stats, thumbs ->
        val thumbsMap = thumbs.groupBy { it.playlistId }
            .mapValues { (_, list) -> list.map { it.thumbnailUrl }.distinct().take(4) }

        stats.map { row ->
            PlaylistSummary(
                id = row.id,
                title = row.title,
                description = row.description,
                customCoverUrl = row.customCoverUrl,
                coverVersion = row.coverVersion,
                sourceType = PlaylistSourceType.fromValue(row.sourceType),
                remotePlaylistId = row.remotePlaylistId,
                remoteUrl = row.remoteUrl,
                isSystemFavorites = row.isSystemFavorites,
                isOfflinePinned = row.isOfflinePinned,
                sortOrder = row.sortOrder,
                trackCount = row.trackCount,
                totalDurationMs = row.totalDurationMs,
                mosaicThumbnails = thumbsMap[row.id].orEmpty(),
                updatedAt = row.updatedAt
            )
        }
    }

    suspend fun getPlaylistsOnce(): List<PlaylistSummary> = withContext(Dispatchers.IO) {
        libraryDao.getPlaylistsWithStatsOnce().map { row ->
            val thumbs = libraryDao.getTopThumbnailsForPlaylist(row.id).distinct().take(4)
            PlaylistSummary(
                id = row.id,
                title = row.title,
                description = row.description,
                customCoverUrl = row.customCoverUrl,
                coverVersion = row.coverVersion,
                sourceType = PlaylistSourceType.fromValue(row.sourceType),
                remotePlaylistId = row.remotePlaylistId,
                remoteUrl = row.remoteUrl,
                isSystemFavorites = row.isSystemFavorites,
                isOfflinePinned = row.isOfflinePinned,
                sortOrder = row.sortOrder,
                trackCount = row.trackCount,
                totalDurationMs = row.totalDurationMs,
                mosaicThumbnails = thumbs,
                updatedAt = row.updatedAt
            )
        }
    }

    fun observePlaylist(playlistId: Long): Flow<PlaylistEntity?> =
        libraryDao.observePlaylistById(playlistId)

    suspend fun getPlaylistById(playlistId: Long): PlaylistEntity? =
        libraryDao.getPlaylistById(playlistId)

    fun observePlaylistTracks(playlistId: Long): Flow<List<PlaylistTrackItem>> =
        libraryDao.observePlaylistTracks(playlistId).map { rows -> rows.map { it.toDomain() } }

    suspend fun getPlaylistTracksOnce(playlistId: Long): List<PlaylistTrackItem> =
        libraryDao.getPlaylistTracksOnce(playlistId).map { it.toDomain() }

    fun observeTrackToPlaylistIds(): Flow<Map<String, Set<Long>>> =
        libraryDao.observeAllPlaylistTrackPairs().map { pairs ->
            pairs.groupBy { it.trackId }.mapValues { (_, list) -> list.mapTo(mutableSetOf()) { it.playlistId } }
        }

    fun observeRecentTracks(limit: Int = 40): Flow<List<DomainTrack>> =
        historyDao.observeRecentTracks(limit).map { list -> list.map { it.toDomain() } }

    suspend fun getRecentTracksOnce(limit: Int = 40): List<DomainTrack> =
        historyDao.getRecentTracksOnce(limit).map { it.toDomain() }

    fun observeSearchHistory(): Flow<List<String>> =
        historyDao.observeSearchHistory(15).map { list -> list.map { it.query } }

    suspend fun ensureDefaultQuickSavePlaylist(): Long = withContext(Dispatchers.IO) {
        val configuredId = appSettings.quickSavePlaylistId.value
        if (configuredId > 0L && libraryDao.getPlaylistById(configuredId) != null) {
            return@withContext configuredId
        }
        val existingFav = libraryDao.getSystemFavoritesPlaylist()
        val targetId = if (existingFav != null) {
            existingFav.id
        } else {
            val sortOrder = libraryDao.getNextPlaylistSortOrder()
            libraryDao.insertPlaylist(
                PlaylistEntity(
                    title = "Favoriten",
                    description = "Deine gespeicherten Songs",
                    sourceType = PlaylistSourceType.LOCAL.value,
                    isSystemFavorites = true,
                    sortOrder = sortOrder
                )
            )
        }
        appSettings.setQuickSavePlaylistId(targetId)
        targetId
    }

    suspend fun createPlaylist(title: String, description: String = ""): Long = withContext(Dispatchers.IO) {
        val order = libraryDao.getNextPlaylistSortOrder()
        libraryDao.insertPlaylist(
            PlaylistEntity(
                title = title.trim().ifBlank { "Neue Playlist" },
                description = description.trim(),
                sourceType = PlaylistSourceType.LOCAL.value,
                sortOrder = order
            )
        )
    }

    suspend fun updatePlaylistMeta(
        playlistId: Long,
        title: String,
        description: String,
        customCoverUrl: String?
    ) = withContext(Dispatchers.IO) {
        val existing = libraryDao.getPlaylistById(playlistId) ?: return@withContext
        val normalizedCover = customCoverUrl?.trim()?.takeIf { it.isNotBlank() }
        val coverChanged = normalizedCover != existing.customCoverUrl
        libraryDao.updatePlaylist(
            existing.copy(
                title = title.trim().ifBlank { existing.title },
                description = description.trim(),
                customCoverUrl = normalizedCover,
                coverVersion = if (coverChanged) existing.coverVersion + 1 else existing.coverVersion,
                updatedAt = System.currentTimeMillis()
            )
        )
    }

    suspend fun reorderPlaylists(orderedIds: List<Long>) = withContext(Dispatchers.IO) {
        libraryDao.updatePlaylistsOrder(orderedIds)
    }

    suspend fun deletePlaylist(playlistId: Long) = withContext(Dispatchers.IO) {
        libraryDao.deletePlaylistById(playlistId)
        if (appSettings.quickSavePlaylistId.value == playlistId) {
            appSettings.setQuickSavePlaylistId(-1L)
            ensureDefaultQuickSavePlaylist()
        }
    }

    suspend fun setOfflinePinned(playlistId: Long, pinned: Boolean) = withContext(Dispatchers.IO) {
        libraryDao.setOfflinePinned(playlistId, pinned)
    }

    suspend fun addTracksToPlaylist(
        playlistId: Long,
        tracks: List<DomainTrack>,
        skipDuplicates: Boolean = true
    ): Int = withContext(Dispatchers.IO) {
        val added = libraryDao.addTracksToPlaylistTx(
            playlistId = playlistId,
            tracks = tracks.map { it.toEntity() },
            skipDuplicates = skipDuplicates
        )
        appSettings.setLastUsedPlaylistId(playlistId)
        added
    }

    suspend fun upsertTrack(track: DomainTrack) = withContext(Dispatchers.IO) {
        libraryDao.upsertTrack(track.toEntity())
    }

    suspend fun getTrackById(trackId: String): DomainTrack? = withContext(Dispatchers.IO) {
        libraryDao.getTrackById(trackId)?.toDomain()
    }

    suspend fun getTracksByIds(trackIds: List<String>): List<DomainTrack> = withContext(Dispatchers.IO) {
        if (trackIds.isEmpty()) return@withContext emptyList()
        val map = libraryDao.getTracksByIds(trackIds).associateBy { it.trackId }
        trackIds.mapNotNull { map[it]?.toDomain() }
    }

    suspend fun isTrackInPlaylist(playlistId: Long, trackId: String): Boolean =
        withContext(Dispatchers.IO) { libraryDao.countTrackInPlaylist(playlistId, trackId) > 0 }

    suspend fun toggleTrackInQuickSave(track: DomainTrack): Pair<Boolean, String> = withContext(Dispatchers.IO) {
        val targetId = ensureDefaultQuickSavePlaylist()
        val targetName = libraryDao.getPlaylistById(targetId)?.title ?: "Favoriten"
        libraryDao.upsertTrack(track.toEntity())
        val exists = libraryDao.countTrackInPlaylist(targetId, track.trackId) > 0
        if (exists) {
            libraryDao.deleteTrackFromPlaylist(targetId, track.trackId)
            libraryDao.bumpPlaylistVersion(targetId)
            false to targetName
        } else {
            libraryDao.addTracksToPlaylistTx(targetId, listOf(track.toEntity()), skipDuplicates = true)
            true to targetName
        }
    }

    suspend fun toggleTrackInPlaylist(playlistId: Long, track: DomainTrack): Boolean = withContext(Dispatchers.IO) {
        val exists = libraryDao.countTrackInPlaylist(playlistId, track.trackId) > 0
        if (exists) {
            libraryDao.deleteTrackFromPlaylist(playlistId, track.trackId)
            libraryDao.bumpPlaylistVersion(playlistId)
            false
        } else {
            libraryDao.addTracksToPlaylistTx(playlistId, listOf(track.toEntity()), skipDuplicates = true)
            appSettings.setLastUsedPlaylistId(playlistId)
            true
        }
    }

    suspend fun reorderPlaylistTracks(playlistId: Long, orderedEntryIds: List<Long>) =
        withContext(Dispatchers.IO) {
            libraryDao.reorderPlaylistTracksTx(playlistId, orderedEntryIds)
        }

    suspend fun sortPlaylistTracks(playlistId: Long, comparator: Comparator<PlaylistTrackItem>) =
        withContext(Dispatchers.IO) {
            val current = getPlaylistTracksOnce(playlistId)
            val sortedIds = current.sortedWith(comparator).map { it.entryId }
            libraryDao.reorderPlaylistTracksTx(playlistId, sortedIds)
        }

    suspend fun removeEntriesFromPlaylist(playlistId: Long, entryIds: List<Long>): List<PlaylistTrackEntity> =
        withContext(Dispatchers.IO) {
            val existing = libraryDao.getPlaylistTracksOnce(playlistId)
                .filter { it.entryId in entryIds }
                .map {
                    PlaylistTrackEntity(
                        entryId = 0L,
                        playlistId = it.playlistId,
                        trackId = it.trackId,
                        position = it.position,
                        addedAt = it.addedAt
                    )
                }
            libraryDao.removeEntriesAndNormalizeTx(playlistId, entryIds)
            existing
        }

    suspend fun restoreRemovedEntries(playlistId: Long, entries: List<PlaylistTrackEntity>) =
        withContext(Dispatchers.IO) {
            if (entries.isEmpty()) return@withContext
            val tracks = libraryDao.getTracksByIds(entries.map { it.trackId })
            libraryDao.addTracksToPlaylistTx(playlistId, tracks, skipDuplicates = false)
        }

    suspend fun copyTracksToPlaylist(targetPlaylistId: Long, tracks: List<DomainTrack>): Int =
        addTracksToPlaylist(targetPlaylistId, tracks, skipDuplicates = true)

    suspend fun moveEntriesToPlaylist(
        sourcePlaylistId: Long,
        targetPlaylistId: Long,
        items: List<PlaylistTrackItem>
    ): Int = withContext(Dispatchers.IO) {
        val added = addTracksToPlaylist(targetPlaylistId, items.map { it.track }, skipDuplicates = true)
        if (sourcePlaylistId != targetPlaylistId) {
            libraryDao.removeEntriesAndNormalizeTx(sourcePlaylistId, items.map { it.entryId })
        }
        added
    }

    suspend fun importYouTubePlaylistOrAlbum(
        idOrUrl: String,
        fallbackTitle: String? = null,
        fallbackThumbnailUrl: String? = null
    ): Result<Long> = withContext(Dispatchers.IO) {
        runCatching {
            val detail = innerTubeClient.fetchPlaylistOrAlbum(
                idOrUrl = idOrUrl,
                fallbackTitle = fallbackTitle,
                fallbackThumbnailUrl = fallbackThumbnailUrl
            )
            val existing = libraryDao.getPlaylistByRemoteId(detail.rawId, PlaylistSourceType.YOUTUBE.value)
            val playlistId = if (existing != null) {
                if ((existing.title.isBlank() || existing.title == "YouTube Playlist") && detail.title != "YouTube Playlist") {
                    libraryDao.updatePlaylist(
                        existing.copy(
                            title = detail.title,
                            customCoverUrl = existing.customCoverUrl ?: detail.thumbnailUrl,
                            coverVersion = existing.coverVersion + 1,
                            updatedAt = System.currentTimeMillis()
                        )
                    )
                }
                libraryDao.smartSyncRemoteTracksTx(
                    playlistId = existing.id,
                    remoteTracks = detail.tracks.map { it.toEntity() },
                    mirrorExact = false
                )
                existing.id
            } else {
                val order = libraryDao.getNextPlaylistSortOrder()
                val newId = libraryDao.insertPlaylist(
                    PlaylistEntity(
                        title = detail.title,
                        description = detail.description.ifBlank { detail.author },
                        customCoverUrl = detail.thumbnailUrl,
                        sourceType = PlaylistSourceType.YOUTUBE.value,
                        remotePlaylistId = detail.rawId,
                        remoteUrl = detail.remoteUrl,
                        sortOrder = order
                    )
                )
                libraryDao.addTracksToPlaylistTx(
                    playlistId = newId,
                    tracks = detail.tracks.map { it.toEntity() },
                    skipDuplicates = true
                )
                newId
            }
            AppLogger.i(TAG, "Imported YT collection '${detail.title}' (${detail.tracks.size} tracks)")
            playlistId
        }
    }

    suspend fun importJellyfinCollection(summary: RemoteCollectionSummary): Result<Long> =
        withContext(Dispatchers.IO) {
            runCatching {
                val tracks = jellyfinClient.getItemTracks(summary.rawId)
                val existing = libraryDao.getPlaylistByRemoteId(summary.rawId, PlaylistSourceType.JELLYFIN.value)
                val playlistId = if (existing != null) {
                    libraryDao.smartSyncRemoteTracksTx(
                        playlistId = existing.id,
                        remoteTracks = tracks.map { it.toEntity() },
                        mirrorExact = false
                    )
                    existing.id
                } else {
                    val order = libraryDao.getNextPlaylistSortOrder()
                    val newId = libraryDao.insertPlaylist(
                        PlaylistEntity(
                            title = summary.title,
                            description = summary.subtitle,
                            customCoverUrl = summary.thumbnailUrl,
                            sourceType = PlaylistSourceType.JELLYFIN.value,
                            remotePlaylistId = summary.rawId,
                            remoteUrl = null,
                            sortOrder = order
                        )
                    )
                    libraryDao.addTracksToPlaylistTx(
                        playlistId = newId,
                        tracks = tracks.map { it.toEntity() },
                        skipDuplicates = true
                    )
                    newId
                }
                AppLogger.i(TAG, "Imported Jellyfin '${summary.title}' (${tracks.size} tracks)")
                playlistId
            }
        }

    suspend fun syncRemotePlaylist(playlistId: Long, mirrorExact: Boolean = false): Result<Int> =
        withContext(Dispatchers.IO) {
            runCatching {
                val playlist = libraryDao.getPlaylistById(playlistId)
                    ?: throw IllegalStateException("Playlist nicht gefunden")
                val remoteId = playlist.remotePlaylistId
                    ?: throw IllegalStateException("Diese Playlist hat keine verknüpfte Quelle")

                val remoteTracks = when (PlaylistSourceType.fromValue(playlist.sourceType)) {
                    PlaylistSourceType.YOUTUBE -> {
                        val detail = innerTubeClient.fetchPlaylistOrAlbum(remoteId)
                        if ((playlist.title.isBlank() || playlist.title == "YouTube Playlist") &&
                            detail.title.isNotBlank() && detail.title != "YouTube Playlist"
                        ) {
                            libraryDao.updatePlaylist(
                                playlist.copy(
                                    title = detail.title,
                                    customCoverUrl = playlist.customCoverUrl ?: detail.thumbnailUrl,
                                    coverVersion = playlist.coverVersion + 1,
                                    updatedAt = System.currentTimeMillis()
                                )
                            )
                        }
                        detail.tracks
                    }
                    PlaylistSourceType.JELLYFIN -> jellyfinClient.getItemTracks(remoteId)
                    PlaylistSourceType.LOCAL -> emptyList()
                }
                libraryDao.smartSyncRemoteTracksTx(
                    playlistId = playlistId,
                    remoteTracks = remoteTracks.map { it.toEntity() },
                    mirrorExact = mirrorExact
                )
            }
        }

    suspend fun repairUntitledYouTubePlaylists() = withContext(Dispatchers.IO) {
        val untitled = libraryDao.getAllPlaylistsOnce().filter {
            it.sourceType == PlaylistSourceType.YOUTUBE.value &&
                !it.remotePlaylistId.isNullOrBlank() &&
                (it.title.isBlank() || it.title == "YouTube Playlist")
        }
        if (untitled.isEmpty()) return@withContext

        for (pl in untitled) {
            val remoteId = pl.remotePlaylistId ?: continue
            val localTracks = libraryDao.getPlaylistTracksOnce(pl.id)
            val inferredFromTracks = if (remoteId.startsWith("OLAK5uy_")) {
                localTracks.mapNotNull { it.album?.trim()?.takeIf { a -> a.isNotEmpty() } }
                    .groupingBy { it }
                    .eachCount()
                    .maxByOrNull { it.value }
                    ?.key
            } else {
                null
            }
            val resolvedTitle = inferredFromTracks ?: runCatching {
                innerTubeClient.fetchPlaylistOrAlbum(remoteId, maxPages = 1).title
            }.getOrNull()?.takeIf { it.isNotBlank() && it != "YouTube Playlist" }

            if (!resolvedTitle.isNullOrBlank()) {
                libraryDao.updatePlaylist(
                    pl.copy(
                        title = resolvedTitle,
                        coverVersion = pl.coverVersion + 1,
                        updatedAt = System.currentTimeMillis()
                    )
                )
                AppLogger.i(TAG, "Repaired playlist title #${pl.id} ($remoteId) -> '$resolvedTitle'")
            }
        }
    }

    suspend fun searchLocalTracks(query: String): List<PlaylistTrackItem> = withContext(Dispatchers.IO) {
        val tokens = SearchQueryNormalizer.tokenize(query)
        if (tokens.isEmpty()) return@withContext emptyList()
        libraryDao.getAllPlaylistTracksJoinedOnce()
            .mapNotNull { row ->
                val haystack = SearchQueryNormalizer.normalize("${row.title} ${row.artist} ${row.album.orEmpty()}")
                if (tokens.all { haystack.contains(it) }) {
                    val score = SearchQueryNormalizer.scoreMatch(query, row.title, row.artist, row.album)
                    score to row.toDomain()
                } else {
                    null
                }
            }
            .sortedByDescending { it.first }
            .map { it.second }
    }

    suspend fun recordPlayedTrack(track: DomainTrack) = withContext(Dispatchers.IO) {
        val existing = libraryDao.getTrackById(track.trackId)
        val merged = if (existing != null) {
            track.toEntity().copy(
                album = track.album ?: existing.album,
                durationMs = if (track.durationMs > 0L) track.durationMs else existing.durationMs,
                thumbnailUrl = track.thumbnailUrl?.takeIf { it.isNotBlank() } ?: existing.thumbnailUrl
            )
        } else {
            track.toEntity()
        }
        libraryDao.upsertTrack(merged)
        historyDao.insertPlaybackEvent(PlaybackHistoryEntity(trackId = track.trackId))
        historyDao.trimPlaybackHistory()
    }

    suspend fun saveSearchQuery(query: String) = withContext(Dispatchers.IO) {
        val trimmed = query.trim()
        if (trimmed.length >= 2) {
            historyDao.upsertSearchQuery(SearchHistoryEntity(trimmed))
        }
    }

    suspend fun deleteSearchQuery(query: String) = withContext(Dispatchers.IO) {
        historyDao.deleteSearchQuery(query)
    }

    suspend fun clearSearchHistory() = withContext(Dispatchers.IO) {
        historyDao.clearSearchHistory()
    }

    private fun PlaylistTrackJoinedRow.toDomain() = PlaylistTrackItem(
        entryId = entryId,
        playlistId = playlistId,
        position = position,
        addedAt = addedAt,
        track = DomainTrack(
            trackId = trackId,
            source = TrackSource.fromValue(source),
            sourceItemId = sourceItemId,
            title = title,
            artist = artist,
            album = album,
            durationMs = durationMs,
            thumbnailUrl = thumbnailUrl
        )
    )

    private fun TrackEntity.toDomain() = DomainTrack(
        trackId = trackId,
        source = TrackSource.fromValue(source),
        sourceItemId = sourceItemId,
        title = title,
        artist = artist,
        album = album,
        durationMs = durationMs,
        thumbnailUrl = thumbnailUrl
    )

    private fun DomainTrack.toEntity() = TrackEntity(
        trackId = trackId,
        source = source.value,
        sourceItemId = sourceItemId,
        title = title,
        artist = artist,
        album = album,
        durationMs = durationMs,
        thumbnailUrl = thumbnailUrl
    )

    companion object {
        private const val TAG = "LibraryRepository"
    }
}
