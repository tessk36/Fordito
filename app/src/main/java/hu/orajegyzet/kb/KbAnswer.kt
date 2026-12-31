package hu.orajegyzet.kb

/** A kérdés-válasz tiszta része: utasítás, hivatkozások, ellenőrzés. Az idézetet mindig a program veszi a forrásból. */
object KbAnswer {
    const val NOT_FOUND = "NINCS BENNE"

    data class Result(val text: String, val sources: List<Chunk>, val found: Boolean, val warning: String? = null)

    fun prompt(question: String, parts: List<Chunk>, previous: String? = null): String = buildString {
        append("Az alábbi számozott részletekből válaszolj a kérdésre. Csak azt írd, ami a részletekben szerepel; a neveket, számokat és dátumokat ")
        append("pontosan vedd át. A kivételeket és feltételeket is írd le. Legfeljebb 3 rövid mondat, a végén szögletes zárójelben a felhasznált részlet ")
        append("száma, például [2]. Ha a részletekben nincs benne a válasz, csak ennyit írj: $NOT_FOUND\n")
        parts.forEachIndexed { i, c -> append("\n[${i + 1}] ${c.title}${if (c.section.isEmpty()) "" else ", ${c.section}"}:\n${c.text.trim()}\n") }
        if (previous != null) append("\nElőző kérdés: $previous\n")
        append("\nKérdés: $question")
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
            cited.isEmpty() -> "A Gemma nem jelölte meg a forrást, a legközelebbi részek láthatók."
            else -> null
        }
        return Result(text, used, true, warning)
    }
}
