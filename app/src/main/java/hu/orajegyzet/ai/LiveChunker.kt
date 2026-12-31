package hu.orajegyzet.ai

/** Meddig jutott az átírás: feldolgozott bájtok, az eddigi szöveg, és átfedéssel folytatódik-e (1.4). */
data class LiveState(val pos: Long = 0, val text: String = "", val overlap: Boolean = false) {
    fun encode(): String = "$pos;$overlap\n$text"

    companion object {
        fun decode(s: String): LiveState? {
            val head = s.substringBefore('\n').split(';')
            val pos = head.getOrNull(0)?.toLongOrNull() ?: return null
            return LiveState(pos, s.substringAfter('\n', ""), head.getOrNull(1) == "true")
        }
    }
}

/**
 * A növekvő nyers hang (16 kHz, 16 bit, mono) darabonkénti átírása (1.4). Ugyanez a kód fut felvétel közben és a
 * leállítás után a hátralékra, így a kettő között nem maradhat ki és nem duplázódhat hang.
 */
object LiveChunker {
    const val RATE = 16_000
    const val MAX_SEC = 27
    private const val OVERLAP_SEC = 3
    const val BYTES_PER_SEC = RATE * 2

    /**
     * @param finished lezárult-e a felvétel (több hang már nem jön)
     * @param stop megszakítás két darab között; az állapotból később folytatható
     * @param idle várakozás, amíg nincs elég új hang
     */
    suspend fun run(
        start: LiveState,
        length: () -> Long,
        read: (Long, Int) -> ByteArray,
        finished: () -> Boolean,
        stop: () -> Boolean,
        idle: suspend () -> Unit,
        transcribe: suspend (ByteArray) -> String,
        onState: suspend (LiveState) -> Unit
    ): LiveState {
        val max = MAX_SEC * BYTES_PER_SEC
        val overlapBytes = OVERLAP_SEC * BYTES_PER_SEC
        var st = start
        while (!stop()) {
            val done = finished()              // előbb ezt olvassuk, utána a hosszt: így a vége nem maradhat ki
            val avail = length() / 2 * 2 - st.pos
            if (avail <= 0 || (st.overlap && avail <= overlapBytes)) { if (done) break; idle(); continue }
            if (!done && avail < max) { idle(); continue }
            val pcm = read(st.pos, minOf(avail, max.toLong()).toInt())
            if (pcm.isEmpty()) break
            val last = done && pcm.size.toLong() == avail
            val cut = if (last) null else OfflinePipeline.findQuietCut(pcm, RATE, MAX_SEC * 0.55)
            val piece = if (cut != null) pcm.copyOf(cut) else pcm
            // fél másodpercnél rövidebb maradékból a Whisper csak kitalálna valamit
            val text = if (piece.size >= RATE) transcribe(piece).trim() else ""
            val joined = when {
                text.isBlank() || OfflinePipeline.isWhisperHallucination(text) -> st.text
                st.text.isBlank() -> text
                st.overlap -> OfflinePipeline.mergeOverlap(st.text, text)
                else -> "${st.text} $text"
            }
            st = when {
                last -> LiveState(st.pos + pcm.size, joined, false)
                cut != null -> LiveState(st.pos + cut, joined, false)
                else -> LiveState(st.pos + pcm.size - overlapBytes, joined, true)
            }
            onState(st)
        }
        return st
    }
}
