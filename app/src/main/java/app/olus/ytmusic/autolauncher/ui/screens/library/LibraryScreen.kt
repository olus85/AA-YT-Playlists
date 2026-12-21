package app.olus.ytmusic.autolauncher.ui.screens.library

import android.content.ClipboardManager
import android.content.Context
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
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AccountCircle
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Cloud
import androidx.compose.material.icons.rounded.DragHandle
import androidx.compose.material.icons.rounded.GridView
import androidx.compose.material.icons.rounded.Link
import androidx.compose.material.icons.rounded.PlaylistAdd
import androidx.compose.material.icons.rounded.QueueMusic
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.SwapVert
import androidx.compose.material.icons.rounded.ViewList
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import app.olus.ytmusic.autolauncher.domain.model.PlaylistSummary
import app.olus.ytmusic.autolauncher.ui.components.CreatePlaylistDialog
import app.olus.ytmusic.autolauncher.ui.components.MultiSelectImportDialog
import app.olus.ytmusic.autolauncher.ui.components.PlaylistGridCard
import app.olus.ytmusic.autolauncher.ui.components.PlaylistListRow
import app.olus.ytmusic.autolauncher.ui.components.YouTubeLoginDialog
import app.olus.ytmusic.autolauncher.ui.theme.CrimsonPrimary
import app.olus.ytmusic.autolauncher.ui.theme.CyanSecondary
import app.olus.ytmusic.autolauncher.ui.theme.ObsidianBg
import app.olus.ytmusic.autolauncher.ui.theme.ObsidianSurface
import app.olus.ytmusic.autolauncher.ui.theme.ObsidianSurfaceHigh
import app.olus.ytmusic.autolauncher.ui.theme.TextSecondary
import sh.calvin.reorderable.ReorderableItem
import sh.calvin.reorderable.rememberReorderableLazyListState

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LibraryScreen(
    viewModel: LibraryViewModel,
    bottomContentPadding: androidx.compose.ui.unit.Dp,
    onOpenPlaylist: (Long) -> Unit
) {
    val playlists by viewModel.playlists.collectAsState()
    val gridMode by viewModel.gridMode.collectAsState()
    val jellyfinEnabled by viewModel.jellyfinEnabled.collectAsState()
    val isYtLoggedIn by viewModel.isYtLoggedIn.collectAsState()
    val isBusy by viewModel.isBusy.collectAsState()
    val message by viewModel.message.collectAsState()
    val importDialog by viewModel.importDialog.collectAsState()

    val snackbarHostState = remember { SnackbarHostState() }
    val context = LocalContext.current
    val haptic = LocalHapticFeedback.current

    var filterQuery by remember { mutableStateOf("") }
    var reorderMode by remember { mutableStateOf(false) }
    var showAddSheet by remember { mutableStateOf(false) }
    var showCreateDialog by remember { mutableStateOf(false) }
    var showUrlImportDialog by remember { mutableStateOf(false) }
    var showYtLoginDialog by remember { mutableStateOf(false) }
    var menuPlaylist by remember { mutableStateOf<PlaylistSummary?>(null) }
    var deleteConfirmPlaylist by remember { mutableStateOf<PlaylistSummary?>(null) }

    LaunchedEffect(message) {
        message?.let {
            snackbarHostState.showSnackbar(it)
            viewModel.clearMessage()
        }
    }

    val filtered = remember(playlists, filterQuery) {
        if (filterQuery.isBlank()) playlists
        else playlists.filter { it.title.contains(filterQuery.trim(), ignoreCase = true) }
    }

    Scaffold(
        containerColor = ObsidianBg,
        snackbarHost = { SnackbarHost(snackbarHostState) },
        topBar = {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(containerColor = ObsidianBg),
                title = {
                    Column {
                        Text(
                            text = if (reorderMode) "Reihenfolge ändern" else "AutoBeats",
                            style = MaterialTheme.typography.headlineMedium,
                            fontWeight = FontWeight.Bold
                        )
                        if (playlists.isNotEmpty() && !reorderMode) {
                            Text(
                                text = if (playlists.size == 1) "1 Playlist" else "${playlists.size} Playlisten",
                                style = MaterialTheme.typography.bodySmall,
                                color = TextSecondary
                            )
                        }
                    }
                },
                actions = {
                    if (isBusy) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(20.dp).padding(end = 6.dp),
                            strokeWidth = 2.dp,
                            color = CrimsonPrimary
                        )
                    }
                    if (playlists.size > 1) {
                        IconButton(onClick = { reorderMode = !reorderMode }) {
                            Icon(
                                imageVector = if (reorderMode) Icons.Rounded.Check else Icons.Rounded.SwapVert,
                                contentDescription = "Sortieren",
                                tint = if (reorderMode) CrimsonPrimary else Color.White
                            )
                        }
                    }
                    if (!reorderMode) {
                        IconButton(onClick = { viewModel.toggleGridMode() }) {
                            Icon(
                                imageVector = if (gridMode) Icons.Rounded.ViewList else Icons.Rounded.GridView,
                                contentDescription = "Ansicht wechseln"
                            )
                        }
                    }
                }
            )
        },
        floatingActionButton = {
            if (!reorderMode) {
                ExtendedFloatingActionButton(
                    onClick = { showAddSheet = true },
                    containerColor = CrimsonPrimary,
                    contentColor = Color.White,
                    icon = { Icon(Icons.Rounded.Add, contentDescription = null) },
                    text = { Text("Hinzufügen") },
                    modifier = Modifier.padding(bottom = bottomContentPadding)
                )
            }
        }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
        ) {
            if (!reorderMode && playlists.size > 4) {
                OutlinedTextField(
                    value = filterQuery,
                    onValueChange = { filterQuery = it },
                    placeholder = { Text("Playlisten filtern...") },
                    leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null) },
                    trailingIcon = {
                        if (filterQuery.isNotEmpty()) {
                            IconButton(onClick = { filterQuery = "" }) {
                                Icon(Icons.Rounded.Close, contentDescription = "Löschen")
                            }
                        }
                    },
                    singleLine = true,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 6.dp)
                )
            }

            if (filtered.isEmpty()) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(bottom = bottomContentPadding + 40.dp, start = 28.dp, end = 28.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Box(
                            modifier = Modifier
                                .size(86.dp)
                                .clip(CircleShape)
                                .background(CrimsonPrimary.copy(alpha = 0.14f)),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                Icons.Rounded.QueueMusic,
                                contentDescription = null,
                                tint = CrimsonPrimary,
                                modifier = Modifier.size(44.dp)
                            )
                        }
                        Spacer(modifier = Modifier.height(16.dp))
                        Text(
                            text = if (filterQuery.isNotBlank()) "Keine Treffer" else "Starte deine Musikbibliothek",
                            style = MaterialTheme.typography.headlineSmall,
                            textAlign = TextAlign.Center
                        )
                        Spacer(modifier = Modifier.height(6.dp))
                        Text(
                            text = "Erstelle eigene Playlisten oder importiere sie direkt mit einem Tipp aus deinem YouTube-Konto.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = TextSecondary,
                            textAlign = TextAlign.Center
                        )
                        Spacer(modifier = Modifier.height(18.dp))
                        Button(
                            onClick = { showAddSheet = true },
                            colors = ButtonDefaults.buttonColors(containerColor = CrimsonPrimary)
                        ) {
                            Icon(Icons.Rounded.Add, contentDescription = null)
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Playlist hinzufügen")
                        }
                    }
                }
            } else if (reorderMode) {
                var workingOrder by remember(playlists) { mutableStateOf(playlists) }
                val lazyListState = rememberLazyListState()
                val reorderState = rememberReorderableLazyListState(lazyListState) { from, to ->
                    workingOrder = workingOrder.toMutableList().apply {
                        add(to.index, removeAt(from.index))
                    }
                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                }

                LazyColumn(
                    state = lazyListState,
                    contentPadding = PaddingValues(
                        start = 16.dp,
                        end = 16.dp,
                        top = 8.dp,
                        bottom = bottomContentPadding + 24.dp
                    ),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    items(workingOrder, key = { it.id }) { playlist ->
                        ReorderableItem(reorderState, key = playlist.id) {
                            PlaylistListRow(
                                playlist = playlist,
                                onClick = {},
                                onPlayClick = {},
                                onMenuClick = {},
                                trailingContent = {
                                    Icon(
                                        Icons.Rounded.DragHandle,
                                        contentDescription = "Ziehen",
                                        tint = TextSecondary,
                                        modifier = Modifier
                                            .padding(8.dp)
                                            .draggableHandle(
                                                onDragStopped = { viewModel.savePlaylistOrder(workingOrder) }
                                            )
                                    )
                                }
                            )
                        }
                    }
                }
            } else if (gridMode) {
                LazyVerticalGrid(
                    columns = GridCells.Fixed(2),
                    contentPadding = PaddingValues(
                        start = 14.dp,
                        end = 14.dp,
                        top = 8.dp,
                        bottom = bottomContentPadding + 88.dp
                    ),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    items(filtered, key = { it.id }) { playlist ->
                        Box {
                            PlaylistGridCard(
                                playlist = playlist,
                                onClick = { onOpenPlaylist(playlist.id) },
                                onPlayClick = { viewModel.playerController.playPlaylist(playlist.id, shuffle = true) },
                                onMenuClick = { menuPlaylist = playlist }
                            )
                            PlaylistOverflowMenu(
                                expanded = menuPlaylist?.id == playlist.id,
                                playlist = playlist,
                                onDismiss = { menuPlaylist = null },
                                onPlay = { viewModel.playerController.playPlaylist(playlist.id, shuffle = false) },
                                onShuffle = { viewModel.playerController.playPlaylist(playlist.id, shuffle = true) },
                                onToggleOffline = { viewModel.toggleOfflinePin(playlist) },
                                onEdit = { onOpenPlaylist(playlist.id) },
                                onDelete = { deleteConfirmPlaylist = playlist }
                            )
                        }
                    }
                }
            } else {
                LazyColumn(
                    contentPadding = PaddingValues(
                        start = 14.dp,
                        end = 14.dp,
                        top = 8.dp,
                        bottom = bottomContentPadding + 88.dp
                    ),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    items(filtered, key = { it.id }) { playlist ->
                        Box {
                            PlaylistListRow(
                                playlist = playlist,
                                onClick = { onOpenPlaylist(playlist.id) },
                                onPlayClick = { viewModel.playerController.playPlaylist(playlist.id, shuffle = false) },
                                onMenuClick = { menuPlaylist = playlist }
                            )
                            PlaylistOverflowMenu(
                                expanded = menuPlaylist?.id == playlist.id,
                                playlist = playlist,
                                onDismiss = { menuPlaylist = null },
                                onPlay = { viewModel.playerController.playPlaylist(playlist.id, shuffle = false) },
                                onShuffle = { viewModel.playerController.playPlaylist(playlist.id, shuffle = true) },
                                onToggleOffline = { viewModel.toggleOfflinePin(playlist) },
                                onEdit = { onOpenPlaylist(playlist.id) },
                                onDelete = { deleteConfirmPlaylist = playlist }
                            )
                        }
                    }
                }
            }
        }
    }

    if (showAddSheet) {
        ModalBottomSheet(
            onDismissRequest = { showAddSheet = false },
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
            containerColor = ObsidianSurface
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp)
                    .padding(bottom = 28.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text("Hinzufügen oder importieren", style = MaterialTheme.typography.headlineSmall)
                Spacer(modifier = Modifier.height(4.dp))

                SheetActionRow(
                    icon = Icons.Rounded.PlaylistAdd,
                    iconTint = CrimsonPrimary,
                    title = "Neue Playlist erstellen",
                    subtitle = "Eigene Playlist frei zusammenstellen",
                    onClick = { showAddSheet = false; showCreateDialog = true }
                )
                SheetActionRow(
                    icon = Icons.Rounded.AccountCircle,
                    iconTint = CrimsonPrimary,
                    title = "Aus meinem YouTube-Konto",
                    subtitle = if (isYtLoggedIn) "Verbunden • Playlists auswählen & importieren" else "Anmelden & alle Playlisten auf einmal holen",
                    onClick = {
                        showAddSheet = false
                        if (isYtLoggedIn) viewModel.openYouTubeAccountImport()
                        else showYtLoginDialog = true
                    }
                )
                SheetActionRow(
                    icon = Icons.Rounded.Link,
                    iconTint = CyanSecondary,
                    title = "YouTube-Link importieren",
                    subtitle = "Playlist- oder Album-URL einfügen",
                    onClick = { showAddSheet = false; showUrlImportDialog = true }
                )
                if (jellyfinEnabled && viewModel.jellyfinClient.isConfigured) {
                    SheetActionRow(
                        icon = Icons.Rounded.Cloud,
                        iconTint = CyanSecondary,
                        title = "Aus Jellyfin importieren",
                        subtitle = "Alben oder Playlisten vom Server laden",
                        onClick = { showAddSheet = false; viewModel.openJellyfinImport() }
                    )
                }
            }
        }
    }

    if (showCreateDialog) {
        CreatePlaylistDialog(
            onCreate = { title, desc ->
                showCreateDialog = false
                viewModel.createPlaylist(title, desc) { id -> onOpenPlaylist(id) }
            },
            onDismiss = { showCreateDialog = false }
        )
    }

    if (showUrlImportDialog) {
        var urlText by remember { mutableStateOf("") }
        val clipUrl = remember {
            val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
            cm?.primaryClip?.getItemAt(0)?.text?.toString()
                ?.takeIf { it.contains("youtube.com") || it.contains("youtu.be") }
        }
        AlertDialog(
            onDismissRequest = { showUrlImportDialog = false },
            containerColor = ObsidianSurface,
            title = { Text("YouTube-Playlist importieren") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = urlText,
                        onValueChange = { urlText = it },
                        label = { Text("Playlist- oder Album-URL") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    if (clipUrl != null && urlText.isBlank()) {
                        TextButton(onClick = { urlText = clipUrl }) {
                            Text("Aus Zwischenablage einfügen", color = CyanSecondary)
                        }
                    }
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        showUrlImportDialog = false
                        viewModel.importFromUrl(urlText) { id -> onOpenPlaylist(id) }
                    },
                    enabled = urlText.isNotBlank(),
                    colors = ButtonDefaults.buttonColors(containerColor = CrimsonPrimary)
                ) { Text("Importieren") }
            },
            dismissButton = {
                TextButton(onClick = { showUrlImportDialog = false }) { Text("Abbrechen") }
            }
        )
    }

    if (showYtLoginDialog) {
        YouTubeLoginDialog(
            onSessionCaptured = { session ->
                showYtLoginDialog = false
                viewModel.saveYouTubeSession(session, openImportAfter = true)
            },
            onDismiss = { showYtLoginDialog = false }
        )
    }

    if (importDialog.visible) {
        MultiSelectImportDialog(
            title = importDialog.title,
            items = importDialog.items,
            isLoading = importDialog.isLoading,
            errorMessage = importDialog.error,
            importStatus = importDialog.statusMessage,
            onImportSelected = { viewModel.importSelectedCollections(it) },
            onDismiss = { viewModel.dismissImportDialog() }
        )
    }

    deleteConfirmPlaylist?.let { pl ->
        AlertDialog(
            onDismissRequest = { deleteConfirmPlaylist = null },
            containerColor = ObsidianSurface,
            title = { Text("Playlist löschen?") },
            text = { Text("\"${pl.title}\" und alle zugehörigen Einträge wirklich löschen?") },
            confirmButton = {
                Button(
                    onClick = {
                        viewModel.deletePlaylist(pl.id)
                        deleteConfirmPlaylist = null
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = CrimsonPrimary)
                ) { Text("Löschen") }
            },
            dismissButton = {
                TextButton(onClick = { deleteConfirmPlaylist = null }) { Text("Abbrechen") }
            }
        )
    }
}

