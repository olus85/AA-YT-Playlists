package app.olus.ytmusic.autolauncher.ui.screens.search

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.olus.ytmusic.autolauncher.data.preferences.AppSettings
import app.olus.ytmusic.autolauncher.data.remote.innertube.InnerTubeClient
import app.olus.ytmusic.autolauncher.data.remote.jellyfin.JellyfinClient
import app.olus.ytmusic.autolauncher.data.repository.LibraryRepository
import app.olus.ytmusic.autolauncher.domain.model.DomainTrack
import app.olus.ytmusic.autolauncher.domain.model.PlaylistSummary
import app.olus.ytmusic.autolauncher.domain.model.PlaylistTrackItem
import app.olus.ytmusic.autolauncher.domain.model.RemoteCollectionSummary
import app.olus.ytmusic.autolauncher.domain.model.RemoteCollectionType
import app.olus.ytmusic.autolauncher.domain.model.RemotePlaylistDetail
import app.olus.ytmusic.autolauncher.media.PlayerController
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

enum class SearchFilter(val label: String) {
    SONGS("Songs"),
    PLAYLISTS("Playlisten"),
    ALBUMS("Alben"),
    LIBRARY("Bibliothek"),
    JELLYFIN("Jellyfin")
}

data class SearchUiState(
    val query: String = "",
    val activeFilter: SearchFilter = SearchFilter.SONGS,
    val suggestions: List<String> = emptyList(),
    val songResults: List<DomainTrack> = emptyList(),
    val collectionResults: List<RemoteCollectionSummary> = emptyList(),
    val localResults: List<PlaylistTrackItem> = emptyList(),
    val jellyfinResults: List<DomainTrack> = emptyList(),
    val isLoading: Boolean = false,
    val hasSearched: Boolean = false,
    val error: String? = null,
    val targetPlaylistId: Long? = null,
    val targetPlaylistTitle: String? = null
)

