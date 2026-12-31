package hu.orajegyzet.ai

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.sin

/** 1.3: a 2026. december 31-i telefonos tesztek hibái. */
class Release130Test {

    @Test fun mergeDropsCutWordAtChunkEnd() {
        assertEquals("A második téma az oktatás. Kovács Anna vállalta, hogy elkészíti.",
            OfflinePipeline.mergeOverlap("A második téma az oktatás. Kovács Anna vállal.", "Kovács Anna vállalta, hogy elkészíti."))
        assertEquals("Erről ma nem döntöttünk. Gábor a jövő hétre bekér három árajánlatot.",
            OfflinePipeline.mergeOverlap("Erről ma nem döntöttünk. Gábor a jövő hétre bekér három át.", "Gábor a jövő hétre bekér három árajánlatot."))
    }

    @Test fun mergeDropsMisheardStart() =
        assertEquals("és Tóth Gábor. Az első téma a raktári nyilvántartó program.",
            OfflinePipeline.mergeOverlap("és Tóth Gábor. Az első téma a raktárgyányzása.", "A szábor az első téma a raktári nyilvántartó program."))

    @Test fun mergeKeepsUnrelatedText() =
        assertEquals("Ez és az is kész. És ez is jó lesz.", OfflinePipeline.mergeOverlap("Ez és az is kész.", "És ez is jó lesz."))

    private fun tone(sec: Double, amp: Double) = ByteArray((sec * 16_000).toInt() * 2).also { b ->
        for (i in 0 until b.size / 2) {
            val v = (amp * sin(2 * PI * 220 * i / 16_000)).toInt()
            b[2 * i] = v.toByte(); b[2 * i + 1] = (v shr 8).toByte()
        }
    }

    @Test fun cutLandsInThePause() {
        val pcm = tone(7.0, 8000.0) + tone(0.6, 100.0) + tone(2.4, 8000.0)
        val cut = OfflinePipeline.findQuietCut(pcm, 16_000, 5.0)!!
        assertEquals(0, cut % 2)
        assertTrue("vágás: ${cut / 32_000.0} mp", cut / 32_000.0 in 7.0..7.6)
    }

    @Test fun noPauseMeansNoCut() = assertNull(OfflinePipeline.findQuietCut(tone(10.0, 8000.0), 16_000, 5.0))

    @Test fun gibberishIsRejected() {
        assertTrue(GemmaCheck.looksGibberish("lembaga तुमने appreciating accการ์ป員工imal본 Turkeyüyük настрой 这个뜬の場合VIP"))
        assertFalse(GemmaCheck.answerOk("lembaga तुमने appreciating 員工 본 настрой"))
        assertFalse(GemmaCheck.answerOk(""))
        assertTrue(GemmaCheck.answerOk("A projekt határideje péntek, felelőse Kovács Anna."))
        assertFalse(GemmaCheck.looksGibberish("**Döntések:** az indulás új időpontja január 22., 8 óra."))
    }

    @Test fun realSpeechIsNotDroppedAsHallucination() {
        assertTrue(OfflinePipeline.isWhisperHallucination("Köszönöm a figyelmet."))
        assertFalse(OfflinePipeline.isWhisperHallucination(
            "A következő megbeszélés január 15-én, tíz órakor lesz, a jegyzőkönyvet Anna küldi. Köszönöm a figyelmet."))
    }

    @Test fun preciseBackendIsVisible() =
        assertEquals("GPU, pontosabb számolással", GemmaSession.describeBackend("GPU", null, GemmaMode.PRECISE))
}
