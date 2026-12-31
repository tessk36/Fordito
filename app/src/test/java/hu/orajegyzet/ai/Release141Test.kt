package hu.orajegyzet.ai

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** 1.4.1: a JEG-005 valódi, 1.3.9-es összefoglalója alapján. */
class Release141Test {
    private val real = """
        **Feladatok:**
        * Barta László: megrendeli a teherautót – január 20-áig
        * Fekete Ádám: megrendeli a teherautót – január 20-áig
        * Kelemen Judit: elkészíti a leltárt – január 15-ig
        * Barta László: leadja a jelentkezést a kiállításra – január 18-áig
        * Kelemen Judit: beszámol az előkészületekről – minden pénteken
        **Nyitott kérdések:**
        * Ki fog a standon dolgozni a tavaszi kiállításon?
        **Következő megbeszélés:** január 13-án, délután két órakor.
    """.trimIndent()

    @Test fun handedOverTaskIsFoundOnce() {
        val d = SummaryTidy.duplicateTasks(real).single()
        assertEquals("Barta László" to "Fekete Ádám", d.personA to d.personB)
        assertEquals("megrendeli a teherautót", d.task)
        val out = SummaryTidy.removeLine(real, d.lineA)
        assertFalse("Barta László: megrendeli" in out); assertTrue("Fekete Ádám: megrendeli" in out); assertTrue("Barta László: leadja" in out)
    }

    @Test fun missingQuestionIsAddedOnlyOnce() {
        val out = SummaryTidy.addQuestion(real, "Vegyünk-e egy elektromos autót?")
        assertTrue("* Vegyünk-e egy elektromos autót?" in out)
        assertEquals(out, SummaryTidy.addQuestion(out, "Vegyünk-e egy elektromos autót?"))
        assertEquals(real.replace("Ki fog a standon dolgozni a tavaszi kiállításon?", "Ki fog a standon dolgozni?"),
            SummaryTidy.addQuestion(real, "Ki fog a standon dolgozni?"))
        assertEquals(real, SummaryTidy.addQuestion(real, "Nem kérdés."))
    }

    @Test fun undecidedSentencesAreFound() {
        val s = SummaryTidy.undecided("Felmerült, hogy vegyünk-e autót. Erről ma nem döntöttünk, várunk. Az árut nem tudjuk átvinni. Azt még nem tudjuk, ki fog dolgozni.")
        assertEquals(listOf("Erről ma nem döntöttünk, várunk.", "Azt még nem tudjuk, ki fog dolgozni."), s.map { it.first })
        assertTrue("vegyünk-e autót" in s[0].second)
    }
}
