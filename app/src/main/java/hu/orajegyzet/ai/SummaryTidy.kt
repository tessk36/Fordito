package hu.orajegyzet.ai

/**
 * Az alapértelmezett összefoglaló utólagos rendezése (1.3.1). A kis modell a vállalásokat gyakran a döntések
 * közé is beírja, vagy csak oda. Itt a „Név …” kezdetű döntés a feladatokhoz kerül, a kettőzött kimarad,
 * és az üres részek címe eltűnik. Tény nem vész el, és új szöveg nem keletkezik.
 */
object SummaryTidy {
    private val HEADER = Regex("^\\s*(?:#+\\s*)?\\*\\*(.+?):?\\*\\*:?\\s*(.*)$")
    private val BULLET = Regex("^\\s*[*\\-•]\\s+(.*)$")
    private val PERSON = Regex("^(\\p{Lu}\\p{Ll}+ \\p{Lu}\\p{Ll}+)(?::|\\s)\\s*(.+)$")
    private val WORD = Regex("[\\p{L}\\p{Nd}]+")
    private val EMPTY = setOf("nincs", "nincs adat", "nincs megadva", "nem hangzott el", "-", "–")

    private class Section(val title: String, val inline: String, val lines: MutableList<String>)

    private fun stems(s: String) = WORD.findAll(s.lowercase()).map { it.value }.filter { it.length >= 3 }.map { it.take(5) }.toSet()

    private fun same(a: String, b: String): Boolean {
        val x = stems(a); val y = stems(b)
        val small = minOf(x.size, y.size)
        return small > 0 && x.count { it in y } >= small * 0.7
    }

    fun tidy(text: String): String {
        val pre = mutableListOf<String>()
        val sections = mutableListOf<Section>()
        for (line in text.lines()) {
            val h = HEADER.find(line)
            if (h != null && BULLET.find(line) == null) sections += Section(h.groupValues[1].trim(' ', ':'), h.groupValues[2].trim(), mutableListOf())
            else if (line.isNotBlank()) (sections.lastOrNull()?.lines ?: pre) += line.trimEnd()
        }
        val decisions = sections.firstOrNull { it.title.equals("Döntések", true) } ?: return text
        var tasks = sections.firstOrNull { it.title.equals("Feladatok", true) }
        val iterator = decisions.lines.iterator()
        while (iterator.hasNext()) {
            val body = BULLET.find(iterator.next())?.groupValues?.get(1) ?: continue
            val m = PERSON.find(body) ?: continue
            if (tasks == null) {
                tasks = Section("Feladatok", "", mutableListOf())
                sections.add(sections.indexOf(decisions) + 1, tasks)
            }
            if (tasks.lines.none { m.groupValues[1] in it && same(it, body) })
                tasks.lines += "* ${m.groupValues[1]}: ${m.groupValues[2]}"
            iterator.remove()
        }
        val out = pre.toMutableList()
        for (s in sections) {
            s.lines.removeAll { l -> (BULLET.find(l)?.groupValues?.get(1) ?: l).trim(' ', '.').lowercase() in EMPTY }
            val inline = s.inline.takeUnless { it.trim(' ', '.').lowercase() in EMPTY }.orEmpty()
            if (inline.isBlank() && s.lines.isEmpty()) continue
            out += "**${s.title}:**" + (if (inline.isNotBlank()) " $inline" else "")
            out += s.lines
        }
        return out.joinToString("\n")
    }
}
