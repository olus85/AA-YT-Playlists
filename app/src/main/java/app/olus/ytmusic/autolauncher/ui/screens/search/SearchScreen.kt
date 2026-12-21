package app.olus.ytmusic.autolauncher.ui.screens.search

import android.app.Activity
import android.content.Intent
import android.speech.RecognizerIntent
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.PlaylistAdd
import androidx.compose.material.icons.rounded.Search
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
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.olus.ytmusic.autolauncher.R
import app.olus.ytmusic.autolauncher.domain.model.DomainTrack
import app.olus.ytmusic.autolauncher.ui.components.AddToPlaylistSheet
import app.olus.ytmusic.autolauncher.ui.components.TrackRowItem
import app.olus.ytmusic.autolauncher.ui.theme.CrimsonPrimary
import app.olus.ytmusic.autolauncher.ui.theme.EmeraldSuccess
import app.olus.ytmusic.autolauncher.ui.theme.ObsidianBg
import app.olus.ytmusic.autolauncher.ui.theme.ObsidianSurface
import app.olus.ytmusic.autolauncher.ui.theme.ObsidianSurfaceHigh
import app.olus.ytmusic.autolauncher.ui.theme.TextSecondary
import coil.compose.AsyncImage
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SearchScreen(
    viewModel: SearchViewModel,
    targetPlaylistId: Long?,
    bottomContentPadding: Dp,
    onBackFromTargetMode: (() -> Unit)? = null,
    onOpenPlaylist: (Long) -> Unit
) {
    val state by viewModel.uiState.collectAsState()
    val playlists by viewModel.playlists.collectAsState()
    val trackMembership by viewModel.trackMembership.collectAsState()
    val searchHistory by viewModel.searchHistory.collectAsState()
    val jellyfinEnabled by viewModel.jellyfinEnabled.collectAsState()
    val nowPlaying by viewModel.playerController.state.collectAsState()
    val message by viewModel.message.collectAsState()
    val previewDetail by viewModel.previewDetail.collectAsState()
    val isLoadingPreview by viewModel.isLoadingPreview.collectAsState()

    val snackbarHostState = remember { SnackbarHostState() }
    val keyboard = LocalSoftwareKeyboardController.current
    val context = LocalContext.current
    var trackForSheet by remember { mutableStateOf<DomainTrack?>(null) }

    LaunchedEffect(targetPlaylistId) {
        viewModel.setTargetPlaylist(targetPlaylistId)
    }

    LaunchedEffect(message) {
        message?.let {
            snackbarHostState.showSnackbar(it)
            viewModel.clearMessage()
        }
    }

    val voiceLauncher = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { res ->
        if (res.resultCode == Activity.RESULT_OK) {
            val spoken = res.data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)?.firstOrNull()
            if (!spoken.isNullOrBlank()) {
                viewModel.executeSearch(spoken)
            }
        }
    }

    fun startVoiceSearch() {
        runCatching {
            val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                putExtra(RecognizerIntent.EXTRA_LANGUAGE, Locale.getDefault())
                putExtra(RecognizerIntent.EXTRA_PROMPT, context.getString(R.string.voice_search_prompt))
            }
            voiceLauncher.launch(intent)
        }.onFailure {
            Toast.makeText(context, context.getString(R.string.voice_search_unavailable), Toast.LENGTH_SHORT).show()
        }
    }

    val filters = remember(jellyfinEnabled, state.targetPlaylistId) {
        buildList {
            add(SearchFilter.SONGS)
            if (state.targetPlaylistId == null) {
                add(SearchFilter.PLAYLISTS)
                add(SearchFilter.ALBUMS)
                add(SearchFilter.LIBRARY)
            }
            if (jellyfinEnabled) add(SearchFilter.JELLYFIN)
        }
    }

    val playlistTitleMap = remember(playlists) { playlists.associate { it.id to it.title } }

    Scaffold(
        containerColor = ObsidianBg,
        snackbarHost = { SnackbarHost(snackbarHostState) }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(top = padding.calculateTopPadding())
        ) {
            // Rapid-add banner when adding directly to a playlist
            if (state.targetPlaylistId != null) {
                Surface(
                    color = CrimsonPrimary.copy(alpha = 0.16f),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        IconButton(onClick = { onBackFromTargetMode?.invoke() }) {
                            Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Zurück")
                        }
                        Text(
                            text = "Songs hinzufügen zu „${state.targetPlaylistTitle ?: "Playlist"}“",
                            style = MaterialTheme.typography.titleSmall,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f)
                        )
                        TextButton(onClick = { onBackFromTargetMode?.invoke() }) {
                            Text("Fertig", color = CrimsonPrimary)
                        }
                    }
                }
            }

            // Search input bar
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                OutlinedTextField(
                    value = state.query,
                    onValueChange = { viewModel.onQueryChanged(it) },
                    placeholder = { Text("Songs, Künstler, Playlisten...") },
                    leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null) },
                    trailingIcon = {
                        Row {
                            if (state.query.isNotEmpty()) {
                                IconButton(onClick = { viewModel.onQueryChanged("") }) {
                                    Icon(Icons.Rounded.Close, contentDescription = "Löschen")
                                }
                            }
                            IconButton(onClick = { startVoiceSearch() }) {
                                Icon(Icons.Rounded.Mic, contentDescription = "Sprachsuche", tint = CrimsonPrimary)
                            }
                        }
                    },
                    singleLine = true,
                    shape = RoundedCornerShape(16.dp),
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                    keyboardActions = KeyboardActions(onSearch = {
                        keyboard?.hide()
                        viewModel.executeSearch()
                    }),
                    modifier = Modifier.fillMaxWidth()
                )
            }

            // Filter chips
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
                    .padding(horizontal = 14.dp, vertical = 2.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                filters.forEach { filter ->
                    val selected = state.activeFilter == filter
                    FilterChip(
                        selected = selected,
                        onClick = { viewModel.setFilter(filter) },
                        label = { Text(filter.label) },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = CrimsonPrimary,
                            selectedLabelColor = Color.White
                        )
                    )
                }
            }

            Spacer(modifier = Modifier.height(6.dp))

            when {
                state.isLoading -> {
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        CircularProgressIndicator(color = CrimsonPrimary)
                    }
                }
                state.suggestions.isNotEmpty() -> {
                    LazyColumn(
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp)
                    ) {
                        items(state.suggestions) { suggestion ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(10.dp))
                                    .clickable {
                                        keyboard?.hide()
                                        viewModel.executeSearch(suggestion)
                                    }
                                    .padding(horizontal = 12.dp, vertical = 12.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(Icons.Rounded.Search, contentDescription = null, tint = TextSecondary, modifier = Modifier.size(20.dp))
                                Spacer(modifier = Modifier.width(14.dp))
                                Text(suggestion, style = MaterialTheme.typography.bodyLarge)
                            }
                        }
                    }
                }
                !state.hasSearched -> {
                    LazyColumn(
                        contentPadding = PaddingValues(
                            start = 14.dp,
                            end = 14.dp,
                            top = 8.dp,
                            bottom = bottomContentPadding + 24.dp
                        )
                    ) {
                        if (searchHistory.isNotEmpty()) {
                            item {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text("Letzte Suchen", style = MaterialTheme.typography.titleMedium)
                                    TextButton(onClick = { viewModel.clearHistory() }) {
                                        Text("Leeren", color = TextSecondary)
                                    }
                                }
                            }
                            items(searchHistory) { item ->
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(10.dp))
                                        .clickable {
                                            keyboard?.hide()
                                            viewModel.executeSearch(item)
                                        }
                                        .padding(vertical = 10.dp, horizontal = 8.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Icon(Icons.Rounded.History, contentDescription = null, tint = TextSecondary, modifier = Modifier.size(20.dp))
                                    Spacer(modifier = Modifier.width(12.dp))
                                    Text(item, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
                                    IconButton(onClick = { viewModel.deleteHistoryQuery(item) }, modifier = Modifier.size(30.dp)) {
                                        Icon(Icons.Rounded.Close, contentDescription = "Entfernen", tint = TextSecondary, modifier = Modifier.size(16.dp))
                                    }
                                }
                            }
                        } else {
                            item {
                                Box(
                                    modifier = Modifier.fillMaxWidth().padding(48.dp),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Text(
                                        text = "Suche nach Songs, Künstlern, Alben oder Playlisten.\nTippe auf + um Songs sofort in deine Playlisten zu legen.",
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = TextSecondary
                                    )
                                }
                            }
                        }
                    }
                }
                state.error != null -> {
                    Box(Modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.Center) {
                        Text(state.error.orEmpty(), color = MaterialTheme.colorScheme.error)
                    }
                }
                state.activeFilter == SearchFilter.SONGS -> {
                    if (state.localResults.isEmpty() && state.songResults.isEmpty()) {
                        EmptySearchBox()
                    } else {
                        LazyColumn(
                            contentPadding = PaddingValues(
                                start = 8.dp,
                                end = 8.dp,
                                top = 4.dp,
                                bottom = bottomContentPadding + 24.dp
                            ),
                            verticalArrangement = Arrangement.spacedBy(2.dp)
                        ) {
                            if (state.localResults.isNotEmpty()) {
                                item(key = "header_local") {
                                    Text(
                                        text = "In deinen Playlisten",
                                        style = MaterialTheme.typography.titleSmall,
                                        color = EmeraldSuccess,
                                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                                    )
                                }
                                items(state.localResults, key = { "local_${it.entryId}" }) { item ->
                                    val memberPlaylists = trackMembership[item.track.trackId].orEmpty()
                                    val plNames = memberPlaylists.mapNotNull { playlistTitleMap[it] }.joinToString(", ")
                                        .ifBlank { playlistTitleMap[item.playlistId] ?: "Playlist" }
                                    val inTarget = state.targetPlaylistId?.let { it in memberPlaylists } == true
                                    TrackRowItem(
                                        track = item.track,
                                        isCurrent = nowPlaying.currentTrack?.trackId == item.track.trackId,
                                        subtitleOverride = "${item.track.artist} • $plNames",
                                        isSavedBadge = state.targetPlaylistId == null,
                                        addedCheckmark = inTarget,
                                        onClick = { viewModel.playerController.playPlaylistFromTrack(item.playlistId, item.track.trackId) },
                                        onAddClick = {
                                            if (state.targetPlaylistId != null) {
                                                viewModel.quickAddToTargetPlaylist(item.track)
                                            } else {
                                                trackForSheet = item.track
                                            }
                                        }
                                    )
                                }
                            }
                            if (state.songResults.isNotEmpty()) {
                                item(key = "header_yt") {
                                    Text(
                                        text = "YouTube Music",
                                        style = MaterialTheme.typography.titleSmall,
                                        color = TextSecondary,
                                        modifier = Modifier.padding(start = 10.dp, end = 10.dp, top = if (state.localResults.isNotEmpty()) 12.dp else 6.dp, bottom = 6.dp)
                                    )
                                }
                                items(state.songResults, key = { it.trackId }) { track ->
                                    val memberPlaylists = trackMembership[track.trackId].orEmpty()
                                    val inTarget = state.targetPlaylistId?.let { it in memberPlaylists } == true
                                    TrackRowItem(
                                        track = track,
                                        isCurrent = nowPlaying.currentTrack?.trackId == track.trackId,
                                        isSavedBadge = state.targetPlaylistId == null && memberPlaylists.isNotEmpty(),
                                        addedCheckmark = inTarget,
                                        onClick = { viewModel.playerController.playTrackWithRadio(track) },
                                        onAddClick = {
                                            if (state.targetPlaylistId != null) {
                                                viewModel.quickAddToTargetPlaylist(track)
                                            } else {
                                                trackForSheet = track
                                            }
                                        }
                                    )
                                }
                            }
                        }
                    }
                }
                state.activeFilter == SearchFilter.JELLYFIN -> {
                    val tracks = state.jellyfinResults
                    if (tracks.isEmpty()) {
                        EmptySearchBox()
                    } else {
                        LazyColumn(
                            contentPadding = PaddingValues(
                                start = 8.dp,
                                end = 8.dp,
                                top = 4.dp,
                                bottom = bottomContentPadding + 24.dp
                            ),
                            verticalArrangement = Arrangement.spacedBy(2.dp)
                        ) {
                            items(tracks, key = { it.trackId }) { track ->
                                val memberPlaylists = trackMembership[track.trackId].orEmpty()
                                val inTarget = state.targetPlaylistId?.let { it in memberPlaylists } == true
                                TrackRowItem(
                                    track = track,
                                    isCurrent = nowPlaying.currentTrack?.trackId == track.trackId,
                                    isSavedBadge = state.targetPlaylistId == null && memberPlaylists.isNotEmpty(),
                                    addedCheckmark = inTarget,
                                    onClick = { viewModel.playerController.playTrackWithRadio(track) },
                                    onAddClick = {
                                        if (state.targetPlaylistId != null) {
                                            viewModel.quickAddToTargetPlaylist(track)
                                        } else {
                                            trackForSheet = track
                                        }
                                    }
                                )
                            }
                        }
                    }
                }
                state.activeFilter == SearchFilter.LIBRARY -> {
                    if (state.localResults.isEmpty()) {
                        EmptySearchBox()
                    } else {
                        LazyColumn(
                            contentPadding = PaddingValues(
                                start = 8.dp,
                                end = 8.dp,
                                top = 4.dp,
                                bottom = bottomContentPadding + 24.dp
                            )
                        ) {
                            items(state.localResults, key = { it.entryId }) { item ->
                                val plTitle = playlistTitleMap[item.playlistId] ?: "Playlist"
                                TrackRowItem(
                                    track = item.track,
                                    isCurrent = nowPlaying.currentTrack?.trackId == item.track.trackId,
                                    subtitleOverride = "${item.track.artist} • $plTitle",
                                    onClick = { viewModel.playerController.playPlaylistFromTrack(item.playlistId, item.track.trackId) },
                                    onAddClick = { trackForSheet = item.track }
                                )
                            }
                        }
                    }
                }
                else -> {
                    if (state.collectionResults.isEmpty()) {
                        EmptySearchBox()
                    } else {
                        LazyColumn(
                            contentPadding = PaddingValues(
                                start = 12.dp,
                                end = 12.dp,
                                top = 4.dp,
                                bottom = bottomContentPadding + 24.dp
                            ),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            items(state.collectionResults, key = { it.browseId }) { col ->
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(14.dp))
                                        .background(ObsidianSurface)
                                        .clickable { viewModel.openCollectionPreview(col) }
                                        .padding(10.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    AsyncImage(
                                        model = col.thumbnailUrl,
                                        contentDescription = col.title,
                                        contentScale = ContentScale.Crop,
                                        modifier = Modifier
                                            .size(58.dp)
                                            .clip(RoundedCornerShape(10.dp))
                                            .background(ObsidianSurfaceHigh)
                                    )
                                    Spacer(modifier = Modifier.width(12.dp))
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(col.title, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                        if (col.subtitle.isNotBlank()) {
                                            Text(col.subtitle, style = MaterialTheme.typography.bodySmall, color = TextSecondary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                        }
                                    }
                                    IconButton(onClick = { viewModel.openCollectionPreview(col) }) {
                                        Icon(Icons.Rounded.PlaylistAdd, contentDescription = "Ansehen / Importieren", tint = CrimsonPrimary)
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    // Add to Playlist Sheet
    trackForSheet?.let { track ->
        AddToPlaylistSheet(
            tracksToAdd = listOf(track),
            playlists = playlists,
            trackMembership = trackMembership,
            onTogglePlaylist = { pid, tr -> viewModel.toggleTrackInPlaylist(pid, tr) },
            onAddBatchToPlaylist = { pid, list -> list.forEach { viewModel.toggleTrackInPlaylist(pid, it) } },
            onCreatePlaylistWithTracks = { title, list -> viewModel.createPlaylistWithTracks(title, list) },
            onDismiss = { trackForSheet = null }
        )
    }

    // Collection Preview & 1-Tap Import Sheet
    if (isLoadingPreview || previewDetail != null) {
        ModalBottomSheet(
            onDismissRequest = { viewModel.dismissPreview() },
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
            containerColor = ObsidianSurface
        ) {
            val detail = previewDetail
            if (isLoadingPreview || detail == null) {
                Box(Modifier.fillMaxWidth().height(220.dp), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator(color = CrimsonPrimary)
                }
            } else {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .fillMaxHeight(0.8f)
                        .padding(horizontal = 16.dp)
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        AsyncImage(
                            model = detail.thumbnailUrl,
                            contentDescription = detail.title,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.size(68.dp).clip(RoundedCornerShape(12.dp))
                        )
                        Spacer(modifier = Modifier.width(12.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(detail.title, style = MaterialTheme.typography.titleLarge, maxLines = 2, overflow = TextOverflow.Ellipsis)
                            Text("${detail.author.ifBlank { "YouTube Music" }} • ${detail.tracks.size} Songs", style = MaterialTheme.typography.bodySmall, color = TextSecondary)
                        }
                    }
                    Spacer(modifier = Modifier.height(12.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                        Button(
                            onClick = { viewModel.importPreviewCollection(detail) { id -> onOpenPlaylist(id) } },
                            colors = ButtonDefaults.buttonColors(containerColor = CrimsonPrimary),
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(Icons.Rounded.PlaylistAdd, contentDescription = null)
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Importieren")
                        }
                        OutlinedButton(
                            onClick = {
                                viewModel.playerController.playTracks(detail.tracks, 0, false)
                                viewModel.dismissPreview()
                            },
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(Icons.Rounded.PlayArrow, contentDescription = null)
                            Spacer(modifier = Modifier.width(4.dp))
                            Text("Abspielen")
                        }
                    }
                    Spacer(modifier = Modifier.height(10.dp))
                    LazyColumn(modifier = Modifier.weight(1f)) {
                        items(detail.tracks, key = { it.trackId }) { tr ->
                            TrackRowItem(
                                track = tr,
                                isCurrent = nowPlaying.currentTrack?.trackId == tr.trackId,
                                addedCheckmark = trackMembership[tr.trackId]?.isNotEmpty() == true,
                                onClick = {
                                    val idx = detail.tracks.indexOfFirst { it.trackId == tr.trackId }.coerceAtLeast(0)
                                    viewModel.playerController.playTracks(detail.tracks, idx, false)
                                },
                                onAddClick = { trackForSheet = tr }
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun EmptySearchBox() {
    Box(Modifier.fillMaxSize().padding(32.dp), contentAlignment = Alignment.Center) {
        Text("Keine Ergebnisse gefunden.", color = TextSecondary)
    }
}
