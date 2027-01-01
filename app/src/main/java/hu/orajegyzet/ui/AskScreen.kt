package hu.orajegyzet.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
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
import hu.orajegyzet.ai.Assistant
import hu.orajegyzet.data.Settings
import hu.orajegyzet.rec.QuestionMic
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import hu.orajegyzet.data.Db
import hu.orajegyzet.data.Note
import hu.orajegyzet.kb.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private data class Turn(val question: String, val result: KbAnswer.Result?, val error: String? = null, val engine: String? = null, val note: String? = null, val local: Boolean = false)

/** Amiben a kérdés keres. */
internal data class AskScope(val key: String, val label: String)

/** Kérdezz: kérdés a jegyzetekről és a dokumentumtárról. Mindig a telefonon futó Gemma válaszol. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AskScreen(start: String, onBack: () -> Unit, onOpenDocs: () -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val db = remember { Db.get(ctx) }
    val notes by db.noteDao().all().collectAsState(initial = emptyList())
    val allDocs by db.kbDao().docs().collectAsState(initial = emptyList())
    val topics by db.kbDao().topics().collectAsState(initial = emptyList())
    val links by db.kbDao().links().collectAsState(initial = emptyList())
    val projects by db.projectDao().all().collectAsState(initial = emptyList())
    val docs = allDocs.filter { !it.archived }
    val usable = notes.filter { it.transcript.length > 40 }
    var key by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(start) }
    var choosing by remember { mutableStateOf(false) }
    var turns by remember { mutableStateOf<List<Turn>>(emptyList()) }
    var question by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf("") }
    var step by remember { mutableStateOf<String?>(null) }
    /** A folyamatban lévő kérdés, hogy várakozás közben is látszódjon. */
    var asked by remember { mutableStateOf<String?>(null) }
    val list = rememberLazyListState()
    /** Nő, ha nem a felhasználó gépelte, hanem az app írta át a kérdést. */
    var version by remember { mutableIntStateOf(0) }
    val mic = remember { mutableStateOf<QuestionMic?>(null) }
    var micState by remember { mutableStateOf<String?>(null) }
    var writing by remember { mutableStateOf(false) }

    val settings by remember { Settings.flow(ctx) }.collectAsState(initial = null)
    /** Belső iratra szűkített kérdésnél a hang is a telefonon marad. */
    var ownScope by remember { mutableStateOf(false) }

    fun micStop() {
        val m = mic.value ?: return
        mic.value = null; writing = true; micState = "Leírom…"
        scope.launch {
            val r = withContext(Dispatchers.IO) { runCatching {
                Assistant.dictate(ctx, m.stop(), ownScope)
            } }
            writing = false
            val text = r.getOrNull()
            micState = when { text == null -> r.exceptionOrNull()?.message ?: "Nem sikerült leírni."; text.isEmpty() -> "Nem hallottam kérdést. Próbáld újra."; else -> null }
            if (!text.isNullOrEmpty()) { question = listOf(question.trim(), text).filter { it.isNotEmpty() }.joinToString(" "); version++ }
        }
    }

    fun micStart() {
        if (mic.value != null || writing) return
        scope.launch {
            if (db.noteDao().activeRecording() != null) { micState = "Felvétel közben a mikrofon foglalt."; return@launch }
            val cloud = Assistant.dictatesInCloud(ctx, ownScope)
            if (!cloud && OfflinePipeline.gemmaBusy) { micState = "A Gemma épp dolgozik. Várd meg, amíg végez."; return@launch }
            if (mic.value != null) return@launch
            val m = QuestionMic()
            runCatching { m.start(onFull = { scope.launch { if (mic.value === m) micStop() } }) }
                .onSuccess { mic.value = m; micState = "Hallgatlak. Ha végeztél, koppints a ■ gombra."
                    if (!cloud) launch(Dispatchers.IO) { runCatching { Assistant.whisper(ctx).preload() } } }
                .onFailure { micState = it.message ?: "A mikrofon most nem elérhető." }
        }
    }
    val askMic = androidx.activity.compose.rememberLauncherForActivityResult(androidx.activity.result.contract.ActivityResultContracts.RequestPermission()) { ok ->
        if (ok) micStart() else micState = "A diktáláshoz engedélyezd a mikrofont."
    }
    // kilépéskor és háttérbe kerüléskor ne hallgasson tovább
    androidx.lifecycle.compose.LifecycleStartEffect(Unit) {
        onStopOrDispose { mic.value?.let { it.cancel(); mic.value = null; micState = null } }
    }

    fun noteName(n: Note) = n.docCode.substringAfter('-').ifBlank { n.dateIso } + " · " + n.subject
    fun count(n: Int, k: Int) = listOf("$n irat", "$k jegyzet").joinToString(", ")
    fun linked(kind: String, id: String) = links.filter { it.kind == kind && it.targetId == id }.map { it.docId }.toSet()
    val scopes = listOf("" to listOf(AskScope("all", "Minden (${count(docs.size, usable.size)})"))) +
        listOf("Projektek" to projects.mapNotNull { p ->
            val d = linked("project", p.id).count { id -> docs.any { it.id == id } }; val k = usable.count { it.projectId == p.id }
            if (d + k == 0) null else AskScope("p${p.id}", "${p.name} (${count(d, k)})")
        }, "Témák" to topics.mapNotNull { t ->
            val d = linked("topic", t.id.toString()).count { id -> docs.any { it.id == id } }
            if (d == 0) null else AskScope("t${t.id}", "${t.name} ($d irat)")
        }, "Dokumentumok" to docs.map { AskScope("d${it.id}", it.title) }, "Jegyzetek" to usable.map { AskScope("n${it.id}", noteName(it)) })
    val current = scopes.flatMap { it.second }.firstOrNull { it.key == key } ?: AskScope("all", "Minden")
    ownScope = current.key.drop(1).let { id -> when (current.key.first()) {
        'd' -> docs.any { it.id == id && it.localOnly }
        'p' -> linked("project", id).let { l -> docs.any { it.id in l && it.localOnly } }
        't' -> linked("topic", id).let { l -> docs.any { it.id in l && it.localOnly } }
        else -> false
    } }

    LaunchedEffect(Unit) { Library.ensureIndex(ctx) }
    val libStep by Library.step.collectAsState()
    LaunchedEffect(turns.size, asked) { if (turns.isNotEmpty()) list.animateScrollToItem(turns.size + if (asked != null) 1 else 0) }

    fun noteChunks(n: Note) = Chunker.note("n${n.id}", "${n.subject} (${n.dateIso}, ${n.docCode})", n.summary,
        SummaryTidy.prepare(SpellFix.resolved(n.transcript)))

    fun ask() {
        val q = KbAnswer.withoutRepeats(question.trim())
        if (q.isEmpty() || step != null) return
        val last = turns.lastOrNull()
        val previous = last?.question
        var reply: Assistant.Reply? = null; var local = false
        val where = current.key
        question = ""; version++
        step = "Keresés…"; asked = q
        scope.launch {
            val turn = withContext(Dispatchers.IO) {
                runCatching {
                    val id = where.drop(1)
                    var d = when (where.first()) {
                        'a' -> docs; 'p' -> docs.filter { it.id in linked("project", id) }; 't' -> docs.filter { it.id in linked("topic", id) }
                        'd' -> docs.filter { it.id == id }; else -> emptyList()
                    }
                    var n = when (where.first()) {
                        'a' -> usable; 'p' -> usable.filter { it.projectId == id }; 'n' -> usable.filter { it.id.toString() == id }; else -> emptyList()
                    }
                    if (d.isEmpty() && n.isEmpty()) throw IllegalStateException("Nincs miből válaszolni: ehhez leirattal rendelkező jegyzet vagy betöltött dokumentum kell.")
                    val names = d.associate { it.id to "${it.fileName.substringBeforeLast('.')} ${it.number}" }
                    val named = if (d.size > 1) KbAnswer.namedDoc(q, names) else null
                    if (named != null) { d = d.filter { it.id == named }; n = emptyList() }
                    val topicNames = d.associate { x -> x.id to links.filter { it.docId == x.id && it.kind == "topic" }.mapNotNull { l -> topics.firstOrNull { it.id.toString() == l.targetId }?.name } }
                    val single = d.size + n.size == 1
                    val overview = if (named != null) KbAnswer.isOverviewOf(q, names.getValue(named)) else KbAnswer.isOverview(q)
                    if (overview && !single) return@runCatching KbAnswer.Result(
                        (d.map { "• ${it.title}${if (it.about.isEmpty()) "" else ": ${it.about}"}" } + n.map { "• ${noteName(it)}" }).let { l ->
                            l.take(20).joinToString("\n") + (if (l.size > 20) "\n… és még ${l.size - 20}" else "") + "\n\n(Ez a lista az adatlapokból készült. Részletes áttekintéshez válassz ki egyet.)" },
                        emptyList(), true)
                    val own = d.filter { it.localOnly }.map { it.id }.toSet()
                    val noteParts = n.flatMap(::noteChunks)
                    // kevés anyag egészben elfér, így a kérdés szavai nélkül is meglesz a válasz
                    val small = d.sumOf { it.parts } <= 12
                    val pool = if (small || overview) Library.chunks(ctx, d, topicNames) + noteParts else emptyList()
                    if (overview) {
                        local = own.isNotEmpty()
                        val r = Assistant.ask(ctx, local, 600, { step = it }) { cloud -> KbAnswer.overviewPrompt(q, pool, if (cloud) 30_000 else 7_000) }
                        reply = r
                        return@runCatching KbAnswer.readOverview(r.text, pool)
                    }
                    val terms = KbIndex.terms(ctx)
                    suspend fun find(text: String): List<Chunk> {
                        if (small) return KbSearch(pool, terms).find(text, 16, 16)
                        val (docParts, stats) = Library.candidates(ctx, text, d, topicNames)
                        return KbSearch(docParts + noteParts, terms, stats).find(text, 16, 16)
                    }
                    val whole = small && pool.sumOf { it.text.length } < 9_000
                    val parts = if (whole) pool else find(q).ifEmpty { previous?.let { find("$it $q") } ?: emptyList() }
                    if (parts.isEmpty()) KbAnswer.Result("A kereső nem talált ehhez illő részt. Próbáld más vagy kevesebb szóval, ahogy az iratban állhat.", emptyList(), false)
                    else {
                        // a Gemma az első néhány részt kapja, a Gemini többet; belső irat része a Geminihez nem kerülhet
                        var p = if (whole) parts else parts.take(5)
                        while (p.size > 1 && GemmaSession.estimateTokens(KbAnswer.prompt(q, p, previous)) > 3300) p = p.dropLast(1)
                        local = p.any { it.docId in own }
                        val open = parts.filter { it.docId !in own }
                        val r = Assistant.ask(ctx, local, 400, { step = it }) { cloud -> KbAnswer.prompt(q, if (cloud) open else p, previous.takeIf { !cloud || last?.local != true }, cloud) }
                        reply = r
                        KbAnswer.read(r.text, if (r.engine == Assistant.GEMINI) open else p)
                    }
                }.fold({ Turn(q, it, null, reply?.engine, reply?.note, local) }, { Turn(q, null, it.message ?: "Ismeretlen hiba") })
            }
            turns = turns + turn
            step = null; asked = null
        }
    }

    Scaffold(
        topBar = { TopAppBar(title = { Text("Kérdezz") }, navigationIcon = { TextButton(onClick = onBack) { Text("‹ Vissza") } },
            actions = { TextButton(onClick = onOpenDocs) { Text("Dokumentumtár") } }) }
    ) { pad ->
        Column(Modifier.padding(pad).consumeWindowInsets(pad).fillMaxSize().imePadding()) {
            OutlinedButton(onClick = { choosing = true }, modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp)) {
                Text("Miben keressek: ${current.label}  ▾", maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
            }
            LazyColumn(Modifier.weight(1f).padding(horizontal = 12.dp), state = list, verticalArrangement = Arrangement.spacedBy(12.dp)) {
                item { Text(when (settings?.procMode) {
                    null -> ""
                    hu.orajegyzet.data.ProcessingMode.OFFLINE -> "A válasz a telefonon készül, internet nélkül. A Gemma tévedhet, az idézett szöveg a mérvadó."
                    else -> "A Beállítások szerint a Gemini válaszol: a kérdésed és a hozzá talált részletek a Google-höz mennek${if (settings?.hideNames == true) ", a neveket elrejtve" else ""}. A belsőnek jelölt iratokból a telefonon futó Gemma válaszol. Az idézett szöveg a mérvadó."
                },
                    fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                items(turns) { TurnCard(it) }
                asked?.let { a -> item { Text(a, fontWeight = FontWeight.Bold) } }
                (step ?: libStep)?.let { s -> item { ProcessingIndicator(label = s) } }
            }
            micState?.let { Text(it, modifier = Modifier.padding(horizontal = 12.dp), color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.Medium) }
            Row(Modifier.fillMaxWidth().padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                DictationField(question, { question = it }, "Mit szeretnél tudni?", version, Modifier.weight(1f))
                TextButton(enabled = !writing && (step == null || mic.value != null), contentPadding = PaddingValues(0.dp), modifier = Modifier.size(52.dp)
                    .semantics { contentDescription = if (mic.value != null) "Diktálás vége" else "Kérdés diktálása" }, onClick = {
                    if (mic.value != null) micStop()
                    else if (ctx.checkSelfPermission(android.Manifest.permission.RECORD_AUDIO) == android.content.pm.PackageManager.PERMISSION_GRANTED) micStart()
                    else askMic.launch(android.Manifest.permission.RECORD_AUDIO)
                }) { Text(if (mic.value != null) "■" else "🎤", fontSize = 24.sp) }
                Button(onClick = { ask() }, enabled = step == null && mic.value == null && !writing && question.isNotBlank()) { Text("Küldés") }
            }
        }
    }
    if (choosing) ScopeDialog(scopes, current.key, onPick = { key = it; choosing = false }, onClose = { choosing = false })
}

@Composable
private fun ScopeDialog(groups: List<Pair<String, List<AskScope>>>, selected: String, onPick: (String) -> Unit, onClose: () -> Unit) {
    var filter by remember { mutableStateOf("") }
    val f = KbSearch.fold(filter.trim())
    AlertDialog(onDismissRequest = onClose, title = { Text("Miben keressek?") }, confirmButton = { TextButton(onClick = onClose) { Text("Mégse") } }, text = {
        Column {
            OutlinedTextField(filter, { filter = it }, singleLine = true, modifier = Modifier.fillMaxWidth(), placeholder = { Text("Szűrés név szerint") })
            LazyColumn(Modifier.heightIn(max = 420.dp)) {
                groups.forEach { (head, all) ->
                    val shown = all.filter { f.isEmpty() || f in KbSearch.fold(it.label) }
                    if (shown.isNotEmpty()) {
                        if (head.isNotEmpty()) item(head) { Text(head, fontWeight = FontWeight.Bold, fontSize = 13.sp, modifier = Modifier.padding(top = 12.dp)) }
                        items(shown, key = { it.key }) { s ->
                            TextButton(onClick = { onPick(s.key) }, modifier = Modifier.fillMaxWidth()) {
                                Text((if (s.key == selected) "✓ " else "") + s.label, modifier = Modifier.fillMaxWidth(), maxLines = 2)
                            }
                        }
                    }
                }
            }
        }
    })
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
                    t.engine?.let { Text("Válaszolt: $it", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                    t.note?.let { Text("ℹ️ $it", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant) }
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
