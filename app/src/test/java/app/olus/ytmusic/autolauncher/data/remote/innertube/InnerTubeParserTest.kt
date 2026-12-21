package app.olus.ytmusic.autolauncher.data.remote.innertube

import app.olus.ytmusic.autolauncher.core.util.DurationFormatter
import app.olus.ytmusic.autolauncher.domain.model.RemoteCollectionType
import kotlinx.coroutines.test.runTest
import okhttp3.OkHttpClient
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.security.MessageDigest

class InnerTubeParserTest {

    @Test
    fun upgradeThumbnail_upgradesGoogleUserContentToSquare600() {
        val raw = "https://yt3.googleusercontent.com/abc123=w60-h60-l90-rj"
        assertEquals(
            "https://yt3.googleusercontent.com/abc123=w600-h600-l90-rj",
            InnerTubeClient.upgradeThumbnail(raw)
        )
    }

    @Test
    fun upgradeThumbnail_fallsBackToYtImgWhenNull() {
        assertEquals(
            "https://i.ytimg.com/vi/XgJKOXCTU6g/hqdefault.jpg",
            InnerTubeClient.upgradeThumbnail(null, "XgJKOXCTU6g")
        )
    }

    @Test
    fun extractBrowseId_handlesAllFormats() {
        assertEquals("VLPLabc12345", InnerTubeClient.extractBrowseId("https://music.youtube.com/playlist?list=PLabc12345"))
        assertEquals("VLPLabc12345", InnerTubeClient.extractBrowseId("https://www.youtube.com/watch?v=xyz&list=PLabc12345&index=2"))
        assertEquals("MPREb_nJh37OXr6e5", InnerTubeClient.extractBrowseId("https://music.youtube.com/browse/MPREb_nJh37OXr6e5"))
        assertEquals("MPREb_nJh37OXr6e5", InnerTubeClient.extractBrowseId("MPREb_nJh37OXr6e5"))
        assertEquals("VLLM", InnerTubeClient.extractBrowseId("LM"))
        assertEquals("VLLM", InnerTubeClient.extractBrowseId("VLLM"))
        assertNull(InnerTubeClient.extractBrowseId("https://youtube.com/watch?v=no_list"))
    }

    @Test
    fun durationFormatter_parsesAndFormats() {
        assertEquals(200_000L, DurationFormatter.parseToMs("3:20"))
        assertEquals(3_902_000L, DurationFormatter.parseToMs("1:05:02"))
        assertEquals(0L, DurationFormatter.parseToMs("invalid"))
        assertEquals("3:20", DurationFormatter.formatMs(200_000L))
        assertEquals("1:05:02", DurationFormatter.formatMs(3_902_000L))
        assertEquals("1 Std. 5 Min.", DurationFormatter.formatTotalDurationGerman(3_902_000L))
    }

    @Test
    fun sapisidHash_matchesExpectedSha1Vector() {
        val ts = 1700000000L
        val sapisid = "TEST_SAPISID_VALUE"
        val origin = "https://music.youtube.com"
        val expectedDigest = MessageDigest.getInstance("SHA-1")
            .digest("$ts $sapisid $origin".toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it) }

