package hu.orajegyzet.ai

/**
 * A „Különböző típusú összefoglaló” gombok stílusai (1.1.1).
 * Mindegyik saját, egyértelmű szerkezetet ír elő, és ugyanezt kapja a Gemini és a Gemma is,
 * így a típusok ténylegesen különböznek.
 */
object SummaryStyles {

    enum class Style(val label: String) {
        EXECUTIVE("Vezetői"),
        MINUTES("Jegyzőkönyv"),
        ACTIONS("Teendők"),
        DETAILED("Részletes jegyzet")
    }

    fun fromLabel(label: String): Style = when (label) {
        "Vezetői" -> Style.EXECUTIVE
        "Jegyzőkönyv" -> Style.MINUTES
        "Teendők" -> Style.ACTIONS
        else -> Style.DETAILED
    }

    const val SYSTEM =
        "Magyar nyelvű hivatali asszisztens vagy. Kizárólag a kapott szövegben szereplő tényeket használod, " +
            "nem találsz ki nevet, dátumot vagy számot. Pontosan a kért szerkezetben válaszolsz, " +
            "markdown formázással, bevezető és záró megjegyzés nélkül."

    private const val RULES =
        "\n\nSzabályok: kizárólag a szövegben szereplő tényeket használd; ne találj ki nevet, dátumot vagy számot. " +
            "A neveket, dátumokat, időpontokat és összegeket pontosan vedd át; a felelőst mindig névvel írd. " +
            "Ha egy időpont módosult, az újat add meg. Rövid, egyszerű, nyelvtanilag hibátlan magyar mondatokat írj. " +
            "A leirat gépi: az értelmetlen vagy félbeszakadt szavakat ne vedd át, " +
            "a nyilvánvalóan félrehallott szót a mondat értelme szerint javítsd. " +
            "Magyarul válaszolj, bevezető és záró megjegyzés nélkül, pontosan a megadott szerkezetben."

    /**
     * A felvételek alapértelmezett összefoglalója. 1.3.2: mintapéldával, mert a kis E2B csak így sorolja fel
     * megbízhatóan minden ember feladatát (valódi modellel mérve: tools/modellproba.py a modellproba ágon).
     */
    private const val EXAMPLE = """
Példa. Ha a szöveg ez: „A kerti ünnepség esőnap miatt június 9-re került át. Pál Rita keddig megrendeli a sátrat. Bíró Ádám hetente locsol. Félek, hogy a sátor nem érkezik meg időben, és akkor bent kell ülnünk. Zenekart is hívnánk, de erről még nem döntöttünk.”, akkor a válasz:
**Lényeg:** A kerti ünnepség az eső miatt június 9-re került át. Szó volt még az előkészületekről és a zenekarról.
**Feladatok:**
* Pál Rita: megrendeli a sátrat – keddig
* Bíró Ádám: locsol – hetente
**Döntések:**
* Az ünnepség az eső miatt június 9-én lesz.
**Kockázatok:**
* Ha a sátor nem érkezik meg időben, bent kell ülni.
**Nyitott kérdések:**
* Hívjanak-e zenekart az ünnepségre?
A példa adatait ne használd fel.
"""

    const val DEFAULT = """Készíts emlékeztetőt a megbeszélés leiratából, ezzel a szerkezettel:
**Lényeg:** egy-két gördülékeny mondat: milyen témákról volt szó, és mi a legfontosabb eredmény.
**Feladatok:** minden sor egy ember és a vállalása, határidővel, harmadik személyben („megírja”, „beszél”). Mindenki szerepeljen, aki vállalt valamit. Ha valaki átveszi más feladatát, csak az új felelős szerepeljen, a régi ne. Módosult határidőnél csak az új szerepeljen.
**Döntések:** amiben megállapodtak, vagy ami megváltozott, az okával. A személyes feladatokat ide ne írd.
**Kockázatok:** ami ezután gondot vagy késést okozhat. Ez még csak lehetőség: feltételesen írd („ha …, akkor …”, „… lehet”), az elhangzott szavakkal. A döntéseket itt ne ismételd meg.
**Nyitott kérdések:** minden, amiről azt mondták, hogy még nem döntöttek, nem tudják, vagy később térnek vissza rá. Ez ide kerül, nem a kockázatokhoz. Magát az eldöntendő kérdést írd le, a tárgyát megnevezve („Legyen-e …?”, „Melyik …?”), ne azt, hogy megállapodtak-e.
**Következő megbeszélés:** csak akkor, ha elhangzott az időpontja.
$EXAMPLE
Szabályok: csak a szövegben szereplő tényeket írd le, a neveket, dátumokat és összegeket pontosan. Csak létező, hétköznapi magyar szavakat használj, lehetőleg a szövegben elhangzottakat. Rövid, egyszerű, természetes mondatokat írj, igével: „a festék késik”, ne „a festék késése okán”. A félrehallott szót az értelme szerint javítsd, a felvételről és a tesztelésről szóló beszélgetést hagyd ki. Ha egy részhez nincs adat, hagyd ki a részt. Ne írj bevezetőt."""

    fun ownerPrompt(source: String, task: String, a: String, b: String): String =
        "Leirat:\n$source\n\nKérdés: a megbeszélés végén kinek a feladata ez: „$task”?\n1. $a\n2. $b\n3. mindkettőjüké\nCsak a számot írd le."

