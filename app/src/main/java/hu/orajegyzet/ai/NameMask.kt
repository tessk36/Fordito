package hu.orajegyzet.ai

/** Magyar toldalékok nevekhez (1.5.9): „Kovács Anna” + „-val” → „Kovács Annával”, és vissza. */
object NameSuffix {
    private const val VOWELS = "aáeéiíoóöőuúüű"
    private val DIGRAPHS = listOf("dzs", "sz", "zs", "cs", "gy", "ly", "ny", "ty", "dz")
    /** Kötött alakú toldalékok; a párok közül az első a mély, a második a magas hangrendű. */
    private val PAIRS = listOf("nak" to "nek", "ban" to "ben", "ba" to "be", "ból" to "ből", "ra" to "re", "ról" to "ről", "tól" to "től", "nál" to "nél")
    private val FIXED = listOf("ként", "ig", "ért")

    private enum class Harmony { BACK, FRONT, ROUND }

    private fun harmony(name: String): Harmony {
        val v = name.substringAfterLast(' ').lowercase().filter { it in VOWELS }
        for (c in v.reversed()) when (c) { 'a', 'á', 'o', 'ó', 'u', 'ú' -> return Harmony.BACK; 'e', 'ö', 'ő', 'ü', 'ű' -> return if (v.last() in "öőüű") Harmony.ROUND else Harmony.FRONT }
        return Harmony.FRONT
    }

    private fun stretched(name: String) = when (name.last()) { 'a' -> name.dropLast(1) + "á"; 'e' -> name.dropLast(1) + "é"; else -> name }

    /** A [suffix] a családja bármelyik alakja lehet („nek”, „gyel”, „et”); ismeretlen toldalék kötőjellel marad. */
    fun attach(name: String, suffix: String): String {
        if (suffix.isEmpty()) return name
        val h = harmony(name); val back = h == Harmony.BACK; val s = stretched(name); val vowel = name.last().lowercaseChar() in VOWELS
        if (suffix == "é") return s + "é"
        if (suffix.startsWith("ék")) {
            val rest = suffix.drop(2)
            return when { rest.isEmpty() -> s + "ék"; rest == "at" || rest == "et" -> s + "éket".let { if (back) "ékat" else it }; else -> attachTo(s + "ék", rest, back, false, h) ?: "$name-$suffix" }
        }
        return attachTo(s, suffix, back, vowel, h) ?: "$name-$suffix"
    }

    private fun attachTo(s: String, suffix: String, back: Boolean, vowel: Boolean, h: Harmony): String? {
        PAIRS.firstOrNull { suffix == it.first || suffix == it.second }?.let { return s + if (back) it.first else it.second }
        if (suffix in FIXED) return s + suffix
        if (suffix in listOf("hoz", "hez", "höz")) return s + when (h) { Harmony.BACK -> "hoz"; Harmony.ROUND -> "höz"; else -> "hez" }
        if (Regex("[^$VOWELS]{1,3}[ae]l").matches(suffix)) {
            val end = if (back) "al" else "el"
            if (vowel) return s + "v" + end
            val low = s.lowercase()
            val d = DIGRAPHS.firstOrNull { low.endsWith(it) }
            return if (d != null) s.dropLast(d.length) + d[0] + d + end else s + (if (low.takeLast(2).let { it.length == 2 && it[0] == it[1] }) "" else low.last().toString()) + end
        }
        if (Regex("[aáoeéö]?t").matches(suffix)) return when {
            vowel -> s + "t"
            Regex(".*(l|r|n|ny|ly|j|s|sz|z|zs)").matches(s.lowercase()) && !Regex(".*[^$VOWELS](l|r|n|j|z)").matches(s.lowercase()) -> s + "t"
            else -> s + when (h) { Harmony.BACK -> "ot"; Harmony.ROUND -> "öt"; else -> "et" }
        }
        if (Regex("[oeö]?n").matches(suffix)) return s + if (vowel) "n" else when (h) { Harmony.BACK -> "on"; Harmony.ROUND -> "ön"; else -> "en" }
        return null
    }

