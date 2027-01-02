package hu.orajegyzet.kb

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.util.Log
import hu.orajegyzet.ai.Assistant
import hu.orajegyzet.ai.MaskBook
import hu.orajegyzet.data.*
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.json.JSONObject
import java.io.File
import java.security.MessageDigest
import java.time.LocalDate

/** Dokumentumtár (1.5.2): betöltés a háttérben, adatlap-javaslat, változatok, a keresőnek átadott szövegrészek. */
object Library {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val lock = Mutex()
    private const val AUTO_CARDS = 12
    /** A futó lépés; null, ha nincs munka. */
    val step = MutableStateFlow<String?>(null)
    val messages = MutableStateFlow<List<String>>(emptyList())

    private fun say(m: String) = messages.update { (it + m).takeLast(6) }

    @Volatile private var stop = false
    fun cancel() { stop = true; step.value = "Leállítás…" }

    private class Item(val uri: Uri, val name: String, val topic: String)

    fun import(ctx: Context, uris: List<Uri>) = start(ctx) { uris.map { u ->
        // az eredeti így később is megnyitható
        runCatching { it.contentResolver.takePersistableUriPermission(u, Intent.FLAG_GRANT_READ_URI_PERMISSION) }
        Item(u, DocReader.name(it, u), "")
    } }

    fun importFolder(ctx: Context, tree: Uri) = start(ctx) {
        runCatching { it.contentResolver.takePersistableUriPermission(tree, Intent.FLAG_GRANT_READ_URI_PERMISSION) }
        DocReader.folder(it, tree).map { (u, n, t) -> Item(u, n, t) }.also { l -> if (l.isEmpty()) say("ℹ️ A mappában nincs olvasható dokumentum.") }
    }

    private fun start(ctx: Context, list: (Context) -> List<Item>) {
        val app = ctx.applicationContext
        messages.value = emptyList()
        scope.launch {
            lock.withLock {
                stop = false
                step.value = "Fájlok összegyűjtése…"
                val items = runCatching { list(app) }.getOrElse { say("❌ ${it.message}"); emptyList() }
                val fresh = mutableListOf<String>(); val done = Counter()
                for ((i, x) in items.withIndex()) {
                    if (stop) break
                    step.value = "Beolvasás: ${i + 1}/${items.size} – ${x.name}"
                    runCatching {
                        DocReader.read(app, x.uri, x.name) { s -> kotlinx.coroutines.runBlocking { add(app, s, if (x.name.endsWith(".zip", true)) "" else x.uri.toString(), x.topic, done)?.let { fresh += it } } }
                    }.onFailure { done.failed++; say("❌ ${x.name}: ${it.message}") }
                }
                if (items.size > 1 || fresh.size > 1) say("✅ ${fresh.size} új dokumentum, ${done.same} már megvolt, ${done.failed} nem olvasható.")
                if (fresh.size <= AUTO_CARDS) fillAll(app, fresh)
                else if (fresh.isNotEmpty()) say("ℹ️ Sok a fájl, ezért az adatlapok javaslatát külön gombbal indíthatod. Keresni már most is lehet bennük.")
                step.value = null
            }
        }
    }

    private class Counter { var same = 0; var failed = 0 }

    private suspend fun fillAll(ctx: Context, ids: List<String>) {
        for ((i, id) in ids.withIndex()) { if (stop) break; fill(ctx, id, "Adatlap: ${i + 1}/${ids.size}") }
    }

    /** Az adatlap javaslata kérésre, egy vagy több dokumentumra. */
    fun suggest(ctx: Context, ids: List<String>) {
        scope.launch { lock.withLock { stop = false; fillAll(ctx.applicationContext, ids); step.value = null } }
    }

