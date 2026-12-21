package app.olus.ytmusic.autolauncher.ui.navigation

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.LibraryMusic
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import app.olus.ytmusic.autolauncher.data.preferences.AppSettings
import app.olus.ytmusic.autolauncher.data.remote.lyrics.LrclibClient
import app.olus.ytmusic.autolauncher.data.repository.LibraryRepository
import app.olus.ytmusic.autolauncher.domain.model.DomainTrack
import app.olus.ytmusic.autolauncher.domain.model.PlaylistSummary
import app.olus.ytmusic.autolauncher.media.PlayerController
import app.olus.ytmusic.autolauncher.ui.components.AddToPlaylistSheet
import app.olus.ytmusic.autolauncher.ui.components.MiniPlayerBar
import app.olus.ytmusic.autolauncher.ui.screens.library.LibraryScreen
import app.olus.ytmusic.autolauncher.ui.screens.library.LibraryViewModel
import app.olus.ytmusic.autolauncher.ui.screens.player.NowPlayingDialog
import app.olus.ytmusic.autolauncher.ui.screens.playlist.PlaylistDetailScreen
import app.olus.ytmusic.autolauncher.ui.screens.playlist.PlaylistDetailViewModel
import app.olus.ytmusic.autolauncher.ui.screens.search.SearchScreen
import app.olus.ytmusic.autolauncher.ui.screens.search.SearchViewModel
import app.olus.ytmusic.autolauncher.ui.screens.settings.SettingsScreen
import app.olus.ytmusic.autolauncher.ui.screens.settings.SettingsViewModel
import app.olus.ytmusic.autolauncher.ui.theme.CrimsonPrimary
import app.olus.ytmusic.autolauncher.ui.theme.ObsidianSurface
import app.olus.ytmusic.autolauncher.ui.theme.TextSecondary
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

private data class BottomTab(val route: String, val label: String, val icon: ImageVector)

private val topTabs = listOf(
    BottomTab("library", "Bibliothek", Icons.Rounded.LibraryMusic),
    BottomTab("search", "Suche", Icons.Rounded.Search),
    BottomTab("settings", "Einstellungen", Icons.Rounded.Tune)
)

@HiltViewModel
class AppShellViewModel @Inject constructor(
    val playerController: PlayerController,
    val lrclibClient: LrclibClient,
    private val libraryRepository: LibraryRepository,
    val appSettings: AppSettings
) : ViewModel() {

    val playlists: StateFlow<List<PlaylistSummary>> = libraryRepository.observePlaylists()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val trackMembership: StateFlow<Map<String, Set<Long>>> = libraryRepository.observeTrackToPlaylistIds()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyMap())

    val quickSavePlaylistId: StateFlow<Long> = appSettings.quickSavePlaylistId

    init {
        playerController.ensureConnected()
    }

    fun toggleQuickSave(track: DomainTrack) {
        viewModelScope.launch { libraryRepository.toggleTrackInQuickSave(track) }
    }

    fun toggleTrackInPlaylist(playlistId: Long, track: DomainTrack) {
        viewModelScope.launch { libraryRepository.toggleTrackInPlaylist(playlistId, track) }
    }

    fun createPlaylistWithTracks(title: String, tracks: List<DomainTrack>) {
        viewModelScope.launch {
            val newId = libraryRepository.createPlaylist(title)
            libraryRepository.addTracksToPlaylist(newId, tracks)
        }
    }

    fun importSharedUrl(url: String, onDone: (Long) -> Unit) {
        viewModelScope.launch {
            libraryRepository.importYouTubePlaylistOrAlbum(url).onSuccess(onDone)
        }
    }
}

