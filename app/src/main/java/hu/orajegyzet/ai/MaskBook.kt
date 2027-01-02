package hu.orajegyzet.ai

import android.content.Context
import android.util.Log
import hu.orajegyzet.data.Db
import hu.orajegyzet.data.DocEntity
import hu.orajegyzet.data.Level
import hu.orajegyzet.data.SecretCipher
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/**
 * Az anonimizálás „fordítótáblája” (1.6.0). Egy közös névjegyzék van, hogy ugyanaz a név minden iratban ugyanaz legyen; az iratokhoz
 * az tartozik, mely nevek vannak bennük, és hogy a felhasználó jóváhagyta-e. Titkosítva tárolódik, a kulcs az Android kulcstárában van.
 * A kiküldött jelek számozása kérésenként új, ezért a tábla maga soha nem megy ki.
 */
object MaskBook {
    data class Entry(val text: String, val kind: String, val hide: Boolean = true, val sure: Boolean = true, val sources: Set<String> = emptySet())
    private data class State(val entries: Map<String, Entry>, val approved: Set<String>, val scanned: Set<String>)

    private var state: State? = null
    /** Nő minden változásnál, hogy a képernyők frissüljenek. */
    val version = MutableStateFlow(0)

    private fun file(ctx: Context) = File(ctx.filesDir, "maszk.tbl")

    private fun load(ctx: Context): State = state ?: run {
        val plain = runCatching { file(ctx).takeIf { it.exists() }?.readText()?.let(SecretCipher::decrypt) }.getOrNull().orEmpty()
        // ha nem olvasható, üres tábla: ekkor egy irat sincs jóváhagyva, tehát belső irat nem mehet ki
        runCatching {
            if (plain.isEmpty()) null else JSONObject(plain).let { o ->
                fun strings(a: JSONArray) = (0 until a.length()).map(a::getString).toSet()
                val e = o.getJSONArray("entries")
                State((0 until e.length()).map { e.getJSONObject(it) }.associate { x -> x.getString("t") to Entry(x.getString("t"), x.getString("k"), x.getBoolean("h"), x.getBoolean("s"), strings(x.getJSONArray("src"))) },
                    strings(o.getJSONArray("approved")), strings(o.getJSONArray("scanned")))
            }
        }.onFailure { Log.w("FuleloAI", "névjegyzék: ${it.javaClass.simpleName}") }.getOrNull() ?: State(emptyMap(), emptySet(), emptySet())
    }.also { state = it }

    private fun save(ctx: Context, s: State) {
        val o = JSONObject().put("approved", JSONArray(s.approved.toList())).put("scanned", JSONArray(s.scanned.toList()))
            .put("entries", JSONArray(s.entries.values.map { JSONObject().put("t", it.text).put("k", it.kind).put("h", it.hide).put("s", it.sure).put("src", JSONArray(it.sources.toList())) }))
        val tmp = File(ctx.filesDir, "maszk.tmp")
        tmp.writeText(SecretCipher.encrypt(o.toString()))
        check(tmp.renameTo(file(ctx))) { "A névjegyzék mentése nem sikerült." }
        state = s; version.update { it + 1 }
    }

    @Synchronized fun entries(ctx: Context, source: String? = null): List<Entry> =
        load(ctx).entries.values.filter { source == null || source in it.sources }.sortedWith(compareBy<Entry> { it.sure }.thenBy { it.kind }.thenBy { it.text.lowercase() })
    @Synchronized fun approved(ctx: Context, docId: String): Boolean = docId in load(ctx).approved
    @Synchronized fun approve(ctx: Context, docId: String) { val s = load(ctx); save(ctx, s.copy(approved = s.approved + docId, entries = s.entries.mapValues { (_, e) -> if (docId in e.sources) e.copy(sure = true) else e })) }

