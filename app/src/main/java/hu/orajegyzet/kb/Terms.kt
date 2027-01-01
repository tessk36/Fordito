package hu.orajegyzet.kb

/**
 * Keresőszavak magyar szövegből (1.5.3). Minden szó egy csoport: szótári tő és tartalékként a 6 betűs szókezdet. Mérés két
 * tankönyvön, 20 kérdéssel: a helyes rész 19-szer volt az első öt között (csak szókezdettel 18-szor).
 * Az igekötő-kezelés és a „meddig” → határidő a Tudástár keresőjéből való.
 */
class Terms(private val stem: (String) -> List<String>) {
    fun groups(text: String): List<List<String>> {
        val words = WORD.findAll(text.lowercase()).map { it.value }.toList()
        val out = ArrayList<List<String>>(words.size)
        for ((i, w) in words.withIndex()) {
            val f = KbSearch.fold(w)
            if (w in PREVERB) {
                // „vehetem át”, „át kell venni” → átvesz
                val next = listOfNotNull(words.getOrNull(i + 1), words.getOrNull(i + 2)).firstOrNull { !stop(it) }
                for (x in listOfNotNull(next, words.getOrNull(i - 1)).distinct()) {
                    if (x.length < 3 || stop(x) || x in PREVERB || x.any(Char::isDigit) || x.startsWith(w)) continue
                    stem(w + x).take(2).map(::norm).filter { it.isNotEmpty() }.takeIf { it.isNotEmpty() }?.let { out += it.distinct() }
                }
            }
            if (stop(w) || (f.length < 2 && !f.any(Char::isDigit))) continue
            ASKS[f]?.let { out += listOf(it); continue }
            val s = if (w.any(Char::isDigit)) emptyList() else stem(w).take(2).map(::norm).filter { it.isNotEmpty() }
            out += (s + (PREFIX + start(f))).distinct()
        }
        return out
    }

    fun flat(text: String): List<String> = groups(text).flatten()

    private fun norm(s: String): String = KbSearch.fold(s).filter { it in 'a'..'z' || it in '0'..'9' }.let { NOUN.matchEntire(it)?.let { m -> m.groupValues[1] + "vesz" } ?: it }

    companion object {
        private val WORD = Regex("[\\p{L}\\p{N}]+")
        private const val PREFIX = "q0"
        private val PREVERB = setOf("át", "meg", "ki", "be", "le", "fel", "el", "vissza", "össze", "szét", "rá", "bele", "hozzá", "igénybe")
        private val NOUN = Regex("(at|meg|fel|be|ki|le|el|vissza|igenybe)vetel")
        private val ASKS = mapOf("meddig" to "hatarido", "mikorra" to "hatarido", "mikorig" to "hatarido")
        private fun stop(w: String) = KbSearch.fold(w) in KbSearch.STOP
        private fun start(f: String) = if (f.length <= 6 || f.any(Char::isDigit)) f else f.take(6)
        /** Szótár nélkül (teszt, hiba): csak a szókezdet. */
        val PLAIN = Terms { emptyList() }
    }
}
