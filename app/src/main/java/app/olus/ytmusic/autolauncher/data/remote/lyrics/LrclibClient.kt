package app.olus.ytmusic.autolauncher.data.remote.lyrics

import app.olus.ytmusic.autolauncher.data.local.dao.HistoryDao
import app.olus.ytmusic.autolauncher.data.local.entity.LyricsCacheEntity
import app.olus.ytmusic.autolauncher.domain.model.LyricLine
import app.olus.ytmusic.autolauncher.domain.model.LyricsResult
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.net.URLEncoder
import java.util.regex.Pattern
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class LrclibClient @Inject constructor(
    private val okHttpClient: OkHttpClient,
    private val historyDao: HistoryDao
) {
    suspend fun fetchLyrics(trackId: String, title: String, artist: String, durationMs: Long): LyricsResult =
        withContext(Dispatchers.IO) {
            if (title.isBlank()) return@withContext LyricsResult.Empty

            historyDao.getLyrics(trackId)?.let { cached ->
                val lines = if (cached.isSynced) parseLrc(cached.content) else plainToLines(cached.content)
                if (lines.isNotEmpty()) {
                    return@withContext LyricsResult.Success(lines, cached.isSynced)
                }
            }

            val cleanTitle = cleanTrackTitle(title)
            val cleanArtist = artist.replace(Regex("\\s*-\\s*Topic$"), "").trim()

            val exact = fetchExact(cleanTitle, cleanArtist, durationMs)
            val result = exact ?: fetchSearch(cleanTitle, cleanArtist) ?: return@withContext LyricsResult.Empty

            val serialized = if (result.isSynced) {
                result.lines.joinToString("\n") { line ->
                    val m = line.timestampMs / 60_000
                    val s = (line.timestampMs % 60_000) / 1000
                    val cs = (line.timestampMs % 1000) / 10
                    String.format("[%02d:%02d.%02d]%s", m, s, cs, line.text)
                }
            } else {
                result.lines.joinToString("\n") { it.text }
            }
            historyDao.upsertLyrics(
                LyricsCacheEntity(
                    trackId = trackId,
                    content = serialized,
                    isSynced = result.isSynced
                )
            )
            result
        }

    private fun fetchExact(title: String, artist: String, durationMs: Long): LyricsResult.Success? {
        val url = buildString {
            append("https://lrclib.net/api/get?track_name=")
            append(URLEncoder.encode(title, "UTF-8"))
            append("&artist_name=")
            append(URLEncoder.encode(artist, "UTF-8"))
            if (durationMs > 0L) append("&duration=").append(durationMs / 1000L)
        }
        return runCatching {
            val req = Request.Builder().url(url).header("User-Agent", "AutoBeats/3.0").build()
            okHttpClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return@use null
                val json = JSONObject(resp.body?.string().orEmpty())
                parseLyricsJson(json)
            }
        }.getOrNull()
    }

    private fun fetchSearch(title: String, artist: String): LyricsResult.Success? {
        val query = URLEncoder.encode("$artist $title".trim(), "UTF-8")
        val url = "https://lrclib.net/api/search?q=$query"
        return runCatching {
            val req = Request.Builder().url(url).header("User-Agent", "AutoBeats/3.0").build()
            okHttpClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return@use null
                val arr = JSONArray(resp.body?.string().orEmpty())
                var plainFallback: LyricsResult.Success? = null
                for (i in 0 until arr.length()) {
                    val obj = arr.optJSONObject(i) ?: continue
                    val parsed = parseLyricsJson(obj) ?: continue
                    if (parsed.isSynced) return@use parsed
                    if (plainFallback == null) plainFallback = parsed
                }
                plainFallback
            }
        }.getOrNull()
    }

    private fun parseLyricsJson(json: JSONObject): LyricsResult.Success? {
        val synced = json.optString("syncedLyrics").takeIf { it.isNotBlank() && it != "null" }
        if (synced != null) {
            val lines = parseLrc(synced)
            if (lines.isNotEmpty()) return LyricsResult.Success(lines, isSynced = true)
        }
        val plain = json.optString("plainLyrics").takeIf { it.isNotBlank() && it != "null" }
        if (plain != null) {
            val lines = plainToLines(plain)
            if (lines.isNotEmpty()) return LyricsResult.Success(lines, isSynced = false)
        }
        return null
    }

    private fun cleanTrackTitle(title: String): String =
        title
            .replace(Regex("\\s*\\[[^\\]]*\\]\\s*"), " ")
            .replace(Regex("\\s*\\([^\\)]*(?i:video|audio|lyric|remaster|live|official|version|feat\\.)[^\\)]*\\)\\s*"), " ")
            .trim()

    private fun parseLrc(lrc: String): List<LyricLine> {
        val pattern = Pattern.compile("\\[(\\d{2,}):(\\d{2})[.:](\\d{2,3})\\](.*)")
        val lines = mutableListOf<LyricLine>()
        lrc.lines().forEach { line ->
            val matcher = pattern.matcher(line)
            while (matcher.find()) {
                val min = matcher.group(1)?.toLongOrNull() ?: 0L
                val sec = matcher.group(2)?.toLongOrNull() ?: 0L
                val frac = matcher.group(3) ?: "0"
                val ms = if (frac.length == 2) (frac.toLongOrNull() ?: 0L) * 10 else frac.toLongOrNull() ?: 0L
                val text = matcher.group(4)?.trim().orEmpty()
                lines.add(LyricLine(min * 60_000L + sec * 1000L + ms, text))
            }
        }
        return lines.sortedBy { it.timestampMs }
    }

    private fun plainToLines(text: String): List<LyricLine> =
        text.lines().map { it.trim() }.filter { it.isNotEmpty() }.map { LyricLine(0L, it) }
}
