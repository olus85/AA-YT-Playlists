package app.olus.ytmusic.autolauncher.media

import android.content.ContentProvider
import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.Shader
import android.net.Uri
import android.os.ParcelFileDescriptor
import app.olus.ytmusic.autolauncher.core.logging.AppLogger
import app.olus.ytmusic.autolauncher.data.local.dao.LibraryDao
import app.olus.ytmusic.autolauncher.data.remote.jellyfin.JellyfinClient
import dagger.hilt.EntryPoint
import dagger.hilt.InstallIn
import dagger.hilt.android.EntryPointAccessors
import dagger.hilt.components.SingletonComponent
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.FileOutputStream

class AlbumArtContentProvider : ContentProvider() {

    @EntryPoint
    @InstallIn(SingletonComponent::class)
    interface ArtProviderEntryPoint {
        fun okHttpClient(): OkHttpClient
        fun libraryDao(): LibraryDao
        fun jellyfinClient(): JellyfinClient
    }

    private val entryPoint: ArtProviderEntryPoint by lazy {
        EntryPointAccessors.fromApplication(
            requireNotNull(context).applicationContext,
            ArtProviderEntryPoint::class.java
        )
    }

    override fun onCreate(): Boolean = true

    override fun openFile(uri: Uri, mode: String): ParcelFileDescriptor? {
        val ctx = context ?: return null
        val cacheDir = File(ctx.cacheDir, CACHE_DIR_NAME).apply { mkdirs() }

        val segments = uri.pathSegments
        val targetFile = when {
            segments.size >= 2 && segments[0] == "track" -> {
                val trackId = sanitize(segments[1])
                val remoteUrl = uri.getQueryParameter("src")
                resolveTrackArtFile(cacheDir, trackId, remoteUrl)
            }
            segments.size >= 2 && segments[0] == "playlist" -> {
                val playlistId = segments[1].toLongOrNull() ?: return null
                val version = uri.getQueryParameter("v")?.toIntOrNull() ?: 1
                resolvePlaylistArtFile(cacheDir, playlistId, version)
            }
            else -> resolveFallbackFile(cacheDir, "A")
        }

        return ParcelFileDescriptor.open(targetFile, ParcelFileDescriptor.MODE_READ_ONLY)
    }

    private fun resolveTrackArtFile(cacheDir: File, trackId: String, remoteUrl: String?): File {
        val cached = File(cacheDir, "track_$trackId.jpg")
        if (cached.exists() && cached.length() > 0L) return cached

        val url = remoteUrl?.takeIf { it.isNotBlank() }
        if (url != null) {
            val bitmap = downloadBitmap(url, isJellyfin = trackId.startsWith("jf_"))
            if (bitmap != null) {
                val square = cropAndScaleSquare(bitmap, TARGET_SIZE_PX)
                if (saveBitmapAtomic(square, cached)) {
                    if (square !== bitmap) bitmap.recycle()
                    square.recycle()
                    return cached
                }
                if (square !== bitmap) square.recycle()
                bitmap.recycle()
            }
        }
        return resolveFallbackFile(cacheDir, "♪")
    }

