package hu.orajegyzet.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import hu.orajegyzet.ai.GemmaSession
import hu.orajegyzet.ai.OfflinePipeline
import hu.orajegyzet.ai.SpellFix
import hu.orajegyzet.ai.SummaryTidy
import hu.orajegyzet.data.Db
import hu.orajegyzet.data.Note
import hu.orajegyzet.kb.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private data class Turn(val question: String, val result: KbAnswer.Result?, val error: String? = null)

/** 1.5: Kérdezz – kérdés a jegyzetekről és a betöltött dokumentumokról. Mindig a telefonon futó Gemma válaszol. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AskScreen(startNoteId: Long?, onBack: () -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val db = remember { Db.get(ctx) }
    val notes by db.noteDao().all().collectAsState(initial = emptyList())
    var docs by remember { mutableStateOf<List<KbDoc>>(emptyList()) }
    var scopeId by remember { mutableStateOf(startNoteId?.let { "n$it" } ?: "all") }
    var turns by remember { mutableStateOf<List<Turn>>(emptyList()) }
    var question by remember { mutableStateOf("") }
    var step by remember { mutableStateOf<String?>(null) }
    var message by remember { mutableStateOf<String?>(null) }
    var toDelete by remember { mutableStateOf<KbDoc?>(null) }
    val list = rememberLazyListState()
    val usable = notes.filter { it.transcript.length > 40 }

    LaunchedEffect(Unit) { docs = withContext(Dispatchers.IO) { KbStore.all(ctx) } }
    LaunchedEffect(turns.size) { if (turns.isNotEmpty()) list.animateScrollToItem(turns.size) }

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) scope.launch {
            step = "Dokumentum beolvasása…"
            message = withContext(Dispatchers.IO) {
                runCatching {
                    val name = DocReader.name(ctx, uri)
                    val text = DocReader.read(ctx, uri, name)
                    when (Chunker.quality(text)) {
                        Chunker.Quality.NO_TEXT -> "❌ $name: nincs benne kinyerhető szöveg. Valószínűleg szkennelt, ezt még nem tudom olvasni."
                        else -> {
                            val title = name.substringBeforeLast('.')
                            // azonos nevű fájl újra betöltve: az új lecseréli a régit
                            val id = "d" + Integer.toHexString(title.lowercase().hashCode())
                            val d = KbDoc(id, title, java.time.LocalDate.now().toString(), Chunker.document(id, title, text))
                            KbStore.save(ctx, d); docs = KbStore.all(ctx); scopeId = id
                            if (Chunker.quality(text) == Chunker.Quality.NO_SPACES) "⚠️ $title betöltve (${d.chunks.size} rész), de a PDF-ből sok szó egybeírva jött ki, a keresés gyenge lehet."
                            else "✅ $title betöltve: ${d.chunks.size} rész."
                        }
                    }
                }.getOrElse { "❌ Nem sikerült beolvasni: ${it.message}" }
            }
            step = null
        }
    }

    fun noteChunks(n: Note) = Chunker.note("n${n.id}", "${n.subject} (${n.dateIso}, ${n.docCode})", n.summary,
        SummaryTidy.prepare(SpellFix.resolved(n.transcript)))

    fun ask() {
        val q = question.trim()
        if (q.isEmpty() || step != null) return
        val previous = turns.lastOrNull()?.question
        question = ""; message = null
        step = "Keresés…"
        scope.launch {
            val turn = withContext(Dispatchers.IO) {
                runCatching {
                    if (db.noteDao().activeRecording() != null) throw IllegalStateException("Felvétel közben a Gemma pihen. Állítsd le a felvételt, és kérdezd meg újra.")
                    val pool = when {
                        scopeId == "all" -> usable.flatMap(::noteChunks) + docs.flatMap { it.chunks }
                        scopeId.startsWith("n") -> usable.filter { "n${it.id}" == scopeId }.flatMap(::noteChunks)
                        else -> docs.filter { it.id == scopeId }.flatMap { it.chunks }
                    }
                    if (pool.isEmpty()) throw IllegalStateException("Nincs miből válaszolni: ehhez leirattal rendelkező jegyzet vagy betöltött dokumentum kell.")
                    // rövid jegyzet egészben elfér, így a kérdés szavai nélkül is meglesz a válasz
                    if (KbAnswer.isOverview(q)) {
                        if (scopeId == "all") throw IllegalStateException("Válassz ki fent egy dokumentumot vagy jegyzetet, és arról írok áttekintést.")
                        return@runCatching KbAnswer.readOverview(OfflinePipeline.askGemma(ctx, KbAnswer.overviewPrompt(q, pool), 600) { step = it }, pool)
                    }
                    val whole = pool.sumOf { it.text.length } < 9_000
                    val search = KbSearch(pool)
                    val parts = if (whole) pool else search.find(q).ifEmpty { previous?.let { search.find("$it $q") } ?: emptyList() }
                    if (parts.isEmpty()) KbAnswer.read("", emptyList())
                    else {
                        var p = parts
                        while (p.size > 1 && GemmaSession.estimateTokens(KbAnswer.prompt(q, p, previous)) > 3300) p = p.dropLast(1)
                        KbAnswer.read(OfflinePipeline.askGemma(ctx, KbAnswer.prompt(q, p, previous), 400) { step = it }, p)
                    }
                }.fold({ Turn(q, it) }, { Turn(q, null, it.message ?: "Ismeretlen hiba") })
            }
            turns = turns + turn
            step = null
        }
    }

    Scaffold(
        topBar = { TopAppBar(title = { Text("Kérdezz") }, navigationIcon = { TextButton(onClick = onBack) { Text("‹ Vissza") } },
            actions = { TextButton(enabled = step == null, onClick = { picker.launch(arrayOf("application/pdf",
                "application/vnd.openxmlformats-officedocument.wordprocessingml.document", "text/plain", "text/markdown", "application/octet-stream")) }) { Text("+ Dokumentum") } }) },
        bottomBar = {
            Row(Modifier.fillMaxWidth().imePadding().navigationBarsPadding().padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                OutlinedTextField(question, { question = it }, modifier = Modifier.weight(1f), placeholder = { Text("Mit szeretnél tudni?") }, maxLines = 4)
                Spacer(Modifier.width(8.dp))
                Button(onClick = { ask() }, enabled = step == null && question.isNotBlank()) { Text("Küldés") }
            }
        }
    ) { pad ->
        Column(Modifier.padding(pad).fillMaxSize()) {
            LazyRow(Modifier.padding(horizontal = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                item { FilterChip(scopeId == "all", { scopeId = "all" }, { Text("Minden") }) }
                items(docs, key = { it.id }) { d -> FilterChip(scopeId == d.id, { scopeId = d.id }, { Text("📄 ${d.title.take(28)}", maxLines = 1) }) }
                items(usable, key = { "n${it.id}" }) { n -> FilterChip(scopeId == "n${n.id}", { scopeId = "n${n.id}" },
                    { Text("🎙 ${n.docCode.substringAfter('-').ifBlank { n.dateIso }}", maxLines = 1) }) }
            }
            docs.firstOrNull { it.id == scopeId }?.let { d ->
                Row(Modifier.padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text("${d.chunks.size} rész · betöltve: ${d.validAt}. Az app nem tudja, hogy a szöveg ma hatályos-e.", fontSize = 12.sp, modifier = Modifier.weight(1f))
                    TextButton(onClick = { toDelete = d }) { Text("Törlés") }
                }
            }
            message?.let { Text(it, Modifier.padding(horizontal = 16.dp, vertical = 4.dp), fontSize = 13.sp) }
            LazyColumn(Modifier.weight(1f).padding(horizontal = 12.dp), state = list, verticalArrangement = Arrangement.spacedBy(12.dp)) {
                item { Text("A válasz a telefonon készül, semmi nem megy ki az internetre. A Gemma tévedhet, az idézett szöveg a mérvadó.",
                    fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                items(turns) { TurnCard(it) }
                step?.let { s -> item { ProcessingIndicator(label = s) } }
            }
        }
    }
    toDelete?.let { d ->
        AlertDialog(onDismissRequest = { toDelete = null }, title = { Text("Dokumentum törlése") },
            text = { Text("„${d.title}” kikerül az appból. Az eredeti fájl megmarad.") },
            confirmButton = { TextButton(onClick = { KbStore.delete(ctx, d.id); docs = KbStore.all(ctx); scopeId = "all"; toDelete = null }) { Text("Törlés") } },
            dismissButton = { TextButton(onClick = { toDelete = null }) { Text("Mégse") } })
    }
}

@Composable
private fun TurnCard(t: Turn) {
    var open by remember(t) { mutableStateOf(t.result?.found == false) }
    Column {
        Text(t.question, fontWeight = FontWeight.Bold)
        Spacer(Modifier.height(4.dp))
        Card(Modifier.fillMaxWidth()) {
            SelectionContainer {
                Column(Modifier.padding(12.dp)) {
                    Text(t.error?.let { "❌ $it" } ?: t.result!!.text)
                    t.result?.warning?.let { Text("⚠️ $it", fontSize = 12.sp, color = MaterialTheme.colorScheme.error) }
                    val src = t.result?.sources.orEmpty()
                    if (src.isNotEmpty()) TextButton(onClick = { open = !open }) { Text(if (open) "Eredeti szöveg elrejtése" else "Eredeti szöveg (${src.size})") }
                    if (open) src.forEachIndexed { i, c ->
                        HorizontalDivider(Modifier.padding(vertical = 6.dp))
                        Text("[${i + 1}] ${c.title}${if (c.section.isEmpty()) "" else " · ${c.section}"}", fontWeight = FontWeight.Medium, fontSize = 13.sp)
                        Text(c.text, fontSize = 13.sp)
                    }
                }
            }
        }
    }
}
