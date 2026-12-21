package app.olus.ytmusic.autolauncher.core.logging

import android.content.Context
import android.util.Log
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

object AppLogger {

    private const val TAG = "AutoBeats"
    private const val LOG_FILE_NAME = "autobeats_diag.log"
    private const val MAX_LOG_BYTES = 2 * 1024 * 1024L

    private val lock = Any()
    private val ringBuffer = ArrayDeque<String>(250)
    private val dateFormat = SimpleDateFormat("yyyy-MM-dd HH:mm:ss.SSS", Locale.GERMANY)

    private val sensitivePattern = Regex(
        "(?i)(token|auth|authorization|cookie|sapisid|api[_-]?key|password|secret)\\s*[=:]\\s*['\"]?[^\\s,;'\"]+",
    )

    @Volatile
    private var logFile: File? = null

    fun init(context: Context) {
        logFile = File(context.cacheDir, LOG_FILE_NAME)
        i(TAG, "AutoBeats logger initialized")
    }

    fun d(tag: String, message: String) {
        val clean = scrub(message)
        safeAndroidLog { Log.d(tag, clean) }
        append("D", tag, clean)
    }

    fun i(tag: String, message: String) {
        val clean = scrub(message)
        safeAndroidLog { Log.i(tag, clean) }
        append("I", tag, clean)
    }

    fun w(tag: String, message: String, throwable: Throwable? = null) {
        val clean = scrub(message)
        safeAndroidLog { Log.w(tag, clean, throwable) }
        val suffix = throwable?.let { " | ${it.javaClass.simpleName}: ${scrub(it.message.orEmpty())}" }.orEmpty()
        append("W", tag, clean + suffix)
    }

    fun e(tag: String, message: String, throwable: Throwable? = null) {
        val clean = scrub(message)
        safeAndroidLog { Log.e(tag, clean, throwable) }
        val suffix = throwable?.let { "\n${scrub(it.stackTraceToString().take(1500))}" }.orEmpty()
        append("E", tag, clean + suffix)
    }

    fun exportLogs(): String = synchronized(lock) {
        val file = logFile
        if (file != null && file.exists()) {
            try {
                val bytes = file.readBytes()
                val start = (bytes.size - 120_000).coerceAtLeast(0)
                return String(bytes, start, bytes.size - start, Charsets.UTF_8)
            } catch (_: Exception) {
                // Fall back to ring buffer
            }
        }
        ringBuffer.joinToString("\n").ifEmpty { "Keine Logs vorhanden." }
    }

    fun getLogFile(): File? = logFile?.takeIf { it.exists() }

    fun clear() = synchronized(lock) {
        ringBuffer.clear()
        try {
            logFile?.takeIf { it.exists() }?.delete()
        } catch (_: Exception) {
        }
    }

    private fun append(level: String, tag: String, message: String) = synchronized(lock) {
        val ts = try {
            synchronized(dateFormat) { dateFormat.format(Date()) }
        } catch (_: Exception) {
            System.currentTimeMillis().toString()
        }
        val line = "[$ts] $level/$tag: $message"
        if (ringBuffer.size >= 250) {
            ringBuffer.removeFirst()
        }
        ringBuffer.addLast(line)

        val file = logFile ?: return@synchronized
        try {
            if (file.exists() && file.length() > MAX_LOG_BYTES) {
                file.writeText("=== Log rotated ===\n")
            }
            file.appendText("$line\n")
        } catch (_: Exception) {
        }
    }

    private fun scrub(text: String): String =
        text.replace(sensitivePattern, "$1=[REDACTED]")

    private inline fun safeAndroidLog(block: () -> Unit) {
        try {
            block()
        } catch (_: Throwable) {
            // Safe when executed in plain JVM unit tests
        }
    }
}
