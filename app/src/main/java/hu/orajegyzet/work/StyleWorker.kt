package hu.orajegyzet.work

import android.app.Notification
import android.content.Context
import android.content.pm.ServiceInfo
import android.os.Build
import androidx.work.*
import hu.orajegyzet.App
import hu.orajegyzet.R
import hu.orajegyzet.ai.EngineRouting
import hu.orajegyzet.ai.GeminiPipeline
import hu.orajegyzet.ai.ModeSelector
import hu.orajegyzet.ai.OfflinePipeline
import hu.orajegyzet.ai.ReportArchive
import hu.orajegyzet.ai.SummaryEngine
import hu.orajegyzet.ai.SummaryStyles
import hu.orajegyzet.data.Db
import hu.orajegyzet.data.Settings
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update

/** A stílusgombok (Jegyzőkönyv, Teendők…) állapota jegyzetenként; a képernyő elhagyását túléli. */
object StyleJobs {
    data class State(val title: String, val text: String, val running: Boolean)

    val states = MutableStateFlow<Map<Long, State>>(emptyMap())

    fun set(noteId: Long, state: State) = states.update { it + (noteId to state) }
}

/**
 * 1.3: a kért típusú összefoglaló háttérfeladatként készül, így akkor is kész lesz, ha a felhasználó
 * közben elhagyja a jegyzetet vagy az appot. Az AI-val készült eredmény a jegyzethez mentődik.
 */
class StyleWorker(ctx: Context, params: WorkerParameters) : CoroutineWorker(ctx, params) {

    override suspend fun getForegroundInfo(): ForegroundInfo {
        val n = Notification.Builder(applicationContext, App.CH_REC)
            .setSmallIcon(R.drawable.ic_stat_note)
            .setContentTitle("Összefoglaló készítése")
            .setContentText(inputData.getString(KEY_TYPE) ?: "")
            .setOngoing(true)
            .build()
        return if (Build.VERSION.SDK_INT >= 34)
            ForegroundInfo(FG_ID, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
        else ForegroundInfo(FG_ID, n)
    }

    override suspend fun doWork(): Result {
        val noteId = inputData.getLong(KEY_NOTE_ID, -1)
        val type = inputData.getString(KEY_TYPE) ?: return Result.failure()
        val ctx = applicationContext
        runCatching { setForeground(getForegroundInfo()) }
        val note = Db.get(ctx).noteDao().byId(noteId) ?: return Result.failure()
        try {
            val s = Settings.get(ctx)
            val source = hu.orajegyzet.ai.SpellFix.resolved(note.transcript).ifBlank { note.summary }
            val style = SummaryStyles.fromLabel(type)
            val instruction = SummaryStyles.instruction(style)
            val plan = ModeSelector.plan(ctx, s)

            var warning: String? = null
            var text: String? = null
            var engine = SummaryEngine.EXTRACTIVE
            // 1.4.7: a feladatok, döntések és nyitott kérdések minden gombnál az ellenőrzött összefoglalóból jönnek
            val tidy = hu.orajegyzet.ai.SummaryTidy
            val checked = note.summary.takeIf { tidy.tasks(it).isNotEmpty() && note.summaryEngine in listOf(SummaryEngine.GEMMA, SummaryEngine.GEMINI) }
            if (checked != null && (style == SummaryStyles.Style.ACTIONS || style == SummaryStyles.Style.EXECUTIVE)) {
                text = if (style == SummaryStyles.Style.ACTIONS) tidy.actionTable(checked) else tidy.executive(checked)
                engine = note.summaryEngine!!
            } else when (plan.summary) {
                EngineRouting.Step.GEMINI -> try {
                    StyleJobs.set(noteId, StyleJobs.State(type, "Gemini dolgozik…", true))
                    text = GeminiPipeline(s.geminiApiKey, s.geminiModel).generateFreeText(instruction, tidy.prepare(source))
                    engine = SummaryEngine.GEMINI
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    warning = "A Gemini nem volt elérhető (${e.message}), helyben készült."
                }
                EngineRouting.Step.WAIT_NETWORK -> warning = "Most nincs hálózat, ezért helyben készült."
                EngineRouting.Step.NEED_KEY -> warning = "Nincs Gemini API-kulcs, ezért helyben készült."
                EngineRouting.Step.LOCAL -> Unit
            }
            if (text == null) {
                val st = OfflinePipeline(ctx, useGemma = s.useGemma, summaryBlockChars = s.summaryBlockChars,
                    onProgress = { p -> StyleJobs.set(noteId, StyleJobs.State(type, "$p …", true)) }
                ).let { if (style == SummaryStyles.Style.ACTIONS) it.gemmaActions(source) else it.gemmaStyle(instruction, tidy.prepare(source)) }
                text = st.text
                engine = st.engine
                warning = listOfNotNull(warning, st.warning).joinToString(" ").ifBlank { null }
            }
            if (checked != null && style == SummaryStyles.Style.MINUTES && engine != SummaryEngine.EXTRACTIVE) text = tidy.minutes(text, checked)
            if (engine != SummaryEngine.EXTRACTIVE) text = tidy.language(text, source)
            val title = "$type · ${SummaryEngine.label(engine)}"
            if (OfflinePipeline.echoesPrompt(text, instruction)) {
                StyleJobs.set(noteId, StyleJobs.State(title, "Az összefoglaló nem sikerült, próbáld újra.", false))
                return Result.failure()
            }
            if (engine == SummaryEngine.GEMINI || engine == SummaryEngine.GEMMA) {
                ReportArchive.save(ctx, type, "$type – ${note.subject} (${note.dateIso})", text, engine, warning,
                    projectId = note.projectId, noteId = note.id)
            }
            StyleJobs.set(noteId, StyleJobs.State(title, text + (warning?.let { "\n\n_⚠️ ${it}_" } ?: ""), false))
            return Result.success()
        } catch (e: CancellationException) {
            StyleJobs.set(noteId, StyleJobs.State(type, "Megszakadt, próbáld újra.", false))
            throw e
        } catch (e: Exception) {
            StyleJobs.set(noteId, StyleJobs.State(type, "Hiba: ${e.message}", false))
            return Result.failure()
        }
    }

    companion object {
        private const val KEY_NOTE_ID = "noteId"
        private const val KEY_TYPE = "type"
        private const val FG_ID = 4243

        fun enqueue(ctx: Context, noteId: Long, type: String) {
            StyleJobs.set(noteId, StyleJobs.State(type, "Összefoglaló generálása ($type)…", true))
            val req = OneTimeWorkRequestBuilder<StyleWorker>()
                .setInputData(workDataOf(KEY_NOTE_ID to noteId, KEY_TYPE to type))
                .build()
            WorkManager.getInstance(ctx).enqueueUniqueWork("style_$noteId", ExistingWorkPolicy.REPLACE, req)
        }
    }
}
