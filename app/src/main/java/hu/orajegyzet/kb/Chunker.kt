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
        var page = 0; var from = 0
        fun flush() {
            if (cur.isNotBlank()) blocks(cur.toString()).forEach { b ->
                // az oldalszám a rész elején érvényes oldalé
                b.trim().takeIf { it.isNotEmpty() }?.let { out += Chunk(id, title, listOf(section, if (from > 0) "$from. oldal" else "").filter { it.isNotEmpty() }.joinToString(" · "), it) } }
            cur.clear(); from = page
        }
        for (raw in text.lines()) {
            if (raw.startsWith(TextClean.PAGE)) {
                page = raw.drop(1).trim().toIntOrNull() ?: page
                if (cur.length > MAX * 2 / 3) flush() else if (cur.isBlank()) from = page
                continue
            }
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

    /** Sorhatáron vág, hogy a táblázat sorai egyben maradjanak; a túl hosszú sort mondathatáron. */
    private fun blocks(text: String): List<String> {
        val out = mutableListOf<String>(); val buf = StringBuilder()
        for (line in text.lines().flatMap { if (it.length > MAX) OfflinePipeline.splitBlocks(it, MAX) else listOf(it) }) {
            if (buf.isNotEmpty() && buf.length + line.length > MAX) { out += buf.toString(); buf.clear() }
            buf.append(line).append('\n')
        }
        if (buf.isNotBlank()) out += buf.toString()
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
