package hu.orajegyzet.ai

/** A helyesírás-ellenőrzés tiszta logikája (1.3.5): mely szavakat nézzük meg, és hol vannak a szövegben. */
object SpellWords {
    private val WORD = Regex("(?<![\\p{L}\\p{Nd}])[\\p{L}]+(?:-[\\p{L}]+)*(?![\\p{L}\\p{Nd}])")

    /** A vizsgálandó szavak helyei. Kimarad: a számhoz kapcsolt rag (19-ig, 40%-os), a rövidítés és a kétbetűs töredék. */
    fun ranges(text: String): List<IntRange> = WORD.findAll(text).map { it.range }.filter { r ->
        val w = text.substring(r)
        val afterNumber = r.first >= 2 && text[r.first - 1] == '-' && !text[r.first - 2].isLetter()
        !afterNumber && w.length >= 3 && !(w.length <= 6 && w.all { it.isUpperCase() })
    }.toList()

    /** A saját szótár szava, ragozva is („Zorka” → „Zorkának” nem, „Szabó” → „Szabónak” igen). */
    fun inGlossary(word: String, glossary: List<String>): Boolean {
        val w = word.lowercase()
        return glossary.any { g -> w == g || (g.length >= 4 && w.startsWith(g) && w.length - g.length <= 5) }
    }

    fun glossaryWords(glossary: String): List<String> =
        glossary.split(Regex("[^\\p{L}-]+")).filter { it.length >= 3 }.map { it.lowercase() }

    /** Régies alakok, amelyeket a szótár elfogad, de mai leiratban szinte biztosan félrehallások. */
    val SUSPICIOUS = setOf("lejára")

    /** Egész szavas csere, minden előfordulásnál; a szó mögötti zárójeles javaslat is eltűnik. */
    fun replaceWord(text: String, wrong: String, right: String): String =
        Regex("(?<![\\p{L}\\p{Nd}])" + Regex.escape(wrong) + "(?![\\p{L}\\p{Nd}])(?: \\([\\p{L}][\\p{L} -]{0,40}\\?\\))?").replace(text) { right }

    private val OPENING = Regex("(?<![\\p{L}])(?<=^|[.!?…]\\s)(K[eé][zs]\\p{L}{1,6})(?=,?\\s+(?:a|az)\\s+(?:\\p{L}+\\s+){0,2}" +
        "(?:megbeszélés|értekezlet|egyeztetés|tárgyalás|ülés)\\p{L}*)")
    private val REAL = listOf("kezdj", "kezdem", "kezdi", "kezdt", "kezdő", "kezdet", "kezdhet", "kezdőd", "kezel", "kezes", "kész", "késett", "késik",
        "késle", "késő", "késve", "később", "kézi", "kézb")

    /** „Kézni a heti megbeszélést” → „Kezdjük …”: gyakori nyitómondat; csak mondat elején és megbeszélés előtt (1.4.5). */
    fun fixOpening(text: String): String = OPENING.replace(text) { m ->
        if (REAL.any { m.value.lowercase().startsWith(it) }) m.value else "Kezdjük"
    }

    /** A szó mondata, hogy látszódjon a szövegkörnyezet. */
    fun sentenceOf(text: String, word: String): String =
        text.split(Regex("(?<=[.!?])\\s+|\\n+")).firstOrNull { s -> ranges(s).any { s.substring(it) == word } }
            ?.replace("**", "")?.trim()?.take(220) ?: ""

    private val PREFIX = Regex("^\\s*(?:[*\\-•]\\s+)?(?:\\*\\*[^*]+\\*\\*:?\\s*)?")

    /** A sor eleji jelölés („* ”, „**Lényeg:** ”) és a szöveg külön: a jelölést nem bízzuk a modellre. */
    fun splitPrefix(line: String): Pair<String, String> {
        val p = PREFIX.find(line)?.value.orEmpty()
        return p to line.substring(p.length)
    }

    /** Az újraírt sor csak akkor jó, ha a számai és a nagybetűs szavai ugyanazok, és a hossza is hasonló. */
    fun sameFacts(old: String, new: String): Boolean {
        val numbers = { s: String -> Regex("\\d+").findAll(s).map { it.value }.toList() }
        val names = { s: String -> Regex("(?<=[\\p{L},] )\\p{Lu}\\p{Ll}+").findAll(s).map { it.value.take(5) }.toSet() }
        return '\n' !in new && numbers(old) == numbers(new) && names(old) == names(new) &&
            new.length in (old.length / 2)..(old.length * 3 / 2 + 10)
    }
}
