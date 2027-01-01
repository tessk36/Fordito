package hu.orajegyzet.kb

import android.content.Context
import hu.orajegyzet.ai.SpellChecker
import hu.orajegyzet.data.Db
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.ln

/** A dokumentumtár lemezen tárolt keresőindexe (SQLite FTS4), hogy sok tankönyv és szabályzat mellett is gyors legyen. */
object KbIndex {
    const val VERSION = 1
    private val cache = ConcurrentHashMap<String, List<String>>()

    fun terms(ctx: Context): Terms {
        val app = ctx.applicationContext
        return Terms { w -> if (cache.size > 80_000) cache.clear(); cache.getOrPut(w) { SpellChecker.stems(app, w) } }
    }

    fun put(ctx: Context, docId: String, chunks: List<Chunk>) {
        val t = terms(ctx)
        val rows = chunks.map { KbSearch.indexTerms(it, t).joinToString(" ") }
        val db = Db.get(ctx).openHelper.writableDatabase
        db.beginTransaction()
        try {
            db.execSQL("DELETE FROM kb_index WHERE docId = ?", arrayOf<Any?>(docId))
            rows.forEachIndexed { i, r -> db.execSQL("INSERT INTO kb_index(docId, ord, terms) VALUES (?, ?, ?)", arrayOf<Any?>(docId, i, r)) }
            db.setTransactionSuccessful()
        } finally { db.endTransaction() }
    }

    fun drop(ctx: Context, docId: String) = Db.get(ctx).openHelper.writableDatabase.execSQL("DELETE FROM kb_index WHERE docId = ?", arrayOf<Any?>(docId))
    fun clear(ctx: Context) = Db.get(ctx).openHelper.writableDatabase.execSQL("DELETE FROM kb_index")
    fun rows(ctx: Context): Int = Db.get(ctx).openHelper.readableDatabase.query("SELECT COUNT(*) FROM kb_index").use { it.moveToFirst(); it.getInt(0) }

    class Hits(val parts: List<Pair<String, Int>>, val stats: KbStats)

    /** A legjobb [limit] rész (dokumentum, sorszám) és a teljes tár szógyakorisága. */
    fun search(ctx: Context, query: String, allowed: Set<String>, limit: Int = 60): Hits {
        val words = terms(ctx).flat(query).distinct().take(40)
        if (words.isEmpty()) return Hits(emptyList(), KbStats(0, emptyMap(), 0.0))
        val best = ArrayList<Triple<Double, String, Int>>()
        var n = 0; var avg = 0.0; val df = HashMap<String, Int>()
        Db.get(ctx).openHelper.readableDatabase.query("SELECT docId, ord, matchinfo(kb_index, 'pcnalx') FROM kb_index WHERE terms MATCH ?",
            arrayOf<Any?>(words.joinToString(" OR "))).use { c ->
            while (c.moveToNext()) {
                val m = MatchInfo(c.getBlob(2))
                if (df.isEmpty()) { n = m.rows; avg = m.average; words.forEachIndexed { i, w -> m.docsWith(i).takeIf { it > 0 }?.let { df[w] = it } } }
                val id = c.getString(0)
                if (id in allowed) best += Triple(m.score(), id, c.getInt(1))
            }
        }
        return Hits(best.sortedByDescending { it.first }.take(limit).map { it.second to it.third }, KbStats(n, df, avg))
    }
}

/** Az FTS4 „pcnalx” adatsora; a kb_index táblában a keresőszavak a harmadik oszlopban vannak. */
class MatchInfo(blob: ByteArray, order: ByteOrder = ByteOrder.nativeOrder()) {
    private val v = ByteBuffer.wrap(blob).order(order).asIntBuffer().let { b -> IntArray(b.remaining()).also(b::get) }
    private val phrases = v[0]
    private val cols = v[1]
    private val col = cols - 1
    val rows = v[2]
    val average = v[3 + col].toDouble()
    private val length = v[3 + cols + col].toDouble()
    private fun x(phrase: Int, k: Int) = v[3 + 2 * cols + 3 * (col + phrase * cols) + k]
    fun docsWith(phrase: Int) = x(phrase, 2)

    fun score(): Double = (0 until phrases).sumOf { p ->
        val f = x(p, 0)
        if (f == 0) 0.0 else ln(1 + (rows - docsWith(p) + 0.5) / (docsWith(p) + 0.5)) * f * 2.4 / (f + 1.4 * (0.25 + 0.75 * length / maxOf(1.0, average)))
    }
}
