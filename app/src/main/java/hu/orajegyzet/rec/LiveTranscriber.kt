package hu.orajegyzet.rec

import android.content.Context
import android.os.BatteryManager
import android.os.PowerManager
import android.util.Log
import hu.orajegyzet.ai.LiveChunker
import hu.orajegyzet.ai.LiveState
import hu.orajegyzet.ai.OfflinePipeline
import hu.orajegyzet.ai.WhisperPrompt
import hu.orajegyzet.data.AppSettings
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import java.io.File

/**
 * Átírás már felvétel közben (1.4). A felvételtől független: ha lemarad vagy hibázik, a hang akkor is teljes,
 * és a hátralékot a ProcessingWorker ugyanonnan folytatja.
 */
object LiveTranscriber {
    data class Status(val noteId: Long, val text: String, val doneSec: Int, val totalSec: Int, val speed: Double?, val pause: String?)

    val status = MutableStateFlow<Status?>(null)
    @Volatile private var job: Job? = null
    @Volatile private var jobNote = -1L
    @Volatile private var stopping = false
    /** A legutóbbi felvétel közbeni átírás sebessége a beszédhez képest (1,0 = valós idejű). */
    @Volatile var lastSpeed: Double? = null; private set

    fun pcmFile(ctx: Context, noteId: Long) = File(ctx.filesDir, "live_$noteId.pcm")
    private fun stateFile(ctx: Context, noteId: Long) = File(ctx.filesDir, "live_$noteId.txt")

    fun load(ctx: Context, noteId: Long): LiveState =
        runCatching { LiveState.decode(stateFile(ctx, noteId).readText()) }.getOrNull() ?: LiveState()

    fun save(ctx: Context, noteId: Long, st: LiveState) {
        val f = stateFile(ctx, noteId); val tmp = File(f.path + ".part")
        tmp.writeText(st.encode()); tmp.renameTo(f)
    }

    fun delete(ctx: Context, noteId: Long) {
        pcmFile(ctx, noteId).delete(); stateFile(ctx, noteId).delete()
    }

    fun start(ctx: Context, scope: CoroutineScope, noteId: Long, s: AppSettings, subject: String, recorded: () -> Long) {
        stopping = false; jobNote = noteId; lastSpeed = null
        val pcm = pcmFile(ctx, noteId)
        val pipeline = OfflinePipeline(ctx, false, s.whisperThreads, keepWarm = true, warmMinutes = maxOf(s.warmMinutes, 2),
            whisperPrompt = WhisperPrompt.build(s.whisperGlossary, subject))
        var audioSec = 0.0; var workSec = 0.0
        var st = LiveState(); var pause: String? = null
        val publish = {
            status.value = Status(noteId, st.text, (st.pos / LiveChunker.BYTES_PER_SEC).toInt(),
                (recorded() / LiveChunker.BYTES_PER_SEC).toInt(), if (workSec > 0) audioSec / workSec else null, pause)
        }
        publish()
        job = scope.launch(Dispatchers.Default) {
            try {
                LiveChunker.run(st, recorded, { p, n -> readAt(pcm, p, n) }, finished = { false }, stop = { stopping },
                    idle = { publish(); delay(1_000) },
                    transcribe = { piece ->
                        while (!stopping) {
                            pause = pauseReason(ctx) ?: break
                            publish(); delay(3_000)
                        }
                        pause = null; publish()
                        val t0 = System.nanoTime()
                        pipeline.transcribePiece(piece).also {
                            workSec += (System.nanoTime() - t0) / 1e9; audioSec += piece.size.toDouble() / LiveChunker.BYTES_PER_SEC
                            lastSpeed = audioSec / workSec
                        }
                    },
                    onState = { new -> st = new; save(ctx, noteId, new); publish() })
            } catch (e: CancellationException) {
                throw e
            } catch (t: Throwable) {
                Log.w("FuleloAI", "élő átírás leállt: ${t.message}")
                pause = "Az átírás a leállítás után folytatódik."; publish()
            }
        }
    }

    /** Megvárja a futó darab végét; utána az állapotból folytatható. */
    suspend fun finish(noteId: Long) {
        if (jobNote != noteId) return
        stopping = true
        job?.join()
        job = null; jobNote = -1; status.value = null
    }

    fun readAt(f: File, pos: Long, n: Int): ByteArray = java.io.RandomAccessFile(f, "r").use { r ->
        r.seek(pos)
        val b = ByteArray(n); var off = 0
        while (off < n) { val k = r.read(b, off, n - off); if (k < 0) break; off += k }
        if (off == n) b else b.copyOf(off / 2 * 2)
    }

    private fun pauseReason(ctx: Context): String? {
        val hot = ctx.getSystemService(PowerManager::class.java).currentThermalStatus >= PowerManager.THERMAL_STATUS_SEVERE
        val bm = ctx.getSystemService(BatteryManager::class.java)
        val low = !bm.isCharging && bm.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY) in 1..14
        return when {
            hot -> "Az átírás szünetel, mert meleg a telefon. A felvétel megy tovább."
            low -> "Az átírás szünetel, mert alacsony a töltés. A felvétel megy tovább."
            OfflinePipeline.gemmaBusy -> "Az átírás vár, mert egy másik jegyzet összefoglalója készül."
            else -> null
        }
    }
}
