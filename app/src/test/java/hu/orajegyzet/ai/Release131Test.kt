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

    /** 1.3.2: valódi E2B-válasz a modellpróbából. */
    @Test fun emptyNotesDisappear() = assertEquals("**Lényeg:** A raktárról volt szó.\n**Kockázatok:**\n* Nincs tartalék a keretben.",
        SummaryTidy.tidy("**Lényeg:** A raktárról volt szó.\n**Döntések:**\nNincs döntés.\n**Kockázatok:**\n* Nincs tartalék a keretben.\n" +
            "**Nyitott kérdések:**\nNincs nyitott kérdés.\n**Következő megbeszélés:**\n* A teszteléshez elég-e lesz ez."))

    @Test fun nextMeetingDateIsKept() = assertTrue("tízkor" in
        SummaryTidy.tidy("**Döntések:**\n* Marad a terv.\n**Következő megbeszélés:** március 12-én délelőtt tízkor."))

    @Test fun undecidedIsNotFilled() {
        assertEquals("de a vásárlásról még nem döntöttünk.", SummaryTidy.fixMishearings("de a vásárlásról még nem töltöttünk."))
        assertEquals("A tartályt nem töltöttük fel.", SummaryTidy.fixMishearings("A tartályt nem töltöttük fel."))
    }

    @Test fun exampleNamesCountAsInvented() {
        val rules = SummaryStyles.withoutExample(SummaryStyles.DEFAULT)
        assertTrue("Pál Rita" in SummaryStyles.DEFAULT); assertFalse("Pál Rita" in rules); assertTrue("Szabályok" in rules)
    }
}