@HiltViewModel
class SearchViewModel @Inject constructor(
    private val innerTubeClient: InnerTubeClient,
    private val jellyfinClient: JellyfinClient,
    private val libraryRepository: LibraryRepository,
    val appSettings: AppSettings,
    val playerController: PlayerController
) : ViewModel() {

    private val _uiState = MutableStateFlow(SearchUiState())
    val uiState: StateFlow<SearchUiState> = _uiState.asStateFlow()

    val playlists: StateFlow<List<PlaylistSummary>> = libraryRepository.observePlaylists()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val trackMembership: StateFlow<Map<String, Set<Long>>> = libraryRepository.observeTrackToPlaylistIds()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyMap())

    val searchHistory: StateFlow<List<String>> = libraryRepository.observeSearchHistory()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val jellyfinEnabled: StateFlow<Boolean> = appSettings.jellyfinEnabled

    private val _message = MutableStateFlow<String?>(null)
    val message: StateFlow<String?> = _message.asStateFlow()

    private val _previewDetail = MutableStateFlow<RemotePlaylistDetail?>(null)
    val previewDetail: StateFlow<RemotePlaylistDetail?> = _previewDetail.asStateFlow()

    private val _isLoadingPreview = MutableStateFlow(false)
    val isLoadingPreview: StateFlow<Boolean> = _isLoadingPreview.asStateFlow()

    private var suggestionJob: Job? = null
    private var searchJob: Job? = null

    fun setTargetPlaylist(playlistId: Long?) {
        if (playlistId == null || playlistId <= 0L) {
            _uiState.value = _uiState.value.copy(targetPlaylistId = null, targetPlaylistTitle = null)
            return
        }
        viewModelScope.launch {
            val pl = libraryRepository.getPlaylistById(playlistId)
            _uiState.value = _uiState.value.copy(
                targetPlaylistId = pl?.id,
                targetPlaylistTitle = pl?.title
            )
        }
    }

    fun clearMessage() {
        _message.value = null
    }

    fun onQueryChanged(query: String) {
        _uiState.value = _uiState.value.copy(query = query)
        suggestionJob?.cancel()
        if (query.isBlank()) {
            _uiState.value = _uiState.value.copy(suggestions = emptyList(), hasSearched = false)
            return
        }
        suggestionJob = viewModelScope.launch {
            delay(260L)
            val list = runCatching { innerTubeClient.getSearchSuggestions(query) }.getOrDefault(emptyList())
            if (_uiState.value.query == query) {
                _uiState.value = _uiState.value.copy(suggestions = list)
            }
        }
    }

    fun setFilter(filter: SearchFilter) {
        _uiState.value = _uiState.value.copy(activeFilter = filter)
        if (_uiState.value.query.isNotBlank()) {
            executeSearch(_uiState.value.query)
        }
    }

    fun executeSearch(rawQuery: String = _uiState.value.query) {
        val query = rawQuery.trim()
        if (query.isBlank()) return
        searchJob?.cancel()
        suggestionJob?.cancel()
        _uiState.value = _uiState.value.copy(
            query = query,
            suggestions = emptyList(),
            isLoading = true,
            hasSearched = true,
            error = null
        )

        searchJob = viewModelScope.launch {
            libraryRepository.saveSearchQuery(query)
            val filter = _uiState.value.activeFilter
            runCatching {
                when (filter) {
                    SearchFilter.SONGS -> {
                        coroutineScope {
                            val localDef = async {
                                runCatching { libraryRepository.searchLocalTracks(query) }
                                    .getOrDefault(emptyList())
                            }
                            val ytDef = async {
                                innerTubeClient.searchSongsAndVideos(query, limit = 30)
                            }
                            val localAll = localDef.await()
                            val localDistinct = localAll.distinctBy { it.track.trackId }.take(10)
                            val localTrackIds = localDistinct.mapTo(mutableSetOf()) { it.track.trackId }
                            val remote = ytDef.await().filter { it.trackId !in localTrackIds }
                            _uiState.value = _uiState.value.copy(
                                localResults = localDistinct,
                                songResults = remote,
                                isLoading = false
                            )
                        }
                    }
                    SearchFilter.PLAYLISTS -> {
                        val cols = innerTubeClient.searchPlaylistsAndAlbums(query, RemoteCollectionType.PLAYLIST, limit = 20)
                        _uiState.value = _uiState.value.copy(collectionResults = cols, isLoading = false)
                    }
                    SearchFilter.ALBUMS -> {
                        val cols = innerTubeClient.searchPlaylistsAndAlbums(query, RemoteCollectionType.ALBUM, limit = 20)
                        _uiState.value = _uiState.value.copy(collectionResults = cols, isLoading = false)
                    }
                    SearchFilter.LIBRARY -> {
                        val local = libraryRepository.searchLocalTracks(query)
                        _uiState.value = _uiState.value.copy(localResults = local, isLoading = false)
                    }
                    SearchFilter.JELLYFIN -> {
                        val jf = if (jellyfinClient.isConfigured) jellyfinClient.searchTracks(query, limit = 25) else emptyList()
                        _uiState.value = _uiState.value.copy(jellyfinResults = jf, isLoading = false)
                    }
                }
            }.onFailure { e ->
                _uiState.value = _uiState.value.copy(
                    isLoading = false,
                    error = "Suche fehlgeschlagen: ${e.message}"
                )
            }
        }
    }

    fun deleteHistoryQuery(query: String) {
        viewModelScope.launch { libraryRepository.deleteSearchQuery(query) }
    }

    fun clearHistory() {
        viewModelScope.launch { libraryRepository.clearSearchHistory() }
    }

    fun quickAddToTargetPlaylist(track: DomainTrack) {
        val targetId = _uiState.value.targetPlaylistId ?: return
        viewModelScope.launch {
            val added = libraryRepository.toggleTrackInPlaylist(targetId, track)
            val targetName = _uiState.value.targetPlaylistTitle ?: "Playlist"
            _message.value = if (added) "Zu \"$targetName\" hinzugefügt" else "Aus \"$targetName\" entfernt"
        }
    }

    fun toggleTrackInPlaylist(playlistId: Long, track: DomainTrack) {
        viewModelScope.launch {
            val added = libraryRepository.toggleTrackInPlaylist(playlistId, track)
            _message.value = if (added) "Zur Playlist hinzugefügt" else "Aus Playlist entfernt"
        }
    }

    fun createPlaylistWithTracks(title: String, tracks: List<DomainTrack>) {
        viewModelScope.launch {
            val newId = libraryRepository.createPlaylist(title)
            libraryRepository.addTracksToPlaylist(newId, tracks)
            _message.value = "Playlist \"$title\" erstellt"
        }
    }

    fun openCollectionPreview(summary: RemoteCollectionSummary) {
        _isLoadingPreview.value = true
        _previewDetail.value = null
        viewModelScope.launch {
            runCatching { innerTubeClient.fetchPlaylistOrAlbum(summary.browseId) }
                .onSuccess { detail -> _previewDetail.value = detail }
                .onFailure { e -> _message.value = "Fehler beim Laden: ${e.message}" }
            _isLoadingPreview.value = false
        }
    }

    fun dismissPreview() {
        _previewDetail.value = null
        _isLoadingPreview.value = false
    }

    fun importPreviewCollection(detail: RemotePlaylistDetail, onImported: (Long) -> Unit) {
        viewModelScope.launch {
            libraryRepository.importYouTubePlaylistOrAlbum(detail.browseId)
                .onSuccess { id ->
                    _previewDetail.value = null
                    _message.value = "\"${detail.title}\" importiert!"
                    onImported(id)
                }
                .onFailure { e ->
                    _message.value = "Import fehlgeschlagen: ${e.message}"
                }
        }
    }
}
