package hu.orajegyzet.ai

import java.io.InputStream
import java.io.OutputStream
import java.security.MessageDigest

/**
 * A Google által kiadott Gemma-fájlok ujjlenyomata (1.3.3). Egy letöltés közben megsérült fájl mérete lehet pontos,
 * a modell be is töltődik, de minden módban halandzsát ír. Ezt csak az ellenőrző összeg mutatja meg.
 */
object ModelChecksum {
    enum class Result { INTACT, DAMAGED, UNKNOWN }

    private val KNOWN = mapOf(
        2_588_147_712L to "181938105e0eefd105961417e8da75903eacda102c4fce9ce90f50b97139a63c",   // E2B, 2026. május
        2_481_831_936L to "3bbd6af6e175fec302cf1a0ebbbf13a0dd15a446215e20abec980042d9f27415",   // E2B, 2026. december
        3_659_530_240L to "0b2a8980ce155fd97673d8e820b4d29d9c7d99b8fa6806f425d969b145bd52e0",   // E4B, 2026. május
        3_486_040_064L to "5fe10535721076d52470ace26f54952b1648fbbaf5e56f707e5432a74dc5bd1d"    // E4B, 2026. december
    )

    fun verify(size: Long, sha256: String): Result = when (KNOWN[size]) {
        null -> Result.UNKNOWN
        sha256.lowercase() -> Result.INTACT
        else -> Result.DAMAGED
    }

    /** Másolás közben számol, így az ellenőrzéshez nem kell még egyszer végigolvasni a fájlt. */
    fun copy(input: InputStream, out: OutputStream?, onBytes: (Long) -> Unit = {}): String {
        val md = MessageDigest.getInstance("SHA-256")
        val buf = ByteArray(1 shl 20)
        var total = 0L
        while (true) {
            val n = input.read(buf)
            if (n < 0) break
            md.update(buf, 0, n); out?.write(buf, 0, n)
            total += n; onBytes(total)
        }
        return md.digest().joinToString("") { "%02x".format(it) }
    }
}
