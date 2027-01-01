package hu.orajegyzet.ai

import android.content.Context
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.util.Log
import com.redravencomputing.whispercore.Whisper
import com.redravencomputing.whispercore.WhisperCpuConfig
import com.redravencomputing.whispercore.WhisperDecodeConfig
import com.redravencomputing.whispercore.WhisperDelegate
import com.redravencomputing.whispercore.WhisperOperationError
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeout
import java.io.File
import java.io.FileInputStream
import java.io.InputStream
import java.io.RandomAccessFile
import java.nio.ByteOrder
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/**
 * Offline mód — a hang soha nem hagyja el a készüléket.
 *  1. M4A → 16 kHz mono PCM dekódolás (MediaCodec)
 *  2. Beszédfelismerés: Whisper (large-v3-turbo) a whisper.cpp wrapperrel
 *     (filesDir/models/whisper.bin). A Vosk 1.0.4-től kikerült.
 *  3. Összefoglaló: Gemma 4 a LiteRT-LM motorral
 *     (filesDir/models/gemma.litertlm, lásd GemmaModel)
 */
class OfflinePipeline(
    private val ctx: Context,
    private val useGemma: Boolean = true,
    private val whisperThreads: Int = 6,
    private val keepWarm: Boolean = true,
    private val warmMinutes: Int = 5,
    private val summaryBlockChars: Int = 2000,
    private val chunkSec: Int = 27,
    private val overlapSec: Int = 3,
    /** Valódi feldolgozási lépések kiírása (pl. „Leirat: 3/12 darab (Whisper)"). */
    private val onProgress: (suspend (String) -> Unit)? = null,
    /** 1.1.4: a Whisper „szótára” (WhisperPrompt.build), üres = nincs. */
    private val whisperPrompt: String = "",
    /** 1.1.4: pontosabb átírás (beam search, 5 változat). */
    private val whisperAccurate: Boolean = false
) : NotePipeline {

    override suspend fun process(audioPath: String, subject: String, dateLabel: String, isLesson: Boolean): NoteResult {
        val transcript = runTranscription(audioPath, null)
        return finishSummary(transcript, subject, dateLabel, isLesson)
    }

    /** Csak a leirat — a szakaszos megjelenítéshez (előbb a leirat, az összefoglaló utólag). */
    suspend fun transcribeOnly(audioPath: String, onPartial: (suspend (String) -> Unit)? = null): String =
        runTranscription(audioPath, onPartial)

    /** Összefoglaló a kész leiratból. */
    suspend fun finishSummary(transcript: String, subject: String, dateLabel: String, isLesson: Boolean): NoteResult =
        buildOfflineResult(transcript)

    /**
     * Kivonatos alap (sosem hallucinál) + opcionális Gemma-összefoglaló védőhálóval.
     * A Gemma hibáját NEM nyeli el: az ok a NoteResult.warning mezőbe kerül.
     */
    private suspend fun buildOfflineResult(transcript: String): NoteResult {
        val clean = transcript.trim()
        if (clean.isBlank()) return NoteResult(transcript, "(Üres leirat.)", "", emptyList(),
            engine = SummaryEngine.EXTRACTIVE, warning = "A leirat üres, nincs mit összefoglalni.")
        val notes = Extractive.bulletNotes(clean, 6)
        val keywords = Extractive.keywords(clean, 8)
        val gemmaFile = GemmaModel.file(ctx)

        val skipReason: String? = when {
            !useGemma -> "A Gemma ki van kapcsolva a Beállításokban, kivonat készült."
            gemmaFile == null -> "Nincs telepítve Gemma-modell (Beállítások → Modellek), kivonat készült."
            // 1.2: a rövid leirat okát is kiírjuk, különben úgy tűnik, mintha a Gemma nem lenne bekötve
            isTooShortForGemma(clean) -> tooShortMessage(clean)
            else -> null
        }
        if (gemmaFile == null || skipReason != null) {
            Log.i("FuleloAI", "summary engine=EXTRACTIVE reason=$skipReason")
            return NoteResult(transcript, Extractive.summarize(clean, 8), notes, keywords,
                engine = SummaryEngine.EXTRACTIVE, warning = skipReason)
        }

        // 1.3: kötött szerkezet (döntések, feladatok, kockázatok…), mert ebben megmaradnak a nevek és a dátumok
        wordFixes = emptyMap()
        val style = gemmaStyle(SummaryStyles.DEFAULT, SummaryTidy.prepare(clean), check = true)
        val text = if (style.engine == SummaryEngine.GEMMA) SummaryTidy.polish(SummaryTidy.tidy(style.text), clean) else style.text
        return NoteResult(SpellFix.annotate(transcript, wordFixes), text, notes, keywords, engine = style.engine, warning = style.warning)
    }

    /** Stílusgomb / blokkos összefoglaló eredménye. */
    data class StyleResult(val text: String, val engine: String, val warning: String? = null)

    /** Teendők Gemmával: ugyanaz az ellenőrzött feladatlista, mint az összefoglalóban, táblázatban (1.4.4). */
    suspend fun gemmaActions(transcript: String): StyleResult {
        val r = gemmaStyle(SummaryStyles.DEFAULT, SummaryTidy.prepare(transcript), check = true)
        return if (r.engine == SummaryEngine.GEMMA) r.copy(text = SummaryTidy.actionTable(SummaryTidy.polish(SummaryTidy.tidy(r.text), transcript))) else r
    }

    /** Stílusgombok offline összefoglalója (hosszú leiratnál blokkonként, map-reduce). */
    suspend fun gemmaStyle(instruction: String, transcript: String, check: Boolean = false): StyleResult {
        val clean = SpellFix.resolved(transcript.trim())
        if (clean.isBlank()) return StyleResult("(Üres leirat.)", SummaryEngine.EXTRACTIVE, "A leirat üres.")
        if (isTooShortForGemma(clean)) {
            return StyleResult(Extractive.summarize(clean, 6), SummaryEngine.EXTRACTIVE, tooShortMessage(clean))
        }
        val gemmaFile = GemmaModel.file(ctx)
            ?: return StyleResult(Extractive.summarize(clean, 6), SummaryEngine.EXTRACTIVE,
                "Nincs telepítve Gemma-modell (Beállítások → Modellek), kivonat készült.")
        val result = gemmaMutex.withLock { gemmaSummarize(instruction, clean, gemmaFile, styled = true, fixWords = true, check = check) }
        if (result.engine == SummaryEngine.GEMMA && echoesPrompt(result.text, SummaryStyles.withoutExample(instruction))) {
            return StyleResult(Extractive.summarize(clean, 6), SummaryEngine.EXTRACTIVE,
                "A Gemma a kérést ismételte vissza, kivonat készült. Próbáld újra.")
        }
        return result
    }

    /**
     * Gemma-összefoglaló a 4000 tokenes keret figyelembevételével:
     *  - ha a teljes szöveg belefér: egyetlen hívás;
     *  - különben blokkonként részösszefoglaló, majd ezekből a végső (map-reduce).
     * A modell a teljes folyamat alatt EGYSZER töltődik be.
     */
    private suspend fun gemmaSummarize(
        instruction: String, original: String, gemmaFile: File, styled: Boolean = false, fixWords: Boolean = false, check: Boolean = false
    ): StyleResult {
        var clean = original
        val fallback = { why: String ->
            Log.w("FuleloAI", "summary engine=EXTRACTIVE reason=$why")
            StyleResult(Extractive.summarize(clean, 8), SummaryEngine.EXTRACTIVE, why)
        }
        closeChatLocked()
        releaseWarmWhisper()   // megvárja a futó átírást
        System.gc()
        val deadline = System.currentTimeMillis() + TOTAL_SUMMARY_MS
        val session = try {
            onProgress?.invoke("Összefoglaló: Gemma betöltése…")
            GemmaSession.open(ctx, gemmaFile)
        } catch (e: Exception) {
            return fallback("A Gemma nem futott: ${e.message}. Kivonat látható.")
        }
        try {
            if (fixWords) {
                wordFixes = suggestWords(session, clean, deadline)
                clean = wordFixes.entries.fold(clean) { t, (w, right) -> SpellWords.replaceWord(t, w, right) }
            }
            val single = finalPrompt(instruction, clean, styled)
            var text: String? = null
            if (fitsInOneCall(single, styled, session.contextTokens)) {
                onProgress?.invoke("Összefoglaló: Gemma")
                text = session.generate(single, BLOCK_TIMEOUT_MS)
            } else {
                val blockChars = summaryBlockChars.coerceIn(1500, 6000)
                var parts = splitBlocks(clean, blockChars)
                var round = 1
                while (text == null) {
                    val partials = mutableListOf<String>()
                    for ((i, block) in parts.withIndex()) {
                        if (System.currentTimeMillis() > deadline)
                            throw GemmaTimeoutException("Az összefoglaló 10 perc alatt nem készült el.")
                        onProgress?.invoke("Összefoglaló: Gemma (${i + 1}/${parts.size} blokk" +
                            (if (round > 1) ", $round. kör" else "") + ")")
                        val raw = session.generate(blockPrompt(block, styled), BLOCK_TIMEOUT_MS)
                        val cleaned = cleanLoops(raw)
                        if (cleaned.isNotBlank()) partials += cleaned
                    }
                    if (partials.isEmpty()) throw IllegalStateException("a Gemma üres választ adott")
                    val joined = partials.joinToString("\n")
                    val prompt = finalPrompt(instruction, joined, styled)
                    if (fitsInOneCall(prompt, styled, session.contextTokens) || round >= 3) {
                        onProgress?.invoke("Összefoglaló: Gemma (végső összegzés)")
                        text = session.generate(prompt, BLOCK_TIMEOUT_MS)
                    } else {
                        parts = splitBlocks(joined, blockChars)
                        round++
                    }
                }
            }
            val finalText = text ?: ""
            val processed = fixUnknownWords(session, cleanLoops(finalText), clean, deadline)
                .let { if (check) crossCheck(session, it, clean, deadline) else it }
            if (finalText.isNotBlank() && GemmaCheck.looksGibberish(finalText))
                return fallback("A Gemma értelmetlen szöveget írt, ezért elvetettem. Futtasd a Gemma modell tesztet " +
                    "(Beállítások → Modellek). Kivonat látható.")
            if (processed.length < 20)
                return fallback("A Gemma válasza üres vagy túl rövid volt. Kivonat látható.")
            // 1.1.2: a kért szerkezet szavai (pl. „Határozatok", „Felelős") nem számítanak kitaláltnak;
            // a Gemma szövege csak nagyon alacsony egyezésnél vész el, különben figyelmeztetéssel marad.
            val check = checkCoherence(processed, clean, allowedText = SummaryStyles.withoutExample(instruction))
            Log.i("FuleloAI", "summary coherence=${check.percent}% names=${check.unknownNames} numbers=${check.unknownNumbers}")
            if (check.verdict == CoherenceVerdict.REJECT) {
                return fallback("A Gemma válasza alig kapcsolódott a leirathoz (egyezés: ${check.percent}%), ezért elvetettem. Kivonat látható.")
            }
            Log.i("FuleloAI", "summary engine=GEMMA load=${session.loadMillis}ms")
            return StyleResult(processed, SummaryEngine.GEMMA, check.warning())
        } catch (e: Exception) {
            if (e is kotlinx.coroutines.CancellationException) throw e
            return fallback("A Gemma nem futott: ${e.message}. Kivonat látható.")
        } finally {
            session.close()
        }
    }

    /**
     * Célzott ellenőrzés a kész összefoglalón (1.4.1): kié végül a két embernél is szereplő feladat, és nem maradt-e ki
     * a leiratban kimondottan nyitva hagyott kérdés. Rövid, egyértelmű kérdésekre a kis modell megbízhatóbb.
     */
    private suspend fun crossCheck(session: GemmaSession, summary: String, source: String, deadline: Long): String {
        onProgress?.invoke("Összefoglaló: ellenőrzés")
        val glossary = hu.orajegyzet.data.Settings.get(ctx).whisperGlossary
        val log = StringBuilder()
        val out = CrossCheck.run(summary, source,
            ask = { prompt, tokens ->
                if (System.currentTimeMillis() > deadline || !fitsTokens(prompt, session.contextTokens)) null
                else runCatching { session.generate(prompt, 60_000L, maxOutputTokens = tokens).trim() }
                    .onFailure { log.append("HIBA: ${it.message}\n") }.getOrNull()
            },
            acceptQuestion = { q -> SpellChecker.unknownWords(ctx, q, glossary).none { it[0].isLowerCase() } },
            log = { log.append(it).append('\n') })
        runCatching { File(ctx.filesDir, CHECK_LOG).writeText(log.toString()) }
        return out
    }

    private fun fitsTokens(prompt: String, contextTokens: Int) = GemmaSession.estimateTokens(prompt) + 200 <= contextTokens

    /** A legutóbbi futás javaslatai: gyanús szó a leiratban → a Gemma szerint helyes alak (1.3.9). */
    private var wordFixes: Map<String, String> = emptyMap()

    /** A leirat szótáron kívüli szavaihoz mondatonként javaslatot kér; csak létező, betűre hasonló szó marad meg. */
    private suspend fun suggestWords(session: GemmaSession, text: String, deadline: Long): Map<String, String> {
        val glossary = hu.orajegyzet.data.Settings.get(ctx).whisperGlossary
        val out = linkedMapOf<String, String>()
        // 1.4.6: létező, de szokatlan szó: a Gemma csak választ a szó és a hasonló, odaillő jelölt között
        for ((w, candidates) in SpellChecker.rareWords(ctx, text, glossary).entries.take(12)) {
            if (System.currentTimeMillis() > deadline - TOTAL_SUMMARY_MS / 2) break
            val sentence = SpellWords.sentenceOf(text, w)
            if (sentence.isBlank()) continue
            onProgress?.invoke("Leirat: szokatlan szavak")
            for (c in candidates) {
                val pick = session.generate(RareWords.prompt(w, sentence, c), 60_000L, maxOutputTokens = 5)
                if (pick.firstOrNull { it.isDigit() } == '2') { out[w] = c; break }
            }
        }
        val words = SpellChecker.unknownWords(ctx, text, glossary).filter { it !in out }.take(12)
        if (words.isEmpty()) return out
        val names = (SpellFix.names(text) + glossary.split(',').map { it.trim() }.filter { it.isNotBlank() }).distinct().take(25)
        for ((i, w) in words.withIndex()) {
            if (System.currentTimeMillis() > deadline - TOTAL_SUMMARY_MS / 2) break
            val sentence = SpellWords.sentenceOf(text, w)
            if (sentence.isBlank()) continue
            onProgress?.invoke("Leirat: gyanús szavak (${i + 1}/${words.size})")
            val fixed = session.generate(SpellFix.prompt(w, sentence, names), 60_000L, maxOutputTokens = 160)
            val right = SpellFix.extract(w, sentence, fixed) ?: continue
            if (SpellChecker.unknownWords(ctx, right, glossary).isEmpty()) out[w] = right
        }
        return out
    }

    /**
     * A nem létező szavakat tartalmazó sorokat a Gemma egyszer újraírja (1.3.5). Az új sor csak akkor marad, ha
     * a nevek és a számok nem változtak, és nincs benne ismeretlen szó; különben az eredeti marad, és a képernyőn kiemelve látszik.
     */
    private suspend fun fixUnknownWords(session: GemmaSession, text: String, source: String, deadline: Long): String {
        val glossary = hu.orajegyzet.data.Settings.get(ctx).whisperGlossary
        var left = 5
        return text.lines().map { full ->
            val (prefix, line) = SpellWords.splitPrefix(full)
            // a nagybetűs ismeretlen szó többnyire név: azt a Gemma ne írja át
            val bad = SpellChecker.unknownWords(ctx, line, glossary).filter { it[0].isLowerCase() }
            if (bad.isEmpty() || left <= 0 || System.currentTimeMillis() > deadline) return@map full
            left--
            onProgress?.invoke("Összefoglaló: nyelvi javítás")
            val fixed = runCatching {
                session.generate(SummaryStyles.rewritePrompt(line, bad, source), 60_000L, maxOutputTokens = 200).trim()
                    .let { SpellWords.splitPrefix(it).second.trim() }
            }.getOrNull() ?: return@map full
            if (SpellWords.sameFacts(line, fixed) && SpellChecker.unknownWords(ctx, fixed, glossary).isEmpty()) prefix + fixed else full
        }.joinToString("\n")
    }

    /** A stílusos (jegyzőkönyv, részletes) válasz hosszabb, ezért ott nagyobb helyet hagyunk a kimenetnek. */
    private fun fitsInOneCall(prompt: String, styled: Boolean, contextTokens: Int): Boolean =
        GemmaSession.estimateTokens(prompt) + (if (styled) STYLED_RESPONSE_TOKENS else RESPONSE_TOKENS) <=
            contextTokens

    private fun finalPrompt(instruction: String, text: String, styled: Boolean = false): String {
        // Stílusos kérésnél a stílus saját szerkezete és szabályai érvényesek (SummaryStyles).
        if (styled) return "$instruction\n\nSzöveg:\n$text"
        val n = countSentences(text).coerceIn(2, 8)
        return """
            $instruction
            Foglald össze magyarul, hivatalos, tárgyilagos stílusban, legfeljebb $n mondatban.
            KIZÁRÓLAG az alábbi szövegben szereplő tényeket használd. Ne találj ki nevet, dátumot vagy számot.
            Ha kevés az információ, írj rövidebbet. Ne ismételj mondatot. Ne írj semmit a szövegen kívül.

            Szöveg:
            $text
        """.trimIndent()
    }

    private fun blockPrompt(block: String, styled: Boolean = false): String =
        if (styled) "${SummaryStyles.BLOCK_FACTS_PROMPT}\n\nRészlet:\n$block" else """
        Foglald össze magyarul legfeljebb 4 mondatban az alábbi leirat-részlet tényeit
        (témák, döntések, felelősök, határidők). Csak a szövegben szereplő tényeket használd.

        Részlet:
        $block
    """.trimIndent()

    private suspend fun runTranscription(audioPath: String, onPartial: (suspend (String) -> Unit)?): String {
        val whisperModel = File(ctx.filesDir, "models/whisper.bin")
        return when {
            whisperModel.isFile && whisperModel.length() > 0 -> {
                val bigWav = File(ctx.cacheDir, "tr_${System.currentTimeMillis()}.wav")
                try {
                    try { m4aToWav(audioPath, bigWav) }
                    catch (e: Exception) { throw RuntimeException("[Hang→WAV] ${e.message}", e) }
                    if (!bigWav.exists() || bigWav.length() <= 44L)
                        error("[Hang→WAV] üres WAV keletkezett")
                    try { transcribeChunked(bigWav, whisperModel.absolutePath, onPartial) }
                    catch (e: Exception) {
                        if (e is RuntimeException && e.message?.startsWith("[Whisper]") == true) throw e
                        throw RuntimeException("[Whisper] ${e.message}", e)
                    }
                } finally {
                    bigWav.delete()
                }
            }
            else -> error("Nincs offline beszédfelismerő modell: importáld a Whisper modellt (Beállítások → Modellek).")
        }
    }

    /**
     * A nagy WAV-ot darabokban írja át. 1.3: a darabhatár lehetőleg egy beszédszünetbe esik, így nincs
     * félbevágott szó és nem kell átfedés. Ha nincs szünet, marad az átfedés és a szövegillesztés.
     */
    private suspend fun transcribeChunked(bigWav: File, modelPath: String, onPartial: (suspend (String) -> Unit)?): String {
        val sr = 16_000
        val actualChunkSec = chunkSec.coerceIn(10, 28)
        val actualOverlapSec = overlapSec.coerceIn(1, 5)
        val totalBytes = (bigWav.length() - 44L).coerceAtLeast(1L)

        // 25 másodperc alatti felvételnél egyetlen hívással írjuk át (nincs darabolás)
        if (totalBytes / (sr * 2) < 25L) {
            onProgress?.invoke("Leirat készül (Whisper)")
            val text = transcribeWhisper(bigWav, modelPath)
            if (isWhisperHallucination(text)) return ""
            onPartial?.invoke(text)
            return text
        }

        val maxBytes = actualChunkSec * sr * 2
        val overlapBytes = actualOverlapSec * sr * 2
        var currentText = ""
        var consumed = 0L

        FileInputStream(bigWav).use { fis ->
            var skipped = 0L
            while (skipped < 44L) { val s = fis.skip(44L - skipped); if (s <= 0) break; skipped += s }
            var carry = ByteArray(0)
            var carryIsOverlap = false
            while (true) {
                val buf = ByteArray(maxBytes - carry.size)
                val read = readFully(fis, buf)
                if (read == 0 && (carry.isEmpty() || carryIsOverlap)) break
                val pcm = carry + buf.copyOf(read)
                val overlapped = carryIsOverlap
                val last = read < buf.size
                val cut = if (last) null else findQuietCut(pcm, sr, actualChunkSec * 0.55)
                val piece = if (cut != null) pcm.copyOf(cut) else pcm
                carry = when {
                    last -> ByteArray(0)
                    cut != null -> pcm.copyOfRange(cut, pcm.size)
                    else -> pcm.copyOfRange(pcm.size - overlapBytes, pcm.size)
                }
                carryIsOverlap = !last && cut == null

                onProgress?.invoke("Leirat: ${(consumed * 100 / totalBytes).coerceIn(0, 99)}% (Whisper)")
                // fél másodpercnél rövidebb maradékból a Whisper csak kitalálna valamit
                if (piece.size >= sr) {
                    val chunkWav = File(ctx.cacheDir, "chunk_${System.nanoTime()}.wav")
                    try {
                        writeWav(chunkWav, piece, sampleRate = sr, channels = 1, bitsPerSample = 16)
                        val text = try { transcribeWhisper(chunkWav, modelPath) }
                            catch (e: Exception) { throw RuntimeException("[Whisper] ${e.message}", e) }
                        if (text.isNotBlank() && !isWhisperHallucination(text)) {
                            currentText = when {
                                currentText.isEmpty() -> text
                                overlapped -> mergeOverlap(currentText, text)
                                else -> "$currentText $text"
                            }
                            onPartial?.invoke(currentText)
                        }
                    } finally {
                        chunkWav.delete()
                    }
                }
                consumed += read
                if (last) break
            }
        }
        return currentText.trim()
    }

    /** A Whisper betöltése előre, amíg a felhasználó beszél (1.5.7). */
    suspend fun preload() {
        val model = File(ctx.filesDir, "models/whisper.bin")
        if (model.length() > 0) warmMutex.withLock { try { acquireWhisper(model.absolutePath) } finally { scheduleRelease(warmMinutes) } }
    }

    /** Egyetlen nyers hangdarab (16 kHz, 16 bit, mono) átírása (1.4). */
    suspend fun transcribePiece(pcm: ByteArray): String {
        val model = File(ctx.filesDir, "models/whisper.bin")
        check(model.length() > 0) { "Nincs offline beszédfelismerő modell: importáld a Whisper modellt (Beállítások → Modellek)." }
        val wav = File(ctx.cacheDir, "chunk_${System.nanoTime()}.wav")
        try {
            writeWav(wav, pcm, sampleRate = 16_000, channels = 1, bitsPerSample = 16)
            return transcribeWhisper(wav, model.absolutePath)
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            throw RuntimeException("[Whisper] ${e.message}", e)
        } finally {
            wav.delete()
        }
    }

    /** A felvétel közben megkezdett átírás befejezése a hátralékkal (1.4). */
    suspend fun finishLive(noteId: Long, onPartial: (suspend (String) -> Unit)? = null): String {
        val live = hu.orajegyzet.rec.LiveTranscriber
        onProgress?.invoke("Leirat: utolsó darab (Whisper)")
        live.finish(noteId)
        val speed = live.lastSpeed?.let { ", %.1f× sebesség".format(it) } ?: ""
        val pcm = live.pcmFile(ctx, noteId)
        val total = pcm.length().coerceAtLeast(1)
        val start = live.load(ctx, noteId)
        val end = LiveChunker.run(start, { total }, { p, n -> live.readAt(pcm, p, n) }, finished = { true }, stop = { false }, idle = {},
            transcribe = { transcribePiece(it) },
            onState = { st ->
                live.save(ctx, noteId, st)
                onProgress?.invoke("Leirat: ${(st.pos * 100 / total).coerceIn(0, 99)}% (Whisper$speed)")
                onPartial?.invoke(st.text)
            })
        return end.text.trim()
    }

    private fun readFully(ins: InputStream, buf: ByteArray): Int {
        var off = 0
        while (off < buf.size) {
            val n = ins.read(buf, off, buf.size - off)
            if (n < 0) break
            off += n
        }
        return off
    }

    // ---------- 1a) STT (Whisper, large-v3-turbo) ----------

    private suspend fun transcribeWhisper(wav: File, modelPath: String): String {
        WhisperCpuConfig.override = whisperThreads.coerceIn(2, 8)
        return warmMutex.withLock {
            // a dekódolási beállítások a zár alatt kerülnek be, hogy párhuzamos futás ne keverje őket
            WhisperDecodeConfig.initialPrompt = whisperPrompt.ifBlank { null }
            WhisperDecodeConfig.beamSize = if (whisperAccurate) 5 else 1
            val whisper = acquireWhisper(modelPath)
            try {
                withTimeout(6 * 60_000L) {
                    suspendCancellableCoroutine { cont ->
                        whisper.delegate = object : WhisperDelegate {
                            override fun didTranscribe(text: String) { if (cont.isActive) cont.resume(SpellWords.fixOpening(text.trim())) }
                            override fun failedToTranscribe(error: WhisperOperationError) { if (cont.isActive) cont.resumeWithException(error) }
                            override fun recordingFailed(error: WhisperOperationError) {}
                            override fun permissionRequestNeeded() {}
                            override fun didStartRecording() {}
                            override fun didStopRecording() {}
                        }
                        whisper.transcribeAudioFile(wav)
                    }
                }
            } catch (e: TimeoutCancellationException) {
                throw RuntimeException("átírás időtúllépés (a modell betöltése vagy a feldolgozás elakadt)", e)
            } finally {
                if (keepWarm) scheduleRelease(warmMinutes) else releaseWarmNow()
            }
        }
    }

    private suspend fun acquireWhisper(modelPath: String): Whisper {
        if (keepWarm && warmWhisper != null && warmModelPath == modelPath) {
            cancelRelease()
            return warmWhisper!!
        }
        closeChatNow()   // a két nagy modell együtt nem fér el a memóriában
        runCatching { warmWhisper?.cleanup() }
        warmWhisper = null; warmModelPath = null
        val w = Whisper(ctx.applicationContext)
        withTimeout(6 * 60_000L) { w.initializeModel(modelPath) }
        warmWhisper = w; warmModelPath = modelPath
        return w
    }

    private fun cancelRelease() { releaseJob?.cancel(); releaseJob = null }

    private fun scheduleRelease(mins: Int) {
        releaseJob?.cancel()
        releaseJob = warmScope.launch {
            delay(mins.coerceAtLeast(1) * 60_000L)
            warmMutex.withLock {
                runCatching { warmWhisper?.cleanup() }
                warmWhisper = null; warmModelPath = null
            }
        }
    }

    private fun releaseWarmNow() {
        runCatching { warmWhisper?.cleanup() }
        warmWhisper = null; warmModelPath = null
    }

    override suspend fun resummarize(transcript: String, subject: String, dateLabel: String, isLesson: Boolean): NoteResult =
        buildOfflineResult(transcript)

    private fun m4aToWav(srcPath: String, wavOut: File) {
        RandomAccessFile(wavOut, "rw").use { f ->
            f.setLength(0)
            writeWavHeader(f, dataLen = 0, sampleRate = 16_000, channels = 1, bitsPerSample = 16)
            var dataLen = 0
            decodePcm16k(srcPath) { bytes, len -> f.write(bytes, 0, len); dataLen += len }
            f.seek(4); f.writeIntLE(36 + dataLen)
            f.seek(40); f.writeIntLE(dataLen)
        }
    }

    private fun writeWavHeader(f: RandomAccessFile, dataLen: Int, sampleRate: Int, channels: Int, bitsPerSample: Int) {
        val byteRate = sampleRate * channels * bitsPerSample / 8
        val blockAlign = channels * bitsPerSample / 8
        f.writeBytes("RIFF"); f.writeIntLE(36 + dataLen); f.writeBytes("WAVE")
        f.writeBytes("fmt "); f.writeIntLE(16); f.writeShortLE(1)
        f.writeShortLE(channels); f.writeIntLE(sampleRate); f.writeIntLE(byteRate)
        f.writeShortLE(blockAlign); f.writeShortLE(bitsPerSample)
        f.writeBytes("data"); f.writeIntLE(dataLen)
    }

    private fun writeWav(out: File, pcm: ByteArray, sampleRate: Int, channels: Int, bitsPerSample: Int) {
        RandomAccessFile(out, "rw").use { f ->
            f.setLength(0)
            writeWavHeader(f, pcm.size, sampleRate, channels, bitsPerSample)
            f.write(pcm)
        }
    }

    private fun RandomAccessFile.writeIntLE(v: Int) {
        write(v and 0xff); write((v shr 8) and 0xff); write((v shr 16) and 0xff); write((v shr 24) and 0xff)
    }
    private fun RandomAccessFile.writeShortLE(v: Int) {
        write(v and 0xff); write((v shr 8) and 0xff)
    }

    private fun decodePcm16k(path: String, onChunk: (ByteArray, Int) -> Unit) {
        val extractor = MediaExtractor().apply { setDataSource(path) }
        var trackFormat: MediaFormat? = null
        for (i in 0 until extractor.trackCount) {
            val f = extractor.getTrackFormat(i)
            if (f.getString(MediaFormat.KEY_MIME)?.startsWith("audio/") == true) {
                extractor.selectTrack(i); trackFormat = f; break
            }
        }
        val format = trackFormat ?: error("Nincs hangsáv a felvételben")
        val codec = MediaCodec.createDecoderByType(format.getString(MediaFormat.KEY_MIME)!!)
        codec.configure(format, null, null, 0)
        codec.start()
        val info = MediaCodec.BufferInfo()
        var inputDone = false
        var outputDone = false
        var produced = 0L
        val deadline = System.currentTimeMillis() + 120_000L
        try {
            while (!outputDone) {
                if (System.currentTimeMillis() > deadline)
                    error("Hang dekódolása túl sokáig tartott (időtúllépés)")
                if (!inputDone) {
                    val inIdx = codec.dequeueInputBuffer(10_000)
                    if (inIdx >= 0) {
                        val buf = codec.getInputBuffer(inIdx)!!
                        val size = extractor.readSampleData(buf, 0)
                        if (size < 0) {
                            codec.queueInputBuffer(inIdx, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                            inputDone = true
                        } else {
                            codec.queueInputBuffer(inIdx, 0, size, extractor.sampleTime, 0)
                            extractor.advance()
                        }
                    }
                }
                when (val outIdx = codec.dequeueOutputBuffer(info, 10_000)) {
                    MediaCodec.INFO_TRY_AGAIN_LATER, MediaCodec.INFO_OUTPUT_FORMAT_CHANGED,
                    MediaCodec.INFO_OUTPUT_BUFFERS_CHANGED -> { }
                    else -> if (outIdx >= 0) {
                        val out = codec.getOutputBuffer(outIdx)!!
                        if (info.size > 0) {
                            out.order(ByteOrder.LITTLE_ENDIAN)
                            val bytes = ByteArray(info.size)
                            out.get(bytes)
                            produced += bytes.size
                            onChunk(bytes, bytes.size)
                        }
                        codec.releaseOutputBuffer(outIdx, false)
                        if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) outputDone = true
                    }
                }
            }
        } finally {
            runCatching { codec.stop() }
            runCatching { codec.release() }
            runCatching { extractor.release() }
        }
        if (produced == 0L) error("A felvételből nem sikerült hangot kinyerni (üres dekódolás)")
    }

    companion object {
        private const val MAX_TRANSCRIPT_CHARS = 24_000
        private const val RESPONSE_TOKENS = 500
        /** 1.2: ennél rövidebb leiratot nincs értelme összefoglalni (korábban 400 karakter és 4 mondat volt). */
        const val MIN_GEMMA_CHARS = 120

        fun isTooShortForGemma(clean: String): Boolean = clean.length < MIN_GEMMA_CHARS

        fun tooShortMessage(clean: String): String =
            "A leirat túl rövid az AI-összefoglalóhoz (${clean.length} karakter, legalább $MIN_GEMMA_CHARS kell), kivonat készült."
        private const val STYLED_RESPONSE_TOKENS = 1200
        /** A legutóbbi összefoglaló ellenőrzésének lépései (Beállítások → Haladó). */
        const val CHECK_LOG = "utolso_ellenorzes.txt"
        private const val BLOCK_TIMEOUT_MS = 240_000L
        private const val TOTAL_SUMMARY_MS = 10 * 60_000L

        /** A meleg Whisper-példány elengedése (pl. a Gemma betöltése előtt, memória miatt). */
        suspend fun releaseWarmWhisper() {
            releaseJob?.cancel(); releaseJob = null
            // 1.4: a zár nélkül egy épp futó (élő) átírás alól lőné ki a modellt
            warmMutex.withLock {
                runCatching { warmWhisper?.cleanup() }
                warmWhisper = null; warmModelPath = null
            }
        }

        /** A Kérdezz modul meleg Gemmája (1.5): két kérdés között bent marad, összefoglaló és átírás előtt felszabadul. */
        private var chatSession: GemmaSession? = null
        private var chatRelease: Job? = null

        private fun closeChatLocked() { chatSession?.closeAndWait(); chatSession = null }

        fun closeChatNow() { if (gemmaMutex.tryLock()) try { closeChatLocked() } finally { gemmaMutex.unlock() } }

        suspend fun askGemma(ctx: Context, prompt: String, maxTokens: Int, onStep: (String) -> Unit): String {
            val file = GemmaModel.file(ctx) ?: throw IllegalStateException("Nincs telepítve Gemma-modell (Beállítások → Modellek).")
            chatRelease?.cancel()
            if (gemmaMutex.isLocked) onStep("Várok, a Gemma épp összefoglalót készít…")
            return gemmaMutex.withLock {
                try {
                    val s = chatSession ?: run {
                        onStep("Gemma betöltése…"); releaseWarmWhisper(); System.gc()
                        GemmaSession.open(ctx, file).also { chatSession = it }
                    }
                    onStep("Gemma válaszol…")
                    s.generate(prompt, 120_000L, maxOutputTokens = maxTokens)
                } catch (e: Exception) { closeChatLocked(); throw e }
            }.also {
                chatRelease = warmScope.launch { delay(180_000L); gemmaMutex.withLock { closeChatLocked() } }
            }
        }

        val gemmaBusy: Boolean get() = gemmaMutex.isLocked

        /**
         * A szöveg mondathatáron vágott, legfeljebb [maxChars] hosszú blokkokra bontása.
         * Egy túl hosszú mondatot keményen vág. Tiszta függvény (unit teszt).
         */
        fun splitBlocks(text: String, maxChars: Int): List<String> {
            val limit = maxChars.coerceAtLeast(200)
            val sentences = text.trim().split(Regex("(?<=[.!?])\\s+|\\n+")).map { it.trim() }.filter { it.isNotEmpty() }
            val blocks = mutableListOf<String>()
            val cur = StringBuilder()
            for (sent in sentences) {
                var piece = sent
                while (piece.length > limit) {
                    if (cur.isNotEmpty()) { blocks += cur.toString(); cur.clear() }
                    blocks += piece.take(limit)
                    piece = piece.drop(limit)
                }
                if (cur.isNotEmpty() && cur.length + 1 + piece.length > limit) {
                    blocks += cur.toString(); cur.clear()
                }
                if (piece.isNotEmpty()) { if (cur.isNotEmpty()) cur.append(' '); cur.append(piece) }
            }
            if (cur.isNotEmpty()) blocks += cur.toString()
            return blocks
        }
        private val warmMutex = Mutex()
        /** Egyszerre csak egy Gemma lehet a memóriában (jegyzet-feldolgozás és stílusgomb együtt futhat). */
        private val gemmaMutex = Mutex()
        private val warmScope = CoroutineScope(
            SupervisorJob() + Dispatchers.Default)
        private var warmWhisper: Whisper? = null
        private var warmModelPath: String? = null
        private var releaseJob: Job? = null

        fun countSentences(text: String): Int =
            text.split(Regex("(?<=[.!?])\\s+|\\n+")).map { it.trim() }.filter { it.length >= 15 }.size

        fun hasLoop(text: String): Boolean {
            val sents = text.split(Regex("(?<=[.!?])\\s+"))
                .map { it.lowercase().replace(Regex("[^\\p{L}\\p{Nd} ]"), "").trim() }
                .filter { it.length > 15 }
            return sents.size != sents.toSet().size
        }

        fun removeLoopSentences(text: String): String {
            val rawSents = text.split(Regex("(?<=[.!?])\\s+")).map { it.trim() }.filter { it.isNotBlank() }
            val seen = mutableSetOf<String>()
            val result = mutableListOf<String>()
            for (s in rawSents) {
                val norm = s.lowercase().replace(Regex("[^\\p{L}\\p{Nd} ]"), "").trim()
                if (norm.length > 15) {
                    if (seen.contains(norm)) break
                    seen.add(norm)
                }
                result.add(s)
            }
            return result.joinToString(" ")
        }

        /**
         * Ismétlés-szűrő, amely MEGŐRZI a sortöréseket (markdown: címsorok, felsorolás, táblázat).
         * Egysoros szövegnél a régi mondatalapú szűrő fut. Többsorosnál az ismétlődő sor kimarad,
         * a 3. ismétlés után pedig (valódi hurok) a szöveg ott lezárul.
         */
        fun cleanLoops(text: String): String {
            if (!text.contains('\n')) return if (hasLoop(text)) removeLoopSentences(text) else text
            val seen = mutableSetOf<String>()
            val out = mutableListOf<String>()
            var repeats = 0
            for (line in text.lines()) {
                val norm = line.lowercase().replace(Regex("[^\\p{L}\\p{Nd} ]"), "").trim()
                if (norm.length > 15 && !seen.add(norm)) {
                    if (++repeats >= 3) break
                    continue
                }
                out += line
            }
            return out.joinToString("\n").trimEnd()
        }

        const val REJECT_RATIO = Coherence.REJECT_RATIO
        const val WARN_RATIO = Coherence.WARN_RATIO

        private val WORD = Regex("[\\p{L}\\p{Nd}]+")
        private val LIST_MARKER = Regex("^\\s*(\\|\\s*\\d+\\s*\\||\\d+[.)])")

        private fun stems(text: String): Set<String> = WORD.findAll(text)
            .map { it.value.lowercase() }
            .filter { it.length >= 4 && it !in Extractive.STOP }
            .map { it.take(5) }
            .toSet()

        fun checkCoherence(summaryText: String, sourceText: String, allowedText: String = ""): Coherence {
            val sourceStems = stems("$sourceText $allowedText")
            val summaryStems = WORD.findAll(summaryText)
                .map { it.value.lowercase() }
                .filter { it.length >= 4 && it !in Extractive.STOP }
                .map { it.take(5) }
                .toList()
            val ratio = if (sourceStems.isEmpty() || summaryStems.isEmpty()) 1.0
                else summaryStems.count { it in sourceStems }.toDouble() / summaryStems.size

            // Nevek: nagybetűs szó, amely nem mondat/sor/cella elején áll, és a forrásban (kisbetűsen) sincs.
            val names = linkedSetOf<String>()
            for (line in summaryText.lines()) {
                val sentences = line.split(Regex("(?<=[.!?:])\\s+|\\|"))
                for (sent in sentences) {
                    val words = WORD.findAll(sent.replace("*", " ")).map { it.value }.toList()
                    words.drop(1).filter { w ->
                        w.length >= 3 && w[0].isUpperCase() && w.drop(1).any { it.isLowerCase() } &&
                            w.lowercase().take(5) !in sourceStems
                    }.forEach { names += it }
                }
            }

            // Számok: a lista-/táblázatsorszámokat kihagyjuk.
            val sourceNumbers = Regex("\\d+").findAll("$sourceText $allowedText").map { it.value }.toSet()
            val numbers = linkedSetOf<String>()
            for (line in summaryText.lines()) {
                Regex("\\d+").findAll(line.replaceFirst(LIST_MARKER, " ")).map { it.value }
                    .filter { it !in sourceNumbers }.forEach { numbers += it }
            }
            return Coherence(ratio, names.take(5), numbers.take(5))
        }

        fun verifySourceCoherence(summaryText: String, sourceText: String, allowedText: String = ""): Boolean {
            val wordRegex = Regex("[\\p{L}\\p{Nd}]+")
            val sourceStems = wordRegex.findAll("$sourceText $allowedText")
                .map { it.value.lowercase() }
                .filter { it.length >= 4 && it !in Extractive.STOP }
                .map { it.take(5) }
                .toSet()
            if (sourceStems.isEmpty()) return true

            val summaryStems = wordRegex.findAll(summaryText)
                .map { it.value.lowercase() }
                .filter { it.length >= 4 && it !in Extractive.STOP }
                .map { it.take(5) }
                .toList()
            if (summaryStems.isEmpty()) return true

            val matches = summaryStems.count { it in sourceStems }
            val ratio = matches.toDouble() / summaryStems.size.toDouble()
            return ratio >= 0.60
        }

        fun echoesPrompt(result: String, prompt: String): Boolean {
            val start = prompt.take(40).trim()
            return start.isNotBlank() && result.contains(start, ignoreCase = true)
        }

        /**
         * Átfedő darabok szövegének összeillesztése. 1.3: a darab végén félbevágott, vagy a következő elején
         * rosszul hallott 1–2 szót is elhagyja („… Kovács Anna vállal.” + „Kovács Anna vállalta, hogy …”).
         */
        fun mergeOverlap(prev: String, next: String, maxWords: Int = 20): String {
            val a = prev.trim().split(Regex("\\s+")).filter { it.isNotBlank() }
            val b = next.trim().split(Regex("\\s+")).filter { it.isNotBlank() }
            if (a.isEmpty()) return next.trim()
            if (b.isEmpty()) return prev.trim()
            fun norm(s: String) = s.lowercase().replace(Regex("[^\\p{L}\\p{Nd}]"), "")
            val na = a.map(::norm); val nb = b.map(::norm)

            var bestLen = 0; var bestA = 0; var bestB = 0; var bestLoss = Int.MAX_VALUE
            for (lostA in 0..2) for (lostB in 0..2) {
                val endA = a.size - lostA
                for (len in minOf(maxWords, endA, b.size - lostB) downTo 1) {
                    if (!(0 until len).all { na[endA - len + it] == nb[lostB + it] }) continue
                    val words = na.subList(endA - len, endA)
                    // elhagyni csak akkor szabad, ha az egyezés nem véletlen (két apró szó kevés)
                    val exact = lostA == 0 && lostB == 0
                    val ok = if (exact) len >= 2 || words[0].length >= 4 else len >= 2 && words.any { it.length >= 4 }
                    if (!ok) continue
                    if (len > bestLen || (len == bestLen && lostA + lostB < bestLoss)) {
                        bestLen = len; bestA = endA; bestB = lostB + len; bestLoss = lostA + lostB
                    }
                    break
                }
            }
            if (bestLen == 0) return (a + b).joinToString(" ")
            return (a.subList(0, bestA) + b.subList(bestB, b.size)).joinToString(" ")
        }

        /**
         * Beszédszünet keresése egy 16 bites mono PCM-darab második felében (1.3). A szünet közepének
         * bájtpozícióját adja, vagy null-t, ha nincs elég csendes rész.
         */
        fun findQuietCut(pcm: ByteArray, sampleRate: Int, minSec: Double): Int? {
            val frame = sampleRate / 50                       // 20 ms
            val frames = pcm.size / 2 / frame
            val window = 15                                   // 300 ms
            val from = (minSec * 50).toInt()
            if (frames - window <= from) return null
            val rms = DoubleArray(frames) { f ->
                var sum = 0.0
                for (i in f * frame until (f + 1) * frame) {
                    val v = ((pcm[2 * i + 1].toInt() shl 8) or (pcm[2 * i].toInt() and 0xff)).toDouble()
                    sum += v * v
                }
                kotlin.math.sqrt(sum / frame)
            }
            val mean = rms.average()
            var best = -1; var bestLevel = Double.MAX_VALUE
            for (i in from..frames - window) {
                var level = 0.0
                for (k in 0 until window) level += rms[i + k]
                level /= window
                if (level <= bestLevel) { bestLevel = level; best = i }
            }
            return if (bestLevel <= mean * 0.3) (best + window / 2) * frame * 2 else null
        }

        /** Csendre jellemző kitalált Whisper-szöveg. 1.3: csak rövid darabnál, hogy valódi beszéd ne vesszen el. */
        fun isWhisperHallucination(text: String): Boolean {
            val clean = text.trim().lowercase()
            if (clean.length > 80) return false
            val phrases = listOf(
                "feliratozta", "köszönöm, hogy megnézték", "köszönöm a figyelmet",
                "amara.org", "[zene]", "(zene)", "feliratok"
            )
            return phrases.any { clean.contains(it) }
        }
    }
}
