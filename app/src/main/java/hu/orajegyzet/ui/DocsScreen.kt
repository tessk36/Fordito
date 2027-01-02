package hu.orajegyzet.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import hu.orajegyzet.data.*
import hu.orajegyzet.kb.DocCard
import hu.orajegyzet.kb.KbSearch
import hu.orajegyzet.kb.Library
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Dokumentumtár (1.5.2): témák szerint, besorolatlanok elöl, adatlap-szerkesztéssel. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DocsScreen(onBack: () -> Unit, onAsk: (String) -> Unit) {
    val ctx = LocalContext.current
    val db = remember { Db.get(ctx) }
    val docs by db.kbDao().docs().collectAsState(initial = emptyList())
    val topics by db.kbDao().topics().collectAsState(initial = emptyList())
    val links by db.kbDao().links().collectAsState(initial = emptyList())
    val projects by db.projectDao().all().collectAsState(initial = emptyList())
    val step by Library.step.collectAsState()
    val messages by Library.messages.collectAsState()
    var filter by remember { mutableStateOf("") }
    var openId by remember { mutableStateOf<String?>(null) }
    var showOld by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) { Library.ensureIndex(ctx) }
    val marks by hu.orajegyzet.ai.MaskBook.version.collectAsState()
    val approved by produceState(emptySet<String>(), docs, marks) { value = withContext(Dispatchers.IO) { docs.filter { hu.orajegyzet.ai.MaskBook.approved(ctx, it.id) }.map { it.id }.toSet() } }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { if (it.isNotEmpty()) Library.import(ctx, it) }
    val folder = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { if (it != null) Library.importFolder(ctx, it) }
    var menu by remember { mutableStateOf(false) }
    var approving by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()

    fun topicsOf(d: DocEntity) = links.filter { it.docId == d.id && it.kind == "topic" }.mapNotNull { l -> topics.firstOrNull { it.id.toString() == l.targetId }?.name }
    val f = KbSearch.fold(filter.trim())
    val shown = docs.filter { d -> f.isEmpty() || f in KbSearch.fold("${d.title} ${d.number} ${d.kind} ${d.fileName} ${d.about} ${topicsOf(d).joinToString(" ")}") }
    val live = shown.filter { !it.archived }
    val groups = buildList {
        add("Besorolatlan – nézd át" to live.filter { !it.confirmed })
        topics.forEach { t -> add(t.name to live.filter { it.confirmed && t.name in topicsOf(it) }) }
        add("Téma nélkül" to live.filter { it.confirmed && topicsOf(it).isEmpty() })
        if (showOld) add("Archívum" to shown.filter { it.archived })
    }.filter { it.second.isNotEmpty() }

    Scaffold(topBar = { TopAppBar(title = { Text("Dokumentumtár", maxLines = 1) }, navigationIcon = { TextButton(onClick = onBack) { Text("‹ Vissza") } },
        actions = {
            if (step != null) TextButton(onClick = { Library.cancel() }) { Text("Leállítás") }
            else Box {
                TextButton(onClick = { menu = true }) { Text("+ Betöltés") }
                DropdownMenu(menu, { menu = false }) {
                    DropdownMenuItem({ Text("Fájlok (PDF, DOCX, TXT, MD, HTML, ZIP)") }, { menu = false; picker.launch(arrayOf("application/pdf",
                        "application/vnd.openxmlformats-officedocument.wordprocessingml.document", "text/*", "application/zip", "application/x-zip-compressed", "application/octet-stream")) })
                    DropdownMenuItem({ Text("Egész mappa (az almappa neve lesz a téma)") }, { menu = false; folder.launch(null) })
                }
            }
        }) }
    ) { pad ->
        LazyColumn(Modifier.padding(pad).fillMaxSize().padding(horizontal = 12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            step?.let { s -> item("step") { ProcessingIndicator(label = s) } }
            if (messages.isNotEmpty()) item("msg") { Column { messages.forEach { Text(it, fontSize = 13.sp) } } }
            if (docs.isEmpty()) item("empty") { Text("Még nincs dokumentum. A „+ Betöltés” gombbal több fájlt vagy egy egész mappát is kiválaszthatsz. Az app javaslatot ad a címre, típusra és témára, te hagyod jóvá.") }
            else item("filter") { OutlinedTextField(filter, { filter = it }, singleLine = true, modifier = Modifier.fillMaxWidth(), placeholder = { Text("Szűrés: cím, szám, típus, téma") }) }
            val waiting = docs.filter { !it.archived && !it.confirmed }
            val empty = waiting.filter { it.about.isEmpty() }
            if (waiting.size > 1 && step == null) item("bulk") {
                Row { if (empty.isNotEmpty()) TextButton(onClick = { Library.suggest(ctx, empty.map { it.id }) }) { Text("Adatlapok kitöltése (${empty.size})") }
                    TextButton(onClick = { approving = true }) { Text("Mind jóváhagyom (${waiting.size})") } }
            }
            groups.forEach { (name, list) ->
                item("h$name") { Text("$name (${list.size})", fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = 8.dp)) }
                items(list, key = { "$name/${it.id}" }) { d ->
                    Card(onClick = { openId = d.id }, modifier = Modifier.fillMaxWidth()) {
                        Column(Modifier.padding(12.dp)) {
                            Text(d.title, fontWeight = FontWeight.Medium)
                            Text(listOf(when (d.level) { Level.PUBLIC -> "nyilvános"; Level.STRICT -> "🔒 szigorúan belső"; else -> if (d.id in approved) "belső, anonimizálva küldhető" else "🔒 belső, átnézésre vár" }, d.kind, d.number, d.docDate).filter { it.isNotEmpty() }.joinToString(" · "), fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            if (d.about.isNotEmpty()) Text(d.about, fontSize = 13.sp, maxLines = 2)
                        }
                    }
                }
            }
            val old = docs.count { it.archived }
            if (old > 0) item("old") { TextButton(onClick = { showOld = !showOld }) { Text(if (showOld) "Archívum elrejtése" else "Archívum mutatása ($old)") } }
        }
    }
    if (approving) AlertDialog(onDismissRequest = { approving = false }, title = { Text("Mind jóváhagyása") },
        text = { Text("Minden besorolatlan dokumentum a mostani adatlapjával kerül a helyére. Később egyenként is módosíthatod.") },
        confirmButton = { TextButton(onClick = { approving = false; scope.launch { docs.filter { !it.archived && !it.confirmed }.forEach { db.kbDao().putDoc(it.copy(confirmed = true)) } } }) { Text("Jóváhagyom") } },
        dismissButton = { TextButton(onClick = { approving = false }) { Text("Mégse") } })
    docs.firstOrNull { it.id == openId }?.let { d ->
        key(d) { CardDialog(d, d.id in approved, topics, projects, links.filter { it.docId == d.id }, busy = step != null, onClose = { openId = null }, onAsk = { openId = null; onAsk("d${d.id}") }) }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun CardDialog(d: DocEntity, approved: Boolean, topics: List<TopicEntity>, projects: List<ProjectEntity>, links: List<DocLink>, busy: Boolean, onClose: () -> Unit, onAsk: () -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val dao = remember { Db.get(ctx).kbDao() }
    var title by remember { mutableStateOf(d.title) }
    var kind by remember { mutableStateOf(d.kind) }
    var number by remember { mutableStateOf(d.number) }
    var date by remember { mutableStateOf(d.docDate) }
    var valid by remember { mutableStateOf(d.validFrom) }
    var about by remember { mutableStateOf(d.about) }
    var inTopics by remember { mutableStateOf(links.filter { it.kind == "topic" }.map { it.targetId }.toSet()) }
    var inProjects by remember { mutableStateOf(links.filter { it.kind == "project" }.map { it.targetId }.toSet()) }
    var newTopic by remember { mutableStateOf("") }
    var level by remember { mutableStateOf(d.level) }
    var masking by remember { mutableStateOf(false) }
    if (masking) MaskDialog(d) { masking = false }
    var deleting by remember { mutableStateOf(false) }

    if (deleting) AlertDialog(onDismissRequest = { deleting = false }, title = { Text("Dokumentum törlése") },
        text = { Text("„${d.title}” kikerül az appból. Az eredeti fájlod megmarad.") },
        confirmButton = { TextButton(onClick = { scope.launch { withContext(Dispatchers.IO) { Library.delete(ctx, d.id) }; onClose() } }) { Text("Törlés") } },
        dismissButton = { TextButton(onClick = { deleting = false }) { Text("Mégse") } })
    else AlertDialog(onDismissRequest = onClose, title = { Text("Adatlap") },
        confirmButton = { Button(onClick = {
            scope.launch {
                val extra = newTopic.trim().takeIf { it.isNotEmpty() }?.let { Library.topicId(dao, it).toString() }
                val saved = d.copy(title = title.trim().ifEmpty { d.title }, kind = kind, number = number.trim(), docDate = date.trim(), validFrom = valid.trim(), about = about.trim(), confirmed = true, level = level)
                dao.update(saved,
                    (inTopics + listOfNotNull(extra)).map { DocLink(d.id, "topic", it) } + inProjects.map { DocLink(d.id, "project", it) })
                withContext(Dispatchers.IO) { Library.reindex(ctx, saved) }
                onClose()
            }
        }) { Text(if (d.confirmed) "Mentés" else "Jóváhagyom") } },
        dismissButton = { TextButton(onClick = onClose) { Text("Bezárás") } },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (!d.confirmed) Text("Ez javaslat. Nézd át, főleg a témát, és hagyd jóvá.", fontSize = 13.sp)
                OutlinedTextField(title, { title = it }, label = { Text("Cím") }, modifier = Modifier.fillMaxWidth())
                Text("Mehet-e a Geminihez?", fontSize = 13.sp, fontWeight = FontWeight.Medium)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) { Level.NAMES.forEachIndexed { i, n -> FilterChip(level == i, { level = i }, { Text(n) }) } }
                Text(Level.ABOUT[level], fontSize = 12.sp)
                if (level == Level.INTERNAL) OutlinedButton(onClick = { masking = true }) { Text(if (approved) "✓ Anonimizálás jóváhagyva" else "Anonimizálás átnézése") }
                Text("Típus", fontSize = 13.sp, fontWeight = FontWeight.Medium)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) { DocCard.KINDS.forEach { k -> FilterChip(kind == k, { kind = k }, { Text(k) }) } }
                OutlinedTextField(number, { number = it }, label = { Text("Szám") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(date, { date = it }, label = { Text("Dátum (ÉÉÉÉ-HH-NN)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(valid, { valid = it }, label = { Text("Hatályos ettől (ha tudod)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(about, { about = it }, label = { Text("Miről szól") }, modifier = Modifier.fillMaxWidth())
                Text("Téma", fontSize = 13.sp, fontWeight = FontWeight.Medium)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    topics.forEach { t -> val id = t.id.toString(); FilterChip(id in inTopics, { inTopics = if (id in inTopics) inTopics - id else inTopics + id }, { Text(t.name) }) }
                }
                OutlinedTextField(newTopic, { newTopic = it }, label = { Text("+ Új téma") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                if (projects.isNotEmpty()) {
                    Text("Projekt", fontSize = 13.sp, fontWeight = FontWeight.Medium)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        projects.forEach { p -> FilterChip(p.id in inProjects, { inProjects = if (p.id in inProjects) inProjects - p.id else inProjects + p.id }, { Text(p.name.take(30)) }) }
                    }
                }
                Text("Fájl: ${d.fileName} · ${d.parts} rész", fontSize = 12.sp)
                if (d.uri.isNotEmpty()) TextButton(onClick = {
                    runCatching { ctx.startActivity(android.content.Intent(android.content.Intent.ACTION_VIEW, android.net.Uri.parse(d.uri)).addFlags(android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION)) }
                        .onFailure { android.widget.Toast.makeText(ctx, "Az eredeti fájl nem nyitható meg (áthelyezted vagy törölted?).", android.widget.Toast.LENGTH_LONG).show() }
                }) { Text("Eredeti fájl megnyitása") }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    TextButton(onClick = { scope.launch { dao.putDoc(d.copy(level = level)); onAsk() } }) { Text("Kérdezz ebből") }
                    if (!d.confirmed) TextButton(enabled = !busy, onClick = { scope.launch { dao.putDoc(d.copy(level = level)); Library.suggest(ctx, listOf(d.id)); onClose() } }) { Text("Javaslat kérése") }
                }
                Row {
                    TextButton(onClick = { scope.launch { dao.putDoc(d.copy(archived = !d.archived, level = level)); onClose() } }) { Text(if (d.archived) "Vissza az archívumból" else "Archiválás") }
                    TextButton(onClick = { deleting = true }) { Text("Törlés") }
                }
            }
        })
}
