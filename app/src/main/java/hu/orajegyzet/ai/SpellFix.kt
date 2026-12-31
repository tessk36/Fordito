package hu.orajegyzet.ai

/**
 * Gyanús szavak javaslatai a leiratban (1.3.9). Az eredeti szó megmarad, mögé zárójelben kerül a javaslat:
 * „Vöröseszter (Vörös Eszter?)”. A Gemma az egész mondatot kapja meg, de a válaszából csak ez az egy szó vehető át.
 */
object SpellFix {
    private const val L = "\\p{L}"
    private val PAIR = Regex("(?<=[$L,:] )\\p{Lu}\\p{Ll}+ \\p{Lu}\\p{Ll}+")
    private val NOTE = Regex("([$L]+(?:-[$L]+)*) \\(([$L][$L -]{0,40})\\?\\)")

    /** A leiratban elhangzott teljes nevek (pl. a jelenlévők), hogy a Gemma felismerje az egybeírt nevet. */
    fun names(text: String): List<String> = PAIR.findAll(text).map { it.value }.distinct().take(15).toList()

    fun prompt(word: String, sentence: String, names: List<String>): String =
        "A beszédfelismerő ezt a mondatot írta le, de a „$word” szó nincs benne a magyar szótárban. Lehet elírás, " +
            "fölösleges betű vagy két egybeírt szó, például egy név." +
            (if (names.isEmpty()) "" else " A megbeszélésen elhangzott nevek: ${names.joinToString(", ")}.") +
            "\nÍrd le a teljes mondatot helyesen. Csak a hibás szót javítsd, a többit hagyd változatlanul. " +
            "Csak a mondatot írd le.\n\n$sentence"

    private fun bare(s: String) = s.trim { !it.isLetterOrDigit() }

    /** A javított mondatból kiveszi, mi került a gyanús szó helyére; null, ha a modell máshoz is hozzányúlt. */
    fun extract(word: String, sentence: String, fixed: String): String? {
        val a = sentence.trim().split(Regex("\\s+")); val b = fixed.trim().split(Regex("\\s+"))
        val i = a.indexOfFirst { bare(it) == word }
        if (i < 0) return null
        val tail = a.size - i - 1
        val n = b.size - i - tail
        if (n !in 1..3) return null
        val same = { x: String, y: String -> bare(x).equals(bare(y), ignoreCase = true) }
        if ((0 until i).any { !same(a[it], b[it]) }) return null
        if ((1..tail).any { !same(a[a.size - it], b[b.size - it]) }) return null
        val got = bare(b.subList(i, i + n).joinToString(" "))
        return got.takeIf { it.isNotBlank() && it != word && similar(word, it) }
    }

    /** Csak betűre hasonló javaslat fogadható el, így egy ritka név nem cserélődik másik emberre. */
    fun similar(word: String, other: String): Boolean {
        val f = { s: String -> s.lowercase().filter { it.isLetter() } }
        return distance(f(word), f(other)) <= maxOf(2, word.length / 4)
    }

    fun distance(a: String, b: String): Int {
        var prev = IntArray(b.length + 1) { it }
        for (i in 1..a.length) {
            val cur = IntArray(b.length + 1); cur[0] = i
            for (j in 1..b.length)
                cur[j] = minOf(prev[j] + 1, cur[j - 1] + 1, prev[j - 1] + if (a[i - 1] == b[j - 1]) 0 else 1)
            prev = cur
        }
        return prev[b.length]
    }

    fun annotate(text: String, fixes: Map<String, String>): String =
        fixes.entries.fold(text) { t, (w, right) -> SpellWords.replaceWord(t, w, "$w ($right?)") }

    /** A zárójeles javaslatok a leiratban: gyanús szó → javaslat. */
    fun notes(text: String): Map<String, String> = NOTE.findAll(text).associate { it.groupValues[1] to it.groupValues[2] }

    /** A Gemmának szánt szöveg: a gyanús szó helyén már a javaslat áll. */
    fun resolved(text: String): String = NOTE.replace(text) { it.groupValues[2] }
}