    private fun resolvePlaylistArtFile(cacheDir: File, playlistId: Long, version: Int): File {
        val cached = File(cacheDir, "playlist_${playlistId}_v${version}.jpg")
        if (cached.exists() && cached.length() > 0L) return cached

        // Delete older versions for this playlist
        cacheDir.listFiles { _, name ->
            name.startsWith("playlist_${playlistId}_v") && name != cached.name
        }?.forEach { it.delete() }

        val (customCoverUrl, title, trackThumbs) = runBlocking {
            val dao = entryPoint.libraryDao()
            val playlist = dao.getPlaylistById(playlistId)
            val thumbs = dao.getTopThumbnailsForPlaylist(playlistId).distinct().take(4)
            Triple(playlist?.customCoverUrl, playlist?.title ?: "Playlist", thumbs)
        }

        if (!customCoverUrl.isNullOrBlank()) {
            val isJf = customCoverUrl.contains("/Items/") && customCoverUrl.contains("/Images/")
            val bmp = downloadBitmap(customCoverUrl, isJellyfin = isJf)
            if (bmp != null) {
                val square = cropAndScaleSquare(bmp, TARGET_SIZE_PX)
                if (saveBitmapAtomic(square, cached)) {
                    if (square !== bmp) bmp.recycle()
                    square.recycle()
                    return cached
                }
                if (square !== bmp) square.recycle()
                bmp.recycle()
            }
        }

        if (trackThumbs.size >= 4) {
            val tiles = trackThumbs.mapNotNull { url ->
                val bmp = downloadBitmap(url, isJellyfin = url.contains("/Images/Primary")) ?: return@mapNotNull null
                val sq = cropAndScaleSquare(bmp, TARGET_SIZE_PX / 2)
                if (sq !== bmp) bmp.recycle()
                sq
            }
            if (tiles.size == 4) {
                val mosaic = Bitmap.createBitmap(TARGET_SIZE_PX, TARGET_SIZE_PX, Bitmap.Config.ARGB_8888)
                val canvas = Canvas(mosaic)
                canvas.drawColor(Color.parseColor("#13161F"))
                val half = TARGET_SIZE_PX / 2
                canvas.drawBitmap(tiles[0], 0f, 0f, null)
                canvas.drawBitmap(tiles[1], half.toFloat(), 0f, null)
                canvas.drawBitmap(tiles[2], 0f, half.toFloat(), null)
                canvas.drawBitmap(tiles[3], half.toFloat(), half.toFloat(), null)
                val dividerPaint = Paint().apply {
                    color = Color.parseColor("#22000000")
                    strokeWidth = 3f
                }
                canvas.drawLine(half.toFloat(), 0f, half.toFloat(), TARGET_SIZE_PX.toFloat(), dividerPaint)
                canvas.drawLine(0f, half.toFloat(), TARGET_SIZE_PX.toFloat(), half.toFloat(), dividerPaint)
                tiles.forEach { it.recycle() }
                if (saveBitmapAtomic(mosaic, cached)) {
                    mosaic.recycle()
                    return cached
                }
                mosaic.recycle()
            } else {
                tiles.firstOrNull()?.let { first ->
                    val scaled = cropAndScaleSquare(first, TARGET_SIZE_PX)
                    tiles.drop(1).forEach { it.recycle() }
                    if (saveBitmapAtomic(scaled, cached)) {
                        if (scaled !== first) first.recycle()
                        scaled.recycle()
                        return cached
                    }
                    if (scaled !== first) scaled.recycle()
                    first.recycle()
                }
            }
        } else if (trackThumbs.isNotEmpty()) {
            val bmp = downloadBitmap(trackThumbs.first(), isJellyfin = trackThumbs.first().contains("/Images/Primary"))
            if (bmp != null) {
                val square = cropAndScaleSquare(bmp, TARGET_SIZE_PX)
                if (saveBitmapAtomic(square, cached)) {
                    if (square !== bmp) bmp.recycle()
                    square.recycle()
                    return cached
                }
                if (square !== bmp) square.recycle()
                bmp.recycle()
            }
        }

        val initial = title.trim().firstOrNull()?.uppercaseChar()?.toString() ?: "♪"
        return generateFallbackToFile(cached, initial)
    }

    private fun resolveFallbackFile(cacheDir: File, glyph: String): File {
        val file = File(cacheDir, "fallback_${glyph.hashCode()}.jpg")
        if (file.exists() && file.length() > 0L) return file
        return generateFallbackToFile(file, glyph)
    }

    private fun generateFallbackToFile(target: File, glyph: String): File {
        val bitmap = Bitmap.createBitmap(TARGET_SIZE_PX, TARGET_SIZE_PX, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = LinearGradient(
                0f, 0f, TARGET_SIZE_PX.toFloat(), TARGET_SIZE_PX.toFloat(),
                intArrayOf(Color.parseColor("#181C28"), Color.parseColor("#2A1624"), Color.parseColor("#12151E")),
                null,
                Shader.TileMode.CLAMP
            )
        }
        canvas.drawRect(0f, 0f, TARGET_SIZE_PX.toFloat(), TARGET_SIZE_PX.toFloat(), bgPaint)

        val circlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.argb(42, 255, 59, 92)
        }
        canvas.drawCircle(TARGET_SIZE_PX / 2f, TARGET_SIZE_PX / 2f, TARGET_SIZE_PX * 0.28f, circlePaint)