    fun handoverPrompt(sentence: String, context: String): String =
        "Részlet egy megbeszélésből: „$context”\n\nÁtvette-e valaki más feladatát ebben a mondatban: „$sentence”? Ha nem egy ember " +
            "munkája kerül át egy másik emberhez, csak ennyit írj: nincs\n" +
            "Ha igen, egyetlen sort írj így: feladat | régi felelős teljes neve | új felelős teljes neve"

    fun openQuestionPrompt(sentence: String, context: String): String =
        "Részlet egy megbeszélésből: „$context”\n\nEbben a mondatban valami eldöntetlen maradt: „$sentence” Írd le egyetlen rövid " +
            "kérdésként, miről kell később dönteni. A kérdés a dologról szóljon, ne a döntésről: a „döntés” és a „visszatér” szót ne használd. " +
            "Ha két lehetőség közül kell választani, mindkettőt írd le („Felújítsuk a régit, vagy vegyünk újat?”, „Legyen-e …?”, „Ki …?”). " +
            "Csak a részletben elhangzott dolgokat használd. Csak a kérdést írd le."

    fun rewritePrompt(line: String, bad: List<String>, source: String): String {
        // csak a sorhoz tartozó mondatok kellenek, különben a modell új tényeket venne át
        val stems = Regex("[\\p{L}\\p{Nd}]{4,}").findAll(line.lowercase()).map { it.value.take(5) }.toSet()
        val context = source.split(Regex("(?<=[.!?])\\s+")).map { s ->
            s to Regex("[\\p{L}\\p{Nd}]{4,}").findAll(s.lowercase()).count { it.value.take(5) in stems }
        }.filter { it.second > 0 }.sortedByDescending { it.second }.take(3).joinToString(" ") { it.first }
        return "Ebben a sorban hibás szó van: ${bad.joinToString(", ") { "„$it”" }}. Írd le újra a sort helyes, egyszerű " +
            "magyarsággal. A jelentés, a nevek, a számok és a dátumok maradjanak. Csak az új sort írd le." +
            "\n\nEredeti szöveg: $context\n\nJavítandó sor: $line"
    }

    /** Az utasítás a mintapélda nélkül: a példa nevei a válaszban kitaláltnak számítanak. */
    fun withoutExample(instruction: String): String = instruction.replace(EXAMPLE, "\n")

    fun instruction(style: Style): String = when (style) {
        Style.EXECUTIVE -> """
            Vezetői összefoglalót írj, legfeljebb 150 szóban, pontosan ezzel a szerkezettel:
            **Lényeg:** 1–2 mondat a megbeszélés céljáról és eredményéről.
            **Döntések:** felsorolás (ha nincs: „nem született döntés”).
            **Kockázatok, nyitott kérdések:** legfeljebb 3 pont (ha nincs: „nincs”).
            **Következő lépés:** egyetlen mondat.
            Ne részletezd a vitát, és ne sorold fel az apró feladatokat.
        """.trimIndent() + RULES

        Style.MINUTES -> """
            Hivatalos jegyzőkönyvet írj, pontosan ezzel a szerkezettel:
            **Tárgy:** egy sor.
            **Résztvevők:** csak akik a szövegben név szerint szerepelnek (ha nincs: „nem rögzített”).
            **Napirendi pontok:** számozott lista.
            **Elhangzottak:** napirendi pontonként, rövid, egyszerű mondatokban, harmadik személyben. Ami ezután lesz, azt jövő vagy jelen időben írd („a találkozó május 3-án lesz”, „Nagy Éva péntekig elküldi”), ne múlt időben. A lehetőség maradjon feltételes („ha …, akkor …”). Lehetőleg a szövegben elhangzott szavakat használd.
            **Határozatok:** számozott lista (ha nincs: „nem született határozat”).
            **Felelősök és határidők:** lista „feladat – felelős – határidő” formában.
            Részletes legyen: ne vond össze a napirendi pontokat.
        """.trimIndent() + RULES

        Style.ACTIONS -> """
            KIZÁRÓLAG a teendőket gyűjtsd ki, összefoglaló szöveg nélkül, ebben a táblázatban:
            | # | Feladat | Felelős | Határidő |
            |---|---|---|---|
            Ha a felelős vagy a határidő nem hangzott el, írd: „nincs megadva”.
            Ha a szövegben nincs teendő, csak ennyit írj: „A szövegben nem hangzott el teendő.”
        """.trimIndent() + RULES

        Style.DETAILED -> """
            Részletes jegyzetet készíts: témakörönként „##” alcím, alatta felsorolásban a lényeges
            állítások, adatok, példák és érvek. A végén: **Kulcsfogalmak:** vesszővel elválasztva.
            Harmadik személyben írj. A lehetőség maradjon feltételes („ha …, akkor …”). Lehetőleg a szövegben elhangzott szavakat használd.
            Ne rövidíts: minden érdemi témát vegyél fel, a sorrend kövesse az elhangzottakat.
        """.trimIndent() + RULES
    }

    /** Leirat-blokkok tényeinek kigyűjtése (map-lépés), hogy a végső stílus minden adatot megkapjon. */
    const val BLOCK_FACTS_PROMPT =
        "Gyűjtsd ki az alábbi leirat-részlet minden érdemi tényét tömör pontokban: témák, elhangzott állítások, " +
            "döntések, feladatok felelőssel és határidővel. Csak a szövegben szereplő tényeket használd, magyarul."
}
