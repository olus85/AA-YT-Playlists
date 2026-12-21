package app.olus.ytmusic.autolauncher.ui.components

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.FavoriteBorder
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.OfflinePin
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.olus.ytmusic.autolauncher.core.util.DurationFormatter
import app.olus.ytmusic.autolauncher.domain.model.DomainTrack
import app.olus.ytmusic.autolauncher.domain.model.PlaylistSourceType
import app.olus.ytmusic.autolauncher.domain.model.PlaylistSummary
import app.olus.ytmusic.autolauncher.media.NowPlayingUiState
import app.olus.ytmusic.autolauncher.ui.theme.CrimsonPrimary
import app.olus.ytmusic.autolauncher.ui.theme.CyanSecondary
import app.olus.ytmusic.autolauncher.ui.theme.EmeraldSuccess
import app.olus.ytmusic.autolauncher.ui.theme.ObsidianSurfaceHigh
import app.olus.ytmusic.autolauncher.ui.theme.ObsidianSurfaceHighest
import app.olus.ytmusic.autolauncher.ui.theme.TextMuted
import app.olus.ytmusic.autolauncher.ui.theme.TextSecondary
import coil.compose.AsyncImage

@Composable
fun MosaicCover(
    customCoverUrl: String?,
    mosaicThumbnails: List<String>,
    fallbackTitle: String,
    modifier: Modifier = Modifier,
    cornerRadius: Dp = 14.dp
) {
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(cornerRadius))
            .background(ObsidianSurfaceHigh),
        contentAlignment = Alignment.Center
    ) {
        when {
            !customCoverUrl.isNullOrBlank() -> {
                AsyncImage(
                    model = customCoverUrl,
                    contentDescription = fallbackTitle,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize()
                )
            }
            mosaicThumbnails.size >= 4 -> {
                Column(modifier = Modifier.fillMaxSize()) {
                    Row(modifier = Modifier.weight(1f).fillMaxWidth()) {
                        AsyncImage(
                            model = mosaicThumbnails[0],
                            contentDescription = null,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.weight(1f).fillMaxHeight()
                        )
                        AsyncImage(
                            model = mosaicThumbnails[1],
                            contentDescription = null,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.weight(1f).fillMaxHeight()
                        )
                    }
                    Row(modifier = Modifier.weight(1f).fillMaxWidth()) {
                        AsyncImage(
                            model = mosaicThumbnails[2],
                            contentDescription = null,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.weight(1f).fillMaxHeight()
                        )
                        AsyncImage(
                            model = mosaicThumbnails[3],
                            contentDescription = null,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.weight(1f).fillMaxHeight()
                        )
                    }
                }
            }
            mosaicThumbnails.isNotEmpty() -> {
                AsyncImage(
                    model = mosaicThumbnails.first(),
                    contentDescription = fallbackTitle,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize()
                )
            }
            else -> {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(
                            Brush.linearGradient(
                                listOf(Color(0xFF1F2433), Color(0xFF331826), Color(0xFF161A25))
                            )
                        ),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Rounded.MusicNote,
                        contentDescription = null,
                        tint = CrimsonPrimary.copy(alpha = 0.85f),
                        modifier = Modifier.fillMaxSize(0.42f)
                    )
                }
            }
        }
    }
}

@Composable
fun PlaylistGridCard(
    playlist: PlaylistSummary,
    onClick: () -> Unit,
    onPlayClick: () -> Unit,
    onMenuClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Card(
        modifier = modifier
            .fillMaxWidth()
            .clickable(onClick = onClick),
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
    ) {
        Column(modifier = Modifier.padding(10.dp)) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .aspectRatio(1f)
            ) {
                MosaicCover(
                    customCoverUrl = playlist.customCoverUrl,
                    mosaicThumbnails = playlist.mosaicThumbnails,
                    fallbackTitle = playlist.title,
                    modifier = Modifier.fillMaxSize(),
                    cornerRadius = 14.dp
                )

                // Source / Offline badges
                Row(
                    modifier = Modifier
                        .align(Alignment.TopStart)
                        .padding(8.dp),
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    if (playlist.isSystemFavorites) {
                        SmallBadge(text = "♥", containerColor = CrimsonPrimary.copy(alpha = 0.92f))
                    } else if (playlist.sourceType == PlaylistSourceType.JELLYFIN) {
                        SmallBadge(text = "JF", containerColor = CyanSecondary.copy(alpha = 0.92f), textColor = Color.Black)
                    }
                    if (playlist.isOfflinePinned) {
                        Box(
                            modifier = Modifier
                                .size(22.dp)
                                .clip(CircleShape)
                                .background(Color.Black.copy(alpha = 0.65f)),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                Icons.Rounded.OfflinePin,
                                contentDescription = "Offline",
                                tint = EmeraldSuccess,
                                modifier = Modifier.size(15.dp)
                            )
                        }
                    }
                }

                // Quick-Play button
                Surface(
                    onClick = onPlayClick,
                    shape = CircleShape,
                    color = CrimsonPrimary,
                    shadowElevation = 6.dp,
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .padding(8.dp)
                        .size(38.dp)
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            Icons.Rounded.PlayArrow,
                            contentDescription = "Abspielen",
                            tint = Color.White,
                            modifier = Modifier.size(22.dp)
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(10.dp))

            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = playlist.title,
                        style = MaterialTheme.typography.titleMedium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    val meta = buildString {
                        append(if (playlist.trackCount == 1) "1 Song" else "${playlist.trackCount} Songs")
                        val dur = DurationFormatter.formatTotalDurationGerman(playlist.totalDurationMs)
                        if (dur.isNotBlank()) append(" • $dur")
                    }
                    Text(
                        text = meta,
                        style = MaterialTheme.typography.bodySmall,
                        color = TextSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                IconButton(onClick = onMenuClick, modifier = Modifier.size(32.dp)) {
                    Icon(
                        Icons.Rounded.MoreVert,
                        contentDescription = "Optionen",
                        tint = TextMuted,
                        modifier = Modifier.size(18.dp)
                    )
                }
            }
        }
    }
}

