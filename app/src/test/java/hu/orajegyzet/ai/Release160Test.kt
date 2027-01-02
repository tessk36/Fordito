package hu.orajegyzet.ai

import hu.orajegyzet.ai.DocTerms.Found
import org.junit.Assert.*
import org.junit.Test
import java.io.File

/** Szabályozó anonimizálása (1.6.0), kitalált szabályzaton. */
class Release160Test {
    private fun lines(f: String) = listOf("src/main/assets", "app/src/main/assets").map { File(it, f) }.first { it.exists() }.readLines().filter { it.isNotBlank() }
    private val lists = NameMask.Lists(lines("names/first.txt").toSet(), lines("names/last.txt").toSet(), lines("spell/gyakori.txt").take(3000).toSet())
    private val rule = """
        4711/2026/PVH szabályzat a járművek karbantartásáról
        A PÉLDA VÁROSI HIVATAL ELNÖKÉNEK SZABÁLYZATA
        A Példa Városi Hivatal (a továbbiakban: PVH) és a Minta Szolgáltató Nonprofit Kft. (a továbbiakban: MSZK) az 56/2014. (XII. 31.) NGM rendelet alapján jár el.
        A Járműfenntartási Főosztálynak a szerviz kérését a GARA rendszerben kell rögzíteni, PDF melléklettel.
        A rendkívüli javítást a Járműfenntartási Főosztály vezetője engedélyezi. Az MSZK-nak 3 munkanapon belül kell válaszolnia. Iktatószám: 12345/2026.
        A hivatal vezetője Kovács Anna. A PVH-nál az osztály ügyeletet tart.
    """.trimIndent()

    @Test fun aRegulationGivesItsTable() {
        val f = DocTerms.find(rule); val t = f.associate { it.text to it.kind }
        assertEquals(f.toString(), NameMask.ORG, t["Példa Városi Hivatal"]); assertEquals(f.toString(), NameMask.ORG, t["Minta Szolgáltató Nonprofit Kft."])
        assertEquals(f.toString(), NameMask.ORG, t["Járműfenntartási Főosztály"]); assertEquals(NameMask.ID, t["4711/2026/PVH"]); assertEquals(NameMask.ID, t["12345/2026"])
        assertTrue(f.toString(), Found("PVH", NameMask.NAME, true) in f && Found("MSZK", NameMask.NAME, true) in f && Found("GARA", NameMask.NAME, false) in f)
        for (n in listOf("PDF", "NGM", "XII", "HIVATAL", "Hivatal", "56/2014")) assertFalse("$n: $f", n in t)
    }

    @Test fun theRegulationComesBackUnchanged() {
        val f = DocTerms.find(rule); val m = NameMask(lists, f.map { it.text }, f.associate { it.text to it.kind })
        val out = m.hide(rule)
        for (n in listOf("PVH", "MSZK", "Minta", "Járműf", "GARA", "Kovács", "4711", "12345", "Példa Városi")) assertFalse("$n: $out", n in out)
        assertTrue(out, "56/2014. (XII. 31.) NGM rendelet" in out && "3 munkanapon" in out && "rendkívüli javítást" in out)
        assertEquals(rule, m.restore(out))
    }

    @Test fun pastedKeyIsCleanedAndExplained() {
        assertEquals("AQ.Ab8_x-y", GeminiPipeline.cleanKey(" \u200BAQ.Ab8_\nx-y \u00A0")); assertEquals("", GeminiPipeline.cleanKey("  \n"))
        assertTrue("új típusú" in GeminiPipeline.keyAdvice("AQ.x", "{\"reason\": \"ACCESS_TOKEN_TYPE_UNSUPPORTED\"}")); assertTrue("régi" in GeminiPipeline.keyAdvice("AIzaX", ""))
        assertTrue("API_KEY_INVALID" in GeminiPipeline.keyAdvice("AQ.titok", "{\"reason\": \"API_KEY_INVALID\"}")); assertFalse("titok" in GeminiPipeline.keyAdvice("AQ.titok", ""))
    }

    @Test fun whatTheUserKeepsStays() {
        val m = NameMask(lists, listOf("GARA"), mapOf("GARA" to NameMask.NAME), keep = setOf("Kovács Anna"))
        assertEquals("Kovács Anna a NÉV1-ban dolgozik.", m.hide("Kovács Anna a GARA-ban dolgozik.")); assertEquals("A GARA-val", m.restore("A NÉV1-val"))
    }

    @Test fun levelsFollowTheRules() {
        fun l(file: String, text: String) = hu.orajegyzet.kb.DocCard.level(file, file, text)
        assertEquals(0, l("ngm.pdf", "56/2014. (XII. 31.) NGM rendelet a kiküldetésről")); assertEquals(0, l("t.docx", "2011. évi CXII. törvény az információs önrendelkezési jogról"))
        assertEquals(1, l("szab.pdf", "Szabályzat a járművekről. Az 56/2014. (XII. 31.) NGM rendelet alapján")); assertEquals(1, l("konyv.pdf", "Programozási tankönyv"))
        assertEquals(1, l("x.pdf", "Az elnök 12/2026. utasítása a 2011. évi CXII. törvény végrehajtásáról")); assertEquals(2, l("IBSZ_2026.pdf", "Általános rendelkezések"))
        assertEquals(2, l("a.pdf", "Informatikai Biztonsági Szabályzat")); assertEquals(1, l("jegyzet.txt", "A rendeletről beszéltünk."))
    }
}
