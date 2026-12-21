package app.olus.ytmusic.autolauncher.ui.screens.player

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.PlaylistAdd
import androidx.compose.material.icons.automirrored.rounded.QueueMusic
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.DragHandle
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.FavoriteBorder
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.Lyrics
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Radio
import androidx.compose.material.icons.rounded.Repeat
import androidx.compose.material.icons.rounded.RepeatOne
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.media3.common.Player
import app.olus.ytmusic.autolauncher.core.util.DurationFormatter
import app.olus.ytmusic.autolauncher.data.remote.lyrics.LrclibClient
import app.olus.ytmusic.autolauncher.domain.model.DomainTrack
import app.olus.ytmusic.autolauncher.domain.model.LyricsResult
import app.olus.ytmusic.autolauncher.media.NowPlayingUiState
import app.olus.ytmusic.autolauncher.ui.components.CreatePlaylistDialog
import app.olus.ytmusic.autolauncher.ui.components.TrackRowItem
import app.olus.ytmusic.autolauncher.ui.theme.CrimsonPrimary
import app.olus.ytmusic.autolauncher.ui.theme.ObsidianBg
import app.olus.ytmusic.autolauncher.ui.theme.ObsidianSurface
import app.olus.ytmusic.autolauncher.ui.theme.ObsidianSurfaceHigh
import app.olus.ytmusic.autolauncher.ui.theme.TextSecondary
import app.olus.ytmusic.autolauncher.ui.theme.rememberDominantColor
import coil.compose.AsyncImage
import sh.calvin.reorderable.ReorderableItem
import sh.calvin.reorderable.rememberReorderableLazyListState

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun NowPlayingDialog(
    state: NowPlayingUiState,
    isQuickSaved: Boolean,
    lrclibClient: LrclibClient,
    onDismiss: () -> Unit,
    onTogglePlayPause: () -> Unit,
    onSeekTo: (Long) -> Unit,
    onSkipNext: () -> Unit,
    onSkipPrevious: () -> Unit,
    onToggleShuffle: () -> Unit,
    onCycleRepeat: () -> Unit,
    onToggleQuickSave: () -> Unit,
    onOpenAddToPlaylist: (DomainTrack) -> Unit,
    onStartRadio: () -> Unit,
    onSkipToQueueIndex: (Int) -> Unit,
    onMoveQueueItem: (Int, Int) -> Unit,
    onRemoveQueueItem: (Int) -> Unit,
    onSaveQueueAsPlaylist: (String, List<DomainTrack>) -> Unit
) {
    val track = state.currentTrack ?: return
    val dominantColor = rememberDominantColor(track.thumbnailUrl)

    var showLyrics by remember { mutableStateOf(false) }
    var showQueue by remember { mutableStateOf(false) }
    var showSaveQueueDialog by remember { mutableStateOf(false) }
    var lyricsResult by remember(track.trackId) { mutableStateOf<LyricsResult>(LyricsResult.Idle) }

    // Lyrics are strictly on-demand: only fetched if the user toggles Songtext open
    LaunchedEffect(showLyrics, track.trackId) {
        if (showLyrics && lyricsResult is LyricsResult.Idle) {
            lyricsResult = LyricsResult.Loading
            lyricsResult = lrclibClient.fetchLyrics(
                trackId = track.trackId,
                title = track.title,
                artist = track.artist,
                durationMs = state.durationMs
            )
        }
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    Brush.verticalGradient(
                        0.0f to dominantColor.copy(alpha = 0.85f),
                        0.55f to Color(0xFF101218),
                        1.0f to ObsidianBg
                    )
                )
                .statusBarsPadding()
                .navigationBarsPadding()
                .padding(horizontal = 24.dp, vertical = 10.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            // Top dismiss bar
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(onClick = onDismiss) {
                    Icon(Icons.Rounded.KeyboardArrowDown, contentDescription = "Schließen", modifier = Modifier.size(30.dp))
                }
                Text(
                    text = "JETZT LÄUFT",
                    style = MaterialTheme.typography.labelMedium,
                    color = Color.White.copy(alpha = 0.72f)
                )
                IconButton(onClick = { onOpenAddToPlaylist(track) }) {
                    Icon(Icons.AutoMirrored.Rounded.PlaylistAdd, contentDescription = "Zu Playlist hinzufügen")
                }
            }

            Spacer(modifier = Modifier.height(10.dp))

            // Cover or On-Demand Lyrics
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
                contentAlignment = Alignment.Center
            ) {
                if (showLyrics) {
                    LyricsPanel(result = lyricsResult, positionMs = state.positionMs)
                } else {
                    AsyncImage(
                        model = track.thumbnailUrl,
                        contentDescription = track.title,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier
                            .fillMaxWidth(0.92f)
                            .aspectRatio(1f)
                            .shadow(24.dp, RoundedCornerShape(22.dp))
                            .clip(RoundedCornerShape(22.dp))
                            .background(ObsidianSurfaceHigh)
                    )
                }
            }

            Spacer(modifier = Modifier.height(18.dp))

            // Title + Artist + Heart
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = track.title,
                        style = MaterialTheme.typography.headlineSmall,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = listOfNotNull(track.artist, track.album?.takeIf { it.isNotBlank() }).joinToString(" • "),
                        style = MaterialTheme.typography.bodyLarge,
                        color = Color.White.copy(alpha = 0.72f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                IconButton(onClick = onToggleQuickSave) {
                    Icon(
                        imageVector = if (isQuickSaved) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder,
                        contentDescription = "Merken",
                        tint = if (isQuickSaved) CrimsonPrimary else Color.White,
                        modifier = Modifier.size(28.dp)
                    )
                }
            }

            Spacer(modifier = Modifier.height(12.dp))

            // Seek Slider
            var isDragging by remember { mutableStateOf(false) }
            var dragFraction by remember { mutableFloatStateOf(0f) }
            val sliderValue = if (isDragging) dragFraction else state.progress

            Slider(
                value = sliderValue,
                onValueChange = {
                    isDragging = true
                    dragFraction = it
                },
                onValueChangeFinished = {
                    isDragging = false
                    onSeekTo((dragFraction * state.durationMs).toLong())
                },
                colors = SliderDefaults.colors(
                    thumbColor = Color.White,
                    activeTrackColor = Color.White,
                    inactiveTrackColor = Color.White.copy(alpha = 0.25f)
                ),
                modifier = Modifier.fillMaxWidth()
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                val displayPos = if (isDragging) (dragFraction * state.durationMs).toLong() else state.positionMs
                Text(DurationFormatter.formatMs(displayPos), style = MaterialTheme.typography.labelSmall, color = TextSecondary)
                Text(DurationFormatter.formatMs(state.durationMs), style = MaterialTheme.typography.labelSmall, color = TextSecondary)
            }

            Spacer(modifier = Modifier.height(10.dp))

            // Transport Controls
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(onClick = onToggleShuffle) {
                    Icon(
                        Icons.Rounded.Shuffle,
                        contentDescription = "Shuffle",
                        tint = if (state.shuffleEnabled) CrimsonPrimary else Color.White.copy(alpha = 0.7f)
                    )
                }
                IconButton(onClick = onSkipPrevious, modifier = Modifier.size(52.dp)) {
                    Icon(Icons.Rounded.SkipPrevious, contentDescription = "Zurück", modifier = Modifier.size(36.dp))
                }
                Surface(
                    onClick = onTogglePlayPause,
                    shape = CircleShape,
                    color = Color.White,
                    modifier = Modifier.size(68.dp)
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        if (state.isBuffering) {
                            CircularProgressIndicator(color = ObsidianBg, strokeWidth = 3.dp, modifier = Modifier.size(28.dp))
                        } else {
                            Icon(
                                imageVector = if (state.isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                                contentDescription = if (state.isPlaying) "Pause" else "Abspielen",
                                tint = ObsidianBg,
                                modifier = Modifier.size(38.dp)
                            )
                        }
                    }
                }
                IconButton(onClick = onSkipNext, modifier = Modifier.size(52.dp)) {
                    Icon(Icons.Rounded.SkipNext, contentDescription = "Weiter", modifier = Modifier.size(36.dp))
                }
                IconButton(onClick = onCycleRepeat) {
                    Icon(
                        imageVector = if (state.repeatMode == Player.REPEAT_MODE_ONE) Icons.Rounded.RepeatOne else Icons.Rounded.Repeat,
                        contentDescription = "Wiederholen",
                        tint = if (state.repeatMode != Player.REPEAT_MODE_OFF) CrimsonPrimary else Color.White.copy(alpha = 0.7f)
                    )
                }
            }

            Spacer(modifier = Modifier.height(14.dp))

            // Utility Chips: Queue, Radio, Secondary Lyrics
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceEvenly
            ) {
                FilterChip(
                    selected = showQueue,
                    onClick = { showQueue = true },
                    label = { Text("Warteschlange (${state.queue.size})") },
                    leadingIcon = { Icon(Icons.AutoMirrored.Rounded.QueueMusic, contentDescription = null, modifier = Modifier.size(18.dp)) },
                    colors = FilterChipDefaults.filterChipColors(containerColor = Color.White.copy(alpha = 0.08f))
                )
                FilterChip(
                    selected = false,
                    onClick = onStartRadio,
                    label = { Text("Radio") },
                    leadingIcon = { Icon(Icons.Rounded.Radio, contentDescription = null, modifier = Modifier.size(18.dp)) },
                    colors = FilterChipDefaults.filterChipColors(containerColor = Color.White.copy(alpha = 0.08f))
                )
                FilterChip(
                    selected = showLyrics,
                    onClick = { showLyrics = !showLyrics },
                    label = { Text("Text") },
                    leadingIcon = { Icon(Icons.Rounded.Lyrics, contentDescription = null, modifier = Modifier.size(18.dp)) },
                    colors = FilterChipDefaults.filterChipColors(
                        containerColor = Color.White.copy(alpha = 0.08f),
                        selectedContainerColor = CrimsonPrimary
                    )
                )
            }
            Spacer(modifier = Modifier.height(6.dp))
        }
    }

    if (showQueue) {
        ModalBottomSheet(
            onDismissRequest = { showQueue = false },
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
            containerColor = ObsidianSurface
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(520.dp)
                    .padding(horizontal = 12.dp)
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 8.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("Warteschlange (${state.queue.size})", style = MaterialTheme.typography.headlineSmall, modifier = Modifier.weight(1f))
                    Button(
                        onClick = { showSaveQueueDialog = true },
                        enabled = state.queue.isNotEmpty(),
                        colors = ButtonDefaults.buttonColors(containerColor = CrimsonPrimary)
                    ) {
                        Text("Als Playlist")
                    }
                    IconButton(onClick = { showQueue = false }) {
                        Icon(Icons.Rounded.Close, contentDescription = "Schließen")
                    }
                }

                val lazyListState = rememberLazyListState()
                val reorderState = rememberReorderableLazyListState(lazyListState) { from, to ->
                    onMoveQueueItem(from.index, to.index)
                }

                LazyColumn(
                    state = lazyListState,
                    contentPadding = PaddingValues(bottom = 24.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    itemsIndexed(state.queue, key = { idx, tr -> "${idx}_${tr.trackId}" }) { idx, tr ->
                        ReorderableItem(reorderState, key = "${idx}_${tr.trackId}") {
                            TrackRowItem(
                                track = tr,
                                isCurrent = idx == state.currentIndex,
                                onClick = { onSkipToQueueIndex(idx) },
                                dragHandle = {
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        IconButton(onClick = { onRemoveQueueItem(idx) }, modifier = Modifier.size(32.dp)) {
                                            Icon(Icons.Rounded.Delete, contentDescription = "Entfernen", tint = TextSecondary, modifier = Modifier.size(18.dp))
                                        }
                                        Icon(
                                            Icons.Rounded.DragHandle,
                                            contentDescription = "Verschieben",
                                            tint = TextSecondary,
                                            modifier = Modifier
                                                .padding(end = 6.dp)
                                                .draggableHandle()
                                        )
                                    }
                                }
                            )
                        }
                    }
                }
            }
        }
    }

    if (showSaveQueueDialog) {
        CreatePlaylistDialog(
            onCreate = { title, _ ->
                showSaveQueueDialog = false
                onSaveQueueAsPlaylist(title, state.queue)
            },
            onDismiss = { showSaveQueueDialog = false }
        )
    }
}

