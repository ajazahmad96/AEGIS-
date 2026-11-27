package com.ajaz.aegis.audio

import android.content.Context
import android.media.MediaPlayer
import android.util.Base64
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import java.io.File

enum class PlaybackState { Idle, Playing, Paused }

/** Plays the backend's spoken reply: base64 WAV chunks, in order. */
class AudioPlayer(private val context: Context) {
    private var player: MediaPlayer? = null
    private var files: List<File> = emptyList()
    private var index = 0

    private val _state = MutableStateFlow(PlaybackState.Idle)
    val state: StateFlow<PlaybackState> = _state.asStateFlow()

    suspend fun play(chunksBase64: List<String>) {
        val written = withContext(Dispatchers.IO) {
            chunksBase64.mapIndexedNotNull { i, chunk ->
                runCatching {
                    val f = File(context.cacheDir, "aegis_reply_$i.wav")
                    f.writeBytes(Base64.decode(chunk, Base64.DEFAULT))
                    f
                }.getOrNull()
            }
        }
        withContext(Dispatchers.Main) {
            release()
            files = written
            index = 0
            startCurrent()
        }
    }

    private fun startCurrent() {
        if (index >= files.size) {
            finish()
            return
        }
        val mp = MediaPlayer()
        try {
            mp.setDataSource(files[index].absolutePath)
            mp.setOnCompletionListener {
                it.release()
                player = null
                index++
                startCurrent()
            }
            mp.setOnErrorListener { m, _, _ ->
                runCatching { m.release() }
                player = null
                finish()
                true
            }
            mp.prepare()
            mp.start()
            player = mp
            _state.value = PlaybackState.Playing
        } catch (e: Exception) {
            runCatching { mp.release() }
            player = null
            finish()
        }
    }

    fun pause() {
        val p = player ?: return
        if (p.isPlaying) {
            p.pause()
            _state.value = PlaybackState.Paused
        }
    }

    fun resume() {
        val p = player ?: return
        p.start()
        _state.value = PlaybackState.Playing
    }

    fun stop() {
        release()
        finish()
    }

    private fun release() {
        player?.let { runCatching { it.stop() }; runCatching { it.release() } }
        player = null
    }

    private fun finish() {
        files.forEach { it.delete() }
        files = emptyList()
        index = 0
        _state.value = PlaybackState.Idle
    }
}