@Composable
fun PlaylistListRow(
    playlist: PlaylistSummary,
    onClick: () -> Unit,
    onPlayClick: () -> Unit,
    onMenuClick: () -> Unit,
    trailingContent: (@Composable () -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .clickable(onClick = onClick),
        color = MaterialTheme.colorScheme.surface,
        shape = RoundedCornerShape(16.dp)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            MosaicCover(
                customCoverUrl = playlist.customCoverUrl,
                mosaicThumbnails = playlist.mosaicThumbnails,
                fallbackTitle = playlist.title,
                modifier = Modifier.size(58.dp),
                cornerRadius = 12.dp
            )
            Spacer(modifier = Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        text = playlist.title,
                        style = MaterialTheme.typography.titleMedium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false)
                    )
                    if (playlist.isOfflinePinned) {
                        Icon(
                            Icons.Rounded.OfflinePin,
                            contentDescription = "Offline",
                            tint = EmeraldSuccess,
                            modifier = Modifier.size(15.dp)
                        )
                    }
                    if (playlist.sourceType == PlaylistSourceType.JELLYFIN) {
                        SmallBadge(text = "JF", containerColor = CyanSecondary.copy(alpha = 0.2f), textColor = CyanSecondary)
                    }
                }
                Spacer(modifier = Modifier.height(2.dp))
                val meta = buildString {
                    append(if (playlist.trackCount == 1) "1 Song" else "${playlist.trackCount} Songs")
                    val dur = DurationFormatter.formatTotalDurationGerman(playlist.totalDurationMs)
                    if (dur.isNotBlank()) append(" • $dur")
                }
                Text(
                    text = meta,
                    style = MaterialTheme.typography.bodySmall,
                    color = TextSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            if (trailingContent != null) {
                trailingContent()
            } else {
                IconButton(onClick = onPlayClick) {
                    Icon(Icons.Rounded.PlayArrow, contentDescription = "Abspielen", tint = CrimsonPrimary)
                }
                IconButton(onClick = onMenuClick) {
                    Icon(Icons.Rounded.MoreVert, contentDescription = "Optionen", tint = TextMuted)
                }
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun TrackRowItem(
    track: DomainTrack,
    isCurrent: Boolean,
    isSavedBadge: Boolean = false,
    isSelected: Boolean = false,
    selectionMode: Boolean = false,
    subtitleOverride: String? = null,
    onClick: () -> Unit,
    onLongClick: (() -> Unit)? = null,
    onAddClick: (() -> Unit)? = null,
    addedCheckmark: Boolean = false,
    onMenuClick: (() -> Unit)? = null,
    dragHandle: (@Composable () -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    val bgColor = when {
        isSelected -> CrimsonPrimary.copy(alpha = 0.16f)
        isCurrent -> ObsidianSurfaceHigh
        else -> Color.Transparent
    }
    Row(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(bgColor)
            .let { base ->
                if (onLongClick != null) {
                    base.combinedClickable(onClick = onClick, onLongClick = onLongClick)
                } else {
                    base.clickable(onClick = onClick)
                }
            }
            .padding(horizontal = 10.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (selectionMode) {
            Icon(
                imageVector = if (isSelected) Icons.Rounded.CheckCircle else Icons.Rounded.Add,
                contentDescription = null,
                tint = if (isSelected) CrimsonPrimary else TextMuted,
                modifier = Modifier
                    .size(26.dp)
                    .padding(end = 4.dp)
            )
            Spacer(modifier = Modifier.width(6.dp))
        }

        Box(modifier = Modifier.size(50.dp)) {
            AsyncImage(
                model = track.thumbnailUrl,
                contentDescription = track.title,
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .fillMaxSize()
                    .clip(RoundedCornerShape(10.dp))
                    .background(ObsidianSurfaceHighest)
            )
            if (isCurrent) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .clip(RoundedCornerShape(10.dp))
                        .background(Color.Black.copy(alpha = 0.5f)),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        Icons.Rounded.GraphicEq,
                        contentDescription = "Aktiv",
                        tint = CrimsonPrimary,
                        modifier = Modifier.size(24.dp)
                    )
                }
            }
        }

        Spacer(modifier = Modifier.width(12.dp))

        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = track.title,
                style = MaterialTheme.typography.titleMedium,
                color = if (isCurrent) CrimsonPrimary else MaterialTheme.colorScheme.onSurface,
                fontWeight = if (isCurrent) FontWeight.Bold else FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Spacer(modifier = Modifier.height(2.dp))
            val sub = subtitleOverride ?: buildString {
                append(track.artist)
                if (!track.album.isNullOrBlank()) append(" • ${track.album}")
                if (track.durationMs > 0L) append(" • ${DurationFormatter.formatMs(track.durationMs)}")
            }
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    text = sub,
                    style = MaterialTheme.typography.bodySmall,
                    color = TextSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false)
                )
                if (isSavedBadge) {
                    SmallBadge(text = "In Bibliothek", containerColor = EmeraldSuccess.copy(alpha = 0.16f), textColor = EmeraldSuccess)
                }
            }
        }

        if (onAddClick != null) {
            IconButton(onClick = onAddClick) {
                Icon(
                    imageVector = if (addedCheckmark) Icons.Rounded.CheckCircle else Icons.Rounded.Add,
                    contentDescription = "Zu Playlist hinzufügen",
                    tint = if (addedCheckmark) EmeraldSuccess else MaterialTheme.colorScheme.onSurface
                )
            }
        }
        if (onMenuClick != null) {
            IconButton(onClick = onMenuClick) {
                Icon(
                    imageVector = Icons.Rounded.MoreVert,
                    contentDescription = "Optionen",
                    tint = TextMuted
                )
            }
        }
        if (dragHandle != null) {
            dragHandle()
        }
    }
}

