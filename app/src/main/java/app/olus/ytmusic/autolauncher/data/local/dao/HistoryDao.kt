package app.olus.ytmusic.autolauncher.data.local.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import app.olus.ytmusic.autolauncher.data.local.entity.LyricsCacheEntity
import app.olus.ytmusic.autolauncher.data.local.entity.PlaybackHistoryEntity
import app.olus.ytmusic.autolauncher.data.local.entity.SearchHistoryEntity
import app.olus.ytmusic.autolauncher.data.local.entity.TrackEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface HistoryDao {

    @Query("""
        SELECT t.* FROM tracks t
        INNER JOIN (
            SELECT trackId, MAX(playedAt) AS lastPlayed
            FROM playback_history
            GROUP BY trackId
            ORDER BY lastPlayed DESC
            LIMIT :limit
        ) h ON h.trackId = t.trackId
        ORDER BY h.lastPlayed DESC
    """)
    fun observeRecentTracks(limit: Int = 40): Flow<List<TrackEntity>>

    @Query("""
        SELECT t.* FROM tracks t
        INNER JOIN (
            SELECT trackId, MAX(playedAt) AS lastPlayed
            FROM playback_history
            GROUP BY trackId
            ORDER BY lastPlayed DESC
            LIMIT :limit
        ) h ON h.trackId = t.trackId
        ORDER BY h.lastPlayed DESC
    """)
    suspend fun getRecentTracksOnce(limit: Int = 40): List<TrackEntity>

    @Insert
    suspend fun insertPlaybackEvent(event: PlaybackHistoryEntity)

    @Query("DELETE FROM playback_history WHERE id NOT IN (SELECT id FROM playback_history ORDER BY playedAt DESC LIMIT 200)")
    suspend fun trimPlaybackHistory()

    @Query("SELECT * FROM search_history ORDER BY searchedAt DESC LIMIT :limit")
    fun observeSearchHistory(limit: Int = 15): Flow<List<SearchHistoryEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertSearchQuery(entry: SearchHistoryEntity)

    @Query("DELETE FROM search_history WHERE query = :query")
    suspend fun deleteSearchQuery(query: String)

    @Query("DELETE FROM search_history")
    suspend fun clearSearchHistory()

    @Query("SELECT * FROM lyrics_cache WHERE trackId = :trackId LIMIT 1")
    suspend fun getLyrics(trackId: String): LyricsCacheEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertLyrics(entity: LyricsCacheEntity)
}
