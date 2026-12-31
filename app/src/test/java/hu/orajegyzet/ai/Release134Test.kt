package hu.orajegyzet.ai

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class Release134Test {
    @Test fun onlyFixedFilesGetLongContext() {
        assertEquals(8000, GemmaModel.contextTokens(3_486_040_064L))
        assertEquals(GemmaSession.MAX_TOKENS, GemmaModel.contextTokens(3_659_530_240L))
        assertEquals(GemmaSession.MAX_TOKENS, GemmaModel.contextTokens(2_588_147_712L))
    }

    @Test fun exampleIsRemovable() {
        assertTrue("Bíró Ádám" in SummaryStyles.DEFAULT)
        assertFalse("Bíró Ádám" in SummaryStyles.withoutExample(SummaryStyles.DEFAULT))
    }
}
