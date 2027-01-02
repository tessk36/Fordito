package hu.orajegyzet.kb

import org.junit.Assert.*
import org.junit.Test
import java.nio.ByteBuffer
import java.nio.ByteOrder

class Release153Test {
    /** A Hunspell valódi válaszai ezekre a szavakra. */
    private val terms = Terms { w -> mapOf("kulcsot" to "kulcs", "kulcs" to "kulcs", "átveheti" to "átvesz", "átvehetem" to "átvesz", "átvételére" to "átvétel", "átvételének" to "átvétel",
        "határozatot" to "határozat", "határozat" to "határozat", "határideje" to "határidő", "gondnok" to "gondnok", "jogosult" to "jogosult")[w]?.let { listOf(it) } ?: emptyList() }
    private val parts = listOf("A kulcs átvételére a gondnok jogosult.", "A határozat átvételének határideje 10 nap.", "A selejtezésről bizottság dönt.").map { Chunk("d1", "Szabályzat", "", it) }

    @Test fun questionsFromTheComparisonFindTheirAnswer() {
        val s = KbSearch(parts, terms)
        assertEquals(parts[0], s.find("Ki veheti át a kulcsot?").first())
        assertEquals(parts[1], s.find("Meddig vehetem át a határozatot?").first())
        assertTrue(s.find("Mennyi a parkolási díj Szegeden?").isEmpty())
    }

    @Test fun preselectionGivesTheSameOrder() {
        val all = parts.map { KbSearch.indexTerms(it, terms) }
        val stats = KbStats(3, all.flatMap { it.distinct() }.groupingBy { it }.eachCount(), all.map { it.size }.average())
        assertEquals(KbSearch(parts, terms).find("Ki veheti át a kulcsot?"), KbSearch(parts.take(2), terms, stats).find("Ki veheti át a kulcsot?"))
    }

    @Test fun matchInfoIsRead() {
        // 2 kifejezés, 3 oszlop, 100 sor; átlag 50, hossz 50; az első 2-szer, 10 sorban; a második itt nincs, 5 sorban van
        val v = intArrayOf(2, 3, 100, 0, 0, 50, 0, 0, 50, 0, 0, 0, 0, 0, 0, 2, 14, 10, 0, 0, 0, 0, 0, 0, 0, 6, 5)
        val b = ByteBuffer.allocate(v.size * 4).order(ByteOrder.LITTLE_ENDIAN).apply { v.forEach(::putInt) }.array()
        val m = MatchInfo(b, ByteOrder.LITTLE_ENDIAN)
        assertEquals(100, m.rows); assertEquals(10, m.docsWith(0)); assertEquals(5, m.docsWith(1)); assertEquals(Math.log(1 + 90.5 / 10.5) * 2 * 2.4 / 3.4, m.score(), 1e-9)
    }

    @Test fun pdfPagesAreCleaned() {
        val page = { n: Int, body: String -> "Vállalati szabályzat\n$body\n$n" }
        val t = TextClean.pdf(listOf(page(1, "1. § A szabályzat a közös raktár hasz-\nnálatára vonatkozik, és minden dolgozó\nköteles betartani.\n2. § Rövid."), page(2, "A leltárt január 31-ig kell elkészíteni."), page(3, "Vége van.")))
        assertTrue(t, "1. § A szabályzat a közös raktár használatára vonatkozik, és minden dolgozó köteles betartani.\n2. § Rövid." in t)
        assertFalse(t, "Vállalati szabályzat" in t)
        val c = Chunker.document("d", "X", t)
        assertEquals(listOf("1. § · 1. oldal", "2. § · 1. oldal"), c.map { it.section })
    }

    @Test fun repeatedDictationIsAskedOnce() {
        assertEquals("Kik szerepeltek a jegyzetben?", KbAnswer.withoutRepeats("Kik szerepeltek a jegyzetben? Kik szerepeltek a jegyzetben? Kik szerepeltek a jegyzetben?"))
        assertEquals("kik voltak ott", KbAnswer.withoutRepeats("kik voltak ott Kik voltak ott?"))
        for (q in listOf("Ki mit vállalt és ki mit kért?", "Mikor?", "Nem, nem ezt kérdeztem.")) assertEquals(q, KbAnswer.withoutRepeats(q))
    }

    @Test fun lockReturnsAfterAMinuteAway() {
        val e = hu.orajegyzet.ui.AppLock::expired
        assertEquals(listOf(false, false, true, true), listOf(e(0, 999_999), e(1_000, 60_999), e(1_000, 61_000), e(1_000, 999_999)))
    }

