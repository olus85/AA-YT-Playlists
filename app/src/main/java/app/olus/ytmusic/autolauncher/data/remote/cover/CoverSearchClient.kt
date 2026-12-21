package app.olus.ytmusic.autolauncher.data.remote.cover

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.net.URLEncoder
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class CoverSearchClient @Inject constructor(
    private val okHttpClient: OkHttpClient
) {
    suspend fun searchCovers(query: String): List<String> = withContext(Dispatchers.IO) {
        if (query.isBlank()) return@withContext emptyList()
        val encoded = URLEncoder.encode(query.trim(), "UTF-8")

        coroutineScope {
            val itunesAlbums = async {
                runCatching {
                    val req = Request.Builder()
                        .url("https://itunes.apple.com/search?term=$encoded&entity=album&limit=20")
                        .build()
                    okHttpClient.newCall(req).execute().use { resp ->
                        if (!resp.isSuccessful) return@use emptyList()
                        val arr = JSONObject(resp.body?.string().orEmpty()).optJSONArray("results") ?: return@use emptyList()
                        (0 until arr.length()).mapNotNull {
                            arr.optJSONObject(it)?.optString("artworkUrl100")
                                ?.takeIf { url -> url.isNotBlank() }
                                ?.replace("100x100bb.jpg", "1000x1000bb.jpg")
                        }
                    }
                }.getOrDefault(emptyList())
            }

            val deezerAlbums = async {
                runCatching {
                    val req = Request.Builder()
                        .url("https://api.deezer.com/search/album?q=$encoded&limit=20")
                        .build()
                    okHttpClient.newCall(req).execute().use { resp ->
                        if (!resp.isSuccessful) return@use emptyList()
                        val arr = JSONObject(resp.body?.string().orEmpty()).optJSONArray("data") ?: return@use emptyList()
                        (0 until arr.length()).mapNotNull {
                            arr.optJSONObject(it)?.optString("cover_xl")?.takeIf { url -> url.isNotBlank() }
                        }
                    }
                }.getOrDefault(emptyList())
            }

            (itunesAlbums.await() + deezerAlbums.await()).distinct()
        }
    }
}
