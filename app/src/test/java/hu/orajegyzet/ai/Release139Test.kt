package hu.orajegyzet.ai

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** 1.3.9: valódi Gemma-válaszok a modellpróbából. */
class Release139Test {
    @Test fun nameAndTypoAreExtracted() {
        assertEquals("Vörös Eszter", SpellFix.extract("Vöröseszter", "Vöröseszter február végéig időpontot foglal a szervizben.",
            "Vörös Eszter február végéig időpontot foglal a szervizben."))
        assertEquals("lejár", SpellFix.extract("lejára", "Két autónak márciusban lejára a műszaki vizsgája.",
            "Két autónak márciusban lejár a műszaki vizsgája."))
        assertEquals("útmutatót", SpellFix.extract("útutatót", "Kovács Anna január 19-ig megírja a felhasználói útutatót.",
            "Kovács Anna január 19-ig megírja a felhasználói útmutatót."))
    }

    @Test fun otherPersonIsRejected() = assertNull(SpellFix.extract("Zömbik", "Zömbik Tamás holnap felhívja a festőt.",
        "Kelemen Judit holnap felhívja a festőt."))

    @Test fun rewrittenSentenceIsRejected() = assertNull(SpellFix.extract("lejára",
        "Két autónak márciusban lejára a műszaki vizsgája.", "Márciusban lejár két autó műszaki vizsgája."))

    @Test fun annotationRoundTrip() {
        val raw = "Vöröseszter február végéig foglal. Két autónak lejára a vizsgája."
        val fixes = mapOf("Vöröseszter" to "Vörös Eszter", "lejára" to "lejár")
        val shown = SpellFix.annotate(raw, fixes)
        assertEquals("Vöröseszter (Vörös Eszter?) február végéig foglal. Két autónak lejára (lejár?) a vizsgája.", shown)
        assertEquals(shown, SpellFix.annotate(shown, fixes))
        assertEquals(fixes, SpellFix.notes(shown))
        assertEquals("Vörös Eszter február végéig foglal. Két autónak lejár a vizsgája.", SpellFix.resolved(shown))
        assertEquals("Vörös Eszter február végéig foglal.", SpellWords.replaceWord("Vöröseszter (Vörös Eszter?) február végéig foglal.", "Vöröseszter", "Vörös Eszter"))
    }

    @Test fun namesComeFromTheAttendance() =
        assertEquals(listOf("Kelemen Judit", "Vörös Eszter"), SpellFix.names("Jelen van Kelemen Judit és Vörös Eszter."))

    @Test fun risksStayConditional() = assertTrue("csak lehetőség" in SummaryStyles.DEFAULT)
}
