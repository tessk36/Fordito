package hu.orajegyzet.ai

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlinx.coroutines.runBlocking

/** 1.4.7: a JEG-003 háromszereplős próba szó szerinti leiratából és összefoglalójából. */
class Release147Test {
    private val source = "Sziasztok, kezdjük a megbeszélést. Itt van Molnár Péter és Takács Dániel, én pedig Szalai Nóra vagyok. Péter, hogy áll a honlap? Majdnem kész. Péter, a fényképeket meg tudod rendelni január 12-éig? Megtudnám, de Győrben leszek. Dani megcsinálnád helyettem? Persze, megrendelem én a fényképeket. Január 12-éig meglesz. Köszönöm, Dani! Péter, neked akkor a szövegek maradnak. Igen, a honlap szövegeit január 20-án megírom. Jöjjön a nyomtató. Dani, mi a helyzet? Megint elromlott? Ezt ma ne döntsük el. Előbb kérjünk még egy árajánlatot. Jó, kérek egy másik ajánlatot péntekig. A harmadik téma a vevőtalálkozó. Ebben megegyeztünk a termet én foglalom le február 5-éig, és kitartja az előadást. Azt még nem tudjuk, a következő alkalommal visszatérünk rá."
    private val summary = """
        **Lényeg:** A megbeszélés a honlapról szólt.
        **Feladatok:**
        * Takács Dániel: megrendeli a fényképeket – január 12-ig
        * Szalai Nóra: foglalom le a termet – február 5-ig
        **Döntések:**
        * Az új honlap indulása január 29-én lesz.
        * Az irodai nyomtató javítására ma nem döntöttek, mert kérnek még egy árajánlatot.
        **Kockázatok:**
        * Ha a fordító késik, az angol oldal nem készül el.
        **Nyitott kérdések:**
        * Melyik alkalommal visszatérünk rá a következő alkalommal?
        * Vegyünk-e a javításról vagy az újról döntést ma?
        * Melyik helyzetben van az irodai nyomtató?
        * Melyik helyen tartják a következő vevőtalálkozót?
        * Ki tartja az előadást?
        **Következő megbeszélés:**
        * Január 14-én délelőtt 10-kor.
    """.trimIndent()

    @Test fun repliesGetTheSpeaker() {
        val p = SummaryTidy.prepare(source)
        assertTrue(p, "kérek egy másik ajánlatot péntekig – mondta Takács Dániel." in p)
        assertTrue(p, "január 20-án megírom – mondta Molnár Péter." in p)
        assertTrue(p, "megrendelem én a fényképeket – mondta Takács Dániel." in p)
        assertTrue(p, "ki tartja az előadást" in p)
        assertEquals(p, 3, Regex("mondta").findAll(p).count())
    }

    @Test fun ordinaryTextIsUntouched() {
        val s = "Jelen van Kiss Anna és Nagy Péter. Jó, a fényképek megvannak. Igen, kérek egy kávét. Kiss Anna kitartja a zászlót. Köszönöm!"
        assertEquals(s, SummaryTidy.prepare(s))
    }

    @Test fun polishRemovesNonsense() {
        val o = SummaryTidy.polish(summary, source)
        assertTrue(o, "* Szalai Nóra: foglalja le a termet – február 5-ig" in o)
        assertFalse(o, "nem döntöttek" in o); assertFalse(o, "Melyik" in o); assertFalse(o, "Vegyünk-e" in o)
        assertTrue(o, "* Ki tartja az előadást?" in o); assertTrue(o, "**Következő megbeszélés:**" in o)
        assertFalse(SummaryTidy.polish(summary.replace("* Ki tartja az előadást?", "* Melyik helyzetben van?"), source).contains("Nyitott kérdések"))
    }

    @Test fun missingCommitmentIsAdded() = runBlocking {
        val o = CrossCheck.run(summary, SummaryTidy.prepare(source), { _, _ -> null }, { true })
        assertTrue(o, "* Takács Dániel: kér egy másik ajánlatot – péntekig" in o)
        assertTrue(o, "* Molnár Péter: a honlap szövegeit megírja – január 20-án" in o)
        assertEquals(o, 1, Regex("fényképeket").findAll(o).count())
    }

    @Test fun buttonsShareTheCheckedList() {
        val o = SummaryTidy.polish(summary, source)
        val m = SummaryTidy.minutes("**Tárgy:** Honlap\n**Elhangzottak:**\n1. Szó volt a honlapról.\n**Határozatok:**\n1. rossz\n**Felelősök és határidők:**\n* rossz", o)
        assertFalse(m, "rossz" in m); assertTrue(m, "* Takács Dániel: megrendeli a fényképeket – január 12-ig" in m)
        assertTrue(m, "Szó volt a honlapról." in m); assertTrue(m, "* Ki tartja az előadást?" in m)
        val e = SummaryTidy.executive(o)
        assertTrue(e, e.startsWith("**Lényeg:** A megbeszélés a honlapról szólt.")); assertTrue(e, "* Az új honlap" in e); assertFalse(e, "Takács" in e)
    }
}
