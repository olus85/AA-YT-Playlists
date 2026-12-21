package app.olus.ytmusic.autolauncher.ui.screens.playlist

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.olus.ytmusic.autolauncher.data.local.entity.PlaylistEntity
import app.olus.ytmusic.autolauncher.data.local.entity.PlaylistTrackEntity
import app.olus.ytmusic.autolauncher.data.remote.cover.CoverSearchClient
import app.olus.ytmusic.autolauncher.data.repository.LibraryRepository
import app.olus.ytmusic.autolauncher.domain.model.DomainTrack
import app.olus.ytmusic.autolauncher.domain.model.PlaylistSummary
import app.olus.ytmusic.autolauncher.domain.model.PlaylistTrackItem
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

data class UndoRemoveEvent(
    val message: String,
    val removedEntries: List<PlaylistTrackEntity>
)

@HiltViewModel
class PlaylistDetailViewModel @Inject constructor(
    savedStateHandle: SavedStateHandle,
    private val libraryRepository: LibraryRepository,
    val coverSearchClient: CoverSearchClient,
    val playerController: PlayerController,
    val offlineDownloadManager: OfflineDownloadManager
) : ViewModel() {

    val playlistId: Long = savedStateHandle.get<Long>("playlistId") ?: -1L

    val playlist: StateFlow<PlaylistEntity?> = libraryRepository.observePlaylist(playlistId)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), null)

    val tracks: StateFlow<List<PlaylistTrackItem>> = libraryRepository.observePlaylistTracks(playlistId)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val allPlaylists: StateFlow<List<PlaylistSummary>> = libraryRepository.observePlaylists()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val trackMembership: StateFlow<Map<String, Set<Long>>> = libraryRepository.observeTrackToPlaylistIds()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyMap())

    val downloadStates = offlineDownloadManager.downloadStates

    private val _message = MutableStateFlow<String?>(null)
    val message: StateFlow<String?> = _message.asStateFlow()

    private val _undoEvent = MutableStateFlow<UndoRemoveEvent?>(null)
    val undoEvent: StateFlow<UndoRemoveEvent?> = _undoEvent.asStateFlow()

    private val _isSyncing = MutableStateFlow(false)
    val isSyncing: StateFlow<Boolean> = _isSyncing.asStateFlow()

    init {
        if (playlistId > 0L) {
            offlineDownloadManager.refreshPlaylistStatus(playlistId)
        }
    }

    fun clearMessage() {
        _message.value = null
    }

    fun clearUndo() {
        _undoEvent.value = null
    }

    fun updateMeta(title: String, description: String, customCoverUrl: String?) {
        viewModelScope.launch {
            libraryRepository.updatePlaylistMeta(playlistId, title, description, customCoverUrl)
            _message.value = "Playlist aktualisiert"
        }
    }

    fun updateCover(customCoverUrl: String?) {
        val current = playlist.value ?: return
        viewModelScope.launch {
            libraryRepository.updatePlaylistMeta(playlistId, current.title, current.description, customCoverUrl)
        }
    }

    fun saveOrder(ordered: List<PlaylistTrackItem>) {
        viewModelScope.launch {
            libraryRepository.reorderPlaylistTracks(playlistId, ordered.map { it.entryId })
        }
    }

    fun sortByTitle() {
        viewModelScope.launch {
            libraryRepository.sortPlaylistTracks(playlistId, compareBy(String.CASE_INSENSITIVE_ORDER) { it.track.title })
            _message.value = "Nach Titel sortiert"
        }
    }

    fun sortByArtist() {
        viewModelScope.launch {
            libraryRepository.sortPlaylistTracks(
                playlistId,
                compareBy<PlaylistTrackItem, String>(String.CASE_INSENSITIVE_ORDER) { it.track.artist }
                    .thenBy(String.CASE_INSENSITIVE_ORDER) { it.track.title }
            )
            _message.value = "Nach Künstler sortiert"
        }
    }

    fun sortByNewest() {
        viewModelScope.launch {
            libraryRepository.sortPlaylistTracks(playlistId, compareByDescending { it.addedAt })
            _message.value = "Nach Hinzugefügt sortiert"
        }
    }

    fun removeEntries(entryIds: List<Long>) {
        viewModelScope.launch {
            val removed = libraryRepository.removeEntriesFromPlaylist(playlistId, entryIds)
            val msg = if (removed.size == 1) "Song entfernt" else "${removed.size} Songs entfernt"
            _undoEvent.value = UndoRemoveEvent(msg, removed)
        }
    }

    fun undoRemove(event: UndoRemoveEvent) {
        viewModelScope.launch {
            libraryRepository.restoreRemovedEntries(playlistId, event.removedEntries)
            _undoEvent.value = null
        }
    }

    fun toggleTrackInPlaylist(targetPlaylistId: Long, track: DomainTrack) {
        viewModelScope.launch {
            val added = libraryRepository.toggleTrackInPlaylist(targetPlaylistId, track)
            _message.value = if (added) "Hinzugefügt" else "Entfernt"
        }
    }

    fun copyTracksToPlaylist(targetPlaylistId: Long, tracks: List<DomainTrack>) {
        viewModelScope.launch {
            val count = libraryRepository.copyTracksToPlaylist(targetPlaylistId, tracks)
            _message.value = "$count Songs kopiert"
        }
    }

    fun moveEntriesToPlaylist(targetPlaylistId: Long, items: List<PlaylistTrackItem>) {
        viewModelScope.launch {
            val count = libraryRepository.moveEntriesToPlaylist(playlistId, targetPlaylistId, items)
            _message.value = "$count Songs verschoben"
        }
    }

    fun createPlaylistWithTracks(title: String, tracks: List<DomainTrack>) {
        viewModelScope.launch {
            val newId = libraryRepository.createPlaylist(title)
            libraryRepository.addTracksToPlaylist(newId, tracks)
            _message.value = "Playlist \"$title\" erstellt"
        }
    }

    fun syncRemote(mirrorExact: Boolean) {
        if (_isSyncing.value) return
        viewModelScope.launch {
            _isSyncing.value = true
            libraryRepository.syncRemotePlaylist(playlistId, mirrorExact)
                .onSuccess { count ->
                    _message.value = if (mirrorExact) {
                        "Quelle exakt neu geladen ($count Songs)"
                    } else if (count > 0) {
                        "$count neue Songs hinzugefügt!"
                    } else {
                        "Alles bereits aktuell"
                    }
                    offlineDownloadManager.refreshPlaylistStatus(playlistId)
                }
                .onFailure { e ->
                    _message.value = "Sync fehlgeschlagen: ${e.message}"
                }
            _isSyncing.value = false
        }
    }

    fun toggleOfflineDownload() {
        val current = playlist.value ?: return
        if (current.isOfflinePinned) {
            offlineDownloadManager.cancelAndUnpin(playlistId)
            _message.value = "Offline-Speicherung entfernt"
        } else {
            offlineDownloadManager.downloadPlaylist(playlistId)
            _message.value = "Lade Songs für Offline-Wiedergabe..."
        }
    }

    fun deletePlaylist(onDeleted: () -> Unit) {
        viewModelScope.launch {
            libraryRepository.deletePlaylist(playlistId)
            onDeleted()
        }
    }
}
