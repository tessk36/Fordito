package hu.orajegyzet.ai

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class Release135Test {
    private fun words(s: String) = SpellWords.ranges(s).map { s.substring(it) }

    @Test fun suffixesAfterNumbersAreSkipped() =
        assertEquals(listOf("Anna", "január", "kész", "Győr-Moson", "díszek"), words("Anna január 19-ig kész, ISO 27001, Győr-Moson, 40%-os díszek."))

    @Test fun glossaryAcceptsInflectedForms() {
        val g = SpellWords.glossaryWords("Vörös Eszter, vonalkódolvasó")
        assertTrue(SpellWords.inGlossary("Eszternek", g)); assertTrue(SpellWords.inGlossary("vonalkódolvasóra", g))
        assertFalse(SpellWords.inGlossary("késélyezése", g))
    }

    @Test fun onlyWholeWordsAreReplaced() =
        assertEquals("a pince, pincében", SpellWords.replaceWord("a pinc, pincében", "pinc", "pince"))

    @Test fun rewriteMustKeepFacts() {
        val old = "* A fűtés késélyezése miatt Tóth Gábor január 20-ig vár."
        assertTrue(SpellWords.sameFacts(old, "* A fűtés késése miatt Tóth Gábor január 20-ig vár."))
        assertFalse(SpellWords.sameFacts(old, "* A fűtés késése miatt Tóth Gábor január 22-ig vár."))
        assertFalse(SpellWords.sameFacts(old, "* A fűtés késése miatt Kiss Márta január 20-ig vár."))
    }

    @Test fun sentenceShowsContext() =
        assertEquals("Vöröseszter időpontot foglal.", SpellWords.sentenceOf("Jó. Vöröseszter időpontot foglal. Vége.", "Vöröseszter"))

    @Test fun markingIsKeptApart() {
        assertEquals("**Lényeg:** " to "A program késik.", SpellWords.splitPrefix("**Lényeg:** A program késik."))
        assertEquals("* " to "Kovács Anna: megírja", SpellWords.splitPrefix("* Kovács Anna: megírja"))
        assertEquals("" to "Sima sor", SpellWords.splitPrefix("Sima sor"))
    }
}
