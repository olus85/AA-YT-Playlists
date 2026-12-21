package app.olus.ytmusic.autolauncher.data.local

import androidx.room.Database
import androidx.room.RoomDatabase
import app.olus.ytmusic.autolauncher.data.local.dao.HistoryDao
import app.olus.ytmusic.autolauncher.data.local.dao.LibraryDao
import app.olus.ytmusic.autolauncher.data.local.entity.LyricsCacheEntity
import app.olus.ytmusic.autolauncher.data.local.entity.PlaybackHistoryEntity
import app.olus.ytmusic.autolauncher.data.local.entity.PlaylistEntity
import app.olus.ytmusic.autolauncher.data.local.entity.PlaylistTrackEntity
import app.olus.ytmusic.autolauncher.data.local.entity.SearchHistoryEntity
import app.olus.ytmusic.autolauncher.data.local.entity.TrackEntity

@Database(
    entities = [
        PlaylistEntity::class,
        TrackEntity::class,
        PlaylistTrackEntity::class,
        PlaybackHistoryEntity::class,
        SearchHistoryEntity::class,
        LyricsCacheEntity::class
    ],
    version = 1,
    exportSchema = false
)
abstract class AppDatabase : RoomDatabase() {
    abstract fun libraryDao(): LibraryDao
    abstract fun historyDao(): HistoryDao

    companion object {
        const val DB_NAME = "autobeats_v3.db"
    }
}
