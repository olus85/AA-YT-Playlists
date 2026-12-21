package app.olus.ytmusic.autolauncher.data.remote.innertube

import android.content.Context
import android.content.SharedPreferences
import android.webkit.CookieManager
import android.webkit.WebStorage
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey
import app.olus.ytmusic.autolauncher.core.logging.AppLogger
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.security.MessageDigest
import javax.inject.Inject
import javax.inject.Singleton

data class YouTubeSessionData(
    val cookies: String,
    val authUser: String = "0",
    val pageId: String? = null,
    val dataSyncId: String? = null,
    val accountLabel: String? = null
)

interface YouTubeAuthHeaderProvider {
    val isLoggedIn: Boolean
    val pageId: String? get() = null
    val dataSyncId: String? get() = null
    fun buildAuthHeaders(origin: String = YT_MUSIC_ORIGIN): Map<String, String>

    companion object {
        const val YT_MUSIC_ORIGIN = "https://music.youtube.com"

        fun extractCookieValue(cookieHeader: String, name: String): String? =
            cookieHeader.split(";")
                .map { it.trim() }
                .firstOrNull { it.startsWith("$name=") }
                ?.substringAfter("$name=")
                ?.trim()
                ?.takeIf { it.isNotEmpty() }

        fun computeSapisidHash(sapisid: String, timestampSec: Long, origin: String = YT_MUSIC_ORIGIN): String {
            val input = "$timestampSec $sapisid $origin"
            val digest = MessageDigest.getInstance("SHA-1").digest(input.toByteArray(Charsets.UTF_8))
            val hex = digest.joinToString("") { "%02x".format(it) }
            return "${timestampSec}_$hex"
        }

        fun buildHeadersFromCookies(
            cookies: String,
            origin: String = YT_MUSIC_ORIGIN,
            timestampSec: Long = System.currentTimeMillis() / 1000L,
            authUser: String = "0",
            pageId: String? = null
        ): Map<String, String> {
            val sapisid = extractCookieValue(cookies, "SAPISID")
                ?: extractCookieValue(cookies, "__Secure-3PAPISID")
                ?: extractCookieValue(cookies, "__Secure-1PAPISID")
                ?: return emptyMap()
            val hash = computeSapisidHash(sapisid, timestampSec, origin)
            val headers = linkedMapOf(
                "Cookie" to cookies,
                "Authorization" to "SAPISIDHASH $hash SAPISID1PHASH $hash SAPISID3PHASH $hash",
                "Origin" to origin,
                "X-Origin" to origin,
                "X-Goog-AuthUser" to authUser.ifBlank { "0" },
                "X-Youtube-Bootstrap-Logged-In" to "true"
            )
            if (!pageId.isNullOrBlank()) {
                headers["X-Goog-PageId"] = pageId
            }
            return headers
        }
    }
}