    @Test fun questionMicKnowsSilence() {
        val m = hu.orajegyzet.rec.QuestionMic
        fun tone(level: Int) = ByteArray(32_000).also { b -> for (i in 0 until 16_000) { val v = if (i % 2 == 0) level else -level; b[2 * i] = v.toByte(); b[2 * i + 1] = (v shr 8).toByte() } }
        assertEquals(listOf(false, false, true), listOf(m.hasSound(ByteArray(0)), m.hasSound(tone(100)), m.hasSound(tone(3_000))))
        assertEquals(listOf(48_000, 64_000), listOf(m.padded(ByteArray(10)).size, m.padded(ByteArray(64_000)).size))
    }

    @Test fun internalDocumentsStayOnThePhone() {
        val w = hu.orajegyzet.ai.Assistant::whyLocal; val s = hu.orajegyzet.ai.EngineRouting.Step.GEMINI
        val b = hu.orajegyzet.ai.MaskBook::why
        assertEquals(listOf(null, null, null), listOf(b(0, false), b(0, true), b(1, true))); assertTrue(b(1, false)!!.startsWith("Belső irat")); assertTrue(b(2, true)!!.startsWith("Szigorúan"))
        assertEquals("ok", w(s, "ok")); assertEquals(null, w(s, null))
        assertEquals(null, w(hu.orajegyzet.ai.EngineRouting.Step.LOCAL, "ok"))
        assertTrue(w(hu.orajegyzet.ai.EngineRouting.Step.WAIT_NETWORK, null)!!.contains("hálózat"))
    }

    @Test fun everythingIsAnOverview() {
        for (q in listOf("Mindent", "Mondj el mindent!", "Minden érdekel")) assertTrue(q, KbAnswer.isOverview(q))
        for (q in listOf("Mindent aláírt Kovács?", "Ki felel mindenért?")) assertFalse(q, KbAnswer.isOverview(q))
    }

    @Test fun wavHeaderIsCorrect() {
        val w = hu.orajegyzet.rec.QuestionMic.wav(ByteArray(100))
        assertEquals(144, w.size); assertEquals("RIFF", String(w, 0, 4)); assertEquals("data", String(w, 36, 4)); assertEquals(100, w[40].toInt())
    }

    /** Hosszú, több feltételt felsoroló kérdés, amelynek egyik szava („szerviz”) nincs is az iratban (1.5.10). */
    @Test fun aLongQuestionStillFindsTheNearestRules() {
        fun c(n: Int, t: String) = Chunk("d1", "Gépjármű szabályzat", "$n. §", t)
        val parts = listOf(c(3, "A szolgálati autó tervezett karbantartását a flottakezelő osztályvezetője hagyja jóvá, legalább öt munkanappal előre."),
            c(4, "Rendkívüli javításnak számít az azonnali beavatkozást igénylő hiba elhárítása. A soron kívüli javítást az igazgatóhelyettes engedélyezi."),
            c(6, "Gumicsere munkaidőben is végezhető, ha az autó leállítása két óránál nem hosszabb."), c(8, "A magáncélú használatért kilométerenként 120 forintot kell fizetni.")) +
            (9..40).map { c(it, "A $it. mellékletben felsorolt nyomtatványt évente egyszer kell kitölteni és irattárba helyezni.") }
        val r = KbSearch(parts).find("Munkaidőben soron kívüli szerviz jóváhagyását ki végzi. A kocsi leállításával nem jár.", 5, 5)
        assertEquals(setOf("4. §", "6. §"), r.take(2).map { it.section }.toSet())
        assertTrue(KbSearch(parts).find("Mennyi a havi telefonkeret külföldön élő rokonoknak ünnepnapokon?").isEmpty())
    }

    @Test fun tableRowsStayTogether() {
        val c = Chunker.document("d", "X", (1..60).joinToString("\n") { "Fokozat $it | ${it * 1000} Ft | ${it} év" })
        assertTrue(c.size > 1); assertTrue(c.all { k -> k.text.lines().all { it.matches(Regex("Fokozat \\d+ \\| \\d+ Ft \\| \\d+ év")) } })
    }

    @Test fun confluencePageIsReadable() {
        val h = "<html><head><title>IT : Mentési rend</title><style>x{}</style></head><body><h1>Mentési rend</h1><p>A ment&eacute;s <b>naponta</b> fut.</p><table><tr><th>Rendszer</th><th>Idő</th></tr><tr><td>Levelezés</td><td>22:00</td></tr></table><ul><li>els&#337;</li></ul></body></html>"
        assertEquals("IT : Mentési rend", TextClean.htmlTitle(h))
        assertEquals("# Mentési rend\nA mentés naponta fut.\nRendszer | Idő\nLevelezés | 22:00\n- első", TextClean.html(h))
    }
}
