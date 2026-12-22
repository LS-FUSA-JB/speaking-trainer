package com.jb.speaklab

import android.content.Context
import android.content.res.AssetManager
import com.k2fsa.sherpa.onnx.FeatureConfig
import com.k2fsa.sherpa.onnx.OfflineModelConfig
import com.k2fsa.sherpa.onnx.OfflineRecognizer
import com.k2fsa.sherpa.onnx.OfflineRecognizerConfig
import com.k2fsa.sherpa.onnx.OfflineWhisperModelConfig
import java.io.File
import java.io.FileOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.max
import kotlin.math.min

class NeuralSpeechEngine(private val appContext: Context) {

    companion object {
        private const val WHISPER_DIR = "models/whisper"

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
    private val sttExecutor = Executors.newSingleThreadExecutor()

    @Volatile private var recognizer: OfflineRecognizer? = null
    private val released = AtomicBoolean(false)

    @Volatile var isInitializing = false
        private set
    @Volatile var sttError: String? = null
        private set

    fun isSttReady(): Boolean = recognizer != null && !released.get()

    fun statusSummaryText(): String {
        if (isInitializing) return "Whisper AI 인식 엔진 준비 중..."
        return when {
            isSttReady() -> "Whisper AI 오프라인 인식 준비됨"
            sttError != null -> "Whisper 미사용 ($sttError) · 기기 기본 음성인식 사용"
            else -> "Whisper 미설치 · 기기 기본 음성인식 사용"
        }
    }

    fun initAsync(onStatusChanged: () -> Unit) {
        if (released.get() || isInitializing) return
        isInitializing = true
        try {
            initExecutor.execute {
                cleanupLegacyTtsFiles()
                val threads = Runtime.getRuntime().availableProcessors().coerceIn(2, 4)
                initWhisperLocked(threads)
                isInitializing = false
                if (!released.get()) onStatusChanged()
            }
        } catch (_: Exception) {
            isInitializing = false
        }
    }

    private fun cleanupLegacyTtsFiles() {
        try {
            val legacyModels = File(appContext.filesDir, "neural_models")
            if (legacyModels.exists()) legacyModels.deleteRecursively()
        } catch (_: Exception) {}
        try {
            val legacyCache = File(appContext.cacheDir, "neural_tts_cache")
            if (legacyCache.exists()) legacyCache.deleteRecursively()
        } catch (_: Exception) {}
    }

    private fun assetExists(assets: AssetManager, path: String): Boolean {
        return try {
            assets.open(path).use { true }
        } catch (_: Exception) {
            false
        }
    }

    private fun initWhisperLocked(threads: Int) {
        if (released.get() || recognizer != null) return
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
                        tailPaddings = -1
                    ),
                    tokens = tokAsset,
                    numThreads = threads,
                    debug = false,
                    provider = "cpu"
                ),
                decodingMethod = "greedy_search"
            )
            val engine = OfflineRecognizer(assetManager = assets, config = config)
            if (released.get()) {
                engine.release()
                return
            }
            recognizer = engine
            sttError = null
        } catch (_: Throwable) {
            sttError = "초기화 오류"
        }
    }

    fun transcribeAsync(
        samples: FloatArray,
        sampleRate: Int,
        onResult: (String) -> Unit
    ) {
        val engine = recognizer
        if (released.get() || engine == null || samples.size < sampleRate / 5) {
            onResult("")
            return
        }
        try {
            sttExecutor.execute {
                if (released.get()) {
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
        } catch (_: Exception) {
            onResult("")
        }
    }

    private fun cleanWhisperTranscript(raw: String): String {
        var s = raw
            .replace(Regex("\\[[^\\]]*\\]"), " ")
            .replace(Regex("\\([^\\)]*\\)"), " ")
            .replace(Regex("\\*[^*]*\\*"), " ")
            .replace("♪", " ")
            .replace("♫", " ")
            .replace(Regex("\\s+"), " ")
            .trim()
        val low = s.lowercase(java.util.Locale.US).replace(Regex("[^a-z]"), "")
        if (low in setOf("", "blankaudio", "silence", "inaudible", "music", "applause", "laughter", "sigh")) {
            s = ""
        }
        return s
    }

    fun release() {
        if (!released.compareAndSet(false, true)) return
        initExecutor.shutdownNow()
        try {
            sttExecutor.execute {
                try { recognizer?.release() } catch (_: Exception) {}
                recognizer = null
            }
        } catch (_: Exception) {
            try { recognizer?.release() } catch (_: Exception) {}
            recognizer = null
        }
        sttExecutor.shutdown()
    }
}