@Composable
fun MiniPlayerBar(
    state: NowPlayingUiState,
    isQuickSaved: Boolean,
    onOpenNowPlaying: () -> Unit,
    onTogglePlayPause: () -> Unit,
    onSkipNext: () -> Unit,
    onToggleQuickSave: () -> Unit,
    modifier: Modifier = Modifier
) {
    val track = state.currentTrack ?: return
    val progress by animateFloatAsState(targetValue = state.progress, label = "mini_progress")

    Surface(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 10.dp, vertical = 6.dp)
            .clip(RoundedCornerShape(16.dp))
            .clickable(onClick = onOpenNowPlaying),
        color = ObsidianSurfaceHighest,
        shape = RoundedCornerShape(16.dp),
        tonalElevation = 8.dp
    ) {
        Column {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 10.dp, end = 6.dp, top = 8.dp, bottom = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                AsyncImage(
                    model = track.thumbnailUrl,
                    contentDescription = track.title,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier
                        .size(44.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(ObsidianSurfaceHigh)
                )
                Spacer(modifier = Modifier.width(12.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = track.title,
                        style = MaterialTheme.typography.titleSmall,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = track.artist,
                        style = MaterialTheme.typography.bodySmall,
                        color = TextSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                IconButton(onClick = onToggleQuickSave) {
                    Icon(
                        imageVector = if (isQuickSaved) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder,
                        contentDescription = "Merken",
                        tint = if (isQuickSaved) CrimsonPrimary else TextSecondary
                    )
                }
                IconButton(onClick = onTogglePlayPause) {
                    Icon(
                        imageVector = if (state.isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                        contentDescription = if (state.isPlaying) "Pause" else "Abspielen",
                        tint = Color.White,
                        modifier = Modifier.size(28.dp)
                    )
                }
                IconButton(onClick = onSkipNext) {
                    Icon(
                        imageVector = Icons.Rounded.SkipNext,
                        contentDescription = "Weiter",
                        tint = Color.White
                    )
                }
            }
            LinearProgressIndicator(
                progress = { progress },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(2.5.dp),
                color = CrimsonPrimary,
                trackColor = Color.White.copy(alpha = 0.08f)
            )
        }
    }
}

@Composable
fun SmallBadge(
    text: String,
    containerColor: Color,
    textColor: Color = Color.White
) {
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(6.dp))
            .background(containerColor)
            .padding(horizontal = 6.dp, vertical = 2.dp)
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelSmall,
            color = textColor,
            fontWeight = FontWeight.Bold
        )
    }
}
