package hu.orajegyzet.work

import android.app.Notification
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import androidx.work.*
import hu.orajegyzet.App
import hu.orajegyzet.MainActivity
import hu.orajegyzet.R
import hu.orajegyzet.ai.EngineRouting.Step
import hu.orajegyzet.ai.Extractive
import hu.orajegyzet.ai.GeminiPipeline
import hu.orajegyzet.ai.ModeSelector
import hu.orajegyzet.ai.NoteResult
import hu.orajegyzet.ai.OfflinePipeline
import hu.orajegyzet.ai.SummaryEngine
import hu.orajegyzet.ai.WhisperPrompt
import android.util.Log
import hu.orajegyzet.data.Db
import hu.orajegyzet.data.Note
import hu.orajegyzet.data.NoteStatus
import hu.orajegyzet.data.Settings
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.withTimeout
import java.io.File
import java.util.concurrent.TimeUnit

/**
 * Egy felvétel feldolgozása: mód kiválasztása (offline/online), pipeline
 * futtatása, eredmény mentése.
 */
class ProcessingWorker(ctx: Context, params: WorkerParameters) : CoroutineWorker(ctx, params) {

    override suspend fun getForegroundInfo(): ForegroundInfo {
        val n = Notification.Builder(applicationContext, App.CH_REC)
            .setSmallIcon(R.drawable.ic_stat_note)
            .setContentTitle("Jegyzet feldolgozása")
            .setContentText("A felvétel átírása és összefoglalása folyamatban…")
            .setOngoing(true)
            .build()
        return if (Build.VERSION.SDK_INT >= 34)
            ForegroundInfo(FG_ID, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
        else
            ForegroundInfo(FG_ID, n)
    }

    override suspend fun doWork(): Result {
        val noteId = inputData.getLong(KEY_NOTE_ID, -1)
        if (noteId < 0) return Result.failure()
        runCatching { setForeground(getForegroundInfo()) }

        val db = Db.get(applicationContext)
        val dao = db.noteDao()
        val note = dao.byId(noteId) ?: return Result.failure()
        val settings = Settings.get(applicationContext)
        val forceLocal = inputData.getBoolean(KEY_FORCE_LOCAL, false)
        val waited = inputData.getBoolean(KEY_WAITED, false)
        val plan = ModeSelector.plan(applicationContext, settings, forceLocal, waited)
        val dateLabel = "${note.dateIso} %d:%02d".format(note.startMin / 60, note.startMin % 60)
        val resummarize = inputData.getBoolean(KEY_RESUMMARIZE, false)

        val audio = note.audioPath?.let { File(it) }
        var lastStep: String? = null
        val step: suspend (String) -> Unit = { text ->
            lastStep = text
            runCatching { dao.setProgress(noteId, text) }
        }
        Log.i("FuleloAI", "mode=${settings.procMode} forceLocal=$forceLocal plan=$plan model=${settings.geminiModel}")

        // ÚJRA-ÖSSZEFOGLALÁS / HANG FELDOLGOZÁS:
        // Ha van leirat, arról dolgozik. Ha nincs leirat, de megvan a hangfájl, átvált teljes hangfeldolgozásra!
        if (resummarize && note.transcript.isNotBlank()) {
            if (plan.summary == Step.WAIT_NETWORK || plan.summary == Step.NEED_KEY) {
                dao.update(note.copy(status = NoteStatus.DONE, progress = null,
                    summary = note.summary.ifBlank { Extractive.summarize(note.transcript, 8) },
                    summaryEngine = note.summaryEngine ?: SummaryEngine.EXTRACTIVE,
                    summaryWarning = if (plan.summary == Step.NEED_KEY) NO_KEY else WAITING))
                if (plan.summary == Step.WAIT_NETWORK) enqueueWhenOnline(applicationContext, noteId, true, settings.wifiOnly)
                return Result.success()
            }
            val gemini = plan.summary == Step.GEMINI
            dao.update(note.copy(status = NoteStatus.PROCESSING,
                progress = if (gemini) "Összefoglaló: Gemini" else "Összefoglaló előkészítése…", error = ""))
            return try {
                val pipeline = if (gemini)
                    hu.orajegyzet.ai.GeminiGate.open(applicationContext, settings)
                else OfflinePipeline(applicationContext, settings.useGemma,
                    summaryBlockChars = settings.summaryBlockChars, onProgress = step)
                val r = withTimeout(20 * 60_000L) {
                    if (gemini) geminiSummary(noteId, settings, note.transcript, note.subject, dateLabel, note.lessonId != null)
                    else pipeline.resummarize(note.transcript, note.subject, dateLabel, note.lessonId != null)
                }
                // 1.4.4: a feldolgozás közben kézzel javított leiratot a kész eredmény nem írhatja felül
                val now = dao.byId(noteId) ?: note
                dao.update(now.copy(status = NoteStatus.DONE, summary = r.summary,
                    // 1.3.9: a gyanús szavak mögé zárójelben javaslat kerülhet
                    transcript = if (now.transcript == note.transcript && r.engine == SummaryEngine.GEMMA && r.transcript.isNotBlank())
                        r.transcript else now.transcript,
                    structured = r.structured, keywords = r.keywords.joinToString(", "), error = "",
                    summaryEngine = r.engine ?: if (gemini) SummaryEngine.GEMINI else null,
                    processedOnline = if (gemini) true else note.processedOnline,
                    summaryWarning = r.warning, progress = null))
                // a hálózatra várt első összefoglaló döntései és feladatai is bekerülnek a projektbe
                if (waited) saveExtracted(db, note, r)
                Result.success()
            } catch (e: TimeoutCancellationException) {
                // 1.4.4: a régi figyelmeztetés ne maradjon ott a valódi ok helyett
                dao.update((dao.byId(noteId) ?: note).copy(status = NoteStatus.DONE, progress = null, error = "",
                    summaryWarning = "Az új összefoglaló túl sokáig tartott, az előző látható. Próbáld újra."))
                Result.failure()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (waited && e is java.io.IOException && runAttemptCount < 3) {
                    dao.update(note.copy(status = NoteStatus.DONE, progress = null, summaryWarning = WAITING))
                    return Result.retry()
                }
                dao.update((dao.byId(noteId) ?: note).copy(status = NoteStatus.DONE, progress = null, error = "",
                    summaryWarning = "Az új összefoglaló nem készült el (${if (gemini) "Gemini" else "Gemma"}: ${e.message}). Az előző látható, próbáld újra."))
                Result.failure()
            }
        }

        if (audio == null || !audio.exists()) {
            if (note.transcript.isBlank()) {
                dao.update(note.copy(status = NoteStatus.ERROR, error = "Hiányzó leirat és hangfájl"))
                return Result.failure()
            }
        }

        // 1.3: Online módban hálózat vagy kulcs nélkül a felvétel vár; helyben csak kérésre készül el.
        if (audio != null && audio.exists()) when (plan.transcript) {
            Step.WAIT_NETWORK -> {
                dao.update(note.copy(status = NoteStatus.QUEUED, progress = "$PAUSED Hálózatra vár (Online mód)", error = ""))
                enqueueWhenOnline(applicationContext, noteId, false, settings.wifiOnly)
                return Result.success()
            }
            Step.NEED_KEY -> {
                dao.update(note.copy(status = NoteStatus.QUEUED, progress = "$PAUSED Hiányzik a Gemini API-kulcs (Online mód)", error = ""))
                return Result.success()
            }
            else -> Unit
        }
        val online = plan.transcript == Step.GEMINI
        dao.update(note.copy(status = NoteStatus.PROCESSING,
            progress = if (online) "Leirat és elemzés: Gemini (${settings.geminiModel})" else "Leirat előkészítése (Whisper)…"))

        // 1.1.4: Whisper-szótár (téma + nevek, szakszavak) és pontosabb mód
        val whisperPrompt = WhisperPrompt.build(settings.whisperGlossary, note.subject)
        // 1.4: a korlát a felvétel hosszához igazodik (a fix 30 perc a hosszú megbeszélést megszakította)
        val audioSec = audio?.let { it.length() / (if (it.name.endsWith(".wav")) 32_000 else 8_000) } ?: 0L
        val transcribeTimeout = maxOf(30 * 60_000L, audioSec * 1000 * (if (settings.whisperAccurate) 6 else 4))
        val liveStarted = hu.orajegyzet.rec.LiveTranscriber.pcmFile(applicationContext, noteId).length() > 0

        return try {
            val r = if (online && audio != null && audio.exists()) {
                val res = hu.orajegyzet.ai.GeminiGate.open(applicationContext, settings)
                    .process(audio.absolutePath, note.subject, dateLabel, note.lessonId != null)

                // Biztonsági ellenőrzés: Ha a Gemini nem adott leiratot, de megvan a helyi hangfájl, futtassuk le a Whisper-t helyben!
                var validTranscript = res.transcript
                if (validTranscript.isBlank()) {
                    runCatching {
                        step("A Gemini nem adott leiratot – leirat helyben (Whisper)")
                        val offline = OfflinePipeline(
                            applicationContext, false, settings.whisperThreads,
                            settings.keepModelWarm, settings.warmMinutes, settings.summaryBlockChars,
                            settings.whisperChunkSec, settings.whisperOverlapSec, step,
                            whisperPrompt = whisperPrompt, whisperAccurate = settings.whisperAccurate
                        )
                        validTranscript = offline.transcribeOnly(audio.absolutePath)
                    }
                }
                val full = structured(settings, res.copy(transcript = validTranscript.ifBlank { note.transcript },
                    engine = res.engine ?: SummaryEngine.GEMINI))
                if (settings.summaryEnabled) full else transcriptOnly(full.transcript)
            } else if (audio != null && audio.exists()) {
                val pipeline = OfflinePipeline(
                    applicationContext, settings.useGemma, settings.whisperThreads,
                    settings.keepModelWarm, settings.warmMinutes, settings.summaryBlockChars,
                    settings.whisperChunkSec, settings.whisperOverlapSec, step,
                    whisperPrompt = whisperPrompt, whisperAccurate = settings.whisperAccurate)
                val transcript = withTimeout(transcribeTimeout) {
                    val partialSaver: suspend (String) -> Unit = { partial ->
                        if (settings.stagedDisplay) dao.update(note.copy(status = NoteStatus.PROCESSING, transcript = partial,
                            processedOnline = false, summary = "(leirat készül…)", error = "",
                            progress = lastStep))
                    }
                    if (liveStarted) pipeline.finishLive(noteId, partialSaver)
                    else pipeline.transcribeOnly(audio.absolutePath, partialSaver)
                }
                if (!settings.summaryEnabled) transcriptOnly(transcript) else {
                    dao.update(note.copy(status = NoteStatus.PROCESSING, transcript = transcript,
                        processedOnline = false, summary = "(összefoglaló készül…)", error = "",
                        progress = if (plan.summary == Step.GEMINI) "Összefoglaló: Gemini" else "Összefoglaló előkészítése…"))
                    when (plan.summary) {
                        Step.LOCAL -> withTimeout(20 * 60_000L) {
                            pipeline.finishSummary(transcript, note.subject, dateLabel, note.lessonId != null)
                        }
                        Step.GEMINI -> if (transcript.isBlank()) extract(transcript, "A leirat üres, nincs mit összefoglalni.")
                            else try {
                                geminiSummary(noteId, settings, transcript, note.subject, dateLabel, note.lessonId != null)
                                    .copy(engine = SummaryEngine.GEMINI)
                            } catch (e: CancellationException) {
                                throw e
                            } catch (e: Exception) {
                                extract(transcript, "A Gemini nem készítette el az összefoglalót (${e.message}). Kivonat látható.")
                            }
                        Step.WAIT_NETWORK -> extract(transcript, WAITING)
                        Step.NEED_KEY -> extract(transcript, NO_KEY)
                    }
                }
            } else {
                throw RuntimeException("Nincs elérhető hangfájl a feldolgozáshoz.")
            }

            dao.update(
                note.copy(
                    status = NoteStatus.DONE,
                    transcript = r.transcript,
                    summary = r.summary,
                    structured = r.structured,
                    keywords = r.keywords.joinToString(", "),
                    processedOnline = online || r.engine == SummaryEngine.GEMINI,
                    error = "",
                    summaryEngine = r.engine,
                    summaryWarning = r.warning,
                    progress = null
                )
            )

            hu.orajegyzet.rec.LiveTranscriber.delete(applicationContext, noteId)
            // Kinyert döntések és feladatok mentése az aktív projekthez
            saveExtracted(db, note, r)
            if (r.warning == WAITING) enqueueWhenOnline(applicationContext, noteId, true, settings.wifiOnly)

            if (audio != null && audio.exists()) {
                AudioCleanupWorker.schedule(applicationContext, audio.absolutePath, noteId, settings.audioRetentionMin)
            }
            notifyDone(note.subject, noteId)
            Result.success()
        } catch (e: TimeoutCancellationException) {
            dao.update(note.copy(status = NoteStatus.ERROR, progress = null,
                error = "Offline feldolgozás időtúllépés. Próbáld a kisebb q5 Whisper modellt, vagy kapcsold ki a Gemmát a Beállításokban."))
            Result.failure()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (runAttemptCount < 2) {
                dao.update(note.copy(status = NoteStatus.QUEUED, progress = "Újrapróbálás hamarosan…",
                    error = e.message ?: "ismeretlen hiba"))
                Result.retry()
            } else {
                dao.update(note.copy(status = NoteStatus.ERROR, progress = null, error = e.message ?: "ismeretlen hiba"))
                Result.failure()
            }
        }
    }

    private suspend fun saveExtracted(db: Db, note: Note, r: NoteResult) {
        val targetProjectId = note.projectId ?: "prj-01"
        r.decisions.forEach { dec ->
            db.projectEventDao().insert(dec.copy(projectId = targetProjectId, sourceMeetingId = note.id.toString()))
        }
        r.tasks.forEach { task -> db.ganttTaskDao().insert(task.copy(projectId = targetProjectId)) }
    }

    /** Gemini-összefoglaló a leiratból; átmeneti hibánál (túlterhelés, hálózat) egyszer újrapróbálja (1.4.4). */
    private suspend fun geminiSummary(noteId: Long, s: hu.orajegyzet.data.AppSettings, transcript: String, subject: String, date: String, lesson: Boolean): NoteResult {
        hu.orajegyzet.ai.MaskBook.learn(applicationContext, noteId, transcript)
        val call = suspend { hu.orajegyzet.ai.GeminiGate.open(applicationContext, s).resummarize(transcript, subject, date, lesson) }
        val r = try { call() } catch (e: CancellationException) { throw e } catch (e: Exception) {
            val passing = e is java.io.IOException || (e as? hu.orajegyzet.ai.GeminiHttpException)?.code in listOf(429, 500, 503)
            if (!passing) throw e
            kotlinx.coroutines.delay(4_000)
            call()
        }
        return structured(s, r)
    }

    /** 1.4.4: a Gemini is ugyanazt a kötött szerkezetet adja, mint a Gemma (név szerinti feladatok, döntések, nyitott kérdések). */
    private suspend fun structured(s: hu.orajegyzet.data.AppSettings, r: NoteResult): NoteResult {
        if (r.transcript.isBlank()) return r
        val text = runCatching {
            hu.orajegyzet.ai.GeminiGate.open(applicationContext, s).generateFreeText(hu.orajegyzet.ai.SummaryStyles.DEFAULT,
                hu.orajegyzet.ai.SummaryTidy.prepare(hu.orajegyzet.ai.SpellFix.resolved(r.transcript)))
        }.onFailure { Log.w("FuleloAI", "kötött Gemini-összefoglaló: ${it.message}") }.getOrNull()
        if (text.isNullOrBlank()) return r
        return r.copy(summary = hu.orajegyzet.ai.SummaryTidy.polish(hu.orajegyzet.ai.SummaryTidy.tidy(text.trim()), r.transcript), structured = "", keywords = emptyList())
    }

    private fun transcriptOnly(transcript: String) = NoteResult(transcript, "", "", emptyList())

    /** Leirat + helyi kivonat, az okkal együtt. */
    private fun extract(transcript: String, why: String) = NoteResult(
        transcript, Extractive.summarize(transcript, 8), Extractive.bulletNotes(transcript, 6),
        Extractive.keywords(transcript, 8), engine = SummaryEngine.EXTRACTIVE, warning = why)

    private fun notifyDone(subject: String, noteId: Long) {
        val pi = PendingIntent.getActivity(
            applicationContext, noteId.toInt(),
            Intent(applicationContext, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val n = Notification.Builder(applicationContext, App.CH_DONE)
            .setSmallIcon(R.drawable.ic_stat_note)
            .setContentTitle("Kész a jegyzet: $subject")
            .setContentText("Koppints a megnyitáshoz")
            .setContentIntent(pi)
            .setAutoCancel(true)
            .build()
        applicationContext.getSystemService(NotificationManager::class.java)
            .notify(1000 + noteId.toInt(), n)
    }

    companion object {
        const val KEY_NOTE_ID = "noteId"
        const val KEY_RESUMMARIZE = "resummarize"
        const val KEY_FORCE_LOCAL = "forceLocal"
        const val KEY_WAITED = "waited"
        /** A várakozó jegyzet haladás-szövegének eleje; a lista ebből tudja, hogy gombot kell mutatnia. */
        const val PAUSED = "⏸"
        const val WAITING = "Az összefoglaló a hálózatra vár, magától elkészül. Addig kivonat látható."
        const val NO_KEY = "Nincs elmentett Gemini API-kulcs (Beállítások → Gemini, majd Mentés), ezért nem készült új összefoglaló."
        const val FG_ID = 4242

        /** Folytatás, amint van megfelelő hálózat. */
        private fun enqueueWhenOnline(ctx: Context, noteId: Long, resummarize: Boolean, wifiOnly: Boolean) {
            val req = OneTimeWorkRequestBuilder<ProcessingWorker>()
                .setInputData(workDataOf(KEY_NOTE_ID to noteId, KEY_RESUMMARIZE to resummarize, KEY_WAITED to true))
                .setConstraints(Constraints.Builder()
                    .setRequiredNetworkType(if (wifiOnly) NetworkType.UNMETERED else NetworkType.CONNECTED).build())
                .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 30, TimeUnit.SECONDS)
                .build()
            WorkManager.getInstance(ctx).enqueueUniqueWork("wait_$noteId", ExistingWorkPolicy.REPLACE, req)
        }

        /** Várakozó felvétel elindítása: helyben (Whisper + Gemma), vagy újra a beállított módban. */
        fun processPaused(ctx: Context, noteId: Long, local: Boolean) {
            val wm = WorkManager.getInstance(ctx)
            wm.cancelUniqueWork("wait_$noteId")
            val req = OneTimeWorkRequestBuilder<ProcessingWorker>()
                .setInputData(workDataOf(KEY_NOTE_ID to noteId, KEY_FORCE_LOCAL to local))
                .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 30, TimeUnit.SECONDS)
                .build()
            wm.enqueueUniqueWork("process_$noteId", ExistingWorkPolicy.REPLACE, req)
        }

        fun resummarize(ctx: Context, noteId: Long, local: Boolean = false) {
            WorkManager.getInstance(ctx).cancelUniqueWork("wait_$noteId")
            val req = OneTimeWorkRequestBuilder<ProcessingWorker>()
                .setInputData(workDataOf(KEY_NOTE_ID to noteId, KEY_RESUMMARIZE to true, KEY_FORCE_LOCAL to local))
                .build()
            WorkManager.getInstance(ctx)
                .enqueueUniqueWork("resummarize_$noteId", ExistingWorkPolicy.REPLACE, req)
        }

        fun reprocessAudio(ctx: Context, noteId: Long) {
            val req = OneTimeWorkRequestBuilder<ProcessingWorker>()
                .setInputData(workDataOf(KEY_NOTE_ID to noteId, KEY_RESUMMARIZE to false))
                .build()
            WorkManager.getInstance(ctx)
                .enqueueUniqueWork("reprocess_$noteId", ExistingWorkPolicy.REPLACE, req)
        }

        fun enqueue(ctx: Context, noteId: Long) {
            val req = OneTimeWorkRequestBuilder<ProcessingWorker>()
                .setInputData(workDataOf(KEY_NOTE_ID to noteId))
                .setConstraints(
                    Constraints.Builder()
                        .setRequiresBatteryNotLow(true)
                        .build()
                )
                .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 30, TimeUnit.SECONDS)
                .build()
            WorkManager.getInstance(ctx)
                .enqueueUniqueWork("process_$noteId", ExistingWorkPolicy.KEEP, req)
        }
    }
}
