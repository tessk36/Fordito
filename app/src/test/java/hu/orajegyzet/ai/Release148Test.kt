package hu.orajegyzet.ai

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Test

class Release148Test {
    private val src = "Itt van Molnár Péter és Takács Dániel. Dani, mi a helyzet? Megint elromlott. Jó, kérek egy másik ajánlatot péntekig."
    private fun run(s: String) = runBlocking { CrossCheck.run(s, SummaryTidy.prepare(src), { _, _ -> null }, { true }) }

    @Test fun sameOfferIsNotAddedTwice() {
        val s = "**Feladatok:**\n* Takács Dániel: kéri egy másik árajánlatot a nyomtatóra – péntekig"
        assertEquals(s, run(s))
    }

    @Test fun differentJobIsStillAdded() {
        val s = "**Feladatok:**\n* Takács Dániel: megrendeli a fényképeket – péntekig"
        assertEquals("$s\n* Takács Dániel: kér egy másik ajánlatot – péntekig", run(s))
    }

    @Test fun languageSlips() {
        assertEquals("A találkozó március 18-án lesz, legfeljebb 40 vendéggel.",
            SummaryTidy.language("A találkozó március 18-án tartogatott, legfeljebb 40 vendégkel.", "legfeljebb 40 vendéggel"))
        assertEquals("Késsel és kanállal.", SummaryTidy.language("Késsel és kanállal.", "legfeljebb 40 vendéggel, csatornával"))
    }
}
