package com.example.audio

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaPlayer
import com.example.data.model.AmbientSoundSpec
import com.example.data.model.AmbientUiState
import java.io.BufferedOutputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicLong
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.random.Random
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import okhttp3.Call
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
    private val sessionSeq = AtomicLong(0L)

    @Volatile
    private var activeCall: Call? = null
    private var loadJob: Job? = null
    private var playbackJob: Job? = null
    private var audioTrack: AudioTrack? = null
    private var fallbackMediaPlayer: MediaPlayer? = null

    @Volatile
    private var pausedTrackId: String = ""
    @Volatile
    private var pausedDataByteOffset: Long = 0L

    private val _state = MutableStateFlow(AmbientUiState())
    val state: StateFlow<AmbientUiState> = _state.asStateFlow()

    init {
        scope.launch {
            purgeStaleLegacyCaches()
            AmbientAudioCatalog.tracks
                .filter { it.url.startsWith(BUILTIN_SCHEME) }
                .forEach { spec ->
                    runCatching { ensureBuiltInTrack(spec) }
                }
            refreshCachedIds()
        }
    }

    private fun purgeStaleLegacyCaches() {
        val marker = File(cacheDirRoot, ".studio_wav_v2")
        if (!marker.exists()) {
            cacheDirRoot.listFiles()?.forEach { f ->
                if (f.isFile && (f.name.endsWith(".ogg", ignoreCase = true) || f.name == "white_noise.wav")) {
                    f.delete()
                }
            }
            runCatching { marker.writeText("ok") }
        } else {
            // Remove any leftover truncated files
            cacheDirRoot.listFiles()?.forEach { f ->
                if (f.isFile && f.name.endsWith(".part", ignoreCase = true)) {
                    f.delete()
                }
            }
        }
    }

    fun refreshCachedIds() {
        val ids = AmbientAudioCatalog.tracks
            .filter { spec -> findReadyAudioFile(spec) != null }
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
        val mySession = sessionSeq.incrementAndGet()
        abortActiveOperationsLocked()

        val resumeOffset = if (pausedTrackId == spec.id) pausedDataByteOffset else 0L
        if (pausedTrackId != spec.id) {
            pausedTrackId = ""
            pausedDataByteOffset = 0L
        }

        val readyCached = findReadyAudioFile(spec)
        _state.update {
            it.copy(
                activeTrackId = spec.id,
                isPlaying = false,
                isLoading = readyCached == null,
                errorMessage = null
            )
        }

        loadJob = scope.launch {
            try {
                val audioFile = readyCached ?: ensureCachedTrack(spec, mySession)
                ensureActive()
                if (sessionSeq.get() != mySession) return@launch

                if (audioFile.extension.equals("wav", ignoreCase = true)) {
                    startWavLoopPlayback(spec.id, audioFile, mySession, resumeOffset)
                } else {
                    startFallbackMediaPlayer(spec.id, audioFile, mySession)
                }
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (t: Throwable) {
                if (sessionSeq.get() == mySession) {
                    if (!spec.url.startsWith(BUILTIN_SCHEME)) {
                        deleteAllCachedFiles(spec.id)
                        refreshCachedIds()
                    }
                    _state.update {
                        it.copy(
                            activeTrackId = "",
                            isPlaying = false,
                            isLoading = false,
                            errorMessage = "Could not load ${spec.title}: ${t.message ?: "network or audio error"}."
                        )
                    }
                }
            }
        }
    }

    fun pause() {
        sessionSeq.incrementAndGet()
        val pausedId = _state.value.activeTrackId
        abortActiveOperationsLocked(preservePausedOffset = true, currentTrackId = pausedId)
        _state.update { it.copy(isPlaying = false, isLoading = false) }
    }

    fun resume() {
        val activeId = _state.value.activeTrackId
        if (activeId.isBlank()) return
        val spec = AmbientAudioCatalog.findById(activeId) ?: return
        playTrack(spec)
    }

    fun stop() {
        sessionSeq.incrementAndGet()
        pausedTrackId = ""
        pausedDataByteOffset = 0L
        abortActiveOperationsLocked()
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
            runCatching { audioTrack?.setVolume(clamped) }
            runCatching { fallbackMediaPlayer?.setVolume(clamped, clamped) }
        }
        _state.update { it.copy(volume = clamped) }
    }

    fun deleteCachedTrack(trackId: String) {
        if (_state.value.activeTrackId == trackId) {
            stop()
        }
        deleteAllCachedFiles(trackId)
        refreshCachedIds()
    }

    fun clearError() {
        _state.update { it.copy(errorMessage = null) }
    }

    private fun abortActiveOperationsLocked(
        preservePausedOffset: Boolean = false,
        currentTrackId: String = ""
    ) {
        activeCall?.cancel()
        activeCall = null
        loadJob?.cancel()
        loadJob = null
        playbackJob?.cancel()
        playbackJob = null

        synchronized(playerLock) {
            if (!preservePausedOffset && currentTrackId.isBlank()) {
                pausedTrackId = ""
                pausedDataByteOffset = 0L
            }
            audioTrack?.let { tr ->
                runCatching {
                    tr.pause()
                    tr.flush()
                    tr.stop()
                    tr.release()
                }
            }
            audioTrack = null

            fallbackMediaPlayer?.let { mp ->
                runCatching {
                    if (mp.isPlaying) mp.stop()
                    mp.reset()
                    mp.release()
                }
            }
            fallbackMediaPlayer = null
        }
    }

    private suspend fun ensureCachedTrack(spec: AmbientSoundSpec, mySession: Long): File {
        if (spec.url.startsWith(BUILTIN_SCHEME)) {
            return ensureBuiltInTrack(spec)
        }

        findReadyAudioFile(spec)?.let { return it }
        deleteAllCachedFiles(spec.id)

        val wavDest = wavFile(spec.id)
        val oggDest = oggFile(spec.id)
        var lastError: Throwable? = null

        repeat(2) { attempt ->
            val partFile = File(appContext.cacheDir, "ambient_${spec.id}.ogg.part")
            val wavTemp = File(appContext.cacheDir, "ambient_${spec.id}.wav.part")
            partFile.delete()
            wavTemp.delete()

            try {
                currentCoroutineContext().ensureActive()
                if (sessionSeq.get() != mySession) throw CancellationException("Superseded")

                val request = Request.Builder()
                    .url(spec.url)
                    .header("User-Agent", "FolioPDFReader/1.0 Android")
                    .build()

                val call = httpClient.newCall(request)
                activeCall = call

                call.execute().use { response ->
                    if (!response.isSuccessful) {
                        throw IllegalStateException("HTTP ${response.code}")
                    }
                    val body = response.body ?: throw IllegalStateException("Empty server response")
                    val expectedLen = body.contentLength()

                    body.byteStream().use { input ->
                        FileOutputStream(partFile).use { output ->
                            val buffer = ByteArray(16 * 1024)
                            var bytesReadTotal = 0L
                            while (true) {
                                currentCoroutineContext().ensureActive()
                                if (sessionSeq.get() != mySession) throw CancellationException("Cancelled")
                                val read = input.read(buffer)
                                if (read == -1) break
                                output.write(buffer, 0, read)
                                bytesReadTotal += read
                            }
                            if (expectedLen > 0L && bytesReadTotal < expectedLen) {
                                throw IllegalStateException("Download incomplete ($bytesReadTotal / $expectedLen bytes)")
                            }
                        }
                    }
                }
                activeCall = null

                if (!isValidOggHeader(partFile)) {
                    throw IllegalStateException("Downloaded file is corrupt or not valid Ogg audio")
                }

                // Decode Ogg Opus -> normalized crossfaded 44.1 kHz PCM WAV so looping never glitches or drops
                val decodedOk = runCatching {
                    decodeCompressedAudioToCrossfadedWav(partFile, wavTemp)
                }.getOrDefault(false)

                cacheDirRoot.mkdirs()
                if (decodedOk && isValidWavFile(wavTemp)) {
                    wavDest.delete()
                    if (!wavTemp.renameTo(wavDest)) {
                        wavTemp.copyTo(wavDest, overwrite = true)
                        wavTemp.delete()
                    }
                    partFile.delete()
                    refreshCachedIds()
                    return wavDest
                }

                // Fallback: verify playability directly with MediaPlayer before marking cached
                wavTemp.delete()
                if (!verifyMediaPlayerReadable(partFile)) {
                    throw IllegalStateException("Audio stream is unreadable on this device")
                }
                oggDest.delete()
                if (!partFile.renameTo(oggDest)) {
                    partFile.copyTo(oggDest, overwrite = true)
                    partFile.delete()
                }
                refreshCachedIds()
                return oggDest
            } catch (cancel: CancellationException) {
                partFile.delete()
                wavTemp.delete()
                throw cancel
            } catch (t: Throwable) {
                partFile.delete()
                wavTemp.delete()
                lastError = t
                if (attempt == 0 && sessionSeq.get() == mySession) {
                    delay(350L)
                }
            } finally {
                activeCall = null
            }
        }
        throw lastError ?: IllegalStateException("Unable to download sound")
    }

    private fun decodeCompressedAudioToCrossfadedWav(inputFile: File, outputWav: File): Boolean {
        val extractor = MediaExtractor()
        var codec: MediaCodec? = null
        try {
            extractor.setDataSource(inputFile.absolutePath)
            var audioTrackIndex = -1
            var inputFormat: MediaFormat? = null
            for (i in 0 until extractor.trackCount) {
                val fmt = extractor.getTrackFormat(i)
                val mime = fmt.getString(MediaFormat.KEY_MIME) ?: continue
                if (mime.startsWith("audio/")) {
                    audioTrackIndex = i
                    inputFormat = fmt
                    break
                }
            }
            if (audioTrackIndex < 0 || inputFormat == null) return false

            extractor.selectTrack(audioTrackIndex)
            val mime = inputFormat.getString(MediaFormat.KEY_MIME) ?: return false
            var sampleRate = if (inputFormat.containsKey(MediaFormat.KEY_SAMPLE_RATE)) {
                inputFormat.getInteger(MediaFormat.KEY_SAMPLE_RATE)
            } else {
                48000
            }
            var channelCount = if (inputFormat.containsKey(MediaFormat.KEY_CHANNEL_COUNT)) {
                inputFormat.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
            } else {
                1
            }

            codec = MediaCodec.createDecoderByType(mime)
            codec.configure(inputFormat, null, null, 0)
            codec.start()

            val bufferInfo = MediaCodec.BufferInfo()
            val pcmByteStream = ByteArrayOutputStream(256 * 1024)
            var sawInputEos = false
            var sawOutputEos = false

            while (!sawOutputEos) {
                if (!sawInputEos) {
                    val inIdx = codec.dequeueInputBuffer(15_000L)
                    if (inIdx >= 0) {
                        val inBuf = codec.getInputBuffer(inIdx)
                        val readSize = if (inBuf != null) extractor.readSampleData(inBuf, 0) else -1
                        if (readSize < 0) {
                            codec.queueInputBuffer(
                                inIdx, 0, 0, 0L, MediaCodec.BUFFER_FLAG_END_OF_STREAM
                            )
                            sawInputEos = true
                        } else {
                            codec.queueInputBuffer(
                                inIdx, 0, readSize, extractor.sampleTime, 0
                            )
                            extractor.advance()
                        }
                    }
                }

                val outIdx = codec.dequeueOutputBuffer(bufferInfo, 15_000L)
                when {
                    outIdx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                        val outFmt = codec.outputFormat
                        if (outFmt.containsKey(MediaFormat.KEY_SAMPLE_RATE)) {
                            sampleRate = outFmt.getInteger(MediaFormat.KEY_SAMPLE_RATE)
                        }
                        if (outFmt.containsKey(MediaFormat.KEY_CHANNEL_COUNT)) {
                            channelCount = outFmt.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
                        }
                    }
                    outIdx >= 0 -> {
                        val outBuf = codec.getOutputBuffer(outIdx)
                        if (outBuf != null && bufferInfo.size > 0) {
                            outBuf.position(bufferInfo.offset)
                            outBuf.limit(bufferInfo.offset + bufferInfo.size)
                            val chunk = ByteArray(bufferInfo.size)
                            outBuf.get(chunk)
                            pcmByteStream.write(chunk)
                        }
                        codec.releaseOutputBuffer(outIdx, false)
                        if ((bufferInfo.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) {
                            sawOutputEos = true
                        }
                    }
                }
            }

            val rawBytes = pcmByteStream.toByteArray()
            val safeChannels = channelCount.coerceIn(1, 2)
            val totalRawSamples = rawBytes.size / (2 * safeChannels)
            // Reject truncated / corrupt files shorter than 0.6 seconds
            if (totalRawSamples < (sampleRate * 0.6f).toInt()) {
                return false
            }

            val shortBuf = ByteBuffer.wrap(rawBytes).order(ByteOrder.LITTLE_ENDIAN).asShortBuffer()
            val mono = FloatArray(totalRawSamples)
            var peak = 0f
            for (i in 0 until totalRawSamples) {
                val sample = if (safeChannels == 2) {
                    val l = shortBuf.get(i * 2).toFloat() / 32768f
                    val r = shortBuf.get(i * 2 + 1).toFloat() / 32768f
                    (l + r) * 0.5f
                } else {
                    shortBuf.get(i).toFloat() / 32768f
                }
                mono[i] = sample
                val ap = abs(sample)
                if (ap > peak) peak = ap
            }
            if (peak < 0.002f) return false

            // Gentle normalization so every recording plays at consistent, warm loudness without clipping
            val gain = (0.76f / peak).coerceIn(0.6f, 3.2f)
            val fadeSamples = minOf((sampleRate * 0.35f).toInt(), totalRawSamples / 5)
            val loopLength = (totalRawSamples - fadeSamples).coerceAtLeast(1)

            val finalPcm = ShortArray(loopLength)
            for (i in 0 until loopLength) {
                val sample = if (i < fadeSamples) {
                    val t = i.toFloat() / fadeSamples.toFloat()
                    // Equal-power crossfade keeps ambient energy steady across the loop seam
                    val fadeIn = sin(t * (PI * 0.5)).toFloat()
                    val fadeOut = cos(t * (PI * 0.5)).toFloat()
                    (mono[i] * fadeIn + mono[loopLength + i] * fadeOut) * gain
                } else {
                    mono[i] * gain
                }
                finalPcm[i] = (sample.coerceIn(-0.96f, 0.96f) * 32767f).toInt().toShort()
            }

            writeMonoWavFile(outputWav, sampleRate, finalPcm)
            return true
        } finally {
            runCatching { codec?.stop() }
            runCatching { codec?.release() }
            runCatching { extractor.release() }
        }
    }

    private fun verifyMediaPlayerReadable(file: File): Boolean {
        val probe = MediaPlayer()
        return try {
            probe.setDataSource(file.absolutePath)
            probe.prepare()
            probe.duration >= 500
        } catch (_: Throwable) {
            false
        } finally {
            runCatching {
                probe.reset()
                probe.release()
            }
        }
    }

    private fun ensureBuiltInTrack(spec: AmbientSoundSpec): File {
        val dest = wavFile(spec.id)
        if (isValidWavFile(dest)) return dest

        cacheDirRoot.mkdirs()
        dest.delete()
        val temp = File(appContext.cacheDir, "builtin_${spec.id}.wav.part")
        temp.delete()

        val sampleRate = 44100
        val durationSec = 14
        val totalSamples = sampleRate * durationSec
        val crossfadeSamples = (sampleRate * 0.45f).toInt()
        val raw = generateStudioNoiseBuffer(spec.id, sampleRate, totalSamples + crossfadeSamples)

        val loopedPcm = ShortArray(totalSamples)
        for (i in 0 until totalSamples) {
            val sample = if (i < crossfadeSamples) {
                val t = i.toFloat() / crossfadeSamples.toFloat()
                val fadeIn = sin(t * (PI * 0.5)).toFloat()
                val fadeOut = cos(t * (PI * 0.5)).toFloat()
                raw[i] * fadeIn + raw[totalSamples + i] * fadeOut
            } else {
                raw[i]
            }
            loopedPcm[i] = (sample.coerceIn(-0.92f, 0.92f) * 32767f).toInt().toShort()
        }

        writeMonoWavFile(temp, sampleRate, loopedPcm)
        if (!temp.renameTo(dest)) {
            temp.copyTo(dest, overwrite = true)
            temp.delete()
        }
        refreshCachedIds()
        return dest
    }

    private fun generateStudioNoiseBuffer(trackId: String, sampleRate: Int, length: Int): FloatArray {
        val out = FloatArray(length)
        when (trackId) {
            "brown_noise" -> {
                val rng = Random(7719)
                var brown = 0f
                var smooth = 0f
                for (i in 0 until length) {
                    val white = rng.nextFloat() * 2f - 1f
                    brown = (brown + 0.022f * white) / 1.018f
                    // Gentle oceanic breathing envelope over 7 seconds
                    val breath = 0.88f + 0.12f * sin(2.0 * PI * i.toDouble() / (sampleRate * 7.0)).toFloat()
                    smooth = smooth * 0.65f + brown * 0.35f
                    out[i] = (smooth * 2.2f * breath).coerceIn(-0.92f, 0.92f)
                }
            }
            "pink_noise" -> {
                // Paul Kellet 7-pole refined pink noise filter (-3dB/octave velvet warmth)
                val rng = Random(5303)
                var b0 = 0f
                var b1 = 0f
                var b2 = 0f
                var b3 = 0f
                var b4 = 0f
                var b5 = 0f
                var b6 = 0f
                for (i in 0 until length) {
                    val white = rng.nextFloat() * 2f - 1f
                    b0 = 0.99886f * b0 + white * 0.0555179f
                    b1 = 0.99332f * b1 + white * 0.0750759f
                    b2 = 0.96900f * b2 + white * 0.1538520f
                    b3 = 0.86650f * b3 + white * 0.3104856f
                    b4 = 0.55000f * b4 + white * 0.5329522f
                    b5 = -0.7616f * b5 - white * 0.0168980f
                    val pink = (b0 + b1 + b2 + b3 + b4 + b5 + b6 + white * 0.5362f) * 0.078f
                    b6 = white * 0.115926f
                    out[i] = pink.coerceIn(-0.90f, 0.90f)
                }
            }
            else -> {
                // Satin multi-pole warm white noise (removes piercing digital highs above ~8kHz)
                val rng = Random(4207)
                var lp1 = 0f
                var lp2 = 0f
                for (i in 0 until length) {
                    val white = rng.nextFloat() * 2f - 1f
                    lp1 = lp1 * 0.52f + white * 0.48f
                    lp2 = lp2 * 0.38f + lp1 * 0.62f
                    out[i] = (lp2 * 0.48f).coerceIn(-0.90f, 0.90f)
                }
            }
        }
        return out
    }

    private fun writeMonoWavFile(dest: File, sampleRate: Int, pcm: ShortArray) {
        val dataByteCount = pcm.size * 2
        FileOutputStream(dest).use { rawOut ->
            BufferedOutputStream(rawOut, 32 * 1024).use { out ->
                val header = ByteArrayOutputStream(44)
                header.write("RIFF".toByteArray(Charsets.US_ASCII))
                writeIntLe(header, 36 + dataByteCount)
                header.write("WAVE".toByteArray(Charsets.US_ASCII))
                header.write("fmt ".toByteArray(Charsets.US_ASCII))
                writeIntLe(header, 16)
                writeShortLe(header, 1) // PCM
                writeShortLe(header, 1) // Mono
                writeIntLe(header, sampleRate)
                writeIntLe(header, sampleRate * 2)
                writeShortLe(header, 2)
                writeShortLe(header, 16)
                header.write("data".toByteArray(Charsets.US_ASCII))
                writeIntLe(header, dataByteCount)
                out.write(header.toByteArray())

                val chunk = ByteArray(16 * 1024)
                var idx = 0
                while (idx < pcm.size) {
                    val count = minOf(chunk.size / 2, pcm.size - idx)
                    for (j in 0 until count) {
                        val v = pcm[idx + j].toInt()
                        chunk[j * 2] = (v and 0xFF).toByte()
                        chunk[j * 2 + 1] = ((v ushr 8) and 0xFF).toByte()
                    }
                    out.write(chunk, 0, count * 2)
                    idx += count
                }
            }
        }
    }

    private fun startWavLoopPlayback(
        trackId: String,
        wav: File,
        mySession: Long,
        resumeByteOffset: Long
    ) {
        val header = readWavFormat(wav) ?: throw IllegalStateException("Corrupt WAV header")
        val channelConfig = if (header.channels >= 2) AudioFormat.CHANNEL_OUT_STEREO else AudioFormat.CHANNEL_OUT_MONO
        val minBuf = AudioTrack.getMinBufferSize(
            header.sampleRate,
            channelConfig,
            AudioFormat.ENCODING_PCM_16BIT
        ).coerceAtLeast(4096)

        val track = AudioTrack.Builder()
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                    .build()
            )
            .setAudioFormat(
                AudioFormat.Builder()
                    .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                    .setSampleRate(header.sampleRate)
                    .setChannelMask(channelConfig)
                    .build()
            )
            .setBufferSizeInBytes(minBuf * 2)
            .setTransferMode(AudioTrack.MODE_STREAM)
            .build()

        synchronized(playerLock) {
            if (sessionSeq.get() != mySession) {
                runCatching { track.release() }
                return
            }
            audioTrack?.let { old ->
                runCatching {
                    old.pause()
                    old.flush()
                    old.stop()
                    old.release()
                }
            }
            val vol = _state.value.volume
            track.setVolume(vol)
            track.play()
            audioTrack = track
        }

        _state.update {
            it.copy(
                activeTrackId = trackId,
                isPlaying = true,
                isLoading = false,
                errorMessage = null
            )
        }

        playbackJob = scope.launch {
            val raf = RandomAccessFile(wav, "r")
            val dataStart = header.dataOffset.toLong()
            val fileEnd = minOf(wav.length(), dataStart + header.dataSize.toLong())
            val frameAlign = (2 * header.channels).toLong().coerceAtLeast(2L)
            var currentPos = (dataStart + (resumeByteOffset - (resumeByteOffset % frameAlign))).let { p ->
                if (p in dataStart until fileEnd) p else dataStart
            }
            val buf = ByteArray(8192)
            try {
                raf.seek(currentPos)
                while (isActive && sessionSeq.get() == mySession) {
                    val remaining = (fileEnd - currentPos).toInt()
                    if (remaining <= 0) {
                        currentPos = dataStart
                        raf.seek(currentPos)
                        continue
                    }
                    val toRead = minOf(buf.size, remaining)
                    val read = raf.read(buf, 0, toRead)
                    if (read <= 0) {
                        currentPos = dataStart
                        raf.seek(currentPos)
                        continue
                    }
                    currentPos += read

                    if (sessionSeq.get() != mySession) break
                    val activeTr = synchronized(playerLock) {
                        if (sessionSeq.get() == mySession) audioTrack else null
                    } ?: break

                    val written = activeTr.write(buf, 0, read, AudioTrack.WRITE_BLOCKING)
                    if (written < 0) break

                    pausedTrackId = trackId
                    pausedDataByteOffset = (currentPos - dataStart).coerceAtLeast(0L)
                }
            } finally {
                runCatching { raf.close() }
                synchronized(playerLock) {
                    if (audioTrack === track) {
                        runCatching {
                            track.pause()
                            track.flush()
                            track.stop()
                            track.release()
                        }
                        audioTrack = null
                    }
                }
            }
        }
    }

    private fun startFallbackMediaPlayer(trackId: String, file: File, mySession: Long) {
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
                if (sessionSeq.get() == mySession) {
                    _state.update {
                        it.copy(
                            activeTrackId = "",
                            isPlaying = false,
                            isLoading = false,
                            errorMessage = "Audio playback error for this sound loop."
                        )
                    }
                }
                true
            }
            prepare()
        }

        val started = synchronized(playerLock) {
            if (sessionSeq.get() != mySession) {
                runCatching {
                    player.reset()
                    player.release()
                }
                false
            } else {
                fallbackMediaPlayer?.let { old ->
                    runCatching {
                        if (old.isPlaying) old.stop()
                        old.reset()
                        old.release()
                    }
                }
                player.start()
                fallbackMediaPlayer = player
                true
            }
        }

        if (started) {
            _state.update {
                it.copy(
                    activeTrackId = trackId,
                    isPlaying = true,
                    isLoading = false,
                    errorMessage = null
                )
            }
        }
    }

    private data class WavHeaderInfo(
        val channels: Int,
        val sampleRate: Int,
        val dataOffset: Int,
        val dataSize: Int
    )

    private fun readWavFormat(file: File): WavHeaderInfo? {
        if (!file.exists() || file.length() < 44L) return null
        return runCatching {
            FileInputStream(file).use { input ->
                val head = ByteArray(12)
                if (input.read(head) < 12) return null
                if (String(head, 0, 4, Charsets.US_ASCII) != "RIFF" ||
                    String(head, 8, 4, Charsets.US_ASCII) != "WAVE"
                ) {
                    return null
                }
                var channels = 1
                var sampleRate = 44100
                var offset = 12
                val chunkHeader = ByteArray(8)
                while (input.read(chunkHeader) == 8) {
                    val id = String(chunkHeader, 0, 4, Charsets.US_ASCII)
                    val size = ByteBuffer.wrap(chunkHeader, 4, 4).order(ByteOrder.LITTLE_ENDIAN).int
                    offset += 8
                    if (id == "fmt " && size >= 16) {
                        val fmt = ByteArray(size)
                        if (input.read(fmt) < 16) return null
                        val bb = ByteBuffer.wrap(fmt).order(ByteOrder.LITTLE_ENDIAN)
                        val audioFmt = bb.short.toInt() and 0xFFFF
                        if (audioFmt != 1) return null
                        channels = bb.short.toInt() and 0xFFFF
                        sampleRate = bb.int
                        offset += size
                    } else if (id == "data" && size > 0) {
                        return WavHeaderInfo(channels, sampleRate, offset, size)
                    } else {
                        var remainingToSkip = size.toLong()
                        while (remainingToSkip > 0L) {
                            val skipped = input.skip(remainingToSkip)
                            if (skipped <= 0L) break
                            remainingToSkip -= skipped
                        }
                        offset += size
                    }
                }
                null
            }
        }.getOrNull()
    }

    private fun findReadyAudioFile(spec: AmbientSoundSpec): File? {
        val w = wavFile(spec.id)
        if (isValidWavFile(w)) return w
        if (!spec.url.startsWith(BUILTIN_SCHEME)) {
            val o = oggFile(spec.id)
            if (isValidOggHeader(o)) return o
        }
        return null
    }

    private fun deleteAllCachedFiles(trackId: String) {
        wavFile(trackId).delete()
        oggFile(trackId).delete()
    }

    private fun isValidOggHeader(file: File): Boolean {
        if (!file.exists() || file.length() < 4096L) return false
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
        if (!file.exists() || file.length() < 4096L) return false
        return readWavFormat(file)?.let { it.dataSize > 4096 } == true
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

    private fun wavFile(trackId: String): File = File(cacheDirRoot, "$trackId.wav")
    private fun oggFile(trackId: String): File = File(cacheDirRoot, "$trackId.ogg")

    companion object {
        private const val BUILTIN_SCHEME = "builtin://"
    }
}
