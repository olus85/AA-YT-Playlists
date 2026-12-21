package app.olus.ytmusic.autolauncher.media

import android.content.Context
import android.net.Uri
import android.os.Bundle
import androidx.annotation.OptIn
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.util.UnstableApi
import app.olus.ytmusic.autolauncher.R
import app.olus.ytmusic.autolauncher.core.util.DurationFormatter
import app.olus.ytmusic.autolauncher.data.preferences.AppSettings
import app.olus.ytmusic.autolauncher.data.repository.LibraryRepository
import app.olus.ytmusic.autolauncher.domain.model.DomainTrack
import app.olus.ytmusic.autolauncher.domain.model.PlaylistSummary
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton

@OptIn(UnstableApi::class)
@Singleton
class BrowseTreeBuilder @Inject constructor(
    @ApplicationContext private val context: Context,
    private val libraryRepository: LibraryRepository,
    private val appSettings: AppSettings
) {

    fun buildRootItem(suggested: Boolean = false): MediaItem {
        val extras = Bundle().apply {
            putBoolean(CONTENT_STYLE_SUPPORTED, true)
            putInt(
                CONTENT_STYLE_BROWSABLE_HINT,
                if (appSettings.aaGridPlaylists.value) CONTENT_STYLE_GRID else CONTENT_STYLE_LIST
            )
            putInt(CONTENT_STYLE_PLAYABLE_HINT, CONTENT_STYLE_LIST)
        }
        return MediaItem.Builder()
            .setMediaId(if (suggested) ROOT_SUGGESTED else ROOT_ID)
            .setMediaMetadata(
                MediaMetadata.Builder()
                    .setTitle(if (suggested) "Schnellstart" else "AutoBeats")
                    .setIsBrowsable(true)
                    .setIsPlayable(false)
                    .setExtras(extras)
                    .build()
            )
            .build()
    }

    fun buildTopTabs(): List<MediaItem> = listOf(
        browsableTab(
            id = TAB_PLAYLISTS,
            title = context.getString(R.string.tab_playlists),
            iconRes = R.drawable.ic_aa_playlists,
            gridHint = appSettings.aaGridPlaylists.value
        ),
        browsableTab(
            id = TAB_QUICKSTART,
            title = context.getString(R.string.tab_quickstart),
            iconRes = R.drawable.ic_aa_quickstart,
            gridHint = true
        ),
        browsableTab(
            id = TAB_HISTORY,
            title = context.getString(R.string.tab_history),
            iconRes = R.drawable.ic_aa_history,
            gridHint = false
        )
    )

    suspend fun buildPlaylistsItems(): List<MediaItem> {
        val playlists = libraryRepository.getPlaylistsOnce()
        val style = if (appSettings.aaGridPlaylists.value) CONTENT_STYLE_GRID else CONTENT_STYLE_LIST
        return playlists.map { playlist ->
            val subtitle = buildPlaylistSubtitle(playlist)
            val extras = Bundle().apply {
                putInt(CONTENT_STYLE_BROWSABLE_HINT, style)
            }
            MediaItem.Builder()
                .setMediaId("$PREFIX_PLAYLIST${playlist.id}")
                .setMediaMetadata(
                    MediaMetadata.Builder()
                        .setTitle(playlist.title)
                        .setSubtitle(subtitle)
                        .setArtworkUri(AlbumArtContentProvider.buildPlaylistArtUri(context, playlist.id, playlist.coverVersion))
                        .setIsBrowsable(true)
                        .setIsPlayable(false)
                        .setMediaType(MediaMetadata.MEDIA_TYPE_PLAYLIST)
                        .setExtras(extras)
                        .build()
                )
                .build()
        }
    }

    suspend fun buildQuickStartItems(limit: Int = 10): List<MediaItem> {
        val playlists = libraryRepository.getPlaylistsOnce().filter { it.trackCount > 0 }
        val sorted = playlists.sortedWith(
            compareByDescending<PlaylistSummary> { it.isSystemFavorites }
                .thenByDescending { it.isOfflinePinned }
                .thenByDescending { it.updatedAt }
        )
        return sorted.take(limit).map { playlist ->
            val group = when {
                playlist.isOfflinePinned -> "Offline bereit"
                else -> "1-Tap Shuffle"
            }
            val extras = Bundle().apply {
                putString(CONTENT_STYLE_GROUP_TITLE_HINT, group)
            }
            MediaItem.Builder()
                .setMediaId("$PREFIX_PLAYLIST_SHUFFLE${playlist.id}")
                .setMediaMetadata(
                    MediaMetadata.Builder()
                        .setTitle(playlist.title)
                        .setSubtitle("Shuffle • ${playlist.trackCount} Songs")
                        .setArtworkUri(AlbumArtContentProvider.buildPlaylistArtUri(context, playlist.id, playlist.coverVersion))
                        .setIsBrowsable(false)
                        .setIsPlayable(true)
                        .setMediaType(MediaMetadata.MEDIA_TYPE_PLAYLIST)
                        .setExtras(extras)
                        .build()
                )
                .build()
        }
    }

    suspend fun buildPlaylistChildren(playlistId: Long): List<MediaItem> {
        val entries = libraryRepository.getPlaylistTracksOnce(playlistId)
        if (entries.isEmpty()) return emptyList()

        val items = mutableListOf<MediaItem>()
        items.add(
            MediaItem.Builder()
                .setMediaId("$PREFIX_PLAYLIST_SHUFFLE$playlistId")
                .setMediaMetadata(
                    MediaMetadata.Builder()
                        .setTitle("Zufallswiedergabe")
                        .setSubtitle("${entries.size} Songs mischen")
                        .setArtworkUri(resourceUri(R.drawable.ic_play_shuffle))
                        .setIsBrowsable(false)
                        .setIsPlayable(true)
                        .build()
                )
                .build()
        )
        entries.forEach { entry ->
            items.add(
                trackToBrowseItem(
                    mediaId = "$PREFIX_PLAYLIST_TRACK$playlistId:${entry.entryId}",
                    track = entry.track,
                    groupTitle = null,
                    subtitleOverride = null
                )
            )
        }
        return items
    }

    suspend fun buildHistoryItems(): List<MediaItem> {
        val recents = libraryRepository.getRecentTracksOnce(40)
        return recents.map { track ->
            trackToBrowseItem(
                mediaId = "$PREFIX_HISTORY_TRACK${track.trackId}",
                track = track,
                groupTitle = null,
                subtitleOverride = null
            )
        }
    }

    fun trackToPlayableMediaItem(track: DomainTrack, mediaIdOverride: String? = null): MediaItem {
        val artUri = AlbumArtContentProvider.buildTrackArtUri(context, track.trackId, track.thumbnailUrl)
        val extras = Bundle().apply {
            putString(EXTRA_TRACK_ID, track.trackId)
            putString(EXTRA_SOURCE, track.source.value)
            putString(EXTRA_SOURCE_ITEM_ID, track.sourceItemId)
            putString(EXTRA_THUMBNAIL_URL, track.thumbnailUrl.orEmpty())
            putLong(EXTRA_DURATION_MS, track.durationMs)
        }
        return MediaItem.Builder()
            .setMediaId(mediaIdOverride ?: track.trackId)
            .setUri(buildInternalTrackUri(track.trackId))
            .setCustomCacheKey(track.trackId)
            .setMediaMetadata(
                MediaMetadata.Builder()
                    .setTitle(track.title)
                    .setArtist(track.artist)
                    .setAlbumTitle(track.album)
                    .setDurationMs(track.durationMs.takeIf { it > 0L })
                    .setArtworkUri(artUri)
                    .setIsBrowsable(false)
                    .setIsPlayable(true)
                    .setMediaType(MediaMetadata.MEDIA_TYPE_MUSIC)
                    .setExtras(extras)
                    .build()
            )
            .build()
    }

    fun trackToBrowseItem(
        mediaId: String,
        track: DomainTrack,
        groupTitle: String? = null,
        subtitleOverride: String? = null
    ): MediaItem {
        val durationSuffix = if (track.durationMs > 0L) " • ${DurationFormatter.formatMs(track.durationMs)}" else ""
        val subtitle = subtitleOverride ?: "${track.artist}$durationSuffix"
        val extras = Bundle().apply {
            if (!groupTitle.isNullOrBlank()) {
                putString(CONTENT_STYLE_GROUP_TITLE_HINT, groupTitle)
            }
            putString(EXTRA_TRACK_ID, track.trackId)
            putString(EXTRA_THUMBNAIL_URL, track.thumbnailUrl.orEmpty())
        }
        return MediaItem.Builder()
            .setMediaId(mediaId)
            .setMediaMetadata(
                MediaMetadata.Builder()
                    .setTitle(track.title)
                    .setArtist(track.artist)
                    .setSubtitle(subtitle)
                    .setAlbumTitle(track.album)
                    .setArtworkUri(AlbumArtContentProvider.buildTrackArtUri(context, track.trackId, track.thumbnailUrl))
                    .setIsBrowsable(false)
                    .setIsPlayable(true)
                    .setMediaType(MediaMetadata.MEDIA_TYPE_MUSIC)
                    .setExtras(extras)
                    .build()
            )
            .build()
    }

    fun playlistToSearchItem(playlist: PlaylistSummary, groupTitle: String): MediaItem {
        val extras = Bundle().apply {
            putString(CONTENT_STYLE_GROUP_TITLE_HINT, groupTitle)
        }
        return MediaItem.Builder()
            .setMediaId("$PREFIX_PLAYLIST_SHUFFLE${playlist.id}")
            .setMediaMetadata(
                MediaMetadata.Builder()
                    .setTitle(playlist.title)
                    .setSubtitle("Playlist • ${playlist.trackCount} Songs")
                    .setArtworkUri(AlbumArtContentProvider.buildPlaylistArtUri(context, playlist.id, playlist.coverVersion))
                    .setIsBrowsable(false)
                    .setIsPlayable(true)
                    .setMediaType(MediaMetadata.MEDIA_TYPE_PLAYLIST)
                    .setExtras(extras)
                    .build()
            )
            .build()
    }

    private fun browsableTab(id: String, title: String, iconRes: Int, gridHint: Boolean): MediaItem {
        val extras = Bundle().apply {
            putBoolean(CONTENT_STYLE_SUPPORTED, true)
            putInt(CONTENT_STYLE_BROWSABLE_HINT, if (gridHint) CONTENT_STYLE_GRID else CONTENT_STYLE_LIST)
            putInt(CONTENT_STYLE_PLAYABLE_HINT, CONTENT_STYLE_LIST)
        }
        return MediaItem.Builder()
            .setMediaId(id)
            .setMediaMetadata(
                MediaMetadata.Builder()
                    .setTitle(title)
                    .setArtworkUri(resourceUri(iconRes))
                    .setIsBrowsable(true)
                    .setIsPlayable(false)
                    .setMediaType(MediaMetadata.MEDIA_TYPE_FOLDER_MIXED)
                    .setExtras(extras)
                    .build()
            )
            .build()
    }

    private fun buildPlaylistSubtitle(playlist: PlaylistSummary): String {
        val count = if (playlist.trackCount == 1) "1 Song" else "${playlist.trackCount} Songs"
        val dur = DurationFormatter.formatTotalDurationGerman(playlist.totalDurationMs)
        val offline = if (playlist.isOfflinePinned) " • Offline" else ""
        return if (dur.isNotBlank()) "$count • $dur$offline" else "$count$offline"
    }

    private fun resourceUri(resId: Int): Uri =
        Uri.parse("android.resource://${context.packageName}/$resId")

    companion object {
        const val ROOT_ID = "root"
        const val ROOT_SUGGESTED = "root_suggested"
        const val TAB_PLAYLISTS = "tab_playlists"
        const val TAB_QUICKSTART = "tab_quickstart"
        const val TAB_HISTORY = "tab_history"

        const val PREFIX_PLAYLIST = "playlist:"
        const val PREFIX_PLAYLIST_SHUFFLE = "playlist_shuffle:"
        const val PREFIX_PLAYLIST_TRACK = "playlist_track:"
        const val PREFIX_HISTORY_TRACK = "history_track:"
        const val PREFIX_YT_SEARCH = "yt_search:"
        const val PREFIX_JF_SEARCH = "jf_search:"

        const val EXTRA_TRACK_ID = "extra_track_id"
        const val EXTRA_SOURCE = "extra_source"
        const val EXTRA_SOURCE_ITEM_ID = "extra_source_item_id"
        const val EXTRA_THUMBNAIL_URL = "extra_thumbnail_url"
        const val EXTRA_DURATION_MS = "extra_duration_ms"

        const val CONTENT_STYLE_SUPPORTED = "android.media.browse.CONTENT_STYLE_SUPPORTED"
        const val CONTENT_STYLE_BROWSABLE_HINT = "android.media.browse.CONTENT_STYLE_BROWSABLE_HINT"
        const val CONTENT_STYLE_PLAYABLE_HINT = "android.media.browse.CONTENT_STYLE_PLAYABLE_HINT"
        const val CONTENT_STYLE_GROUP_TITLE_HINT = "android.media.browse.CONTENT_STYLE_GROUP_TITLE_HINT"
        const val CONTENT_STYLE_LIST = 1
        const val CONTENT_STYLE_GRID = 2
    }
}
