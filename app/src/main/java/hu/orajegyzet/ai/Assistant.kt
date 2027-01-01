package hu.orajegyzet.ai

import android.content.Context
import hu.orajegyzet.data.Db
import hu.orajegyzet.data.Settings
import hu.orajegyzet.rec.QuestionMic
import kotlinx.coroutines.CancellationException

/**
 * A Kérdezz, a diktálás és az adatlapok motorja (1.5.8): a Beállításokban választott mód itt is érvényes.
 * A belsőnek jelölt irat szövege módtól függetlenül a telefonon marad.
 */
object Assistant {
    const val GEMINI = "Gemini"
    const val LOCAL = "Gemma, a telefonon"
    data class Reply(val text: String, val engine: String, val note: String? = null)

    /** Mi okból készül helyben, ha a mód szerint Gemini lenne; null, ha mehet a Geminihez vagy a mód Offline. */
    fun whyLocal(step: EngineRouting.Step, localOnly: Boolean): String? = when {
        step == EngineRouting.Step.LOCAL -> null
        localOnly -> "Belsőnek jelölt irat is van benne, ezért a telefonon készült."
        step == EngineRouting.Step.WAIT_NETWORK -> "Most nincs megfelelő hálózat a Geminihez, ezért a telefonon készült."
        step == EngineRouting.Step.NEED_KEY -> "Nincs Gemini API-kulcs, ezért a telefonon készült."
        else -> null
    }

    /** Készülhet-e most adatlap ehhez az irathoz. */
    suspend fun ready(ctx: Context, localOnly: Boolean): Boolean =
        (!localOnly && ModeSelector.canUseGeminiNow(ctx, Settings.get(ctx))) ||
            (GemmaModel.file(ctx) != null && Db.get(ctx).noteDao().activeRecording() == null)

    /** A [prompt] paramétere igaz, ha a szöveg a Geminihez megy. */
    suspend fun ask(ctx: Context, localOnly: Boolean, maxTokens: Int, onStep: (String) -> Unit, prompt: (Boolean) -> String): Reply {
        val s = Settings.get(ctx)
        val step = ModeSelector.plan(ctx, s).summary
        var note = whyLocal(step, localOnly)
        if (step == EngineRouting.Step.GEMINI && !localOnly) try {
            onStep("Gemini válaszol…")
            val t = GeminiPipeline(s.geminiApiKey, s.geminiModel, readSec = 90).generateFreeText(prompt(true),
                system = "Magyarul válaszolsz, tömören, kizárólag a kapott szöveg alapján. Pontosan a kért formát követed.")
            if (t.isNotBlank()) return Reply(t, GEMINI)
            note = "A Gemini üres választ adott, ezért a telefonon készült."
        } catch (e: CancellationException) { throw e } catch (e: Exception) {
            note = "A Gemini nem válaszolt (${e.message}), ezért a telefonon készült."
            if (GemmaModel.file(ctx) == null) throw e
        }
        check(Db.get(ctx).noteDao().activeRecording() == null) { "Felvétel közben a Gemma pihen. Állítsd le a felvételt, és próbáld újra." }
        return Reply(OfflinePipeline.askGemma(ctx, prompt(false), maxTokens, onStep), LOCAL, note)
    }

    suspend fun dictatesInCloud(ctx: Context, localOnly: Boolean): Boolean =
        !localOnly && ModeSelector.plan(ctx, Settings.get(ctx)).transcript == EngineRouting.Step.GEMINI

    suspend fun whisper(ctx: Context): OfflinePipeline {
        val s = Settings.get(ctx)
        return OfflinePipeline(ctx.applicationContext, false, s.whisperThreads, keepWarm = true, warmMinutes = 2, whisperPrompt = WhisperPrompt.build(s.whisperGlossary))
    }

    /** Egy szóban feltett kérdés szövege; üres, ha nem volt benne beszéd. */
    suspend fun dictate(ctx: Context, pcm: ByteArray, localOnly: Boolean): String {
        if (!QuestionMic.hasSound(pcm)) return ""
        val raw = if (dictatesInCloud(ctx, localOnly)) try {
            val s = Settings.get(ctx)
            GeminiPipeline(s.geminiApiKey, s.geminiModel, readSec = 60).transcribeShort(QuestionMic.wav(pcm), s.whisperGlossary)
        } catch (e: CancellationException) { throw e } catch (e: Exception) {
            if (java.io.File(ctx.filesDir, "models/whisper.bin").length() == 0L) throw e
            whisper(ctx).transcribePiece(QuestionMic.padded(pcm))
        } else whisper(ctx).transcribePiece(QuestionMic.padded(pcm))
        return if (OfflinePipeline.isWhisperHallucination(raw)) "" else raw.replace(Regex("\\s+"), " ").trim()
    }
}