@Composable
private fun LyricsPanel(result: LyricsResult, positionMs: Long) {
    when (result) {
        LyricsResult.Idle, LyricsResult.Loading -> {
            CircularProgressIndicator(color = CrimsonPrimary)
        }
        LyricsResult.Empty -> {
            Text("Kein Songtext verfügbar.", color = TextSecondary, style = MaterialTheme.typography.titleMedium)
        }
        is LyricsResult.Success -> {
            val activeIndex = if (result.isSynced) {
                result.lines.indexOfLast { it.timestampMs <= positionMs }.coerceAtLeast(0)
            } else -1
            val listState = rememberLazyListState()

            LaunchedEffect(activeIndex) {
                if (result.isSynced && activeIndex >= 0) {
                    listState.animateScrollToItem((activeIndex - 2).coerceAtLeast(0))
                }
            }

            LazyColumn(
                state = listState,
                contentPadding = PaddingValues(vertical = 24.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                modifier = Modifier.fillMaxSize()
            ) {
                itemsIndexed(result.lines) { idx, line ->
                    val isActive = result.isSynced && idx == activeIndex
                    Text(
                        text = line.text.ifBlank { "♪" },
                        style = if (isActive) MaterialTheme.typography.headlineSmall else MaterialTheme.typography.titleMedium,
                        color = if (isActive || !result.isSynced) Color.White else Color.White.copy(alpha = 0.4f),
                        fontWeight = if (isActive) FontWeight.Bold else FontWeight.Normal,
                        textAlign = TextAlign.Center,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 8.dp)
                    )
                }
            }
        }
    }
}
