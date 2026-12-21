package app.olus.ytmusic.autolauncher.core.util

import java.text.Normalizer

object SearchQueryNormalizer {
    private val diacriticsRegex = Regex("\\p{InCombiningDiacriticalMarks}+")
    private val separatorRegex = Regex("[\\p{Punct}•·–—]+")
    private val multiSpaceRegex = Regex("\\s+")

    fun normalize(text: String?): String {
        if (text.isNullOrBlank()) return ""
        val nfd = Normalizer.normalize(text.lowercase(), Normalizer.Form.NFD)
        return nfd
            .replace(diacriticsRegex, "")
            .replace(separatorRegex, " ")
            .replace(multiSpaceRegex, " ")
            .trim()
    }

    fun tokenize(text: String?): List<String> =
        normalize(text).split(" ").filter { it.isNotBlank() }

    /** Higher is better. Prioritizes exact matches, phrase matches, and all-token matches in title+artist. */
    fun scoreMatch(query: String, title: String, artist: String, album: String? = null): Int {
        val normQuery = normalize(query)
        val tokens = tokenize(query)
        if (normQuery.isEmpty() || tokens.isEmpty()) return 0

        val normTitle = normalize(title)
        val normArtist = normalize(artist)
        val normCombined = "$normArtist $normTitle ${normalize(album)}"
        val normTitleArtist = "$normTitle $normArtist"

        var score = 0
        if (normTitle == normQuery || normCombined.trim() == normQuery || normTitleArtist.trim() == normQuery) {
            score += 120
        } else if (normTitle.contains(normQuery)) {
            score += 80
        } else if (normCombined.contains(normQuery) || normTitleArtist.contains(normQuery)) {
            score += 55
        }

        val matchedCount = tokens.count { tok -> normCombined.contains(tok) }
        score += matchedCount * 15
        if (matchedCount == tokens.size) {
            score += 40
        }

        val titleTokenMatches = tokens.count { tok -> normTitle.contains(tok) }
        score += titleTokenMatches * 8

        val artistTokenMatches = tokens.count { tok -> normArtist.contains(tok) }
        score += artistTokenMatches * 6

        return score
    }
}

object DurationFormatter {

    fun formatMs(durationMs: Long): String {
        if (durationMs <= 0L) return "0:00"
        val totalSeconds = durationMs / 1000L
        val hours = totalSeconds / 3600L
        val minutes = (totalSeconds % 3600L) / 60L
        val seconds = totalSeconds % 60L
        return if (hours > 0L) {
            String.format("%d:%02d:%02d", hours, minutes, seconds)
        } else {
            String.format("%d:%02d", minutes, seconds)
        }
    }

    fun formatTotalDurationGerman(durationMs: Long): String {
        if (durationMs <= 0L) return ""
        val totalMinutes = durationMs / 60_000L
        val hours = totalMinutes / 60L
        val minutes = totalMinutes % 60L
        return when {
            hours > 0L && minutes > 0L -> "$hours Std. $minutes Min."
            hours > 0L -> "$hours Std."
            totalMinutes > 0L -> "$totalMinutes Min."
            else -> "< 1 Min."
        }
    }

    fun parseToMs(text: String?): Long {
        if (text.isNullOrBlank()) return 0L
        val cleaned = text.trim()
        if (!cleaned.matches(Regex("^\\d+(:\\d{2})+$"))) return 0L
        val parts = cleaned.split(":").mapNotNull { it.toLongOrNull() }
        return when (parts.size) {
            2 -> (parts[0] * 60L + parts[1]) * 1000L
            3 -> (parts[0] * 3600L + parts[1] * 60L + parts[2]) * 1000L
            else -> 0L
        }
    }
}

object SearchQueryCleaner {

    private val prefixes = listOf(
        "spiele mir ", "spiele bitte ", "spiele ", "spiel ",
        "play ", "wiedergabe ", "suche nach ", "suche ",
        "search for ", "search ", "mach ", "lass "
    )

    private val suffixes = listOf(
        " auf autobeats", " on autobeats", " in autobeats", " autobeats",
        " auf auto beats", " on auto beats", " in auto beats", " auto beats",
        " auf playlist launcher", " on playlist launcher", " playlist launcher",
        " auf playlistlauncher", " on playlistlauncher", " playlistlauncher",
        " auf yt music auto launcher", " on yt music auto launcher", " yt music auto launcher",
        " auf youtube music", " on youtube music", " youtube music",
        " abspielen", " ab"
    )

    @JvmStatic
    fun cleanVoiceQuery(query: String?): String {
        if (query.isNullOrBlank()) return ""
        var cleaned = query.trim().lowercase()

        var changed = true
        while (changed) {
            changed = false
            for (prefix in prefixes) {
                if (cleaned.startsWith(prefix)) {
                    val candidate = cleaned.removePrefix(prefix).trim()
                    if (candidate.isNotEmpty()) {
                        cleaned = candidate
                        changed = true
                        break
                    }
                }
            }
        }

        changed = true
        while (changed) {
            changed = false
            for (suffix in suffixes) {
                if (cleaned.endsWith(suffix)) {
                    val candidate = cleaned.removeSuffix(suffix).trim()
                    if (candidate.isNotEmpty()) {
                        cleaned = candidate
                        changed = true
                        break
                    }
                }
            }
        }

        return cleaned.replace(Regex("\\s+"), " ").trim()
    }
}
