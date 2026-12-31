package hu.orajegyzet.ai

import org.junit.Assert.assertEquals
import org.junit.Test

class Release145Test {
    @Test fun openingSentenceIsRepaired() {
        assertEquals("Kezdjük a heti megbeszélést. Jelen van", SpellWords.fixOpening("Kézni a heti megbeszélést. Jelen van"))
        assertEquals("Jó napot! Kezdjük az értekezletet.", SpellWords.fixOpening("Jó napot! Kezdük az értekezletet."))
        assertEquals("Sziasztok. Kezdjük a megbeszélést.", SpellWords.fixOpening("Sziasztok. Kézdjük a megbeszélést."))
    }

    @Test fun realWordsStay() {
        for (s in listOf("Kezdjük a heti megbeszélést.", "Készítsük elő a megbeszélést.", "Később a megbeszélést is áttesszük.",
            "Kezdem a megbeszélést.", "Készül a megbeszélés anyaga.", "Kézni a heti csomagot.", "Szeretném kézni a megbeszélést.", "Kezdődik a megbeszélés."))
            assertEquals(s, SpellWords.fixOpening(s))
    }
}
