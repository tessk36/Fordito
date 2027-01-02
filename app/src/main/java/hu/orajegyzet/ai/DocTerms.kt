package hu.orajegyzet.ai

/**
 * Egy szabályozó azonosítható szavai az anonimizáláshoz (1.6.0): szervezetek, bevezetett rövidítések, iratszámok.
 * Csak javaslat: a táblát a felhasználó nézi át. A jogszabályok száma marad, mert nyilvános és az elemzéshez kell.
 */
object DocTerms {
    /** [sure] hamis, ha a felhasználónak érdemes megnéznie. */
    data class Found(val text: String, val kind: String, val sure: Boolean)

    private val HEADS = listOf("hivatal", "főosztály", "osztály", "igazgatóság", "főigazgatóság", "minisztérium", "intézet", "hatóság", "ügynökség", "egyetem", "bank", "központ", "parancsnokság", "kamara", "kft", "zrt", "nyrt", "bt")
    private val WORD = Regex("[\\p{L}\\d]+(?:-[\\p{L}\\d]+)*-?\\.?")
    private val LATER = Regex("\\((?:a |az )?(?:a )?továbbiakban(?: együtt| összefoglalóan)?:? ?([^()]{2,60})\\)")
    private val CAPS = Regex("(?<![\\p{L}\\d/-])\\p{Lu}[\\p{Lu}\\d]{1,11}(?![\\p{L}\\d])")
    private val NUMBER = Regex("(?<![\\d/])(?:\\d{1,6}/\\d{4}/\\p{Lu}[\\p{Lu}\\d]{1,7}|\\d{4,8}/\\d{4}(?!\\d|\\.? ?\\()(?:-\\d{1,3})?)")
    private val ARTICLE = setOf("a", "az", "ez", "egy", "és", "s", "valamint", "illetve", "továbbá")
    /** Köznyelvi és szakmai rövidítések, amelyek nem árulnak el semmit. */
    private val GENERIC = ("PDF SQL XML JSON CSV HTML HTTP HTTPS API URL USB RAM CPU GPU LAN WAN VPN SSL TLS SSH FTP DNS SMS GPS AI MI IT EU ÁFA SZJA GDPR TAJ PIN ID OK " +
        "ELN DDL DML DB OS VM BIOS JAVA LINUX WINDOWS ORACLE SLA KPI RFC ISO EN MSZ HU HUF EUR USD CD DVD PC NGM PM BM IM MK KSH II III IV VI VII VIII IX XI XII XIII XIV XV XVI XVII XVIII XIX XX").split(' ').toSet()

    private fun isHead(word: String): Boolean = word.trimEnd('.').lowercase().let { w -> HEADS.any { w == it || (it.length > 4 && w.endsWith(it)) } }
    /** A ragozott fejszó alapalakja („Hivatalnak” → „Hivatal”), vagy null. */
    private fun head(word: String): String? = if (word.endsWith(".")) word.takeIf(::isHead) else
        NameSuffix.split(word).map { it.first }.firstOrNull { isHead(it) && it.trimEnd('.').lowercase() !in setOf("kft", "zrt", "nyrt", "bt") } ?: word.takeIf(::isHead)

    fun find(text: String): List<Found> {
        val out = LinkedHashMap<String, Found>()
        fun put(t: String, kind: String, sure: Boolean) { val k = t.trim(' ', ',', ';', '„', '”', '"'); if (k.length >= 2 && out[k]?.sure != true) out[k] = Found(k, kind, sure || out[k]?.sure == true) }

        NUMBER.findAll(text).forEach { put(it.value, NameMask.ID, true) }
        for (line in text.lines()) organizations(line).forEach { put(it, NameMask.ORG, true) }
        for (m in LATER.findAll(text)) {
            val short = m.groupValues[1].trim().trim('„', '”', '"', ' ')
            if (!CAPS.matches(short) || short in GENERIC) continue
            put(short, NameMask.NAME, true)
            // „Informatikai Intézet (a továbbiakban: INIT)”: a teljes név is, ha tulajdonnév
            val before = text.substring(maxOf(0, m.range.first - 160), m.range.first).substringAfterLast('\n')
            val run = WORD.findAll(before).map { it.value }.toList().takeLastWhile { it[0].isUpperCase() || it in setOf("és") }.dropWhile { it.lowercase() in ARTICLE }
            if (run.size in 2..8 && before.trimEnd().endsWith(run.last())) put(run.joinToString(" "), NameMask.ORG, true)
        }
        for (line in text.lines()) {
            val letters = line.filter(Char::isLetter)
            // csupa nagybetűs címsor nem rövidítés
            if (letters.length > 12 && letters.count(Char::isUpperCase) > letters.length * 0.6) continue
            CAPS.findAll(line).map { it.value }.filter { it !in GENERIC && it.count(Char::isLetter) >= 2 && !(it.length == 2 && it[1].isDigit()) }.forEach { put(it, NameMask.NAME, false) }
        }
        return out.values.take(300)
    }

    /** „Nemzeti Adó- és Vámhivatal”, „Példa Nonprofit Kft.”, „Fejlesztési Főosztálynak”. */
    private fun organizations(line: String): List<String> {
        val w = WORD.findAll(line).toList(); val out = mutableListOf<String>()
        for (i in w.indices) {
            val raw = w[i].value; val dotted = raw.trimEnd('.').lowercase() in setOf("kft", "zrt", "nyrt", "bt")
            val h = if (dotted) raw else head(raw.trimEnd('.')) ?: continue
            var s = i
            while (s > 0 && i - s < 7 && line.substring(w[s - 1].range.last + 1, w[s].range.first) == " " && !w[s - 1].value.endsWith(".") &&
                (w[s - 1].value[0].isUpperCase() || (w[s - 1].value == "és" && s > 1 && (w[s - 2].value.endsWith("-") || w[s - 2].value[0].isUpperCase())))) s--
            while (s < i && w[s].value.lowercase() in ARTICLE) s++
            if (s < i && w[s].value[0].isUpperCase()) out += (w.subList(s, i).map { it.value } + h).joinToString(" ")
            // egyszavas: „Pénzügyminisztérium” igen, a puszta „Hivatal” nem
            else if (s == i && !dotted && h[0].isUpperCase() && HEADS.none { it == h.lowercase() } && h.length > 11) out += h
        }
        return out
    }
}
