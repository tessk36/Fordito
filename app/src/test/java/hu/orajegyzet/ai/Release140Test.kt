package hu.orajegyzet.ai

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.sin

/** 1.4: a felvétel közbeni átírás darabolása – nem maradhat ki és nem duplázódhat hang. */
class Release140Test {
    private val bps = LiveChunker.BYTES_PER_SEC

    /** Beszédet utánzó hang: 6 mp hangos, 0,6 mp csend. */
    private fun speech(sec: Int) = ByteArray(sec * bps).also { b ->
        for (i in 0 until b.size / 2) {
            val amp = if (i / 16_000.0 % 6.6 < 6.0) 8000.0 else 50.0
            val v = (amp * sin(2 * PI * 220 * i / 16_000)).toInt()
            b[2 * i] = v.toByte(); b[2 * i + 1] = (v shr 8).toByte()
        }
    }

    private class Src(val all: ByteArray) {
        var have = 0L
        val pieces = mutableListOf<Int>()
        fun read(p: Long, n: Int) = all.copyOfRange(p.toInt(), minOf(p.toInt() + n, have.toInt()))
    }

    @Test fun liveThenRestCoversEveryByteOnce() = runBlocking {
        val s = Src(speech(100)); var n = 0
        // élő szakasz: a hang mp-enként érkezik, 70 mp-nél leállítjuk
        val mid = LiveChunker.run(LiveState(), { s.have }, s::read, { false }, { s.have >= 70L * bps },
            { s.have += bps }, { s.pieces += it.size; "darab${n++}" }, {})
        assertTrue(mid.pos > 0 && mid.pos < s.have)
        s.have = s.all.size.toLong()
        val end = LiveChunker.run(LiveState.decode(mid.encode())!!, { s.have }, s::read, { true }, { false }, {},
            { s.pieces += it.size; "darab${n++}" }, {})
        assertEquals(s.all.size.toLong(), end.pos)
        assertEquals("minden bájt pontosan egyszer", s.all.size, s.pieces.sum())
        assertEquals((0 until n).joinToString(" ") { "darab$it" }, end.text)
        assertTrue(s.pieces.all { it <= LiveChunker.MAX_SEC * bps })
    }

    @Test fun shortRecordingIsOnePiece() = runBlocking {
        val s = Src(speech(8)); s.have = s.all.size.toLong()
        val end = LiveChunker.run(LiveState(), { s.have }, s::read, { true }, { false }, {}, { s.pieces += it.size; "Szia." }, {})
        assertEquals(listOf(s.all.size), s.pieces); assertEquals("Szia.", end.text)
    }

    @Test fun stateSurvivesRestart() {
        val st = LiveState(123_456, "Első sor.\nMásodik; sor.", true)
        assertEquals(st, LiveState.decode(st.encode()))
        assertNull(LiveState.decode("sérült"))
    }
}