    @Synchronized private fun merge(ctx: Context, source: String, found: List<Entry>, scanned: Boolean) {
        val s = load(ctx); val m = LinkedHashMap(s.entries)
        for (f in found) m[f.text] = m[f.text]?.let { it.copy(sources = it.sources + source) } ?: f.copy(sources = setOf(source))
        if (m != s.entries || scanned) save(ctx, s.copy(entries = m, scanned = if (scanned) s.scanned + source else s.scanned))
    }

    @Synchronized fun setHide(ctx: Context, text: String, hide: Boolean) { val s = load(ctx); s.entries[text]?.let { save(ctx, s.copy(entries = s.entries + (text to it.copy(hide = hide, sure = true)))) } }
    @Synchronized fun addOwn(ctx: Context, text: String, source: String?) {
        val t = text.trim(); if (t.length < 2) return
        val s = load(ctx); val old = s.entries[t]
        save(ctx, s.copy(entries = s.entries + (t to Entry(t, old?.kind ?: NameMask.NAME, true, true, old?.sources.orEmpty() + (source ?: OWN)))))
    }
    @Synchronized fun clear(ctx: Context) { file(ctx).delete(); state = null; version.update { it + 1 } }

    /** A törölt iratok és jegyzetek nevei is törlődnek, ha máshol nem szerepelnek. */
    suspend fun prune(ctx: Context) {
        val alive = Db.get(ctx).kbDao().docsOnce().map { it.id }.toSet() + Db.get(ctx).noteDao().ids().map { "n$it" } + OWN
        synchronized(this) {
            val s = load(ctx)
            val e = s.entries.mapValues { (_, x) -> x.copy(sources = x.sources.intersect(alive)) }.filterValues { it.sources.isNotEmpty() }
            val next = State(e, s.approved.intersect(alive), s.scanned.intersect(alive))
            if (next != s) save(ctx, next)
        }
    }

    /** Egy irat táblájának elkészítése; egyszer fut, a felhasználó javításai megmaradnak. */
    suspend fun scan(ctx: Context, d: DocEntity) {
        if (synchronized(this) { d.id in load(ctx).scanned }) return
        val text = fullText(ctx, d)
        merge(ctx, d.id, DocTerms.find(text).map { Entry(it.text, it.kind, true, it.sure) } + people(ctx, text), true)
    }

    suspend fun fullText(ctx: Context, d: DocEntity): String =
        "${d.title}\n${d.number}\n${d.fileName.substringBeforeLast('.')}\n" + Db.get(ctx).kbDao().parts(d.id).joinToString("\n") { it.section + "\n" + it.text }

    /** A több szavas személynevek; az egyedül álló keresztneveket küldéskor ismeri fel a program. */
    private fun people(ctx: Context, text: String): List<Entry> = NameMask(GeminiGate.lists(ctx)).run { hide(text); replaced }
        .filter { (name, tok) -> tok.startsWith(NameMask.PERSON) && ' ' in name }.keys.map { Entry(it, NameMask.PERSON) }

    /** Felvétel leiratának nevei a közös névjegyzékbe. */
    fun learn(ctx: Context, noteId: Long, transcript: String) { runCatching { merge(ctx, "n$noteId", people(ctx, transcript), false) }.onFailure { Log.w("FuleloAI", "névjegyzék: ${it.javaClass.simpleName}") } }

    /** Miért nem mehet ki az irat; null, ha mehet. */
    fun blocked(ctx: Context, d: DocEntity): String? = why(d.level, approved(ctx, d.id))

    fun why(level: Int, approved: Boolean): String? = when {
        level == Level.PUBLIC -> null
        level == Level.INTERNAL && approved -> null
        level == Level.INTERNAL -> "Belső irat van benne, amelynek a névjegyzékét még nem hagytad jóvá (Dokumentumtár → adatlap), ezért a telefonon készült."
        else -> "Szigorúan belső irat van benne, ezért a telefonon készült."
    }

    private const val OWN = "sajat"
}
