package app.olus.ytmusic.autolauncher.ui.screens.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.olus.ytmusic.autolauncher.core.logging.AppLogger
import app.olus.ytmusic.autolauncher.data.preferences.AppSettings
import app.olus.ytmusic.autolauncher.data.remote.innertube.InnerTubeClient
import app.olus.ytmusic.autolauncher.data.remote.innertube.YouTubeAuthManager
import app.olus.ytmusic.autolauncher.data.remote.innertube.YouTubeSessionData
import app.olus.ytmusic.autolauncher.data.remote.jellyfin.JellyfinClient
import app.olus.ytmusic.autolauncher.data.repository.BackupRepository
import app.olus.ytmusic.autolauncher.data.repository.LibraryRepository
import app.olus.ytmusic.autolauncher.domain.model.PlaylistSummary
import app.olus.ytmusic.autolauncher.domain.model.RemoteCollectionSummary
import app.olus.ytmusic.autolauncher.media.AudioCacheHolder
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

@HiltViewModel
class SettingsViewModel @Inject constructor(
    val appSettings: AppSettings,
    val authManager: YouTubeAuthManager,
    val jellyfinClient: JellyfinClient,
    private val innerTubeClient: InnerTubeClient,
    private val libraryRepository: LibraryRepository,
    private val backupRepository: BackupRepository,
    private val audioCacheHolder: AudioCacheHolder
) : ViewModel() {

    val playlists: StateFlow<List<PlaylistSummary>> = libraryRepository.observePlaylists()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val quickSavePlaylistId = appSettings.quickSavePlaylistId
    val aaAutoResume = appSettings.aaAutoResumeOnConnect
    val aaGridPlaylists = appSettings.aaGridPlaylists
    val autoRadioEnabled = appSettings.autoRadioEnabled
    val audioCacheSizeMb = appSettings.audioCacheSizeMb
    val jellyfinEnabled = appSettings.jellyfinEnabled
    val isYtLoggedIn = authManager.isLoggedInFlow
    val isJellyfinConfigured = jellyfinClient.isConfiguredFlow

    private val _cacheUsageBytes = MutableStateFlow(audioCacheHolder.getCacheUsageBytes())
    val cacheUsageBytes: StateFlow<Long> = _cacheUsageBytes.asStateFlow()

    private val _message = MutableStateFlow<String?>(null)
    val message: StateFlow<String?> = _message.asStateFlow()

    private val _ytImportItems = MutableStateFlow<List<RemoteCollectionSummary>>(emptyList())
    val ytImportItems: StateFlow<List<RemoteCollectionSummary>> = _ytImportItems.asStateFlow()

    private val _showYtImport = MutableStateFlow(false)
    val showYtImport: StateFlow<Boolean> = _showYtImport.asStateFlow()

    private val _ytImportLoading = MutableStateFlow(false)
    val ytImportLoading: StateFlow<Boolean> = _ytImportLoading.asStateFlow()

    private val _ytImportError = MutableStateFlow<String?>(null)
    val ytImportError: StateFlow<String?> = _ytImportError.asStateFlow()

    private val _ytImportStatus = MutableStateFlow<String?>(null)
    val ytImportStatus: StateFlow<String?> = _ytImportStatus.asStateFlow()

    fun clearMessage() { _message.value = null }

    fun refreshCacheUsage() {
        _cacheUsageBytes.value = audioCacheHolder.getCacheUsageBytes()
    }

    fun clearAudioCache() {
        audioCacheHolder.clearAll()
        refreshCacheUsage()
        _message.value = "Audio-Cache geleert"
    }

    fun saveYouTubeSession(session: YouTubeSessionData) {
        if (authManager.saveSession(session)) {
            _message.value = "Mit YouTube verbunden!"
        } else {
            _message.value = "Anmeldung fehlgeschlagen"
        }
    }

    fun logoutYouTube() {
        authManager.logout()
        _message.value = "Von YouTube abgemeldet"
    }

    fun openYouTubeImport() {
        _showYtImport.value = true
        _ytImportLoading.value = true
        _ytImportError.value = null
        _ytImportStatus.value = null
        viewModelScope.launch {
            runCatching { innerTubeClient.fetchAccountPlaylists() }
                .onSuccess { list ->
                    _ytImportItems.value = list
                    if (list.isEmpty()) _ytImportError.value = "Keine Playlisten gefunden."
                }
                .onFailure { e -> _ytImportError.value = e.message }
            _ytImportLoading.value = false
        }
    }

    fun dismissYtImport() {
        _showYtImport.value = false
    }

    fun importSelectedYt(items: List<RemoteCollectionSummary>) {
        viewModelScope.launch {
            var ok = 0
            items.forEachIndexed { idx, col ->
                _ytImportStatus.value = "Importiere ${idx + 1}/${items.size}: ${col.title}..."
                if (libraryRepository.importYouTubePlaylistOrAlbum(
                        idOrUrl = col.browseId,
                        fallbackTitle = col.title,
                        fallbackThumbnailUrl = col.thumbnailUrl
                    ).isSuccess
                ) ok++
            }
            _showYtImport.value = false
            _message.value = "$ok von ${items.size} YouTube-Playlists importiert!"
        }
    }

    fun connectJellyfin(server: String, user: String, password: String, onDone: (Boolean) -> Unit) {
        viewModelScope.launch {
            jellyfinClient.authenticate(server, user, password)
                .onSuccess {
                    _message.value = "Jellyfin verbunden!"
                    onDone(true)
                }
                .onFailure { e ->
                    _message.value = "Jellyfin-Fehler: ${e.message}"
                    onDone(false)
                }
        }
    }

    fun testJellyfin() {
        viewModelScope.launch {
            val ok = jellyfinClient.testConnection()
            _message.value = if (ok) "Jellyfin erreichbar ✓" else "Jellyfin nicht erreichbar"
        }
    }

    fun disconnectJellyfin() {
        jellyfinClient.disconnect()
        _message.value = "Jellyfin getrennt"
    }

    suspend fun exportBackupJson(): String = backupRepository.exportJson()

    fun importBackupJson(json: String) {
        viewModelScope.launch {
            backupRepository.importJson(json)
                .onSuccess { count -> _message.value = "Backup wiederhergestellt ($count Playlists)" }
                .onFailure { e -> _message.value = "Restore-Fehler: ${e.message}" }
        }
    }

    fun exportLogs(): String = AppLogger.exportLogs()

    fun clearLogs() {
        AppLogger.clear()
        _message.value = "Logs gelöscht"
    }
}
