package app.olus.ytmusic.autolauncher.ui.components

import android.annotation.SuppressLint
import android.webkit.CookieManager
import android.webkit.WebStorage
import android.webkit.WebView
import android.webkit.WebViewClient
import org.json.JSONObject
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.RadioButtonUnchecked
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import app.olus.ytmusic.autolauncher.data.remote.cover.CoverSearchClient
import app.olus.ytmusic.autolauncher.data.remote.innertube.YouTubeSessionData
import app.olus.ytmusic.autolauncher.domain.model.DomainTrack
import app.olus.ytmusic.autolauncher.domain.model.PlaylistSummary
import app.olus.ytmusic.autolauncher.domain.model.RemoteCollectionSummary
import app.olus.ytmusic.autolauncher.ui.theme.CrimsonPrimary
import app.olus.ytmusic.autolauncher.ui.theme.EmeraldSuccess
import app.olus.ytmusic.autolauncher.ui.theme.ObsidianSurface
import app.olus.ytmusic.autolauncher.ui.theme.ObsidianSurfaceHigh
import app.olus.ytmusic.autolauncher.ui.theme.TextSecondary
import coil.compose.AsyncImage
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AddToPlaylistSheet(
    tracksToAdd: List<DomainTrack>,
    playlists: List<PlaylistSummary>,
    trackMembership: Map<String, Set<Long>>,
    onTogglePlaylist: (playlistId: Long, track: DomainTrack) -> Unit,
    onAddBatchToPlaylist: (playlistId: Long, tracks: List<DomainTrack>) -> Unit,
    onCreatePlaylistWithTracks: (title: String, tracks: List<DomainTrack>) -> Unit,
    onDismiss: () -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var showCreate by remember { mutableStateOf(false) }
    var newTitle by remember { mutableStateOf("") }
    val singleTrack = tracksToAdd.singleOrNull()

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = ObsidianSurface
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp)
                .padding(bottom = 24.dp)
        ) {
            Text(
                text = if (singleTrack != null) "Zu Playlist hinzufügen" else "${tracksToAdd.size} Songs hinzufügen",
                style = MaterialTheme.typography.headlineSmall
            )
            if (singleTrack != null) {
                Text(
                    text = "${singleTrack.title} • ${singleTrack.artist}",
                    style = MaterialTheme.typography.bodySmall,
                    color = TextSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Spacer(modifier = Modifier.height(14.dp))

            if (showCreate) {
                OutlinedTextField(
                    value = newTitle,
                    onValueChange = { newTitle = it },
                    label = { Text("Name der neuen Playlist") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(modifier = Modifier.height(10.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                    OutlinedButton(onClick = { showCreate = false }, modifier = Modifier.weight(1f)) {
                        Text("Zurück")
                    }
                    Button(
                        onClick = {
                            if (newTitle.isNotBlank()) {
                                onCreatePlaylistWithTracks(newTitle.trim(), tracksToAdd)
                                onDismiss()
                            }
                        },
                        enabled = newTitle.isNotBlank(),
                        colors = ButtonDefaults.buttonColors(containerColor = CrimsonPrimary),
                        modifier = Modifier.weight(1f)
                    ) {
                        Text("Erstellen")
                    }
                }
            } else {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(ObsidianSurfaceHigh)
                        .clickable { showCreate = true }
                        .padding(14.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(Icons.Rounded.Add, contentDescription = null, tint = CrimsonPrimary)
                    Spacer(modifier = Modifier.width(12.dp))
                    Text("Neue Playlist erstellen", style = MaterialTheme.typography.titleMedium)
                }

                Spacer(modifier = Modifier.height(10.dp))
                HorizontalDivider(color = Color.White.copy(alpha = 0.06f))
                Spacer(modifier = Modifier.height(6.dp))

                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height((playlists.size * 68).coerceAtMost(360).dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    items(playlists, key = { it.id }) { playlist ->
                        val isMember = singleTrack != null &&
                            trackMembership[singleTrack.trackId]?.contains(playlist.id) == true

                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .clickable {
                                    if (singleTrack != null) {
                                        onTogglePlaylist(playlist.id, singleTrack)
                                    } else {
                                        onAddBatchToPlaylist(playlist.id, tracksToAdd)
                                        onDismiss()
                                    }
                                }
                                .padding(vertical = 8.dp, horizontal = 6.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            MosaicCover(
                                customCoverUrl = playlist.customCoverUrl,
                                mosaicThumbnails = playlist.mosaicThumbnails,
                                fallbackTitle = playlist.title,
                                modifier = Modifier.size(46.dp),
                                cornerRadius = 10.dp
                            )
                            Spacer(modifier = Modifier.width(12.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = playlist.title,
                                    style = MaterialTheme.typography.titleMedium,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = "${playlist.trackCount} Songs",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = TextSecondary
                                )
                            }
                            if (singleTrack != null) {
                                Icon(
                                    imageVector = if (isMember) Icons.Rounded.CheckCircle else Icons.Rounded.RadioButtonUnchecked,
                                    contentDescription = null,
                                    tint = if (isMember) EmeraldSuccess else TextSecondary
                                )
                            } else {
                                Icon(Icons.Rounded.Add, contentDescription = null, tint = CrimsonPrimary)
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun CreatePlaylistDialog(
    onCreate: (title: String, description: String) -> Unit,
    onDismiss: () -> Unit
) {
    var title by remember { mutableStateOf("") }
    var description by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = ObsidianSurface,
        title = { Text("Neue Playlist") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    value = title,
                    onValueChange = { title = it },
                    label = { Text("Name") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = description,
                    onValueChange = { description = it },
                    label = { Text("Beschreibung (optional)") },
                    maxLines = 2,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        },
        confirmButton = {
            Button(
                onClick = { onCreate(title.trim(), description.trim()) },
                enabled = title.isNotBlank(),
                colors = ButtonDefaults.buttonColors(containerColor = CrimsonPrimary)
            ) {
                Text("Erstellen")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Abbrechen") }
        }
    )
}

@Composable
fun CoverPickerDialog(
    initialQuery: String,
    currentCoverUrl: String?,
    coverSearchClient: CoverSearchClient,
    onSelectCover: (String?) -> Unit,
    onDismiss: () -> Unit
) {
    var query by remember { mutableStateOf(initialQuery) }
    var customUrl by remember { mutableStateOf(currentCoverUrl.orEmpty()) }
    var results by remember { mutableStateOf<List<String>>(emptyList()) }
    var isLoading by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()

    fun search() {
        if (query.isBlank()) return
        isLoading = true
        scope.launch {
            results = coverSearchClient.searchCovers(query)
            isLoading = false
        }
    }

    LaunchedEffect(Unit) { if (query.isNotBlank()) search() }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth(0.94f)
                .fillMaxHeight(0.82f)
                .clip(RoundedCornerShape(24.dp))
                .background(ObsidianSurface)
                .padding(18.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                Text("Cover wählen", style = MaterialTheme.typography.headlineSmall, modifier = Modifier.weight(1f))
                IconButton(onClick = onDismiss) { Icon(Icons.Rounded.Close, contentDescription = "Schließen") }
            }
            Spacer(modifier = Modifier.height(8.dp))
            OutlinedTextField(
                value = customUrl,
                onValueChange = { customUrl = it },
                label = { Text("Eigene Bild-URL (optional)") },
                singleLine = true,
                trailingIcon = {
                    if (customUrl.isNotBlank()) {
                        TextButton(onClick = { onSelectCover(customUrl.trim()); onDismiss() }) {
                            Text("OK", color = CrimsonPrimary)
                        }
                    }
                },
                modifier = Modifier.fillMaxWidth()
            )
            TextButton(onClick = { onSelectCover(null); onDismiss() }) {
                Text("Automatisch (2×2 Song-Mosaik)", color = TextSecondary)
            }
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                OutlinedTextField(
                    value = query,
                    onValueChange = { query = it },
                    label = { Text("Im Web nach Cover suchen") },
                    singleLine = true,
                    modifier = Modifier.weight(1f)
                )
                IconButton(onClick = { search() }) {
                    Icon(Icons.Rounded.Search, contentDescription = "Suchen")
                }
            }
            Spacer(modifier = Modifier.height(10.dp))
            if (isLoading) {
                Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator(color = CrimsonPrimary)
                }
            } else {
                LazyVerticalGrid(
                    columns = GridCells.Fixed(3),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    items(results) { url ->
                        AsyncImage(
                            model = url,
                            contentDescription = null,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier
                                .aspectRatio(1f)
                                .clip(RoundedCornerShape(10.dp))
                                .clickable { onSelectCover(url); onDismiss() }
                        )
                    }
                }
            }
        }
    }
}

@SuppressLint("SetJavaScriptEnabled")
@Composable
fun YouTubeLoginDialog(
    onSessionCaptured: (YouTubeSessionData) -> Unit,
    onDismiss: () -> Unit
) {
    val loginUrl =
        "https://accounts.google.com/ServiceLogin?service=youtube&uilel=3&passive=false&continue=https%3A%2F%2Fmusic.youtube.com%2F&hl=de"
    var statusText by remember { mutableStateOf("Wähle dein Google-Konto und danach ggf. deinen YouTube-Kanal") }
    var isSignedInOnYtMusic by remember { mutableStateOf(false) }
    var isConfirming by remember { mutableStateOf(false) }
    var webViewRef by remember { mutableStateOf<WebView?>(null) }

    fun resetAndReloadAccountChooser(wv: WebView?) {
        isSignedInOnYtMusic = false
        isConfirming = false
        statusText = "Cookies werden geleert — bitte Konto wählen..."
        val cm = CookieManager.getInstance()
        WebStorage.getInstance().deleteAllData()
        wv?.clearCache(true)
        wv?.clearHistory()
        cm.removeSessionCookies(null)
        cm.removeAllCookies {
            cm.flush()
            wv?.post {
                wv.loadUrl(loginUrl)
            }
        }
    }

    fun confirmActiveSession() {
        val wv = webViewRef ?: return
        if (isConfirming) return
        isConfirming = true
        val cm = CookieManager.getInstance()
        cm.flush()
        val cookies = cm.getCookie("https://music.youtube.com").orEmpty()
        val hasAuth = cookies.contains("SAPISID=") ||
            cookies.contains("__Secure-3PAPISID=") ||
            cookies.contains("__Secure-1PAPISID=")
        if (!hasAuth) {
            isConfirming = false
            statusText = "Noch nicht angemeldet — bitte erst einloggen"
            return
        }

        val js = """
            (function() {
              try {
                var cfg = window.ytcfg ? window.ytcfg : null;
                var sessionIdx = cfg && cfg.get ? String(cfg.get('SESSION_INDEX') ?? '0') : '0';
                var pageId = cfg && cfg.get ? (cfg.get('DELEGATED_SESSION_ID') || '') : '';
                var dataSyncId = cfg && cfg.get ? (cfg.get('DATASYNC_ID') || '') : '';
                var label = '';
                var avatarBtn = document.querySelector('ytmusic-settings-button button, button#avatar-btn');
                if (avatarBtn) label = avatarBtn.getAttribute('aria-label') || '';
                return JSON.stringify({ authUser: sessionIdx, pageId: String(pageId || ''), dataSyncId: String(dataSyncId || ''), label: String(label || '') });
              } catch (e) {
                return JSON.stringify({ authUser: '0', pageId: '', dataSyncId: '', label: '' });
              }
            })();
        """.trimIndent()

        wv.evaluateJavascript(js) { raw ->
            val session = runCatching {
                val decoded = if (raw != null && raw.startsWith("\"") && raw.endsWith("\"")) {
                    org.json.JSONTokener(raw).nextValue() as String
                } else {
                    raw ?: "{}"
                }
                val json = JSONObject(decoded)
                val cleanDataSync = json.optString("dataSyncId")
                    .substringBefore("||")
                    .takeIf { it.isNotBlank() && it != "null" }
                YouTubeSessionData(
                    cookies = cookies,
                    authUser = json.optString("authUser", "0").ifBlank { "0" },
                    pageId = json.optString("pageId").takeIf { it.isNotBlank() && it != "null" },
                    dataSyncId = cleanDataSync,
                    accountLabel = json.optString("label").takeIf { it.isNotBlank() && it != "null" }
                )
            }.getOrElse {
                YouTubeSessionData(cookies = cookies)
            }
            onSessionCaptured(session)
        }
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .background(ObsidianSurface)
                .statusBarsPadding()
                .navigationBarsPadding()
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("YouTube-Anmeldung", style = MaterialTheme.typography.titleLarge)
                    Text(statusText, style = MaterialTheme.typography.bodySmall, color = if (isSignedInOnYtMusic) EmeraldSuccess else TextSecondary)
                }
                TextButton(onClick = { resetAndReloadAccountChooser(webViewRef) }) {
                    Text("Neu", color = TextSecondary)
                }
                IconButton(onClick = onDismiss) {
                    Icon(Icons.Rounded.Close, contentDescription = "Schließen")
                }
            }

            if (isSignedInOnYtMusic) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(EmeraldSuccess.copy(alpha = 0.14f))
                        .padding(horizontal = 14.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text(
                        text = "Angemeldet! Falls du mehrere Kanäle hast, wechsle oben rechts im Profil-Icon — dann übernehmen.",
                        style = MaterialTheme.typography.bodySmall,
                        color = Color.White,
                        modifier = Modifier.weight(1f)
                    )
                    Button(
                        onClick = { confirmActiveSession() },
                        enabled = !isConfirming,
                        colors = ButtonDefaults.buttonColors(containerColor = CrimsonPrimary)
                    ) {
                        Text(if (isConfirming) "..." else "Übernehmen")
                    }
                }
            }

            AndroidView(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
                factory = { ctx ->
                    WebView(ctx).apply {
                        webViewRef = this
                        settings.javaScriptEnabled = true
                        settings.domStorageEnabled = true
                        settings.userAgentString = settings.userAgentString
                            .replace("; wv", "")
                            .replace(Regex("Version/\\d+\\.\\d+ "), "")
                        val cm = CookieManager.getInstance()
                        cm.setAcceptCookie(true)
                        cm.setAcceptThirdPartyCookies(this, true)
                        webViewClient = object : WebViewClient() {
                            override fun onPageFinished(view: WebView?, url: String?) {
                                super.onPageFinished(view, url)
                                cm.flush()
                                val cookies = cm.getCookie("https://music.youtube.com").orEmpty()
                                val hasAuth = cookies.contains("SAPISID=") ||
                                    cookies.contains("__Secure-3PAPISID=") ||
                                    cookies.contains("__Secure-1PAPISID=")
                                if (hasAuth && url?.contains("music.youtube.com") == true) {
                                    isSignedInOnYtMusic = true
                                    statusText = "Bereit — ggf. Kanal wählen und auf „Übernehmen“ tippen"
                                } else if (url?.contains("accounts.google.com") == true) {
                                    isSignedInOnYtMusic = false
                                    statusText = "Bitte Google-Konto auswählen und anmelden"
                                }
                            }
                        }
                        resetAndReloadAccountChooser(this)
                    }
                }
            )
        }
    }
}

@Composable
fun MultiSelectImportDialog(
    title: String,
    items: List<RemoteCollectionSummary>,
    isLoading: Boolean,
    errorMessage: String?,
    importStatus: String?,
    onImportSelected: (List<RemoteCollectionSummary>) -> Unit,
    onDismiss: () -> Unit
) {
    val selectedIds = remember { mutableStateListOf<String>() }

    LaunchedEffect(items) {
        if (items.isNotEmpty() && selectedIds.isEmpty()) {
            selectedIds.addAll(items.map { it.browseId })
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = ObsidianSurface,
        title = { Text(title) },
        text = {
            Column(modifier = Modifier.fillMaxWidth().height(380.dp)) {
                when {
                    isLoading -> {
                        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                CircularProgressIndicator(color = CrimsonPrimary)
                                Spacer(modifier = Modifier.height(10.dp))
                                Text("Lade Playlisten...", style = MaterialTheme.typography.bodySmall)
                            }
                        }
                    }
                    errorMessage != null -> {
                        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                            Text(errorMessage, color = MaterialTheme.colorScheme.error)
                        }
                    }
                    items.isEmpty() -> {
                        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                            Text("Keine Playlisten gefunden.", color = TextSecondary)
                        }
                    }
                    else -> {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text("${selectedIds.size} / ${items.size} ausgewählt", style = MaterialTheme.typography.bodySmall)
                            TextButton(onClick = {
                                if (selectedIds.size == items.size) selectedIds.clear()
                                else {
                                    selectedIds.clear()
                                    selectedIds.addAll(items.map { it.browseId })
                                }
                            }) {
                                Text(if (selectedIds.size == items.size) "Keine" else "Alle", color = CrimsonPrimary)
                            }
                        }
                        if (importStatus != null) {
                            Text(importStatus, color = EmeraldSuccess, style = MaterialTheme.typography.bodySmall)
                            Spacer(modifier = Modifier.height(6.dp))
                        }
                        LazyColumn(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            items(items, key = { it.browseId }) { item ->
                                val checked = item.browseId in selectedIds
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(10.dp))
                                        .background(ObsidianSurfaceHigh)
                                        .clickable {
                                            if (checked) selectedIds.remove(item.browseId)
                                            else selectedIds.add(item.browseId)
                                        }
                                        .padding(8.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    AsyncImage(
                                        model = item.thumbnailUrl,
                                        contentDescription = item.title,
                                        contentScale = ContentScale.Crop,
                                        modifier = Modifier
                                            .size(46.dp)
                                            .clip(RoundedCornerShape(8.dp))
                                            .background(ObsidianSurface)
                                    )
                                    Spacer(modifier = Modifier.width(10.dp))
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(item.title, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                        if (item.subtitle.isNotBlank()) {
                                            Text(item.subtitle, style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                        }
                                    }
                                    Checkbox(
                                        checked = checked,
                                        onCheckedChange = {
                                            if (it) selectedIds.add(item.browseId)
                                            else selectedIds.remove(item.browseId)
                                        },
                                        colors = CheckboxDefaults.colors(checkedColor = CrimsonPrimary)
                                    )
                                }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val chosen = items.filter { it.browseId in selectedIds }
                    onImportSelected(chosen)
                },
                enabled = !isLoading && selectedIds.isNotEmpty() && importStatus == null,
                colors = ButtonDefaults.buttonColors(containerColor = CrimsonPrimary)
            ) {
                Text("Importieren (${selectedIds.size})")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Schließen") }
        }
    )
}
