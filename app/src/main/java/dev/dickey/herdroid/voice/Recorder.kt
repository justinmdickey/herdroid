package dev.dickey.herdroid.voice

import android.content.Context
import android.media.MediaRecorder
import android.os.Build
import java.io.File

/** Records the microphone to an AAC `.m4a` file and reports how loud it is, for the level meter. Needs the microphone permission. */
class Recorder(private val context: Context) {
    private var rec: MediaRecorder? = null
    private var file: File? = null

    @Suppress("DEPRECATION")
    fun start() {
        stopQuietly()
        val f = File.createTempFile("speech", ".m4a", context.cacheDir)
        val r = if (Build.VERSION.SDK_INT >= 31) MediaRecorder(context) else MediaRecorder()
        r.setAudioSource(MediaRecorder.AudioSource.MIC)
        r.setOutputFormat(MediaRecorder.OutputFormat.MPEG_4)
        r.setAudioEncoder(MediaRecorder.AudioEncoder.AAC)
        r.setAudioChannels(1); r.setAudioSamplingRate(16_000); r.setAudioEncodingBitRate(48_000)
        r.setOutputFile(f.absolutePath)
        r.prepare(); r.start()
        rec = r; file = f
    }

    /** 0..1, the loudest sample since the last call. */
    fun level(): Float = runCatching { (rec?.maxAmplitude ?: 0) / 32767f }.getOrDefault(0f).coerceIn(0f, 1f)

    /** Stops and returns the recording, or null when nothing was captured. The file is deleted by the caller. */
    fun stop(): File? {
        val f = file
        val ok = runCatching { rec?.stop() }.isSuccess
        runCatching { rec?.release() }; rec = null; file = null
        return f?.takeIf { ok && it.length() > 0 } ?: run { f?.delete(); null }
    }

    fun cancel() { stopQuietly() }

    private fun stopQuietly() {
        runCatching { rec?.stop() }; runCatching { rec?.release() }; rec = null
        file?.delete(); file = null
    }
}
