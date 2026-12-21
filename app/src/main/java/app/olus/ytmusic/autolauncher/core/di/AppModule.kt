package app.olus.ytmusic.autolauncher.core.di

import android.content.Context
import androidx.room.Room
import app.olus.ytmusic.autolauncher.data.local.AppDatabase
import app.olus.ytmusic.autolauncher.data.local.dao.HistoryDao
import app.olus.ytmusic.autolauncher.data.local.dao.LibraryDao
import app.olus.ytmusic.autolauncher.data.remote.innertube.YouTubeAuthHeaderProvider
import app.olus.ytmusic.autolauncher.data.remote.innertube.YouTubeAuthManager
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import okhttp3.OkHttpClient
import java.util.concurrent.TimeUnit
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
object AppModule {

    @Provides
    @Singleton
    fun provideOkHttpClient(): OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(20, TimeUnit.SECONDS)
        .writeTimeout(15, TimeUnit.SECONDS)
        .followRedirects(true)
        .followSslRedirects(true)
        .build()

    @Provides
    @Singleton
    fun provideDatabase(@ApplicationContext context: Context): AppDatabase =
        Room.databaseBuilder(context, AppDatabase::class.java, AppDatabase.DB_NAME)
            .fallbackToDestructiveMigration()
            .build()

    @Provides
    fun provideLibraryDao(db: AppDatabase): LibraryDao = db.libraryDao()

    @Provides
    fun provideHistoryDao(db: AppDatabase): HistoryDao = db.historyDao()

    @Provides
    @Singleton
    fun provideYouTubeAuthHeaderProvider(authManager: YouTubeAuthManager): YouTubeAuthHeaderProvider = authManager
}
