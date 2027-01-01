package hu.orajegyzet.ai

import org.junit.Assert.*
import org.junit.Test
import java.io.File

/** Nevek elrejtése a Gemini elől (1.5.9). */
class Release159Test {
    private fun lines(f: String) = listOf("src/main/assets", "app/src/main/assets").map { File(it, f) }.first { it.exists() }.readLines().filter { it.isNotBlank() }
    private val lists = NameMask.Lists(lines("names/first.txt").toSet(), lines("names/last.txt").toSet(), lines("spell/gyakori.txt").take(3000).toSet())
    private fun mask(vararg extra: String) = NameMask(lists, extra.toList())

    @Test fun namesLeaveAsMarks() {
        val m = mask()
        val out = m.hide("Jelen van Barta László, Fekete Ádám és Kerekes Anna. Fekete Ádámnak szólok, Annával holnap beszélek. Kovács úr nem jött. Tegnap Anna hívott.")
        for (n in listOf("Barta", "László", "Fekete", "Ádám", "Kerekes", "Anna", "Anná", "Kovács")) assertFalse("$n: $out", n in out)
        assertTrue(out, "Tegnap SZEMÉLY3 hívott" in out); assertTrue(out, "SZEMÉLY2-nak szólok, SZEMÉLY3-val holnap" in out)
        assertEquals("Fekete Ádámnak és Kerekes Annával, Barta Lászlóhoz, ismeretlen név", m.restore("SZEMÉLY2-nek és SZEMÉLY3-mal, Személy 1-hez, SZEMÉLY9"))
    }

    @Test fun contactsAndNumbersLeaveAsMarks() {
        val t = "Írj a kovacs.anna@pelda.hu címre, hívd a +36 30 123 4567 vagy 06-20/765-4321 számot. Adószám: 12345678-2-42, TAJ: 123 456 789, számla: 11773016-01234567-00000000, rendszám: ABC-123 és AA BB-123."
        val m = mask(); val out = m.hide(t)
        assertFalse(out, Regex("\\d{3}").containsMatchIn(out)); assertFalse(out, "@" in out)
        assertEquals(t, m.restore(out))
    }

    @Test fun ordinaryTextStays() {
        for (t in listOf("Az 56/2014. (XII. 31.) NGM rendelet 12. §-a szerint 2026-12-17-ig kell benyújtani, 1 250 000 forint értékben.",
            "Ezért Budapesten a Magyar Nemzeti Bank és az Informatikai Főosztály egyeztet.", "Amit kértél, kész. K/1440. számú irat."))
            assertEquals(t, mask().hide(t))
    }

    @Test fun ownListIsHiddenWithSuffixes() {
        val m = mask("Zöld Alma Kft.", "Xavér Kund", "Bödön")
        val out = m.hide("A Zöld Alma Kft. ajánlatát Xavér Kundnak küldd, Bödönnel egyeztess.")
        for (n in listOf("Alma", "Kund", "Bödön")) assertFalse(out, n in out)
        assertEquals("A Zöld Alma Kft. ajánlatát Xavér Kundnak küldd, Bödönnel egyeztess.", m.restore(out))
    }

    /** A feldolgozás saját mintaszövegein: semmilyen név nem marad bent, és a visszaírt szöveg ugyanaz. */
    @Test fun aWholeMeetingComesBackUnchanged() {
        val t = "Jó napot kívánok! Jelen van Kaiser Zsolt, Barta László, Fekete Ádám és Tóth Eszter. Barta László távollétében Fekete Ádám intézi a teherautót. " +
            "Tóth Eszter pénteken egyeztet Fekete Ádámmal és Barta Lászlóval. A raktárt Kaiser Zsoltnak kell ellenőriznie január 15-ig. Az ajánlatot Tóth Eszterhez küldjék."
        val m = mask(); val out = m.hide(t)
        for (n in listOf("Kaiser", "Zsolt", "Barta", "Lászl", "Fekete", "Ádám", "Tóth", "Eszter")) assertFalse("$n: $out", n in out)
        assertEquals(4, m.replaced.size); assertEquals(t, m.restore(out)); assertTrue(out, "január 15-ig" in out)
    }

    @Test fun suffixesFollowTheName() {
        val want = mapOf("Anna" to "Annának Annával Annát Annához Annáról Annáék", "Ádám" to "Ádámnak Ádámmal Ádámot Ádámhoz Ádámról Ádámék",
            "Balázs" to "Balázsnak Balázzsal Balázst Balázshoz Balázsról Balázsék", "Eszter" to "Eszternek Eszterrel Esztert Eszterhez Eszterről Eszterék",
            "Bence" to "Bencének Bencével Bencét Bencéhez Bencéről Bencéék", "György" to "Györgynek Györggyel Györgyöt Györgyhöz Györgyről Györgyék",
            "Kati" to "Katinak Katival Katit Katihoz Katiról Katiék", "Dániel" to "Dánielnek Dániellel Dánielt Dánielhez Dánielről Dánielék")
        for ((n, w) in want) assertEquals(w, listOf("nek", "vel", "et", "hez", "ről", "ék").joinToString(" ") { NameSuffix.attach(n, it) })
    }

    /** Minden keresztnév minden ragos alakja felismerhető, és ugyanúgy jön vissza. */
    @Test fun everyNameSurvivesTheRoundTrip() {
        val bad = mutableListOf<String>(); var all = 0
        for (n in lists.first) for (s in listOf("", "nak", "val", "t", "hoz", "ról", "tól", "ra", "nál", "ért", "ig", "ék", "éknak")) {
            val t = "Ezt Kovács ${NameSuffix.attach(n, s)} kérdezte."; val m = mask(); val out = m.hide(t); all++
            if ("Kovács" in out || n.dropLast(1) in out || m.restore(out) != t) bad += "$t -> $out -> ${m.restore(out)}"
        }
        assertTrue("${bad.size}/$all\n" + bad.take(40).joinToString("\n"), bad.size <= all / 500)
    }

    @Test fun hiddenNamesKeepTheSoundOnThePhone() {
        val on = hu.orajegyzet.data.ProcessingMode.ONLINE
        assertEquals(EngineRouting.Plan(EngineRouting.Step.LOCAL, EngineRouting.Step.GEMINI), EngineRouting.plan(on, true, true, hideNames = true))
        assertEquals(EngineRouting.Plan(EngineRouting.Step.GEMINI, EngineRouting.Step.GEMINI), EngineRouting.plan(on, true, true))
        assertEquals(listOf("Whisper-modell"), EngineRouting.missing(on, true, false, true, true, hideNames = true))
    }
}
