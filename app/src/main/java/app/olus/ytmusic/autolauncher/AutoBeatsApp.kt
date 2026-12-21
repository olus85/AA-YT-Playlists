package app.olus.ytmusic.autolauncher

import android.app.Application
import app.olus.ytmusic.autolauncher.core.logging.AppLogger
import app.olus.ytmusic.autolauncher.data.remote.extractor.OkHttpNewPipeDownloader
import app.olus.ytmusic.autolauncher.data.repository.LibraryRepository
import dagger.hilt.android.HiltAndroidApp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import okhttp3.OkHttpClient
import org.schabi.newpipe.extractor.NewPipe
import org.schabi.newpipe.extractor.localization.Localization
import javax.inject.Inject

@HiltAndroidApp
class AutoBeatsApp : Application() {

    @Inject lateinit var okHttpClient: OkHttpClient
    @Inject lateinit var libraryRepository: LibraryRepository

    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override fun onCreate() {
        super.onCreate()
        AppLogger.init(this)
        runCatching {
            NewPipe.init(OkHttpNewPipeDownloader(okHttpClient), Localization("de", "DE"))
            AppLogger.i("AutoBeatsApp", "NewPipeExtractor initialized")
        }.onFailure {
            AppLogger.e("AutoBeatsApp", "Failed to initialize NewPipeExtractor", it)
        }
        appScope.launch {
            libraryRepository.ensureDefaultQuickSavePlaylist()
        }
    }
}
