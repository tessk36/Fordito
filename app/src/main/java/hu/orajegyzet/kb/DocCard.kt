package hu.orajegyzet.kb

/** Az adatlap javaslata (1.5.2): a Gemma tölti ki, a program ellenőrzi, a felhasználó hagyja jóvá. */
data class DocCard(val title: String, val kind: String, val number: String, val date: String, val about: String, val topic: String) {
    companion object {
        val KINDS = listOf("jogszabály", "utasítás", "szabályzat", "kézikönyv", "segédlet", "tankönyv", "szerződés", "ajánlat", "kérelem", "jelentés", "kérdés", "egyéb")

        fun prompt(fileName: String, start: String, topics: List<String>): String =
            "Egy dokumentum elejét kapod. Töltsd ki az adatlapját pontosan ebben a hat sorban:\n" +
                "Cím: (rövid, beszédes cím a tárgyáról, legfeljebb 10 szó)\n" +
                "Típus: (egy ezek közül: ${KINDS.joinToString()})\n" +
                "Szám: (az irat saját száma, ahogy a szövegben áll, vagy nincs)\n" +
                "Dátum: (a kelte vagy benyújtása ÉÉÉÉ-HH-NN alakban, vagy nincs)\n" +
                "Tartalom: (egy rövid mondat)\n" +
                "Téma: (egy vagy két szó" + (if (topics.isEmpty()) "" else "; ha illik, ezek közül: ${topics.take(20).joinToString()}") + ")\n" +
                "Csak azt írd, ami a szövegben szerepel.\n\nFájlnév: $fileName\n\nSzöveg:\n$start"

        private val LAW = Regex("\\d+/\\d{4}\\.? ?\\([^)]{3,20}\\) ?[a-z]+ ?(rendelet|hatarozat)|\\d{4}\\. evi [ivxlcdm]+\\. (torveny|tv)|\\d{4}/\\d+ ?(/eu|\\(eu\\))|\\(eu\\) \\d{4}/\\d+")
        private val OWN_RULE = Regex("szabalyzat|utasitas|eljarasrend|kezikonyv|segedlet|tankonyv|jegyzokonyv|szerzodes")
        private val SECURITY = Regex("\\bibsz|informatikai biztonsagi szabalyzat|informaciobiztonsagi szabalyzat")

        /** A felhasználó szabályai (1.6.0): jogszabály nyilvános, IBSZ szigorúan belső, minden más belső. Bizonytalannál a szigorúbb. */
        fun level(title: String, fileName: String, start: String): Int {
            val head = KbSearch.fold("$title ${fileName.replace('_', ' ')} ${start.take(500)}").replace(Regex("\\s+"), " ")
            return when { SECURITY.containsMatchIn(head) -> 2; LAW.containsMatchIn(KbSearch.fold("$title ${start.take(300)}").replace(Regex("\\s+"), " ")) && !OWN_RULE.containsMatchIn(head) -> 0; else -> 1 }
        }

        private val MONTHS = listOf("jan", "feb", "marc", "apr", "maj", "jun", "jul", "aug", "szept", "okt", "nov", "dec")

        /** A szám és a dátum csak akkor marad meg, ha a szövegben is ott van. */
        fun read(answer: String, fileName: String, start: String): DocCard {
            fun field(n: String) = Regex("(?im)^\\W*$n\\s*:\\W*(.+)$").find(answer)?.groupValues?.get(1)?.replace("*", "")?.trim()
                ?.takeUnless { it.startsWith("(") || KbSearch.fold(it).trim('.', ' ') in listOf("nincs", "nincs megadva", "ismeretlen") }.orEmpty()
            val name = fileName.substringBeforeLast('.')
            val number = field("Szám").trimEnd('.', ' ').takeIf { it.any(Char::isDigit) && it.length <= 40 && it in start }.orEmpty()
            val kind = KbSearch.fold(field("Típus")).let { k -> KINDS.firstOrNull { k.startsWith(KbSearch.fold(it)) } } ?: guessKind(start)
            val topic = field("Téma").substringBefore(',').trim('.', ' ').takeIf { it.length in 2..30 && KbSearch.fold(it) != "egyeb" }.orEmpty()
            return DocCard(field("Cím").trimEnd('.').take(110).ifBlank { name }, kind, number, field("Dátum").take(10).takeIf { dateIn(it, start) }.orEmpty(),
                field("Tartalom").take(240), topic.replaceFirstChar(Char::uppercaseChar))
        }

        /** Gemma nélkül vagy hibánál: a fájlnév a cím, a típus a szövegből. */
        fun plain(fileName: String, start: String, title: String? = null) = DocCard(title?.take(110) ?: fileName.substringBeforeLast('.'), guessKind(start), "", "", "", "")

        private fun guessKind(start: String): String {
            val t = KbSearch.fold(start.take(600))
            return when {
                Regex("torveny|kormanyrendelet|\\brendelete?\\b").containsMatchIn(t) -> "jogszabály"
                "utasitas" in t -> "utasítás"; "szabalyzat" in t -> "szabályzat"; "kezikonyv" in t -> "kézikönyv"; "tankonyv" in t -> "tankönyv"; "segedlet" in t -> "segédlet"; "szerzodes" in t -> "szerződés"; "ajanlat" in t -> "ajánlat"
                else -> "egyéb"
            }
        }

        fun dateIn(iso: String, text: String): Boolean {
            val (y, m, d) = Regex("(\\d{4})-(\\d{2})-(\\d{2})").matchEntire(iso)?.destructured ?: return false
            val month = MONTHS.getOrNull(m.toInt() - 1) ?: return false
            return Regex("$y[.\\-/ ]+(?:0?${m.toInt()}[.\\-/ ]+|$month[a-z]*\\.? )0?${d.toInt()}(?!\\d)").containsMatchIn(KbSearch.fold(text))
        }
    }
}
