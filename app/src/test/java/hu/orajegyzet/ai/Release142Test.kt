package hu.orajegyzet.ai

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** 1.4.2: az STA-002 jegyzet valódi hibája – az átadott feladat a régi felelősnél maradt. */
class Release142Test {
    private val source = "Barta László megrendeli a teherautót január 20-áig. László közben jelezte, hogy a jövő héten szabadságú van, " +
        "ezért ezt átveszi tőle Fekete Ádám. A határidő marad. Kelemen Judit január 15-ig elkészíti a leltárt."
    private val summary = """
        **Feladatok:**
        * Barta László: megrendeli a teherautót – január 20-áig
        * Kelemen Judit: elkészíti a leltárt – január 15-ig
        * Barta László: leadja a jelentkezést a kiállításra – január 18-áig
    """.trimIndent()
    private val names = listOf("Barta László", "Fekete Ádám", "Kelemen Judit", "Szűcs Dóra")

    @Test fun handoverMovesTheTask() {
        val (sentence, context) = SummaryTidy.handovers(source).single()
        assertTrue("átveszi" in sentence)
        val owner = SummaryTidy.newOwner("szabadságú időszak | László | Fekete Ádám", names)!!
        val t = SummaryTidy.tasks(summary).first { it.person != owner && SummaryTidy.mentions(context, it.task) }
        assertEquals("megrendeli a teherautót", t.task)
        val out = SummaryTidy.reassign(summary, t, owner)
        assertTrue("* Fekete Ádám: megrendeli a teherautót – január 20-áig" in out)
        assertFalse("Barta László: megrendeli" in out); assertTrue("Barta László: leadja" in out)
        assertFalse(SummaryTidy.mentions(context, "leadja a jelentkezést a kiállításra"))
    }

    @Test fun ownerIsResolvedFromFirstName() {
        assertEquals("Szűcs Dóra", SummaryTidy.newOwner("feladat | én | Dóra", names))
        assertNull(SummaryTidy.newOwner("nincs", names)); assertNull(SummaryTidy.newOwner("a | b | Ismeretlen", names))
    }

    @Test fun existingLineIsNotDoubled() {
        val both = "$summary\n* Fekete Ádám: megrendeli a teherautót – január 20-áig"
        val out = SummaryTidy.reassign(both, SummaryTidy.tasks(both).first(), "Fekete Ádám")
        assertEquals(1, Regex("teherautót").findAll(out).count())
    }
}
