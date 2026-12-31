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
    private val EMPTY = Regex("^(-|–|nincs( adat| nyitott kérdés| kockázat| döntés| feladat| időpont| meg(adva|határoz).*)?|nem( volt)? (el)?hangzott.*)$")
    private val WHEN = Regex("\\d|hétfő|kedd|szerd|csütörtök|péntek|szombat|vasárnap|holnap|jövő|január|február|március|április|május|június|július|augusztus|szeptember|október|november|december")
    private val MISHEARD = Regex("(\\p{L}+r[óő]l [^.!?]{0,30}\\bnem )töltött")

    private fun isEmptyNote(s: String) = EMPTY.matches(s.trim(' ', '.').lowercase())

    /** „valamiről nem töltöttünk” = „nem döntöttünk” (gyakori Whisper-félrehallás); a leirat maga nem változik. */
    fun fixMishearings(text: String): String = MISHEARD.replace(text, "$1döntött")

    private val WHO = Regex("(?<!\\p{L})([Kk]i)(tartja|csinálja|viszi|hozza|írja|intézi|vezeti|rendeli|fizeti|készíti|mutatja|szervezi)(?=[^.!?]*[.!?]\\s+(?:Ezt|Azt|Még)[^.!?]*nem (?:tudjuk|tudom|dőlt))")

    /** A Gemmának szánt leirat: „és kitartja az előadást. Azt még nem tudjuk” → „és ki tartja …?”, és a vállalások mellett a beszélő neve (1.4.7). */
    fun prepare(text: String): String = Speakers.annotate(WHO.replace(fixMishearings(text.trim()), "$1 $2"))

    private val NOT_DECIDED = Regex("nem (?:született |hoztak )?dönt|későbbre halaszt|nincs döntés", RegexOption.IGNORE_CASE)
    private val EMPTY_QUESTION = Regex("visszatér|helyzetben|döntés|alkalommal", RegexOption.IGNORE_CASE)

    /** Utolsó simítás (1.4.7): harmadik személy, a „nem döntöttek” nem döntés, az értelmetlen kérdés kimarad. */
    fun polish(text: String, source: String): String {
        var out = text
        for (t in tasks(out)) out = out.replace(t.line, t.line.replace(t.task, Speakers.thirdPerson(t.task)))
        for (l in section(out, "Döntések")) if (NOT_DECIDED.containsMatchIn(l)) out = removeLine(out, l)
        val known = WORD.findAll(source.lowercase()).map { it.value }.toList()
        for (l in section(out, "Nyitott kérdések")) {
            val subject = Regex("Melyik (\\p{L}{4,})").find(l)?.groupValues?.get(1)
            if (EMPTY_QUESTION.containsMatchIn(l) || (subject != null && known.none { it.startsWith(subject.lowercase().take(6)) })) out = removeLine(out, l)
        }
        return language(dropEmptySections(out), source)
    }

    private fun dropEmptySections(text: String): String {
        val lines = text.lines()
        return lines.filterIndexed { i, l ->
            val h = HEADER.find(l)
            h == null || h.groupValues[2].isNotBlank() || (i + 1 < lines.size && lines.drop(i + 1).firstOrNull { it.isNotBlank() }?.let { HEADER.find(it) == null } == true)
        }.joinToString("\n")
    }

    private fun body(text: String, title: String): List<String> {
        val inline = text.lines().firstNotNullOfOrNull { l -> HEADER.find(l)?.takeIf { it.groupValues[1].trim(' ', ':').equals(title, true) }?.groupValues?.get(2)?.trim()?.ifBlank { null } }
        return listOfNotNull(inline) + section(text, title).map { it.trim().removePrefix("*").removePrefix("-").trim() }
    }

    /** Vezetői összefoglaló az ellenőrzött összefoglalóból, új modellfutás nélkül. */
    fun executive(text: String): String = buildList {
        add("**Lényeg:** " + body(text, "Lényeg").joinToString(" "))
        add("**Döntések:**"); addAll(body(text, "Döntések").ifEmpty { listOf("nem született döntés") }.map { "* $it" })
        add("**Kockázatok, nyitott kérdések:**")
        addAll((body(text, "Kockázatok") + body(text, "Nyitott kérdések")).ifEmpty { listOf("nincs") }.map { "* $it" })
        body(text, "Következő megbeszélés").takeIf { it.isNotEmpty() }?.let { add("**Következő megbeszélés:** " + it.joinToString(" ")) }
    }.joinToString("\n")

    /** A jegyzőkönyv szövege a modellé, de a határozat, a felelős és a nyitott kérdés az ellenőrzött összefoglalóból jön. */
    fun minutes(model: String, checked: String): String {
        val cut = model.lines().indexOfFirst { l -> HEADER.find(l)?.groupValues?.get(1)?.let { it.startsWith("Határozat", true) || it.startsWith("Felelős", true) } == true }
        val head = if (cut < 0) model.trim() else model.lines().take(cut).joinToString("\n").trim()
        return buildList {
            add(head)
            add("**Határozatok:**"); addAll(body(checked, "Döntések").mapIndexed { i, d -> "${i + 1}. $d" }.ifEmpty { listOf("nem született határozat") })
            add("**Felelősök és határidők:**")
            addAll(tasks(checked).map { t ->
                val due = t.line.substringAfterLast(" – ", "").trim().ifBlank { "nincs határidő" }
                "* ${t.person}: ${t.task.trim()} – $due"
            })
            body(checked, "Nyitott kérdések").takeIf { it.isNotEmpty() }?.let { q -> add("**Nyitott kérdések:**"); addAll(q.map { "* $it" }) }
            body(checked, "Következő megbeszélés").takeIf { it.isNotEmpty() }?.let { add("**Következő megbeszélés:** " + it.joinToString(" ")) }
        }.joinToString("\n")
    }

    private class Section(val title: String, val inline: String, val lines: MutableList<String>)

    private fun stems(s: String) = WORD.findAll(s.lowercase()).map { it.value }.filter { it.length >= 3 }.map { it.take(5) }.toSet()

    private fun same(a: String, b: String): Boolean {
        val x = stems(a); val y = stems(b)
        val small = minOf(x.size, y.size)
        return small > 0 && x.count { it in y } >= small * 0.7
    }

    /** Ugyanaz a feladat két embernél (1.4.1): gyakran átadott munka, ahol a régi felelős is bent maradt. */
    data class Duplicate(val lineA: String, val personA: String, val lineB: String, val personB: String, val task: String)

    fun duplicateTasks(text: String): List<Duplicate> {
        val tasks = section(text, "Feladatok").mapNotNull { l ->
            BULLET.find(l)?.groupValues?.get(1)?.let { b -> PERSON.find(b) }?.let { Triple(l, it.groupValues[1], it.groupValues[2]) }
        }
        val out = mutableListOf<Duplicate>()
        for (i in tasks.indices) for (j in i + 1 until tasks.size) {
            val (la, pa, ta) = tasks[i]; val (lb, pb, tb) = tasks[j]
            val x = stems(ta); val y = stems(tb)
            if (pa != pb && x.isNotEmpty() && x.count { it in y } >= maxOf(x.size, y.size) * 0.8)
                out += Duplicate(la, pa, lb, pb, ta.substringBefore(" – "))
        }
        return out
    }

    data class Task(val line: String, val person: String, val task: String)

    fun tasks(text: String): List<Task> = section(text, "Feladatok").mapNotNull { l ->
        BULLET.find(l)?.groupValues?.get(1)?.let { b -> PERSON.find(b) }
            ?.let { Task(l, it.groupValues[1], it.groupValues[2].substringBefore(" – ")) }
    }

    /** Teendő-táblázat az ellenőrzött feladatokból (1.4.4): csak az kerül bele, aminek van felelőse. */
    fun actionTable(text: String): String {
        val rows = tasks(text)
        if (rows.isEmpty()) return "A szövegben nem hangzott el teendő."
        return "| # | Feladat | Felelős | Határidő |\n|---|---|---|---|\n" + rows.mapIndexed { i, t ->
            val due = t.line.substringAfterLast(" – ", "").trim().trimEnd('.').ifBlank { "nincs megadva" }
            "| ${i + 1} | ${t.task.trim().trimEnd('.').replace("|", "/")} | ${t.person} | $due |"
        }.joinToString("\n")
    }

    private val HANDOVER = Regex("átves|átváll|átad|helyett", RegexOption.IGNORE_CASE)

    /** Mondatok, amelyekben egy munka másik emberhez kerülhet, a szövegkörnyezetükkel (1.4.2). */
    fun handovers(source: String): List<Pair<String, String>> {
        val s = source.split(Regex("(?<=[.!?])\\s+")).filter { it.isNotBlank() }
        return s.indices.filter { HANDOVER.containsMatchIn(s[it]) }
            .map { s[it] to s.subList(maxOf(0, it - 5), minOf(s.size, it + 3)).joinToString(" ") }
    }

    /** Kimondott átadás: a mondat, az új felelős, és a megelőző mondatok a legközelebbitől visszafelé. */
    data class Handover(val sentence: String, val owner: String, val before: List<String>)

    private val TAKES = Regex("átves|átváll", RegexOption.IGNORE_CASE)
    private val FROM_HIM = Regex("(?<!\\p{L})(tőle|helyette)(?!\\p{L})", RegexOption.IGNORE_CASE)

    /** „… ezért ezt átveszi tőle Fekete Ádám”: a mondat maga megnevezi, kihez kerül a munka (1.4.4). */
    fun statedHandovers(source: String, names: Collection<String>): List<Handover> {
        val s = source.split(Regex("(?<=[.!?])\\s+")).filter { it.isNotBlank() }
        return s.indices.mapNotNull { i ->
            if (!TAKES.containsMatchIn(s[i]) || !FROM_HIM.containsMatchIn(s[i])) return@mapNotNull null
            val owner = names.filter { it in s[i] }.singleOrNull() ?: return@mapNotNull null
            Handover(s[i], owner, listOf(s[i]) + s.subList(maxOf(0, i - 4), i).reversed())
        }
    }

    /** Az átadott feladat sora: a legközelebbi korábbi mondaté, amely a régi felelőst és a feladatát is említi. */
    fun taskHandedOver(text: String, h: Handover): Task? {
        val all = tasks(text).filter { it.person != h.owner }
        for (b in h.before) all.firstOrNull { t -> t.person in b && mentions(b, t.task) }?.let { return it }
        return null
    }

    /** A „feladat | régi | új” válaszból az új felelős teljes neve; null, ha nem volt átadás. */
    fun newOwner(answer: String, names: Collection<String>): String? {
        val who = answer.lines().first().split('|').takeIf { it.size == 3 }?.get(2)?.trim()?.trim('.') ?: return null
        return names.firstOrNull { it.equals(who, true) }
            ?: names.filter { n -> n.split(' ').any { it.equals(who, true) } }.singleOrNull()
    }

    /** Szóba került-e a feladat a részletben (a tartalmas szavai nagyobb részével)? */
    fun mentions(context: String, task: String): Boolean {
        val t = stems(task).map { it.take(4) }; val c = stems(context).map { it.take(4) }.toSet()
        return t.isNotEmpty() && t.count { it in c } * 2 >= t.size
    }

    /** A feladat átírása az új felelősre; ha nála már szerepel, a régi sor törlődik. */
    fun reassign(text: String, task: Task, owner: String, note: Boolean = false): String {
        val old = task.task.trim().trimEnd('.')
        val moved = task.line.replaceFirst(task.person, owner)
            .let { if (note && old.isNotEmpty()) it.replaceFirst(old, "$old (${task.person} helyett)") else it }
        val own = tasks(text).firstOrNull { it.person == owner && same(it.task, task.task) }
        // ha az új felelős sorából hiányzik a határidő, a régi sor marad meg az új névvel
        if (own != null && (" – " in own.line || " – " !in task.line)) return removeLine(text, task.line)
        val base = if (own != null) removeLine(text, own.line) else text
        return base.lines().joinToString("\n") { if (it == task.line) moved else it }
    }

    private fun section(text: String, title: String): List<String> {
        val lines = text.lines()
        val start = lines.indexOfFirst { HEADER.find(it)?.groupValues?.get(1)?.trim(' ', ':').equals(title, true) && BULLET.find(it) == null }
        if (start < 0) return emptyList()
        return lines.drop(start + 1).takeWhile { it.isBlank() || BULLET.find(it) != null || HEADER.find(it) == null }.filter { it.isNotBlank() }
    }

    /** Ugyanaz a vállalás más szavakkal: azonos határidő és közös tárgy („ajánlat” – „árajánlat”) (1.4.8). */
    fun sameJob(t: Task, c: Speakers.Commitment): Boolean {
        val due = c.line.substringAfterLast(" – ", "").lowercase()
        if (due.isEmpty() || due.take(6) !in t.line.lowercase()) return false
        val long = { s: String -> WORD.findAll(s.lowercase()).map { it.value }.filter { it.length >= 5 }.map { it.take(maxOf(5, it.length - 2)) }.toList() }
        val a = long(t.task); val b = long(c.line.substringAfter(": ").substringBeforeLast(" – "))
        return a.any { x -> b.any { y -> x in y || y in x } }
    }

    private val PLANNED = Regex("(\\d+-(?:[aáeé]n|j[aáeé]n)) tartogat(?:ott)?(?!\\p{L})")

    /** A modell két gyakori nyelvi botlása (1.4.8): „vendégkel” a leiratban „vendéggel”; „március 18-án tartogatott” → „lesz”. */
    fun language(text: String, source: String): String {
        val withEnding = WORD.findAll(source).map { it.value }.filter { it.length >= 6 && (it.endsWith("al") || it.endsWith("el")) }.toSet()
        val fixed = WORD.replace(text) { m ->
            val w = m.value
            if (w.length < 6 || w in withEnding || !(w.endsWith("al") || w.endsWith("el"))) w
            else withEnding.firstOrNull { it.length == w.length && it.dropLast(3) == w.dropLast(3) && it.takeLast(2) == w.takeLast(2) } ?: w
        }
        return PLANNED.replace(fixed, "$1 lesz")
    }

    fun addTask(text: String, line: String): String {
        val last = tasks(text).lastOrNull() ?: return text
        return text.lines().flatMap { if (it == last.line) listOf(it, line) else listOf(it) }.joinToString("\n")
    }

    fun removeLine(text: String, line: String): String {
        val lines = text.lines().toMutableList(); lines.remove(line); return lines.joinToString("\n")
    }

    private val UNDECIDED = Regex("(még|azt|viszont) (még )?nem tudjuk|nem (tudunk )?dönt|ne dönts|dűlőre|nyitva hagy|visszatérünk rá|meglátjuk", RegexOption.IGNORE_CASE)

    /** A leirat eldöntetlenséget kimondó mondatai a szövegkörnyezetükkel: (mondat, részlet). */
    fun undecided(source: String): List<Pair<String, String>> {
        val s = source.split(Regex("(?<=[.!?])\\s+")).filter { it.isNotBlank() }
        return s.indices.filter { UNDECIDED.containsMatchIn(s[it]) }
            .map { s[it] to s.subList(maxOf(0, it - 5), minOf(s.size, it + 2)).joinToString(" ") }
    }

    private val FILLER = setOf("legye", "melyi", "vegyü", "kell", "dönte", "milye", "hogya", "honna", "lesz", "egy", "még", "fog", "vagy", "mikor")

    /** Hozzáadja a kérdést a nyitott kérdésekhez, ha a tárgya még nem szerepel ott. */
    fun addQuestion(text: String, question: String): String {
        val q = question.trim()
        if (!q.endsWith('?') || '\n' in q || q.length !in 8..140) return text
        val topic = stems(q) - FILLER
        if (topic.isEmpty()) return text
        val existing = section(text, "Nyitott kérdések").map { stems(it) }
        val lines = text.lines().toMutableList()
        val near = { t: String, e: Set<String> -> e.any { it.take(4) == t.take(4) } }
        // ugyanarról szól egy meglévő: a célzottan kérdezett változat a pontosabb, az marad
        section(text, "Nyitott kérdések").firstOrNull { l -> stems(l).let { e -> topic.all { near(it, e) } } }?.let { old ->
            lines[lines.indexOf(old)] = "* $q"
            return lines.joinToString("\n")
        }
        if (existing.any { e -> topic.count { near(it, e) } * 2 >= topic.size }) return text
        val at = lines.indexOfFirst { HEADER.find(it)?.groupValues?.get(1)?.trim(' ', ':').equals("Nyitott kérdések", true) }
        if (at >= 0) lines.add(at + 1, "* $q") else {
            val next = lines.indexOfFirst { it.trimStart().startsWith("**Következő megbeszélés") }.let { if (it < 0) lines.size else it }
            lines.addAll(next, listOf("**Nyitott kérdések:**", "* $q"))
        }
        return lines.joinToString("\n")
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
            val body = iterator.next().let { BULLET.find(it)?.groupValues?.get(1) ?: it.trim() }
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
            val next = s.title.startsWith("Következő megbeszélés", true)
            val junk = { t: String -> isEmptyNote(t) || (next && WHEN.find(t.lowercase()) == null) }
            s.lines.removeAll { l -> junk(BULLET.find(l)?.groupValues?.get(1) ?: l) }
            val inline = s.inline.takeUnless { junk(it) }.orEmpty()
            if (inline.isBlank() && s.lines.isEmpty()) continue
            out += "**${s.title}:**" + (if (inline.isNotBlank()) " $inline" else "")
            out += s.lines
        }
        return out.joinToString("\n")
    }
}
