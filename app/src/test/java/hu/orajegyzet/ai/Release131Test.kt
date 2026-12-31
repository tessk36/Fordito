package hu.orajegyzet.ai

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** 1.3.1: a JEG-004 jegyzet valódi Gemma-válasza alapján. */
class Release131Test {
    private val real = """
        **Lényeg:** A heti megbeszélésen három dolgot beszéltük meg.
        **Döntések:**
        * Raktári program indulása január 22-ére csúszik, mert a győri hálózat még nem készült el.
        * Kovács Anna január 19-ig megírja a felhasználói útmutatót.
        * Tóth Gábor jövő hétre bekér három árajánlatot két vonalkódolvasóra.
        **Feladatok:**
        * Kovács Anna: megírja a felhasználói útmutatót – január 19-ig.
        * Szabó Péter: jelentést küld a hálózat állapotáról minden nap délután négykor.
        **Kockázatok:**
        * nincs
    """.trimIndent()

    @Test fun tasksMoveOutOfDecisions() = assertEquals("""
        **Lényeg:** A heti megbeszélésen három dolgot beszéltük meg.
        **Döntések:**
        * Raktári program indulása január 22-ére csúszik, mert a győri hálózat még nem készült el.
        **Feladatok:**
        * Kovács Anna: megírja a felhasználói útmutatót – január 19-ig.
        * Szabó Péter: jelentést küld a hálózat állapotáról minden nap délután négykor.
        * Tóth Gábor: jövő hétre bekér három árajánlatot két vonalkódolvasóra.
    """.trimIndent(), SummaryTidy.tidy(real))

    @Test fun missingTaskSectionIsCreated() = assertEquals("**Feladatok:**\n* Kovács Anna: megírja az útmutatót.",
        SummaryTidy.tidy("**Döntések:**\n* Kovács Anna megírja az útmutatót."))

    @Test fun otherTextIsUntouched() = assertEquals("Sima szöveg.\n\nMásodik.", SummaryTidy.tidy("Sima szöveg.\n\nMásodik."))

    @Test fun whisperPromptHasNoLabelsToLeak() {
        val p = WhisperPrompt.build("Kovács Anna", "IT audit")
        assertFalse("Téma:" in p); assertTrue("Kovács Anna" in p)
    }

    @Test fun newGpuModeIsVisible() =
        assertEquals("GPU, új eljárással", GemmaSession.describeBackend("GPU", null, GemmaMode.NEW_GPU))
}
