package app.olus.ytmusic.autolauncher.ui.screens.playlist

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.PlaylistAdd
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.DragHandle
import androidx.compose.material.icons.rounded.DriveFileMove
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.OfflinePin
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.SelectAll
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material.icons.rounded.Sort
import androidx.compose.material.icons.rounded.Sync
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Surface
import androidx.compose.material3.SwipeToDismissBox
import androidx.compose.material3.SwipeToDismissBoxValue
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.rememberSwipeToDismissBoxState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.olus.ytmusic.autolauncher.core.util.DurationFormatter
import app.olus.ytmusic.autolauncher.domain.model.DomainTrack
import app.olus.ytmusic.autolauncher.domain.model.PlaylistTrackItem
import app.olus.ytmusic.autolauncher.ui.components.AddToPlaylistSheet
import app.olus.ytmusic.autolauncher.ui.components.CoverPickerDialog
import app.olus.ytmusic.autolauncher.ui.components.MosaicCover
import app.olus.ytmusic.autolauncher.ui.components.TrackRowItem
import app.olus.ytmusic.autolauncher.ui.theme.CrimsonPrimary
import app.olus.ytmusic.autolauncher.ui.theme.EmeraldSuccess
import app.olus.ytmusic.autolauncher.ui.theme.ObsidianBg
import app.olus.ytmusic.autolauncher.ui.theme.ObsidianSurface
import app.olus.ytmusic.autolauncher.ui.theme.ObsidianSurfaceHigh
import app.olus.ytmusic.autolauncher.ui.theme.TextSecondary
import app.olus.ytmusic.autolauncher.ui.theme.rememberDominantColor
import sh.calvin.reorderable.ReorderableItem
import sh.calvin.reorderable.rememberReorderableLazyListState

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PlaylistDetailScreen(
    viewModel: PlaylistDetailViewModel,
    bottomContentPadding: Dp,
    onBack: () -> Unit,
    onAddSongsClick: (Long) -> Unit
) {
    val playlist by viewModel.playlist.collectAsState()
    val tracks by viewModel.tracks.collectAsState()
    val allPlaylists by viewModel.allPlaylists.collectAsState()
    val trackMembership by viewModel.trackMembership.collectAsState()
    val downloadStates by viewModel.downloadStates.collectAsState()
    val nowPlaying by viewModel.playerController.state.collectAsState()
    val isSyncing by viewModel.isSyncing.collectAsState()
    val message by viewModel.message.collectAsState()
    val undoEvent by viewModel.undoEvent.collectAsState()

    val snackbarHostState = remember { SnackbarHostState() }
    val haptic = LocalHapticFeedback.current

    var filterQuery by remember { mutableStateOf("") }
    var showSortMenu by remember { mutableStateOf(false) }
    var showMoreMenu by remember { mutableStateOf(false) }
    var showEditMetaDialog by remember { mutableStateOf(false) }
    var showCoverPicker by remember { mutableStateOf(false) }
    var showDeleteConfirm by remember { mutableStateOf(false) }
    var trackMenuItem by remember { mutableStateOf<PlaylistTrackItem?>(null) }
    var sheetTracksToCopy by remember { mutableStateOf<List<DomainTrack>?>(null) }
    var sheetMoveEntries by remember { mutableStateOf<List<PlaylistTrackItem>?>(null) }

    val selectedEntryIds = remember { mutableStateListOf<Long>() }
    val selectionMode = selectedEntryIds.isNotEmpty()

    LaunchedEffect(message) {
        message?.let {
            snackbarHostState.showSnackbar(it)
            viewModel.clearMessage()
        }
    }

    LaunchedEffect(undoEvent) {
        undoEvent?.let { ev ->
            val res = snackbarHostState.showSnackbar(
                message = ev.message,
                actionLabel = "Rückgängig",
                duration = SnackbarDuration.Short
            )
            if (res == SnackbarResult.ActionPerformed) {
                viewModel.undoRemove(ev)
            } else {
                viewModel.clearUndo()
            }
        }
    }

    val currentPlaylist = playlist
    val mosaicThumbs = remember(tracks) {
        tracks.mapNotNull { it.track.thumbnailUrl }.distinct().take(4)
    }
    val heroColor = rememberDominantColor(currentPlaylist?.customCoverUrl ?: mosaicThumbs.firstOrNull())
    val dlProgress = downloadStates[viewModel.playlistId]
    val totalDurationMs = remember(tracks) { tracks.sumOf { it.track.durationMs } }

    // Drag & drop working list (active when no filter is entered)
    val isFiltering = filterQuery.isNotBlank()
    var workingTracks by remember(tracks) { mutableStateOf(tracks) }
    val displayedTracks = remember(workingTracks, filterQuery) {
        if (filterQuery.isBlank()) workingTracks
        else workingTracks.filter {
            it.track.title.contains(filterQuery.trim(), ignoreCase = true) ||
                it.track.artist.contains(filterQuery.trim(), ignoreCase = true)
        }
    }

    val lazyListState = rememberLazyListState()
    val headerCount = 1
    val reorderState = rememberReorderableLazyListState(lazyListState) { from, to ->
        val fromIdx = from.index - headerCount
        val toIdx = to.index - headerCount
        if (!isFiltering && fromIdx in workingTracks.indices && toIdx in workingTracks.indices) {
            workingTracks = workingTracks.toMutableList().apply {
                add(toIdx, removeAt(fromIdx))
            }
            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
        }
    }

    Scaffold(
        containerColor = ObsidianBg,
        snackbarHost = { SnackbarHost(snackbarHostState) },
        topBar = {
            if (selectionMode) {
                TopAppBar(
                    colors = TopAppBarDefaults.topAppBarColors(containerColor = ObsidianSurfaceHigh),
                    navigationIcon = {
                        IconButton(onClick = { selectedEntryIds.clear() }) {
                            Icon(Icons.Rounded.Close, contentDescription = "Auswahl beenden")
                        }
                    },
                    title = { Text("${selectedEntryIds.size} ausgewählt") },
                    actions = {
                        IconButton(onClick = {
                            if (selectedEntryIds.size == tracks.size) selectedEntryIds.clear()
                            else {
                                selectedEntryIds.clear()
                                selectedEntryIds.addAll(tracks.map { it.entryId })
                            }
                        }) {
                            Icon(Icons.Rounded.SelectAll, contentDescription = "Alle auswählen")
                        }
                        IconButton(onClick = {
                            val chosen = tracks.filter { it.entryId in selectedEntryIds }
                            sheetTracksToCopy = chosen.map { it.track }
                        }) {
                            Icon(Icons.AutoMirrored.Rounded.PlaylistAdd, contentDescription = "Kopieren")
                        }
                        IconButton(onClick = {
                            sheetMoveEntries = tracks.filter { it.entryId in selectedEntryIds }
                        }) {
                            Icon(Icons.Rounded.DriveFileMove, contentDescription = "Verschieben")
                        }
                        IconButton(onClick = {
                            viewModel.removeEntries(selectedEntryIds.toList())
                            selectedEntryIds.clear()
                        }) {
                            Icon(Icons.Rounded.Delete, contentDescription = "Entfernen", tint = MaterialTheme.colorScheme.error)
                        }
                    }
                )
            } else {
                TopAppBar(
                    colors = TopAppBarDefaults.topAppBarColors(containerColor = Color.Transparent),
                    navigationIcon = {
                        IconButton(onClick = onBack) {
                            Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Zurück")
                        }
                    },
                    title = {},
                    actions = {
                        IconButton(onClick = { showEditMetaDialog = true }) {
                            Icon(Icons.Rounded.Edit, contentDescription = "Bearbeiten")
                        }
                        Box {
                            IconButton(onClick = { showSortMenu = true }) {
                                Icon(Icons.Rounded.Sort, contentDescription = "Sortieren")
                            }
                            DropdownMenu(expanded = showSortMenu, onDismissRequest = { showSortMenu = false }) {
                                DropdownMenuItem(text = { Text("Titel A–Z") }, onClick = { showSortMenu = false; viewModel.sortByTitle() })
                                DropdownMenuItem(text = { Text("Künstler A–Z") }, onClick = { showSortMenu = false; viewModel.sortByArtist() })
                                DropdownMenuItem(text = { Text("Neueste zuerst") }, onClick = { showSortMenu = false; viewModel.sortByNewest() })
                            }
                        }
                        Box {
                            IconButton(onClick = { showMoreMenu = true }) {
                                Icon(Icons.Rounded.MoreVert, contentDescription = "Mehr")
                            }
                            DropdownMenu(expanded = showMoreMenu, onDismissRequest = { showMoreMenu = false }) {
                                if (!currentPlaylist?.remotePlaylistId.isNullOrBlank()) {
                                    DropdownMenuItem(
                                        text = { Text("Smart-Sync (nur neue Songs)") },
                                        onClick = { showMoreMenu = false; viewModel.syncRemote(mirrorExact = false) }
                                    )
                                    DropdownMenuItem(
                                        text = { Text("Quelle exakt neu laden") },
                                        onClick = { showMoreMenu = false; viewModel.syncRemote(mirrorExact = true) }
                                    )
                                }
                                DropdownMenuItem(
                                    text = { Text("Cover ändern") },
                                    onClick = { showMoreMenu = false; showCoverPicker = true }
                                )
                                DropdownMenuItem(
                                    text = { Text("Playlist löschen", color = MaterialTheme.colorScheme.error) },
                                    onClick = { showMoreMenu = false; showDeleteConfirm = true }
                                )
                            }
                        }
                    }
                )
            }
        }
    ) { padding ->
        if (currentPlaylist == null) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                CircularProgressIndicator(color = CrimsonPrimary)
            }
            return@Scaffold
        }

        LazyColumn(
            state = lazyListState,
            modifier = Modifier
                .fillMaxSize()
                .background(
                    Brush.verticalGradient(
                        0.0f to heroColor.copy(alpha = 0.52f),
                        0.34f to ObsidianBg,
                        1.0f to ObsidianBg
                    )
                ),
            contentPadding = PaddingValues(
                top = padding.calculateTopPadding(),
                bottom = bottomContentPadding + 32.dp
            )
        ) {
            // Header item (index 0)
            item(key = "header") {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 20.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    MosaicCover(
                        customCoverUrl = currentPlaylist.customCoverUrl,
                        mosaicThumbnails = mosaicThumbs,
                        fallbackTitle = currentPlaylist.title,
                        cornerRadius = 18.dp,
                        modifier = Modifier
                            .size(196.dp)
                            .clickable { showCoverPicker = true }
                    )
                    Spacer(modifier = Modifier.height(16.dp))
                    Text(
                        text = currentPlaylist.title,
                        style = MaterialTheme.typography.headlineMedium,
                        fontWeight = FontWeight.Bold,
                        textAlign = TextAlign.Center
                    )
                    if (currentPlaylist.description.isNotBlank()) {
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            text = currentPlaylist.description,
                            style = MaterialTheme.typography.bodySmall,
                            color = TextSecondary,
                            textAlign = TextAlign.Center,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    Spacer(modifier = Modifier.height(6.dp))
                    val statsText = buildString {
                        append(if (tracks.size == 1) "1 Song" else "${tracks.size} Songs")
                        val dur = DurationFormatter.formatTotalDurationGerman(totalDurationMs)
                        if (dur.isNotBlank()) append(" • $dur")
                        if (currentPlaylist.isOfflinePinned && dlProgress != null) {
                            append(" • Offline ${dlProgress.cachedTracks}/${dlProgress.totalTracks}")
                        }
                    }
                    Text(text = statsText, style = MaterialTheme.typography.bodySmall, color = TextSecondary)
                    Spacer(modifier = Modifier.height(16.dp))

                    // Primary Play / Shuffle Row
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Button(
                            onClick = { viewModel.playerController.playPlaylist(viewModel.playlistId, 0, false) },
                            enabled = tracks.isNotEmpty(),
                            colors = ButtonDefaults.buttonColors(containerColor = CrimsonPrimary),
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier.weight(1f).height(48.dp)
                        ) {
                            Icon(Icons.Rounded.PlayArrow, contentDescription = null)
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Abspielen")
                        }
                        OutlinedButton(
                            onClick = { viewModel.playerController.playPlaylist(viewModel.playlistId, 0, true) },
                            enabled = tracks.isNotEmpty(),
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier.weight(1f).height(48.dp)
                        ) {
                            Icon(Icons.Rounded.Shuffle, contentDescription = null)
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Shuffle")
                        }
                    }
                    Spacer(modifier = Modifier.height(10.dp))

                    // Editor Actions Row (+ Songs, Offline, Sync)
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Surface(
                            onClick = { onAddSongsClick(viewModel.playlistId) },
                            color = ObsidianSurfaceHigh,
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.weight(1f).height(42.dp)
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.Center
                            ) {
                                Icon(Icons.Rounded.Add, contentDescription = null, tint = CrimsonPrimary, modifier = Modifier.size(18.dp))
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("Songs hinzufügen", style = MaterialTheme.typography.labelLarge)
                            }
                        }

                        Surface(
                            onClick = { viewModel.toggleOfflineDownload() },
                            color = ObsidianSurfaceHigh,
                            shape = CircleShape,
                            modifier = Modifier.size(42.dp)
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                when {
                                    dlProgress?.isDownloading == true -> CircularProgressIndicator(
                                        progress = { dlProgress.fraction },
                                        strokeWidth = 2.5.dp,
                                        color = EmeraldSuccess,
                                        modifier = Modifier.size(22.dp)
                                    )
                                    currentPlaylist.isOfflinePinned -> Icon(
                                        Icons.Rounded.OfflinePin,
                                        contentDescription = "Offline aktiv",
                                        tint = EmeraldSuccess
                                    )
                                    else -> Icon(
                                        Icons.Rounded.Download,
                                        contentDescription = "Offline speichern",
                                        tint = Color.White
                                    )
                                }
                            }
                        }

                        if (!currentPlaylist.remotePlaylistId.isNullOrBlank()) {
                            Surface(
                                onClick = { viewModel.syncRemote(mirrorExact = false) },
                                color = ObsidianSurfaceHigh,
                                shape = CircleShape,
                                modifier = Modifier.size(42.dp)
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    if (isSyncing) {
                                        CircularProgressIndicator(strokeWidth = 2.dp, modifier = Modifier.size(18.dp), color = CrimsonPrimary)
                                    } else {
                                        Icon(Icons.Rounded.Sync, contentDescription = "Smart-Sync", tint = Color.White)
                                    }
                                }
                            }
                        }
                    }

                    if (tracks.size > 5) {
                        Spacer(modifier = Modifier.height(12.dp))
                        OutlinedTextField(
                            value = filterQuery,
                            onValueChange = { filterQuery = it },
                            placeholder = { Text("In Playlist suchen...") },
                            leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null) },
                            trailingIcon = {
                                if (filterQuery.isNotEmpty()) {
                                    IconButton(onClick = { filterQuery = "" }) {
                                        Icon(Icons.Rounded.Close, contentDescription = "Löschen")
                                    }
                                }
                            },
                            singleLine = true,
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                    Spacer(modifier = Modifier.height(12.dp))
                }
            }

            if (displayedTracks.isEmpty()) {
                item(key = "empty") {
                    Box(
                        modifier = Modifier.fillMaxWidth().padding(36.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Text(
                                text = if (filterQuery.isNotBlank()) "Keine passenden Songs" else "Diese Playlist ist noch leer",
                                style = MaterialTheme.typography.titleMedium,
                                color = TextSecondary
                            )
                            Spacer(modifier = Modifier.height(8.dp))
                            if (filterQuery.isBlank()) {
                                Button(
                                    onClick = { onAddSongsClick(viewModel.playlistId) },
                                    colors = ButtonDefaults.buttonColors(containerColor = CrimsonPrimary)
                                ) {
                                    Text("Erste Songs suchen")
                                }
                            }
                        }
                    }
                }
            } else {
                itemsIndexed(displayedTracks, key = { _, item -> item.entryId }) { index, item ->
                    ReorderableItem(reorderState, key = item.entryId) {
                        val dismissState = rememberSwipeToDismissBoxState(
                            confirmValueChange = { value ->
                                if (!selectionMode && value == SwipeToDismissBoxValue.EndToStart) {
                                    viewModel.removeEntries(listOf(item.entryId))
                                    true
                                } else {
                                    false
                                }
                            }
                        )

                        SwipeToDismissBox(
                            state = dismissState,
                            enableDismissFromStartToEnd = false,
                            enableDismissFromEndToStart = !selectionMode,
                            backgroundContent = {
                                Box(
                                    modifier = Modifier
                                        .fillMaxSize()
                                        .padding(horizontal = 12.dp, vertical = 2.dp)
                                        .clip(RoundedCornerShape(12.dp))
                                        .background(CrimsonPrimary.copy(alpha = 0.85f))
                                        .padding(end = 20.dp),
                                    contentAlignment = Alignment.CenterEnd
                                ) {
                                    Icon(Icons.Rounded.Delete, contentDescription = "Löschen", tint = Color.White)
                                }
                            }
                        ) {
                            Box(modifier = Modifier.padding(horizontal = 8.dp)) {
                                TrackRowItem(
                                    track = item.track,
                                    isCurrent = nowPlaying.currentTrack?.trackId == item.track.trackId,
                                    isSelected = item.entryId in selectedEntryIds,
                                    selectionMode = selectionMode,
                                    onClick = {
                                        if (selectionMode) {
                                            if (item.entryId in selectedEntryIds) selectedEntryIds.remove(item.entryId)
                                            else selectedEntryIds.add(item.entryId)
                                        } else {
                                            val realIdx = tracks.indexOfFirst { it.entryId == item.entryId }.coerceAtLeast(0)
                                            viewModel.playerController.playPlaylist(viewModel.playlistId, realIdx, false)
                                        }
                                    },
                                    onLongClick = {
                                        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                        if (item.entryId !in selectedEntryIds) selectedEntryIds.add(item.entryId)
                                    },
                                    onMenuClick = if (selectionMode) null else ({ trackMenuItem = item }),
                                    dragHandle = if (!isFiltering && !selectionMode) ({
                                        Icon(
                                            Icons.Rounded.DragHandle,
                                            contentDescription = "Umsortieren",
                                            tint = TextSecondary.copy(alpha = 0.6f),
                                            modifier = Modifier
                                                .padding(start = 2.dp, end = 6.dp)
                                                .size(22.dp)
                                                .draggableHandle(
                                                    onDragStopped = { viewModel.saveOrder(workingTracks) }
                                                )
                                        )
                                    }) else null
                                )
                                DropdownMenu(
                                    expanded = trackMenuItem?.entryId == item.entryId,
                                    onDismissRequest = { trackMenuItem = null }
                                ) {
                                    DropdownMenuItem(
                                        text = { Text("Als Nächstes abspielen") },
                                        onClick = { trackMenuItem = null; viewModel.playerController.playNext(item.track) }
                                    )
                                    DropdownMenuItem(
                                        text = { Text("Ans Ende der Warteschlange") },
                                        onClick = { trackMenuItem = null; viewModel.playerController.addToQueue(item.track) }
                                    )
                                    DropdownMenuItem(
                                        text = { Text("Zu weiterer Playlist...") },
                                        onClick = { trackMenuItem = null; sheetTracksToCopy = listOf(item.track) }
                                    )
                                    DropdownMenuItem(
                                        text = { Text("Verschieben nach...") },
                                        onClick = { trackMenuItem = null; sheetMoveEntries = listOf(item) }
                                    )
                                    DropdownMenuItem(
                                        text = { Text("Song-Radio starten") },
                                        onClick = { trackMenuItem = null; viewModel.playerController.playTrackWithRadio(item.track) }
                                    )
                                    DropdownMenuItem(
                                        text = { Text("Auswählen (Mehrfach)") },
                                        onClick = { trackMenuItem = null; selectedEntryIds.add(item.entryId) }
                                    )
                                    DropdownMenuItem(
                                        text = { Text("Entfernen", color = MaterialTheme.colorScheme.error) },
                                        onClick = { trackMenuItem = null; viewModel.removeEntries(listOf(item.entryId)) }
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    if (showEditMetaDialog && currentPlaylist != null) {
        var title by remember { mutableStateOf(currentPlaylist.title) }
        var desc by remember { mutableStateOf(currentPlaylist.description) }
        AlertDialog(
            onDismissRequest = { showEditMetaDialog = false },
            containerColor = ObsidianSurface,
            title = { Text("Playlist bearbeiten") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedTextField(value = title, onValueChange = { title = it }, label = { Text("Name") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                    OutlinedTextField(value = desc, onValueChange = { desc = it }, label = { Text("Beschreibung") }, maxLines = 2, modifier = Modifier.fillMaxWidth())
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        viewModel.updateMeta(title, desc, currentPlaylist.customCoverUrl)
                        showEditMetaDialog = false
                    },
                    enabled = title.isNotBlank(),
                    colors = ButtonDefaults.buttonColors(containerColor = CrimsonPrimary)
                ) { Text("Speichern") }
            },
            dismissButton = { TextButton(onClick = { showEditMetaDialog = false }) { Text("Abbrechen") } }
        )
    }

    if (showCoverPicker && currentPlaylist != null) {
        CoverPickerDialog(
            initialQuery = currentPlaylist.title,
            currentCoverUrl = currentPlaylist.customCoverUrl,
            coverSearchClient = viewModel.coverSearchClient,
            onSelectCover = { viewModel.updateCover(it) },
            onDismiss = { showCoverPicker = false }
        )
    }

    sheetTracksToCopy?.let { toCopy ->
        AddToPlaylistSheet(
            tracksToAdd = toCopy,
            playlists = allPlaylists,
            trackMembership = trackMembership,
            onTogglePlaylist = { pid, tr -> viewModel.toggleTrackInPlaylist(pid, tr) },
            onAddBatchToPlaylist = { pid, list ->
                viewModel.copyTracksToPlaylist(pid, list)
                selectedEntryIds.clear()
            },
            onCreatePlaylistWithTracks = { name, list ->
                viewModel.createPlaylistWithTracks(name, list)
                selectedEntryIds.clear()
            },
            onDismiss = { sheetTracksToCopy = null }
        )
    }

    sheetMoveEntries?.let { entriesToMove ->
        val otherPlaylists = allPlaylists.filter { it.id != viewModel.playlistId }
        AddToPlaylistSheet(
            tracksToAdd = entriesToMove.map { it.track },
            playlists = otherPlaylists,
            trackMembership = trackMembership,
            onTogglePlaylist = { pid, _ ->
                viewModel.moveEntriesToPlaylist(pid, entriesToMove)
                selectedEntryIds.clear()
                sheetMoveEntries = null
            },
            onAddBatchToPlaylist = { pid, _ ->
                viewModel.moveEntriesToPlaylist(pid, entriesToMove)
                selectedEntryIds.clear()
            },
            onCreatePlaylistWithTracks = { name, list ->
                viewModel.createPlaylistWithTracks(name, list)
                viewModel.removeEntries(entriesToMove.map { it.entryId })
                selectedEntryIds.clear()
            },
            onDismiss = { sheetMoveEntries = null }
        )
    }

    if (showDeleteConfirm && currentPlaylist != null) {
        AlertDialog(
            onDismissRequest = { showDeleteConfirm = false },
            containerColor = ObsidianSurface,
            title = { Text("Playlist löschen?") },
            text = { Text("\"${currentPlaylist.title}\" dauerhaft entfernen?") },
            confirmButton = {
                Button(
                    onClick = { showDeleteConfirm = false; viewModel.deletePlaylist(onBack) },
                    colors = ButtonDefaults.buttonColors(containerColor = CrimsonPrimary)
                ) { Text("Löschen") }
            },
            dismissButton = { TextButton(onClick = { showDeleteConfirm = false }) { Text("Abbrechen") } }
        )
    }
}
