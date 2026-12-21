package app.olus.ytmusic.autolauncher.data.remote.extractor

import app.olus.ytmusic.autolauncher.core.logging.AppLogger
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import org.schabi.newpipe.extractor.ServiceList
import org.schabi.newpipe.extractor.stream.StreamInfo
import java.io.IOException
import java.net.URI
import java.security.SecureRandom
import java.util.concurrent.ConcurrentHashMap
import javax.inject.Inject
import javax.inject.Singleton

enum class StreamStrategy {
    VISIONOS,
    NEWPIPE,
    IOS
}

data class ResolvedAudioStream(
    val url: String,
    val mimeType: String,
    val bitrate: Int,
    val expiresAtEpochSec: Long,
    val headers: Map<String, String> = emptyMap(),
    val strategy: StreamStrategy = StreamStrategy.VISIONOS
)

@Singleton
class StreamResolver @Inject constructor(
    private val okHttpClient: OkHttpClient
) {
    private val cache = ConcurrentHashMap<String, ResolvedAudioStream>()
    private val locks = ConcurrentHashMap<String, Any>()
    private val failedStrategies = ConcurrentHashMap<String, MutableSet<StreamStrategy>>()
    private val lastStrategy = ConcurrentHashMap<String, StreamStrategy>()

    @Volatile
    private var cachedVisitorData: String? = null
    @Volatile
    private var visitorDataFetchedAtSec: Long = 0L
    private val visitorDataLock = Any()
    private val random = SecureRandom()

    suspend fun resolve(videoId: String): ResolvedAudioStream = withContext(Dispatchers.IO) {
        resolveBlocking(videoId)
    }

    fun resolveBlocking(videoId: String): ResolvedAudioStream {
        val nowSec = System.currentTimeMillis() / 1000L
        cache[videoId]?.let { cached ->
            if (nowSec < cached.expiresAtEpochSec - EXPIRY_SAFETY_BUFFER_SEC) {
                return cached
            }
        }

        val lock = locks.computeIfAbsent(videoId) { Any() }
        synchronized(lock) {
            val freshNow = System.currentTimeMillis() / 1000L
            cache[videoId]?.let { cached ->
                if (freshNow < cached.expiresAtEpochSec - EXPIRY_SAFETY_BUFFER_SEC) {
                    return cached
                }
            }

            val skipped = failedStrategies[videoId] ?: emptySet()
            val strategies = StreamStrategy.entries.filter { it !in skipped }
            if (strategies.isEmpty()) {
                failedStrategies.remove(videoId)
                throw IOException("Alle Stream-Resolver für Video $videoId sind fehlgeschlagen.")
            }

            var lastError: Throwable? = null
            for (strategy in strategies) {
                val result = runCatching {
                    when (strategy) {
                        StreamStrategy.VISIONOS -> resolveViaInnerTubeVisionOs(videoId)
                        StreamStrategy.NEWPIPE -> resolveViaNewPipe(videoId)
                        StreamStrategy.IOS -> resolveViaInnerTubeIos(videoId)
                    }
                }.onFailure { err ->
                    lastError = err
                    AppLogger.w(TAG, "$strategy stream extract failed for $videoId", err)
                }.getOrNull()

                if (result != null) {
                    cache[videoId] = result
                    lastStrategy[videoId] = strategy
                    AppLogger.i(
                        TAG,
                        "Resolved $videoId via $strategy (${result.mimeType}, ${result.bitrate}bps)"
                    )
                    return result
                }
            }

            failedStrategies.remove(videoId)
            throw IOException(
                "Konnte keinen Audiostream für Video $videoId auflösen.",
                lastError
            )
        }
    }

    fun invalidate(videoId: String, markCurrentFailed: Boolean = true) {
        val removed = cache.remove(videoId)
        val failed = removed?.strategy ?: lastStrategy[videoId]
        if (markCurrentFailed && failed != null) {
            val set = failedStrategies.computeIfAbsent(videoId) {
                ConcurrentHashMap.newKeySet()
            }
            set.add(failed)
            AppLogger.i(TAG, "Invalidated $videoId and marked $failed as failed (skipped=${set.size})")
        } else {
            AppLogger.d(TAG, "Invalidated stream cache for $videoId")
        }
    }

    fun resetFailures(videoId: String) {
        failedStrategies.remove(videoId)
    }

    private fun getOrFetchVisitorData(forceRefresh: Boolean = false): String {
        val nowSec = System.currentTimeMillis() / 1000L
        if (!forceRefresh) {
            val existing = cachedVisitorData
            if (!existing.isNullOrBlank() && nowSec - visitorDataFetchedAtSec < VISITOR_DATA_TTL_SEC) {
                return existing
            }
        }
        synchronized(visitorDataLock) {
            val freshNow = System.currentTimeMillis() / 1000L
            if (!forceRefresh) {
                val existing = cachedVisitorData
                if (!existing.isNullOrBlank() && freshNow - visitorDataFetchedAtSec < VISITOR_DATA_TTL_SEC) {
                    return existing
                }
            }
            val payload = JSONObject().put(
                "context",
                JSONObject().put("client", buildVisionOsClientJson(visitorData = null))
            )
            val request = Request.Builder()
                .url(VISITOR_ID_ENDPOINT)
                .post(payload.toString().toRequestBody(JSON_MEDIA_TYPE))
                .header("Content-Type", "application/json")
                .header("User-Agent", VISIONOS_USER_AGENT)
                .header("X-Goog-Api-Format-Version", "2")
                .build()

            okHttpClient.newCall(request).execute().use { response ->
                val body = response.body?.string().orEmpty()
                if (!response.isSuccessful) {
                    throw IOException("visitor_id HTTP ${response.code}")
                }
                val vd = JSONObject(body)
                    .optJSONObject("responseContext")
                    ?.optString("visitorData")
                    .orEmpty()
                if (vd.isBlank()) {
                    throw IOException("Keine visitorData in Antwort")
                }
                cachedVisitorData = vd
                visitorDataFetchedAtSec = freshNow
                return vd
            }
        }
    }

    private fun resolveViaInnerTubeVisionOs(videoId: String): ResolvedAudioStream {
        val hadCached = !cachedVisitorData.isNullOrBlank()
        val visitorData = getOrFetchVisitorData(forceRefresh = false)
        return try {
            requestVisionOsPlayer(videoId, visitorData)
        } catch (e: IOException) {
            if (!hadCached) throw e
            val refreshed = getOrFetchVisitorData(forceRefresh = true)
            requestVisionOsPlayer(videoId, refreshed)
        }
    }

    private fun requestVisionOsPlayer(videoId: String, visitorData: String): ResolvedAudioStream {
        val payload = JSONObject()
            .put("context", JSONObject().put("client", buildVisionOsClientJson(visitorData)))
            .put("videoId", videoId)
            .put("cpn", randomNonce(16))
            .put("contentCheckOk", true)
            .put("racyCheckOk", true)

        val url = "${GAPIS_PLAYER_ENDPOINT}&t=${randomNonce(12)}&id=$videoId"
        val request = Request.Builder()
            .url(url)
            .post(payload.toString().toRequestBody(JSON_MEDIA_TYPE))
            .header("Content-Type", "application/json")
            .header("User-Agent", VISIONOS_USER_AGENT)
            .header("X-Goog-Api-Format-Version", "2")
            .build()

        okHttpClient.newCall(request).execute().use { response ->
            val body = response.body?.string().orEmpty()
            if (!response.isSuccessful) {
                throw IOException("VISIONOS /player HTTP ${response.code}")
            }
            return parsePlayerResponse(body, VISIONOS_USER_AGENT, StreamStrategy.VISIONOS)
        }
    }

    private fun buildVisionOsClientJson(visitorData: String?): JSONObject {
        val obj = JSONObject()
            .put("clientName", "VISIONOS")
            .put("clientVersion", VISIONOS_CLIENT_VERSION)
            .put("deviceMake", "Apple")
            .put("deviceModel", VISIONOS_DEVICE_MODEL)
            .put("osName", "visionOS")
            .put("osVersion", VISIONOS_OS_VERSION)
            .put("platform", "MOBILE")
            .put("clientScreen", "WATCH")
            .put("hl", "de")
            .put("gl", "DE")
        if (!visitorData.isNullOrBlank()) {
            obj.put("visitorData", visitorData)
        }
        return obj
    }

    private fun randomNonce(length: Int): String {
        val sb = StringBuilder(length)
        repeat(length) {
            sb.append(NONCE_ALPHABET[random.nextInt(NONCE_ALPHABET.length)])
        }
        return sb.toString()
    }

    private fun resolveViaInnerTubeIos(videoId: String): ResolvedAudioStream {
        val payload = JSONObject()
            .put("videoId", videoId)
            .put("contentCheckOk", true)
            .put("racyCheckOk", true)
            .put(
                "context",
                JSONObject().put(
                    "client",
                    JSONObject()
                        .put("clientName", "IOS")
                        .put("clientVersion", "20.10.4")
                        .put("deviceMake", "Apple")
                        .put("deviceModel", "iPhone16,2")
                        .put("osName", "iPhone")
                        .put("osVersion", "18.3.2.22D82")
                )
            )

        val request = Request.Builder()
            .url(PLAYER_ENDPOINT)
            .post(payload.toString().toRequestBody(JSON_MEDIA_TYPE))
            .header("Content-Type", "application/json")
            .header("User-Agent", IOS_USER_AGENT)
            .build()

        okHttpClient.newCall(request).execute().use { response ->
            val body = response.body?.string().orEmpty()
            if (!response.isSuccessful) {
                throw IOException("IOS /player HTTP ${response.code}")
            }
            return parsePlayerResponse(body, IOS_USER_AGENT, StreamStrategy.IOS)
        }
    }

    private fun resolveViaNewPipe(videoId: String): ResolvedAudioStream {
        val info = StreamInfo.getInfo(ServiceList.YouTube, "https://www.youtube.com/watch?v=$videoId")
        val bestAudio = info.audioStreams
            .filter { it.isUrl && it.content.isNotBlank() }
            .sortedWith(
                compareByDescending<org.schabi.newpipe.extractor.stream.AudioStream> {
                    it.format?.mimeType?.contains("webm") == true || it.format?.mimeType?.contains("mp4") == true
                }.thenByDescending { it.averageBitrate }
            )
            .firstOrNull()
            ?: throw IOException("NewPipe lieferte keinen direkten Audiostream für $videoId")

        val url = bestAudio.content
        val expiry = extractExpiryEpochSec(url)
        return ResolvedAudioStream(
            url = url,
            mimeType = bestAudio.format?.mimeType ?: "audio/webm",
            bitrate = (bestAudio.averageBitrate * 1000).coerceAtLeast(0),
            expiresAtEpochSec = expiry,
            headers = emptyMap(),
            strategy = StreamStrategy.NEWPIPE
        )
    }

    companion object {
        private const val TAG = "StreamResolver"
        private const val PLAYER_ENDPOINT = "https://www.youtube.com/youtubei/v1/player?prettyPrint=false"
        private const val GAPIS_PLAYER_ENDPOINT = "https://youtubei.googleapis.com/youtubei/v1/player?prettyPrint=false"
        private const val VISITOR_ID_ENDPOINT = "https://www.youtube.com/youtubei/v1/visitor_id?prettyPrint=false"
        private const val VISIONOS_CLIENT_VERSION = "1.04"
        private const val VISIONOS_DEVICE_MODEL = "RealityDevice17,1"
        private const val VISIONOS_OS_VERSION = "26.6.0.23O770"
        const val VISIONOS_USER_AGENT =
            "com.google.visionos.youtube/1.04(RealityDevice17,1; U; CPU visionOS 26_6_0 like Mac OS X; DE)"
        private const val IOS_USER_AGENT =
            "com.google.ios.youtube/20.10.4 (iPhone16,2; U; CPU iOS 18_3_2 like Mac OS X;)"
        private const val NONCE_ALPHABET =
            "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789-_"
        private const val VISITOR_DATA_TTL_SEC = 30 * 60L
        private const val EXPIRY_SAFETY_BUFFER_SEC = 120L
        private const val DEFAULT_TTL_SEC = 5 * 3600L
        private val JSON_MEDIA_TYPE = "application/json; charset=utf-8".toMediaType()

        fun parseIosPlayerResponse(jsonBody: String, userAgent: String = IOS_USER_AGENT): ResolvedAudioStream =
            parsePlayerResponse(jsonBody, userAgent, StreamStrategy.IOS)

        fun parsePlayerResponse(
            jsonBody: String,
            userAgent: String,
            strategy: StreamStrategy
        ): ResolvedAudioStream {
            val json = JSONObject(jsonBody)
            val status = json.optJSONObject("playabilityStatus")?.optString("status").orEmpty()
            if (status != "OK") {
                val reason = json.optJSONObject("playabilityStatus")?.optString("reason").orEmpty()
                throw IOException("Unplayable ($status): $reason")
            }

            val adaptive = json.optJSONObject("streamingData")?.optJSONArray("adaptiveFormats")
                ?: throw IOException("Keine adaptiveFormats in $strategy-Antwort")

            val candidates = mutableListOf<ResolvedAudioStream>()
            for (i in 0 until adaptive.length()) {
                val fmt = adaptive.optJSONObject(i) ?: continue
                val mime = fmt.optString("mimeType")
                val url = fmt.optString("url")
                if (!mime.startsWith("audio/") || url.isBlank()) continue
                val bitrate = fmt.optInt("bitrate", 0)
                candidates.add(
                    ResolvedAudioStream(
                        url = url,
                        mimeType = mime,
                        bitrate = bitrate,
                        expiresAtEpochSec = extractExpiryEpochSec(url),
                        headers = mapOf("User-Agent" to userAgent),
                        strategy = strategy
                    )
                )
            }

            return candidates.sortedWith(
                compareByDescending<ResolvedAudioStream> { it.mimeType.contains("opus") || it.mimeType.contains("webm") }
                    .thenByDescending { it.bitrate }
            ).firstOrNull() ?: throw IOException("Kein nutzbarer Audio-Stream in $strategy-Antwort")
        }

        fun extractExpiryEpochSec(url: String, nowSec: Long = System.currentTimeMillis() / 1000L): Long {
            return try {
                val query = URI(url).rawQuery.orEmpty()
                val expireParam = query.split("&")
                    .firstOrNull { it.startsWith("expire=") }
                    ?.substringAfter("expire=")
                    ?.toLongOrNull()
                if (expireParam != null && expireParam > nowSec) expireParam else nowSec + DEFAULT_TTL_SEC
            } catch (_: Exception) {
                nowSec + DEFAULT_TTL_SEC
            }
        }
    }
}