    private suspend fun add(ctx: Context, src: DocReader.Source, uri: String, topic: String, done: Counter): String? {
        val dao = Db.get(ctx).kbDao()
        val name = src.name; val text = src.text
        val q = Chunker.quality(text)
        if (q == Chunker.Quality.NO_TEXT) { done.failed++; say("❌ $name: nincs benne kinyerhető szöveg (talán szkennelt)."); return null }
        val sha = MessageDigest.getInstance("SHA-256").digest(text.toByteArray()).joinToString("") { "%02x".format(it) }
        val all = dao.docsOnce()
        all.firstOrNull { it.sha == sha }?.let {
            done.same++
            say("ℹ️ $name már megvan: „${it.title}”."); return null }
        val card = DocCard.plain(name, text.take(2500), src.title)
        // weboldalaknál sok az azonos fájlnév (index.html), ott a cím is számít
        val old = all.firstOrNull { it.fileName == name && !it.archived && (src.title == null || it.title == card.title) }
        val id = "d" + sha.take(12)
        val auto = DocCard.level(card.title, name, text)
        val level = if (auto == Level.STRICT) auto else old?.level ?: auto
        val parts = Chunker.document(id, card.title, text)
        val links = old?.let { o -> dao.linksOf(o.id).map { it.copy(docId = id) } }.orEmpty() +
            listOfNotNull(topic.takeIf { it.isNotEmpty() }?.let { DocLink(id, "topic", topicId(dao, it).toString()) })
        val d = DocEntity(id, old?.title ?: card.title, old?.kind ?: card.kind, "", "", "", "", name, sha, parts.size, System.currentTimeMillis(), false, false, uri, level)
        dao.add(d, parts.mapIndexed { i, c -> DocPart(id, i, c.section, c.text) }, links)
        reindex(ctx, d)
        if (level == Level.INTERNAL) runCatching { MaskBook.scan(ctx, d) }.onFailure { Log.w("FuleloAI", "tábla: ${it.message}") }
        say("${if (level == Level.PUBLIC) "🌐" else "🔒"} ${d.title}: ${Level.NAMES[level].lowercase()}" + if (level == Level.INTERNAL) " (a táblája ${MaskBook.entries(ctx, id).size} nevet tartalmaz, az adatlapon nézd át)" else "")
        if (old != null) { dao.putDoc(old.copy(archived = true)); say("ℹ️ $name új változata bekerült, a régi archívumba ment.") }
        if (q == Chunker.Quality.NO_SPACES) say("⚠️ $name: sok szó egybeírva jött ki, a keresés gyenge lehet.")
        return id
    }

    suspend fun delete(ctx: Context, id: String) { Db.get(ctx).kbDao().delete(id); KbIndex.drop(ctx, id); MaskBook.prune(ctx) }

    private suspend fun topicNames(dao: KbDao, id: String): List<String> {
        val t = dao.topicsOnce().associateBy { it.id.toString() }
        return dao.linksOf(id).filter { it.kind == "topic" }.mapNotNull { t[it.targetId]?.name }
    }

    suspend fun reindex(ctx: Context, d: DocEntity) = KbIndex.put(ctx, d.id, chunks(ctx, listOf(d), mapOf(d.id to topicNames(Db.get(ctx).kbDao(), d.id))))

    /** Frissítés után (új index-változat vagy hiányos index) újraépíti a keresőt. */
    fun ensureIndex(ctx: Context) {
        val app = ctx.applicationContext
        scope.launch {
            adoptOldFiles(app)
            runCatching { sortLevels(app); MaskBook.prune(app) }.onFailure { Log.w("FuleloAI", "besorolás: ${it.message}") }
            lock.withLock {
                val dao = Db.get(app).kbDao(); val prefs = app.getSharedPreferences("kb", Context.MODE_PRIVATE)
                if (prefs.getInt("index", 0) == KbIndex.VERSION && KbIndex.rows(app) == dao.partRows()) return@withLock
                val docs = dao.docsOnce()
                KbIndex.clear(app)
                docs.forEachIndexed { i, d -> step.value = "Kereső felépítése: ${i + 1}/${docs.size}"; reindex(app, d) }
                prefs.edit().putInt("index", KbIndex.VERSION).apply()
                step.value = null
            }
        }
    }

    /** Egyszer, az 1.6.0-ra frissítés után: a régi iratok besorolása a szabályok szerint. A szigorúan belső nem enyhül. */
    private suspend fun sortLevels(ctx: Context) {
        val prefs = ctx.getSharedPreferences("kb", Context.MODE_PRIVATE)
        if (prefs.getBoolean("levels", false)) return
        val dao = Db.get(ctx).kbDao()
        for (d in dao.docsOnce()) if (d.level == Level.INTERNAL) {
            val l = DocCard.level(d.title, d.fileName, dao.someParts(d.id, listOf(0, 1)).sortedBy { it.ord }.joinToString("\n") { it.section + " " + it.text })
            if (l != d.level) dao.putDoc(d.copy(level = l))
        }
        prefs.edit().putBoolean("levels", true).apply()
    }

