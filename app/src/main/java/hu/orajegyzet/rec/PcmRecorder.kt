package hu.orajegyzet.rec

import android.annotation.SuppressLint
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaFormat
import android.media.MediaMuxer
import android.media.MediaRecorder
import android.util.Log
import java.io.File
import java.io.FileOutputStream

/**
 * Felvétel nyers PCM-be és egyúttal AAC/M4A-ba (1.4). A nyers hang folyamatosan a lemezre kerül, így az átírás menet
 * közben olvashatja, és ha az app leáll, akkor is megmarad. Az M4A hibája a felvételt nem állítja meg.
 */
class PcmRecorder(private val pcm: File, private val m4a: File, private val onError: () -> Unit) {
    @Volatile private var running = false
    @Volatile var bytes = 0L; private set
    @Volatile private var m4aOk = false
    private var thread: Thread? = null

    @SuppressLint("MissingPermission")
    fun start() {
        val min = AudioRecord.getMinBufferSize(RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
        val rec = AudioRecord(MediaRecorder.AudioSource.MIC, RATE, AudioFormat.CHANNEL_IN_MONO,
            AudioFormat.ENCODING_PCM_16BIT, maxOf(min * 4, RATE * 2 * 4))
        try {
            check(rec.state == AudioRecord.STATE_INITIALIZED) { "a mikrofon nem elérhető" }
            rec.startRecording()
            check(rec.recordingState == AudioRecord.RECORDSTATE_RECORDING) { "a felvétel nem indult el" }
        } catch (t: Throwable) {
            rec.release(); throw t
        }
        running = true
        thread = Thread({ loop(rec) }, "pcm-recorder").apply { priority = Thread.MAX_PRIORITY; start() }
    }

    private fun loop(rec: AudioRecord) {
        var failed = false
        var aac: AacWriter? = runCatching { AacWriter(m4a) }.onFailure { Log.w("FuleloAI", "AAC nem indult: ${it.message}") }.getOrNull()
        try {
            FileOutputStream(pcm).use { out ->
                val buf = ByteArray(RATE * 2 / 10)
                while (running) {
                    val n = rec.read(buf, 0, buf.size)
                    if (n < 0) { failed = true; break }
                    if (n == 0) continue
                    out.write(buf, 0, n); bytes += n
                    aac?.let { w ->
                        runCatching { w.write(buf, n) }.onFailure {
                            Log.w("FuleloAI", "AAC-hiba: ${it.message}"); w.abort(); aac = null
                        }
                    }
                }
            }
        } catch (t: Throwable) {
            Log.w("FuleloAI", "felvételi hiba: ${t.message}"); failed = true
        } finally {
            runCatching { rec.stop() }; rec.release()
            m4aOk = aac?.let { w -> runCatching { w.finish() }.onFailure { w.abort() }.isSuccess } ?: false
        }
        if (failed && running) onError()
    }

    /** Leállít, és megvárja a fájlok lezárását. Igaz, ha az M4A ép. Ne a fő szálon hívd. */
    fun stop(): Boolean {
        running = false
        runCatching { thread?.join(15_000) }
        return m4aOk && m4a.length() > 0
    }

    companion object { const val RATE = 16_000 }
}

/** PCM → AAC-LC M4A, menet közben. */
private class AacWriter(file: File) {
    private val codec = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_AUDIO_AAC)
    private val muxer: MediaMuxer
    private val info = MediaCodec.BufferInfo()
    private var track = -1
    private var samples = 0L

    init {
        val f = MediaFormat.createAudioFormat(MediaFormat.MIMETYPE_AUDIO_AAC, PcmRecorder.RATE, 1).apply {
            setInteger(MediaFormat.KEY_AAC_PROFILE, MediaCodecInfo.CodecProfileLevel.AACObjectLC)
            setInteger(MediaFormat.KEY_BIT_RATE, 64_000)
            setInteger(MediaFormat.KEY_MAX_INPUT_SIZE, 16_384)
        }
        try {
            codec.configure(f, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
            muxer = MediaMuxer(file.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
            codec.start()
        } catch (t: Throwable) {
            codec.release(); throw t
        }
    }

    private fun pts() = samples * 1_000_000L / PcmRecorder.RATE

    fun write(data: ByteArray, len: Int) {
        var off = 0; var tries = 0
        while (off < len) {
            val i = codec.dequeueInputBuffer(10_000)
            if (i >= 0) {
                val b = codec.getInputBuffer(i)!!
                b.clear()
                val n = minOf(len - off, b.remaining()) / 2 * 2
                b.put(data, off, n)
                codec.queueInputBuffer(i, 0, n, pts(), 0)
                off += n; samples += n / 2
            } else check(++tries < 100) { "a kódoló elakadt" }
            drain(false)
        }
    }

    private fun drain(end: Boolean) {
        var tries = 0
        while (true) {
            val i = codec.dequeueOutputBuffer(info, if (end) 10_000 else 0)
            when {
                i == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> { track = muxer.addTrack(codec.outputFormat); muxer.start() }
                i >= 0 -> {
                    val config = info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG != 0
                    if (!config && info.size > 0 && track >= 0) muxer.writeSampleData(track, codec.getOutputBuffer(i)!!, info)
                    codec.releaseOutputBuffer(i, false)
                    if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) return
                }
                !end -> return
                else -> check(++tries < 300) { "a kódoló nem zárult le" }
            }
        }
    }

    fun finish() {
        var i = -1; var tries = 0
        while (i < 0) {
            i = codec.dequeueInputBuffer(10_000)
            if (i < 0) { drain(false); check(++tries < 100) { "a kódoló elakadt" } }
        }
        codec.queueInputBuffer(i, 0, 0, pts(), MediaCodec.BUFFER_FLAG_END_OF_STREAM)
        drain(true)
        check(track >= 0) { "üres hangfájl" }
        codec.stop(); codec.release()
        muxer.stop(); muxer.release()
    }

    fun abort() { runCatching { codec.stop() }; runCatching { codec.release() }; runCatching { muxer.release() } }
}
