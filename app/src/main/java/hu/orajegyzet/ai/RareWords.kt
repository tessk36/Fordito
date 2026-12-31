package hu.orajegyzet.ai

/**
 * Létező, de szokatlan szavak (1.4.6): „erőkészületekről” az „előkészületekről” helyett. A szótár az ilyet elfogadja, mert
 * összetett szónak nézi. Gyanús az a szó, amely sem a gyakori szavak, sem a megbeszélések szókincse között nincs benne
 * (toldalékkal sem), és egyetlen betű eltéréssel a megbeszélések szókincsébe tartozó szó lesz belőle.
 */
class RareWords(frequent: List<String>, private val vocabulary: Set<String>, private val valid: (String) -> Boolean) {
    private val rank = HashMap<String, Int>(frequent.size * 2).apply { frequent.forEachIndexed { i, w -> putIfAbsent(w, i) } }
    private val suffixes = HashMap<String, Int>().apply {
        for (w in rank.keys) for (k in 1..7)
            if (w.length - k >= 4 && w.dropLast(k) in rank) merge(w.takeLast(k), 1, Int::plus)
    }

    private fun usual(suffix: String, min: Int) = (suffixes[suffix] ?: 0) >= min

    /** munká-t → munka, elemzésé-… → a tővégi hosszú magánhangzó rövid alakja */
    private fun short(stem: String): String? = when (stem.lastOrNull()) {
        'á' -> stem.dropLast(1) + 'a'
        'é' -> stem.dropLast(1) + 'e'
        else -> null
    }

    private fun isFrequent(w: String): Boolean = w in rank || (1 until minOf(8, w.length - 3)).any { k ->
        val b = w.dropLast(k)
        usual(w.takeLast(k), COMMON) && (b in rank || short(b)?.let { it in rank } == true)
    }

    /** A szó töve, ha a megbeszélések szókincsébe tartozik, legfeljebb két szokásos toldalékkal. */
    private fun stem(w: String, min: Int): String? {
        if (w in vocabulary) return w
        for (k in 1 until minOf(9, w.length - 2)) {
            val end = w.takeLast(k)
            if (!usual(end, min) && (1 until k).none { usual(end.take(it), min) && usual(end.drop(it), min) }) continue
            val b = w.dropLast(k)
            if (b in vocabulary) return b
            short(b)?.let { if (it in vocabulary) return it }
        }
        return null
    }

    /** A szóhoz egy betűre hasonló, megbeszélésre illő szavak, a leggyakoribb elöl; üres, ha a szó nem gyanús. */
    fun candidates(word: String): List<String> {
        val w = word.lowercase()
        if (w.length < 5 || '-' in w || stem(w, 5) != null || isFrequent(w)) return emptyList()
        return edits(w).mapNotNull { e -> stem(e, COMMON)?.let { e to it } }.filter { valid(it.first) }
            .sortedBy { (e, s) -> minOf(rank[e] ?: Int.MAX_VALUE, rank[s] ?: Int.MAX_VALUE) }.map { it.first }.take(2)
            .map { if (word[0].isUpperCase()) it.replaceFirstChar(Char::uppercaseChar) else it }
    }

    private fun edits(w: String): Set<String> = buildSet {
        for (i in 0..w.length) {
            for (c in LETTERS) {
                add(w.substring(0, i) + c + w.substring(i))
                if (i < w.length) add(w.substring(0, i) + c + w.substring(i + 1))
            }
            if (i < w.length) add(w.removeRange(i, i + 1))
            if (i < w.length - 1) add(w.substring(0, i) + w[i + 1] + w[i] + w.substring(i + 2))
        }
        remove(w)
    }

    companion object {
        private const val COMMON = 25
        private const val LETTERS = "aábcdeéfghiíjklmnoóöőpqrstuúüűvwxyz"

        fun vocabulary(file: String): Set<String> =
            file.lines().filterNot { it.startsWith("#") }.flatMap { it.split(' ') }.filter { it.isNotBlank() }.toSet()

        fun prompt(word: String, sentence: String, candidate: String): String =
            "A beszédfelismerő ezt a mondatot írta le egy megbeszélésen: „$sentence”\n\nA(z) „$word” szó lehet félrehallás. " +
                "Melyik szó illik a mondat értelméhez?\n1. $word\n2. $candidate\nCsak a számot írd le."
    }
}
