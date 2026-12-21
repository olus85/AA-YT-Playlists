# AutoBeats (v3.0)

**AutoBeats** (ehemals *Playlist Launcher / AA YT Playlists*) ist ein eigenständiger, nativer **Jetpack Media3** Musik-Player und Playlist-Editor für Android & Android Auto (Coolwalk).

Die App benötigt **keine** externe YouTube-Music-App, **keinen** Benachrichtigungszugriff und **keine** Overlay-Berechtigung mehr.

## Features

- **100 % Native Wiedergabe (Jetpack Media3 `ExoPlayer` + `MediaLibraryService`)**:
  - Dual-Engine Audio-Extraktor: YouTube InnerTube `IOS` Client (primär, schnell) + `NewPipeExtractor v0.26.5` (Fallback).
  - Stabiler Offline-Audio-Cache (`SimpleCache`, keyed by stabiler `trackId` statt ablaufender Stream-URLs) + **1-Tipp Offline-Playlist-Download**.
- **Direkte YouTube Music InnerTube Engine (`WEB_REMIX`)**:
  - Live-Suchvorschläge, Song-/Album-/Playlist-Suche, vollständiges Continuation-Paging für Playlisten mit > 100 Songs sowie automatische Radio-Warteschlangen (`RDAMVM`).
  - Optionaler YouTube-Konto-Login (WebView-Cookie-Auth + `SAPISIDHASH`) zum 1-Tipp-Import eigener & privater Playlisten inkl. „Mag ich-Songs“.
- **Vollständiger Smartphone Playlist-Editor (Material 3 Dark UI)**:
  - Bottom Navigation (`Bibliothek`, `Suche`, `Einstellungen`), Mini-Player & Fullscreen `NowPlaying`-Ansicht mit dynamischen Cover-Farben und interaktiver Warteschlange.
  - Eigene Playlisten erstellen, aus YouTube-Konto / URL / Share-Sheet importieren, Songs direkt per `+` hinzufügen, per Drag & Drop sortieren, Swipe-to-Delete mit Undo, Mehrfachauswahl (Kopieren/Verschieben/Löschen), Smart-Sync & Cover-Picker (2×2-Mosaik oder Web-Suche).
- **Optimiertes Android Auto (Coolwalk) Headunit-Erlebnis**:
  - Klare Top-Level-Tabs: `Playlisten` (Grid/Liste), `Schnellstart` (1-Tap Shuffle & Offline), `Verlauf`.
  - Lokaler `AlbumArtContentProvider` für scharfe quadratische `600×600` Cover & `2×2`-Playlist-Mosaike.
  - Sprach- & Tastatursuche (`onSearch` / `onPlayFromSearch`) mit automatischer Radio-Fortsetzung.
  - Custom-Actions direkt am Headunit: **`Shuffle an/aus`** und **`♥ Merken`** (Ziel-Playlist in den Einstellungen frei wählbar).
- **Optionale Jellyfin-Integration**:
  - Standardmäßig ausgeblendet; in den Einstellungen aktivierbar (inkl. `X-Emby-Authorization` Header für Streaming & Artwork).
- **Sekundäre Songtexte**:
  - Nur auf Abruf am Smartphone über `lrclib.net` (kein Headunit-Ballast, kein Auto-Foregrounding).

## Installation für Android Auto

Damit Android Auto per ADB installierte Apps anzeigt, mit Play-Store-Installer-Attribuierung installieren:

```bash
adb install -r -i "com.android.vending" app/build/outputs/apk/debug/app-debug.apk
```

## Bauen & Testen

```bash
./gradlew testDebugUnitTest
./gradlew assembleDebug assembleRelease
```

## Lizenz

MIT
