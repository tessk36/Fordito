package hu.orajegyzet.ui

import hu.orajegyzet.ai.GemmaMode
import hu.orajegyzet.ai.ModelChecksum
import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import hu.orajegyzet.ai.GemmaModel
import hu.orajegyzet.ai.GemmaSession
import hu.orajegyzet.data.Settings
import kotlinx.coroutines.runBlocking
import java.io.File

/**
 * Offline modellek telepítése a rendszer fájlválasztójával (Storage Access
 * Framework) — adb nélkül. A felhasználó a telefon böngészőjével letölti a
 * fájlt a Letöltések mappába, majd itt importálja.
 *
 *  - Whisper: a kiválasztott ggml .bin bemásolása files/models/whisper.bin néven.
 *  - Gemma:   a kiválasztott .litertlm bemásolása RÖGZÍTETT néven
 *             (files/models/gemma.litertlm), az eredeti név a beállításokba kerül.
 */
object ModelImporter {

    data class Status(
        val gemmaInstalled: Boolean,
        val whisperInstalled: Boolean,
        val gemmaFileName: String? = null,
        val gemmaSizeBytes: Long = 0,
        /** Van modellfájl, de a LiteRT-LM nem tudja futtatni (pl. régi MediaPipe .task vagy sérült fájl). */
        val gemmaInvalidSizeBytes: Long = 0,
        val whisperSizeBytes: Long = 0,
        /** A Whisper-fájl fejlécéből kiolvasott típus (pl. „large-v3-turbo · q5_0”). */
        val whisperInfo: hu.orajegyzet.ai.ModelInfo.Whisper? = null
    )

    data class GemmaTestResult(val answer: String, val loadSeconds: Double, val answerSeconds: Double, val backend: String)

    data class GemmaImportResult(val originalName: String, val sizeBytes: Long, val loadSeconds: Double, val backend: String)

    private fun modelsDir(ctx: Context) = GemmaModel.modelsDir(ctx)

    fun status(ctx: Context): Status {
        val gemma = GemmaModel.file(ctx)
        val whisper = File(modelsDir(ctx), "whisper.bin").takeIf { it.isFile && it.length() > 0 }
        return Status(
            gemmaInstalled = gemma != null,
            whisperInstalled = whisper != null,
            whisperSizeBytes = whisper?.length() ?: 0,
            whisperInfo = whisper?.let { readWhisperInfo(it) },
            gemmaFileName = gemma?.name,
            gemmaSizeBytes = gemma?.length() ?: 0,
            gemmaInvalidSizeBytes = if (gemma == null) GemmaModel.invalidFile(ctx)?.length() ?: 0 else 0
        )
    }

    /** A nem futtatható (érvénytelen) Gemma-fájl törlése. */
    fun deleteInvalidGemma(ctx: Context): Boolean {
        var deleted = false
        while (true) {
            val f = GemmaModel.invalidFile(ctx) ?: break
            if (!f.delete()) break
            deleted = true
        }
        return deleted
    }

    /** Egy sikeres próba eredménye. */
    private data class Probe(
        val answer: String, val loadSeconds: Double, val answerSeconds: Double, val backend: String, val mode: GemmaMode
    )

    /**
     * Próbakérdés (1.3): csak értelmes magyar válasz számít sikernek. Ha a gyors GPU-számolás halandzsát ad,
     * a pontosabb számolást, az új GPU-eljárást, végül a processzort is megpróbálja (1.3.1).
     */
    private fun probe(ctx: Context, f: File, first: GemmaMode, onStep: (String) -> Unit): Probe {
        val reasons = mutableListOf<String>()
        // Ha egy mód natív hibával kiléptette az appot, a jelölő megmarad, és ezt a módot legközelebb kihagyjuk.
        val running = File(modelsDir(ctx), "gemma.probing")
        val key = { m: GemmaMode -> "${m.name} ${f.length()}" }
        val crashed = File(modelsDir(ctx), "gemma.crashed")
        if (running.exists()) { crashed.appendText(running.readText() + "\n"); running.delete() }
        val skip = if (crashed.exists()) crashed.readLines().toSet() else emptySet()
        val modes = (listOf(first) + GemmaMode.entries).distinct()
        for ((i, mode) in modes.withIndex()) {
            if (key(mode) in skip) { reasons += "${mode.label}: korábban kiléptette az appot, kihagyva"; continue }
            onStep("Gemma próba ${i + 1}/${modes.size}: ${mode.label}…")
            running.writeText(key(mode))
            try {
                hu.orajegyzet.ai.OfflinePipeline.closeChatNow()
                val session = GemmaSession.open(ctx, f, mode = mode)
                try {
                    val t0 = System.currentTimeMillis()
                    val answer = session.generate(hu.orajegyzet.ai.GemmaCheck.PROMPT, 180_000L, maxOutputTokens = 80)
                    if (hu.orajegyzet.ai.GemmaCheck.answerOk(answer)) {
                        return Probe(answer, session.loadMillis / 1000.0, (System.currentTimeMillis() - t0) / 1000.0,
                            session.backendLabel, mode)
                    }
                    reasons += "${mode.label}: értelmetlen válasz („${answer.take(25)}…”)"
                } finally {
                    session.closeAndWait()
                }
            } catch (t: hu.orajegyzet.ai.GemmaTimeoutException) {
                // A beragadt motor memóriát foglal, mellette új betöltés nem indítható biztonságosan.
                throw hu.orajegyzet.ai.GemmaTimeoutException((reasons + "${mode.label}: ${t.message}").joinToString(" | "))
            } catch (t: Throwable) {
                reasons += "${mode.label}: ${t.message ?: t.javaClass.simpleName}"
            } finally {
                running.delete()
            }
        }
        throw IllegalStateException(reasons.joinToString(" | "))
    }

