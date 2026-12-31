package hu.orajegyzet.ai

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Test
import java.io.ByteArrayOutputStream

class Release133Test {
    private val e4b = "5fe10535721076d52470ace26f54952b1648fbbaf5e56f707e5432a74dc5bd1d"

    @Test fun damagedFileIsRecognisedDespiteCorrectSize() {
        assertEquals(ModelChecksum.Result.INTACT, ModelChecksum.verify(3_486_040_064L, e4b))
        assertEquals(ModelChecksum.Result.DAMAGED, ModelChecksum.verify(3_486_040_064L, e4b.replace('5', '6')))
        assertEquals(ModelChecksum.Result.UNKNOWN, ModelChecksum.verify(123L, e4b))
    }

    @Test fun copyKeepsContentAndHashes() {
        val data = "abc".toByteArray(); val out = ByteArrayOutputStream()
        assertEquals("ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad", ModelChecksum.copy(data.inputStream(), out))
        assertArrayEquals(data, out.toByteArray())
    }
}