        val headers = YouTubeAuthHeaderProvider.buildHeadersFromCookies(
            cookies = "FOO=bar; SAPISID=$sapisid; OTHER=1",
            origin = origin,
            timestampSec = ts,
            authUser = "1",
            pageId = "1234567890"
        )
        assertTrue(headers["Authorization"]!!.startsWith("SAPISIDHASH ${ts}_$expectedDigest "))
        assertEquals(origin, headers["Origin"])
        assertEquals("1", headers["X-Goog-AuthUser"])
        assertEquals("1234567890", headers["X-Goog-PageId"])
        assertEquals("true", headers["X-Youtube-Bootstrap-Logged-In"])
    }

    @Test
    fun parseSongSearchResults_extractsTrackMetadataAndDuration() {
        val json = JSONObject(
            """
            {
              "contents": {
                "tabbedSearchResultsRenderer": {
                  "tabs": [{
                    "tabRenderer": {
                      "content": {
                        "sectionListRenderer": {
                          "contents": [{
                            "musicShelfRenderer": {
                              "contents": [{
                                "musicResponsiveListItemRenderer": {
                                  "playlistItemData": { "videoId": "xAgv1mAyxr8" },
                                  "thumbnail": {
                                    "musicThumbnailRenderer": {
                                      "thumbnail": {
                                        "thumbnails": [{ "url": "https://yt3.googleusercontent.com/cover=w120-h120-l90-rj" }]
                                      }
                                    }
                                  },
                                  "flexColumns": [
                                    { "musicResponsiveListItemFlexColumnRenderer": { "text": { "runs": [{ "text": "Levels" }] } } },
                                    { "musicResponsiveListItemFlexColumnRenderer": { "text": { "runs": [
                                      { "text": "Avicii", "navigationEndpoint": { "browseEndpoint": { "browseEndpointContextSupportedConfigs": { "browseEndpointContextMusicConfig": { "pageType": "MUSIC_PAGE_TYPE_ARTIST" } } } } },
                                      { "text": " • " },
                                      { "text": "True", "navigationEndpoint": { "browseEndpoint": { "browseEndpointContextSupportedConfigs": { "browseEndpointContextMusicConfig": { "pageType": "MUSIC_PAGE_TYPE_ALBUM" } } } } },
                                      { "text": " • " },
                                      { "text": "3:20" }
                                    ] } } }
                                  ]
                                }
                              }]
                            }
                          }]
                        }
                      }
                    }
                  }]
                }
              }
            }
            """.trimIndent()
        )
        val results = InnerTubeClient.parseSongSearchResults(json)
        assertEquals(1, results.size)
        val track = results.first()
        assertEquals("yt_xAgv1mAyxr8", track.trackId)
        assertEquals("Levels", track.title)
        assertEquals("Avicii", track.artist)
        assertEquals("True", track.album)
        assertEquals(200_000L, track.durationMs)
        assertEquals("https://yt3.googleusercontent.com/cover=w600-h600-l90-rj", track.thumbnailUrl)
    }

    @Test
    fun parsePlaylistContinuation_extractsTokenAndTracks() {
        val initial = JSONObject(
            """
            {
              "header": { "musicResponsiveHeaderRenderer": { "title": { "runs": [{ "text": "Roadtrip" }] } } },
              "contents": {
                "musicPlaylistShelfRenderer": {
                  "contents": [
                    {
                      "musicResponsiveListItemRenderer": {
                        "playlistItemData": { "videoId": "vid1" },
                        "flexColumns": [
                          { "musicResponsiveListItemFlexColumnRenderer": { "text": { "runs": [{ "text": "Song 1" }] } } },
                          { "musicResponsiveListItemFlexColumnRenderer": { "text": { "runs": [{ "text": "Artist 1" }, { "text": " • " }, { "text": "2:45" }] } } }
                        ]
                      }
                    },
                    {
                      "continuationItemRenderer": {
                        "continuationEndpoint": {
                          "continuationCommand": { "token": "TOKEN_PAGE_2" }
                        }
                      }
                    }
                  ]
                }
              }
            }
            """.trimIndent()
        )
        val page1 = InnerTubeClient.parsePlaylistOrAlbumInitialPage("VLPL12345678", initial)
        assertEquals("Roadtrip", page1.title)
        assertEquals(1, page1.tracks.size)
        assertEquals("TOKEN_PAGE_2", page1.continuationToken)

        val contJson = JSONObject(
            """
            {
              "onResponseReceivedActions": [{
                "appendContinuationItemsAction": {
                  "continuationItems": [{
                    "musicResponsiveListItemRenderer": {
                      "playlistItemData": { "videoId": "vid2" },
                      "flexColumns": [
                        { "musicResponsiveListItemFlexColumnRenderer": { "text": { "runs": [{ "text": "Song 2" }] } } },
                        { "musicResponsiveListItemFlexColumnRenderer": { "text": { "runs": [{ "text": "Artist 2" }] } } }
                      ]
                    }
                  }]
                }
              }]
            }
            """.trimIndent()
        )
        val page2 = InnerTubeClient.parsePlaylistContinuationPage(contJson)
        assertEquals(1, page2.tracks.size)
        assertEquals("vid2", page2.tracks.first().sourceItemId)
        assertNull(page2.continuationToken)
    }

    @Test
    fun parseAccountPlaylists_includesLikedMusicAndListAndOverlayFormats() {
        val json = JSONObject(
            """
            {
              "responseContext": {
                "serviceTrackingParams": [
                  { "service": "CSI", "params": [{ "key": "logged_in", "value": "1" }] }
                ]
              },
              "contents": {
                "a": {
                  "musicTwoRowItemRenderer": {
                    "title": { "runs": [{ "text": "Workout" }] },
                    "subtitle": { "runs": [{ "text": "42 Titel" }] },
                    "navigationEndpoint": { "browseEndpoint": { "browseId": "VLPLworkout123" } }
                  }
                },
                "b": {
                  "musicResponsiveListItemRenderer": {
                    "flexColumns": [
                      { "musicResponsiveListItemFlexColumnRenderer": { "text": { "runs": [{ "text": "Roadtrip" }] } } },
                      { "musicResponsiveListItemFlexColumnRenderer": { "text": { "runs": [{ "text": "18 Titel" }] } } }
                    ],
                    "overlay": {
                      "musicItemThumbnailOverlayRenderer": {
                        "content": {
                          "musicPlayButtonRenderer": {
                            "playNavigationEndpoint": {
                              "watchPlaylistEndpoint": { "playlistId": "PLroadtrip456" }
                            }
                          }
                        }
                      }
                    }
                  }
                }
              }
            }
            """.trimIndent()
        )
        assertEquals("1", InnerTubeClient.extractLoggedInFlag(json))
        val lists = InnerTubeClient.parseAccountPlaylists(json)
        assertTrue(lists.any { it.browseId == "VLLM" })
        assertTrue(lists.any { it.browseId == "VLPLworkout123" && it.title == "Workout" })
        assertTrue(lists.any { it.browseId == "VLPLroadtrip456" && it.title == "Roadtrip" })
    }

    @Test
    fun parseRadioQueue_excludesSeedTrack() {
        val json = JSONObject(
            """
            {
              "playlistPanelRenderer": {
                "contents": [
                  { "playlistPanelVideoRenderer": { "videoId": "seed", "title": { "runs": [{ "text": "Seed" }] }, "lengthText": { "runs": [{ "text": "3:00" }] } } },
                  { "playlistPanelVideoRenderer": { "videoId": "next1", "title": { "runs": [{ "text": "Next Track" }] }, "longBylineText": { "runs": [{ "text": "DJ Test" }] }, "lengthText": { "runs": [{ "text": "4:10" }] } } }
                ]
              }
            }
            """.trimIndent()
        )
        val radio = InnerTubeClient.parseRadioQueue(json, excludeVideoId = "seed")
        assertEquals(1, radio.size)
        assertEquals("next1", radio.first().sourceItemId)
        assertEquals(250_000L, radio.first().durationMs)
    }

    @Test
    fun liveInnerTube_searchAndPlaylistBrowse() = runTest {
        val unauthProvider = object : YouTubeAuthHeaderProvider {
            override val isLoggedIn = false
            override fun buildAuthHeaders(origin: String) = emptyMap<String, String>()
        }
        val client = InnerTubeClient(OkHttpClient(), unauthProvider)
        val songs = client.searchSongs("Avicii Levels", limit = 5)
        assertTrue("Expected live song results", songs.isNotEmpty())
        assertNotNull(songs.first().thumbnailUrl)

        val combined = client.searchSongsAndVideos("kool savas - die eins", limit = 10)
        assertTrue(
            "Expected 'Kool Savas - Die eins' video hit in combined search, got: ${combined.map { it.title }}",
            combined.take(3).any { it.title.contains("Die eins", ignoreCase = true) && !it.title.contains("Ich bin die Eins", ignoreCase = true) }
        )

        val playlists = client.searchPlaylistsAndAlbums("Deutschrap", RemoteCollectionType.PLAYLIST, limit = 3)
        assertTrue("Expected live playlist results", playlists.isNotEmpty())

        val detail = client.fetchPlaylistOrAlbum("PL6Ui4jEbpx7DthiT2IKtQMyl6HadG6-_5")
        assertTrue("Expected playlist tracks > 15 (no RSS cap)", detail.tracks.size > 15)

        val album = client.fetchPlaylistOrAlbum("OLAK5uy_lzxAsMIpUqJFUHbUZ25gLTKgak9ekgguo")
        assertEquals("Der beste Tag meines Lebens", album.title)
        assertTrue("Expected album tracks > 5", album.tracks.size > 5)
    }
}
