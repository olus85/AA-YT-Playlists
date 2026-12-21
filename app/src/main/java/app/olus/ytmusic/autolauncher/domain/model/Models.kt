package app.olus.ytmusic.autolauncher.domain.model

enum class TrackSource(val value: String) {
    YOUTUBE("YOUTUBE"),
    JELLYFIN("JELLYFIN");

    companion object {
        fun fromValue(value: String?): TrackSource =
            entries.firstOrNull { it.value.equals(value, ignoreCase = true) } ?: YOUTUBE
    }
}

enum class PlaylistSourceType(val value: String) {
    LOCAL("LOCAL"),
    YOUTUBE("YOUTUBE"),
    JELLYFIN("JELLYFIN");

    companion object {
        fun fromValue(value: String?): PlaylistSourceType =
            entries.firstOrNull { it.value.equals(value, ignoreCase = true) } ?: LOCAL
    }
}

data class DomainTrack(
    val trackId: String,
    val source: TrackSource,
    val sourceItemId: String,
    val title: String,
    val artist: String,
    val album: String? = null,
    val durationMs: Long = 0L,
    val thumbnailUrl: String? = null
) {
    companion object {
        fun youtube(
            videoId: String,
            title: String,
            artist: String,
            album: String? = null,
            durationMs: Long = 0L,
            thumbnailUrl: String? = null
        ) = DomainTrack(
            trackId = "yt_$videoId",
            source = TrackSource.YOUTUBE,
            sourceItemId = videoId,
            title = title,
            artist = artist,
            album = album,
            durationMs = durationMs,
            thumbnailUrl = thumbnailUrl
        )

        fun jellyfin(
            itemId: String,
            title: String,
            artist: String,
            album: String? = null,
            durationMs: Long = 0L,
            thumbnailUrl: String? = null
        ) = DomainTrack(
            trackId = "jf_$itemId",
            source = TrackSource.JELLYFIN,
            sourceItemId = itemId,
            title = title,
            artist = artist,
            album = album,
            durationMs = durationMs,
            thumbnailUrl = thumbnailUrl
        )
    }
}

data class PlaylistSummary(
    val id: Long,
    val title: String,
    val description: String,
    val customCoverUrl: String?,
    val coverVersion: Int,
    val sourceType: PlaylistSourceType,
    val remotePlaylistId: String?,
    val remoteUrl: String?,
    val isSystemFavorites: Boolean,
    val isOfflinePinned: Boolean,
    val sortOrder: Int,
    val trackCount: Int,
    val totalDurationMs: Long,
    val mosaicThumbnails: List<String>,
    val updatedAt: Long
)

data class PlaylistTrackItem(
    val entryId: Long,
    val playlistId: Long,
    val position: Int,
    val addedAt: Long,
    val track: DomainTrack
)

enum class RemoteCollectionType {
    PLAYLIST,
    ALBUM
}

data class RemoteCollectionSummary(
    val browseId: String,
    val rawId: String,
    val type: RemoteCollectionType,
    val title: String,
    val subtitle: String,
    val thumbnailUrl: String?,
    val source: TrackSource = TrackSource.YOUTUBE
)

data class RemotePlaylistDetail(
    val browseId: String,
    val rawId: String,
    val title: String,
    val description: String,
    val author: String,
    val thumbnailUrl: String?,
    val tracks: List<DomainTrack>,
    val remoteUrl: String,
    val sourceType: PlaylistSourceType = PlaylistSourceType.YOUTUBE
)

data class PlaylistDownloadProgress(
    val playlistId: Long,
    val cachedTracks: Int,
    val totalTracks: Int,
    val isDownloading: Boolean,
    val failedTracks: Int = 0
) {
    val isComplete: Boolean get() = totalTracks > 0 && cachedTracks >= totalTracks && !isDownloading
    val fraction: Float get() = if (totalTracks <= 0) 0f else (cachedTracks.toFloat() / totalTracks).coerceIn(0f, 1f)
}

data class LyricLine(
    val timestampMs: Long,
    val text: String
)

sealed class LyricsResult {
    data object Idle : LyricsResult()
    data object Loading : LyricsResult()
    data object Empty : LyricsResult()
    data class Success(val lines: List<LyricLine>, val isSynced: Boolean) : LyricsResult()
}
