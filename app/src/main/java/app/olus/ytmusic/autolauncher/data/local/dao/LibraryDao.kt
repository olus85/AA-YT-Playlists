package app.olus.ytmusic.autolauncher.data.local.dao

import androidx.room.ColumnInfo
import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Update
import androidx.room.Upsert
import app.olus.ytmusic.autolauncher.data.local.entity.PlaylistEntity
import app.olus.ytmusic.autolauncher.data.local.entity.PlaylistTrackEntity
import app.olus.ytmusic.autolauncher.data.local.entity.TrackEntity
import kotlinx.coroutines.flow.Flow

data class PlaylistStatsRow(
    val id: Long,
    val title: String,
    val description: String,
    val customCoverUrl: String?,
    val coverVersion: Int,
    val sourceType: String,
    val remotePlaylistId: String?,
    val remoteUrl: String?,
    val isSystemFavorites: Boolean,
    val isOfflinePinned: Boolean,
    val sortOrder: Int,
    val createdAt: Long,
    val updatedAt: Long,
    @ColumnInfo(name = "trackCount") val trackCount: Int,
    @ColumnInfo(name = "totalDurationMs") val totalDurationMs: Long
)

data class PlaylistTrackJoinedRow(
    val entryId: Long,
    val playlistId: Long,
    val position: Int,
    val addedAt: Long,
    val trackId: String,
    val source: String,
    val sourceItemId: String,
    val title: String,
    val artist: String,
    val album: String?,
    val durationMs: Long,
    val thumbnailUrl: String?
)

data class PlaylistThumbRow(
    val playlistId: Long,
    val thumbnailUrl: String
)

data class PlaylistTrackPair(
    val playlistId: Long,
    val trackId: String
)

@Dao
interface LibraryDao {

    @Query("""
        SELECT p.*,
               COUNT(pt.entryId) AS trackCount,
               COALESCE(SUM(t.durationMs), 0) AS totalDurationMs
        FROM playlists p
        LEFT JOIN playlist_tracks pt ON pt.playlistId = p.id
        LEFT JOIN tracks t ON t.trackId = pt.trackId
        GROUP BY p.id
        ORDER BY p.sortOrder ASC, p.createdAt ASC
    """)
    fun observePlaylistsWithStats(): Flow<List<PlaylistStatsRow>>

    @Query("""
        SELECT p.*,
               COUNT(pt.entryId) AS trackCount,
               COALESCE(SUM(t.durationMs), 0) AS totalDurationMs
        FROM playlists p
        LEFT JOIN playlist_tracks pt ON pt.playlistId = p.id
        LEFT JOIN tracks t ON t.trackId = pt.trackId
        GROUP BY p.id
        ORDER BY p.sortOrder ASC, p.createdAt ASC
    """)
    suspend fun getPlaylistsWithStatsOnce(): List<PlaylistStatsRow>

    @Query("SELECT * FROM playlists WHERE id = :playlistId LIMIT 1")
    fun observePlaylistById(playlistId: Long): Flow<PlaylistEntity?>

    @Query("SELECT * FROM playlists WHERE id = :playlistId LIMIT 1")
    suspend fun getPlaylistById(playlistId: Long): PlaylistEntity?

    @Query("SELECT * FROM playlists WHERE isSystemFavorites = 1 LIMIT 1")
    suspend fun getSystemFavoritesPlaylist(): PlaylistEntity?

    @Query("SELECT * FROM playlists WHERE remotePlaylistId = :remoteId AND sourceType = :sourceType LIMIT 1")
    suspend fun getPlaylistByRemoteId(remoteId: String, sourceType: String): PlaylistEntity?

    @Query("SELECT * FROM playlists ORDER BY sortOrder ASC, createdAt ASC")
    suspend fun getAllPlaylistsOnce(): List<PlaylistEntity>

    @Query("SELECT COALESCE(MAX(sortOrder), -1) + 1 FROM playlists")
    suspend fun getNextPlaylistSortOrder(): Int

    @Query("""
        SELECT pt.playlistId AS playlistId, t.thumbnailUrl AS thumbnailUrl
        FROM playlist_tracks pt
        INNER JOIN tracks t ON t.trackId = pt.trackId
        WHERE t.thumbnailUrl IS NOT NULL AND t.thumbnailUrl != ''
        ORDER BY pt.playlistId ASC, pt.position ASC
    """)
    fun observeAllPlaylistThumbs(): Flow<List<PlaylistThumbRow>>