@Singleton
class YouTubeAuthManager @Inject constructor(
    @ApplicationContext private val context: Context
) : YouTubeAuthHeaderProvider {

    private val prefs: SharedPreferences by lazy {
        try {
            val masterKey = MasterKey.Builder(context)
                .setKeyScheme(MasterKey.KeyScheme.AES256_GCM)
                .build()
            EncryptedSharedPreferences.create(
                context,
                PREFS_NAME,
                masterKey,
                EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
                EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM
            )
        } catch (e: Exception) {
            AppLogger.w(TAG, "EncryptedSharedPreferences fallback for YouTube auth", e)
            context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        }
    }

    private val _isLoggedIn = MutableStateFlow(hasValidSession(prefs.getString(KEY_COOKIES, null)))
    val isLoggedInFlow: StateFlow<Boolean> = _isLoggedIn.asStateFlow()

    override val isLoggedIn: Boolean
        get() = _isLoggedIn.value

    override val pageId: String?
        get() = prefs.getString(KEY_PAGE_ID, null)?.takeIf { it.isNotBlank() }

    override val dataSyncId: String?
        get() = prefs.getString(KEY_DATA_SYNC_ID, null)?.takeIf { it.isNotBlank() }

    private val _accountLabel = MutableStateFlow(prefs.getString(KEY_ACCOUNT_LABEL, null))
    val accountLabel: StateFlow<String?> = _accountLabel.asStateFlow()

    fun saveSession(session: YouTubeSessionData): Boolean {
        if (!hasValidSession(session.cookies)) {
            AppLogger.w(TAG, "Rejected cookies without SAPISID/__Secure-3PAPISID/__Secure-1PAPISID")
            return false
        }
        prefs.edit()
            .putString(KEY_COOKIES, session.cookies)
            .putString(KEY_AUTH_USER, session.authUser.ifBlank { "0" })
            .apply {
                if (!session.pageId.isNullOrBlank()) putString(KEY_PAGE_ID, session.pageId)
                else remove(KEY_PAGE_ID)
                if (!session.dataSyncId.isNullOrBlank()) putString(KEY_DATA_SYNC_ID, session.dataSyncId)
                else remove(KEY_DATA_SYNC_ID)
                if (!session.accountLabel.isNullOrBlank()) putString(KEY_ACCOUNT_LABEL, session.accountLabel)
                else remove(KEY_ACCOUNT_LABEL)
            }
            .apply()
        _isLoggedIn.value = true
        _accountLabel.value = session.accountLabel
        AppLogger.i(
            TAG,
            "YouTube Music session saved (authUser=${session.authUser}, hasPageId=${!session.pageId.isNullOrBlank()}, hasDataSyncId=${!session.dataSyncId.isNullOrBlank()})"
        )
        return true
    }

    fun getCookies(): String? = prefs.getString(KEY_COOKIES, null)

    fun logout() {
        prefs.edit()
            .remove(KEY_COOKIES)
            .remove(KEY_AUTH_USER)
            .remove(KEY_PAGE_ID)
            .remove(KEY_DATA_SYNC_ID)
            .remove(KEY_ACCOUNT_LABEL)
            .apply()
        _isLoggedIn.value = false
        _accountLabel.value = null
        runCatching {
            val cm = CookieManager.getInstance()
            cm.removeAllCookies(null)
            cm.removeSessionCookies(null)
            cm.flush()
            WebStorage.getInstance().deleteAllData()
        }.onFailure {
            AppLogger.w(TAG, "Failed clearing WebView cookies during logout", it)
        }
        AppLogger.i(TAG, "YouTube Music session & WebView cookies cleared")
    }

    override fun buildAuthHeaders(origin: String): Map<String, String> {
        val cookies = getCookies() ?: return emptyMap()
        val authUser = prefs.getString(KEY_AUTH_USER, "0") ?: "0"
        return YouTubeAuthHeaderProvider.buildHeadersFromCookies(
            cookies = cookies,
            origin = origin,
            authUser = authUser,
            pageId = pageId
        )
    }

    private fun hasValidSession(cookies: String?): Boolean {
        if (cookies.isNullOrBlank()) return false
        return YouTubeAuthHeaderProvider.extractCookieValue(cookies, "SAPISID") != null ||
            YouTubeAuthHeaderProvider.extractCookieValue(cookies, "__Secure-3PAPISID") != null ||
            YouTubeAuthHeaderProvider.extractCookieValue(cookies, "__Secure-1PAPISID") != null
    }

    companion object {
        private const val TAG = "YouTubeAuthManager"
        private const val PREFS_NAME = "autobeats_yt_auth"
        private const val KEY_COOKIES = "yt_cookies"
        private const val KEY_AUTH_USER = "yt_auth_user"
        private const val KEY_PAGE_ID = "yt_page_id"
        private const val KEY_DATA_SYNC_ID = "yt_data_sync_id"
        private const val KEY_ACCOUNT_LABEL = "yt_account_label"
    }
}