        val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            textSize = TARGET_SIZE_PX * 0.30f
            textAlign = Paint.Align.CENTER
            isFakeBoldText = true
        }
        val bounds = Rect()
        textPaint.getTextBounds(glyph, 0, glyph.length, bounds)
        val y = TARGET_SIZE_PX / 2f - bounds.exactCenterY()
        canvas.drawText(glyph, TARGET_SIZE_PX / 2f, y, textPaint)

        saveBitmapAtomic(bitmap, target)
        bitmap.recycle()
        return target
    }

    private fun downloadBitmap(url: String, isJellyfin: Boolean): Bitmap? = try {
        val reqBuilder = Request.Builder()
            .url(url)
            .header("User-Agent", "AutoBeats/3.0")
        if (isJellyfin) {
            entryPoint.jellyfinClient().getAuthHeaders().forEach { (k, v) ->
                reqBuilder.header(k, v)
            }
        }
        entryPoint.okHttpClient().newCall(reqBuilder.build()).execute().use { resp ->
            if (!resp.isSuccessful) return null
            val bytes = resp.body?.bytes() ?: return null
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
        }
    } catch (e: Exception) {
        AppLogger.w(TAG, "Artwork download failed for $url", e)
        null
    }

    private fun cropAndScaleSquare(src: Bitmap, sizePx: Int): Bitmap {
        val side = minOf(src.width, src.height)
        val left = (src.width - side) / 2
        val top = (src.height - side) / 2
        val cropped = if (src.width != src.height) {
            Bitmap.createBitmap(src, left, top, side, side)
        } else {
            src
        }
        val scaled = if (cropped.width != sizePx || cropped.height != sizePx) {
            Bitmap.createScaledBitmap(cropped, sizePx, sizePx, true).also {
                if (cropped !== src) cropped.recycle()
            }
        } else {
            cropped
        }
        return scaled
    }

    private fun saveBitmapAtomic(bitmap: Bitmap, dest: File): Boolean = try {
        val tmp = File(dest.parentFile, "${dest.name}.tmp")
        FileOutputStream(tmp).use { fos ->
            bitmap.compress(Bitmap.CompressFormat.JPEG, 88, fos)
        }
        if (tmp.renameTo(dest)) true else {
            dest.delete()
            tmp.renameTo(dest)
        }
    } catch (e: Exception) {
        AppLogger.w(TAG, "Failed saving art cache ${dest.name}", e)
        false
    }

    private fun sanitize(value: String): String =
        value.replace(Regex("[^A-Za-z0-9_-]"), "_")

    override fun getType(uri: Uri): String = "image/jpeg"
    override fun query(uri: Uri, p: Array<out String>?, s: String?, sa: Array<out String>?, so: String?): Cursor? = null
    override fun insert(uri: Uri, values: ContentValues?): Uri? = null
    override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?): Int = 0
    override fun update(uri: Uri, values: ContentValues?, selection: String?, selectionArgs: Array<out String>?): Int = 0

    companion object {
        private const val TAG = "AlbumArtProvider"
        private const val CACHE_DIR_NAME = "artwork_v3"
        private const val TARGET_SIZE_PX = 600

        fun buildTrackArtUri(context: Context, trackId: String, remoteUrl: String?): Uri =
            Uri.Builder()
                .scheme("content")
                .authority("${context.packageName}.artwork")
                .appendPath("track")
                .appendPath(trackId)
                .appendQueryParameter("src", remoteUrl.orEmpty())
                .build()

        fun buildPlaylistArtUri(context: Context, playlistId: Long, coverVersion: Int): Uri =
            Uri.Builder()
                .scheme("content")
                .authority("${context.packageName}.artwork")
                .appendPath("playlist")
                .appendPath(playlistId.toString())
                .appendQueryParameter("v", coverVersion.toString())
                .build()
    }
}
