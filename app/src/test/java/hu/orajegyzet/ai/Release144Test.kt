package hu.orajegyzet.ai

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** 1.4.4: az STA-002 jegyzet szó szerinti leirata és összefoglalója, a teljes ellenőrző lánccal. */
class Release144Test {
    private val source = "Kézni a heti megbeszélést. Jelen van Kelemen Judit, Barta László, Fekete Ádám és Örös Eszter. Három témák van, az új raktár, a céges autók és a tavaszi kiállítás. Kezdjük a raktárral. A költözést eredetileg február 9-ére terveztük, de a padló burkolása késik. Megállapodtunk, hogy február 23-án költözünk. Barta László megrendeli a teherautót január 20-áig. László közben jelezte, hogy a jövő héten szabadságú van, ezért ezt átveszi tőle Fekete Ádám. A határidő marad. Kelemen Judit január 15-ig elkészíti a leltárt. Erről ma nem döntöttünk. Barta László a szabadsága után január 18-áig leadja a jelentkezést."
    private val summary = """
        **Feladatok:**
        * Barta László: megrendeli a teherautót – január 20-áig
        * Kelemen Judit: elkészíti a leltárt – január 15-ig
        * Vörös Eszter: foglal időpontot a szervizben – február végén
        * Barta László: leadja a jelentkezést a kiállításra – január 18-áig
        **Döntések:**
        * Az új raktár költözése február 23-án történik, mert a padló burkolása késik.
    """.trimIndent()

    private fun check(s: String) {
        assertTrue(s, "* Fekete Ádám: megrendeli a teherautót (Barta László helyett) – január 20-áig" in s)
        assertFalse(s, "Barta László: megrendeli" in s)
        assertTrue(s, "Barta László: leadja" in s); assertTrue(s, "Kelemen Judit: elkészíti" in s)
    }

    @Test fun statedHandoverNeedsNoModel() = runBlocking {
        check(CrossCheck.run(summary, source, { _, _ -> null }, { true }))
    }

    @Test fun modelAnswersGiveTheSame() = runBlocking {
        check(CrossCheck.run(summary, source, { p, _ ->
            when { "Átvette-e" in p -> "teherautó megrendelése | Barta László | Fekete Ádám"; "kinek a feladata" in p -> "2"; else -> "Vegyünk-e autót?" }
        }, { true }))
    }

    @Test fun actionTableHasOneTruckRow() = runBlocking {
        val t = SummaryTidy.actionTable(CrossCheck.run(summary, source, { _, _ -> null }, { true }))
        assertTrue(t, "| 1 | megrendeli a teherautót (Barta László helyett) | Fekete Ádám | január 20-áig |" in t)
        assertEquals(t, 1, Regex("teherautó").findAll(t).count())
        assertEquals(t, 6, t.lines().size)
        assertEquals("A szövegben nem hangzott el teendő.", SummaryTidy.actionTable("**Lényeg:** semmi."))
    }

    @Test fun deadlineSurvivesWhenNewOwnerLineHasNone() = runBlocking {
        val s = summary.replace("* Kelemen", "* Fekete Ádám: átveszi a teherautó megrendelését\n* Kelemen")
        val out = CrossCheck.run(s, source, { _, _ -> null }, { true })
        check(out); assertEquals(out, 1, Regex("teherautó").findAll(out).count())
    }

    @Test fun indirectHandoverIsConfirmedByModel() = runBlocking {
        val src = "Jelen van Lengyel István és Szűcs Dóra. A polcokat Lengyel István rendeli meg. Dóra jobban ismeri a gyártót. Jó, akkor átveszem, mondta Dóra."
        val out = CrossCheck.run("**Feladatok:**\n* Lengyel István: megrendeli a polcokat", src, { p, _ ->
            if ("Átvette-e" in p) "feladat | én | Dóra" else "2"
        }, { true })
        assertEquals("**Feladatok:**\n* Szűcs Dóra: megrendeli a polcokat (Lengyel István helyett)", out)
    }

    @Test fun pickingUpAParcelIsNotAHandover() = runBlocking {
        val src = "Jelen van Kiss Anna és Nagy Péter. Nagy Péter megírja a jelentést a csomagról. Kiss Anna holnap átveszi a csomagot a postán."
        val s = "**Feladatok:**\n* Nagy Péter: megírja a jelentést"
        assertEquals(s, CrossCheck.run(s, src, { _, _ -> "nincs" }, { true }))
    }
}
