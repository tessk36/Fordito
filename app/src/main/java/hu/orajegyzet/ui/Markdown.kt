package hu.orajegyzet.ui

import androidx.compose.foundation.layout.*
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** Rendes, ikonos vissza-gomb a címsorokhoz. */
@Composable
fun BackButton(onBack: () -> Unit) {
    IconButton(onClick = onBack) {
        Icon(
            painter = painterResource(hu.orajegyzet.R.drawable.ic_back),
            contentDescription = "Vissza"
        )
    }
}

/**
 * Könnyű markdown-megjelenítő: címsorok (#, ##, ###), félkövér (**szöveg**),
 * felsorolás (* vagy -), egyszerű táblázat (| a | b |). Nem teljes markdown,
 * de a jegyzetekhez bőven elég.
 */
@Composable
fun MarkdownText(md: String, modifier: Modifier = Modifier, marked: Set<String> = emptySet()) {
    Column(modifier) {
        md.lines().forEach { raw ->
            val line = raw.trimEnd()
            val trimmed = line.trimStart()
            when {
                line.isBlank() -> Spacer(Modifier.height(6.dp))
                isTableSeparator(trimmed) -> Unit
                trimmed.startsWith("|") -> {
                    val cells = tableCells(trimmed)
                    val header = md.lines().map { it.trim() }.let { all ->
                        val i = all.indexOf(trimmed)
                        i >= 0 && i + 1 < all.size && isTableSeparator(all[i + 1])
                    }
                    Row(Modifier.fillMaxWidth().padding(vertical = 2.dp)) {
                        cells.forEachIndexed { idx, c ->
                            Text(
                                markWords(parseInline(c), marked),
                                fontSize = 13.sp,
                                fontWeight = if (header) FontWeight.Bold else FontWeight.Normal,
                                modifier = Modifier.weight(if (idx == 0 && c.length <= 3) 0.4f else 1f).padding(end = 6.dp)
                            )
                        }
                    }
                }
                trimmed.startsWith("### ") -> Text(
                    markWords(parseInline(trimmed.removePrefix("### ")), marked),
                    fontWeight = FontWeight.SemiBold, fontSize = 15.sp,
                    modifier = Modifier.padding(top = 6.dp, bottom = 2.dp)
                )
                trimmed.startsWith("## ") -> Text(
                    markWords(parseInline(trimmed.removePrefix("## ")), marked),
                    fontWeight = FontWeight.Bold, fontSize = 17.sp,
                    modifier = Modifier.padding(top = 8.dp, bottom = 2.dp)
                )
                trimmed.startsWith("# ") -> Text(
                    markWords(parseInline(trimmed.removePrefix("# ")), marked),
                    fontWeight = FontWeight.Bold, fontSize = 19.sp,
                    modifier = Modifier.padding(top = 8.dp, bottom = 4.dp)
                )
                trimmed.startsWith("* ") || trimmed.startsWith("- ") -> {
                    val indent = line.length - trimmed.length
                    val content = trimmed.removePrefix("* ").removePrefix("- ")
                    Row(Modifier.padding(start = (8 + indent * 4).dp, top = 1.dp, bottom = 1.dp)) {
                        Text("•  ")
                        Text(markWords(parseInline(content), marked))
                    }
                }
                else -> Text(markWords(parseInline(line), marked), modifier = Modifier.padding(vertical = 1.dp))
            }
        }
    }
}

/** Markdown-táblázat elválasztósora, pl. |---|:---:|. */
internal fun isTableSeparator(line: String): Boolean =
    line.startsWith("|") && line.contains("-") && line.all { it == '|' || it == '-' || it == ':' || it == ' ' }

/** Egy táblázatsor cellái (a szélső | jelek nélkül). */
internal fun tableCells(line: String): List<String> =
    line.trim().removePrefix("|").removeSuffix("|").split("|").map { it.trim() }

/**
 * Gyanús (a szótárban nem szereplő) szavak kiemelése (1.3.5): borostyán háttér, dőlt betű, aláhúzás.
 * Három jel együtt, hogy színtévesztők és sötét módban is látszódjon.
 */
internal fun markWords(text: AnnotatedString, marked: Set<String>): AnnotatedString {
    if (marked.isEmpty()) return text
    val b = AnnotatedString.Builder(text)
    hu.orajegyzet.ai.SpellWords.ranges(text.text).filter { text.text.substring(it) in marked }
        .forEach { b.addStyle(SUSPECT, it.first, it.last + 1) }
    return b.toAnnotatedString()
}

private val SUSPECT = SpanStyle(
    color = androidx.compose.ui.graphics.Color(0xFF5D3A00),
    background = androidx.compose.ui.graphics.Color(0xFFFFE08A),
    fontStyle = androidx.compose.ui.text.font.FontStyle.Italic,
    textDecoration = androidx.compose.ui.text.style.TextDecoration.Underline
)

private fun parseInline(s: String): AnnotatedString = buildAnnotatedString {
    var i = 0
    while (i < s.length) {
        val start = s.indexOf("**", i)
        if (start < 0) { append(s.substring(i)); break }
        append(s.substring(i, start))
        val end = s.indexOf("**", start + 2)
        if (end < 0) { append(s.substring(start)); break }
        pushStyle(SpanStyle(fontWeight = FontWeight.Bold))
        append(s.substring(start + 2, end))
        pop()
        i = end + 2
    }
}