@Composable
fun AutoBeatsRoot(
    sharedUrl: String?,
    onSharedUrlConsumed: () -> Unit,
    shellViewModel: AppShellViewModel = hiltViewModel()
) {
    val navController = rememberNavController()
    val backStackEntry by navController.currentBackStackEntryAsState()
    val currentRoute = backStackEntry?.destination?.route.orEmpty()

    val playerState by shellViewModel.playerController.state.collectAsState()
    val playlists by shellViewModel.playlists.collectAsState()
    val trackMembership by shellViewModel.trackMembership.collectAsState()
    val quickSaveId by shellViewModel.quickSavePlaylistId.collectAsState()

    var showNowPlaying by remember { mutableStateOf(false) }
    var globalAddTrack by remember { mutableStateOf<DomainTrack?>(null) }

    LaunchedEffect(sharedUrl) {
        if (!sharedUrl.isNullOrBlank()) {
            onSharedUrlConsumed()
            shellViewModel.importSharedUrl(sharedUrl) { newId ->
                navController.navigate("playlist/$newId")
            }
        }
    }

    val isQuickSaved = playerState.currentTrack?.let { tr ->
        quickSaveId > 0L && trackMembership[tr.trackId]?.contains(quickSaveId) == true
    } == true

    val showMiniPlayer = playerState.currentTrack != null
    val bottomChromePadding = if (showMiniPlayer) 152.dp else 82.dp

    Box(modifier = Modifier.fillMaxSize()) {
        NavHost(
            navController = navController,
            startDestination = "library",
            modifier = Modifier.fillMaxSize()
        ) {
            composable("library") {
                val vm: LibraryViewModel = hiltViewModel()
                LibraryScreen(
                    viewModel = vm,
                    bottomContentPadding = bottomChromePadding,
                    onOpenPlaylist = { id -> navController.navigate("playlist/$id") }
                )
            }
            composable("search") {
                val vm: SearchViewModel = hiltViewModel()
                SearchScreen(
                    viewModel = vm,
                    targetPlaylistId = null,
                    bottomContentPadding = bottomChromePadding,
                    onOpenPlaylist = { id -> navController.navigate("playlist/$id") }
                )
            }
            composable(
                route = "search_add/{playlistId}",
                arguments = listOf(navArgument("playlistId") { type = NavType.LongType })
            ) { entry ->
                val vm: SearchViewModel = hiltViewModel()
                val pid = entry.arguments?.getLong("playlistId")
                SearchScreen(
                    viewModel = vm,
                    targetPlaylistId = pid,
                    bottomContentPadding = bottomChromePadding,
                    onBackFromTargetMode = { navController.popBackStack() },
                    onOpenPlaylist = { id -> navController.navigate("playlist/$id") }
                )
            }
            composable(
                route = "playlist/{playlistId}",
                arguments = listOf(navArgument("playlistId") { type = NavType.LongType })
            ) {
                val vm: PlaylistDetailViewModel = hiltViewModel()
                PlaylistDetailScreen(
                    viewModel = vm,
                    bottomContentPadding = bottomChromePadding,
                    onBack = { navController.popBackStack() },
                    onAddSongsClick = { pid -> navController.navigate("search_add/$pid") }
                )
            }
            composable("settings") {
                val vm: SettingsViewModel = hiltViewModel()
                SettingsScreen(
                    viewModel = vm,
                    bottomContentPadding = bottomChromePadding
                )
            }
        }

        // Docked Mini-Player + Bottom Navigation Bar
        Column(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
        ) {
            if (showMiniPlayer) {
                MiniPlayerBar(
                    state = playerState,
                    isQuickSaved = isQuickSaved,
                    onOpenNowPlaying = { showNowPlaying = true },
                    onTogglePlayPause = { shellViewModel.playerController.togglePlayPause() },
                    onSkipNext = { shellViewModel.playerController.skipNext() },
                    onToggleQuickSave = {
                        playerState.currentTrack?.let { shellViewModel.toggleQuickSave(it) }
                    }
                )
            }

            NavigationBar(
                containerColor = ObsidianSurface,
                modifier = Modifier.windowInsetsPadding(WindowInsets.navigationBars)
            ) {
                topTabs.forEach { tab ->
                    val selected = when (tab.route) {
                        "library" -> currentRoute == "library" || currentRoute.startsWith("playlist/")
                        "search" -> currentRoute == "search" || currentRoute.startsWith("search_add/")
                        else -> currentRoute == tab.route
                    }
                    NavigationBarItem(
                        selected = selected,
                        onClick = {
                            navController.navigate(tab.route) {
                                popUpTo(navController.graph.findStartDestination().id) {
                                    saveState = true
                                }
                                launchSingleTop = true
                                restoreState = true
                            }
                        },
                        icon = { Icon(tab.icon, contentDescription = tab.label) },
                        label = { Text(tab.label) },
                        colors = NavigationBarItemDefaults.colors(
                            selectedIconColor = Color.White,
                            selectedTextColor = CrimsonPrimary,
                            indicatorColor = CrimsonPrimary,
                            unselectedIconColor = TextSecondary,
                            unselectedTextColor = TextSecondary
                        )
                    )
                }
            }
        }
    }

    if (showNowPlaying && playerState.currentTrack != null) {
        NowPlayingDialog(
            state = playerState,
            isQuickSaved = isQuickSaved,
            lrclibClient = shellViewModel.lrclibClient,
            onDismiss = { showNowPlaying = false },
            onTogglePlayPause = { shellViewModel.playerController.togglePlayPause() },
            onSeekTo = { shellViewModel.playerController.seekTo(it) },
            onSkipNext = { shellViewModel.playerController.skipNext() },
            onSkipPrevious = { shellViewModel.playerController.skipPrevious() },
            onToggleShuffle = { shellViewModel.playerController.toggleShuffle() },
            onCycleRepeat = { shellViewModel.playerController.cycleRepeat() },
            onToggleQuickSave = { playerState.currentTrack?.let { shellViewModel.toggleQuickSave(it) } },
            onOpenAddToPlaylist = { tr -> globalAddTrack = tr },
            onStartRadio = { shellViewModel.playerController.startRadioForCurrent() },
            onSkipToQueueIndex = { shellViewModel.playerController.skipToQueueIndex(it) },
            onMoveQueueItem = { from, to -> shellViewModel.playerController.moveQueueItem(from, to) },
            onRemoveQueueItem = { shellViewModel.playerController.removeQueueItem(it) },
            onSaveQueueAsPlaylist = { title, queue -> shellViewModel.createPlaylistWithTracks(title, queue) }
        )
    }

    globalAddTrack?.let { tr ->
        AddToPlaylistSheet(
            tracksToAdd = listOf(tr),
            playlists = playlists,
            trackMembership = trackMembership,
            onTogglePlaylist = { pid, track -> shellViewModel.toggleTrackInPlaylist(pid, track) },
            onAddBatchToPlaylist = { pid, list -> list.forEach { shellViewModel.toggleTrackInPlaylist(pid, it) } },
            onCreatePlaylistWithTracks = { title, list -> shellViewModel.createPlaylistWithTracks(title, list) },
            onDismiss = { globalAddTrack = null }
        )
    }
}
