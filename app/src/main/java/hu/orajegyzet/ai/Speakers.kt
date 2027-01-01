package hu.orajegyzet.ai

/**
 * Ki vállalta? (1.4.7) A leiratban nincs jelölve a beszélő, ezért a „Jó, kérek egy ajánlatot péntekig” gazdátlan. Ha előtte
 * valakit megszólítottak („Dani, mi a helyzet?”), a válasz az övé: a Gemmának szánt szövegbe odaírjuk a teljes nevét.
 */
object Speakers {
    private val SPLIT = Regex("(?<=[.!?])\\s+")
    private val REPLY = Regex("^(Jó|Igen|Persze|Rendben|Oké|Megoldom|Természetesen|Vállalom)(?=[ ,.!])")
    private const val VERBS = "kér|ír|rendel|küld|hoz|intéz|beszél|készít|csinál|hív|foglal|vállal|ellenőriz|néz|vesz|visz|ad|szervez|egyeztet|" +
        "jelez|állít|dolgoz|javít|frissít|telepít|szerez|keres|gyűjt|számol|fizet|tesz"
    private const val PREFIX = "(?:meg|el|le|fel|be|ki|át|össze|utána|oda|vissza|végig|elő)?"
    val FIRST = Regex("(?<!\\p{L})($PREFIX(?:$VERBS))(ok|ek|ök|om|em|öm)(?!\\p{L})", RegexOption.IGNORE_CASE)
    private val NICK = mapOf("laci" to "lászló", "pisti" to "istván", "zoli" to "zoltán", "feri" to "ferenc", "józsi" to "józsef", "jani" to "jános",
        "gyuri" to "györgy", "zsuzsi" to "zsuzsanna", "kati" to "katalin", "erzsi" to "erzsébet", "bandi" to "andrás", "sanyi" to "sándor",
        "ági" to "ágnes", "pali" to "pál", "peti" to "péter", "juli" to "júlia", "gabi" to "gábor", "tomi" to "tamás", "lali" to "lajos")

    private fun plain(s: String) = s.lowercase().map { "aeiooouuu".getOrNull("áéíóöőúüű".indexOf(it)) ?: it }.joinToString("")

    /** Megszólítás → teljes név; csak ha pontosan egy jelenlévőre illik. */
    internal fun fullName(call: String, names: List<String>): String? = names.filter { n ->
        val first = n.substringAfterLast(' ')
        first == call || NICK[call.lowercase()] == first.lowercase() ||
            (call.length in 3..5 && call.last() in "iy" && plain(first).startsWith(plain(call).dropLast(1)))
    }.singleOrNull()

    private fun addressed(sentence: String, names: List<String>): String? {
        val s = sentence.replace(Regex("^(Köszönöm|Köszi|Jó|Rendben|Akkor|És),? "), "")
        val head = Regex("^(\\p{Lu}\\p{Ll}+)(?=[,.!]| [^.!]*\\?)").find(s)?.value ?: Regex("(?:, )(\\p{Lu}\\p{Ll}+)[!?.]$").find(s)?.groupValues?.get(1)
        return head?.let { fullName(it, names) }
    }

    fun annotate(text: String): String {
        val names = SpellFix.names(text)
        if (names.size < 2) return text
        var called: String? = null
        return text.split(SPLIT).joinToString(" ") { s ->
            val own = REPLY.containsMatchIn(s) && FIRST.containsMatchIn(s) && names.none { it in s }
            val out = if (own && called != null) "${s.trimEnd('.', '!')} – mondta $called." else s
            addressed(s, names)?.let { called = it }
            out
        }
    }

    data class Commitment(val person: String, val sentence: String, val line: String)

    private val SAID = Regex("^(.*) – mondta (\\p{Lu}\\p{Ll}+ \\p{Lu}\\p{Ll}+)\\.$")
    private val DUE = Regex("(?<!\\p{L})(minden \\p{L}+|(?:január|február|március|április|május|június|július|augusztus|szeptember|október|november|december) \\d+\\S*|" +
        "(?:jövő )?\\p{L}{3,}ig|holnap)(?=[ ,]|$)", RegexOption.IGNORE_CASE)

    /** A megszólításból azonosított vállalások, kész feladatsorként. */
    fun commitments(prepared: String): List<Commitment> = prepared.split(SPLIT).mapNotNull { s ->
        val (said, person) = SAID.find(s)?.destructured ?: return@mapNotNull null
        val due = DUE.find(said)?.value
        val what = thirdPerson((if (due != null) said.replaceFirst(due, "") else said).replace(REPLY, "").replace(Regex("(?<!\\p{L})én(?!\\p{L})"), ""))
            .replace(Regex("\\s+"), " ").trim(' ', ',')
        if (what.split(' ').size < 3) null else Commitment(person, said, "* $person: $what" + (due?.let { " – $it" } ?: ""))
    }

    /** „foglalom le” → „foglalja le”, „kérek” → „kér”: a feladat harmadik személyben áll. */
    fun thirdPerson(task: String): String = FIRST.replace(task) { m ->
        val (stem, end) = m.destructured
        when (end.lowercase()) {
            "ok", "ek", "ök" -> stem
            "om" -> if (stem.last() in "sz") stem + stem.last() + "a" else stem + "ja"
            else -> stem + "i"
        }
    }
}