    /** Modell teszt: betöltés + egy rövid magyar kérdés, időméréssel. Hibánál érthető kivételt dob. */
    fun testGemma(ctx: Context, onStep: (String) -> Unit = {}): GemmaTestResult {
        val f = GemmaModel.file(ctx) ?: error("Nincs futtatható Gemma-modell telepítve.")
        try {
            val p = probe(ctx, f, GemmaModel.mode(ctx), onStep)
            GemmaModel.setMode(ctx, p.mode)
            return GemmaTestResult(p.answer, p.loadSeconds, p.answerSeconds, p.backend)
        } catch (t: Throwable) {
            onStep("A modellfájl ellenőrzése…")
            val state = runCatching {
                ModelChecksum.verify(f.length(), f.inputStream().use { ModelChecksum.copy(it, null) })
            }.getOrDefault(ModelChecksum.Result.UNKNOWN)
            if (state == ModelChecksum.Result.DAMAGED) throw IllegalStateException(
                "A telepített Gemma-fájl SÉRÜLT, ezért ír halandzsát. Töltsd le újra, és importáld.", t)
            throw IllegalStateException("Ez a Gemma nem használható ezen a telefonon." +
                (if (state == ModelChecksum.Result.INTACT) " A fájl ép." else "") + " ${t.message ?: t.javaClass.simpleName}", t)
        }
    }

    private fun readWhisperInfo(f: File): hu.orajegyzet.ai.ModelInfo.Whisper? = runCatching {
        val buf = ByteArray(hu.orajegyzet.ai.ModelInfo.WHISPER_HEADER_BYTES)
        val n = f.inputStream().use { it.read(buf) }
        if (n < buf.size) null else hu.orajegyzet.ai.ModelInfo.parseWhisperHeader(buf)
    }.getOrNull()

    fun importWhisper(ctx: Context, uri: Uri) {
        var originalName = "whisper.bin"
        ctx.contentResolver.query(uri, null, null, null, null)?.use {
            if (it.moveToFirst()) {
                val idx = it.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                if (idx >= 0) it.getString(idx)?.let { n -> originalName = n }
            }
        }
        val head = ByteArray(hu.orajegyzet.ai.ModelInfo.WHISPER_HEADER_BYTES)
        val got = ctx.contentResolver.openInputStream(uri)?.use { it.read(head) } ?: -1
        check(got == head.size && hu.orajegyzet.ai.ModelInfo.parseWhisperHeader(head) != null) {
            "Ez nem Whisper ggml modell (.bin). A whisper.cpp oldaláról töltsd le, pl. ggml-large-v3-turbo-q5_0.bin."
        }
        val target = File(modelsDir(ctx), "whisper.bin")
        val tmp = File(modelsDir(ctx), "whisper.bin.part")
        ctx.contentResolver.openInputStream(uri).use { input ->
            requireNotNull(input) { "Nem olvasható a kiválasztott fájl" }
            tmp.outputStream().use { out -> input.copyTo(out, 1 shl 20) }
        }
        check(tmp.length() > 10_000_000) { tmp.delete(); "A fájl gyanúsan kicsi — biztosan Whisper .bin modell?" }
        target.delete(); check(tmp.renameTo(target)) { "Nem sikerült véglegesíteni" }
        runBlocking { Settings.setWhisperModelName(ctx, originalName) }
    }

