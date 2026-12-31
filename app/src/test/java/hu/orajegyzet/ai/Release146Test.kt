package hu.orajegyzet.ai

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class Release146Test {
    private val dir = listOf(File("src/main/assets/spell"), File("app/src/main/assets/spell")).first { it.exists() }
    private val rare = RareWords(File(dir, "gyakori.txt").readLines(),
        RareWords.vocabulary(File(dir, "megbeszeles.txt").readText())) { true }

    @Test fun unusualWordGetsTheMeetingWord() {
        assertEquals("előkészületekről", rare.candidates("erőkészületekről").first())
        assertTrue("műszaki" in rare.candidates("bűszaki"))
        assertTrue("Lakógyűlés" in rare.candidates("Rakógyűlés"))
    }

    @Test fun ordinaryMeetingWordsAreNotSuspicious() {
        val text = "kezdjük megbeszélést témánk raktár autók tavaszi kiállítás költözést eredetileg terveztük padló burkolása késik megállapodtunk " +
            "költözünk megrendeli teherautót jelezte szabadságon átveszi határidő elkészíti leltárt tartunk fűtés készül érzékeny árut átvinni " +
            "márciusban lejár vizsgája időpontot foglal szervizben felmerült vegyünk elektromos döntöttünk megvárjuk pályázat kiírását " +
            "legfeljebb forintos kerettel leadja jelentkezést beszámol előkészületekről standon dolgozni kerékpártárolóról árajánlatot hiánypótlást"
        assertEquals(emptyList<String>(), text.split(' ').filter { rare.candidates(it).isNotEmpty() })
    }
}
