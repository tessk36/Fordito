package hu.orajegyzet.kb

import android.content.Context
import android.net.Uri
import android.util.Log
import hu.orajegyzet.ai.GemmaModel
import hu.orajegyzet.ai.OfflinePipeline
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
    /** A futó lépés; null, ha nincs munka. */
    val step = MutableStateFlow<String?>(null)
    val messages = MutableStateFlow<List<String>>(emptyList())

    private fun say(m: String) = messages.update { (it + m).takeLast(6) }

    fun import(ctx: Context, uris: List<Uri>, projectId: String? = null) {
        val app = ctx.applicationContext
        messages.value = emptyList()
        scope.launch {
            lock.withLock {
                val fresh = mutableListOf<String>()
                uris.forEachIndexed { i, u ->
                    step.value = "Beolvasás: ${i + 1}/${uris.size}"
                    runCatching { add(app, u, projectId)?.let { fresh += it } }.onFailure { say("❌ Nem sikerült beolvasni: ${it.message}") }
                }
                fresh.forEachIndexed { i, id -> fill(app, id, "Adatlap: ${i + 1}/${fresh.size}") }
                step.value = null
            }
        }
    }

    /** Az adatlap újbóli kitöltése kérésre. */
    fun suggest(ctx: Context, id: String) {
        scope.launch { lock.withLock { fill(ctx.applicationContext, id, "Adatlap kitöltése"); step.value = null } }
    }

    private suspend fun add(ctx: Context, uri: Uri, projectId: String?): String? {
        val dao = Db.get(ctx).kbDao()
        val name = DocReader.name(ctx, uri)
        val text = DocReader.read(ctx, uri, name)
        val q = Chunker.quality(text)
        if (q == Chunker.Quality.NO_TEXT) { say("❌ $name: nincs benne kinyerhető szöveg. Valószínűleg szkennelt, ezt még nem tudom olvasni."); return null }
        val sha = MessageDigest.getInstance("SHA-256").digest(text.toByteArray()).joinToString("") { "%02x".format(it) }
        val all = dao.docsOnce()
        all.firstOrNull { it.sha == sha }?.let { say("ℹ️ $name már megvan: „${it.title}”."); return null }
        val card = DocCard.plain(name, text.take(2500))
        val old = all.firstOrNull { it.fileName == name && !it.archived }
        val id = "d" + sha.take(12)
        val parts = Chunker.document(id, card.title, text)
        val links = old?.let { o -> dao.linksOf(o.id).map { it.copy(docId = id) } }.orEmpty() + listOfNotNull(projectId?.let { DocLink(id, "project", it) })
        dao.add(DocEntity(id, card.title, card.kind, "", "", "", "", name, sha, parts.size, System.currentTimeMillis(), false, false),
            parts.mapIndexed { i, c -> DocPart(id, i, c.section, c.text) }, links)
        if (old != null) { dao.putDoc(old.copy(archived = true)); say("ℹ️ $name új változata bekerült, a régi archívumba ment.") }
        say(if (q == Chunker.Quality.NO_SPACES) "⚠️ $name betöltve, de sok szó egybeírva jött ki, a keresés gyenge lehet." else "✅ $name betöltve (${parts.size} rész).")
        return id
    }

    private suspend fun fill(ctx: Context, id: String, label: String) {
        val dao = Db.get(ctx).kbDao()
        val d = dao.docsOnce().firstOrNull { it.id == id } ?: return
        if (GemmaModel.file(ctx) == null || Db.get(ctx).noteDao().activeRecording() != null) { say("ℹ️ ${d.fileName}: az adatlapot most kézzel töltsd ki (a Gemma nem elérhető)."); return }
        runCatching {
            val start = dao.parts(id).joinToString("\n") { it.text }.take(2500)
            val topics = dao.topicsOnce()
            val c = DocCard.read(OfflinePipeline.askGemma(ctx, DocCard.prompt(d.fileName, start, topics.map { it.name }), 220) { step.value = "$label – $it" }, d.fileName, start)
            // a közben kézzel jóváhagyott adatlapot nem írja felül
            val now = dao.docsOnce().firstOrNull { it.id == id } ?: return
            if (now.confirmed) return
            dao.putDoc(now.copy(title = c.title, kind = c.kind, number = c.number, docDate = c.date, about = c.about))
            if (c.topic.isNotEmpty() && dao.linksOf(id).none { it.kind == "topic" }) dao.putLinks(listOf(DocLink(id, "topic", topicId(dao, c.topic).toString())))
        }.onFailure { Log.w("FuleloAI", "adatlap: ${it.message}"); say("ℹ️ ${d.fileName}: az adatlap javaslata nem készült el, kézzel kitölthető.") }
    }

    suspend fun topicId(dao: KbDao, name: String): Long =
        dao.topicsOnce().firstOrNull { KbSearch.fold(it.name) == KbSearch.fold(name.trim()) }?.id ?: dao.addTopic(TopicEntity(name = name.trim()))

    suspend fun chunks(ctx: Context, docs: List<DocEntity>, topicNames: Map<String, List<String>>): List<Chunk> {
        val dao = Db.get(ctx).kbDao()
        return docs.flatMap { d ->
            val title = d.title + listOf(d.number, d.docDate).filter { it.isNotEmpty() }.joinToString(", ").let { if (it.isEmpty()) "" else " ($it)" }
            val keys = "${d.fileName.substringBeforeLast('.')} ${d.number} ${topicNames[d.id].orEmpty().joinToString(" ")}"
            dao.parts(d.id).map { Chunk(d.id, title, it.section, it.text, keys) }
        }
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
