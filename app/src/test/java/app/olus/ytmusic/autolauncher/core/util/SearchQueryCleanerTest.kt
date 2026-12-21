package app.olus.ytmusic.autolauncher.core.util

import org.junit.Assert.assertEquals
import org.junit.Test

class SearchQueryCleanerTest {

    @Test
    fun cleanVoiceQuery_removesGermanAndEnglishTriggers() {
        assertEquals("nur die nacht", SearchQueryCleaner.cleanVoiceQuery("spiele nur die nacht auf autobeats"))
        assertEquals("levels", SearchQueryCleaner.cleanVoiceQuery("play levels on autobeats"))
        assertEquals("levels", SearchQueryCleaner.cleanVoiceQuery("play levels on playlist launcher"))
        assertEquals("standard", SearchQueryCleaner.cleanVoiceQuery("suche nach standard auf youtube music"))
        assertEquals("nur die nacht", SearchQueryCleaner.cleanVoiceQuery("spiele bitte nur die nacht abspielen"))
        assertEquals("some track", SearchQueryCleaner.cleanVoiceQuery("some track"))
        assertEquals("play", SearchQueryCleaner.cleanVoiceQuery("play"))
        assertEquals("", SearchQueryCleaner.cleanVoiceQuery(null))
        assertEquals("", SearchQueryCleaner.cleanVoiceQuery("   "))
    }

    @Test
    fun searchQueryNormalizer_ignoresPunctuationAndDiacritics() {
        assertEquals(
            listOf("kool", "savas", "die", "eins"),
            SearchQueryNormalizer.tokenize("Kool Savas - Die Eins")
        )
        assertEquals(
            listOf("schon", "pt", "2"),
            SearchQueryNormalizer.tokenize("Schön PT.2")
        )
        val exactScore = SearchQueryNormalizer.scoreMatch(
            "kool savas - die eins",
            "Kool Savas - Die eins",
            "Undertakerthesecond"
        )
        val partialScore = SearchQueryNormalizer.scoreMatch(
            "kool savas - die eins",
            "Ich bin die Eins",
            "Kool Savas"
        )
        assert(exactScore > partialScore)
    }
}