    /** A kérdéshez előválogatott részek a lemezen lévő indexből. */
    suspend fun candidates(ctx: Context, query: String, docs: List<DocEntity>, names: Map<String, List<String>>): Pair<List<Chunk>, KbStats> {
        val dao = Db.get(ctx).kbDao()
        val hits = KbIndex.search(ctx, query, docs.map { it.id }.toSet())
        val byId = docs.associateBy { it.id }
        return hits.parts.groupBy({ it.first }, { it.second }).flatMap { (id, ords) ->
            val d = byId.getValue(id)
            dao.someParts(id, ords).map { chunk(d, it, names[id].orEmpty()) }
        } to hits.stats
    }

    private fun chunk(d: DocEntity, p: DocPart, topics: List<String>): Chunk {
        val title = d.title + listOf(d.kind.takeIf { it != "egyéb" }.orEmpty(), d.number, d.docDate).filter { it.isNotEmpty() }.joinToString(", ").let { if (it.isEmpty()) "" else " ($it)" }
        return Chunk(d.id, title, p.section, p.text, "${d.fileName.substringBeforeLast('.')} ${topics.joinToString(" ")}")
    }

    private suspend fun fill(ctx: Context, id: String, label: String) {
        val dao = Db.get(ctx).kbDao()
        val d = dao.docsOnce().firstOrNull { it.id == id } ?: return
        val blocked = MaskBook.blocked(ctx, d)
        if (!Assistant.ready(ctx, blocked)) { say("ℹ️ ${d.fileName}: az adatlapot most kézzel töltsd ki (sem a Gemini, sem a Gemma nem elérhető)."); return }
        runCatching {
            val start = dao.parts(id).joinToString("\n") { it.text }.take(2500)
            // a szigorúan belső iratok témái se menjenek fel
            val open = dao.docsOnce().filter { it.level != Level.STRICT }.flatMap { dao.linksOf(it.id) }.filter { it.kind == "topic" }.map { it.targetId }.toSet()
            val topics = dao.topicsOnce()
            val c = DocCard.read(Assistant.ask(ctx, blocked, 220, { step.value = "$label – $it" }) { cloud -> DocCard.prompt(d.fileName, start, topics.filter { !cloud || it.id.toString() in open }.map { it.name }) }.text, d.fileName, start)
            // a közben kézzel jóváhagyott adatlapot nem írja felül
            val now = dao.docsOnce().firstOrNull { it.id == id } ?: return
            if (now.confirmed) return
            val filled = now.copy(title = c.title, kind = c.kind, number = c.number, docDate = c.date, about = c.about)
            dao.putDoc(filled)
            if (c.topic.isNotEmpty() && dao.linksOf(id).none { it.kind == "topic" }) dao.putLinks(listOf(DocLink(id, "topic", topicId(dao, c.topic).toString())))
            reindex(ctx, filled)
        }.onFailure { Log.w("FuleloAI", "adatlap: ${it.message}"); say("ℹ️ ${d.fileName}: az adatlap javaslata nem készült el, kézzel kitölthető.") }
    }

    suspend fun topicId(dao: KbDao, name: String): Long =
        dao.topicsOnce().firstOrNull { KbSearch.fold(it.name) == KbSearch.fold(name.trim()) }?.id ?: dao.addTopic(TopicEntity(name = name.trim()))

    suspend fun chunks(ctx: Context, docs: List<DocEntity>, topicNames: Map<String, List<String>>): List<Chunk> {
        val dao = Db.get(ctx).kbDao()
        return docs.flatMap { d -> dao.parts(d.id).map { chunk(d, it, topicNames[d.id].orEmpty()) } }
    }

    /** Az 1.5.0–1.5.1 JSON-fájljainak átvétele; a fájl csak sikeres mentés után kap .atveve végződést. */
    suspend fun adoptOldFiles(ctx: Context) = lock.withLock {
        val dao = Db.get(ctx).kbDao()
        File(ctx.filesDir, "kb").listFiles { f -> f.extension == "json" }.orEmpty().forEach { f ->
            runCatching {
                val o = JSONObject(f.readText()); val a = o.getJSONArray("chunks"); val title = o.getString("title"); val id = o.getString("id")
                val parts = (0 until a.length()).map { i -> a.getJSONObject(i).let { DocPart(id, i, it.optString("section"), it.getString("text")) } }
                dao.add(DocEntity(id, title, DocCard.plain(title, parts.take(2).joinToString(" ") { it.text }).kind, "", "", "", "", title, "", parts.size,
                    System.currentTimeMillis(), false, false), parts, emptyList())
                f.renameTo(File(f.path + ".atveve"))
            }.onFailure { Log.w("FuleloAI", "régi dokumentum átvétele: ${it.message}") }
        }
    }

    fun today(): String = LocalDate.now().toString()
}
