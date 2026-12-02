package com.example.audio

import android.content.Context
import android.media.AudioAttributes
import android.media.MediaPlayer
import com.example.data.model.AmbientSoundSpec
import com.example.data.model.AmbientUiState
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.util.concurrent.TimeUnit
import kotlin.random.Random
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import okhttp3.OkHttpClient
import okhttp3.Request

class AmbientAudioEngine(private val context: Context) {

    private val appContext = context.applicationContext
    private val cacheDirRoot = File(appContext.filesDir, "ambient_sounds").apply { mkdirs() }
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private val httpClient = OkHttpClient.Builder()
        .followRedirects(true)
        .followSslRedirects(true)
        .connectTimeout(25, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS)
        .build()

    private val playerLock = Any()
    private var mediaPlayer: MediaPlayer? = null
    private var loadJob: Job? = null

    private val _state = MutableStateFlow(AmbientUiState())
    val state: StateFlow<AmbientUiState> = _state.asStateFlow()

    init {
        scope.launch {
            runCatching {
                AmbientAudioCatalog.findById(BUILTIN_WHITE_NOISE_ID)?.let { ensureBuiltInTrack(it) }
            }
            refreshCachedIds()
        }
    }

    fun refreshCachedIds() {
        val ids = AmbientAudioCatalog.tracks
            .filter { spec -> isValidCachedTrack(spec, cachedFile(spec.id)) }
            .map { it.id }
            .toSet()
        _state.update { it.copy(cachedIds = ids) }
    }

    fun toggleTrack(spec: AmbientSoundSpec) {
        val current = _state.value
        if (current.activeTrackId == spec.id && (current.isPlaying || current.isLoading)) {
            pause()
        } else {
            playTrack(spec)
        }
    }

