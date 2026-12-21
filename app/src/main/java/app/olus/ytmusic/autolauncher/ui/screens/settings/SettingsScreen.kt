package app.olus.ytmusic.autolauncher.ui.screens.settings

import android.content.Intent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AccountCircle
import androidx.compose.material.icons.rounded.ArrowDropDown
import androidx.compose.material.icons.rounded.Backup
import androidx.compose.material.icons.rounded.BugReport
import androidx.compose.material.icons.rounded.Cloud
import androidx.compose.material.icons.rounded.DeleteSweep
import androidx.compose.material.icons.rounded.DirectionsCar
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.Restore
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.Storage
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import app.olus.ytmusic.autolauncher.ui.components.MultiSelectImportDialog
import app.olus.ytmusic.autolauncher.ui.components.YouTubeLoginDialog
import app.olus.ytmusic.autolauncher.ui.theme.CrimsonPrimary
import app.olus.ytmusic.autolauncher.ui.theme.CyanSecondary
import app.olus.ytmusic.autolauncher.ui.theme.EmeraldSuccess
import app.olus.ytmusic.autolauncher.ui.theme.ObsidianBg
import app.olus.ytmusic.autolauncher.ui.theme.ObsidianSurface
import app.olus.ytmusic.autolauncher.ui.theme.TextSecondary
import kotlinx.coroutines.launch
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    viewModel: SettingsViewModel,
    bottomContentPadding: Dp
) {
    val playlists by viewModel.playlists.collectAsState()
    val quickSaveId by viewModel.quickSavePlaylistId.collectAsState()
    val aaAutoResume by viewModel.aaAutoResume.collectAsState()
    val aaGrid by viewModel.aaGridPlaylists.collectAsState()
    val autoRadio by viewModel.autoRadioEnabled.collectAsState()
    val cacheSizeMb by viewModel.audioCacheSizeMb.collectAsState()
    val cacheUsageBytes by viewModel.cacheUsageBytes.collectAsState()
    val jellyfinEnabled by viewModel.jellyfinEnabled.collectAsState()
    val isYtLoggedIn by viewModel.isYtLoggedIn.collectAsState()
    val isJfConfigured by viewModel.isJellyfinConfigured.collectAsState()
    val message by viewModel.message.collectAsState()

    val showYtImport by viewModel.showYtImport.collectAsState()
    val ytImportItems by viewModel.ytImportItems.collectAsState()
    val ytImportLoading by viewModel.ytImportLoading.collectAsState()
    val ytImportError by viewModel.ytImportError.collectAsState()
    val ytImportStatus by viewModel.ytImportStatus.collectAsState()

    val snackbarHostState = remember { SnackbarHostState() }
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var showYtLogin by remember { mutableStateOf(false) }
    var showQuickSaveMenu by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) { viewModel.refreshCacheUsage() }

    LaunchedEffect(message) {
        message?.let {
            snackbarHostState.showSnackbar(it)
            viewModel.clearMessage()
        }
    }

    val restoreLauncher = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        uri ?: return@rememberLauncherForActivityResult
        runCatching {
            val json = context.contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() }
            if (!json.isNullOrBlank()) viewModel.importBackupJson(json)
        }
    }

    Scaffold(
        containerColor = ObsidianBg,
        snackbarHost = { SnackbarHost(snackbarHostState) },
        topBar = {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(containerColor = ObsidianBg),
                title = {
                    Text("Einstellungen", style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold)
                }
            )
        }
    ) { padding ->
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(
                start = 16.dp,
                end = 16.dp,
                top = padding.calculateTopPadding() + 6.dp,
                bottom = bottomContentPadding + 28.dp
            ),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            // 1. YouTube Account
            item {
                SettingsSectionCard(icon = Icons.Rounded.AccountCircle, title = "YouTube-Konto") {
                    Text(
                        text = if (isYtLoggedIn) "Verbunden • Private Playlisten & 1-Tipp-Import aktiv" else "Optional: Melde dich an, um alle deine Playlisten auf einmal zu importieren.",
                        style = MaterialTheme.typography.bodySmall,
                        color = if (isYtLoggedIn) EmeraldSuccess else TextSecondary
                    )
                    Spacer(modifier = Modifier.height(10.dp))
                    if (isYtLoggedIn) {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                            Button(
                                onClick = { viewModel.openYouTubeImport() },
                                colors = ButtonDefaults.buttonColors(containerColor = CrimsonPrimary),
                                modifier = Modifier.weight(1f)
                            ) { Text("Playlists holen") }
                            OutlinedButton(
                                onClick = { viewModel.logoutYouTube() },
                                modifier = Modifier.weight(1f)
                            ) { Text("Abmelden") }
                        }
                    } else {
                        Button(
                            onClick = { showYtLogin = true },
                            colors = ButtonDefaults.buttonColors(containerColor = CrimsonPrimary),
                            modifier = Modifier.fillMaxWidth()
                        ) { Text("Mit YouTube anmelden") }
                    }
                }
            }

            // 2. Android Auto & Headunit
            item {
                SettingsSectionCard(icon = Icons.Rounded.DirectionsCar, title = "Android Auto & Headunit") {
                    val selectedQuickSaveName = playlists.firstOrNull { it.id == quickSaveId }?.title ?: "Favoriten"
                    Box {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { showQuickSaveMenu = true }
                                .padding(vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(Icons.Rounded.Favorite, contentDescription = null, tint = CrimsonPrimary, modifier = Modifier.size(20.dp))
                            Spacer(modifier = Modifier.width(12.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text("Ziel-Playlist für ♥-Button im Auto", style = MaterialTheme.typography.titleMedium)
                                Text(selectedQuickSaveName, style = MaterialTheme.typography.bodySmall, color = CrimsonPrimary)
                            }
                            Icon(Icons.Rounded.ArrowDropDown, contentDescription = null)
                        }
                        DropdownMenu(expanded = showQuickSaveMenu, onDismissRequest = { showQuickSaveMenu = false }) {
                            playlists.forEach { pl ->
                                DropdownMenuItem(
                                    text = { Text("${pl.title} (${pl.trackCount} Songs)") },
                                    onClick = {
                                        viewModel.appSettings.setQuickSavePlaylistId(pl.id)
                                        showQuickSaveMenu = false
                                    }
                                )
                            }
                        }
                    }

                    HorizontalDivider(color = Color.White.copy(alpha = 0.06f), modifier = Modifier.padding(vertical = 6.dp))

                    SwitchRow(
                        title = "Playlisten als Kacheln (Grid)",
                        subtitle = "Schöne Cover-Kacheln am Headunit statt reiner Liste",
                        checked = aaGrid,
                        onCheckedChange = { viewModel.appSettings.setAaGridPlaylists(it) }
                    )
                    SwitchRow(
                        title = "Auto-Radio nach Einzelsongs",
                        subtitle = "Spielt nach gesuchten Songs automatisch ähnliche Titel weiter",
                        checked = autoRadio,
                        onCheckedChange = { viewModel.appSettings.setAutoRadioEnabled(it) }
                    )
                    SwitchRow(
                        title = "Auto-Resume bei Verbindung",
                        subtitle = "Setzt letzte Wiedergabe beim Verbinden mit dem Auto fort",
                        checked = aaAutoResume,
                        onCheckedChange = { viewModel.appSettings.setAaAutoResumeOnConnect(it) }
                    )
                }
            }

            // 3. Optional Jellyfin
            item {
                SettingsSectionCard(icon = Icons.Rounded.Cloud, title = "Jellyfin (Optional)", iconTint = CyanSecondary) {
                    SwitchRow(
                        title = "Jellyfin-Integration aktivieren",
                        subtitle = "Blendet Jellyfin-Import & Suchfilter ein",
                        checked = jellyfinEnabled,
                        onCheckedChange = { viewModel.appSettings.setJellyfinEnabled(it) }
                    )

                    AnimatedVisibility(visible = jellyfinEnabled) {
                        Column(modifier = Modifier.padding(top = 10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            if (isJfConfigured) {
                                Text(
                                    "Verbunden: ${viewModel.jellyfinClient.username}@${viewModel.jellyfinClient.serverUrl}",
                                    color = EmeraldSuccess,
                                    style = MaterialTheme.typography.bodySmall
                                )
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                                    OutlinedButton(onClick = { viewModel.testJellyfin() }, modifier = Modifier.weight(1f)) {
                                        Text("Testen")
                                    }
                                    OutlinedButton(onClick = { viewModel.disconnectJellyfin() }, modifier = Modifier.weight(1f)) {
                                        Text("Trennen")
                                    }
                                }
                            } else {
                                var server by remember { mutableStateOf(viewModel.jellyfinClient.serverUrl) }
                                var user by remember { mutableStateOf(viewModel.jellyfinClient.username) }
                                var pass by remember { mutableStateOf("") }
                                var loading by remember { mutableStateOf(false) }

                                OutlinedTextField(value = server, onValueChange = { server = it }, label = { Text("Server-URL") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                                OutlinedTextField(value = user, onValueChange = { user = it }, label = { Text("Benutzername") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                                OutlinedTextField(value = pass, onValueChange = { pass = it }, label = { Text("Passwort") }, visualTransformation = PasswordVisualTransformation(), singleLine = true, modifier = Modifier.fillMaxWidth())
                                Button(
                                    onClick = {
                                        loading = true
                                        viewModel.connectJellyfin(server, user, pass) { ok ->
                                            loading = false
                                            if (ok) pass = ""
                                        }
                                    },
                                    enabled = !loading && server.isNotBlank() && user.isNotBlank(),
                                    colors = ButtonDefaults.buttonColors(containerColor = CyanSecondary, contentColor = Color.Black),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Text(if (loading) "Verbinde..." else "Verbinden")
                                }
                            }
                        }
                    }
                }
            }

            // 4. Audio Cache & Offline Storage
            item {
                val options = listOf(250L to "250 MB", 500L to "500 MB", 1024L to "1 GB", 2048L to "2 GB", 5120L to "5 GB")
                val usedMb = cacheUsageBytes / (1024L * 1024L)
                SettingsSectionCard(icon = Icons.Rounded.Storage, title = "Audio-Cache & Offline") {
                    Text(
                        "Belegt: $usedMb MB • Limit: ${options.firstOrNull { it.first == cacheSizeMb }?.second ?: "$cacheSizeMb MB"}",
                        style = MaterialTheme.typography.bodySmall,
                        color = TextSecondary
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        options.forEach { (mb, label) ->
                            FilterChip(
                                selected = cacheSizeMb == mb,
                                onClick = { viewModel.appSettings.setAudioCacheSizeMb(mb) },
                                label = { Text(label, maxLines = 1, style = MaterialTheme.typography.labelSmall) },
                                colors = FilterChipDefaults.filterChipColors(
                                    selectedContainerColor = CrimsonPrimary,
                                    selectedLabelColor = Color.White
                                )
                            )
                        }
                    }
                    Spacer(modifier = Modifier.height(8.dp))
                    OutlinedButton(onClick = { viewModel.clearAudioCache() }, modifier = Modifier.fillMaxWidth()) {
                        Icon(Icons.Rounded.DeleteSweep, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Audio-Cache leeren")
                    }
                }
            }

            // 5. Backup & Diagnostics
            item {
                SettingsSectionCard(icon = Icons.Rounded.Backup, title = "Backup & Diagnose") {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                        OutlinedButton(
                            onClick = {
                                scope.launch {
                                    val json = viewModel.exportBackupJson()
                                    val stamp = SimpleDateFormat("yyyy-MM-dd_HHmm", Locale.getDefault()).format(Date())
                                    val file = File(context.getExternalFilesDir(null), "autobeats_backup_$stamp.json")
                                    file.writeText(json)
                                    val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
                                    val intent = Intent(Intent.ACTION_SEND).apply {
                                        type = "application/json"
                                        putExtra(Intent.EXTRA_STREAM, uri)
                                        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                                    }
                                    context.startActivity(Intent.createChooser(intent, "Backup teilen"))
                                }
                            },
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(Icons.Rounded.Share, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Export")
                        }
                        OutlinedButton(
                            onClick = { restoreLauncher.launch("application/json") },
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(Icons.Rounded.Restore, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Restore")
                        }
                    }
                    Spacer(modifier = Modifier.height(6.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                        TextButton(
                            onClick = {
                                val intent = Intent(Intent.ACTION_SEND).apply {
                                    type = "text/plain"
                                    putExtra(Intent.EXTRA_SUBJECT, "AutoBeats Diagnose-Logs")
                                    putExtra(Intent.EXTRA_TEXT, viewModel.exportLogs())
                                }
                                context.startActivity(Intent.createChooser(intent, "Logs teilen"))
                            },
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(Icons.Rounded.BugReport, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(4.dp))
                            Text("Logs teilen")
                        }
                        TextButton(onClick = { viewModel.clearLogs() }, modifier = Modifier.weight(1f)) {
                            Text("Logs leeren", color = MaterialTheme.colorScheme.error)
                        }
                    }
                }
            }
        }
    }

    if (showYtLogin) {
        YouTubeLoginDialog(
            onSessionCaptured = { session ->
                showYtLogin = false
                viewModel.saveYouTubeSession(session)
            },
            onDismiss = { showYtLogin = false }
        )
    }

    if (showYtImport) {
        MultiSelectImportDialog(
            title = "YouTube-Playlists importieren",
            items = ytImportItems,
            isLoading = ytImportLoading,
            errorMessage = ytImportError,
            importStatus = ytImportStatus,
            onImportSelected = { viewModel.importSelectedYt(it) },
            onDismiss = { viewModel.dismissYtImport() }
        )
    }
}

@Composable
private fun SettingsSectionCard(
    icon: ImageVector,
    title: String,
    iconTint: Color = CrimsonPrimary,
    content: @Composable ColumnScope.() -> Unit
) {
    Card(
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(containerColor = ObsidianSurface),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(icon, contentDescription = null, tint = iconTint, modifier = Modifier.size(22.dp))
                Spacer(modifier = Modifier.width(10.dp))
                Text(title, style = MaterialTheme.typography.titleLarge)
            }
            Spacer(modifier = Modifier.height(10.dp))
            content()
        }
    }
}

@Composable
private fun SwitchRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onCheckedChange(!checked) }
            .padding(vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
            Text(title, style = MaterialTheme.typography.titleMedium)
            Text(subtitle, style = MaterialTheme.typography.bodySmall, color = TextSecondary)
        }
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            colors = SwitchDefaults.colors(checkedThumbColor = Color.White, checkedTrackColor = CrimsonPrimary)
        )
    }
}
