package hu.orajegyzet.kb

/** A kinyert szöveg rendbetétele (1.5.3); a PDF-szabályok a Hangoskönyv-olvasóból valók. */
object TextClean {
    const val PAGE = '\u000C'
    private val NUMBER = Regex("^[-–— ]*(?:\\d{1,4}|\\d{1,4}\\s*[/.]\\s*\\d{0,4}|\\d{1,4}\\. oldal|[Oo]ldal:? ?\\d{1,4})[-–— ]*$")
    private val STARTS = Regex("^(?:\\(?\\d+(?:/[A-Z])?[.)]|\\(\\d+\\)|[a-z]\\)|[•●▪*–-] |§|\\d+(?:/[A-Z]+)?\\. ?§|[IVXLC]+\\.)")

    /** Oldalanként kapott PDF-szöveg: oldalszám és ismétlődő fejléc nélkül, feloldott elválasztással, összefűzött sorokkal. */
    fun pdf(pages: List<String>): String {
        val lines = pages.map { p -> p.lines().map { it.replace(Regex("[\\s\\u00A0]+"), " ").trim() }.filter { it.isNotEmpty() && !NUMBER.matches(it) } }
        fun key(s: String) = s.replace(Regex("\\d+"), "#")
        // fejléc és lábléc: ugyanaz a sor az oldalak legalább harmadán, az oldal szélén
        val edge = lines.flatMap { l -> (l.take(2) + l.takeLast(2)).map(::key).distinct() }.groupingBy { it }.eachCount()
        val repeated = edge.filterValues { it >= 3 && it * 3 >= pages.size }.keys
        val sorted = lines.flatten().map { it.length }.sorted()
        val usual = sorted.getOrElse(sorted.size * 3 / 4) { 60 }
        val out = StringBuilder()
        for ((i, page) in lines.withIndex()) {
            val kept = page.filterIndexed { k, s -> !((k < 2 || k >= page.size - 2) && key(s) in repeated) }
            if (kept.isEmpty()) continue
            out.append(PAGE).append(i + 1).append('\n')
            val buf = StringBuilder()
            fun flush() { if (buf.isNotEmpty()) out.append(buf).append('\n'); buf.clear() }
            var previous = ""
            for (s in kept) {
                val joins = buf.isNotEmpty() && previous.length > usual * 0.7 && !STARTS.containsMatchIn(s) && !Regex("[.!?:]$").containsMatchIn(previous)
                when {
                    buf.length > 1 && buf.endsWith("-") && buf[buf.length - 2].isLetter() && s[0].isLowerCase() -> { buf.setLength(buf.length - 1); buf.append(s) }
                    joins -> buf.append(' ').append(s)
                    else -> { flush(); buf.append(s) }
                }
                previous = s
            }
            flush()
        }
        return out.toString()
    }

    private val ENTITY = mapOf("amp" to "&", "lt" to "<", "gt" to ">", "quot" to "\"", "apos" to "'", "nbsp" to " ", "ndash" to "–", "mdash" to "—", "bdquo" to "„", "rdquo" to "”",
        "aacute" to "á", "eacute" to "é", "iacute" to "í", "oacute" to "ó", "ouml" to "ö", "uacute" to "ú", "uuml" to "ü", "Aacute" to "Á", "Eacute" to "É", "Ouml" to "Ö", "Uuml" to "Ü", "sect" to "§")

    private fun decode(s: String) = Regex("&(#x?[0-9a-fA-F]+|[a-zA-Z]+);").replace(s) { m ->
        val e = m.groupValues[1]
        when {
            e.startsWith("#x") || e.startsWith("#X") -> e.drop(2).toIntOrNull(16)?.let { String(Character.toChars(it)) }
            e.startsWith("#") -> e.drop(1).toIntOrNull()?.let { String(Character.toChars(it)) }
            else -> ENTITY[e]
        } ?: m.value
    }

    fun htmlTitle(html: String): String? = Regex("(?is)<title[^>]*>(.*?)</title>").find(html)?.groupValues?.get(1)?.let { decode(it).replace(Regex("\\s+"), " ").trim() }?.ifEmpty { null }

    /** Weboldal vagy Confluence-export szövege: címsorok, felsorolás, táblázatsorok megtartva. */
    fun html(html: String): String {
        var s = html.replace(Regex("(?is)<!--.*?-->|<(script|style|nav|noscript|svg|head|header|footer)\\b.*?</\\1>"), " ").replace(Regex("\\s+"), " ")
        s = Regex("(?i)<h([1-6])\\b[^>]*>").replace(s) { "\n" + "#".repeat(minOf(4, it.groupValues[1].toInt())) + " " }
        s = s.replace(Regex("(?i)</t[dh]>\\s*<t[dh]\\b[^>]*>"), " | ").replace(Regex("(?i)<li\\b[^>]*>"), "\n- ").replace(Regex("(?i)<br\\s*/?>|</?(p|div|tr|table|ul|ol|section|article|h[1-6]|blockquote)\\b[^>]*>"), "\n")
        return decode(s.replace(Regex("<[^>]+>"), "")).lines().map { it.replace(Regex("[ \\u00A0]+"), " ").trim() }.filter { it.isNotEmpty() && it != "-" }.joinToString("\n")
    }
}
