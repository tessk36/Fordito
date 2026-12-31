package hu.orajegyzet.kb

import hu.orajegyzet.ai.OfflinePipeline

/** Dokumentum és jegyzet darabolása: jogszabály §-onként, más szöveg címsoronként, legfeljebb ~1000 karakterig. */
object Chunker {
    private const val MAX = 1000
    private val PARAGRAPH = Regex("^\\s*(?:\\[?\\d+\\]?\\s+)?(\\d+(?:/[A-Z]+)?\\.\\s*§)")
    private val HEADING = Regex("^(#{1,4}\\s+.+|\\d+(?:\\.\\d+)*\\.?\\s+\\p{Lu}[^.!?;]{2,90}|[IVXLC]+\\.\\s+\\p{Lu}.{2,90}|[\\p{Lu}\\d][\\p{Lu}\\d ,–-]{5,90})$")

    fun document(id: String, title: String, text: String): List<Chunk> {
        val out = mutableListOf<Chunk>()
        var head = ""; var section = ""
        val cur = StringBuilder()
        fun flush() {
            if (cur.isNotBlank()) OfflinePipeline.splitBlocks(cur.toString(), MAX).forEach { out += Chunk(id, title, section, it) }
            cur.clear()
        }
        for (raw in text.lines()) {
            val line = raw.trim()
            if (line.isEmpty()) continue
            val par = PARAGRAPH.find(line)?.groupValues?.get(1)
            when {
                par != null -> { flush(); section = listOf(head, par.replace(Regex("\\s+"), " ")).filter { it.isNotEmpty() }.joinToString(" · ") }
                HEADING.matches(line) -> { flush(); head = line.trimStart('#', ' ').take(90); section = head; continue }
            }
            cur.append(line).append('\n')
        }
        flush()
        return out
    }

    fun note(id: String, title: String, summary: String, transcript: String): List<Chunk> =
        OfflinePipeline.splitBlocks(summary.replace("**", ""), MAX).map { Chunk(id, title, "Összefoglaló", it) } +
            OfflinePipeline.splitBlocks(transcript, 700).map { Chunk(id, title, "Leirat", it) }

    enum class Quality { OK, NO_TEXT, NO_SPACES }

    /** A PDF-ekből néha szóközök nélkül jön ki a szöveg, a szkenneltből pedig semmi. */
    fun quality(text: String): Quality {
        val words = text.split(Regex("\\s+")).filter { w -> w.count(Char::isLetter) >= 2 }
        return when {
            words.size < 20 -> Quality.NO_TEXT
            words.count { it.length > 24 } > words.size * 0.08 -> Quality.NO_SPACES
            else -> Quality.OK
        }
    }
}
