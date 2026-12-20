package com.jb.speaklab

import android.content.Context
import android.content.res.AssetManager
import com.k2fsa.sherpa.onnx.FeatureConfig
import com.k2fsa.sherpa.onnx.OfflineModelConfig
import com.k2fsa.sherpa.onnx.OfflineRecognizer
import com.k2fsa.sherpa.onnx.OfflineRecognizerConfig
import com.k2fsa.sherpa.onnx.OfflineTts
import com.k2fsa.sherpa.onnx.OfflineTtsConfig
import com.k2fsa.sherpa.onnx.OfflineTtsKokoroModelConfig
import com.k2fsa.sherpa.onnx.OfflineTtsModelConfig
import com.k2fsa.sherpa.onnx.OfflineWhisperModelConfig
import java.io.File
import java.io.FileOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.security.MessageDigest
import java.util.concurrent.Executors
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

data class KokoroVoiceOption(
    val sid: Int,
    val code: String,
    val label: String,
    val accent: String,
    val gender: String
)

class NeuralSpeechEngine(private val appContext: Context) {

    companion object {
        const val DEFAULT_FEMALE_SID = 1 // af_bella
        const val DEFAULT_MALE_SID = 6   // am_michael

        private const val WHISPER_DIR = "models/whisper"
        private const val KOKORO_DIR = "models/kokoro"
        private const val MAX_TTS_CACHE_FILES = 40

        val KOKORO_VOICES: List<KokoroVoiceOption> = listOf(
            KokoroVoiceOption(1, "af_bella", "미국 여성 · Bella (AI)", "en-US", "여성"),
            KokoroVoiceOption(3, "af_sarah", "미국 여성 · Sarah (AI)", "en-US", "여성"),
            KokoroVoiceOption(2, "af_nicole", "미국 여성 · Nicole (AI)", "en-US", "여성"),
            KokoroVoiceOption(4, "af_sky", "미국 여성 · Sky (AI)", "en-US", "여성"),
            KokoroVoiceOption(0, "af", "미국 여성 · 기본 (AI)", "en-US", "여성"),
            KokoroVoiceOption(6, "am_michael", "미국 남성 · Michael (AI)", "en-US", "남성"),
            KokoroVoiceOption(5, "am_adam", "미국 남성 · Adam (AI)", "en-US", "남성"),
            KokoroVoiceOption(7, "bf_emma", "영국 여성 · Emma (AI)", "en-GB", "여성"),
            KokoroVoiceOption(8, "bf_isabella", "영국 여성 · Isabella (AI)", "en-GB", "여성"),
            KokoroVoiceOption(9, "bm_george", "영국 남성 · George (AI)", "en-GB", "남성"),
            KokoroVoiceOption(10, "bm_lewis", "영국 남성 · Lewis (AI)", "en-GB", "남성")
        )

        fun voiceBySid(sid: Int): KokoroVoiceOption? = KOKORO_VOICES.firstOrNull { it.sid == sid }

        fun writeFloatSamplesToWav(samples: FloatArray, sampleRate: Int, outFile: File) {
            val totalAudioBytes = samples.size * 2L
            val tmp = File(outFile.parentFile, "${outFile.name}.tmp")
            FileOutputStream(tmp).use { fos ->
                val header = ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN)
                header.put("RIFF".toByteArray(Charsets.US_ASCII))
                header.putInt((totalAudioBytes + 36L).toInt())
                header.put("WAVE".toByteArray(Charsets.US_ASCII))
                header.put("fmt ".toByteArray(Charsets.US_ASCII))
                header.putInt(16)
                header.putShort(1) // PCM
                header.putShort(1) // Mono
                header.putInt(sampleRate)
                header.putInt(sampleRate * 2)
                header.putShort(2) // BlockAlign
                header.putShort(16) // BitsPerSample
                header.put("data".toByteArray(Charsets.US_ASCII))
                header.putInt(totalAudioBytes.toInt())
                fos.write(header.array())

                val pcmBuf = ByteBuffer.allocate(min(samples.size, 8192) * 2).order(ByteOrder.LITTLE_ENDIAN)
                var offset = 0
                while (offset < samples.size) {
                    val count = min(8192, samples.size - offset)
                    pcmBuf.clear()
                    for (i in 0 until count) {
                        val clamped = max(-1f, min(1f, samples[offset + i]))
                        val s = (clamped * 32767f).toInt().toShort()
                        pcmBuf.putShort(s)
                    }
                    fos.write(pcmBuf.array(), 0, count * 2)
                    offset += count
                }
            }
            if (!tmp.renameTo(outFile)) {
                tmp.copyTo(outFile, overwrite = true)
                tmp.delete()
            }
        }
    }

    private val initExecutor = Executors.newSingleThreadExecutor()
    private val ttsExecutor = Executors.newSingleThreadExecutor()
    private val sttExecutor = Executors.newSingleThreadExecutor()

    @Volatile private var recognizer: OfflineRecognizer? = null
    @Volatile private var offlineTts: OfflineTts? = null
    @Volatile private var ttsSpeakerCount: Int = 0
    @Volatile private var released = false

    @Volatile var isInitializing = false
        private set
    @Volatile var sttError: String? = null
        private set
    @Volatile var ttsError: String? = null
        private set

    fun isSttReady(): Boolean = recognizer != null && !released
    fun isTtsReady(): Boolean = offlineTts != null && !released
    fun speakerCount(): Int = ttsSpeakerCount

    private val ttsCacheDir: File
        get() = File(appContext.cacheDir, "neural_tts_cache").apply { if (!exists()) mkdirs() }

    fun statusSummaryText(): String {
        if (isInitializing) return "AI 오프라인 엔진 초기화 중..."
        val ttsPart = when {
            isTtsReady() -> "Kokoro 음성 준비됨 (${speakerCount().coerceAtLeast(1)}명)"
            ttsError != null -> "Kokoro 미사용 ($ttsError)"
            else -> "Kokoro 미설치"
        }
        val sttPart = when {
            isSttReady() -> "Whisper 인식 준비됨"
            sttError != null -> "Whisper 미사용 ($sttError)"
            else -> "Whisper 미설치"
        }
        return "$ttsPart · $sttPart"
    }

    fun initAsync(onStatusChanged: () -> Unit) {
        if (released || isInitializing) return
        isInitializing = true
        initExecutor.execute {
            val threads = Runtime.getRuntime().availableProcessors().coerceIn(2, 4)
            initKokoroLocked(threads)
            if (!released) onStatusChanged()
            initWhisperLocked(threads)
            isInitializing = false
            if (!released) onStatusChanged()
        }
    }

    private fun assetExists(assets: AssetManager, path: String): Boolean {
        return try {
            assets.open(path).use { true }
        } catch (_: Exception) {
            false
        }
    }

    private fun copyAssetDirRecursive(assets: AssetManager, assetPath: String, destDir: File) {
        val entries = assets.list(assetPath) ?: return
        if (entries.isEmpty()) {
            try {
                assets.open(assetPath).use { input ->
                    destDir.parentFile?.mkdirs()
                    FileOutputStream(destDir).use { output -> input.copyTo(output) }
                }
            } catch (_: Exception) {
                // Empty subdirectory in assets (not a readable file)
            }
        } else {
            if (!destDir.exists()) destDir.mkdirs()
            for (name in entries) {
                copyAssetDirRecursive(assets, "$assetPath/$name", File(destDir, name))
            }
        }
    }

    private fun ensureEspeakDataDir(): File? {
        val assets = appContext.assets
        val hasEspeak = try {
            (assets.list("$KOKORO_DIR/espeak-ng-data")?.isNotEmpty() == true)
        } catch (_: Exception) {
            false
        }
        if (!hasEspeak) return null

        val targetDir = File(appContext.filesDir, "neural_models/espeak-ng-data")
        val marker = File(targetDir, ".ready_v2")
        if (marker.exists() && File(targetDir, "phontab").exists()) {
            return targetDir
        }
        try {
            if (targetDir.exists()) targetDir.deleteRecursively()
            targetDir.mkdirs()
            copyAssetDirRecursive(assets, "$KOKORO_DIR/espeak-ng-data", targetDir)
            marker.writeText("ok")
            return targetDir
        } catch (_: Exception) {
            return null
        }
    }

    private fun initKokoroLocked(threads: Int) {
        if (released || offlineTts != null) return
        val assets = appContext.assets
        val modelAsset = "$KOKORO_DIR/model.int8.onnx"
        val voicesAsset = "$KOKORO_DIR/voices.bin"
        val tokensAsset = "$KOKORO_DIR/tokens.txt"
        if (!assetExists(assets, modelAsset) || !assetExists(assets, voicesAsset) || !assetExists(assets, tokensAsset)) {
            ttsError = "모델 미포함"
            return
        }
        val espeakDir = ensureEspeakDataDir()
        if (espeakDir == null) {
            ttsError = "음소 사전 추출 실패"
            return
        }
        try {
            val config = OfflineTtsConfig(
                model = OfflineTtsModelConfig(
                    kokoro = OfflineTtsKokoroModelConfig(
                        model = modelAsset,
                        voices = voicesAsset,
                        tokens = tokensAsset,
                        dataDir = espeakDir.absolutePath
                    ),
                    numThreads = threads,
                    debug = false,
                    provider = "cpu"
                ),
                maxNumSentences = 1
            )
            val engine = OfflineTts(assetManager = assets, config = config)
            if (released) {
                engine.release()
                return
            }
            offlineTts = engine
            ttsSpeakerCount = try { engine.numSpeakers() } catch (_: Exception) { KOKORO_VOICES.size }
            ttsError = null
        } catch (e: Throwable) {
            ttsError = "초기화 오류"
        }
    }

    private fun initWhisperLocked(threads: Int) {
        if (released || recognizer != null) return
        val assets = appContext.assets
        val encAsset = "$WHISPER_DIR/encoder.int8.onnx"
        val decAsset = "$WHISPER_DIR/decoder.int8.onnx"
        val tokAsset = "$WHISPER_DIR/tokens.txt"
        if (!assetExists(assets, encAsset) || !assetExists(assets, decAsset) || !assetExists(assets, tokAsset)) {
            sttError = "모델 미포함"
            return
        }
        try {
            val config = OfflineRecognizerConfig(
                featConfig = FeatureConfig(sampleRate = 16000, featureDim = 80),
                modelConfig = OfflineModelConfig(
                    whisper = OfflineWhisperModelConfig(
                        encoder = encAsset,
                        decoder = decAsset,
                        language = "en",
                        task = "transcribe",
                        tailPaddings = 1000
                    ),
                    tokens = tokAsset,
                    numThreads = threads,
                    debug = false,
                    provider = "cpu"
                ),
                decodingMethod = "greedy_search"
            )
            val engine = OfflineRecognizer(assetManager = assets, config = config)
            if (released) {
                engine.release()
                return
            }
            recognizer = engine
            sttError = null
        } catch (e: Throwable) {
            sttError = "초기화 오류"
        }
    }

    private fun cacheFileFor(text: String, sid: Int, speed: Float): File {
        val key = "$sid|${String.format(java.util.Locale.US, "%.2f", speed)}|$text"
        val digest = MessageDigest.getInstance("SHA-1").digest(key.toByteArray(Charsets.UTF_8))
        val hex = digest.joinToString("") { "%02x".format(it) }.take(20)
        return File(ttsCacheDir, "k_${sid}_$hex.wav")
    }

    private fun trimCacheIfNeeded() {
        val files = ttsCacheDir.listFiles { f -> f.isFile && f.name.endsWith(".wav") } ?: return
        if (files.size <= MAX_TTS_CACHE_FILES) return
        files.sortBy { it.lastModified() }
        val toDelete = files.size - MAX_TTS_CACHE_FILES
        for (i in 0 until toDelete) {
            try { files[i].delete() } catch (_: Exception) {}
        }
    }

    fun getCachedWavIfPresent(text: String, sid: Int, speed: Float): File? {
        val f = cacheFileFor(text, sid, speed)
        if (f.exists() && f.length() > 44L) {
            f.setLastModified(System.currentTimeMillis())
            return f
        }
        return null
    }

    fun synthesizeAsync(
        text: String,
        sid: Int,
        speed: Float,
        targetFile: File? = null,
        onResult: (File?) -> Unit
    ) {
        val engine = offlineTts
        if (released || engine == null || text.isBlank()) {
            onResult(null)
            return
        }
        val safeSid = if (ttsSpeakerCount > 0) sid.coerceIn(0, ttsSpeakerCount - 1) else sid.coerceAtLeast(0)
        val safeSpeed = speed.coerceIn(0.65f, 1.5f)
        val outFile = targetFile ?: cacheFileFor(text, safeSid, safeSpeed)

        if (targetFile == null && outFile.exists() && outFile.length() > 44L) {
            outFile.setLastModified(System.currentTimeMillis())
            onResult(outFile)
            return
        }

        ttsExecutor.execute {
            if (released) {
                onResult(null)
                return@execute
            }
            try {
                val curEngine = offlineTts ?: run { onResult(null); return@execute }
                val audio = curEngine.generate(text = text, sid = safeSid, speed = safeSpeed)
                if (released || !isValidGeneratedAudio(audio.samples, audio.sampleRate)) {
                    onResult(null)
                    return@execute
                }
                writeFloatSamplesToWav(audio.samples, audio.sampleRate, outFile)
                if (targetFile == null) trimCacheIfNeeded()
                onResult(outFile)
            } catch (_: Throwable) {
                onResult(null)
            }
        }
    }

    private fun isValidGeneratedAudio(samples: FloatArray, sampleRate: Int): Boolean {
        if (samples.size < 256 || sampleRate !in 8000..48000) return false
        var nonZero = 0
        var pinned = 0
        val step = (samples.size / 1000).coerceAtLeast(1)
        var checked = 0
        var i = 0
        while (i < samples.size) {
            val s = samples[i]
            if (s.isNaN() || s.isInfinite()) return false
            val a = abs(s)
            if (a > 1e-4f) nonZero++
            if (a >= 0.995f) pinned++
            checked++
            i += step
        }
        if (nonZero == 0) return false
        if (checked > 20 && pinned > (checked * 0.85f).toInt()) return false
        return true
    }

    fun transcribeAsync(
        samples: FloatArray,
        sampleRate: Int,
        onResult: (String) -> Unit
    ) {
        val engine = recognizer
        if (released || engine == null || samples.size < sampleRate / 5) {
            onResult("")
            return
        }
        sttExecutor.execute {
            if (released) {
                onResult("")
                return@execute
            }
            try {
                val curEngine = recognizer ?: run { onResult(""); return@execute }
                val stream = curEngine.createStream()
                try {
                    stream.acceptWaveform(samples, sampleRate)
                    curEngine.decode(stream)
                    val raw = curEngine.getResult(stream).text
                    onResult(cleanWhisperTranscript(raw))
                } finally {
                    try { stream.release() } catch (_: Exception) {}
                }
            } catch (_: Throwable) {
                onResult("")
            }
        }
    }

    private fun cleanWhisperTranscript(raw: String): String {
        var s = raw
            .replace(Regex("\\[[^\\]]*\\]"), " ")
            .replace(Regex("\\([^\\)]*\\)"), " ")
            .replace(Regex("\\*[^*]*\\*"), " ")
            .replace(Regex("\\s+"), " ")
            .trim()
        val low = s.lowercase(java.util.Locale.US).replace(Regex("[^a-z]"), "")
        if (low in setOf("", "blankaudio", "silence", "inaudible", "music", "applause", "laughter", "sigh")) {
            s = ""
        }
        return s
    }

    fun clearTtsCache() {
        try {
            ttsCacheDir.listFiles()?.forEach { f -> try { f.delete() } catch (_: Exception) {} }
        } catch (_: Exception) {}
    }

    fun release() {
        released = true
        clearTtsCache()
        initExecutor.shutdownNow()
        ttsExecutor.execute {
            try { offlineTts?.release() } catch (_: Exception) {}
            offlineTts = null
        }
        sttExecutor.execute {
            try { recognizer?.release() } catch (_: Exception) {}
            recognizer = null
        }
        ttsExecutor.shutdown()
        sttExecutor.shutdown()
    }
}
