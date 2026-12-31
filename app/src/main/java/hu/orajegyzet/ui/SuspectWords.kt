package hu.orajegyzet.ui

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import hu.orajegyzet.ai.SpellChecker
import hu.orajegyzet.ai.SpellWords
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Az ellenőrizendő szavak kártyája: egy szóra koppintva javítható vagy elfogadható (1.3.5). */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SuspectWordsCard(words: List<String>, notes: Map<String, String>, onPick: (String) -> Unit) {
    Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.tertiaryContainer)) {
        Column(Modifier.fillMaxWidth().padding(12.dp)) {
            Text("${words.size} szó ellenőrizendő", fontWeight = FontWeight.Medium,
                color = MaterialTheme.colorScheme.onTertiaryContainer)
            Text("Nincsenek benne a magyar szótárban: elírás, félrehallás vagy ritka név. Koppints rá a javításhoz.",
                fontSize = 12.sp, color = MaterialTheme.colorScheme.onTertiaryContainer)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                words.take(20).forEach { w -> AssistChip(onClick = { onPick(w) }, label = { Text(notes[w]?.let { "$w → $it" } ?: w) }) }
            }
            if (words.size > 20) Text("… és még ${words.size - 20}", fontSize = 12.sp,
                color = MaterialTheme.colorScheme.onTertiaryContainer)
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SuspectWordDialog(
    word: String, text: String, onReplace: (String) -> Unit, onAccept: () -> Unit, onDismiss: () -> Unit
) {
    val ctx = LocalContext.current
    var fixed by remember(word) { mutableStateOf(hu.orajegyzet.ai.SpellFix.notes(text)[word] ?: word) }
    val suggestions by produceState(emptyList<String>(), word) {
        value = withContext(Dispatchers.Default) { SpellChecker.suggestions(ctx, word) }
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("„$word”") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(markWords(AnnotatedString(SpellWords.sentenceOf(text, word)), setOf(word)), fontSize = 14.sp)
                if (suggestions.isNotEmpty()) FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    suggestions.forEach { s -> SuggestionChip(onClick = { fixed = s }, label = { Text(s) }) }
                }
                OutlinedTextField(fixed, { fixed = it }, label = { Text("Helyesen") }, singleLine = true,
                    modifier = Modifier.fillMaxWidth())
                TextButton(onClick = onAccept) { Text("Jó így, jegyezd meg") }
            }
        },
        confirmButton = {
            TextButton(onClick = { onReplace(fixed.trim()) }, enabled = fixed.isNotBlank() && fixed.trim() != word) { Text("Javítás") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Mégse") } }
    )
}
