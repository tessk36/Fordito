package hu.orajegyzet.kb

import org.junit.Assert.*
import org.junit.Test

class KbTest {
    private val law = """
        ELSŐ FEJEZET
        1. § A szabályzat a közös raktár használatára vonatkozik.
        2. § (1) A raktár kulcsát a raktáros kezeli.
        (2) A kulcsot a raktáros távollétében a gondnok veheti át, kivéve hétvégén.
        3/A. § A leltárt minden év január 31-ig kell elkészíteni.
        MÁSODIK FEJEZET
        4. § A selejtezésről háromtagú bizottság dönt.
    """.trimIndent()
    private val chunks = Chunker.document("d1", "Raktárszabályzat", law)

    @Test fun lawIsCutAtParagraphs() {
        assertEquals(listOf("ELSŐ FEJEZET · 1. §", "ELSŐ FEJEZET · 2. §", "ELSŐ FEJEZET · 3/A. §", "MÁSODIK FEJEZET · 4. §"), chunks.map { it.section })
        assertTrue(chunks[1].text.contains("kivéve hétvégén"))
    }

    @Test fun inflectedQuestionFindsTheParagraph() {
        val s = KbSearch(chunks)
        assertTrue(s.find("Mikorra kell elkészíteni a leltárt?").first().section.endsWith("3/A. §"))
        assertTrue(s.find("Ki veheti át a kulcsokat a raktáros távollétében?").first().section.endsWith("2. §"))
        assertTrue(s.find("Kik döntenek a selejtezésekről?").first().section.endsWith("4. §"))
        assertTrue(s.find("Mennyi a gépjárműadó mértéke?").isEmpty())
    }

    @Test fun answerIsCheckedAgainstTheSource() {
        val ok = KbAnswer.read("Január 31-ig kell elkészíteni [3].", chunks)
        assertTrue(ok.found); assertEquals("Január 31-ig kell elkészíteni [1].", ok.text); assertEquals(chunks[2], ok.sources.single()); assertNull(ok.warning)
        assertTrue(KbAnswer.read("Február 28-ig [3].", chunks).warning!!.contains("28"))
        assertFalse(KbAnswer.read("Nincs benne.", chunks).found)
        assertTrue(KbAnswer.read("Nincs benne.", chunks).sources.isEmpty())
        assertEquals(listOf(chunks[3]), KbAnswer.read("Nincs benne [4]", chunks).sources)
    }

    @Test fun overviewQuestionsAreRecognised() {
        for (q in listOf("mi van benne?", "Miről szól?", "Foglald össze!", "Mi ez a dokumentum?")) assertTrue(q, KbAnswer.isOverview(q))
        for (q in listOf("Mit vállalt Dani?", "Mikorra kell a leltár?", "Mi van benne a pótszabadságról és a jutalomról írva?")) assertFalse(q, KbAnswer.isOverview(q))
        val many = (1..200).map { Chunk("d", "Hosszú", "$it. §", "Szöveg ".repeat(100)) }
        assertTrue(KbAnswer.overviewPrompt("Miről szól?", many).length < 9_500)
    }

    @Test fun badPdfTextIsRecognised() {
        assertEquals(Chunker.Quality.NO_TEXT, Chunker.quality(" 1 2 3 "))
        assertEquals(Chunker.Quality.NO_SPACES, Chunker.quality("azállategészségügyibizonyítványokmegléteakötelező ".repeat(30)))
        assertEquals(Chunker.Quality.OK, Chunker.quality(law))
    }
}