    @Query("""
        SELECT DISTINCT t.thumbnailUrl
        FROM playlist_tracks pt
        INNER JOIN tracks t ON t.trackId = pt.trackId
        WHERE pt.playlistId = :playlistId AND t.thumbnailUrl IS NOT NULL AND t.thumbnailUrl != ''
        ORDER BY pt.position ASC
        LIMIT 8
    """)
    suspend fun getTopThumbnailsForPlaylist(playlistId: Long): List<String>

    @Query("""
        SELECT pt.entryId, pt.playlistId, pt.position, pt.addedAt,
               t.trackId, t.source, t.sourceItemId, t.title, t.artist, t.album, t.durationMs, t.thumbnailUrl
        FROM playlist_tracks pt
        INNER JOIN tracks t ON t.trackId = pt.trackId
        WHERE pt.playlistId = :playlistId
        ORDER BY pt.position ASC, pt.entryId ASC
    """)
    fun observePlaylistTracks(playlistId: Long): Flow<List<PlaylistTrackJoinedRow>>

    @Query("""
        SELECT pt.entryId, pt.playlistId, pt.position, pt.addedAt,
               t.trackId, t.source, t.sourceItemId, t.title, t.artist, t.album, t.durationMs, t.thumbnailUrl
        FROM playlist_tracks pt
        INNER JOIN tracks t ON t.trackId = pt.trackId
        WHERE pt.playlistId = :playlistId
        ORDER BY pt.position ASC, pt.entryId ASC
    """)
    suspend fun getPlaylistTracksOnce(playlistId: Long): List<PlaylistTrackJoinedRow>

    @Query("""
        SELECT pt.entryId, pt.playlistId, pt.position, pt.addedAt,
               t.trackId, t.source, t.sourceItemId, t.title, t.artist, t.album, t.durationMs, t.thumbnailUrl
        FROM playlist_tracks pt
        INNER JOIN tracks t ON t.trackId = pt.trackId
        ORDER BY pt.playlistId ASC, pt.position ASC
    """)
    suspend fun getAllPlaylistTracksJoinedOnce(): List<PlaylistTrackJoinedRow>

    @Query("SELECT playlistId, trackId FROM playlist_tracks")
    fun observeAllPlaylistTrackPairs(): Flow<List<PlaylistTrackPair>>

    @Query("SELECT trackId FROM playlist_tracks WHERE playlistId = :playlistId")
    suspend fun getTrackIdsInPlaylist(playlistId: Long): List<String>

    @Query("SELECT COUNT(*) FROM playlist_tracks WHERE playlistId = :playlistId AND trackId = :trackId")
    suspend fun countTrackInPlaylist(playlistId: Long, trackId: String): Int

    @Query("SELECT COALESCE(MAX(position), -1) + 1 FROM playlist_tracks WHERE playlistId = :playlistId")
    suspend fun getNextTrackPosition(playlistId: Long): Int

    @Query("SELECT * FROM tracks WHERE trackId = :trackId LIMIT 1")
    suspend fun getTrackById(trackId: String): TrackEntity?

    @Query("SELECT * FROM tracks WHERE trackId IN (:trackIds)")
    suspend fun getTracksByIds(trackIds: List<String>): List<TrackEntity>

    @Query("SELECT * FROM tracks")
    suspend fun getAllTracksOnce(): List<TrackEntity>

    @Query("SELECT DISTINCT trackId FROM playlist_tracks WHERE playlistId IN (SELECT id FROM playlists WHERE isOfflinePinned = 1)")
    suspend fun getOfflinePinnedTrackIds(): List<String>

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertPlaylist(playlist: PlaylistEntity): Long

    @Update
    suspend fun updatePlaylist(playlist: PlaylistEntity)

    @Query("UPDATE playlists SET sortOrder = :sortOrder WHERE id = :playlistId")
    suspend fun updatePlaylistSortOrder(playlistId: Long, sortOrder: Int)

    @Query("UPDATE playlists SET coverVersion = coverVersion + 1, updatedAt = :now WHERE id = :playlistId")
    suspend fun bumpPlaylistVersion(playlistId: Long, now: Long = System.currentTimeMillis())

    @Query("UPDATE playlists SET isOfflinePinned = :pinned, updatedAt = :now WHERE id = :playlistId")
    suspend fun setOfflinePinned(playlistId: Long, pinned: Boolean, now: Long = System.currentTimeMillis())

    @Query("DELETE FROM playlists WHERE id = :playlistId")
    suspend fun deletePlaylistById(playlistId: Long)

    @Query("DELETE FROM playlists")
    suspend fun deleteAllPlaylists()

    // IMPORTANT: Never use OnConflictStrategy.REPLACE on TrackEntity!
    // SQLite REPLACE executes DELETE+INSERT, which triggers ForeignKey.CASCADE on playlist_tracks
    // and silently removes the track from EVERY playlist whenever it is played or updated.
    @Upsert
    suspend fun upsertTrack(track: TrackEntity)