    fun playTrack(spec: AmbientSoundSpec) {
        val current = _state.value
        if (current.activeTrackId == spec.id && !current.isPlaying && !current.isLoading) {
            val resumed = synchronized(playerLock) {
                val mp = mediaPlayer
                if (mp != null) {
                    runCatching {
                        val vol = _state.value.volume
                        mp.setVolume(vol, vol)
                        mp.start()
                        true
                    }.getOrDefault(false)
                } else {
                    false
                }
            }
            if (resumed) {
                _state.update { it.copy(isPlaying = true, errorMessage = null) }
                return
            }
        }

        loadJob?.cancel()
        releasePlayer()

        _state.update {
            it.copy(
                activeTrackId = spec.id,
                isPlaying = false,
                isLoading = true,
                errorMessage = null
            )
        }

        loadJob = scope.launch {
            try {
                val audioFile = ensureCachedTrack(spec)
                ensureActive()
                try {
                    startLocalLoopingPlayer(spec.id, audioFile)
                } catch (playErr: Throwable) {
                    if (!spec.url.startsWith(BUILTIN_SCHEME)) {
                        audioFile.delete()
                        refreshCachedIds()
                    }
                    throw playErr
                }
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (t: Throwable) {
                _state.update {
                    it.copy(
                        activeTrackId = "",
                        isPlaying = false,
                        isLoading = false,
                        errorMessage = "Could not load ${spec.title} (${t.message ?: "network error"})."
                    )
                }
            }
        }
    }

    fun pause() {
        loadJob?.cancel()
        synchronized(playerLock) {
            runCatching {
                if (mediaPlayer?.isPlaying == true) {
                    mediaPlayer?.pause()
                }
            }
        }
        _state.update { it.copy(isPlaying = false, isLoading = false) }
    }

    fun resume() {
        val activeId = _state.value.activeTrackId
        if (activeId.isBlank()) return
        val resumed = synchronized(playerLock) {
            val mp = mediaPlayer
            if (mp != null) {
                runCatching {
                    val vol = _state.value.volume
                    mp.setVolume(vol, vol)
                    mp.start()
                    true
                }.getOrDefault(false)
            } else {
                false
            }
        }
        if (resumed) {
            _state.update { it.copy(isPlaying = true, errorMessage = null) }
        } else {
            AmbientAudioCatalog.findById(activeId)?.let { playTrack(it) }
        }
    }

    fun stop() {
        loadJob?.cancel()
        releasePlayer()
        _state.update {
            it.copy(
                activeTrackId = "",
                isPlaying = false,
                isLoading = false,
                errorMessage = null
            )
        }
    }

    fun setVolume(volume: Float) {
        val clamped = volume.coerceIn(0f, 1f)
        synchronized(playerLock) {
            runCatching {
                mediaPlayer?.setVolume(clamped, clamped)
            }
        }
        _state.update { it.copy(volume = clamped) }
    }

    fun deleteCachedTrack(trackId: String) {
        if (_state.value.activeTrackId == trackId) {
            stop()
        }
        cachedFile(trackId).delete()
        refreshCachedIds()
    }

    fun clearError() {
        _state.update { it.copy(errorMessage = null) }
    }

    private suspend fun ensureCachedTrack(spec: AmbientSoundSpec): File {
        if (spec.url.startsWith(BUILTIN_SCHEME)) {
            return ensureBuiltInTrack(spec)
        }

        val dest = cachedFile(spec.id)
        if (isValidCachedTrack(spec, dest)) {
            return dest
        }
        if (dest.exists()) {
            dest.delete()
        }

        var lastError: Throwable? = null
        repeat(2) { attempt ->
            val partFile = File(appContext.cacheDir, "ambient_${spec.id}.ogg.part")
            partFile.delete()
            try {
                val request = Request.Builder()
                    .url(spec.url)
                    .header("User-Agent", "FolioPDFReader/1.0 Android")
                    .build()

                httpClient.newCall(request).execute().use { response ->
                    if (!response.isSuccessful) {
                        throw IllegalStateException("HTTP ${response.code}")
                    }
                    val body = response.body ?: throw IllegalStateException("Empty response")
                    body.byteStream().use { input ->
                        FileOutputStream(partFile).use { output ->
                            val buffer = ByteArray(16 * 1024)
                            while (true) {
                                coroutineContextCheck()
                                val read = input.read(buffer)
                                if (read == -1) break
                                output.write(buffer, 0, read)
                            }
                        }
                    }
                }

                if (!isValidOggFile(partFile)) {
                    partFile.delete()
                    throw IllegalStateException("Invalid audio stream")
                }

                cacheDirRoot.mkdirs()
                if (dest.exists()) dest.delete()
                if (!partFile.renameTo(dest)) {
                    partFile.copyTo(dest, overwrite = true)
                    partFile.delete()
                }
                refreshCachedIds()
                return dest
            } catch (cancel: CancellationException) {
                partFile.delete()
                throw cancel
            } catch (t: Throwable) {
                partFile.delete()
                lastError = t
                if (attempt == 0) {
                    delay(350L)
                }
            }
        }
        throw lastError ?: IllegalStateException("Unable to download audio")
    }

    private fun ensureBuiltInTrack(spec: AmbientSoundSpec): File {
        val dest = cachedFile(spec.id)
        if (isValidWavFile(dest)) {
            return dest
        }
        cacheDirRoot.mkdirs()
        dest.delete()
        writeSeamlessWhiteNoiseWav(dest)
        refreshCachedIds()
        return dest
    }

    private fun writeSeamlessWhiteNoiseWav(dest: File) {
        val sampleRate = 22050
        val durationSeconds = 8
        val totalSamples = sampleRate * durationSeconds
        val crossfadeSamples = (sampleRate * 0.08f).toInt()
        val raw = FloatArray(totalSamples + crossfadeSamples)

        // Generate soft, warm studio white noise using gentle low-pass smoothing
        val rng = Random(4207)
        var smoothed = 0f
        for (i in raw.indices) {
            val white = rng.nextFloat() * 2f - 1f
            smoothed = smoothed * 0.42f + white * 0.58f
            raw[i] = smoothed * 0.36f
        }

        // Crossfade tail into head so looping has zero seam click
        val loopedPcm = ShortArray(totalSamples)
        for (i in 0 until totalSamples) {
            val sample = if (i < crossfadeSamples) {
                val fadeIn = i.toFloat() / crossfadeSamples.toFloat()
                val fadeOut = 1f - fadeIn
                raw[i] * fadeIn + raw[totalSamples + i] * fadeOut
            } else {
                raw[i]
            }
            loopedPcm[i] = (sample.coerceIn(-0.95f, 0.95f) * 32767f).toInt().toShort()
        }

        val dataByteCount = loopedPcm.size * 2
        val byteStream = ByteArrayOutputStream(44 + dataByteCount)
        byteStream.write("RIFF".toByteArray(Charsets.US_ASCII))
        writeIntLe(byteStream, 36 + dataByteCount)
        byteStream.write("WAVE".toByteArray(Charsets.US_ASCII))
        byteStream.write("fmt ".toByteArray(Charsets.US_ASCII))
        writeIntLe(byteStream, 16) // PCM chunk size
        writeShortLe(byteStream, 1) // AudioFormat = 1 (PCM)
        writeShortLe(byteStream, 1) // NumChannels = 1 (Mono)
        writeIntLe(byteStream, sampleRate)
        writeIntLe(byteStream, sampleRate * 2) // ByteRate
        writeShortLe(byteStream, 2) // BlockAlign
        writeShortLe(byteStream, 16) // BitsPerSample
        byteStream.write("data".toByteArray(Charsets.US_ASCII))
        writeIntLe(byteStream, dataByteCount)

        val pcmBytes = ByteArray(dataByteCount)
        for (i in loopedPcm.indices) {
            val v = loopedPcm[i].toInt()
            pcmBytes[i * 2] = (v and 0xFF).toByte()
            pcmBytes[i * 2 + 1] = ((v ushr 8) and 0xFF).toByte()
        }
        byteStream.write(pcmBytes)
        FileOutputStream(dest).use { out ->
            out.write(byteStream.toByteArray())
        }
    }

    private fun writeIntLe(out: ByteArrayOutputStream, value: Int) {
        out.write(value and 0xFF)
        out.write((value ushr 8) and 0xFF)
        out.write((value ushr 16) and 0xFF)
        out.write((value ushr 24) and 0xFF)
    }

    private fun writeShortLe(out: ByteArrayOutputStream, value: Int) {
        out.write(value and 0xFF)
        out.write((value ushr 8) and 0xFF)
    }

    private fun isValidCachedTrack(spec: AmbientSoundSpec, file: File): Boolean {
        return if (spec.url.startsWith(BUILTIN_SCHEME)) {
            isValidWavFile(file)
        } else {
            isValidOggFile(file)
        }
    }

    private fun isValidOggFile(file: File): Boolean {
        if (!file.exists() || file.length() < 1024L) return false
        return runCatching {
            val header = ByteArray(4)
            FileInputStream(file).use { input ->
                if (input.read(header) < 4) return false
            }
            header[0] == 'O'.code.toByte() &&
                header[1] == 'g'.code.toByte() &&
                header[2] == 'g'.code.toByte() &&
                header[3] == 'S'.code.toByte()
        }.getOrDefault(false)
    }

    private fun isValidWavFile(file: File): Boolean {
        if (!file.exists() || file.length() < 1024L) return false
        return runCatching {
            val header = ByteArray(4)
            FileInputStream(file).use { input ->
                if (input.read(header) < 4) return false
            }
            header[0] == 'R'.code.toByte() &&
                header[1] == 'I'.code.toByte() &&
                header[2] == 'F'.code.toByte() &&
                header[3] == 'F'.code.toByte()
        }.getOrDefault(false)
    }

    private suspend fun coroutineContextCheck() {
        kotlinx.coroutines.currentCoroutineContext().let { ctx ->
            ctx.ensureActive()
        }
    }

    private fun startLocalLoopingPlayer(trackId: String, file: File) {
        val vol = _state.value.volume
        val player = MediaPlayer().apply {
            setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                    .build()
            )
            setDataSource(file.absolutePath)
            isLooping = true
            setVolume(vol, vol)
            setOnErrorListener { _, _, _ ->
                _state.update {
                    it.copy(
                        activeTrackId = "",
                        isPlaying = false,
                        isLoading = false,
                        errorMessage = "Audio playback error for this sound loop."
                    )
                }
                true
            }
            prepare()
            start()
        }

        synchronized(playerLock) {
            mediaPlayer?.let { old ->
                runCatching {
                    old.stop()
                    old.release()
                }
            }
            mediaPlayer = player
        }

        _state.update {
            it.copy(
                activeTrackId = trackId,
                isPlaying = true,
                isLoading = false,
                errorMessage = null
            )
        }
    }

    private fun releasePlayer() {
        synchronized(playerLock) {
            mediaPlayer?.let { mp ->
                runCatching {
                    if (mp.isPlaying) mp.stop()
                    mp.reset()
                    mp.release()
                }
            }
            mediaPlayer = null
        }
    }

    private fun cachedFile(trackId: String): File {
        return if (trackId == BUILTIN_WHITE_NOISE_ID) {
            File(cacheDirRoot, "$trackId.wav")
        } else {
            File(cacheDirRoot, "$trackId.ogg")
        }
    }

    companion object {
        private const val BUILTIN_SCHEME = "builtin://"
        private const val BUILTIN_WHITE_NOISE_ID = "white_noise"
    }
}
