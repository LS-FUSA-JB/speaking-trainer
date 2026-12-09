package com.jb.speaklab

import android.Manifest
import android.annotation.SuppressLint
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioRecord
import android.media.MediaPlayer
import android.media.MediaRecorder
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.OpenableColumns
import android.provider.Settings
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.speech.tts.Voice
import android.webkit.JavascriptInterface
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.FrameLayout
import android.widget.Toast
import androidx.activity.OnBackPressedCallback
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.io.InputStream
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.charset.Charset
import java.nio.charset.CodingErrorAction
import java.util.Locale
import java.util.concurrent.atomic.AtomicInteger
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.sqrt

data class OfflineVoiceOption(
    val id: String,
    val label: String,
    val localeTag: String,
    val gender: String,
    val voice: Voice
)

class MainActivity : AppCompatActivity() {

    companion object {
        private const val ASSET_HOST = "appassets.androidplatform.net"
        private const val START_URL = "https://$ASSET_HOST/index.html"

        private const val VOICE_FEMALE = 1
        private const val VOICE_MALE = 2
        private const val VOICE_CUSTOM_3 = 3
        private const val VOICE_CUSTOM_4 = 4

        private const val STT_MODE_PTT = 0
        private const val STT_MODE_MANUAL = 1
        private const val STT_MODE_AUTO = 2

        private const val MAX_WAV_BYTES = 10L * 1024L * 1024L
        private const val MAX_STT_SEGMENTS = 8
        private const val MAX_STT_SESSION_MS = 45_000L
    }

    private lateinit var rootContainer: FrameLayout
    private lateinit var webView: WebView
    private val handler = Handler(Looper.getMainLooper())

    // TTS state
    private var tts: TextToSpeech? = null
    @Volatile private var ttsReady = false
    @Volatile private var ttsInitializing = false
    @Volatile private var hasEnglishTtsCached = false
    @Volatile private var cachedTtsStatusJson = """{"ready":false,"initializing":true,"hasEnglish":false,"notifyUser":false,"usCount":0,"totalCount":0,"voices":[]}"""
    private var ttsGeneration = 0
    private var femaleVoice: Voice? = null
    private var maleVoice: Voice? = null
    private var hasDistinctGenderVoices = false
    private var offlineEnglishVoices: List<OfflineVoiceOption> = emptyList()
    private var offlineVoiceById: Map<String, Voice> = emptyMap()
    private var needsTtsReloadOnResume = false
    private var notifyTtsReloadResult = false
    private var ttsReloadRetryPending = false
    private var ttsReloadRetryRunnable: Runnable? = null

    // STT state
    private var speechRecognizer: SpeechRecognizer? = null
    private var isSttListening = false
    private var activeSttMode = STT_MODE_PTT
    private var activeSttIsDrill = false
    private var sttFinishRequested = false
    private var sttSessionStartMs = 0L
    private var sttSegmentCount = 0
    private val accumulatedTopChunks = mutableListOf<String>()
    private val accumulatedAllCandidates = mutableListOf<String>()
    private var lastPartialText = ""
    private var sttRestartRunnable: Runnable? = null
    private var sttFinishFallbackRunnable: Runnable? = null

    // Recording & Pitch state
    @Volatile private var isRecording = false
    private var audioRecord: AudioRecord? = null
    private var recordThread: Thread? = null
    private var mediaPlayer: MediaPlayer? = null
    private var abCompareRunnable: Runnable? = null
    private var synthTimeoutRunnable: Runnable? = null
    private val pitchJobCounter = AtomicInteger(0)
    private var lastPitchTargetEn = ""
    private var recordedItemKey: String? = null

    // Permission & SAF state
    private var pendingMicAction: String? = null
    private var pendingSttMode = STT_MODE_PTT
    private var pendingSttIsDrill = false
    private var pendingRecItemKey: String? = null
    private var pendingExportCsvText: String? = null
    private var lastBackPressMs = 0L
    private var currentIsDark = false

    private val userWavFile: File
        get() = File(cacheDir, "my_voice_sample.wav")

    private val refWavFile: File
        get() = File(cacheDir, "ref_native_sample.wav")