    @Upsert
    suspend fun upsertTracks(tracks: List<TrackEntity>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertPlaylistTrack(entry: PlaylistTrackEntity): Long

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertPlaylistTracks(entries: List<PlaylistTrackEntity>)

    @Query("DELETE FROM playlist_tracks WHERE playlistId = :playlistId")
    suspend fun clearPlaylistTracks(playlistId: Long)

    @Query("DELETE FROM playlist_tracks WHERE entryId IN (:entryIds)")
    suspend fun deleteEntriesByIds(entryIds: List<Long>)

    @Query("DELETE FROM playlist_tracks WHERE playlistId = :playlistId AND trackId = :trackId")
    suspend fun deleteTrackFromPlaylist(playlistId: Long, trackId: String)

    @Query("UPDATE playlist_tracks SET position = :position WHERE entryId = :entryId AND playlistId = :playlistId")
    suspend fun updateEntryPosition(playlistId: Long, entryId: Long, position: Int)

    @Query("SELECT entryId FROM playlist_tracks WHERE playlistId = :playlistId ORDER BY position ASC, entryId ASC")
    suspend fun getOrderedEntryIds(playlistId: Long): List<Long>

    @Query("SELECT entryId, playlistId, trackId, position, addedAt FROM playlist_tracks")
    suspend fun getAllPlaylistTrackEntitiesOnce(): List<PlaylistTrackEntity>

    @Transaction
    suspend fun updatePlaylistsOrder(orderedIds: List<Long>) {
        orderedIds.forEachIndexed { index, id ->
            updatePlaylistSortOrder(id, index)
        }
    }

    @Transaction
    suspend fun addTracksToPlaylistTx(
        playlistId: Long,
        tracks: List<TrackEntity>,
        skipDuplicates: Boolean = true
    ): Int {
        if (tracks.isEmpty()) return 0
        upsertTracks(tracks)
        val existingIds = if (skipDuplicates) getTrackIdsInPlaylist(playlistId).toMutableSet() else mutableSetOf()
        var nextPos = getNextTrackPosition(playlistId)
        val now = System.currentTimeMillis()
        val entries = mutableListOf<PlaylistTrackEntity>()
        for (track in tracks) {
            if (skipDuplicates && existingIds.contains(track.trackId)) continue
            entries.add(
                PlaylistTrackEntity(
                    playlistId = playlistId,
                    trackId = track.trackId,
                    position = nextPos++,
                    addedAt = now
                )
            )
            existingIds.add(track.trackId)
        }
        if (entries.isNotEmpty()) {
            insertPlaylistTracks(entries)
            bumpPlaylistVersion(playlistId, now)
        }
        return entries.size
    }

    @Transaction
    suspend fun reorderPlaylistTracksTx(playlistId: Long, orderedEntryIds: List<Long>) {
        val oldTop4 = getOrderedEntryIds(playlistId).take(4)
        orderedEntryIds.forEachIndexed { index, entryId ->
            updateEntryPosition(playlistId, entryId, index)
        }
        if (oldTop4 != orderedEntryIds.take(4)) {
            bumpPlaylistVersion(playlistId)
        } else {
            val playlist = getPlaylistById(playlistId)
            if (playlist != null) {
                updatePlaylist(playlist.copy(updatedAt = System.currentTimeMillis()))
            }
        }
    }

    @Transaction
    suspend fun removeEntriesAndNormalizeTx(playlistId: Long, entryIds: List<Long>) {
        if (entryIds.isEmpty()) return
        deleteEntriesByIds(entryIds)
        val remaining = getOrderedEntryIds(playlistId)
        remaining.forEachIndexed { index, entryId ->
            updateEntryPosition(playlistId, entryId, index)
        }
        bumpPlaylistVersion(playlistId)
    }

    @Transaction
    suspend fun smartSyncRemoteTracksTx(
        playlistId: Long,
        remoteTracks: List<TrackEntity>,
        mirrorExact: Boolean
    ): Int {
        upsertTracks(remoteTracks)
        val now = System.currentTimeMillis()
        return if (mirrorExact) {
            clearPlaylistTracks(playlistId)
            val entries = remoteTracks.mapIndexed { index, track ->
                PlaylistTrackEntity(
                    playlistId = playlistId,
                    trackId = track.trackId,
                    position = index,
                    addedAt = now
                )
            }
            if (entries.isNotEmpty()) insertPlaylistTracks(entries)
            bumpPlaylistVersion(playlistId, now)
            entries.size
        } else {
            addTracksToPlaylistTx(playlistId, remoteTracks, skipDuplicates = true)
        }
    }
}
