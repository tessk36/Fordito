package hu.orajegyzet.kb

/** A kérdés-válasz tiszta része: utasítás, hivatkozások, ellenőrzés. Az idézetet mindig a program veszi a forrásból. */
object KbAnswer {
    const val NOT_FOUND = "NINCS BENNE"

    data class Result(val text: String, val sources: List<Chunk>, val found: Boolean, val warning: String? = null)

    /**
     * Iratoknál (1.5.10), ha a kérdezett esetre nincs külön szabály, a legközelebbit kérjük. Mérés a Gemma E4B-vel, 21 kérdéssel: a régi
     * utasítás két megválaszolható kérdésre írta, hogy nincs benne, az új egyre sem; jegyzeteknél viszont a régi volt teljesebb.
     */
    fun prompt(question: String, parts: List<Chunk>, previous: String? = null, cloud: Boolean = false): String = buildString {
        val rules = parts.count { !it.docId.startsWith("n") } * 2 > parts.size
        append("Az alábbi számozott részletekből válaszolj a kérdésre. Csak azt írd, ami a részletekben szerepel; a neveket, számokat és dátumokat ")
        append("pontosan vedd át. A kivételeket és feltételeket is írd le. ")
        append(if (cloud) "Először egy-két mondatban a lényeg, utána ha kell, legfeljebb 6 rövid pont. Minden állítás végén szögletes zárójelben a felhasznált részlet "
            else "Legfeljebb ${if (rules) 4 else 3} rövid mondat, a végén szögletes zárójelben a felhasznált részlet ")
        append("száma, például [2]. ")
        if (rules) append("Ha a kérdezett esetre nincs külön szabály, de a részletek egy hasonló esetet szabályoznak, ezt mondd ki, és írd le " +
            (if (cloud) "az összes hasonló esetet és a köztük lévő különbséget" else "a hasonló esetet") + ": „Erre nincs külön szabály. A legközelebbi: …” " +
            "Ha a részletek nem a kérdés tárgyáról szólnak, csak ennyit írj: $NOT_FOUND\n")
        else append("Ha a részletekben nincs benne a válasz, csak ennyit írj: $NOT_FOUND\n")
        parts.forEachIndexed { i, c -> append("\n[${i + 1}] ${c.title}${if (c.section.isEmpty()) "" else ", ${c.section}"}:\n${c.text.trim()}\n") }
        if (previous != null) append("\nElőző kérdés: $previous\n")
        append("\nKérdés: $question")
    }

    private val DOC_WORDS = setOf("doksi", "doksib", "dokume", "irat", "iratba", "fajl", "fajlba", "anyag", "anyagb")

    /** „Mi van a 01440 doksiban”: ha a kérdés egyetlen dokumentumot nevez meg, annak azonosítója (1.5.2). */
    fun namedDoc(question: String, docs: Map<String, String>): String? {
        val q = KbSearch.tokens(question).toSet()
        val hit = docs.mapValues { (_, name) -> KbSearch.tokens(name).toSet() }.filterValues { n -> n.isNotEmpty() && (n.any { t -> t.length >= 4 && t.any(Char::isDigit) && t.toIntOrNull() !in 1990..2040 && t in q } || q.containsAll(n)) }
        return hit.keys.singleOrNull()
    }

    /** A dokumentum nevén kívül maradt-e valódi kérdés. */
    fun isOverviewOf(question: String, name: String): Boolean {
        val n = KbSearch.tokens(name).toSet()
        return isOverview(question) || KbSearch.tokens(question).all { it in n || it in DOC_WORDS }
    }

    private val OVERVIEW = Regex("mirol szol|mi van ben|mi ez|mit tartalmaz|tartalm(a|at)( |$)|foglald ossze|osszefoglal|milyen (temak|fejezetek|reszek)|lenyege")

    private val EVERYTHING = Regex("((mondj|mondjal|mesel[jt]) (el )?|irj (le )?)?mindent?( (erdekel|tudni akarok|rola|errol))?")

    /** Az egész anyagra vonatkozó kérdés („mi van benne?”), amelyre a kulcsszavas kereső nem tud mit találni (1.5.1). */
    fun isOverview(question: String): Boolean {
        val q = KbSearch.fold(question).replace(Regex("[^a-z0-9 ]"), " ").trim()
        if (EVERYTHING.matches(q)) return true
        return KbSearch.tokens(q).isEmpty() || (OVERVIEW.containsMatchIn(q) && KbSearch.tokens(q).size <= 3)
    }

