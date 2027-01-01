package hu.orajegyzet.kb

import hu.orajegyzet.data.KB_SQL
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import java.io.File

class Release152Test {
    /** Ha az átállás egy betűben is eltérne a Room sémájától, az app az első indításkor leállna. */
    @Test fun migrationMatchesTheRoomSchema() {
        val f = listOf("schemas", "app/schemas").map { File(it, "hu.orajegyzet.data.Db/9.json") }.first { it.exists() }
        val e = JSONObject(f.readText()).getJSONObject("database").getJSONArray("entities")
        val kb = (0 until e.length()).map { e.getJSONObject(it) }.filter { it.getString("tableName").startsWith("kb_") }
        assertEquals(4, kb.size)
        val added = ", `uri` TEXT NOT NULL DEFAULT '', `localOnly` INTEGER NOT NULL DEFAULT 0"
        val expected = KB_SQL.map { if ("`kb_docs`" in it) it.replace(", PRIMARY KEY", "$added, PRIMARY KEY") else it }
        assertEquals(expected.toSet(), kb.map { it.getString("createSql").replace("\${TABLE_NAME}", it.getString("tableName")) }.toSet())
        assertTrue(kb.all { (it.optJSONArray("indices")?.length() ?: 0) == 0 })
    }

    private val start = "Országgyűlési képviselő\nIromány száma: K/1440.\nBenyújtás dátuma: 2026-12-17 15:15\nÍrásbeli kérdés"

    @Test fun cardIsReadAndChecked() {
        val c = DocCard.read("Cím: Kérdés a rendelőintézetről\nTípus: kérdés\nSzám: K/1440.\nDátum: 2026-12-17\nTartalom: Mikor indul a felújítás.\nTéma: egyéb", "01440.pdf", start)
        assertEquals(DocCard("Kérdés a rendelőintézetről", "kérdés", "K/1440", "2026-12-17", "Mikor indul a felújítás.", ""), c)
        val wrong = DocCard.read("Cím: X ügy\nTípus: levél\nSzám: K/9999\nDátum: 2026-11-01\nTéma: Járművek", "a.pdf", start)
        assertEquals("", wrong.number); assertEquals("", wrong.date); assertEquals("egyéb", wrong.kind); assertEquals("Járművek", wrong.topic)
        assertEquals("01440", DocCard.read("", "01440.pdf", start).title)
    }

    @Test fun hungarianDatesAreRecognised() {
        assertTrue(DocCard.dateIn("2025-12-10", "Kelt: Szeged, 2025. december 10.")); assertTrue(DocCard.dateIn("2026-11-03", "2026. november 3."))
        assertTrue(DocCard.dateIn("2026-01-05", "2026.01.05.")); assertFalse(DocCard.dateIn("2026-11-03", "2026. november 30.")); assertFalse(DocCard.dateIn("nincs", "2026"))
    }

    @Test fun aNamedDocumentNarrowsTheSearch() {
        val docs = mapOf("a" to "01440 K/1440", "b" to "2026. VPDSZ NAV Új Életpálya")
        assertEquals("a", KbAnswer.namedDoc("mi van a 01440 doksiban", docs)); assertTrue(KbAnswer.isOverviewOf("mi van a 01440 doksiban", docs.getValue("a")))
        assertFalse(KbAnswer.isOverviewOf("ki nyújtotta be a 01440 iratot", docs.getValue("a")))
        assertNull(KbAnswer.namedDoc("Mennyi volt 2026-ban az illetmény?", docs)); assertNull(KbAnswer.namedDoc("Mit vállalt Dani?", docs))
    }

    @Test fun hiddenKeysAreSearchable() {
        val c = Chunk("a", "Kérdés", "", "Mikor indul a felújítás?", "01440 Egészségügy"); val o = Chunk("b", "Más", "", "Az illetmény összege.")
        assertEquals(listOf(c), KbSearch(listOf(c, o)).find("01440"))
    }
}
