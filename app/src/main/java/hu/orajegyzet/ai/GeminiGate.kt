package hu.orajegyzet.ai

import android.content.Context
import hu.orajegyzet.data.AppSettings
import hu.orajegyzet.data.Db
import java.io.File
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter

/** Minden Gemini-hívás innen indul (1.5.9): itt dől el a nevek elrejtése, és itt készül a napló arról, mi ment ki. */
object GeminiGate {
    @Volatile private var lists: NameMask.Lists? = null

    internal fun lists(ctx: Context): NameMask.Lists = lists ?: run {
        fun read(f: String) = ctx.assets.open(f).bufferedReader().useLines { l -> l.filter { it.isNotBlank() }.toList() }
        NameMask.Lists(read("names/first.txt").toSet(), read("names/last.txt").toSet(), read("spell/gyakori.txt").take(3000).toSet())
    }.also { lists = it }

    private fun parts(s: String) = s.split(',', ';', '\n').map { it.trim() }.filter { it.length >= 2 }

    /** A saját lista, a szakszavak közül a több szavas nevek, és a feladatok felelősei. */
    fun own(s: AppSettings, assignees: List<String>): List<String> =
        (parts(s.maskWords) + (parts(s.whisperGlossary) + assignees.flatMap(::parts)).filter { n -> n.split(' ').let { w -> w.size in 2..4 && w.all { it.firstOrNull()?.isUpperCase() == true } } }).distinct()

    suspend fun open(ctx: Context, s: AppSettings, readSec: Long = 600): GeminiPipeline {
        val mask: (() -> NameMask)? = if (!s.hideNames) null else {
            val l = lists(ctx); val book = MaskBook.entries(ctx); val keep = book.filter { !it.hide }.map { it.text }.toSet()
            val own = (own(s, Db.get(ctx).ganttTaskDao().assignees()) + book.filter { it.hide }.map { it.text }).distinct() - keep
            val kinds = book.associate { it.text to it.kind };
            { NameMask(l, own, kinds, keep) }
        }
        return GeminiPipeline(s.geminiApiKey, s.geminiModel, readSec = readSec, mask = mask, onSend = { SentLog.add(ctx, it) })
    }
}

/** A Gemininek küldött utolsó szövegek, hogy ellenőrizni lehessen, mi hagyta el a telefont. */
object SentLog {
    private const val KEEP = 10
    private const val SEP = "\u001e"
    private fun file(ctx: Context) = File(ctx.filesDir, "gemini_kikuldott.txt")

    @Synchronized fun add(ctx: Context, text: String) {
        runCatching {
            val head = LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm"))
            file(ctx).writeText((listOf("$head\n${text.take(30_000)}${if (text.length > 30_000) "\n… (a többi itt nem látszik)" else ""}") + all(ctx)).take(KEEP).joinToString(SEP))
        }
    }
    @Synchronized fun all(ctx: Context): List<String> = runCatching { file(ctx).readText().split(SEP).filter { it.isNotBlank() } }.getOrDefault(emptyList())
    @Synchronized fun clear(ctx: Context) { file(ctx).delete() }
}
