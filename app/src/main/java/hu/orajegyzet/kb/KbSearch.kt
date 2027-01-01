package hu.orajegyzet.kb

import java.text.Normalizer
import kotlin.math.ln

/** Egy idézhető szövegrész a helyével (pl. „12. §”, „Összefoglaló”). */
data class Chunk(val docId: String, val title: String, val section: String, val text: String,
                 /** Csak kereséshez: szám, fájlnév, téma (nem jelenik meg). */ val keys: String = "")

/** Kulcsszavas (BM25) kereső magyar szövegre: ékezet nélkül, töltelékszavak nélkül, 6 betűs szótővel (1.5). */
class KbSearch(private val chunks: List<Chunk>) {
    private class Entry(val tf: Map<String, Int>, val len: Int)

    private val indexed = chunks.map { c ->
        // a cím kétszeres, a szakaszcím egyszeres súllyal is beleszámít
        val t = tokens(c.title).let { it + it } + tokens(c.section) + tokens(c.keys) + tokens(c.text)
        Entry(t.groupingBy { it }.eachCount(), t.size)
    }
    private val df = HashMap<String, Int>().apply { indexed.forEach { e -> e.tf.keys.forEach { merge(it, 1, Int::plus) } } }
    private val avg = indexed.map { it.len }.average().takeIf { it > 0 } ?: 1.0

    private fun idf(t: String): Double = (df[t] ?: 0).let { ln(1 + (chunks.size - it + 0.5) / (it + 0.5)) }

    /** A legjobb részek; üres, ha a kérdés lényeges szavainak kevesebb mint harmada fordul elő. */
    fun find(query: String, limit: Int = 5, perDoc: Int = 4): List<Chunk> {
        val q = tokens(query).distinct()
        if (q.isEmpty()) return emptyList()
        val total = q.sumOf { idf(it) }
        val used = HashMap<String, Int>()
        return indexed.indices.mapNotNull { i ->
            val e = indexed[i]
            val hits = q.filter { it in e.tf }
            if (hits.isEmpty() || hits.sumOf { idf(it) } < total * MIN_COVER) return@mapNotNull null
            i to hits.sumOf { t -> val f = e.tf.getValue(t); idf(t) * f * 2.4 / (f + 1.4 * (0.25 + 0.75 * e.len / avg)) }
        }.sortedByDescending { it.second }.map { chunks[it.first] }
            .filter { c -> (used[c.docId] ?: 0) < perDoc && used.merge(c.docId, 1, Int::plus) != null }.take(limit)
    }

    companion object {
        private const val MIN_COVER = 0.34
        private val STOP = ("a az es egy is hogy nem de meg mar csak mint van volt lesz ez azt ezt ami aki amely amelyek ha vagy illetve valamint " +
            "mert igen el fel le ki be at kell lehet vannak sem pedig tehat akkor ott itt most mi mit mik mely milyen hol hogyan mikor miert kik " +
            "mennyi hany kinek szerint szol arrol errol mirol mondd kerlek").split(' ').toSet()

        fun fold(s: String): String = Normalizer.normalize(s.lowercase(), Normalizer.Form.NFD).replace(Regex("\\p{M}+"), "")

        fun tokens(s: String): List<String> = fold(s).split(Regex("[^a-z0-9]+"))
            .filter { (it.length > 1 || it.firstOrNull()?.isDigit() == true) && it !in STOP }
            .map { if (it.any(Char::isDigit) || it.length <= 6) it else it.take(6) }
    }
}
