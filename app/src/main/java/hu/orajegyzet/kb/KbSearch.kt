package hu.orajegyzet.kb

import java.text.Normalizer
import kotlin.math.ln

/** Egy idézhető szövegrész a helyével (pl. „12. §”, „Összefoglaló”). */
data class Chunk(val docId: String, val title: String, val section: String, val text: String,
                 /** Csak kereséshez: szám, fájlnév, téma (nem jelenik meg). */ val keys: String = "")

/** A teljes dokumentumtár szógyakorisága, ha a keresendő részek csak egy előválogatott halmazt adnak. */
class KbStats(val count: Int, val df: Map<String, Int>, val averageLength: Double)

/** Kulcsszavas (BM25) rangsorolás; a dokumentumoknál az előválogatást a lemezen lévő index végzi (KbIndex). */
class KbSearch(private val chunks: List<Chunk>, private val terms: Terms = Terms.PLAIN, private val base: KbStats? = null) {
    private class Entry(val tf: Map<String, Int>, val len: Int)

    private val indexed = chunks.map { c -> indexTerms(c, terms).let { t -> Entry(t.groupingBy { it }.eachCount(), t.size) } }
    /** Ha van külső statisztika, a dokumentumok már abban vannak, itt csak a jegyzetek számítanak. */
    private val local = chunks.indices.filter { base == null || chunks[it].docId.startsWith("n") }
    private val df = HashMap<String, Int>().apply {
        base?.df?.let(::putAll)
        local.forEach { i -> indexed[i].tf.keys.forEach { merge(it, 1, Int::plus) } }
    }
    private val count = local.size + (base?.count ?: 0)
    private val avg = (if (base != null && base.averageLength > 0) base.averageLength else indexed.map { it.len }.average()).takeIf { it > 0 } ?: 1.0

    private fun idf(t: String): Double = (df[t] ?: 0).let { ln(1 + (count - it + 0.5) / (it + 0.5)) }.coerceAtLeast(0.0)

    /**
     * A legjobb részek. Elöl azok állnak, amelyekben a kérdés lényeges szavainak legalább harmada szerepel. Hosszú, több feltételt
     * felsoroló kérdésnél ilyen gyakran nincs; akkor a két közös szót tartalmazó részek jönnek (1.5.10), és a modell dönti el, illenek-e.
     */
    fun find(query: String, limit: Int = 5, perDoc: Int = 4): List<Chunk> {
        val q = terms.groups(query).distinct()
        if (q.isEmpty()) return emptyList()
        // az anyagban sehol elő nem forduló szó ne húzza le a többit
        val absent = ln(1 + (count + 0.5) / 0.5) / 2
        val weight = q.associateWith { g -> g.filter { it in df }.maxOfOrNull { idf(it) } ?: absent }
        val total = weight.values.sum()
        val used = HashMap<String, Int>()
        val hitsOf = indexed.map { e -> q.filter { g -> g.any { it in e.tf } } }
        val covered = indexed.indices.filter { i -> hitsOf[i].isNotEmpty() && hitsOf[i].sumOf { weight.getValue(it) } >= total * MIN_COVER }
        val chosen = covered + if (q.size < LONG || covered.size >= limit) emptyList() else indexed.indices.filter { it !in covered && hitsOf[it].size >= 2 }
        val first = covered.toSet()
        return chosen.map { i ->
            val e = indexed[i]; val hits = hitsOf[i]
            i to hits.flatten().distinct().filter { it in e.tf }.sumOf { t -> val f = e.tf.getValue(t); idf(t) * f * 2.4 / (f + 1.4 * (0.25 + 0.75 * e.len / avg)) }
        }.sortedWith(compareByDescending<Pair<Int, Double>> { it.first in first }.thenByDescending { it.second }).map { chunks[it.first] }
            .filter { c -> (used[c.docId] ?: 0) < perDoc && used.merge(c.docId, 1, Int::plus) != null }.take(limit)
    }

    companion object {
        private const val MIN_COVER = 0.34
        private const val LONG = 4
        /** A cím kétszeres, a szakaszcím egyszeres súllyal is beleszámít. */
        fun indexTerms(c: Chunk, terms: Terms): List<String> =
            terms.flat(c.title).let { it + it } + terms.flat(c.section) + terms.flat(c.keys) + terms.flat(c.text)

        internal val STOP = ("a az es egy is hogy nem de meg mar csak mint van volt lesz ez azt ezt ami aki amely amelyek ha vagy illetve valamint " +
            "mert igen el fel le ki be at ra kell lehet vannak sem pedig tehat akkor ott itt most mi mit mik mely milyen hol hogyan mikor miert kik " +
            "mennyi hany kinek szerint szol arrol errol mirol mondd kerlek nevezik hivjak melyik").split(' ').toSet()

        fun fold(s: String): String = Normalizer.normalize(s.lowercase(), Normalizer.Form.NFD).replace(Regex("\\p{M}+"), "")

        fun tokens(s: String): List<String> = fold(s).split(Regex("[^a-z0-9]+"))
            .filter { (it.length > 1 || it.firstOrNull()?.isDigit() == true) && it !in STOP }
            .map { if (it.any(Char::isDigit) || it.length <= 6) it else it.take(6) }
    }
}
