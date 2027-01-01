package hu.orajegyzet.ai

import android.content.Context
import android.util.Log
import java.io.File

internal object SpellNative {
    init { System.loadLibrary("spell-jni") }
    external fun open(aff: ByteArray, dic: ByteArray): Long
    external fun check(handle: Long, word: ByteArray): Boolean
    external fun suggest(handle: Long, word: ByteArray): ByteArray
    external fun stem(handle: Long, word: ByteArray): ByteArray
}

/**
 * Offline magyar helyesírás-ellenőrző (Hunspell + Magyar Ispell, 1.3.5). Csak azt tudja, hogy egy szó létezik-e;
 * a jó, de oda nem illő szót („töltöttünk” a „döntöttünk” helyett) nem veszi észre.
 */
object SpellChecker {
    private const val VERSION = "hu-1.9"
    private var handle = 0L
    private var failed = false

    @Synchronized
    private fun ready(ctx: Context): Boolean {
        if (handle != 0L) return true
        if (failed) return false
        return try {
            val dir = File(ctx.filesDir, "spell/$VERSION")
            for (name in listOf("hu_HU.aff", "hu_HU.dic")) {
                val f = File(dir, name)
                if (f.exists()) continue
                dir.mkdirs()
                val tmp = File(dir, "$name.part")
                ctx.assets.open("spell/$name").use { i -> tmp.outputStream().use { i.copyTo(it) } }
                check(tmp.renameTo(f))
            }
            handle = SpellNative.open(File(dir, "hu_HU.aff").path.toByteArray(), File(dir, "hu_HU.dic").path.toByteArray())
            // önellenőrzés: hibás szótárral minden szó hibásnak látszana
            check(SpellNative.check(handle, "megbeszélés".toByteArray()) && SpellNative.check(handle, "határidő".toByteArray()))
            true
        } catch (t: Throwable) {
            Log.w("FuleloAI", "helyesírás-ellenőrző nem indult: ${t.message}")
            handle = 0L; failed = true
            false
        }
    }

    /** A szövegben talált, a szótárban nem szereplő szavak, előfordulási sorrendben. */
    @Synchronized
    fun unknownWords(ctx: Context, text: String, glossary: String): List<String> {
        if (text.isBlank() || !ready(ctx)) return emptyList()
        val own = SpellWords.glossaryWords(glossary)
        return SpellWords.ranges(text).map { text.substring(it) }.distinct()
            .filter { (it.lowercase() in SpellWords.SUSPICIOUS || !SpellNative.check(handle, it.toByteArray())) && !SpellWords.inGlossary(it, own) }
    }

    /** A szó szótári alakjai („határidejét” → „határidő”); üres, ha a szótár nem ismeri (1.5.3). */
    @Synchronized
    fun stems(ctx: Context, word: String): List<String> =
        if (word.length > 60 || !ready(ctx)) emptyList()
        else String(SpellNative.stem(handle, word.toByteArray()), Charsets.UTF_8).split('\n').filter { it.isNotBlank() }.distinct()

    private var rare: RareWords? = null

    /** Létező, de megbeszélésen szokatlan szavak és a hozzájuk hasonló, odaillő jelöltek (1.4.6). */
    @Synchronized
    fun rareWords(ctx: Context, text: String, glossary: String): Map<String, List<String>> {
        if (text.isBlank() || !ready(ctx)) return emptyMap()
        val r = rare ?: runCatching {
            val read = { n: String -> ctx.assets.open("spell/$n").bufferedReader().use { it.readText() } }
            RareWords(read("gyakori.txt").lines(), RareWords.vocabulary(read("megbeszeles.txt"))) { SpellNative.check(handle, it.toByteArray()) }
        }.onFailure { Log.w("FuleloAI", "szókincs: ${it.message}") }.getOrNull()?.also { rare = it } ?: return emptyMap()
        val own = SpellWords.glossaryWords(glossary)
        val names = SpellFix.names(text).flatMap { it.split(' ') }.toSet()
        return SpellWords.ranges(text).map { text.substring(it) }.distinct()
            .filter { it !in names && !SpellWords.inGlossary(it, own) }
            .associateWith { r.candidates(it) }.filterValues { it.isNotEmpty() }
    }

    @Synchronized
    fun suggestions(ctx: Context, word: String): List<String> =
        if (!ready(ctx)) emptyList()
        else String(SpellNative.suggest(handle, word.toByteArray()), Charsets.UTF_8).lines().filter { it.isNotBlank() }.take(4)
}
