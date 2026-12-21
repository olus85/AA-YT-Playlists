package app.olus.ytmusic.autolauncher.data.repository

import app.olus.ytmusic.autolauncher.data.local.entity.PlaylistEntity
import app.olus.ytmusic.autolauncher.data.local.entity.PlaylistTrackEntity
import app.olus.ytmusic.autolauncher.data.local.entity.TrackEntity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class BackupSerializerTest {

    @Test
    fun encodeAndDecodeV3_roundTripsAllData() {
        val original = BackupPayload(
            schemaVersion = 3,
            createdAt = 1790000000000L,
            playlists = listOf(
                PlaylistEntity(id = 7, title = "Autobahn", description = "Nachts", sourceType = "YOUTUBE", remotePlaylistId = "PLabc123", isOfflinePinned = true, sortOrder = 0)
            ),
            tracks = listOf(
                TrackEntity(trackId = "yt_abc", source = "YOUTUBE", sourceItemId = "abc", title = "Song", artist = "Artist", album = "Album", durationMs = 210_000L, thumbnailUrl = "https://example.com/t.jpg")
            ),
            playlistTracks = listOf(
                PlaylistTrackEntity(playlistId = 7, trackId = "yt_abc", position = 0, addedAt = 1790000000000L)
            ),
            settings = BackupSettingsData(
                quickSavePlaylistId = 7,
                aaAutoResume = true,
                aaGridPlaylists = false,
                autoRadioEnabled = true,
                audioCacheSizeMb = 2048L,
                jellyfinEnabled = true
            )
        )

        val encoded = BackupSerializer.encodeV3(original)
        val decoded = BackupSerializer.decode(encoded)
        assertNotNull(decoded)
        assertEquals(3, decoded!!.schemaVersion)
        assertEquals(1, decoded.playlists.size)
        assertEquals("Autobahn", decoded.playlists.first().title)
        assertEquals(210_000L, decoded.tracks.first().durationMs)
        assertEquals(2048L, decoded.settings!!.audioCacheSizeMb)
        assertTrue(decoded.settings!!.jellyfinEnabled)
    }

    @Test
    fun decodeLegacyV2_migratesPlaylistsAndTracks() {
        val legacyJson = """
            {
              "version": 1,
              "timestamp": 1780000000000,
              "playlists": [
                { "id": 3, "url": "https://music.youtube.com/playlist?list=PLold99", "title": "Old Mix", "source": "YOUTUBE", "position": 0 }
              ],
              "tracks": [
                { "playlistId": 3, "title": "Classic", "author": "DJ", "videoId": "xyz123", "position": 0 }
              ],
              "settings": { "audio_cache_limit_mb": 500 }
            }
        """.trimIndent()

        val decoded = BackupSerializer.decode(legacyJson)
        assertNotNull(decoded)
        assertEquals(1, decoded!!.playlists.size)
        assertEquals("PLold99", decoded.playlists.first().remotePlaylistId)
        assertEquals("yt_xyz123", decoded.tracks.first().trackId)
        assertEquals(1, decoded.playlistTracks.size)
        assertEquals(500L, decoded.settings!!.audioCacheSizeMb)
    }
}
