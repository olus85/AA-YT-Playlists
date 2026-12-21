package app.olus.ytmusic.autolauncher.data.remote.extractor

import kotlinx.coroutines.test.runTest
import okhttp3.OkHttpClient
import okhttp3.Request
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class StreamResolverTest {

    @Test
    fun parseIosPlayerResponse_picksHighestOpusAudioStream() {
        val body = """
            {
              "playabilityStatus": { "status": "OK" },
              "streamingData": {
                "adaptiveFormats": [
                  { "mimeType": "video/mp4; codecs=\"avc1\"", "bitrate": 500000, "url": "https://example.com/v?expire=1999999999" },
                  { "mimeType": "audio/mp4; codecs=\"mp4a.40.2\"", "bitrate": 128000, "url": "https://example.com/aac?expire=1999999999" },
                  { "mimeType": "audio/webm; codecs=\"opus\"", "bitrate": 64000, "url": "https://example.com/opus64?expire=1999999999" },
                  { "mimeType": "audio/webm; codecs=\"opus\"", "bitrate": 136000, "url": "https://example.com/opus136?expire=1999999999" }
                ]
              }
            }
        """.trimIndent()

        val resolved = StreamResolver.parseIosPlayerResponse(body)
        assertEquals("https://example.com/opus136?expire=1999999999", resolved.url)
        assertEquals(136000, resolved.bitrate)
        assertEquals(1999999999L, resolved.expiresAtEpochSec)
        assertEquals(StreamStrategy.IOS, resolved.strategy)
    }

    @Test
    fun extractExpiryEpochSec_fallsBackWhenMissingOrPast() {
        val now = 1_800_000_000L
        assertEquals(now + 18_000L, StreamResolver.extractExpiryEpochSec("https://example.com/stream", now))
        assertEquals(now + 18_000L, StreamResolver.extractExpiryEpochSec("https://example.com/stream?expire=100", now))
        assertEquals(now + 3600L, StreamResolver.extractExpiryEpochSec("https://example.com/stream?expire=${now + 3600L}", now))
    }

    @Test
    fun liveStreamResolver_resolvesPlayableAudioPastOneMegabyte() = runTest {
        val client = OkHttpClient()
        val resolver = StreamResolver(client)

        for (videoId in listOf("eCpt2qaqKW0", "aRGHqAnWPbs")) {
            val stream = resolver.resolve(videoId)
            assertTrue("Expected https URL for $videoId", stream.url.startsWith("https://"))
            assertTrue("Expected audio MIME for $videoId", stream.mimeType.startsWith("audio/"))
            assertTrue("Expected positive bitrate for $videoId", stream.bitrate > 0)
            assertEquals("Expected VISIONOS strategy for $videoId", StreamStrategy.VISIONOS, stream.strategy)

            val ua = stream.headers["User-Agent"] ?: StreamResolver.VISIONOS_USER_AGENT
            val tailRequest = Request.Builder()
                .url(stream.url)
                .header("User-Agent", ua)
                .header("Range", "bytes=1500000-1565535")
                .build()
            client.newCall(tailRequest).execute().use { resp ->
                assertEquals("Expected HTTP 206 past 1.5MB for $videoId", 206, resp.code)
                val bytes = resp.body?.bytes() ?: ByteArray(0)
                assertTrue("Expected non-empty range payload for $videoId", bytes.size > 1024)
            }

            val startRequest = Request.Builder()
                .url(stream.url)
                .header("User-Agent", ua)
                .header("Range", "bytes=0-1200000")
                .build()
            client.newCall(startRequest).execute().use { resp ->
                assertTrue("Expected 200/206 for 1.2MB read on $videoId, got ${resp.code}", resp.code == 200 || resp.code == 206)
                val len = resp.body?.bytes()?.size ?: 0
                assertTrue("Expected >1MB payload for $videoId, got $len", len > 1_048_576)
            }
        }
    }
}