    private val micPermissionLauncher = registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        val action = pendingMicAction
        pendingMicAction = null
        if (granted) {
            when (action) {
                "RECORD" -> startPcmRecording(pendingRecItemKey)
                "STT" -> {
                    if (pendingSttMode == STT_MODE_PTT && !pendingSttIsDrill) {
                        evalJs("window.__onNativeAudioStopped && window.__onNativeAudioStopped()")
                        Toast.makeText(this, "마이크 권한이 허용되었습니다. 버튼을 꾹 누른 채로 말씀하세요.", Toast.LENGTH_SHORT).show()
                    } else {
                        startSttInternal(pendingSttMode, pendingSttIsDrill)
                    }
                }
            }
        } else {
            when (action) {
                "RECORD" -> evalJs("window.__onNativeRecState && window.__onNativeRecState(false, ${JSONObject.quote("마이크 권한이 필요합니다.")})")
                "STT" -> evalJs("window.__onNativeAudioStopped && window.__onNativeAudioStopped()")
            }
            if (!shouldShowRequestPermissionRationale(Manifest.permission.RECORD_AUDIO)) {
                val styleRes = if (currentIsDark) {
                    androidx.appcompat.R.style.Theme_AppCompat_Dialog_Alert
                } else {
                    androidx.appcompat.R.style.Theme_AppCompat_Light_Dialog_Alert
                }
                AlertDialog.Builder(this, styleRes)
                    .setTitle("마이크 권한 필요")
                    .setMessage("발음 녹음, 억양 분석 및 음성인식 채점을 위해 마이크 권한이 필요합니다.\n기기 설정에서 마이크 권한을 허용해 주세요.")
                    .setPositiveButton("앱 설정 열기") { _, _ ->
                        try {
                            startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", packageName, null)))
                        } catch (_: Exception) {}
                    }
                    .setNegativeButton("취소", null)
                    .show()
            } else {
                Toast.makeText(this, "발음 채점 및 녹음을 위해 마이크 권한이 필요합니다.", Toast.LENGTH_SHORT).show()
            }
        }
    }

    private val importCsvLauncher = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        uri?.let { handleCsvImportUri(it) }
    }

    private val exportCsvLauncher = registerForActivityResult(ActivityResultContracts.CreateDocument("text/csv")) { uri: Uri? ->
        val payload = pendingExportCsvText
        pendingExportCsvText = null
        if (uri != null && payload != null) {
            try {
                contentResolver.openOutputStream(uri)?.use { stream ->
                    stream.write(byteArrayOf(0xEF.toByte(), 0xBB.toByte(), 0xBF.toByte()))
                    stream.write(payload.toByteArray(Charsets.UTF_8))
                }
                Toast.makeText(this, "CSV 내보내기 완료", Toast.LENGTH_SHORT).show()
            } catch (_: Exception) {
                Toast.makeText(this, "CSV 저장 중 오류가 발생했습니다.", Toast.LENGTH_SHORT).show()
            }
        }
    }

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        volumeControlStream = AudioManager.STREAM_MUSIC
        WindowCompat.setDecorFitsSystemWindows(window, false)

        rootContainer = FrameLayout(this).apply {
            setBackgroundColor(Color.parseColor("#FAF7F2"))
            layoutParams = FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
            )
        }

        webView = WebView(this).apply {
            layoutParams = FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
            )
            setBackgroundColor(Color.parseColor("#FAF7F2"))
            overScrollMode = WebView.OVER_SCROLL_NEVER
            settings.apply {
                javaScriptEnabled = true
                domStorageEnabled = true
                databaseEnabled = true
                cacheMode = WebSettings.LOAD_NO_CACHE
                mediaPlaybackRequiresUserGesture = false
                allowFileAccess = false
                allowContentAccess = false
                setSupportZoom(false)
                builtInZoomControls = false
                displayZoomControls = false
                textZoom = 100
            }
            addJavascriptInterface(AndroidBridge(), "Android")
            webChromeClient = WebChromeClient()
            webViewClient = object : WebViewClient() {
                override fun shouldInterceptRequest(view: WebView?, request: WebResourceRequest?): WebResourceResponse? {
                    val uri = request?.url ?: return null
                    if (uri.scheme == "https" && uri.host == ASSET_HOST) {
                        val rawPath = (uri.path ?: "/").removePrefix("/").ifBlank { "index.html" }
                        if (".." in rawPath) return null
                        return try {
                            val stream = assets.open(rawPath)
                            val mime = when {
                                rawPath.endsWith(".html", true) -> "text/html"
                                rawPath.endsWith(".csv", true) -> "text/csv"
                                rawPath.endsWith(".js", true) -> "application/javascript"
                                rawPath.endsWith(".css", true) -> "text/css"
                                rawPath.endsWith(".json", true) || rawPath.endsWith(".webmanifest", true) -> "application/manifest+json"
                                rawPath.endsWith(".png", true) -> "image/png"
                                rawPath.endsWith(".svg", true) -> "image/svg+xml"
                                else -> "application/octet-stream"
                            }
                            WebResourceResponse(mime, "UTF-8", stream).apply {
                                responseHeaders = mapOf("Access-Control-Allow-Origin" to "*", "Cache-Control" to "no-store")
                            }
                        } catch (_: Exception) {
                            WebResourceResponse(
                                "text/plain",
                                "UTF-8",
                                404,
                                "Not Found",
                                mapOf("Cache-Control" to "no-store"),
                                ByteArrayInputStream(ByteArray(0))
                            )
                        }
                    }
                    return null
                }

                override fun shouldOverrideUrlLoading(view: WebView?, request: WebResourceRequest?): Boolean {
                    val url = request?.url?.toString().orEmpty()
                    if (url.startsWith("https://$ASSET_HOST/")) return false
                    return true
                }

                override fun onPageFinished(view: WebView?, url: String?) {
                    super.onPageFinished(view, url)
                    pushTtsStatusToJs(notifyUser = false)
                }
            }
        }

        rootContainer.addView(webView)
        ViewCompat.setOnApplyWindowInsetsListener(rootContainer) { _, insets ->
            val sysBars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            val ime = insets.getInsets(WindowInsetsCompat.Type.ime())
            val bottomPad = max(sysBars.bottom, ime.bottom)
            rootContainer.setPadding(sysBars.left, sysBars.top, sysBars.right, bottomPad)
            insets
        }
        setContentView(rootContainer)
        applySystemBars("#FAF7F2", "#FFFFFF", false)

        setupBackPressHandler()
        initTtsEngine(notifyUser = false)
        initSpeechRecognizer()

        webView.loadUrl(START_URL)
    }

    private fun setupBackPressHandler() {
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                if (isRecording || isSttListening) {
                    stopAllNativeAudio(keepRecording = false)
                    evalJs("window.__onNativeAudioStopped && window.__onNativeAudioStopped()")
                    Toast.makeText(this@MainActivity, "재생/녹음을 중지했습니다.", Toast.LENGTH_SHORT).show()
                    return
                }
                webView.evaluateJavascript("(window.__onNativeBackPress ? window.__onNativeBackPress() : 'EXIT_READY')") { res ->
                    val cleaned = res?.trim()?.trim('"').orEmpty()
                    if (cleaned == "EXIT_READY") {
                        val now = System.currentTimeMillis()
                        if (now - lastBackPressMs < 2000L) {
                            isEnabled = false
                            onBackPressedDispatcher.onBackPressed()
                        } else {
                            lastBackPressMs = now
                            Toast.makeText(this@MainActivity, "한 번 더 누르면 앱이 종료됩니다.", Toast.LENGTH_SHORT).show()
                        }
                    }
                }
            }
        })
    }

    private fun evalJs(script: String) {
        handler.post {
            if (!isDestroyed && !isFinishing) {
                try { webView.evaluateJavascript(script, null) } catch (_: Exception) {}
            }
        }
    }

    private fun applySystemBars(bgHex: String, navHex: String, isDark: Boolean) {
        currentIsDark = isDark
        handler.post {
            if (isDestroyed || isFinishing) return@post
            try {
                val bgColor = Color.parseColor(bgHex)
                val navColor = Color.parseColor(navHex)
                rootContainer.setBackgroundColor(bgColor)
                webView.setBackgroundColor(bgColor)
                @Suppress("DEPRECATION") window.statusBarColor = bgColor
                @Suppress("DEPRECATION") window.navigationBarColor = navColor
                WindowInsetsControllerCompat(window, window.decorView).apply {
                    isAppearanceLightStatusBars = !isDark
                    isAppearanceLightNavigationBars = !isDark
                }
            } catch (_: Exception) {}
        }
    }

    private fun getAppVersionDisplay(): String {
        return try {
            val pi = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                packageManager.getPackageInfo(packageName, PackageManager.PackageInfoFlags.of(0))
            } else {
                @Suppress("DEPRECATION")
                packageManager.getPackageInfo(packageName, 0)
            }
            val vName = pi.versionName ?: "1.0"
            val vCode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) pi.longVersionCode else @Suppress("DEPRECATION") pi.versionCode.toLong()
            "v$vName (Build $vCode)"
        } catch (_: Exception) { "v1.0" }
    }

    private fun getShortVersionName(): String {
        return try {
            val pi = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                packageManager.getPackageInfo(packageName, PackageManager.PackageInfoFlags.of(0))
            } else {
                @Suppress("DEPRECATION")
                packageManager.getPackageInfo(packageName, 0)
            }
            "v${pi.versionName ?: "1.0"}"
        } catch (_: Exception) { "v1.0" }
    }

    // ==================== JS <-> ANDROID BRIDGE ====================
    inner class AndroidBridge {
        @JavascriptInterface
        fun isNative(): Boolean = true

        @JavascriptInterface
        fun getAppVersion(): String = getAppVersionDisplay()

        @JavascriptInterface
        fun getShortVersion(): String = getShortVersionName()

        @JavascriptInterface
        fun setSystemBarColors(bgHex: String, navHex: String, isDark: Boolean) {
            applySystemBars(bgHex, navHex, isDark)
        }

        @JavascriptInterface
        fun showToast(msg: String) {
            handler.post {
                if (!isDestroyed && !isFinishing) Toast.makeText(this@MainActivity, msg, Toast.LENGTH_SHORT).show()
            }
        }

        @JavascriptInterface
        fun getTtsStatusJson(): String = cachedTtsStatusJson

        @JavascriptInterface
        fun speak(text: String, slot: Int, voice3Id: String, voice4Id: String, rate: Float, utteranceId: String): Boolean {
            if (!hasEnglishTtsCached) return false
            handler.post {
                if (isDestroyed || isFinishing) return@post
                stopPlaybackOnly()
                applyVoiceSlot(slot, voice3Id, voice4Id, rate.coerceIn(0.5f, 2.0f))
                val res = tts?.speak(text, TextToSpeech.QUEUE_FLUSH, null, utteranceId) ?: TextToSpeech.ERROR
                if (res != TextToSpeech.SUCCESS) {
                    evalJs("window.__onNativeTtsError && window.__onNativeTtsError(${JSONObject.quote(utteranceId)})")
                }
            }
            return true
        }

        @JavascriptInterface
        fun previewVoiceById(voiceId: String, rate: Float) {
            handler.post {
                if (!hasInstalledEnglishTts()) {
                    pushTtsStatusToJs(notifyUser = false)
                    return@post
                }
                stopPlaybackOnly()
                val v = offlineVoiceById[voiceId]
                if (v != null) {
                    try { tts?.voice = v } catch (_: Exception) { tts?.language = Locale.US }
                } else {
                    tts?.language = Locale.US
                }
                tts?.setPitch(1.0f)
                tts?.setSpeechRate(rate.coerceIn(0.5f, 2.0f))
                tts?.speak("Hello, nice to meet you. How can I help you today?", TextToSpeech.QUEUE_FLUSH, null, "VOICE_PREVIEW")
            }
        }

        @JavascriptInterface
        fun stopTts() {
            handler.post {
                try { tts?.stop() } catch (_: Exception) {}
            }
        }

        @JavascriptInterface
        fun refreshTtsVoices() {
            handler.post {
                if (ttsInitializing) {
                    Toast.makeText(this@MainActivity, "음성 목록을 불러오는 중입니다...", Toast.LENGTH_SHORT).show()
                    return@post
                }
                if (ttsReady) {
                    resolveGenderVoices()
                    if (offlineEnglishVoices.isEmpty()) {
                        reinitializeTts(notifyUser = true)
                    } else {
                        pushTtsStatusToJs(notifyUser = true)
                    }
                } else {
                    reinitializeTts(notifyUser = true)
                }
            }
        }

        @JavascriptInterface
        fun openTtsInstall() {
            handler.post { openDeviceTtsInstallData() }
        }

        @JavascriptInterface
        fun openTtsSettings() {
            handler.post { openDeviceTtsSettings() }
        }

        @JavascriptInterface
        fun startStt(mode: Int, isDrill: Boolean) {
            handler.post {
                if (!hasMicPermission()) {
                    pendingMicAction = "STT"
                    pendingSttMode = mode
                    pendingSttIsDrill = isDrill
                    if (mode == STT_MODE_PTT && !isDrill) {
                        evalJs("window.__onNativeAudioStopped && window.__onNativeAudioStopped()")
                    }
                    micPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
                    return@post
                }
                startSttInternal(mode, isDrill)
            }
        }

        @JavascriptInterface
        fun stopStt() {
            handler.post { requestSttFinishAndGrade() }
        }

        @JavascriptInterface
        fun cancelStt() {
            handler.post { cancelSttInternal() }
        }

        @JavascriptInterface
        fun startRecording(itemKeyStr: String) {
            handler.post {
                pendingRecItemKey = itemKeyStr.ifBlank { null }
                if (!hasMicPermission()) {
                    pendingMicAction = "RECORD"
                    micPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
                    return@post
                }
                stopAllNativeAudio(keepRecording = true)
                startPcmRecording(pendingRecItemKey)
            }
        }

        @JavascriptInterface
        fun stopRecordingAndAnalyze(targetEn: String, voiceSlot: Int, voice3Id: String, voice4Id: String) {
            handler.post {
                stopPcmRecordingAndAnalyze(targetEn, voiceSlot, voice3Id, voice4Id)
            }
        }

        @JavascriptInterface
        fun stopRecordingSilently() {
            handler.post { stopPcmRecordingSilently() }
        }

        @JavascriptInterface
        fun playMyRecording(expectedItemKey: String) {
            handler.post { playMyRecordingInternal(expectedItemKey.ifBlank { null }) }
        }

        @JavascriptInterface
        fun startAbCompare(targetEn: String, voiceSlot: Int, voice3Id: String, voice4Id: String, rate: Float, expectedItemKey: String) {
            handler.post {
                val expKey = expectedItemKey.ifBlank { null }
                if (!userWavFile.exists() || userWavFile.length() <= 44L || (expKey != null && recordedItemKey != null && recordedItemKey != expKey)) {
                    Toast.makeText(this@MainActivity, "먼저 현재 문장을 녹음해 주세요.", Toast.LENGTH_SHORT).show()
                    return@post
                }
                if (!hasInstalledEnglishTts()) {
                    playMyRecordingInternal(expKey)
                    return@post
                }
                stopAllNativeAudio(keepRecording = false)
                applyVoiceSlot(voiceSlot, voice3Id, voice4Id, rate.coerceIn(0.5f, 2.0f))
                val res = tts?.speak(targetEn, TextToSpeech.QUEUE_FLUSH, null, "AB_COMPARE") ?: TextToSpeech.ERROR
                if (res != TextToSpeech.SUCCESS) playMyRecordingInternal(expKey)
            }
        }

        @JavascriptInterface
        fun stopAllAudio() {
            handler.post { stopAllNativeAudio(keepRecording = false) }
        }

        @JavascriptInterface
        fun importCsv() {
            handler.post {
                try {
                    importCsvLauncher.launch(arrayOf("text/*", "*/*"))
                } catch (_: Exception) {
                    Toast.makeText(this@MainActivity, "파일 선택기를 열 수 없습니다.", Toast.LENGTH_SHORT).show()
                }
            }
        }

        @JavascriptInterface
        fun exportCsv(fileName: String, csvText: String) {
            handler.post {
                pendingExportCsvText = csvText
                try {
                    exportCsvLauncher.launch(fileName.ifBlank { "custom_speaking.csv" })
                } catch (_: Exception) {
                    pendingExportCsvText = null
                    Toast.makeText(this@MainActivity, "파일 저장 창을 열 수 없습니다.", Toast.LENGTH_SHORT).show()
                }
            }
        }

        @JavascriptInterface
        fun getLegacyCustomCsv(): String {
            return try {
                val f = File(filesDir, "custom_sentences.csv")
                if (f.exists() && f.length() in 1L..(4L * 1024L * 1024L)) f.readText(Charsets.UTF_8) else ""
            } catch (_: Exception) { "" }
        }

    }

    // ==================== NATIVE TTS ENGINE ====================
    private fun initTtsEngine(notifyUser: Boolean, isAutoRetry: Boolean = false) {
        ttsReloadRetryRunnable?.let { handler.removeCallbacks(it) }; ttsReloadRetryRunnable = null
        if (!isAutoRetry) ttsReloadRetryPending = notifyUser
        val gen = ++ttsGeneration
        ttsReady = false
        ttsInitializing = true
        hasEnglishTtsCached = false
        cachedTtsStatusJson = buildTtsStatusJson(notifyUser = false)
        notifyTtsReloadResult = notifyUser
        try { tts?.stop() } catch (_: Exception) {}
        try { tts?.shutdown() } catch (_: Exception) {}
        tts = TextToSpeech(this) { status ->
            handler.post {
                if (!isDestroyed && !isFinishing && gen == ttsGeneration) {
                    handleTtsInitialized(status, gen)
                }
            }
        }
    }

    private fun reinitializeTts(notifyUser: Boolean) {
        stopAllNativeAudio(keepRecording = false)
        initTtsEngine(notifyUser)
    }

    private fun hasInstalledEnglishTts(): Boolean {
        if (!ttsReady) return false
        if (offlineEnglishVoices.isNotEmpty()) return true
        val totalVoices = try { tts?.voices?.size ?: 0 } catch (_: Exception) { 0 }
        if (totalVoices > 0) return false
        val usAvail = try { tts?.isLanguageAvailable(Locale.US) ?: TextToSpeech.LANG_NOT_SUPPORTED } catch (_: Exception) { TextToSpeech.LANG_NOT_SUPPORTED }
        return usAvail >= TextToSpeech.LANG_AVAILABLE
    }

    private fun handleTtsInitialized(status: Int, gen: Int) {
        ttsInitializing = false
        if (status != TextToSpeech.SUCCESS) {
            ttsReady = false
            offlineEnglishVoices = emptyList()
            offlineVoiceById = emptyMap()
            notifyTtsReloadResult = false
            ttsReloadRetryPending = false
            pushTtsStatusToJs(notifyUser = false)
            return
        }

        val usRes = tts?.setLanguage(Locale.US) ?: TextToSpeech.LANG_NOT_SUPPORTED
        var langOk = (usRes != TextToSpeech.LANG_MISSING_DATA && usRes != TextToSpeech.LANG_NOT_SUPPORTED)
        resolveGenderVoices()
        if (!langOk) {
            val altLocale = offlineEnglishVoices.firstOrNull()?.voice?.locale ?: Locale.ENGLISH
            val altRes = tts?.setLanguage(altLocale) ?: TextToSpeech.LANG_NOT_SUPPORTED
            langOk = (altRes != TextToSpeech.LANG_MISSING_DATA && altRes != TextToSpeech.LANG_NOT_SUPPORTED)
        }
        ttsReady = langOk || offlineEnglishVoices.isNotEmpty()
        hasEnglishTtsCached = hasInstalledEnglishTts()
        cachedTtsStatusJson = buildTtsStatusJson(notifyUser = false)

        val wasReload = notifyTtsReloadResult
        notifyTtsReloadResult = false

        tts?.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
            override fun onStart(utteranceId: String?) {}
            override fun onDone(utteranceId: String?) {
                handler.post {
                    if (isDestroyed || isFinishing || gen != ttsGeneration) return@post
                    when (utteranceId) {
                        "AB_COMPARE" -> {
                            val delayedPlay = Runnable { playMyRecordingInternal(recordedItemKey) }
                            abCompareRunnable = delayedPlay
                            handler.postDelayed(delayedPlay, 350L)
                        }
                        "SYNTH_REF" -> {
                            synthTimeoutRunnable?.let { handler.removeCallbacks(it) }; synthTimeoutRunnable = null
                            runPitchAnalysisInBackground()
                        }
                        else -> {
                            evalJs("window.__onNativeTtsDone && window.__onNativeTtsDone(${JSONObject.quote(utteranceId.orEmpty())})")
                        }
                    }
                }
            }
            private fun onErr(utteranceId: String?) {
                handler.post {
                    if (isDestroyed || isFinishing || gen != ttsGeneration) return@post
                    if (utteranceId == "SYNTH_REF") {
                        synthTimeoutRunnable?.let { handler.removeCallbacks(it) }; synthTimeoutRunnable = null
                        runPitchAnalysisInBackground()
                    } else {
                        evalJs("window.__onNativeTtsError && window.__onNativeTtsError(${JSONObject.quote(utteranceId.orEmpty())})")
                    }
                }
            }
            @Deprecated("Deprecated in Java")
            override fun onError(utteranceId: String?) { onErr(utteranceId) }
            override fun onError(utteranceId: String?, errorCode: Int) { onErr(utteranceId) }
        })

        if (hasInstalledEnglishTts()) {
            ttsReloadRetryPending = false
            pushTtsStatusToJs(notifyUser = wasReload)
        } else if (wasReload && ttsReloadRetryPending) {
            ttsReloadRetryPending = false
            val retryTask = Runnable {
                ttsReloadRetryRunnable = null
                if (!isDestroyed && !isFinishing && !hasInstalledEnglishTts()) {
                    initTtsEngine(notifyUser = true, isAutoRetry = true)
                }
            }
            ttsReloadRetryRunnable = retryTask
            handler.postDelayed(retryTask, 1500L)
        } else {
            ttsReloadRetryPending = false
            pushTtsStatusToJs(notifyUser = false)
        }
    }

    private fun buildTtsStatusJson(notifyUser: Boolean): String {
        val obj = JSONObject()
        obj.put("ready", ttsReady)
        obj.put("initializing", ttsInitializing)
        obj.put("hasEnglish", hasInstalledEnglishTts())
        obj.put("notifyUser", notifyUser)
        val usCount = offlineEnglishVoices.count { it.localeTag.equals("en-US", true) }
        obj.put("usCount", usCount)
        obj.put("totalCount", offlineEnglishVoices.size)
        val arr = JSONArray()
        offlineEnglishVoices.forEach { opt ->
            arr.put(
                JSONObject()
                    .put("id", opt.id)
                    .put("label", opt.label)
                    .put("localeTag", opt.localeTag)
                    .put("gender", opt.gender)
            )
        }
        obj.put("voices", arr)
        return obj.toString()
    }

    private fun pushTtsStatusToJs(notifyUser: Boolean) {
        hasEnglishTtsCached = hasInstalledEnglishTts()
        cachedTtsStatusJson = buildTtsStatusJson(notifyUser = false)
        val json = if (notifyUser) buildTtsStatusJson(notifyUser = true) else cachedTtsStatusJson
        evalJs("window.__onNativeTtsStatus && window.__onNativeTtsStatus($json)")
    }

    private fun normalizeCountryCode(locale: Locale?): String = when (locale?.country?.uppercase(Locale.US).orEmpty()) {
        "US", "USA" -> "US"; "GB", "GBR", "UK" -> "GB"; "AU", "AUS" -> "AU"; "CA", "CAN" -> "CA"
        "IN", "IND" -> "IN"; "IE", "IRL" -> "IE"; "NZ", "NZL" -> "NZ"; "SG", "SGP" -> "SG"
        "ZA", "ZAF" -> "ZA"; "PH", "PHL" -> "PH"
        else -> locale?.country?.uppercase(Locale.US).orEmpty()
    }

    private fun isOfflineInstalledEnglishVoice(v: Voice): Boolean {
        val lang = v.locale?.language?.lowercase(Locale.US).orEmpty()
        if (lang != "en" && lang != "eng") return false
        if (v.isNetworkConnectionRequired) return false
        val feats = v.features.orEmpty()
        if (feats.contains(TextToSpeech.Engine.KEY_FEATURE_NOT_INSTALLED)) return false
        if (feats.any { it.equals("notInstalled", ignoreCase = true) }) return false
        return true
    }

    private fun countryKoreanLabel(locale: Locale?): String = when (normalizeCountryCode(locale)) {
        "US" -> "미국"; "GB" -> "영국"; "AU" -> "호주"; "IN" -> "인도"; "CA" -> "캐나다"
        "IE" -> "아일랜드"; "NZ" -> "뉴질랜드"; "SG" -> "싱가포르"; "ZA" -> "남아공"; "PH" -> "필리핀"
        else -> locale?.getDisplayCountry(Locale.KOREAN)?.takeIf { it.isNotBlank() } ?: "영어"
    }

    private fun countrySortOrder(locale: Locale?): Int = when (normalizeCountryCode(locale)) {
        "US" -> 0; "GB" -> 1; "AU" -> 2; "CA" -> 3; "IN" -> 4; "IE" -> 5; "NZ" -> 6; else -> 9
    }

    private fun detectVoiceGender(v: Voice): String {
        val nameTokens = v.name.lowercase(Locale.US).split(Regex("[^a-z0-9]+")).filter { it.isNotBlank() }.toSet()
        val featTokens = v.features?.flatMap { it.lowercase(Locale.US).split(Regex("[^a-z0-9]+")) }?.filter { it.isNotBlank() }?.toSet().orEmpty()
        val allTokens = nameTokens + featTokens
        val femaleTokens = setOf(
            "sfg", "tpf", "iob", "iog", "sfb", "sfc", "tpa", "tpb", "fis", "gba", "gbb", "gbg", "aue", "auf", "inc", "ind",
            "female", "woman", "samantha", "karen", "victoria", "jenny", "aria", "f", "f00", "f01", "f02", "f03", "f04"
        )
        val maleTokens = setOf(
            "tpd", "iom", "iol", "tpc", "sfd", "sfe", "sfa", "gbd", "gbm", "aud", "aub", "ine", "inf",
            "male", "man", "daniel", "alex", "guy", "davis", "m", "m00", "m01", "m02", "m03", "m04"
        )
        if (allTokens.any { it in femaleTokens }) return "여성"
        if (allTokens.any { it in maleTokens }) return "남성"
        return "기본"
    }

    private fun resolveGenderVoices() {
        val offlineEn = try { tts?.voices?.filter { isOfflineInstalledEnglishVoice(it) }.orEmpty() } catch (_: Exception) { emptyList() }
        val sortedOffline = offlineEn.sortedWith(
            compareBy<Voice> { countrySortOrder(it.locale) }
                .thenBy { when (detectVoiceGender(it)) { "여성" -> 0; "남성" -> 1; else -> 2 } }
                .thenBy { it.name }
        )
        val baseLabels = sortedOffline.map { v -> "${countryKoreanLabel(v.locale)} · ${detectVoiceGender(v)}" }
        val totalCounts = baseLabels.groupingBy { it }.eachCount()
        val seenCounts = mutableMapOf<String, Int>()
        val builtOptions = ArrayList<OfflineVoiceOption>(sortedOffline.size)
        val byId = LinkedHashMap<String, Voice>(sortedOffline.size)
        sortedOffline.forEachIndexed { i, v ->
            val base = baseLabels[i]
            val idxNum = (seenCounts[base] ?: 0) + 1
            seenCounts[base] = idxNum
            val finalLabel = if ((totalCounts[base] ?: 0) > 1) "$base $idxNum" else base
            val normCtry = normalizeCountryCode(v.locale)
            val locTag = if (normCtry.length == 2) "en-$normCtry" else (v.locale?.toLanguageTag()?.ifBlank { "en-US" } ?: "en-US")
            builtOptions.add(OfflineVoiceOption(v.name, finalLabel, locTag, detectVoiceGender(v), v))
            byId[v.name] = v
        }
        offlineEnglishVoices = builtOptions
        offlineVoiceById = byId

        val offlineUs = sortedOffline.filter { normalizeCountryCode(it.locale) == "US" }
        val pool = if (offlineUs.isNotEmpty()) offlineUs else sortedOffline
        val matchedFemale = pool.firstOrNull { detectVoiceGender(it) == "여성" }
        val matchedMale = pool.firstOrNull { it.name != matchedFemale?.name && detectVoiceGender(it) == "남성" }
        if (matchedFemale != null && matchedMale != null) {
            femaleVoice = matchedFemale; maleVoice = matchedMale; hasDistinctGenderVoices = true
        } else if (pool.size >= 2) {
            femaleVoice = matchedFemale ?: pool[0]
            maleVoice = matchedMale ?: pool.firstOrNull { it.name != femaleVoice?.name } ?: pool[1]
            hasDistinctGenderVoices = false
        } else {
            femaleVoice = pool.firstOrNull(); maleVoice = pool.firstOrNull(); hasDistinctGenderVoices = false
        }
    }

    private fun applyVoiceSlot(slot: Int, voice3Id: String, voice4Id: String, rate: Float) {
        val customVoice: Voice? = when (slot) {
            VOICE_CUSTOM_3 -> if (voice3Id.isNotBlank()) offlineVoiceById[voice3Id] else null
            VOICE_CUSTOM_4 -> if (voice4Id.isNotBlank()) offlineVoiceById[voice4Id] else null
            else -> null
        }
        if (customVoice != null) {
            try { tts?.voice = customVoice } catch (_: Exception) { tts?.language = Locale.US }
            tts?.setPitch(1.0f); tts?.setSpeechRate(rate); return
        }
        val effectiveSlot = if (slot == VOICE_MALE) VOICE_MALE else VOICE_FEMALE
        val targetVoice = if (effectiveSlot == VOICE_FEMALE) femaleVoice else maleVoice
        if (targetVoice != null) {
            try { tts?.voice = targetVoice } catch (_: Exception) { tts?.language = Locale.US }
        } else {
            tts?.language = Locale.US
        }
        val pitch = if (hasDistinctGenderVoices) (if (effectiveSlot == VOICE_FEMALE) 1.02f else 0.96f) else (if (effectiveSlot == VOICE_FEMALE) 1.12f else 0.82f)
        tts?.setPitch(pitch); tts?.setSpeechRate(rate)
    }

    private fun openDeviceTtsInstallData() {
        stopAllNativeAudio(keepRecording = false); needsTtsReloadOnResume = true
        val activeEnginePkg = try { tts?.defaultEngine.orEmpty() } catch (_: Exception) { "" }
        if (activeEnginePkg.isNotBlank()) {
            try {
                val targeted = Intent(TextToSpeech.Engine.ACTION_INSTALL_TTS_DATA).setPackage(activeEnginePkg)
                if (targeted.resolveActivity(packageManager) != null) {
                    startActivity(targeted)
                    return
                }
            } catch (_: Exception) {}
        }
        try { startActivity(Intent(TextToSpeech.Engine.ACTION_INSTALL_TTS_DATA)) } catch (_: Exception) { openDeviceTtsSettings() }
    }

    private fun openDeviceTtsSettings() {
        stopAllNativeAudio(keepRecording = false); needsTtsReloadOnResume = true
        try { startActivity(Intent("com.android.settings.TTS_SETTINGS")) }
        catch (_: Exception) {
            try { startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)) }
            catch (_: Exception) {
                try { startActivity(Intent(Settings.ACTION_SETTINGS)) }
                catch (_: Exception) { needsTtsReloadOnResume = false; Toast.makeText(this, "TTS 설정을 열 수 없습니다.", Toast.LENGTH_SHORT).show() }
            }
        }
    }

    // ==================== NATIVE STT ENGINE ====================
    private fun isContinuousMode(): Boolean = !activeSttIsDrill && (activeSttMode == STT_MODE_PTT || activeSttMode == STT_MODE_MANUAL)

    private fun canContinueSttSession(): Boolean =
        sttSegmentCount < MAX_STT_SEGMENTS && (System.currentTimeMillis() - sttSessionStartMs) < MAX_STT_SESSION_MS

    private fun initSpeechRecognizer() {
        if (!SpeechRecognizer.isRecognitionAvailable(this)) return
        speechRecognizer = SpeechRecognizer.createSpeechRecognizer(this).apply {
            setRecognitionListener(object : RecognitionListener {
                override fun onReadyForSpeech(params: Bundle?) {
                    if (!isSttListening) return
                    evalJs("window.__onNativeSttReady && window.__onNativeSttReady()")
                }
                override fun onBeginningOfSpeech() {}
                override fun onRmsChanged(rmsdB: Float) {}
                override fun onBufferReceived(buffer: ByteArray?) {}
                override fun onEndOfSpeech() {}

                override fun onError(error: Int) {
                    if (error == SpeechRecognizer.ERROR_RECOGNIZER_BUSY) { try { speechRecognizer?.cancel() } catch (_: Exception) {} }
                    if (!isSttListening) return

                    val isSoftCutoff = (error == SpeechRecognizer.ERROR_SPEECH_TIMEOUT || error == SpeechRecognizer.ERROR_NO_MATCH)
                    if (isContinuousMode() && !sttFinishRequested && isSoftCutoff) {
                        if (canContinueSttSession()) { scheduleNextSttSegment(); return }
                        else if (accumulatedTopChunks.isNotEmpty() || lastPartialText.isNotBlank()) { finalizeAccumulatedStt(); return }
                    }
                    if (sttFinishRequested && (accumulatedTopChunks.isNotEmpty() || lastPartialText.isNotBlank())) {
                        finalizeAccumulatedStt(); return
                    }

                    sttFinishFallbackRunnable?.let { handler.removeCallbacks(it) }; sttFinishFallbackRunnable = null
                    isSttListening = false; sttFinishRequested = false
                    val isDrill = activeSttIsDrill
                    val reason = when (error) {
                        SpeechRecognizer.ERROR_NETWORK, SpeechRecognizer.ERROR_NETWORK_TIMEOUT -> "네트워크 오류 (오프라인 영어 음성 팩 설치 권장)"
                        SpeechRecognizer.ERROR_AUDIO -> "오디오 입력 오류 (다른 앱이 마이크를 사용 중일 수 있습니다)"
                        SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> "음성 입력 시간이 초과되었습니다."
                        SpeechRecognizer.ERROR_NO_MATCH -> "음성이 뚜렷하게 인식되지 않았습니다."
                        SpeechRecognizer.ERROR_RECOGNIZER_BUSY -> "음성인식기가 바쁩니다. 잠시 후 다시 시도해 주세요."
                        SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> "마이크 권한이 필요합니다."
                        else -> "인식 실패 (코드: $error)"
                    }
                    evalJs("window.__onNativeSttError && window.__onNativeSttError($error, ${JSONObject.quote(reason)}, $isDrill)")
                }

                override fun onResults(results: Bundle?) {
                    if (!isSttListening) return
                    val candidates = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.filter { it.isNotBlank() }.orEmpty()
                    lastPartialText = ""
                    if (candidates.isNotEmpty()) {
                        accumulatedTopChunks.add(candidates.first())
                        accumulatedAllCandidates.addAll(candidates)
                    }
                    if (!isContinuousMode() || sttFinishRequested || !canContinueSttSession()) finalizeAccumulatedStt()
                    else {
                        val combined = accumulatedTopChunks.joinToString(" ")
                        evalJs("window.__onNativeSttPartial && window.__onNativeSttPartial(${JSONObject.quote(combined)})")
                        scheduleNextSttSegment()
                    }
                }

                override fun onPartialResults(partialResults: Bundle?) {
                    if (!isSttListening) return
                    val partial = partialResults?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull().orEmpty().trim()
                    if (partial.isBlank()) return
                    lastPartialText = partial
                    val combined = buildString {
                        if (accumulatedTopChunks.isNotEmpty()) append(accumulatedTopChunks.joinToString(" "))
                        if (isNotEmpty()) append(" ")
                        append(partial)
                    }
                    evalJs("window.__onNativeSttPartial && window.__onNativeSttPartial(${JSONObject.quote(combined)})")
                }

                override fun onEvent(eventType: Int, params: Bundle?) {}
            })
        }
    }

    private fun startSttInternal(mode: Int, isDrill: Boolean) {
        if (speechRecognizer == null) {
            initSpeechRecognizer()
            if (speechRecognizer == null) {
                evalJs("window.__onNativeSttError && window.__onNativeSttError(-1, ${JSONObject.quote("음성인식 서비스를 사용할 수 없습니다.")}, $isDrill)")
                return
            }
        }
        stopAllNativeAudio(keepRecording = false)
        activeSttMode = mode.coerceIn(STT_MODE_PTT, STT_MODE_AUTO)
        activeSttIsDrill = isDrill
        accumulatedTopChunks.clear(); accumulatedAllCandidates.clear(); lastPartialText = ""
        sttSessionStartMs = System.currentTimeMillis(); sttSegmentCount = 0
        sttFinishRequested = false; isSttListening = true
        launchSttSegment()
    }

    private fun launchSttSegment() {
        if (!isSttListening || isDestroyed || isFinishing) return
        sttSegmentCount++
        val isLongWait = !activeSttIsDrill && activeSttMode != STT_MODE_AUTO
        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, "en-US")
            putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 5)
            putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
            putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_COMPLETE_SILENCE_LENGTH_MILLIS, if (activeSttIsDrill) 2200L else if (isLongWait) 5500L else 4000L)
            putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_POSSIBLY_COMPLETE_SILENCE_LENGTH_MILLIS, if (activeSttIsDrill) 1800L else if (isLongWait) 4500L else 3200L)
            putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_MINIMUM_LENGTH_MILLIS, if (activeSttIsDrill) 1500L else if (isLongWait) 8000L else 4000L)
        }
        try { speechRecognizer?.startListening(intent) } catch (_: Exception) { finalizeAccumulatedStt() }
    }

    private fun scheduleNextSttSegment() {
        sttRestartRunnable?.let { handler.removeCallbacks(it) }
        val task = Runnable {
            sttRestartRunnable = null
            if (isSttListening && !sttFinishRequested && !isDestroyed && !isFinishing) launchSttSegment()
        }
        sttRestartRunnable = task; handler.postDelayed(task, 180L)
    }

    private fun requestSttFinishAndGrade() {
        if (!isSttListening) return
        sttFinishRequested = true
        sttRestartRunnable?.let { handler.removeCallbacks(it) }; sttRestartRunnable = null
        try { speechRecognizer?.stopListening() } catch (_: Exception) {}
        sttFinishFallbackRunnable?.let { handler.removeCallbacks(it) }
        val fallback = Runnable { sttFinishFallbackRunnable = null; if (isSttListening) finalizeAccumulatedStt() }
        sttFinishFallbackRunnable = fallback; handler.postDelayed(fallback, 1100L)
    }

    private fun finalizeAccumulatedStt() {
        sttRestartRunnable?.let { handler.removeCallbacks(it) }; sttRestartRunnable = null
        sttFinishFallbackRunnable?.let { handler.removeCallbacks(it) }; sttFinishFallbackRunnable = null
        if (lastPartialText.isNotBlank()) {
            accumulatedTopChunks.add(lastPartialText); accumulatedAllCandidates.add(lastPartialText); lastPartialText = ""
        }
        val combinedTop = accumulatedTopChunks.joinToString(" ").trim()
        val combined = mutableListOf<String>()
        if (combinedTop.isNotBlank()) combined.add(combinedTop)
        combined.addAll(accumulatedAllCandidates)
        accumulatedTopChunks.clear(); accumulatedAllCandidates.clear()
        val isDrill = activeSttIsDrill
        sttFinishRequested = false; isSttListening = false
        try { speechRecognizer?.cancel() } catch (_: Exception) {}
        val arr = JSONArray()
        combined.forEach { arr.put(it) }
        evalJs("window.__onNativeSttResult && window.__onNativeSttResult($arr, $isDrill)")
    }

    private fun cancelSttInternal() {
        sttRestartRunnable?.let { handler.removeCallbacks(it) }; sttRestartRunnable = null
        sttFinishFallbackRunnable?.let { handler.removeCallbacks(it) }; sttFinishFallbackRunnable = null
        sttFinishRequested = false
        accumulatedTopChunks.clear(); accumulatedAllCandidates.clear(); lastPartialText = ""
        if (isSttListening) {
            isSttListening = false
            try { speechRecognizer?.cancel() } catch (_: Exception) {}
        }
    }

    // ==================== NATIVE 16kHz PCM RECORDING & PITCH ====================
    private fun createAudioRecorder(sampleRate: Int, bufSize: Int): AudioRecord? {
        for (src in intArrayOf(MediaRecorder.AudioSource.VOICE_RECOGNITION, MediaRecorder.AudioSource.MIC)) {
            try {
                val rec = AudioRecord(src, sampleRate, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, bufSize)
                if (rec.state == AudioRecord.STATE_INITIALIZED) return rec
                rec.release()
            } catch (_: Exception) {}
        }
        return null
    }

    private fun startPcmRecording(itemKeyStr: String?) {
        val sampleRate = 16000
        val minBuf = AudioRecord.getMinBufferSize(sampleRate, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT).coerceAtLeast(4096)
        try {
            val recorder = createAudioRecorder(sampleRate, minBuf * 2)
            if (recorder == null) {
                evalJs("window.__onNativeRecState && window.__onNativeRecState(false, ${JSONObject.quote("마이크 초기화에 실패했습니다.")})")
                return
            }
            audioRecord = recorder; isRecording = true
            recordedItemKey = itemKeyStr
            recorder.startRecording()
            evalJs("window.__onNativeRecState && window.__onNativeRecState(true, ${JSONObject.quote("녹음 중입니다. 문장을 말한 뒤 중지 버튼을 누르세요.")})")
            recordThread = Thread { writePcmToWav(recorder, userWavFile, sampleRate, minBuf) }.apply { start() }
        } catch (_: SecurityException) {
            stopPcmRecordingSilently()
            evalJs("window.__onNativeRecState && window.__onNativeRecState(false, ${JSONObject.quote("마이크 권한이 필요합니다.")})")
        } catch (_: Exception) {
            stopPcmRecordingSilently()
            evalJs("window.__onNativeRecState && window.__onNativeRecState(false, ${JSONObject.quote("녹음을 시작할 수 없습니다.")})")
        }
    }

    private fun writePcmToWav(recorder: AudioRecord, outFile: File, sampleRate: Int, bufSize: Int) {
        val buffer = ByteArray(bufSize); val maxAudioBytes = sampleRate * 2L * 60L
        var totalAudioLen = 0L; var hitLimit = false
        try {
            FileOutputStream(outFile).use { fos ->
                fos.write(ByteArray(44))
                while (isRecording && totalAudioLen < maxAudioBytes) {
                    val read = recorder.read(buffer, 0, buffer.size)
                    if (read > 0) { fos.write(buffer, 0, read); totalAudioLen += read } else if (read < 0) break
                }
                if (isRecording && totalAudioLen >= maxAudioBytes) hitLimit = true
            }
            RandomAccessFile(outFile, "rw").use { raf ->
                val header = ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN)
                header.put("RIFF".toByteArray(Charsets.US_ASCII)); header.putInt((totalAudioLen + 36L).toInt())
                header.put("WAVE".toByteArray(Charsets.US_ASCII)); header.put("fmt ".toByteArray(Charsets.US_ASCII))
                header.putInt(16); header.putShort(1); header.putShort(1); header.putInt(sampleRate)
                header.putInt((sampleRate * 2L).toInt()); header.putShort(2); header.putShort(16)
                header.put("data".toByteArray(Charsets.US_ASCII)); header.putInt(totalAudioLen.toInt())
                raf.seek(0); raf.write(header.array())
            }
        } catch (_: Exception) {}
        if (hitLimit) {
            handler.post {
                if (!isDestroyed && !isFinishing && isRecording) {
                    stopPcmRecordingSilently()
                    evalJs("window.__onNativeRecState && window.__onNativeRecState(false, ${JSONObject.quote("최대 녹음 시간(60초)에 도달했습니다.")})")
                }
            }
        }
    }

    private fun stopPcmRecordingSilently() {
        isRecording = false
        try { audioRecord?.stop() } catch (_: Exception) {}
        try { recordThread?.join(700) } catch (_: Exception) {}
        try { audioRecord?.release() } catch (_: Exception) {}
        audioRecord = null; recordThread = null
    }

    private fun stopPcmRecordingAndAnalyze(targetEn: String, voiceSlot: Int, voice3Id: String, voice4Id: String) {
        stopPcmRecordingSilently()
        lastPitchTargetEn = targetEn
        evalJs("window.__onNativeRecState && window.__onNativeRecState(false, ${JSONObject.quote("원어민 억양과 비교 분석 중...")})")
        if (tts != null && hasInstalledEnglishTts() && targetEn.isNotBlank()) {
            if (refWavFile.exists()) refWavFile.delete()
            applyVoiceSlot(voiceSlot, voice3Id, voice4Id, 1.0f)
            val res = tts?.synthesizeToFile(targetEn, Bundle(), refWavFile, "SYNTH_REF")
            if (res != TextToSpeech.SUCCESS) runPitchAnalysisInBackground()
            else {
                val timeoutTask = Runnable { synthTimeoutRunnable = null; runPitchAnalysisInBackground() }
                synthTimeoutRunnable = timeoutTask; handler.postDelayed(timeoutTask, 3500L)
            }
        } else {
            runPitchAnalysisInBackground()
        }
    }

    private fun runPitchAnalysisInBackground() {
        val jobId = pitchJobCounter.incrementAndGet()
        val targetEn = lastPitchTargetEn
        Thread {
            try {
                val userAudio = readWavSamples(userWavFile)
                if (userAudio == null || userAudio.first.size < 1600) {
                    sendPitchJson(jobId, emptyList(), emptyList(), "녹음 길이가 너무 짧습니다.")
                    return@Thread
                }
                val userResult = extractNormalizedContour(userAudio.first, userAudio.second, 60)
                val refAudio = readWavSamples(refWavFile)
                val refContour = if (refAudio != null && refAudio.first.size >= 1600) {
                    extractNormalizedContour(refAudio.first, refAudio.second, 60).contour
                } else emptyList()

                val wordCount = targetEn.split(Regex("\\s+")).count { it.isNotBlank() }.coerceAtLeast(1)
                val wpm = ((wordCount / userResult.activeDurationSec.coerceAtLeast(0.5f)) * 60f).toInt()
                val speedFeedback = when {
                    wpm < 95 -> "조금 느림 (${wpm} WPM)"
                    wpm > 185 -> "조금 빠름 (${wpm} WPM)"
                    else -> "자연스러운 속도 (${wpm} WPM)"
                }

                val isQuestion = targetEn.trim().endsWith("?")
                val validPoints = userResult.contour.mapIndexedNotNull { idx, v -> if (v != null) idx to v else null }
                val endingFeedback = if (validPoints.size >= 8) {
                    val midAvg = validPoints.filter { it.first in 15..44 }.map { it.second }.let { if (it.isNotEmpty()) it.average().toFloat() else 0f }
                    val endAvg = validPoints.filter { it.first >= 45 }.map { it.second }.let { if (it.isNotEmpty()) it.average().toFloat() else midAvg }
                    val diffSt = endAvg - midAvg
                    if (isQuestion) {
                        if (diffSt >= 0.7f) "의문문 끝음 상승 (+${String.format(Locale.US, "%.1f", diffSt)}st) 자연스러움"
                        else "의문문 끝음을 조금 올려보세요 (${String.format(Locale.US, "%+.1f", diffSt)}st)"
                    } else {
                        if (diffSt <= 0.6f) "평서문 마무리 (${String.format(Locale.US, "%+.1f", diffSt)}st) 안정적"
                        else "평서문 끝음을 차분히 내려보세요 (${String.format(Locale.US, "%+.1f", diffSt)}st)"
                    }
                } else "유성음 구간이 짧아 억양 기울기 측정 제한됨"

                val contourScoreStr = if (refContour.size == 60 && userResult.contour.size == 60) {
                    var sqErr = 0.0; var pairs = 0
                    for (i in 0 until 60) {
                        val r = refContour[i]; val u = userResult.contour[i]
                        if (r != null && u != null) { val d = (r - u).toDouble(); sqErr += d * d; pairs++ }
                    }
                    if (pairs >= 10) "억양 일치도 ${(100.0 - sqrt(sqErr / pairs) * 12.5).toInt().coerceIn(25, 99)}% · " else ""
                } else ""

                sendPitchJson(jobId, refContour, userResult.contour, "${contourScoreStr}${endingFeedback}\n속도: $speedFeedback")
            } catch (_: Exception) {
                sendPitchJson(jobId, emptyList(), emptyList(), "억양 분석 중 오류가 발생했습니다.")
            }
        }.start()
    }

    private fun sendPitchJson(jobId: Int, ref: List<Float?>, user: List<Float?>, summary: String) {
        handler.post {
            if (isDestroyed || isFinishing || pitchJobCounter.get() != jobId) return@post
            val obj = JSONObject()
            val refArr = JSONArray(); ref.forEach { if (it == null) refArr.put(JSONObject.NULL) else refArr.put(it.toDouble()) }
            val usrArr = JSONArray(); user.forEach { if (it == null) usrArr.put(JSONObject.NULL) else usrArr.put(it.toDouble()) }
            obj.put("refContour", refArr)
            obj.put("userContour", usrArr)
            obj.put("summary", summary)
            evalJs("window.__onNativePitchResult && window.__onNativePitchResult($obj)")
        }
    }

    private fun readWavSamples(file: File): Pair<FloatArray, Int>? {
        val len = file.length()
        if (!file.exists() || len <= 44L || len > MAX_WAV_BYTES) return null
        return try {
            val bytes = file.readBytes()
            if (bytes.size <= 44) return null
            val bb = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
            if (bb.getInt(0) != 0x46464952) return null
            var pos = 12; var sampleRate = 16000; var channels = 1; var bitsPerSample = 16; var dataOffset = -1; var dataSize = 0
            while (pos + 8 <= bytes.size) {
                val chunkId = bb.getInt(pos); val chunkSize = bb.getInt(pos + 4)
                if (chunkSize < 0 || chunkSize > bytes.size - pos - 8) break
                if (chunkId == 0x20746d66 && pos + 24 <= bytes.size) {
                    channels = bb.getShort(pos + 10).toInt(); sampleRate = bb.getInt(pos + 12); bitsPerSample = bb.getShort(pos + 22).toInt()
                } else if (chunkId == 0x61746164) {
                    dataOffset = pos + 8; dataSize = chunkSize.coerceAtMost(bytes.size - dataOffset); break
                }
                pos += 8 + chunkSize + (chunkSize and 1)
            }
            if (dataOffset < 0 || dataSize <= 2 || bitsPerSample != 16 || channels !in 1..2 || sampleRate !in 8000..96000) return null
            val frameCount = (dataSize / 2) / channels
            val out = FloatArray(frameCount)
            for (i in 0 until frameCount) {
                var sum = 0f
                for (c in 0 until channels) sum += bb.getShort(dataOffset + (i * channels + c) * 2).toFloat() / 32768f
                out[i] = sum / channels
            }
            out to sampleRate
        } catch (_: Exception) { null }
    }

    private data class ContourExtractionResult(val contour: List<Float?>, val activeDurationSec: Float)

    private fun extractNormalizedContour(samples: FloatArray, sampleRate: Int, targetPoints: Int): ContourExtractionResult {
        val frameSize = (sampleRate * 0.030).toInt().coerceAtLeast(256)
        val hopSize = (sampleRate * 0.012).toInt().coerceAtLeast(128)
        if (samples.size < frameSize * 2) return ContourExtractionResult(emptyList(), 0.5f)
        val frameRms = mutableListOf<Float>()
        var idx = 0
        while (idx + frameSize <= samples.size) {
            var sumSq = 0.0; var j = 0
            while (j < frameSize) { val v = samples[idx + j].toDouble(); sumSq += v * v; j += 2 }
            frameRms.add(sqrt(sumSq / (frameSize / 2)).toFloat())
            idx += hopSize
        }
        val maxRms = frameRms.maxOrNull() ?: 0f
        if (maxRms < 0.005f) return ContourExtractionResult(emptyList(), 0.5f)
        val silenceThresh = maxRms * 0.14f
        val firstActive = frameRms.indexOfFirst { it > silenceThresh }.coerceAtLeast(0)
        val lastActive = frameRms.indexOfLast { it > silenceThresh }.coerceAtLeast(firstActive)
        val activeFrames = (lastActive - firstActive + 1).coerceAtLeast(1)
        val activeDurationSec = (activeFrames * hopSize).toFloat() / sampleRate
        val minLag = (sampleRate / 400).coerceAtLeast(10)
        val maxLag = (sampleRate / 75).coerceAtMost(frameSize / 2)
        val corrLen = frameSize - maxLag
        val rawF0 = ArrayList<Float?>(activeFrames)
        for (f in firstActive..lastActive) {
            if (frameRms[f] < silenceThresh) { rawF0.add(null); continue }
            val start = f * hopSize
            var energy0 = 0.0; var j = 0
            while (j < corrLen) { val v = samples[start + j].toDouble(); energy0 += v * v; j += 2 }
            if (energy0 <= 1e-8) { rawF0.add(null); continue }
            var bestCorr = 0.0; var bestLag = -1; var lag = minLag
            while (lag <= maxLag) {
                val corr = computeNormCorr(samples, start, corrLen, lag, energy0, 2)
                if (corr > bestCorr) { bestCorr = corr; bestLag = lag }
                lag += 2
            }
            if (bestLag > 0) {
                for (rLag in (bestLag - 2).coerceAtLeast(minLag)..(bestLag + 2).coerceAtMost(maxLag)) {
                    val corr = computeNormCorr(samples, start, corrLen, rLag, energy0, 2)
                    if (corr > bestCorr) { bestCorr = corr; bestLag = rLag }
                }
            }
            rawF0.add(if (bestCorr >= 0.45 && bestLag > 0) sampleRate.toFloat() / bestLag else null)
        }
        val smoothedF0 = ArrayList<Float?>(rawF0.size)
        for (i in rawF0.indices) {
            val curHz = rawF0[i]
            if (curHz == null) smoothedF0.add(null)
            else {
                val win = mutableListOf(curHz)
                if (i > 0) rawF0[i - 1]?.let { win.add(it) }
                if (i < rawF0.lastIndex) rawF0[i + 1]?.let { win.add(it) }
                win.sort()
                smoothedF0.add(win[win.size / 2])
            }
        }
        val validHz = smoothedF0.filterNotNull().sorted()
        if (validHz.size < 4) return ContourExtractionResult(emptyList(), activeDurationSec)
        val medianHz = validHz[validHz.size / 2]
        val semitones = smoothedF0.map { hz -> if (hz == null || hz <= 0f) null else (12.0 * (ln(hz.toDouble() / medianHz.toDouble()) / ln(2.0))).toFloat() }
        val resampled = ArrayList<Float?>(targetPoints)
        for (i in 0 until targetPoints) {
            val pos = (i.toFloat() / (targetPoints - 1)) * (semitones.size - 1)
            val lo = pos.toInt().coerceIn(0, semitones.lastIndex)
            val hi = (lo + 1).coerceIn(0, semitones.lastIndex)
            val frac = pos - lo
            val vLo = semitones[lo]; val vHi = semitones[hi]
            resampled.add(when { vLo != null && vHi != null -> vLo * (1f - frac) + vHi * frac; vLo != null -> vLo; vHi != null -> vHi; else -> null })
        }
        return ContourExtractionResult(resampled, activeDurationSec)
    }

    private fun computeNormCorr(samples: FloatArray, start: Int, corrLen: Int, lag: Int, energy0: Double, step: Int): Double {
        var cross = 0.0; var energyLag = 0.0; var j = 0
        while (j < corrLen) { val a = samples[start + j].toDouble(); val b = samples[start + j + lag].toDouble(); cross += a * b; energyLag += b * b; j += step }
        val denom = sqrt(energy0 * energyLag)
        return if (denom > 1e-8) cross / denom else 0.0
    }

    private fun playMyRecordingInternal(expectedItemKey: String? = null) {
        if (!userWavFile.exists() || userWavFile.length() <= 44L) {
            Toast.makeText(this, "먼저 현재 문장을 녹음해 주세요.", Toast.LENGTH_SHORT).show()
            return
        }
        if (expectedItemKey != null && recordedItemKey != null && recordedItemKey != expectedItemKey) {
            Toast.makeText(this, "현재 문장의 녹음이 없습니다.", Toast.LENGTH_SHORT).show()
            return
        }
        stopAllNativeAudio(keepRecording = false)
        try {
            mediaPlayer = MediaPlayer().apply {
                setDataSource(userWavFile.absolutePath)
                setOnCompletionListener { mp -> try { mp.release() } catch (_: Exception) {}; if (mediaPlayer === mp) mediaPlayer = null }
                prepare(); start()
            }
        } catch (_: Exception) {
            Toast.makeText(this, "녹음 재생 오류. 다시 녹음해 주세요.", Toast.LENGTH_SHORT).show()
        }
    }

    // ==================== NATIVE CSV SAF IMPORT ====================
    private fun handleCsvImportUri(uri: Uri) {
        val fileName = extractFileNameWithoutExt(uri)
        try {
            contentResolver.openInputStream(uri)?.use { stream ->
                val rawBytes = readBoundedBytes(stream, 5 * 1024 * 1024)
                if (rawBytes == null) {
                    Toast.makeText(this, "CSV 파일 크기가 너무 큽니다 (최대 5MB).", Toast.LENGTH_LONG).show()
                    return
                }
                val text = decodeCsvBytesSmart(rawBytes)
                evalJs("window.__onNativeCsvImported && window.__onNativeCsvImported(${JSONObject.quote(fileName)}, ${JSONObject.quote(text)})")
            }
        } catch (_: Exception) {
            Toast.makeText(this, "CSV 파일을 읽는 중 오류가 발생했습니다.", Toast.LENGTH_SHORT).show()
        }
    }

    private fun extractFileNameWithoutExt(uri: Uri): String {
        var name = ""
        try {
            contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
                if (c.moveToFirst()) { val idx = c.getColumnIndex(OpenableColumns.DISPLAY_NAME); if (idx >= 0) name = c.getString(idx).orEmpty() }
            }
        } catch (_: Exception) {}
        if (name.isBlank()) name = uri.lastPathSegment?.substringAfterLast('/').orEmpty()
        return name.substringBeforeLast('.').take(80).trim()
    }

    private fun readBoundedBytes(stream: InputStream, maxBytes: Int): ByteArray? {
        val out = ByteArrayOutputStream(); val buf = ByteArray(8192); var total = 0
        while (true) { val n = stream.read(buf); if (n <= 0) break; total += n; if (total > maxBytes) return null; out.write(buf, 0, n) }
        return out.toByteArray()
    }

    private fun decodeCsvBytesSmart(bytes: ByteArray): String {
        if (bytes.size >= 3 && bytes[0] == 0xEF.toByte() && bytes[1] == 0xBB.toByte() && bytes[2] == 0xBF.toByte()) {
            return String(bytes, 3, bytes.size - 3, Charsets.UTF_8)
        }
        return try {
            Charsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPORT).onUnmappableCharacter(CodingErrorAction.REPORT)
                .decode(ByteBuffer.wrap(bytes)).toString()
        } catch (_: Exception) {
            try { String(bytes, Charset.forName("MS949")) }
            catch (_: Exception) { try { String(bytes, Charset.forName("EUC-KR")) } catch (_: Exception) { String(bytes, Charsets.UTF_8) } }
        }
    }

    // ==================== AUDIO CLEANUP & LIFECYCLE ====================
    private fun stopPlaybackOnly() {
        abCompareRunnable?.let { handler.removeCallbacks(it) }; abCompareRunnable = null
        synthTimeoutRunnable?.let { handler.removeCallbacks(it) }; synthTimeoutRunnable = null
        try { tts?.stop() } catch (_: Exception) {}
        try { mediaPlayer?.stop() } catch (_: Exception) {}
        try { mediaPlayer?.release() } catch (_: Exception) {}
        mediaPlayer = null
    }

    private fun stopAllNativeAudio(keepRecording: Boolean) {
        stopPlaybackOnly()
        cancelSttInternal()
        if (!keepRecording && isRecording) stopPcmRecordingSilently()
    }

    private fun hasMicPermission(): Boolean =
        ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED

    private fun cleanupTempAudioFiles() {
        try { if (userWavFile.exists()) userWavFile.delete() } catch (_: Exception) {}
        try { if (refWavFile.exists()) refWavFile.delete() } catch (_: Exception) {}
    }

    override fun onResume() {
        super.onResume()
        webView.onResume()
        if (needsTtsReloadOnResume) {
            needsTtsReloadOnResume = false
            reinitializeTts(notifyUser = true)
        }
    }

    override fun onPause() {
        super.onPause()
        ttsReloadRetryRunnable?.let { handler.removeCallbacks(it) }; ttsReloadRetryRunnable = null
        stopAllNativeAudio(keepRecording = false)
        try { webView.evaluateJavascript("window.__onNativeAudioStopped && window.__onNativeAudioStopped()", null) } catch (_: Exception) {}
        webView.onPause()
    }

    override fun onDestroy() {
        ttsGeneration++
        pitchJobCounter.incrementAndGet()
        stopAllNativeAudio(keepRecording = false)
        handler.removeCallbacksAndMessages(null)
        cleanupTempAudioFiles()
        try { tts?.shutdown() } catch (_: Exception) {}
        try { speechRecognizer?.destroy() } catch (_: Exception) {}
        try {
            webView.removeJavascriptInterface("Android")
            rootContainer.removeView(webView)
            webView.destroy()
        } catch (_: Exception) {}
        super.onDestroy()
    }
}
