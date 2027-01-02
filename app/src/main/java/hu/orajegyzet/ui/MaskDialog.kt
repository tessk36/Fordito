package hu.orajegyzet.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import hu.orajegyzet.ai.GeminiGate
import hu.orajegyzet.ai.MaskBook
import hu.orajegyzet.ai.NameMask
import hu.orajegyzet.data.DocEntity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Az anonimizálás táblájának átnézése (1.6.0): egy iraté, vagy [d] nélkül a teljes névjegyzék. */
@Composable
fun MaskDialog(d: DocEntity?, onClose: () -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val version by MaskBook.version.collectAsState()
    var ready by remember { mutableStateOf(d == null) }
    var error by remember { mutableStateOf<String?>(null) }
    var text by remember { mutableStateOf("") }
    var extra by remember { mutableStateOf("") }
    var preview by remember { mutableStateOf<String?>(null) }
    fun change(f: () -> Unit) { scope.launch { withContext(Dispatchers.IO) { runCatching(f) }.onFailure { error = it.message } } }

    LaunchedEffect(Unit) { if (d != null) withContext(Dispatchers.IO) { runCatching { MaskBook.scan(ctx, d); MaskBook.fullText(ctx, d) } }.onSuccess { text = it; ready = true }.onFailure { error = it.message } }
    val list by produceState(emptyList<MaskBook.Entry>(), version, ready) { value = withContext(Dispatchers.IO) { MaskBook.entries(ctx, d?.id) } }
    LaunchedEffect(list, preview != null, text) {
        if (preview != null) preview = withContext(Dispatchers.IO) {
            val all = MaskBook.entries(ctx)
            NameMask(GeminiGate.lists(ctx), all.filter { it.hide }.map { it.text }, all.associate { it.text to it.kind }, all.filter { !it.hide }.map { it.text }.toSet()).hide(text.take(4_000))
        }
    }

    AlertDialog(onDismissRequest = onClose, title = { Text(if (d == null) "Névjegyzék (${list.size})" else "Anonimizálás") },
        confirmButton = {
            if (d != null) Button(enabled = ready, onClick = { scope.launch { withContext(Dispatchers.IO) { runCatching { MaskBook.approve(ctx, d.id) } }.onSuccess { onClose() }.onFailure { error = it.message } } }) { Text("Jóváhagyom") }
            else TextButton(onClick = onClose) { Text("Bezárás") }
        },
        dismissButton = { if (d != null) TextButton(onClick = onClose) { Text("Bezárás") } },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                error?.let { Text("❌ $it", color = MaterialTheme.colorScheme.error) }
                Text(if (d == null) "Ezek helyett jel megy a Geminihez, minden iratban és jegyzetben. A tábla titkosítva, csak a telefonon van."
                    else "Ami be van kapcsolva, a helyett jel megy ki. Elöl a bizonytalanok vannak. Maga az eljárás olvasható marad.", fontSize = 13.sp)
                if (!ready && error == null) ProcessingIndicator(label = "Tábla készítése…")
                LazyColumn(Modifier.heightIn(max = 380.dp)) {
                    items(list, key = { it.text }) { e ->
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text((if (e.sure) "" else "❓ ") + e.text, fontWeight = FontWeight.Medium)
                                Text(when (e.kind) { NameMask.PERSON -> "személy"; NameMask.ORG -> "szervezet"; NameMask.ID -> "iratszám"; else -> "rövidítés, egyéb" }, fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            Switch(e.hide, { on -> change { MaskBook.setHide(ctx, e.text, on) } })
                        }
                    }
                    if (d != null) item {
                        TextButton(enabled = ready, onClick = { preview = if (preview == null) "…" else null }) { Text(if (preview == null) "Így menne ki (az eleje)" else "Minta elrejtése") }
                        preview?.let { Text(it, fontSize = 12.sp) }
                    }
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    OutlinedTextField(extra, { extra = it }, singleLine = true, label = { Text("Ezt is rejtse el") }, modifier = Modifier.weight(1f))
                    TextButton(enabled = extra.trim().length >= 2, onClick = { val t = extra; extra = ""; change { MaskBook.addOwn(ctx, t, d?.id) } }) { Text("+") }
                }
            }
        })
}
