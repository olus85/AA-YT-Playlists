package app.olus.ytmusic.autolauncher.ui.screens.library

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.olus.ytmusic.autolauncher.data.preferences.AppSettings
import app.olus.ytmusic.autolauncher.data.remote.innertube.InnerTubeClient
import app.olus.ytmusic.autolauncher.data.remote.innertube.YouTubeAuthManager
import app.olus.ytmusic.autolauncher.data.remote.innertube.YouTubeSessionData
import app.olus.ytmusic.autolauncher.data.remote.jellyfin.JellyfinClient
import app.olus.ytmusic.autolauncher.data.repository.LibraryRepository
import app.olus.ytmusic.autolauncher.domain.model.PlaylistSummary
import app.olus.ytmusic.autolauncher.domain.model.RemoteCollectionSummary
import app.olus.ytmusic.autolauncher.media.OfflineDownloadManager
import app.olus.ytmusic.autolauncher.media.PlayerController
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

data class ImportDialogState(
    val visible: Boolean = false,
    val title: String = "",
    val items: List<RemoteCollectionSummary> = emptyList(),
    val isLoading: Boolean = false,
    val error: String? = null,
    val statusMessage: String? = null
)

@HiltViewModel
class LibraryViewModel @Inject constructor(
    private val libraryRepository: LibraryRepository,
    private val innerTubeClient: InnerTubeClient,
    val authManager: YouTubeAuthManager,
    val jellyfinClient: JellyfinClient,
    val appSettings: AppSettings,
    val playerController: PlayerController,
    val offlineDownloadManager: OfflineDownloadManager
) : ViewModel() {

    val playlists: StateFlow<List<PlaylistSummary>> = libraryRepository.observePlaylists()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val gridMode: StateFlow<Boolean> = appSettings.libraryGridMode
    val jellyfinEnabled: StateFlow<Boolean> = appSettings.jellyfinEnabled
    val isYtLoggedIn: StateFlow<Boolean> = authManager.isLoggedInFlow
    val downloadStates = offlineDownloadManager.downloadStates

    private val _message = MutableStateFlow<String?>(null)
    val message: StateFlow<String?> = _message.asStateFlow()

    private val _isBusy = MutableStateFlow(false)
    val isBusy: StateFlow<Boolean> = _isBusy.asStateFlow()

    private val _importDialog = MutableStateFlow(ImportDialogState())
    val importDialog: StateFlow<ImportDialogState> = _importDialog.asStateFlow()

    init {
        viewModelScope.launch {
            runCatching { libraryRepository.repairUntitledYouTubePlaylists() }
        }
    }

    fun toggleGridMode() {
        appSettings.setLibraryGridMode(!gridMode.value)
    }

    fun clearMessage() {
        _message.value = null
    }

    fun createPlaylist(title: String, description: String, onCreated: (Long) -> Unit) {
        viewModelScope.launch {
            val id = libraryRepository.createPlaylist(title, description)
            onCreated(id)
        }
    }

    fun importFromUrl(url: String, onImported: ((Long) -> Unit)? = null) {
        if (url.isBlank()) return
        viewModelScope.launch {
            _isBusy.value = true
            libraryRepository.importYouTubePlaylistOrAlbum(url)
                .onSuccess { id ->
                    _message.value = "Playlist importiert!"
                    onImported?.invoke(id)
                }
                .onFailure { e ->
                    _message.value = "Import fehlgeschlagen: ${e.message}"
                }
            _isBusy.value = false
        }
    }

    fun openYouTubeAccountImport() {
        _importDialog.value = ImportDialogState(
            visible = true,
            title = "YouTube-Playlists importieren",
            isLoading = true
        )
        viewModelScope.launch {
            runCatching { innerTubeClient.fetchAccountPlaylists() }
                .onSuccess { list ->
                    _importDialog.value = _importDialog.value.copy(
                        isLoading = false,
                        items = list,
                        error = if (list.isEmpty()) "Keine Playlists im Konto gefunden." else null
                    )
                }
                .onFailure { e ->
                    _importDialog.value = _importDialog.value.copy(
                        isLoading = false,
                        error = "Fehler beim Laden: ${e.message}"
                    )
                }
        }
    }

    fun openJellyfinImport() {
        _importDialog.value = ImportDialogState(
            visible = true,
            title = "Aus Jellyfin importieren",
            isLoading = true
        )
        viewModelScope.launch {
            runCatching { jellyfinClient.getAlbumsAndPlaylists() }
                .onSuccess { list ->
                    _importDialog.value = _importDialog.value.copy(
                        isLoading = false,
                        items = list,
                        error = if (list.isEmpty()) "Keine Musik-Elemente gefunden." else null
                    )
                }
                .onFailure { e ->
                    _importDialog.value = _importDialog.value.copy(
                        isLoading = false,
                        error = "Jellyfin-Fehler: ${e.message}"
                    )
                }
        }
    }

    fun importSelectedCollections(selected: List<RemoteCollectionSummary>) {
        if (selected.isEmpty()) return
        viewModelScope.launch {
            var ok = 0
            selected.forEachIndexed { index, item ->
                _importDialog.value = _importDialog.value.copy(
                    statusMessage = "Importiere ${index + 1}/${selected.size}: ${item.title}..."
                )
                val res = if (item.source.value == "JELLYFIN") {
                    libraryRepository.importJellyfinCollection(item)
                } else {
                    libraryRepository.importYouTubePlaylistOrAlbum(
                        idOrUrl = item.browseId,
                        fallbackTitle = item.title,
                        fallbackThumbnailUrl = item.thumbnailUrl
                    )
                }
                if (res.isSuccess) ok++
            }
            _importDialog.value = ImportDialogState(visible = false)
            _message.value = "$ok von ${selected.size} Playlists importiert!"
        }
    }

    fun dismissImportDialog() {
        _importDialog.value = ImportDialogState(visible = false)
    }

    fun saveYouTubeSession(session: YouTubeSessionData, openImportAfter: Boolean) {
        if (authManager.saveSession(session)) {
            _message.value = "YouTube-Konto verbunden!"
            if (openImportAfter) openYouTubeAccountImport()
        } else {
            _message.value = "Anmeldung konnte nicht verifiziert werden."
        }
    }

    fun savePlaylistOrder(ordered: List<PlaylistSummary>) {
        viewModelScope.launch {
            libraryRepository.reorderPlaylists(ordered.map { it.id })
        }
    }

    fun deletePlaylist(playlistId: Long) {
        viewModelScope.launch {
            libraryRepository.deletePlaylist(playlistId)
            _message.value = "Playlist gelöscht"
        }
    }

    fun toggleOfflinePin(playlist: PlaylistSummary) {
        if (playlist.isOfflinePinned) {
            offlineDownloadManager.cancelAndUnpin(playlist.id)
            _message.value = "Offline-Speicherung entfernt"
        } else {
            offlineDownloadManager.downloadPlaylist(playlist.id)
            _message.value = "Offline-Download gestartet..."
        }
    }
}