@Composable
private fun SheetActionRow(
    icon: ImageVector,
    iconTint: Color,
    title: String,
    subtitle: String,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(ObsidianSurfaceHigh)
            .clickable(onClick = onClick)
            .padding(14.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .size(42.dp)
                .clip(CircleShape)
                .background(iconTint.copy(alpha = 0.14f)),
            contentAlignment = Alignment.Center
        ) {
            Icon(icon, contentDescription = null, tint = iconTint, modifier = Modifier.size(22.dp))
        }
        Spacer(modifier = Modifier.width(14.dp))
        Column {
            Text(title, style = MaterialTheme.typography.titleMedium)
            Text(subtitle, style = MaterialTheme.typography.bodySmall, color = TextSecondary)
        }
    }
}

@Composable
private fun PlaylistOverflowMenu(
    expanded: Boolean,
    playlist: PlaylistSummary,
    onDismiss: () -> Unit,
    onPlay: () -> Unit,
    onShuffle: () -> Unit,
    onToggleOffline: () -> Unit,
    onEdit: () -> Unit,
    onDelete: () -> Unit
) {
    DropdownMenu(expanded = expanded, onDismissRequest = onDismiss) {
        DropdownMenuItem(text = { Text("Abspielen") }, onClick = { onDismiss(); onPlay() })
        DropdownMenuItem(text = { Text("Shuffle abspielen") }, onClick = { onDismiss(); onShuffle() })
        DropdownMenuItem(text = { Text("Bearbeiten") }, onClick = { onDismiss(); onEdit() })
        DropdownMenuItem(
            text = { Text(if (playlist.isOfflinePinned) "Offline entfernen" else "Offline speichern") },
            onClick = { onDismiss(); onToggleOffline() }
        )
        DropdownMenuItem(
            text = { Text("Löschen", color = MaterialTheme.colorScheme.error) },
            onClick = { onDismiss(); onDelete() }
        )
    }
}