    private val ENDS = (PAIRS.flatMap { listOf(it.first, it.second) } + FIXED + listOf("hoz", "hez", "höz", "val", "vel", "ot", "et", "öt", "at", "t", "on", "en", "ön", "n", "é", "ék", "ékat", "éket"))
        .sortedByDescending { it.length }

    /** A ragozott szó lehetséges töve és toldaléka; a ragozatlan alak az első. */
    fun split(word: String): Sequence<Pair<String, String>> = sequence {
        yield(word to "")
        suspend fun SequenceScope<Pair<String, String>>.stems(stem: String, suffix: String) {
            if (stem.length < 2) return
            when (stem.last()) { 'á' -> yield(stem.dropLast(1) + "a" to suffix); 'é' -> yield(stem.dropLast(1) + "e" to suffix) }
            yield(stem to suffix)
        }
        for (e in ENDS) if (word.length > e.length + 1 && word.endsWith(e)) {
            val stem = word.dropLast(e.length)
            stems(stem, e)
            if (stem.endsWith("ék") && !e.startsWith("é")) stems(stem.dropLast(2), "ék$e")
        }
        if (word.endsWith("al") || word.endsWith("el")) {
            val b = word.dropLast(2); val v = "v" + word.takeLast(2)
            if (b.length > 3 && b.last() == b[b.length - 2]) { stems(b.dropLast(1), v); stems(b, v) }
            DIGRAPHS.firstOrNull { b.length > it.length + 2 && b.endsWith(it[0] + it) }?.let { stems(b.dropLast(it.length + 1) + it, v) }
        }
    }
}

/**
 * Nevek elrejtése a Gemini elől (1.5.9). Minden kérés új példányt kap: [hide] a küldendő szövegben jelekre cseréli a neveket,
 * e-mail-címeket, telefonszámokat és azonosítókat, [restore] a válaszban visszaírja. Nem teljes névtelenítés.
 */
