package com.ajaz.aegis.audio

import android.content.Context
import android.media.MediaRecorder
import android.os.Build
import java.io.File

/** Records the microphone to an AAC/MP4 file (sent to the backend as audio/mp4, which Whisper accepts). */
class AudioRecorder(private val context: Context) {
    private var recorder: MediaRecorder? = null
    private var file: File? = null

    companion object {
        const val MIME_TYPE = "audio/mp4"
        const val MAX_SECONDS = 120 // keeps the upload well under the backend's size limits
    }

    @Suppress("DEPRECATION")
    fun start() {
        val target = File(context.cacheDir, "aegis_voice_${System.currentTimeMillis()}.m4a")
        val r = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) MediaRecorder(context) else MediaRecorder()
        try {
            r.setAudioSource(MediaRecorder.AudioSource.MIC)
            r.setOutputFormat(MediaRecorder.OutputFormat.MPEG_4)
            r.setAudioEncoder(MediaRecorder.AudioEncoder.AAC)
            r.setAudioSamplingRate(16_000)
            r.setAudioEncodingBitRate(32_000)
            r.setOutputFile(target.absolutePath)
            r.prepare()
            r.start()
        } catch (e: Exception) {
            runCatching { r.release() }
            target.delete()
            throw e
        }
        recorder = r
        file = target
    }

    /** Stops recording and returns the file, or null if nothing usable was recorded. */
    fun stop(): File? {
        val r = recorder ?: return null
        val f = file
        recorder = null
        file = null
        val ok = try {
            r.stop()
            true
        } catch (e: RuntimeException) {
            false // thrown when stopped immediately after start (no audio data)
        } finally {
            runCatching { r.release() }
        }
        if (!ok) {
            f?.delete()
            return null
        }
        return f
    }

    fun cancel() {
        stop()?.delete()
    }

    val isRecording: Boolean get() = recorder != null
}
