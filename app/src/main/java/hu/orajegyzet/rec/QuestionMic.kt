package hu.orajegyzet.rec

import android.annotation.SuppressLint
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import java.io.ByteArrayOutputStream

/** Rövid, szóban feltett kérdés felvétele a memóriába (1.5.7). Lemezre nem ír, legfeljebb [MAX_SEC] másodperc. */
class QuestionMic {
    @Volatile private var running = false
    private val out = ByteArrayOutputStream()
    private var thread: Thread? = null

    @SuppressLint("MissingPermission")
    fun start(onFull: () -> Unit) {
        val min = AudioRecord.getMinBufferSize(RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
        val rec = AudioRecord(MediaRecorder.AudioSource.VOICE_RECOGNITION, RATE, AudioFormat.CHANNEL_IN_MONO,
            AudioFormat.ENCODING_PCM_16BIT, maxOf(min * 4, RATE * 2))
        try {
            check(rec.state == AudioRecord.STATE_INITIALIZED) { "A mikrofon most nem elérhető." }
            rec.startRecording()
            check(rec.recordingState == AudioRecord.RECORDSTATE_RECORDING) { "A mikrofon most nem elérhető." }
        } catch (t: Throwable) { rec.release(); throw t }
        running = true
        thread = Thread({
            try {
                val buf = ByteArray(RATE * 2 / 10)
                while (running) {
                    val n = rec.read(buf, 0, buf.size)
                    if (n < 0) break
                    out.write(buf, 0, n)
                    if (out.size() >= MAX_SEC * RATE * 2) { onFull(); break }
                }
            } finally { runCatching { rec.stop() }; rec.release() }
        }, "question-mic").apply { start() }
    }

    /** Leállít, és visszaadja a nyers hangot. Ne a fő szálon hívd. */
    fun stop(): ByteArray { running = false; runCatching { thread?.join(3_000) }; return out.toByteArray() }
    /** Eldobja a felvételt. */
    fun cancel() { running = false }

    companion object {
        const val RATE = 16_000
        const val MAX_SEC = 28

        /** Volt-e benne hang? Csendből a Whisper kitalálna valamit. */
        fun hasSound(pcm: ByteArray): Boolean {
            var loud = 0
            for (i in 0 until pcm.size / 2) {
                val v = (pcm[2 * i].toInt() and 0xff) or (pcm[2 * i + 1].toInt() shl 8)
                if (v > 500 || v < -500) loud++
            }
            return loud > RATE / 50
        }

        /** Nyers hang WAV-fejléccel. */
        fun wav(pcm: ByteArray): ByteArray = java.nio.ByteBuffer.allocate(44 + pcm.size).order(java.nio.ByteOrder.LITTLE_ENDIAN).apply {
            put("RIFF".toByteArray()); putInt(36 + pcm.size); put("WAVEfmt ".toByteArray()); putInt(16); putShort(1); putShort(1)
            putInt(RATE); putInt(RATE * 2); putShort(2); putShort(16); put("data".toByteArray()); putInt(pcm.size); put(pcm)
        }.array()

        /** A Whisper egy másodpercnél rövidebb hangot nem dolgoz fel: csenddel egészítjük ki. */
        fun padded(pcm: ByteArray): ByteArray = if (pcm.size >= RATE * 3) pcm else pcm.copyOf(RATE * 3)
    }
}