class NameMask(private val lists: Lists, private val extra: List<String> = emptyList(),
               /** Az [extra] elemeinek fajtája, ha ismert. */ private val kinds: Map<String, String> = emptyMap(),
               /** Amit a felhasználó szerint nem kell elrejteni. */ private val keep: Set<String> = emptySet()) {
    /** [common]: gyakori köznyelvi szavak, hogy a mondatkezdő „Tegnap Anna” ne legyen teljes név. */
    class Lists(val first: Set<String>, val last: Set<String>, val common: Set<String>)

    private val tokens = LinkedHashMap<String, String>()          // eredeti → jel
    private val originals = HashMap<String, String>()             // jel → eredeti
    private val counts = HashMap<String, Int>()
    val replaced: Map<String, String> get() = tokens

    private fun token(kind: String, original: String): String = tokens.getOrPut(original) {
        val n = (counts[kind] ?: 0) + 1; counts[kind] = n
        "$kind$n".also { originals[it] = original }
    }

    private class Word(val range: IntRange, val text: String) { val upper = text[0].isUpperCase() }
    private class Hit(val range: IntRange, val name: String, val suffix: String)

    fun hide(text: String): String {
        var t = text
        // előbb a tábla: „2032/2026/ABC” egyben maradjon
        t = replace(t, listed(t))
        for ((kind, r) in PATTERNS) t = r.replace(t) { token(kind, it.value) }
        val w = WORD.findAll(t).map { Word(it.range, it.value) }.toList()
        val full = mutableListOf<Hit>(); val single = mutableListOf<Hit>()
        val gap = { a: Int, b: Int -> t.substring(w[a].range.last + 1, w[b].range.first).let { it == " " || it == "_" } }
        var i = 0
        while (i < w.size) {
            val own = first(w[i])
            if (own == null) { i++; continue }
            // „Kovács Anna Mária”: a további keresztnév is a név része
            var end = i; var hit: Pair<String, String> = own
            while (hit.second.isEmpty() && end + 1 < w.size && gap(end, end + 1)) { hit = first(w[end + 1]) ?: break; end++ }
            var start = i
            while (start > 0 && i - start < 2 && gap(start - 1, start) && surname(t, w[start - 1], sure = i - start == 0)) start--
            val head = (start until end).joinToString(" ") { w[it].text }
            val name = (if (head.isEmpty()) "" else "$head ") + hit.first
            val range = w[start].range.first..w[end].range.last
            if (start < i) full += Hit(range, name, hit.second)
            // „John Smith”, „Anna Kovács”: a családnév hátul áll
            else if (hit.second.isEmpty() && end + 1 < w.size && gap(end, end + 1) && last(w[end + 1]) != null) {
                val l = last(w[end + 1])!!; end++
                full += Hit(range.first..w[end].range.last, "$name ${l.first}", l.second)
            } else if (!(starts(t, range.first) && w[i].text.lowercase() in lists.common && own.second.isNotEmpty())) single += Hit(range, name, hit.second)
            i = end + 1
        }
        val people = (full.map { it.name } + tokens.keys.filter { ' ' in it && '@' !in it }).distinct()
        val taken = (full + single).flatMap { it.range }.toHashSet()
        // családnév egyedül: „Kovács úr”, „Kovácsné”
        for ((k, x) in w.withIndex()) if (x.upper && x.range.first !in taken) {
            val l = last(x) ?: continue
            val known = people.any { it.substringBefore(' ') == l.first }
            val next = w.getOrNull(k + 1)?.takeIf { gap(k, k + 1) }
            if (known || next?.text?.let { SIR.matches(it) } == true || (!starts(t, x.range.first) && next?.upper != true)) single += Hit(x.range, l.first, l.second)
        }
        val all = full + single.map { s -> Hit(s.range, owner(s.name, people) ?: s.name, s.suffix) }
        return replace(t, all.filter { it.name !in keep }.map { Triple(it.range, token(PERSON, it.name), it.suffix) })
    }

    /** Ugyanaz az ember-e, mint a szövegben szereplő egyetlen teljes név. */
    private fun owner(name: String, people: List<String>): String? =
        people.filter { p -> p.split(' ').let { it.first() == name || it.last() == name } }.singleOrNull() ?: Speakers.fullName(name, people)

    private fun replace(t: String, hits: List<Triple<IntRange, String, String>>): String {
        val sb = StringBuilder(t)
        hits.sortedByDescending { it.first.first }.forEach { (r, tok, suffix) -> sb.replace(r.first, r.last + 1, tok + if (suffix.isEmpty()) "" else "-$suffix") }
        return sb.toString()
    }

    /** A felhasználó saját listája; a ragozott alakot is felismeri. */
    private fun listed(t: String): List<Triple<IntRange, String, String>> {
        val out = mutableListOf<Triple<IntRange, String, String>>()
        for (e in extra.map { it.trim() }.filter { it.length >= 2 }.distinct().sortedByDescending { it.length }) {
            val stem = Regex.escape(e.dropLast(1)) + when (e.last()) { 'a' -> "[aá]"; 'e' -> "[eé]"; else -> Regex.escape(e.takeLast(1)) }
            for (m in Regex("(?<![\\p{L}\\d])$stem(-?)(\\p{Ll}{0,6})(?![\\p{L}\\d])").findAll(t)) {
                if (out.any { it.first.first <= m.range.last && m.range.first <= it.first.last }) continue
                val form = m.value.replace("-", ""); val plain = e.replace("-", "")
                val suffix = if (m.groupValues[2].isEmpty()) "" else if (m.groupValues[1] == "-") m.groupValues[2]
                    else NameSuffix.split(form).firstOrNull { it.first == plain }?.second ?: continue
                val person = e.split(' ').let { p -> p.size > 1 && p.any { it in lists.first } }
                out += Triple(m.range, token(kinds[e] ?: if (person) PERSON else NAME, e), suffix)
            }
        }
        return out
    }

    private fun first(w: Word) = if (!w.upper) null else NameSuffix.split(w.text).firstOrNull { it.first in lists.first }
    private fun last(w: Word) = if (!w.upper) null else NameSuffix.split(w.text).firstOrNull { base(it.first) in lists.last }
    /** „Kovácsné” és „Kiss-Nagy” is családnév. */
    private fun base(s: String) = s.substringBefore('-').let { if (it.endsWith("né") && it.length > 4) it.dropLast(2) else it }

    private fun starts(t: String, at: Int): Boolean = t.substring(0, at).trimEnd(' ', '"', '„', '*', '-', '•', '(').let { it.isEmpty() || it.last() in ".!?:\n" }

    /** Lehet-e a keresztnév előtti szó családnév; bizonytalannál inkább elrejtjük. */
    private fun surname(t: String, w: Word, sure: Boolean): Boolean = w.upper && w.text.length > 1 && !TOKEN.matches(w.text) && w.text !in TITLES &&
        (base(w.text) in lists.last || (sure && w.text.lowercase() !in lists.common))

    /** A válaszban lévő jelek visszaírása, a mondathoz illő toldalékkal. */
    fun restore(text: String): String = TOKEN.replace(text) { m ->
        val (kind, n, suffix) = m.destructured
        val original = originals[kind.uppercase() + n]
        when {
            original == null -> if (kind.uppercase() in NAMES) "ismeretlen név" + (if (suffix.isEmpty()) "" else "-$suffix") else m.value
            // „INIT-nek”, „Kft.-vel”: betűszó és rövidítés után kötőjel marad
            kind.uppercase() in NAMES && original.last().isLowerCase() -> NameSuffix.attach(original, suffix)
            else -> original + if (suffix.isEmpty()) "" else "-$suffix"
        }
    }

    companion object {
        const val PERSON = "SZEMÉLY"
        const val NAME = "NÉV"
        const val ORG = "SZERVEZET"
        const val ID = "AZONOSÍTÓ"
        private val NAMES = listOf(PERSON, NAME, ORG)
        const val RULE = " A szövegben a SZEMÉLY1, SZERVEZET1, NÉV1, EMAIL1, TELEFON1, AZONOSÍTÓ1 alakú jelek valódi neveket és adatokat helyettesítenek. " +
            "Pontosan így, a számukkal együtt írd őket, a toldalékot kötőjellel tedd hozzá (SZEMÉLY1-nek). Ne találgasd, kit jelölnek."
        private val TITLES = setOf("Dr", "Prof", "Ifj", "Id", "Özv", "Kedves", "Tisztelt", "Szent")
        private val SIR = Regex("úr\\p{L}*|asszony\\p{L}*|doktor\\p{L}*")
        private val WORD = Regex("\\p{L}+(?:-\\p{Lu}\\p{L}+)*\\d*")
        private val TOKEN = Regex("(?<!\\p{L})(SZEMÉLY|SZERVEZET|NÉV|EMAIL|TELEFON|AZONOSÍTÓ|Személy|Szervezet|Név|Email|Telefon|Azonosító)[ _]?(\\d+)(?:-?(\\p{Ll}{1,8}))?(?![\\p{L}\\d])")
        private const val D = "(?<![\\d\\p{L}])"
        private val PATTERNS = listOf(
            "EMAIL" to Regex("[\\p{L}\\d._%+-]+@[\\p{L}\\d-]+(?:\\.[\\p{L}\\d-]+)+"),
            // IBAN, bankszámlaszám, adószám, adóazonosító, TAJ-szám, személyi igazolvány, rendszám
            "AZONOSÍTÓ" to Regex("${D}(?:HU\\d{2}(?: ?\\d{4}){6}|\\d{8}-\\d{8}(?:-\\d{8})?|\\d{8}-\\d-\\d{2}|8\\d{9}|\\d{3}[ -]\\d{3}[ -]\\d{3}|\\d{6}[A-Z]{2}|[A-Z]{3}-\\d{3}|[A-Z]{2}[ -]?[A-Z]{2}-\\d{3})(?![\\d\\p{L}]|-\\d)"),
            "TELEFON" to Regex("(?<![\\d\\p{L}])(?:\\+36|06)[ /-]?\\(?\\d{1,2}\\)?[ /-]?\\d{3}[ -]?\\d{2}[ -]?\\d{1,2}(?!\\d)")
        )
    }
}