    /** Az elejéből több, a többi részből egyenletesen egy-egy kezdő darab, hogy a teljes anyag beleférjen. */
    fun overviewPrompt(question: String, parts: List<Chunk>, budget: Int = 7_000): String {
        val head = parts.take(2); val rest = parts.drop(2)
        val left = budget - head.sumOf { it.text.length }
        val step = maxOf(1, (rest.size * 140 + left - 1) / maxOf(1, left))
        val chosen = rest.filterIndexed { i, _ -> i % step == 0 }
        val each = (left / maxOf(1, chosen.size)).coerceIn(100, 600)
        val body = head.map { it.section to it.text } + chosen.map { it.section to it.text.take(each) }
        return "Egy dokumentum elejét és a többi részének a kezdetét kapod. Írd le röviden, miről szól: egy mondat az egészről, utána legfeljebb 6 pont a fő " +
            "témákról, a szövegben szereplő szavakkal. Csak azt írd, ami itt olvasható; ne értékeld, és számot csak pontosan vegyél át.\n\nCím: ${parts.first().title}\n\n" +
            body.joinToString("\n") { (s, t) -> (if (s.isEmpty()) "" else "$s: ") + t.replace('\n', ' ').trim() } + "\n\nKérdés: $question"
    }

    fun readOverview(answer: String, parts: List<Chunk>): Result {
        val a = answer.replace("**", "").trim()
        val known = Regex("\\d+").findAll(parts.joinToString(" ") { "${it.title} ${it.section} ${it.text}" }).map { it.value }.toSet()
        val strange = Regex("(?m)^\\s*\\d+[.)]\\s").replace(a, "").let { t -> Regex("\\d+").findAll(t).map { it.value }.filter { it !in known }.distinct().toList() }
        return Result("$a\n\n(Áttekintés: a dokumentum elejéből és a részek kezdetéből készült, a részletekre kérdezz rá külön.)", emptyList(), true,
            if (strange.isEmpty()) null else "Olyan szám van benne (${strange.joinToString()}), amely a forrásban nem szerepel.")
    }

    /** „Kik voltak ott? Kik voltak ott?” → egyszer: a diktálás néha többször is beírja ugyanazt (1.5.4). */
    fun withoutRepeats(text: String): String {
        val words = text.trim().split(Regex("\\s+"))
        fun key(w: String) = KbSearch.fold(w).filter { it.isLetterOrDigit() }
        val k = words.map(::key)
        for (n in 2..words.size / 2) if (words.size % n == 0 && k.indices.all { k[it] == k[it % n] }) return words.take(n).joinToString(" ")
        return text.trim()
    }

    private val CITE = Regex("\\[(\\d{1,2}(?:\\s*,\\s*\\d{1,2})*)\\]")

    fun read(answer: String, parts: List<Chunk>): Result {
        val a = answer.replace("**", "").trim()
        val cited = CITE.findAll(a).flatMap { it.groupValues[1].split(',') }.mapNotNull { it.trim().toIntOrNull()?.minus(1) }
            .filter { it in parts.indices }.distinct().toList()
        if (a.isBlank() || KbSearch.fold(a).startsWith(KbSearch.fold(NOT_FOUND)))
            return if (cited.isEmpty()) Result("Ebben az anyagban nem találtam erről szóló részt.", emptyList(), false)
            else Result("Egyértelmű választ nem találtam, de ezek a részek foglalkoznak vele:", cited.map { parts[it] }, false)
        val used = cited.map { parts[it] }.ifEmpty { parts.take(2) }
        val text = CITE.replace(a) { m ->
            m.groupValues[1].split(',').mapNotNull { n -> cited.indexOf((n.trim().toIntOrNull() ?: 0) - 1).takeIf { it >= 0 }?.plus(1) }
                .takeIf { it.isNotEmpty() }?.joinToString(", ", "[", "]") ?: ""
        }.trim()
        val known = Regex("\\d+").findAll(parts.joinToString(" ") { "${it.section} ${it.text}" }).map { it.value }.toSet()
        val strange = Regex("\\d+").findAll(CITE.replace(a, "")).map { it.value }.filter { it !in known }.distinct().toList()
        val warning = when {
            strange.isNotEmpty() -> "A válaszban olyan szám van (${strange.joinToString()}), amely a forrásban nem szerepel. Az idézetet vedd alapul."
            cited.isEmpty() -> "A válasz nem jelölte meg a forrást, a legközelebbi részek láthatók."
            else -> null
        }
        return Result(text, used, true, warning)
    }
}