    /**
     * Gemma importálása. Hibánál kivételt dob, magyar, felhasználónak szóló üzenettel.
     * Siker esetén próbabetöltést is végez (GPU, hiba esetén CPU; rövid prompt).
     */
    fun importGemma(ctx: Context, uri: Uri, onStep: (String) -> Unit = {}): GemmaImportResult {
        var originalName = "gemma"
        var declaredSize = -1L
        ctx.contentResolver.query(uri, null, null, null, null)?.use {
            if (it.moveToFirst()) {
                val idx = it.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                if (idx >= 0) it.getString(idx)?.let { n -> originalName = n }
                val sIdx = it.getColumnIndex(OpenableColumns.SIZE)
                if (sIdx >= 0 && !it.isNull(sIdx)) declaredSize = it.getLong(sIdx)
            }
        }

        val header = ByteArray(8)
        val read = ctx.contentResolver.openInputStream(uri)?.use { it.read(header) } ?: -1
        check(read > 0) { "Nem olvasható a kiválasztott fájl." }
        val format = GemmaModel.detectFormat(header, originalName)
        GemmaModel.rejectionMessage(format, originalName)?.let { error(it) }

        // Szabad hely ellenőrzése (a modell + 200 MB tartalék)
        if (declaredSize > 0) {
            val free = modelsDir(ctx).usableSpace
            check(free > declaredSize + 200_000_000L) {
                "Nincs elég szabad hely: kell kb. %.1f GB, szabad %.1f GB.".format(
                    (declaredSize + 200_000_000L) / 1e9, free / 1e9)
            }
        }

        val target = File(modelsDir(ctx), GemmaModel.MODEL_NAME)
        val tmp = File(modelsDir(ctx), "${GemmaModel.MODEL_NAME}.part")
        tmp.delete()

        var lastPercent = -1
        val sha = try {
            ctx.contentResolver.openInputStream(uri).use { input ->
                requireNotNull(input) { "Nem olvasható a kiválasztott fájl." }
                tmp.outputStream().use { out ->
                    ModelChecksum.copy(input, out) { done ->
                        val percent = if (declaredSize > 0) (done * 100 / declaredSize).toInt() else 0
                        if (percent != lastPercent) { lastPercent = percent; onStep("Gemma másolása és ellenőrzése: $percent%") }
                    }
                }
            }
        } catch (t: Throwable) {
            tmp.delete()
            throw IllegalStateException("A fájl másolása megszakadt (${t.message ?: t.javaClass.simpleName}). " +
                "Ha a fájl felhőben vagy egy másik appban van, előbb töltsd le a telefonra, " +
                "és a Fájlok → Letöltések mappából válaszd ki.", t)
        }
        if (tmp.length() <= GemmaModel.MIN_SIZE_BYTES) {
            tmp.delete()
            error("A fájl gyanúsan kicsi — biztosan Gemma .litertlm modell?")
        }
        if (declaredSize > 0 && tmp.length() != declaredSize) {
            tmp.delete()
            error("A fájl csak részben másolódott át (${tmp.length()} / $declaredSize bájt). Próbáld újra.")
        }

        val checksum = ModelChecksum.verify(tmp.length(), sha)
        if (checksum == ModelChecksum.Result.DAMAGED) {
            tmp.delete()
            error("A letöltött fájl SÉRÜLT: a mérete jó, de a tartalma nem egyezik a Google eredetijével. " +
                "Töröld a Letöltések mappából, és töltsd le újra, lehetőleg stabil Wi-Fi-n.")
        }

        // 1.2.2: a próba a régi modell mellett fut; a régi csak sikeres próba után törlődik.
        modelsDir(ctx).listFiles()?.filter { it.name.startsWith("gemma-uj") }?.forEach { it.delete() }
        val candidate = File(modelsDir(ctx), "gemma-uj-${System.currentTimeMillis()}.litertlm")
        check(tmp.renameTo(candidate)) { tmp.delete(); "Nem sikerült véglegesíteni a modellfájlt." }
        val hadModel = GemmaModel.file(ctx) != null

        fun activate() {
            modelsDir(ctx).listFiles()?.filter {
                it.isFile && it != candidate && it.name.lowercase().startsWith("gemma")
            }?.forEach { it.delete() }
            check(candidate.renameTo(target)) { "Nem sikerült véglegesíteni a modellfájlt." }
            runBlocking { Settings.setGemmaModelName(ctx, originalName) }
        }

        val probe = try {
            probe(ctx, candidate, GemmaMode.FAST, onStep)
        } catch (t: Throwable) {
            val reason = (if (checksum == ModelChecksum.Result.INTACT) "A fájl ép. " else "") + "Ok: ${t.message ?: t.javaClass.simpleName}"
            if (hadModel) {
                candidate.delete()
                throw IllegalStateException("Az új modell nem ment át a próbán, ezért a korábbi Gemma maradt használatban. " +
                    "$reason Zárd be teljesen az appot, mielőtt újra próbálod.", t)
            }
            if (t is hu.orajegyzet.ai.GemmaTimeoutException) {
                activate()
                throw IllegalStateException("A modell bekerült, de a próbája túl sokáig tartott, ezért lehet, hogy nem fog működni. " +
                    "$reason Zárd be teljesen az appot, majd nyomd meg a „Gemma modell teszt” gombot.", t)
            }
            candidate.delete()
            throw IllegalStateException("Ez a Gemma nem használható ezen a telefonon, ezért nem telepítettem. $reason", t)
        }
        activate()
        GemmaModel.setMode(ctx, probe.mode)

        return GemmaImportResult(originalName, target.length(), probe.loadSeconds, probe.backend)
    }

    /** Régi (1.0.3 előtti) Vosk-modell törlése: a Vosk 1.0.4-től nincs az appban. */
    fun deleteLegacyVosk(ctx: Context): Boolean {
        val dirs = listOf(File(modelsDir(ctx), "vosk-hu"), File(modelsDir(ctx), "vosk-hu.part"))
        var deleted = false
        dirs.filter { it.exists() }.forEach { deleted = it.deleteRecursively() || deleted }
        return deleted
    }
}
