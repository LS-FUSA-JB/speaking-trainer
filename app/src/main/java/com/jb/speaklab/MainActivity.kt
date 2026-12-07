package com.jb.speaklab

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.DashPathEffect
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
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
import android.text.Editable
import android.text.Spannable
import android.text.SpannableStringBuilder
import android.text.TextPaint
import android.text.TextWatcher
import android.text.method.LinkMovementMethod
import android.text.style.ClickableSpan
import android.text.style.ForegroundColorSpan
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.widget.*
import androidx.activity.OnBackPressedCallback
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.io.InputStream
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.charset.Charset
import java.nio.charset.CodingErrorAction
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.atomic.AtomicInteger
import kotlin.math.abs
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

data class DialogueItem(
    val env: String,
    val category: String,
    val speaker: String, // "Partner" or "Me"
    val kr: String,
    val en: String,
    val tip: String,
    var bookmarked: Boolean = false
)

data class OfflineVoiceOption(
    val id: String,
    val label: String,
    val voice: Voice
)

class PitchGraphView(context: Context) : View(context) {
    private var refContour: List<Float?> = emptyList()
    private var userContour: List<Float?> = emptyList()

    private val density = resources.displayMetrics.density
    private fun dpF(v: Float): Float = v * density
    private fun spF(v: Float): Float = TypedValue.applyDimension(
        TypedValue.COMPLEX_UNIT_SP, v, resources.displayMetrics
    )

    private val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#D914171D")
        style = Paint.Style.FILL
    }
    private val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#2A303C")
        style = Paint.Style.STROKE
        strokeWidth = dpF(1f)
    }
    private val gridPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#262C38")
        style = Paint.Style.STROKE
        strokeWidth = dpF(0.8f)
        pathEffect = DashPathEffect(floatArrayOf(dpF(4f), dpF(4f)), 0f)
    }
    private val refPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#38BDF8")
        style = Paint.Style.STROKE
        strokeWidth = dpF(2.2f)
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }
    private val userPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#34D399")
        style = Paint.Style.STROKE
        strokeWidth = dpF(2.5f)
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }
    private val labelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#9CA3AF")
        textSize = spF(10.5f)
    }

    fun applyThemeColors(panelBg: Int, borderColor: Int) {
        bgPaint.color = panelBg
        borderPaint.color = borderColor
        invalidate()
    }

    fun setContours(ref: List<Float?>, user: List<Float?>) {
        refContour = ref
        userContour = user
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f) return

        val radius = dpF(9f)
        val padL = dpF(10f)
        val padR = dpF(10f)
        val padT = dpF(22f)
        val padB = dpF(10f)
        val plotW = (w - padL - padR).coerceAtLeast(10f)
        val plotH = (h - padT - padB).coerceAtLeast(10f)

        canvas.drawRoundRect(0f, 0f, w, h, radius, radius, bgPaint)
        canvas.drawRoundRect(dpF(0.5f), dpF(0.5f), w - dpF(0.5f), h - dpF(0.5f), radius, radius, borderPaint)

        val midY = padT + plotH * 0.5f
        val topY = padT + plotH * 0.15f
        val botY = padT + plotH * 0.85f
        canvas.drawLine(padL, topY, w - padR, topY, gridPaint)
        canvas.drawLine(padL, midY, w - padR, midY, gridPaint)
        canvas.drawLine(padL, botY, w - padR, botY, gridPaint)

        val legendY = dpF(14f)
        val refLabel = "━ 원어민 억양"
        labelPaint.color = Color.parseColor("#38BDF8")
        canvas.drawText(refLabel, padL, legendY, labelPaint)
        val refLabelW = labelPaint.measureText(refLabel)
        labelPaint.color = Color.parseColor("#34D399")
        canvas.drawText("━ 내 억양", padL + refLabelW + dpF(14f), legendY, labelPaint)

        if (refContour.isEmpty() && userContour.isEmpty()) {
            labelPaint.color = Color.parseColor("#6B7280")
            canvas.drawText("녹음 후 원어민 vs 내 억양 곡선이 여기에 표시됩니다.", padL, midY + dpF(4f), labelPaint)
            return
        }

        drawSeries(canvas, refContour, refPaint, padL, padT, plotW, plotH)
        drawSeries(canvas, userContour, userPaint, padL, padT, plotW, plotH)
    }

    private fun drawSeries(
        canvas: Canvas,
        data: List<Float?>,
        paint: Paint,
        padL: Float,
        padT: Float,
        plotW: Float,
        plotH: Float
    ) {
        if (data.size < 2) return
        val path = Path()
        var started = false
        val maxSemitone = 9f
        for (i in data.indices) {
            val st = data[i]
            if (st == null) {
                started = false
                continue
            }
            val clamped = st.coerceIn(-maxSemitone, maxSemitone)
            val normY = 0.5f - (clamped / (2f * maxSemitone))
            val x = padL + (i.toFloat() / (data.size - 1)) * plotW
            val y = padT + normY * plotH
            if (!started) {
                path.moveTo(x, y)
                started = true
            } else {
                path.lineTo(x, y)
            }
        }
        canvas.drawPath(path, paint)
    }
}

class MainActivity : AppCompatActivity(), TextToSpeech.OnInitListener {

    companion object {
        private const val ENV_ALL = "전체"
        private const val ENV_CUSTOM = "⭐ 사용자 지정"
        private const val VOICE_FEMALE = 1    // 음성 1 (여성)
        private const val VOICE_MALE = 2      // 음성 2 (남성)
        private const val VOICE_CUSTOM_3 = 3  // 음성 3 (내장 오프라인 지정)
        private const val VOICE_CUSTOM_4 = 4  // 음성 4 (내장 오프라인 지정)
        private const val EXAMPLE_VOICE_AUTO = 0 // 상대방과 반대 성별 자동
        private const val MAX_CUSTOM_IMPORT_ROWS = 3000
        private const val MAX_CUSTOM_TOTAL_ROWS = 5000
        private const val MAX_WAV_BYTES = 10L * 1024L * 1024L // 10MB
    }

    private val defaultItems = mutableListOf<DialogueItem>()
    private val customItems = mutableListOf<DialogueItem>()
    private val weakSet = mutableSetOf<String>()

    private var selectedEnv = ENV_ALL
    private var selectedCategory = "전체"
    private var searchQuery = ""
    private var bookmarkOnly = false
    private var weakOnly = false
    private var currentIndex = 0
    private var exportCustomMode = true

    // Settings (persisted)
    private var isTikiTakaMode = true           // 기본 모드: 티키타카 대화! (false = 선택 문장 집중 연습)
    private var tikiTakaPassThreshold = 70      // 티키타카 자동 넘김 통과 기준 (%)
    private var autoMicAfterPartner = false     // 상대방 말 끝난 뒤 자동 발음채점(마이크) 시작 여부
    private var isLargeFont = false
    private var speechRate = 1.0f
    private var partnerVoiceSlot = VOICE_FEMALE // 상대방 기본: 음성 1 (여성)
    private var voice3Id = ""                   // 음성 3 저장 ID
    private var voice3Label = ""                // 음성 3 한글 라벨
    private var voice4Id = ""                   // 음성 4 저장 ID
    private var voice4Label = ""                // 음성 4 한글 라벨
    private var exampleVoiceMode = EXAMPLE_VOICE_AUTO // 내 문장 예시(원음) 음성: 기본 자동(반대 성별)
    private var defaultBgIndex = 0              // 배경 없는 카테고리 기본 화면 (0, 1, 2)
    private var forceDefaultBg = false
    private var hideEnglish = false

    // Runtime states
    private var isShadowing = false
    private var isHandsFree = false
    @Volatile private var isRecording = false
    private var isSttListening = false
    private var isPartnerSpeaking = false
    private var dialogueFinishedFlag = false
    private var revealTemp = false
    private var recordedItemKey: String? = null
    private var pendingMicAction: String? = null
    private var pendingPartnerSpeak = false
    private val pitchJobCounter = AtomicInteger(0)

    // Daily stats
    private var todayDateStr = ""
    private var todayPracticeCount = 0
    private var todayScoreSum = 0

    // Audio / TTS / STT
    private var tts: TextToSpeech? = null
    private var ttsReady = false
    private var femaleVoice: Voice? = null
    private var maleVoice: Voice? = null
    private var hasDistinctGenderVoices = false
    private var offlineEnglishVoices: List<OfflineVoiceOption> = emptyList()
    private var offlineVoiceById: Map<String, Voice> = emptyMap()
    private var needsTtsReloadOnResume = false
    private var notifyTtsReloadResult = false
    private var ttsGeneration = 0
    private var activeSettingsDialog: AlertDialog? = null
    private var activeVoicePickerDialog: AlertDialog? = null
    private var activeVoicePickerRefresh: (() -> Unit)? = null
    private var activeSettingsVoiceRefresh: (() -> Unit)? = null
    private var speechRecognizer: SpeechRecognizer? = null
    private var mediaPlayer: MediaPlayer? = null
    private var audioRecord: AudioRecord? = null
    private var recordThread: Thread? = null
    private val handler = Handler(Looper.getMainLooper())
    private var handsFreeRunnable: Runnable? = null
    private var abCompareRunnable: Runnable? = null
    private var tikiTakaAdvanceRunnable: Runnable? = null
    private var autoMicRunnable: Runnable? = null
    private var synthTimeoutRunnable: Runnable? = null
    private var sttHasResult = false
    private var lastBackPressMs = 0L

    // Dynamic themed UI containers
    private lateinit var backdropView: ThemeBackdropView
    private lateinit var mainContainer: LinearLayout
    private lateinit var partnerBubbleLayout: LinearLayout
    private lateinit var cardLayout: LinearLayout
    private lateinit var envScroll: HorizontalScrollView
    private lateinit var catScroll: HorizontalScrollView
    private lateinit var envRow: LinearLayout
    private lateinit var catRow: LinearLayout
    private lateinit var tvStatsBar: TextView
    private lateinit var tvPartnerHeader: TextView
    private lateinit var tvPartnerEn: TextView
    private lateinit var tvPartnerKr: TextView
    private lateinit var btnPartnerReplay: Button
    private lateinit var tvSpeakerBadge: TextView
    private lateinit var tvPathInfo: TextView
    private lateinit var tvCounter: TextView
    private lateinit var tvPromptKr: TextView
    private lateinit var tvTargetEn: TextView
    private lateinit var tvTip: TextView
    private lateinit var tvSttResult: TextView
    private lateinit var tvPitchSummary: TextView
    private lateinit var tvFooter: TextView
    private lateinit var pitchGraphView: PitchGraphView

    private lateinit var btnModeToggle: Button
    private lateinit var btnBookmarkFilter: Button
    private lateinit var btnWeakFilter: Button
    private lateinit var btnFontToggle: Button
    private lateinit var btnHideEn: Button
    private lateinit var btnCardBookmark: Button
    private lateinit var btnSpeak: Button
    private lateinit var btnSpeed: Button
    private lateinit var btnVoice: Button
    private lateinit var btnShadow: Button
    private lateinit var btnHandsFree: Button
    private lateinit var btnRecord: Button
    private lateinit var btnStt: Button
    private lateinit var btnNext: Button
    private lateinit var etSearch: EditText

    private val userWavFile: File
        get() = File(cacheDir, "my_voice_sample.wav")

    private val refWavFile: File
        get() = File(cacheDir, "ref_native_sample.wav")

    private val micPermissionLauncher = registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        val action = pendingMicAction
        pendingMicAction = null
        if (granted) {
            when (action) {
                "RECORD" -> toggleRecording()
                "STT" -> toggleSttCheck()
            }
        } else {
            if (!shouldShowRequestPermissionRationale(Manifest.permission.RECORD_AUDIO)) {
                AlertDialog.Builder(this)
                    .setTitle("마이크 권한 필요")
                    .setMessage("발음 녹음, 억양 분석 및 음성인식 채점을 위해 마이크 권한이 필요합니다.\n기기 설정 > 권한에서 마이크를 허용해 주세요.")
                    .setPositiveButton("앱 설정 열기") { _, _ ->
                        try {
                            val intent = Intent(
                                Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                                Uri.fromParts("package", packageName, null)
                            )
                            startActivity(intent)
                        } catch (_: Exception) {}
                    }
                    .setNegativeButton("취소", null)
                    .show()
            } else {
                Toast.makeText(this, "발음 녹음 및 채점을 위해 마이크 권한이 필요합니다.", Toast.LENGTH_SHORT).show()
            }
        }
    }

    private val importCustomCsvLauncher = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        uri?.let { loadCustomCsvFromUri(it) }
    }

    private val exportCsvLauncher = registerForActivityResult(ActivityResultContracts.CreateDocument("text/csv")) { uri: Uri? ->
        uri?.let { saveCsvToUri(it, exportCustomMode) }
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
            val vCode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                pi.longVersionCode
            } else {
                @Suppress("DEPRECATION")
                pi.versionCode.toLong()
            }
            "v$vName (Build $vCode)"
        } catch (_: Exception) {
            "v1.0"
        }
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
        } catch (_: Exception) {
            "v1.0"
        }
    }

    private fun isCustomSlotInstalled(slot: Int): Boolean = when (slot) {
        VOICE_CUSTOM_3 -> voice3Id.isNotBlank() && offlineVoiceById.containsKey(voice3Id)
        VOICE_CUSTOM_4 -> voice4Id.isNotBlank() && offlineVoiceById.containsKey(voice4Id)
        else -> true
    }

    private fun effectivePartnerVoiceSlot(): Int = when (partnerVoiceSlot) {
        VOICE_CUSTOM_3 -> if (isCustomSlotInstalled(VOICE_CUSTOM_3)) VOICE_CUSTOM_3 else VOICE_FEMALE
        VOICE_CUSTOM_4 -> if (isCustomSlotInstalled(VOICE_CUSTOM_4)) VOICE_CUSTOM_4 else VOICE_FEMALE
        VOICE_MALE -> VOICE_MALE
        else -> VOICE_FEMALE
    }

    private fun voiceLabelShort(slot: Int): String = when (slot) {
        VOICE_MALE -> "음성2(남)"
        VOICE_CUSTOM_3 -> if (isCustomSlotInstalled(VOICE_CUSTOM_3)) "음성3" else "음성1(여)"
        VOICE_CUSTOM_4 -> if (isCustomSlotInstalled(VOICE_CUSTOM_4)) "음성4" else "음성1(여)"
        else -> "음성1(여)"
    }

    private fun voiceLabelFull(slot: Int): String = when (slot) {
        VOICE_MALE -> "음성 2 (남성)"
        VOICE_CUSTOM_3 -> {
            if (isCustomSlotInstalled(VOICE_CUSTOM_3)) {
                val lbl = voice3Label.ifBlank { "사용자 지정" }
                "음성 3 ($lbl)"
            } else {
                "음성 1 (여성 · 음성 3 미설치 폴백)"
            }
        }
        VOICE_CUSTOM_4 -> {
            if (isCustomSlotInstalled(VOICE_CUSTOM_4)) {
                val lbl = voice4Label.ifBlank { "사용자 지정" }
                "음성 4 ($lbl)"
            } else {
                "음성 1 (여성 · 음성 4 미설치 폴백)"
            }
        }
        else -> "음성 1 (여성)"
    }

    private fun partnerBubbleVoiceLabel(slot: Int): String = when (slot) {
        VOICE_MALE -> "음성2 · 남성"
        VOICE_CUSTOM_3 -> if (isCustomSlotInstalled(VOICE_CUSTOM_3)) {
            "음성3 · ${voice3Label.ifBlank { "사용자 지정" }}"
        } else {
            "음성1 · 여성"
        }
        VOICE_CUSTOM_4 -> if (isCustomSlotInstalled(VOICE_CUSTOM_4)) {
            "음성4 · ${voice4Label.ifBlank { "사용자 지정" }}"
        } else {
            "음성1 · 여성"
        }
        else -> "음성1 · 여성"
    }

    private fun isEffectivePartnerVoiceFemale(): Boolean {
        return when (effectivePartnerVoiceSlot()) {
            VOICE_FEMALE -> true
            VOICE_MALE -> false
            VOICE_CUSTOM_3 -> {
                val v = offlineVoiceById[voice3Id]
                if (v != null) detectVoiceGender(v) != "남성" else !voice3Label.contains("남성")
            }
            VOICE_CUSTOM_4 -> {
                val v = offlineVoiceById[voice4Id]
                if (v != null) detectVoiceGender(v) != "남성" else !voice4Label.contains("남성")
            }
            else -> true
        }
    }

    private fun effectiveExampleVoiceSlot(): Int = when (exampleVoiceMode) {
        VOICE_FEMALE -> VOICE_FEMALE
        VOICE_MALE -> VOICE_MALE
        else -> if (isEffectivePartnerVoiceFemale()) VOICE_MALE else VOICE_FEMALE
    }

    /**
     * 현재 티키타카 대화 자동 흐름이 활성화되는 컨텍스트인지 여부.
     * - 기본 모드(isTikiTakaMode == true)
     * - 사용자 지정/검색/북마크/약점 필터 중에는 단독 문장 집중 연습으로 자동 전환
     */
    private fun isTikiTakaActiveContext(): Boolean =
        isTikiTakaMode &&
            selectedEnv != ENV_CUSTOM &&
            !bookmarkOnly &&
            !weakOnly &&
            searchQuery.isBlank()

    private fun isTikiTakaVisualActive(): Boolean =
        isTikiTakaActiveContext() && !isShadowing && !isHandsFree

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        volumeControlStream = AudioManager.STREAM_MUSIC
        WindowCompat.setDecorFitsSystemWindows(window, false)
        WindowInsetsControllerCompat(window, window.decorView).apply {
            isAppearanceLightStatusBars = false
            isAppearanceLightNavigationBars = false
        }
        loadPrefs()
        loadInitialData()
        validateRestoredSelection()
        setupUi()
        setupBackPressHandler()
        initTtsEngine(notifyUser = false)
        initSpeechRecognizer()
        rebuildEnvChips()
        rebuildCategoryChips()
        updateModeButtonUi()
        updateVoiceButtonLabel()
        updateStatsBanner()
        renderCurrent()
    }

    private fun setupBackPressHandler() {
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                if (isRecording || isSttListening || isShadowing || isHandsFree || isPartnerSpeaking) {
                    stopAllAudio(keepRecording = false)
                    renderCurrent()
                    Toast.makeText(this@MainActivity, "재생/녹음을 중지했습니다.", Toast.LENGTH_SHORT).show()
                    return
                }
                val now = System.currentTimeMillis()
                if (now - lastBackPressMs < 2000L) {
                    isEnabled = false
                    onBackPressedDispatcher.onBackPressed()
                } else {
                    lastBackPressMs = now
                    Toast.makeText(this@MainActivity, "한 번 더 누르면 앱이 종료됩니다.", Toast.LENGTH_SHORT).show()
                }
            }
        })
    }

    private fun validateRestoredSelection() {
        val validEnvs = setOf(ENV_ALL, ENV_CUSTOM) + defaultItems.map { it.env }
        if (selectedEnv !in validEnvs) {
            selectedEnv = ENV_ALL
            selectedCategory = "전체"
            currentIndex = 0
            return
        }
        val validCats = if (selectedEnv == ENV_CUSTOM) {
            setOf("전체") + customItems.map { it.category }
        } else {
            val base = if (selectedEnv == ENV_ALL) defaultItems else defaultItems.filter { it.env == selectedEnv }
            setOf("전체") + base.map { it.category }
        }
        if (selectedCategory !in validCats) {
            selectedCategory = "전체"
            currentIndex = 0
        }
    }

    private fun setupUi() {
        val frameRoot = FrameLayout(this)

        backdropView = ThemeBackdropView(this).apply {
            layoutParams = FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
            )
        }
        frameRoot.addView(backdropView)

        val scrollView = ScrollView(this).apply {
            setBackgroundColor(Color.TRANSPARENT)
            isFillViewport = true
            layoutParams = FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
            )
        }
        mainContainer = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(12), dp(10), dp(12), dp(20))
        }
        scrollView.addView(mainContainer)
        frameRoot.addView(scrollView)

        ViewCompat.setOnApplyWindowInsetsListener(frameRoot) { _, insets ->
            val sysBars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            mainContainer.setPadding(
                dp(12) + sysBars.left,
                dp(10) + sysBars.top,
                dp(12) + sysBars.right,
                dp(20) + sysBars.bottom
            )
            insets
        }

        // 0. 오늘의 훈련 대시보드 배너
        tvStatsBar = TextView(this).apply {
            setTextColor(Color.parseColor("#93C5FD"))
            textSize = 11.5f
            setPadding(dp(10), dp(5), dp(10), dp(5))
            background = roundedBg("#CC171C26")
        }
        mainContainer.addView(tvStatsBar)
        mainContainer.addView(spaceV(7))

        // 1. 상단 유틸 바 (모드전환: 티키타카/선택집중 | 설정 | 북마크 | 약점 | 글자 | 영어숨김 | CSV)
        val topScroll = HorizontalScrollView(this).apply { isHorizontalScrollBarEnabled = false }
        val topBar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        btnModeToggle = makeSmallChip("💬 티키타카") {
            togglePracticeMode()
        }
        val btnSettings = makeSmallChip("⚙️ 설정") { showSettingsDialog() }
        btnBookmarkFilter = makeSmallChip("☆ 전체") {
            bookmarkOnly = !bookmarkOnly
            btnBookmarkFilter.text = if (bookmarkOnly) "★ 북마크" else "☆ 전체"
            btnBookmarkFilter.background = roundedBg(if (bookmarkOnly) "#B45309" else "#CC262B34")
            stopAllAudio(keepRecording = false)
            currentIndex = 0
            resetFeedbackPanels()
            updateModeButtonUi()
            renderCurrent()
        }
        btnWeakFilter = makeSmallChip("⚠️ 약점(0)") {
            weakOnly = !weakOnly
            btnWeakFilter.background = roundedBg(if (weakOnly) "#B91C1C" else "#CC262B34")
            stopAllAudio(keepRecording = false)
            currentIndex = 0
            resetFeedbackPanels()
            updateModeButtonUi()
            renderCurrent()
        }
        btnFontToggle = makeSmallChip(if (isLargeFont) "글자: 크게" else "글자: 보통") {
            isLargeFont = !isLargeFont
            btnFontToggle.text = if (isLargeFont) "글자: 크게" else "글자: 보통"
            savePrefs()
            renderCurrent()
        }
        btnHideEn = makeSmallChip(if (hideEnglish) "🙈 영어숨김" else "👁️ 영어표시") {
            hideEnglish = !hideEnglish
            revealTemp = false
            btnHideEn.text = if (hideEnglish) "🙈 영어숨김" else "👁️ 영어표시"
            btnHideEn.background = roundedBg(if (hideEnglish) "#4F46E5" else "#CC262B34")
            savePrefs()
            renderCurrent()
        }
        if (hideEnglish) btnHideEn.background = roundedBg("#4F46E5")
        val btnCsv = makeSmallChip("📂 CSV") { showCsvDialog() }

        listOf(btnModeToggle, btnSettings, btnBookmarkFilter, btnWeakFilter, btnFontToggle, btnHideEn, btnCsv)
            .forEachIndexed { idx, v ->
                if (idx > 0) topBar.addView(space(5))
                topBar.addView(v)
            }
        topScroll.addView(topBar)
        mainContainer.addView(topScroll)
        mainContainer.addView(spaceV(7))

        // 2. 부분 검색 입력창
        etSearch = EditText(this).apply {
            hint = "문장·카테고리 검색..."
            setHintTextColor(Color.parseColor("#8B95A5"))
            setTextColor(Color.WHITE)
            textSize = 13f
            isSingleLine = true
            setPadding(dp(12), dp(6), dp(12), dp(6))
            background = borderedBg(Color.parseColor("#CC181D26"), Color.parseColor("#334155"), 8)
            addTextChangedListener(object : TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
                override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {
                    searchQuery = s?.toString()?.trim().orEmpty()
                    currentIndex = 0
                    updateModeButtonUi()
                    renderCurrent()
                }
                override fun afterTextChanged(s: Editable?) {}
            })
        }
        mainContainer.addView(etSearch)
        mainContainer.addView(spaceV(7))

        // 3. 1단 환경 버튼 행
        envScroll = HorizontalScrollView(this).apply { isHorizontalScrollBarEnabled = false }
        envRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        envScroll.addView(envRow)
        mainContainer.addView(envScroll)
        mainContainer.addView(spaceV(5))

        // 4. 2단 세부 카테고리 버튼 행
        catScroll = HorizontalScrollView(this).apply { isHorizontalScrollBarEnabled = false }
        catRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        catScroll.addView(catRow)
        mainContainer.addView(catScroll)
        mainContainer.addView(spaceV(8))

        // 5. 상대방 말풍선 카드 (티키타카 모드에서 상대방 대사 & 원탭 다시듣기 표시)
        partnerBubbleLayout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(12), dp(9), dp(12), dp(9))
            background = borderedBg(Color.parseColor("#D918202C"), Color.parseColor("#334155"), 11)
            visibility = View.GONE
        }
        val partnerHeaderRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        tvPartnerHeader = TextView(this).apply {
            setTextColor(Color.parseColor("#93C5FD"))
            textSize = 11.5f
            setTypeface(null, Typeface.BOLD)
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }
        btnPartnerReplay = makeSmallChip("🔊 상대방 듣기") {
            replayPartnerBubble()
        }
        partnerHeaderRow.addView(tvPartnerHeader)
        partnerHeaderRow.addView(space(6))
        partnerHeaderRow.addView(btnPartnerReplay)
        partnerBubbleLayout.addView(partnerHeaderRow)
        partnerBubbleLayout.addView(spaceV(5))

        tvPartnerEn = TextView(this).apply {
            setTextColor(Color.parseColor("#F1F5F9"))
            textSize = 14.5f
            setTypeface(null, Typeface.BOLD)
            setLineSpacing(0f, 1.2f)
            highlightColor = Color.TRANSPARENT
        }
        partnerBubbleLayout.addView(tvPartnerEn)
        partnerBubbleLayout.addView(spaceV(3))

        tvPartnerKr = TextView(this).apply {
            setTextColor(Color.parseColor("#9CA3AF"))
            textSize = 12f
        }
        partnerBubbleLayout.addView(tvPartnerKr)
        mainContainer.addView(partnerBubbleLayout)
        mainContainer.addView(spaceV(7))

        // 6. 메인 문장 카드 (티키타카: 내 차례 대답 / 선택 집중: 내가 고른 문장 집중 연습)
        cardLayout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(14), dp(12), dp(14), dp(12))
            background = borderedBg(Color.parseColor("#E61C2027"), Color.parseColor("#2E3440"), 13)
        }

        val headerRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        tvSpeakerBadge = TextView(this).apply {
            setTextColor(Color.WHITE)
            textSize = 11.5f
            setTypeface(null, Typeface.BOLD)
            setPadding(dp(8), dp(3), dp(8), dp(3))
        }
        tvPathInfo = TextView(this).apply {
            setTextColor(Color.parseColor("#93C5FD"))
            textSize = 12f
            setPadding(dp(8), 0, dp(4), 0)
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }
        tvCounter = TextView(this).apply {
            setTextColor(Color.parseColor("#E2E8F0"))
            textSize = 11.5f
            setPadding(dp(7), dp(3), dp(7), dp(3))
            background = roundedBg("#66334155")
            setOnClickListener { showSentenceJumpDialog() }
        }
        btnCardBookmark = makeSmallChip("☆") {
            getActivePracticeTargetItem()?.let {
                it.bookmarked = !it.bookmarked
                if (selectedEnv == ENV_CUSTOM) saveCustomDataToLocal() else saveDefaultDataToLocal()
                renderCurrent()
            }
        }
        headerRow.addView(tvSpeakerBadge)
        headerRow.addView(tvPathInfo)
        headerRow.addView(tvCounter)
        headerRow.addView(space(5))
        headerRow.addView(btnCardBookmark)
        cardLayout.addView(headerRow)
        cardLayout.addView(spaceV(9))

        tvPromptKr = TextView(this).apply {
            setTextColor(Color.parseColor("#E5E7EB"))
            setLineSpacing(0f, 1.2f)
        }
        cardLayout.addView(tvPromptKr)
        cardLayout.addView(spaceV(9))

        tvTargetEn = TextView(this).apply {
            setTextColor(Color.WHITE)
            setTypeface(null, Typeface.BOLD)
            setLineSpacing(0f, 1.25f)
            highlightColor = Color.TRANSPARENT
        }
        cardLayout.addView(tvTargetEn)
        cardLayout.addView(spaceV(7))

        tvTip = TextView(this).apply {
            setTextColor(Color.parseColor("#FBBF24"))
            textSize = 12f
        }
        cardLayout.addView(tvTip)
        mainContainer.addView(cardLayout)
        mainContainer.addView(spaceV(8))

        // 7. 발화·채점 중심 액션 바 (티키타카에서는 말하기·채점이 핵심!)
        val recRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        btnStt = makeActionBtn("🎯 말하기·채점", "#7C3AED", 1.25f) { toggleSttCheck() }
        btnRecord = makeActionBtn("🎙️ 녹음·억양", "#DC2626", 1.05f) { toggleRecording() }
        val btnPlayMine = makeActionBtn("▶️ 내발음", "#059669", 0.85f) { playMyRecording() }
        val btnAB = makeActionBtn("🔄 A/B비교", "#0D9488", 0.95f) { startABCompare() }
        recRow.addView(btnStt)
        recRow.addView(space(4))
        recRow.addView(btnRecord)
        recRow.addView(space(4))
        recRow.addView(btnPlayMine)
        recRow.addView(space(4))
        recRow.addView(btnAB)
        mainContainer.addView(recRow)
        mainContainer.addView(spaceV(7))

        // 8. 원음 예시 / 속도 / 상대방 음성 / 쉐도잉 / 핸즈프리 바
        val ttsRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        btnSpeak = makeActionBtn("🔊 예시듣기", "#2563EB", 1.0f) {
            stopAllAudio(keepRecording = false)
            speakCurrent("SINGLE_ITEM")
        }
        btnSpeed = makeActionBtn("${speechRate}x", "#CC374151", 0.65f) {
            speechRate = when (speechRate) {
                1.0f -> 0.8f
                0.8f -> 1.2f
                else -> 1.0f
            }
            btnSpeed.text = "${speechRate}x"
            savePrefs()
        }
        btnVoice = makeActionBtn("상대:음성1(여)", "#CC374151", 1.2f) {
            toggleQuickPartnerVoice()
        }.apply {
            setOnLongClickListener {
                showCustomVoicePickerDialog()
                true
            }
        }
        btnShadow = makeActionBtn("🔁 쉐도잉", "#CC374151", 0.9f) {
            if (isShadowing) stopAutoLoops() else startShadowing()
        }
        btnHandsFree = makeActionBtn("🎧 핸즈프리", "#CC374151", 1.0f) {
            if (isHandsFree) stopAutoLoops() else startHandsFree()
        }
        ttsRow.addView(btnSpeak)
        ttsRow.addView(space(4))
        ttsRow.addView(btnSpeed)
        ttsRow.addView(space(4))
        ttsRow.addView(btnVoice)
        ttsRow.addView(space(4))
        ttsRow.addView(btnShadow)
        ttsRow.addView(space(4))
        ttsRow.addView(btnHandsFree)
        mainContainer.addView(ttsRow)
        mainContainer.addView(spaceV(8))

        // 9. STT 3단계 정밀 채점 결과 패널
        tvSttResult = TextView(this).apply {
            setTextColor(Color.parseColor("#CBD5E1"))
            textSize = 13f
            setPadding(dp(12), dp(9), dp(12), dp(9))
            background = roundedBg("#D9181B21")
            highlightColor = Color.TRANSPARENT
            text = defaultSttHintText()
        }
        mainContainer.addView(tvSttResult)
        mainContainer.addView(spaceV(8))

        // 10. 원어민 vs 내 억양(Pitch F0) 듀얼 파형 그래프 & 분석 요약
        pitchGraphView = PitchGraphView(this).apply {
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                dp(120)
            )
        }
        mainContainer.addView(pitchGraphView)
        mainContainer.addView(spaceV(5))

        tvPitchSummary = TextView(this).apply {
            setTextColor(Color.parseColor("#CBD5E1"))
            textSize = 12f
            setPadding(dp(10), dp(6), dp(10), dp(6))
            background = roundedBg("#D9181B21")
            text = "📈 🎙️ 녹음·억양 버튼을 눌러 말하면 원어민 피치 곡선과 어미 억양(↗/↘)·말하기 속도(WPM)를 비교합니다."
        }
        mainContainer.addView(tvPitchSummary)
        mainContainer.addView(spaceV(9))

        // 11. 이전 / 문장선택 / 랜덤 / 다음 내비게이션
        val navRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        val btnPrev = makeActionBtn("◀ 이전", "#CC262B34", 0.95f) { navigateTurn(-1) }
        val btnList = makeActionBtn("📋 문장선택", "#CC262B34", 1.05f) { showSentenceJumpDialog() }
        val btnRand = makeActionBtn("🔀 랜덤", "#CC262B34", 0.8f) {
            val list = getActiveList()
            if (list.size > 1) {
                stopAllAudio(keepRecording = false)
                dialogueFinishedFlag = false
                currentIndex = (list.indices - currentIndex).random()
                resetFeedbackPanels()
                renderCurrent()
                savePrefs()
                if (isTikiTakaActiveContext()) startCurrentTikiTakaTurnIfPartner()
            }
        }
        btnNext = makeActionBtn("다음 ▶", "#1D4ED8", 1.15f) { navigateTurn(1) }
        navRow.addView(btnPrev)
        navRow.addView(space(5))
        navRow.addView(btnList)
        navRow.addView(space(5))
        navRow.addView(btnRand)
        navRow.addView(space(5))
        navRow.addView(btnNext)
        mainContainer.addView(navRow)
        mainContainer.addView(spaceV(10))

        // 12. 하단 크레딧 및 버전 정보
        tvFooter = TextView(this).apply {
            text = "Speaking Trainer ${getShortVersionName()}  ·  Made by JB"
            setTextColor(Color.parseColor("#CBD5E1"))
            textSize = 11.5f
            setTypeface(null, Typeface.BOLD)
            gravity = Gravity.CENTER
            setPadding(dp(10), dp(6), dp(10), dp(6))
            background = roundedBg("#99181E29")
            setOnClickListener { showSettingsDialog() }
        }
        mainContainer.addView(tvFooter)

        setContentView(frameRoot)
    }

    private fun defaultSttHintText(): String {
        return if (isTikiTakaActiveContext()) {
            "💬 티키타카 모드: 🎯 말하기·채점으로 대답해 ${tikiTakaPassThreshold}% 이상 나오면 다음 상대방 대사로 자동 진행됩니다. (단어 터치 시 1.0x)"
        } else {
            "🎯 선택 집중 모드: 현재 문장만 반복 연습합니다. 초록(정확) · 노랑(주의) · 빨강(누락) | 단어 터치 시 1.0x"
        }
    }

    // --- 모드 전환 (💬 티키타카 기본 <-> 🎯 선택 집중) ---
    private fun togglePracticeMode() {
        stopAllAudio(keepRecording = false)
        dialogueFinishedFlag = false
        if (selectedEnv == ENV_CUSTOM) {
            Toast.makeText(this, "사용자 지정 탭은 단독 문장 집중 연습 모드입니다.", Toast.LENGTH_SHORT).show()
            return
        }
        isTikiTakaMode = !isTikiTakaMode
        savePrefs()
        updateModeButtonUi()
        resetFeedbackPanels()
        renderCurrent()
        if (isTikiTakaActiveContext()) {
            Toast.makeText(this, "💬 티키타카 대화 모드 ON (${tikiTakaPassThreshold}% 통과 시 자동 진행)", Toast.LENGTH_SHORT).show()
            startCurrentTikiTakaTurnIfPartner()
        } else {
            Toast.makeText(this, "🎯 선택 집중 모드 ON (현재 문장만 반복 연습)", Toast.LENGTH_SHORT).show()
        }
    }

    private fun updateModeButtonUi() {
        if (selectedEnv == ENV_CUSTOM) {
            btnModeToggle.text = "🎯 단독 집중"
            btnModeToggle.background = roundedBg("#0D9488")
        } else if (isTikiTakaActiveContext()) {
            btnModeToggle.text = "💬 티키타카"
            btnModeToggle.background = roundedBg("#7C3AED")
        } else {
            btnModeToggle.text = "🎯 선택 집중"
            btnModeToggle.background = roundedBg("#0D9488")
        }
    }

    // --- 티키타카 핵심 흐름 제어 ---
    private fun startCurrentTikiTakaTurnIfPartner() {
        if (!isTikiTakaActiveContext()) return
        val list = getActiveList()
        val item = list.getOrNull(currentIndex) ?: return
        if (item.speaker.equals("Partner", ignoreCase = true)) {
            if (!ttsReady) {
                pendingPartnerSpeak = true
                renderCurrent()
                return
            }
            isPartnerSpeaking = true
            renderCurrent()
            speakCurrent("TIKITAKA_PARTNER")
        }
    }

    private fun findPartnerForCurrentBubble(list: List<DialogueItem>, index: Int): DialogueItem? {
        val cur = list.getOrNull(index) ?: return null
        if (cur.speaker.equals("Partner", ignoreCase = true)) return cur
        val prev = list.getOrNull(index - 1)
        if (prev != null &&
            prev.env == cur.env &&
            prev.category == cur.category &&
            prev.speaker.equals("Partner", ignoreCase = true)
        ) {
            return prev
        }
        return null
    }

    private fun replayPartnerBubble() {
        val list = getActiveList()
        val partnerItem = findPartnerForCurrentBubble(list, currentIndex)
        if (partnerItem == null) {
            Toast.makeText(this, "이 문장은 내가 먼저 말을 거는 차례입니다!", Toast.LENGTH_SHORT).show()
            return
        }
        if (!ttsReady) {
            Toast.makeText(this, "음성 엔진 준비 중입니다. 잠시 후 다시 눌러주세요.", Toast.LENGTH_SHORT).show()
            return
        }
        stopAllAudio(keepRecording = false)
        applyVoiceSlot(partnerVoiceSlot, speechRate)
        val cur = list.getOrNull(currentIndex)
        if (isTikiTakaActiveContext() && !dialogueFinishedFlag && cur != null && cur.speaker.equals("Partner", true)) {
            isPartnerSpeaking = true
            renderCurrent()
            tts?.speak(partnerItem.en, TextToSpeech.QUEUE_FLUSH, null, "TIKITAKA_PARTNER")
        } else {
            tts?.speak(partnerItem.en, TextToSpeech.QUEUE_FLUSH, null, "PARTNER_REPLAY")
        }
    }

    private fun navigateTurn(delta: Int) {
        val list = getActiveList()
        if (list.isEmpty()) return
        val wasFinished = dialogueFinishedFlag
        stopAllAudio(keepRecording = false)
        dialogueFinishedFlag = false

        if (!isTikiTakaActiveContext()) {
            // 선택 집중 모드: 1문장씩 자유 이동
            currentIndex = (currentIndex + delta + list.size) % list.size
            resetFeedbackPanels()
            renderCurrent()
            savePrefs()
            return
        }

        // 티키타카 모드: 화면에 표시된 대화 쌍(상대방+나) 단위로 정확하게 앞/뒤 이동
        val n = list.size
        val cur = list[currentIndex]
        val nextIdx = if (delta > 0) {
            if (wasFinished) {
                (currentIndex + 1) % n
            } else {
                val nxt = list.getOrNull(currentIndex + 1)
                val showingPair = cur.speaker.equals("Partner", true) &&
                    nxt != null &&
                    nxt.env == cur.env &&
                    nxt.category == cur.category &&
                    !nxt.speaker.equals("Partner", true)
                if (showingPair) (currentIndex + 2) % n else (currentIndex + 1) % n
            }
        } else {
            val prev = list.getOrNull(currentIndex - 1)
            val onPairSecond = !cur.speaker.equals("Partner", true) &&
                prev != null &&
                prev.env == cur.env &&
                prev.category == cur.category &&
                prev.speaker.equals("Partner", true)
            var target = if (onPairSecond) (currentIndex - 2 + n) % n else (currentIndex - 1 + n) % n
            val targetItem = list[target]
            val beforeTarget = list.getOrNull(target - 1)
            if (!targetItem.speaker.equals("Partner", true) &&
                beforeTarget != null &&
                beforeTarget.env == targetItem.env &&
                beforeTarget.category == targetItem.category &&
                beforeTarget.speaker.equals("Partner", true)
            ) {
                target -= 1
            }
            target
        }

        currentIndex = nextIdx
        resetFeedbackPanels()
        renderCurrent()
        savePrefs()
        startCurrentTikiTakaTurnIfPartner()
    }

    // --- ⚙️ 통합 설정 다이얼로그 ---
    private fun showSettingsDialog() {
        if (activeSettingsDialog?.isShowing == true) return
        stopAllAudio(keepRecording = false)

        val scroll = ScrollView(this)
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(18), dp(12), dp(18), dp(10))
        }
        scroll.addView(root)

        fun sectionTitle(txt: String) = TextView(this).apply {
            text = txt
            setTextColor(Color.parseColor("#93C5FD"))
            textSize = 13f
            setTypeface(null, Typeface.BOLD)
            setPadding(0, dp(9), 0, dp(4))
        }

        // 1. 상대방 음성 선택 (음성 1·2 기본 + 음성 3·4 내장 오프라인 음성 지정)
        root.addView(sectionTitle("🗣️ 상대방 음성 선택 (티키타카 대화)"))
        val rgPartner = RadioGroup(this).apply { orientation = RadioGroup.VERTICAL }
        val rbPartner1 = RadioButton(this).apply {
            id = View.generateViewId()
            text = "음성 1 (여성 · 기본)"
            setTextColor(Color.WHITE)
            textSize = 13f
            setPadding(dp(4), dp(3), 0, dp(3))
        }
        val rbPartner2 = RadioButton(this).apply {
            id = View.generateViewId()
            text = "음성 2 (남성 · 기본)"
            setTextColor(Color.WHITE)
            textSize = 13f
            setPadding(dp(4), dp(3), 0, dp(3))
        }
        val rbPartner3 = RadioButton(this).apply {
            id = View.generateViewId()
            setTextColor(Color.WHITE)
            textSize = 13f
            setPadding(dp(4), dp(3), 0, dp(3))
        }
        val rbPartner4 = RadioButton(this).apply {
            id = View.generateViewId()
            setTextColor(Color.WHITE)
            textSize = 13f
            setPadding(dp(4), dp(3), 0, dp(3))
        }
        rgPartner.addView(rbPartner1)
        rgPartner.addView(rbPartner2)
        rgPartner.addView(rbPartner3)
        rgPartner.addView(rbPartner4)
        root.addView(rgPartner)

        val previewRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, dp(5), 0, dp(5))
        }
        val btnPreviewF = makeActionBtn("🔊 음성1(여)", "#2563EB", 1f) {
            speakPreview(VOICE_FEMALE, "Hello, how can I help you today?")
        }
        val btnPreviewM = makeActionBtn("🔊 음성2(남)", "#059669", 1f) {
            speakPreview(VOICE_MALE, "Hello, how can I help you today?")
        }
        val btnManageCustomVoices = makeActionBtn("🎙️ 음성 3·4 선택", "#7C3AED", 1.3f) {
            showCustomVoicePickerDialog()
        }
        previewRow.addView(btnPreviewF)
        previewRow.addView(space(5))
        previewRow.addView(btnPreviewM)
        previewRow.addView(space(5))
        previewRow.addView(btnManageCustomVoices)
        root.addView(previewRow)

        val tvVoiceEngineNote = TextView(this).apply {
            setTextColor(Color.parseColor("#9CA3AF"))
            textSize = 11f
            setPadding(0, dp(2), 0, dp(4))
        }
        root.addView(tvVoiceEngineNote)

        var suppressPartnerRadio = false
        val refreshSettingsVoiceUi = {
            suppressPartnerRadio = true
            val v3Ok = isCustomSlotInstalled(VOICE_CUSTOM_3)
            val v4Ok = isCustomSlotInstalled(VOICE_CUSTOM_4)

            rbPartner3.text = when {
                voice3Id.isBlank() -> "음성 3 (미지정 · 아래 버튼에서 선택)"
                v3Ok -> "음성 3 (${voice3Label.ifBlank { "사용자 지정" }})"
                else -> "음성 3 (${voice3Label.ifBlank { "미설치" }} · 찾을 수 없어 음성 1 폴백)"
            }
            rbPartner3.isEnabled = v3Ok
            rbPartner3.alpha = if (v3Ok) 1.0f else 0.55f

            rbPartner4.text = when {
                voice4Id.isBlank() -> "음성 4 (미지정 · 아래 버튼에서 선택)"
                v4Ok -> "음성 4 (${voice4Label.ifBlank { "사용자 지정" }})"
                else -> "음성 4 (${voice4Label.ifBlank { "미설치" }} · 찾을 수 없어 음성 1 폴백)"
            }
            rbPartner4.isEnabled = v4Ok
            rbPartner4.alpha = if (v4Ok) 1.0f else 0.55f

            val checkId = when (effectivePartnerVoiceSlot()) {
                VOICE_MALE -> rbPartner2.id
                VOICE_CUSTOM_3 -> rbPartner3.id
                VOICE_CUSTOM_4 -> rbPartner4.id
                else -> rbPartner1.id
            }
            rgPartner.check(checkId)
            tvVoiceEngineNote.text = "✓ 설치된 오프라인 영어 음성 ${offlineEnglishVoices.size}개 감지됨" +
                if (!hasDistinctGenderVoices) " (단일 음성 기기: 피치로 성별 구분)" else ""
            suppressPartnerRadio = false
        }
        refreshSettingsVoiceUi()
        activeSettingsVoiceRefresh = refreshSettingsVoiceUi

        rgPartner.setOnCheckedChangeListener { _, checkedId ->
            if (suppressPartnerRadio) return@setOnCheckedChangeListener
            partnerVoiceSlot = when (checkedId) {
                rbPartner2.id -> VOICE_MALE
                rbPartner3.id -> if (isCustomSlotInstalled(VOICE_CUSTOM_3)) VOICE_CUSTOM_3 else VOICE_FEMALE
                rbPartner4.id -> if (isCustomSlotInstalled(VOICE_CUSTOM_4)) VOICE_CUSTOM_4 else VOICE_FEMALE
                else -> VOICE_FEMALE
            }
            updateVoiceButtonLabel()
            renderCurrent()
            savePrefs()
        }

        // 2. 티키타카 대화 진행 설정
        root.addView(sectionTitle("💬 티키타카 진행 설정"))
        val tvPassLbl = TextView(this).apply {
            text = "자동 다음 턴 통과 기준 (발음 채점 정확도)"
            setTextColor(Color.parseColor("#CBD5E1"))
            textSize = 12f
        }
        root.addView(tvPassLbl)

        val rgPass = RadioGroup(this).apply { orientation = RadioGroup.HORIZONTAL }
        val rbPass60 = RadioButton(this).apply {
            id = View.generateViewId(); text = "60%"; setTextColor(Color.WHITE); textSize = 12.5f; setPadding(dp(2), 0, dp(10), 0)
        }
        val rbPass70 = RadioButton(this).apply {
            id = View.generateViewId(); text = "70% (추천)"; setTextColor(Color.WHITE); textSize = 12.5f; setPadding(dp(2), 0, dp(10), 0)
        }
        val rbPass80 = RadioButton(this).apply {
            id = View.generateViewId(); text = "80%"; setTextColor(Color.WHITE); textSize = 12.5f
        }
        rgPass.addView(rbPass60); rgPass.addView(rbPass70); rgPass.addView(rbPass80)
        rgPass.check(
            when (tikiTakaPassThreshold) {
                60 -> rbPass60.id
                80 -> rbPass80.id
                else -> rbPass70.id
            }
        )
        rgPass.setOnCheckedChangeListener { _, checkedId ->
            tikiTakaPassThreshold = when (checkedId) {
                rbPass60.id -> 60
                rbPass80.id -> 80
                else -> 70
            }
            if (!sttHasResult) tvSttResult.text = defaultSttHintText()
            savePrefs()
        }
        root.addView(rgPass)

        val cbAutoMic = CheckBox(this).apply {
            text = "상대방 말 끝난 뒤 자동으로 마이크(채점) 켜기"
            isChecked = autoMicAfterPartner
            setTextColor(Color.parseColor("#E2E8F0"))
            textSize = 12f
            setOnCheckedChangeListener { _, checked ->
                autoMicAfterPartner = checked
                savePrefs()
            }
        }
        root.addView(cbAutoMic)

        // 3. 기본 배경화면 3종 선택 (전용 배경 없는 카테고리용)
        root.addView(sectionTitle("🎨 기본 배경화면 선택 (전용 배경 없는 카테고리)"))
        val rgBg = RadioGroup(this).apply { orientation = RadioGroup.VERTICAL }
        val bgRadioIds = mutableListOf<Int>()
        ThemeRegistry.defaultBackgroundPresets.forEach { preset ->
            val rb = RadioButton(this).apply {
                id = View.generateViewId()
                text = "${preset.theme.icon} ${preset.title}\n    ${preset.description}"
                setTextColor(Color.WHITE)
                textSize = 12.5f
                setPadding(dp(4), dp(4), 0, dp(4))
            }
            bgRadioIds.add(rb.id)
            rgBg.addView(rb)
        }
        rgBg.check(bgRadioIds[defaultBgIndex.coerceIn(0, bgRadioIds.lastIndex)])
        rgBg.setOnCheckedChangeListener { _, checkedId ->
            val idx = bgRadioIds.indexOf(checkedId)
            if (idx >= 0) {
                defaultBgIndex = idx
                savePrefs()
                rebuildEnvChips()
                rebuildCategoryChips()
                renderCurrent()
            }
        }
        root.addView(rgBg)

        val cbForceBg = CheckBox(this).apply {
            text = "모든 카테고리에 선택한 기본 배경 고정 적용"
            isChecked = forceDefaultBg
            setTextColor(Color.parseColor("#E2E8F0"))
            textSize = 12f
            setOnCheckedChangeListener { _, checked ->
                forceDefaultBg = checked
                savePrefs()
                rebuildEnvChips()
                rebuildCategoryChips()
                renderCurrent()
            }
        }
        root.addView(cbForceBg)

        // 4. 앱 정보 (Made by JB + 버전 정보)
        root.addView(sectionTitle("ℹ️ 앱 정보"))
        val infoBox = TextView(this).apply {
            text = "Speaking Trainer\n" +
                "버전: ${getAppVersionDisplay()}\n" +
                "제작: Made by JB\n" +
                "수록 데이터: 기본 ${defaultItems.size}문장 (9개 환경 · 45개 카테고리) / 사용자 지정 ${customItems.size}문장"
            setTextColor(Color.parseColor("#E2E8F0"))
            textSize = 12f
            setLineSpacing(0f, 1.25f)
            setPadding(dp(12), dp(10), dp(12), dp(10))
            background = borderedBg(Color.parseColor("#181E29"), Color.parseColor("#334155"), 8)
        }
        root.addView(infoBox)

        activeSettingsDialog = AlertDialog.Builder(this)
            .setTitle("⚙️ 설정 및 앱 정보")
            .setView(scroll)
            .setPositiveButton("닫기", null)
            .setOnDismissListener {
                activeSettingsVoiceRefresh = null
                activeSettingsDialog = null
            }
            .show()
    }

    // --- 🎙️ 내장 오프라인 영어 TTS 음성 스캔 · 미리듣기 · 음성 3/4 지정 · 외부 다운로드/엔진 설정 모달 ---
    private fun showCustomVoicePickerDialog() {
        if (activeVoicePickerDialog?.isShowing == true) return
        stopAllAudio(keepRecording = false)

        val outer = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(14), dp(10), dp(14), dp(8))
        }

        // 상단: 현재 음성 3 / 음성 4 지정 현황 + 비우기 버튼
        val statusBox = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(10), dp(8), dp(10), dp(8))
            background = borderedBg(Color.parseColor("#181E29"), Color.parseColor("#334155"), 9)
        }
        outer.addView(statusBox)
        outer.addView(spaceV(8))

        val tvListHeader = TextView(this).apply {
            setTextColor(Color.parseColor("#93C5FD"))
            textSize = 12f
            setTypeface(null, Typeface.BOLD)
            setPadding(dp(2), 0, dp(2), dp(4))
        }
        outer.addView(tvListHeader)

        // 중앙: 오프라인 영어 음성 스크롤 목록 (가로/소형 화면에서도 버튼이 잘리지 않도록 반응형 높이 적용)
        val responsiveListHeight = (resources.displayMetrics.heightPixels * 0.36f)
            .toInt()
            .coerceIn(dp(140), dp(280))
        val listScroll = ScrollView(this).apply {
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                responsiveListHeight
            )
        }
        val listContainer = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
        }
        listScroll.addView(listContainer)
        outer.addView(listScroll)
        outer.addView(spaceV(8))

        // 하단: 선택형 다운로드 바로가기 & TTS 엔진 설정 (외부에서 돌아오면 onResume에서 자동 재초기화)
        val extRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        val btnInstallMore = makeActionBtn("📥 기기에서 음성 더 받기", "#1D4ED8", 1.15f) {
            openDeviceTtsInstallData()
        }
        val btnEngineSettings = makeActionBtn("⚙️ TTS 엔진 설정", "#374151", 0.95f) {
            openDeviceTtsSettings()
        }
        extRow.addView(btnInstallMore)
        extRow.addView(space(6))
        extRow.addView(btnEngineSettings)
        outer.addView(extRow)

        val tvAutoRefreshHint = TextView(this).apply {
            text = "💡 음성을 추가 설치하거나 엔진을 바꾸고 돌아오면 목록이 자동으로 새로고침됩니다."
            setTextColor(Color.parseColor("#9CA3AF"))
            textSize = 11f
            setPadding(dp(2), dp(6), dp(2), 0)
        }
        outer.addView(tvAutoRefreshHint)

        fun buildSlotStatusRow(slotNum: Int, savedId: String, savedLabel: String, onClear: () -> Unit): LinearLayout {
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(0, dp(2), 0, dp(2))
            }
            val installed = isCustomSlotInstalled(slotNum)
            val statusText = when {
                savedId.isBlank() -> "음성 $slotNum: 미지정"
                installed -> "음성 $slotNum: ${savedLabel.ifBlank { "사용자 지정" }}"
                else -> "음성 $slotNum: ${savedLabel.ifBlank { "미설치" }} (엔진에 없음 → 음성 1 폴백)"
            }
            val tv = TextView(this).apply {
                text = statusText
                setTextColor(
                    when {
                        savedId.isBlank() -> Color.parseColor("#9CA3AF")
                        installed -> Color.parseColor("#86EFAC")
                        else -> Color.parseColor("#FBBF24")
                    }
                )
                textSize = 12f
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            }
            row.addView(tv)
            if (savedId.isNotBlank()) {
                row.addView(space(6))
                val btnClr = makeSmallChip("비우기") { onClear() }.apply {
                    background = roundedBg("#7F1D1D")
                }
                row.addView(btnClr)
            }
            return row
        }

        lateinit var refreshPickerUi: () -> Unit
        refreshPickerUi = {
            statusBox.removeAllViews()
            statusBox.addView(
                buildSlotStatusRow(VOICE_CUSTOM_3, voice3Id, voice3Label) {
                    clearCustomVoiceSlot(VOICE_CUSTOM_3)
                    refreshPickerUi()
                }
            )
            statusBox.addView(
                buildSlotStatusRow(VOICE_CUSTOM_4, voice4Id, voice4Label) {
                    clearCustomVoiceSlot(VOICE_CUSTOM_4)
                    refreshPickerUi()
                }
            )

            tvListHeader.text = "📱 기기 내장 오프라인 영어 음성 (${offlineEnglishVoices.size}개 · 네트워크/미설치 제외)"
            listContainer.removeAllViews()

            if (offlineEnglishVoices.isEmpty()) {
                val emptyTv = TextView(this).apply {
                    text = "기기에 설치된 오프라인 영어 TTS 음성이 없습니다.\n아래 [📥 기기에서 음성 더 받기] 또는 [⚙️ TTS 엔진 설정]에서 영어 오프라인 음성을 설치해 주세요."
                    setTextColor(Color.parseColor("#CBD5E1"))
                    textSize = 12.5f
                    setLineSpacing(0f, 1.3f)
                    setPadding(dp(8), dp(16), dp(8), dp(16))
                }
                listContainer.addView(emptyTv)
            } else {
                offlineEnglishVoices.forEachIndexed { idx, opt ->
                    if (idx > 0) listContainer.addView(spaceV(5))
                    val isSlot3 = (voice3Id == opt.id)
                    val isSlot4 = (voice4Id == opt.id)

                    val row = LinearLayout(this).apply {
                        orientation = LinearLayout.HORIZONTAL
                        gravity = Gravity.CENTER_VERTICAL
                        setPadding(dp(9), dp(7), dp(9), dp(7))
                        val bgColor = if (isSlot3 || isSlot4) Color.parseColor("#23314A") else Color.parseColor("#181C24")
                        val stroke = if (isSlot3 || isSlot4) Color.parseColor("#60A5FA") else Color.parseColor("#2A303C")
                        background = borderedBg(bgColor, stroke, 8)
                    }

                    val tagText = buildString {
                        append(opt.label)
                        if (isSlot3) append(" [음성3]")
                        if (isSlot4) append(" [음성4]")
                    }
                    val tvName = TextView(this).apply {
                        text = tagText
                        setTextColor(Color.WHITE)
                        textSize = 12.5f
                        setTypeface(null, if (isSlot3 || isSlot4) Typeface.BOLD else Typeface.NORMAL)
                        layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
                    }

                    val btnPlay = makeSmallChip("🔊") {
                        previewOfflineVoice(opt)
                    }.apply {
                        background = roundedBg("#2563EB")
                    }

                    val btnSet3 = makeSmallChip(if (isSlot3) "3해제" else "음성3") {
                        if (isSlot3) {
                            clearCustomVoiceSlot(VOICE_CUSTOM_3)
                        } else {
                            assignCustomVoiceSlot(VOICE_CUSTOM_3, opt)
                        }
                        refreshPickerUi()
                    }.apply {
                        background = roundedBg(if (isSlot3) "#B45309" else "#334155")
                    }

                    val btnSet4 = makeSmallChip(if (isSlot4) "4해제" else "음성4") {
                        if (isSlot4) {
                            clearCustomVoiceSlot(VOICE_CUSTOM_4)
                        } else {
                            assignCustomVoiceSlot(VOICE_CUSTOM_4, opt)
                        }
                        refreshPickerUi()
                    }.apply {
                        background = roundedBg(if (isSlot4) "#047857" else "#334155")
                    }

                    row.addView(tvName)
                    row.addView(space(5))
                    row.addView(btnPlay)
                    row.addView(space(4))
                    row.addView(btnSet3)
                    row.addView(space(4))
                    row.addView(btnSet4)
                    listContainer.addView(row)
                }
            }
        }

        refreshPickerUi()
        activeVoicePickerRefresh = refreshPickerUi

        activeVoicePickerDialog = AlertDialog.Builder(this)
            .setTitle("🎙️ 내장 오프라인 영어 음성 (음성 3 · 4)")
            .setView(outer)
            .setPositiveButton("완료", null)
            .setOnDismissListener {
                activeVoicePickerRefresh = null
                activeVoicePickerDialog = null
            }
            .show()
    }

    private fun assignCustomVoiceSlot(slot: Int, option: OfflineVoiceOption) {
        val cleanLabel = sanitizeTextField(option.label, 40)
        var movedFrom: Int? = null
        when (slot) {
            VOICE_CUSTOM_3 -> {
                if (voice4Id == option.id) {
                    voice4Id = ""
                    voice4Label = ""
                    movedFrom = VOICE_CUSTOM_4
                }
                voice3Id = option.id
                voice3Label = cleanLabel
            }
            VOICE_CUSTOM_4 -> {
                if (voice3Id == option.id) {
                    voice3Id = ""
                    voice3Label = ""
                    movedFrom = VOICE_CUSTOM_3
                }
                voice4Id = option.id
                voice4Label = cleanLabel
            }
        }
        partnerVoiceSlot = slot
        savePrefs()
        updateVoiceButtonLabel()
        renderCurrent()
        activeSettingsVoiceRefresh?.invoke()
        val msg = if (movedFrom != null) {
            "음성 ${movedFrom}에서 음성 ${slot}로 이동됨: $cleanLabel"
        } else {
            "음성 $slot 지정됨: $cleanLabel"
        }
        Toast.makeText(this, msg, Toast.LENGTH_SHORT).show()
    }

    private fun clearCustomVoiceSlot(slot: Int) {
        when (slot) {
            VOICE_CUSTOM_3 -> {
                voice3Id = ""
                voice3Label = ""
            }
            VOICE_CUSTOM_4 -> {
                voice4Id = ""
                voice4Label = ""
            }
        }
        if (partnerVoiceSlot == slot) {
            partnerVoiceSlot = VOICE_FEMALE
        }
        savePrefs()
        updateVoiceButtonLabel()
        renderCurrent()
        activeSettingsVoiceRefresh?.invoke()
        Toast.makeText(this, "음성 $slot 슬롯을 비웠습니다.", Toast.LENGTH_SHORT).show()
    }

    private fun previewOfflineVoice(option: OfflineVoiceOption) {
        if (!ttsReady) {
            Toast.makeText(this, "음성 엔진 준비 중입니다. 잠시 후 다시 눌러주세요.", Toast.LENGTH_SHORT).show()
            return
        }
        stopAllAudio(keepRecording = false)
        try {
            tts?.voice = option.voice
        } catch (_: Exception) {
            tts?.language = Locale.US
        }
        tts?.setPitch(1.0f)
        tts?.setSpeechRate(speechRate)
        tts?.speak("Hello, nice to meet you. How can I help you today?", TextToSpeech.QUEUE_FLUSH, null, "VOICE_PREVIEW")
    }

    private fun openDeviceTtsInstallData() {
        stopAllAudio(keepRecording = false)
        needsTtsReloadOnResume = true
        try {
            startActivity(Intent(TextToSpeech.Engine.ACTION_INSTALL_TTS_DATA))
        } catch (_: Exception) {
            openDeviceTtsSettings()
        }
    }

    private fun openDeviceTtsSettings() {
        stopAllAudio(keepRecording = false)
        needsTtsReloadOnResume = true
        try {
            startActivity(Intent("com.android.settings.TTS_SETTINGS"))
        } catch (_: Exception) {
            try {
                startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
            } catch (_: Exception) {
                try {
                    startActivity(Intent(Settings.ACTION_SETTINGS))
                } catch (_: Exception) {
                    needsTtsReloadOnResume = false
                    Toast.makeText(this, "기기의 TTS 설정 화면을 열 수 없습니다.", Toast.LENGTH_SHORT).show()
                }
            }
        }
    }

    private fun initTtsEngine(notifyUser: Boolean) {
        val gen = ++ttsGeneration
        ttsReady = false
        notifyTtsReloadResult = notifyUser
        try {
            tts?.stop()
        } catch (_: Exception) {}
        try {
            tts?.shutdown()
        } catch (_: Exception) {}
        tts = TextToSpeech(this) { status ->
            handler.post {
                if (isDestroyed || isFinishing || gen != ttsGeneration) return@post
                handleTtsInitialized(status, gen)
            }
        }
    }

    private fun reinitializeTts(notifyUser: Boolean) {
        stopAllAudio(keepRecording = false)
        initTtsEngine(notifyUser = notifyUser)
    }

    private fun toggleQuickPartnerVoice() {
        stopAllAudio(keepRecording = false)
        val slots = mutableListOf(VOICE_FEMALE, VOICE_MALE)
        if (isCustomSlotInstalled(VOICE_CUSTOM_3)) slots.add(VOICE_CUSTOM_3)
        if (isCustomSlotInstalled(VOICE_CUSTOM_4)) slots.add(VOICE_CUSTOM_4)

        val curEffective = effectivePartnerVoiceSlot()
        val curPos = slots.indexOf(curEffective).coerceAtLeast(0)
        partnerVoiceSlot = slots[(curPos + 1) % slots.size]
        updateVoiceButtonLabel()
        renderCurrent()
        savePrefs()
        Toast.makeText(this, "상대방 음성: ${voiceLabelFull(partnerVoiceSlot)}", Toast.LENGTH_SHORT).show()
    }

    private fun updateVoiceButtonLabel() {
        btnVoice.text = "상대:${voiceLabelShort(effectivePartnerVoiceSlot())}"
    }

    // --- 테마 적용 ---
    private fun applyActiveTheme(currentItem: DialogueItem?) {
        val theme = ThemeRegistry.resolve(selectedEnv, selectedCategory, currentItem, defaultBgIndex, forceDefaultBg)
        backdropView.setTheme(theme)

        try {
            @Suppress("DEPRECATION")
            window.statusBarColor = theme.bgTop
            @Suppress("DEPRECATION")
            window.navigationBarColor = theme.bgBottom
        } catch (_: Exception) {}

        tvStatsBar.background = borderedBg(theme.panelBg, theme.cardBorder, 9)
        tvStatsBar.setTextColor(theme.accentText)
        etSearch.background = borderedBg(theme.panelBg, theme.cardBorder, 8)
        partnerBubbleLayout.background = borderedBg(theme.panelBg, theme.cardBorder, 11)
        tvPartnerHeader.setTextColor(theme.accentText)
        cardLayout.background = borderedBg(theme.cardBg, theme.cardBorder, 13)
        tvPathInfo.setTextColor(theme.accentText)
        tvSttResult.background = borderedBg(theme.panelBg, theme.cardBorder, 9)
        tvPitchSummary.background = borderedBg(theme.panelBg, theme.cardBorder, 9)
        tvFooter.background = borderedBg(theme.panelBg, theme.cardBorder, 8)
        tvFooter.setTextColor(theme.accentText)
        pitchGraphView.applyThemeColors(theme.panelBg, theme.cardBorder)

        btnSpeak.background = roundedBgInt(theme.accent)
        btnNext.background = roundedBgInt(theme.accentDark)
    }

    // --- 단어 선택 시 1.0배속 발음 재생 ---
    private fun speakSingleWordAt1x(rawToken: String, usePartnerVoice: Boolean = false) {
        val cleanWord = rawToken.trim().trim { ch ->
            !ch.isLetterOrDigit() && ch != '\'' && ch != '-'
        }
        if (cleanWord.isBlank()) return
        if (!ttsReady) {
            Toast.makeText(this, "음성 엔진 준비 중입니다. 잠시 후 다시 눌러주세요.", Toast.LENGTH_SHORT).show()
            return
        }
        stopAllAudio(keepRecording = false)
        val slot = if (usePartnerVoice) partnerVoiceSlot else effectiveExampleVoiceSlot()
        applyVoiceSlot(slot, rate = 1.0f)
        tts?.speak(cleanWord, TextToSpeech.QUEUE_FLUSH, null, "SINGLE_WORD_1X")
        Toast.makeText(this, "🔊 \"$cleanWord\" (1.0x)", Toast.LENGTH_SHORT).show()
    }

    private fun buildClickableSentence(
        sentence: String,
        textColor: Int = Color.WHITE,
        usePartnerVoice: Boolean = false
    ): SpannableStringBuilder {
        val sb = SpannableStringBuilder(sentence)
        val regex = Regex("[A-Za-z0-9'’-]+")
        for (match in regex.findAll(sentence)) {
            val word = match.value.replace('’', '\'')
            val start = match.range.first
            val end = match.range.last + 1
            val span = object : ClickableSpan() {
                override fun onClick(widget: View) {
                    speakSingleWordAt1x(word, usePartnerVoice = usePartnerVoice)
                }

                override fun updateDrawState(ds: TextPaint) {
                    ds.color = textColor
                    ds.isUnderlineText = false
                }
            }
            sb.setSpan(span, start, end, Spannable.SPAN_EXCLUSIVE_EXCLUSIVE)
        }
        return sb
    }

    // --- 2단 동적 카테고리 버튼 (스크롤 위치 보존) ---
    private fun rebuildEnvChips() {
        val savedScrollX = envScroll.scrollX
        envRow.removeAllViews()
        val envs = listOf(ENV_ALL, ENV_CUSTOM) + defaultItems.map { it.env }.distinct()
        envs.forEachIndexed { idx, env ->
            if (idx > 0) envRow.addView(space(5))
            val active = (env == selectedEnv)
            val isCustomBtn = (env == ENV_CUSTOM)
            val envTheme = ThemeRegistry.resolve(env, "전체", null, defaultBgIndex, forceDefaultBg)
            val icon = ThemeRegistry.envIcon(env)
            val label = when {
                isCustomBtn && customItems.isNotEmpty() -> "$ENV_CUSTOM(${customItems.size})"
                isCustomBtn -> ENV_CUSTOM
                else -> "$icon $env"
            }
            val btn = makeThemedCategoryChip(
                label = label,
                active = active,
                activeColor = envTheme.accent,
                inactiveColor = envTheme.chipInactiveBg,
                borderColor = envTheme.cardBorder
            ) {
                selectedEnv = env
                selectedCategory = "전체"
                currentIndex = 0
                dialogueFinishedFlag = false
                stopAllAudio(keepRecording = false)
                resetFeedbackPanels()
                rebuildEnvChips()
                rebuildCategoryChips()
                updateModeButtonUi()
                updateVoiceButtonLabel()
                catScroll.post { catScroll.scrollTo(0, 0) }
                renderCurrent()
                savePrefs()
                if (isCustomBtn && customItems.isEmpty()) {
                    showCustomUploadPrompt()
                }
            }
            envRow.addView(btn)
        }
        envScroll.post { envScroll.scrollTo(savedScrollX, 0) }
    }

    private fun rebuildCategoryChips() {
        val savedScrollX = catScroll.scrollX
        catRow.removeAllViews()
        if (selectedEnv == ENV_CUSTOM) {
            val btnAdd = makeThemedCategoryChip(
                label = "＋ CSV 업로드",
                active = true,
                activeColor = Color.parseColor("#0D9488"),
                inactiveColor = Color.parseColor("#0D9488"),
                borderColor = Color.parseColor("#2DD4BF")
            ) {
                showCustomUploadPrompt()
            }
            catRow.addView(btnAdd)

            val customCats = customItems.map { it.category }.distinct()
            if (customCats.isNotEmpty()) {
                val allCats = listOf("전체") + customCats
                allCats.forEach { cat ->
                    catRow.addView(space(5))
                    val active = (cat == selectedCategory)
                    val catTheme = ThemeRegistry.resolve(ENV_CUSTOM, cat, null, defaultBgIndex, forceDefaultBg)
                    val icon = ThemeRegistry.categoryIcon(cat)
                    val btn = makeThemedCategoryChip(
                        label = "$icon $cat",
                        active = active,
                        activeColor = catTheme.accent,
                        inactiveColor = catTheme.chipInactiveBg,
                        borderColor = catTheme.cardBorder
                    ) {
                        selectedCategory = cat
                        currentIndex = 0
                        stopAllAudio(keepRecording = false)
                        resetFeedbackPanels()
                        rebuildCategoryChips()
                        renderCurrent()
                        savePrefs()
                    }
                    catRow.addView(btn)
                }
                if (selectedCategory != "전체") {
                    catRow.addView(space(5))
                    val btnDel = makeThemedCategoryChip(
                        label = "🗑️ 세트 삭제",
                        active = false,
                        activeColor = Color.parseColor("#991B1B"),
                        inactiveColor = Color.parseColor("#CC3B1D1D"),
                        borderColor = Color.parseColor("#7F1D1D")
                    ) {
                        confirmDeleteCustomCategory(selectedCategory)
                    }
                    catRow.addView(btnDel)
                }
            }
            catScroll.post { catScroll.scrollTo(savedScrollX, 0) }
            return
        }

        val activeEnvTheme = ThemeRegistry.resolve(selectedEnv, "전체", null, defaultBgIndex, forceDefaultBg)
        val filteredByEnv = if (selectedEnv == ENV_ALL) defaultItems else defaultItems.filter { it.env == selectedEnv }
        val cats = listOf("전체") + filteredByEnv.map { it.category }.distinct()
        cats.forEachIndexed { idx, cat ->
            if (idx > 0) catRow.addView(space(5))
            val active = (cat == selectedCategory)
            val icon = ThemeRegistry.categoryIcon(cat)
            val btn = makeThemedCategoryChip(
                label = "$icon $cat",
                active = active,
                activeColor = activeEnvTheme.subAccent,
                inactiveColor = activeEnvTheme.chipInactiveBg,
                borderColor = activeEnvTheme.cardBorder
            ) {
                selectedCategory = cat
                currentIndex = 0
                dialogueFinishedFlag = false
                stopAllAudio(keepRecording = false)
                resetFeedbackPanels()
                rebuildCategoryChips()
                renderCurrent()
                savePrefs()
                // 세부 카테고리를 선택하면 티키타카 모드에서 바로 대화를 시작!
                if (isTikiTakaActiveContext() && cat != "전체") {
                    startCurrentTikiTakaTurnIfPartner()
                }
            }
            catRow.addView(btn)
        }
        catScroll.post { catScroll.scrollTo(savedScrollX, 0) }
    }

    // --- 📋 문장 선택 다이얼로그 (이 문장만 집중 연습 vs 여기서부터 티키타카 선택 가능!) ---
    private fun showSentenceJumpDialog() {
        val list = getActiveList()
        if (list.isEmpty()) {
            Toast.makeText(this, "선택할 문장이 없습니다.", Toast.LENGTH_SHORT).show()
            return
        }
        val labels = list.mapIndexed { idx, it ->
            val mark = if (idx == currentIndex) "▶ " else ""
            val spk = if (selectedEnv == ENV_CUSTOM) "" else if (it.speaker.equals("Partner", true)) "[상대] " else "[나] "
            val bm = if (it.bookmarked) "★ " else ""
            val wk = if (itemKey(it) in weakSet) "⚠️ " else ""
            "$mark${idx + 1}. $bm$wk$spk${it.kr}\n    ${it.en}"
        }.toTypedArray()

        AlertDialog.Builder(this)
            .setTitle("📋 문장 선택 (${list.size}개)")
            .setItems(labels) { _, which ->
                val picked = list[which]
                if (selectedEnv == ENV_CUSTOM || bookmarkOnly || weakOnly || searchQuery.isNotBlank()) {
                    // 사용자 지정/필터 상태는 바로 해당 문장으로 이동
                    jumpToSentence(which, focusOnly = true)
                } else {
                    // 기본 환경에서는 '이 문장만 집중 연습' vs '여기서부터 티키타카' 즉시 선택
                    val choices = arrayOf(
                        "🎯 이 문장만 집중 연습하기 (자동 넘김 OFF)",
                        "💬 여기서부터 티키타카 대화하기"
                    )
                    AlertDialog.Builder(this)
                        .setTitle("${which + 1}번 문장 연습 방식")
                        .setMessage("${picked.kr}\n\"${picked.en}\"")
                        .setItems(choices) { _, modeIdx ->
                            jumpToSentence(which, focusOnly = (modeIdx == 0))
                        }
                        .setNegativeButton("취소", null)
                        .show()
                }
            }
            .setNegativeButton("닫기", null)
            .show()
    }

    private fun jumpToSentence(targetIdx: Int, focusOnly: Boolean) {
        stopAllAudio(keepRecording = false)
        dialogueFinishedFlag = false
        currentIndex = targetIdx
        if (selectedEnv != ENV_CUSTOM) {
            isTikiTakaMode = !focusOnly
        }
        updateModeButtonUi()
        resetFeedbackPanels()
        renderCurrent()
        savePrefs()
        if (focusOnly) {
            Toast.makeText(this, "🎯 선택한 문장 집중 연습 모드입니다.", Toast.LENGTH_SHORT).show()
        } else if (isTikiTakaActiveContext()) {
            startCurrentTikiTakaTurnIfPartner()
        }
    }

    private fun itemKey(item: DialogueItem): String = "${item.env}|${item.category}|${item.en}"

    private fun getActiveList(): List<DialogueItem> {
        val baseList = if (selectedEnv == ENV_CUSTOM) customItems else defaultItems
        return baseList.filter { item ->
            val envOk = (selectedEnv == ENV_CUSTOM) || (selectedEnv == ENV_ALL) || (item.env == selectedEnv)
            val catOk = selectedCategory == "전체" || item.category == selectedCategory
            val bmOk = !bookmarkOnly || item.bookmarked
            val wkOk = !weakOnly || itemKey(item) in weakSet
            val qOk = searchQuery.isBlank() ||
                item.kr.contains(searchQuery, ignoreCase = true) ||
                item.en.contains(searchQuery, ignoreCase = true) ||
                item.category.contains(searchQuery, ignoreCase = true) ||
                item.env.contains(searchQuery, ignoreCase = true)
            envOk && catOk && bmOk && wkOk && qOk
        }
    }

    private fun updateStatsBanner() {
        val today = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date())
        if (todayDateStr != today) {
            todayDateStr = today
            todayPracticeCount = 0
            todayScoreSum = 0
            savePrefs()
        }
        val avg = if (todayPracticeCount > 0) todayScoreSum / todayPracticeCount else 0
        tvStatsBar.text = "📊 오늘 연습: ${todayPracticeCount}문장 · 평균 정확도: ${avg}% · 약점: ${weakSet.size} · 사용자: ${customItems.size}"
        btnWeakFilter.text = "⚠️ 약점(${weakSet.size})"
    }

    private fun resetFeedbackPanels() {
        revealTemp = false
        sttHasResult = false
        pitchJobCounter.incrementAndGet()
        pitchGraphView.setContours(emptyList(), emptyList())
        tvPitchSummary.text = "📈 🎙️ 녹음·억양 버튼을 눌러 말하면 원어민 피치 곡선과 어미 억양(↗/↘)·말하기 속도(WPM)를 비교합니다."
        tvSttResult.text = defaultSttHintText()
    }

    private fun renderCurrent() {
        val list = getActiveList()
        if (list.isEmpty()) {
            applyActiveTheme(null)
            val theme = ThemeRegistry.resolve(selectedEnv, selectedCategory, null, defaultBgIndex, forceDefaultBg)
            partnerBubbleLayout.visibility = View.GONE
            tvSpeakerBadge.text = if (selectedEnv == ENV_CUSTOM) "⭐ 사용자 지정" else "${theme.icon} EMPTY"
            tvSpeakerBadge.background = roundedBgInt(theme.accent)
            tvPathInfo.text = "$selectedEnv > $selectedCategory"
            tvCounter.text = "0/0"
            if (selectedEnv == ENV_CUSTOM && customItems.isEmpty()) {
                tvPromptKr.text = "아직 등록된 사용자 지정 CSV가 없습니다."
                tvTargetEn.movementMethod = null
                tvTargetEn.text = "📂 여기를 탭하여 CSV 파일을 업로드하세요"
                tvTargetEn.setTextColor(theme.accentText)
                tvTargetEn.isClickable = true
                tvTargetEn.setOnClickListener { showCustomUploadPrompt() }
                tvTip.text = "💡 제미나이에서 받은 [한글, 영어] 또는 [카테고리, 한글, 영어, 팁] CSV를 바로 올릴 수 있습니다."
            } else {
                tvPromptKr.text = "조건에 맞는 문장이 없습니다."
                tvTargetEn.setOnClickListener(null)
                tvTargetEn.text = ""
                tvTip.text = ""
            }
            return
        }
        if (currentIndex !in list.indices) currentIndex = 0
        val item = list[currentIndex]
        val isCustomMode = (selectedEnv == ENV_CUSTOM)
        val tikiTakaVisual = isTikiTakaVisualActive()
        applyActiveTheme(item)
        val theme = ThemeRegistry.resolve(selectedEnv, selectedCategory, item, defaultBgIndex, forceDefaultBg)

        val isPartner = !isCustomMode && item.speaker.equals("Partner", ignoreCase = true)
        val isWeak = itemKey(item) in weakSet

        // --- 상단 상대방 말풍선 카드 처리 ---
        if (!isCustomMode) {
            val partnerForBubble = findPartnerForCurrentBubble(list, currentIndex)
            if (tikiTakaVisual) {
                partnerBubbleLayout.visibility = View.VISIBLE
                if (partnerForBubble != null) {
                    val activePartnerLabel = partnerBubbleVoiceLabel(effectivePartnerVoiceSlot())
                    val statusTag = if (isPartner && isPartnerSpeaking) {
                        "🗣️ 상대방 말하는 중... ($activePartnerLabel)"
                    } else if (dialogueFinishedFlag) {
                        "🎉 상대방 마무리 대사 ($activePartnerLabel)"
                    } else {
                        "💬 상대방 ($activePartnerLabel)"
                    }
                    tvPartnerHeader.text = statusTag
                    btnPartnerReplay.visibility = View.VISIBLE
                    btnPartnerReplay.text = if (isPartner && !isPartnerSpeaking && !dialogueFinishedFlag) {
                        "▶ 대화 시작"
                    } else {
                        "🔊 다시듣기"
                    }
                    tvPartnerEn.text = buildClickableSentence(
                        partnerForBubble.en,
                        Color.parseColor("#F1F5F9"),
                        usePartnerVoice = true
                    )
                    tvPartnerEn.movementMethod = LinkMovementMethod.getInstance()
                    tvPartnerKr.text = partnerForBubble.kr
                    tvPartnerKr.visibility = View.VISIBLE
                } else {
                    tvPartnerHeader.text = "💬 티키타카 대화 시작"
                    btnPartnerReplay.visibility = View.GONE
                    tvPartnerEn.movementMethod = null
                    tvPartnerEn.text = "먼저 영어로 말을 걸어 대화를 시작해 보세요!"
                    tvPartnerKr.visibility = View.GONE
                }
            } else {
                // 선택 집중 / 쉐도잉 / 핸즈프리: 직전 상대방 대사가 있으면 참고 맥락으로 표시
                val prev = list.getOrNull(currentIndex - 1)
                if (!isShadowing && !isHandsFree && prev != null && prev.env == item.env && prev.category == item.category && prev.speaker.equals("Partner", true)) {
                    partnerBubbleLayout.visibility = View.VISIBLE
                    tvPartnerHeader.text = "💬 직전 상대방 대사 (참고)"
                    btnPartnerReplay.visibility = View.VISIBLE
                    btnPartnerReplay.text = "🔊 듣기"
                    tvPartnerEn.text = buildClickableSentence(
                        prev.en,
                        Color.parseColor("#CBD5E1"),
                        usePartnerVoice = true
                    )
                    tvPartnerEn.movementMethod = LinkMovementMethod.getInstance()
                    tvPartnerKr.text = prev.kr
                    tvPartnerKr.visibility = View.VISIBLE
                } else {
                    partnerBubbleLayout.visibility = View.GONE
                }
            }
        } else {
            partnerBubbleLayout.visibility = View.GONE
        }

        // --- 메인 카드(내 차례 / 집중 연습 / 쉐도잉 문장) 표시 ---
        val nextItemSameCat = list.getOrNull(currentIndex + 1)?.takeIf {
            it.env == item.env && it.category == item.category && !it.speaker.equals("Partner", true)
        }
        val mainCardItem = if (tikiTakaVisual && isPartner && nextItemSameCat != null) nextItemSameCat else item
        val mainCardIsPartner = !isCustomMode && mainCardItem.speaker.equals("Partner", ignoreCase = true)
        val mainCardIsWeak = itemKey(mainCardItem) in weakSet

        if (isCustomMode) {
            val icon = ThemeRegistry.categoryIcon(item.category)
            tvSpeakerBadge.text = if (isWeak) "$icon 사용자 ⚠️" else "$icon 사용자 지정"
            tvSpeakerBadge.background = roundedBgInt(if (isWeak) Color.parseColor("#B91C1C") else theme.accent)
        } else if (isShadowing || isHandsFree) {
            val modeTag = if (isShadowing) "🔁 쉐도잉" else "🎧 핸즈프리"
            tvSpeakerBadge.text = if (isPartner) "$modeTag · 상대방" else "$modeTag · 나"
            tvSpeakerBadge.background = roundedBg(if (isPartner) "#475569" else "#B45309")
        } else if (tikiTakaVisual) {
            when {
                dialogueFinishedFlag -> {
                    tvSpeakerBadge.text = "🎉 대화 완료"
                    tvSpeakerBadge.background = roundedBg("#059669")
                }
                isPartner && nextItemSameCat != null -> {
                    tvSpeakerBadge.text = if (isPartnerSpeaking) "⏳ 곧 내 차례" else "🎤 내 차례 준비"
                    tvSpeakerBadge.background = roundedBg("#475569")
                }
                isPartner && nextItemSameCat == null -> {
                    tvSpeakerBadge.text = "🗣️ 상대방 마무리"
                    tvSpeakerBadge.background = roundedBg("#475569")
                }
                else -> {
                    tvSpeakerBadge.text = if (mainCardIsWeak) "🎤 내 차례 ⚠️" else "🎤 내 차례"
                    tvSpeakerBadge.background = roundedBgInt(if (mainCardIsWeak) Color.parseColor("#B91C1C") else theme.accent)
                }
            }
        } else {
            tvSpeakerBadge.text = if (isPartner) {
                "🎯 집중 (상대방)"
            } else if (isWeak) {
                "🎯 집중 연습 ⚠️"
            } else {
                "🎯 집중 연습"
            }
            tvSpeakerBadge.background = roundedBgInt(if (isWeak) Color.parseColor("#B91C1C") else Color.parseColor("#0D9488"))
        }

        val envIcon = ThemeRegistry.envIcon(item.env)
        val catIcon = ThemeRegistry.categoryIcon(item.category)
        tvPathInfo.text = if (isCustomMode) "$catIcon ${item.category}" else "$envIcon ${item.env} > $catIcon ${item.category}"
        tvCounter.text = "📋 ${currentIndex + 1}/${list.size}"
        btnCardBookmark.text = if (mainCardItem.bookmarked) "★" else "☆"

        val krSize = if (isLargeFont) 17.5f else 15f
        val enSize = if (isLargeFont) 22.5f else 19f
        tvPromptKr.setTextSize(TypedValue.COMPLEX_UNIT_SP, krSize)
        tvTargetEn.setTextSize(TypedValue.COMPLEX_UNIT_SP, enSize)

        if (tikiTakaVisual && dialogueFinishedFlag) {
            tvPromptKr.text = "이 상황의 대화를 끝까지 완료했습니다! 👏"
            tvTargetEn.movementMethod = null
            tvTargetEn.text = "🔄 [여기를 탭하여 처음부터 다시 티키타카]"
            tvTargetEn.setTextColor(theme.accentText)
            tvTargetEn.isClickable = true
            tvTargetEn.setOnClickListener {
                restartCurrentCategoryDialogue()
            }
            tvTip.text = "💡 [다음 ▶] 버튼을 누르면 다음 상황으로 넘어갑니다."
            return
        }

        if (tikiTakaVisual && isPartner && nextItemSameCat == null) {
            tvPromptKr.text = if (isPartnerSpeaking) {
                "상대방의 마무리 대사를 듣고 있습니다..."
            } else {
                "상단 [▶ 대화 시작]을 누르면 상대방의 마무리 대사가 재생됩니다."
            }
            tvTargetEn.setOnClickListener(null)
            tvTargetEn.setTextColor(Color.parseColor("#CBD5E1"))
            tvTargetEn.text = buildClickableSentence(mainCardItem.en, Color.parseColor("#CBD5E1"), usePartnerVoice = true)
            tvTargetEn.movementMethod = LinkMovementMethod.getInstance()
            tvTip.text = if (mainCardItem.tip.isNotBlank()) "💡 ${mainCardItem.tip}" else ""
            return
        }

        tvPromptKr.text = mainCardItem.kr
        val shouldMask = hideEnglish && !revealTemp && (tikiTakaVisual || !isPartner)
        if (shouldMask) {
            tvTargetEn.movementMethod = null
            tvTargetEn.text = "🙈 [탭하여 영어 문장 보기]"
            tvTargetEn.setTextColor(theme.accentText)
            tvTargetEn.isClickable = true
            tvTargetEn.setOnClickListener {
                revealTemp = true
                renderCurrent()
            }
        } else {
            tvTargetEn.setOnClickListener(null)
            tvTargetEn.setTextColor(Color.WHITE)
            tvTargetEn.text = buildClickableSentence(mainCardItem.en, Color.WHITE, usePartnerVoice = mainCardIsPartner)
            tvTargetEn.movementMethod = LinkMovementMethod.getInstance()
        }
        tvTip.text = if (mainCardItem.tip.isNotBlank()) "💡 ${mainCardItem.tip}" else ""
    }

    private fun restartCurrentCategoryDialogue() {
        val list = getActiveList()
        if (list.isEmpty()) return
        val cur = list[currentIndex]
        val firstOfCat = list.indexOfFirst { it.env == cur.env && it.category == cur.category }.coerceAtLeast(0)
        stopAllAudio(keepRecording = false)
        dialogueFinishedFlag = false
        currentIndex = firstOfCat
        resetFeedbackPanels()
        renderCurrent()
        savePrefs()
        if (isTikiTakaActiveContext()) startCurrentTikiTakaTurnIfPartner()
    }

    // --- 통합 오디오 정리 ---
    private fun stopPlayback() {
        abCompareRunnable?.let { handler.removeCallbacks(it) }
        abCompareRunnable = null
        tikiTakaAdvanceRunnable?.let { handler.removeCallbacks(it) }
        tikiTakaAdvanceRunnable = null
        autoMicRunnable?.let { handler.removeCallbacks(it) }
        autoMicRunnable = null
        synthTimeoutRunnable?.let { handler.removeCallbacks(it) }
        synthTimeoutRunnable = null
        isPartnerSpeaking = false
        try {
            mediaPlayer?.stop()
        } catch (_: Exception) {}
        try {
            mediaPlayer?.release()
        } catch (_: Exception) {}
        mediaPlayer = null
    }

    private fun cancelStt() {
        if (isSttListening) {
            try {
                speechRecognizer?.cancel()
            } catch (_: Exception) {}
            isSttListening = false
            btnStt.text = "🎯 말하기·채점"
            btnStt.background = roundedBg("#7C3AED")
        }
    }

    private fun stopAllAudio(keepRecording: Boolean) {
        stopAutoLoops()
        stopPlayback()
        cancelStt()
        if (!keepRecording && isRecording) {
            stopPcmRecordingSilently()
        }
    }

    // --- TTS (여성/남성 자동 감지 + 티키타카 자동 흐름) ---
    override fun onInit(status: Int) {
        val gen = ttsGeneration
        handler.post {
            if (isDestroyed || isFinishing || gen != ttsGeneration) return@post
            handleTtsInitialized(status, gen)
        }
    }

    private fun handleTtsInitialized(status: Int, gen: Int) {
        if (status != TextToSpeech.SUCCESS) {
            ttsReady = false
            offlineEnglishVoices = emptyList()
            offlineVoiceById = emptyMap()
            updateVoiceButtonLabel()
            renderCurrent()
            activeVoicePickerRefresh?.invoke()
            activeSettingsVoiceRefresh?.invoke()
            if (notifyTtsReloadResult) {
                notifyTtsReloadResult = false
                Toast.makeText(this, "TTS 엔진 초기화에 실패했습니다. 기기 TTS 설정을 확인해 주세요.", Toast.LENGTH_LONG).show()
            }
            return
        }

        // 1) 오프라인 영어 음성을 먼저 스캔해 비-미국(영국/호주 등) 영어만 설치된 기기도 정상 동작하게 처리
        resolveGenderVoices()
        val usRes = tts?.setLanguage(Locale.US) ?: TextToSpeech.LANG_NOT_SUPPORTED
        var langOk = (usRes != TextToSpeech.LANG_MISSING_DATA && usRes != TextToSpeech.LANG_NOT_SUPPORTED)
        if (!langOk) {
            val altLocale = offlineEnglishVoices.firstOrNull()?.voice?.locale ?: Locale.ENGLISH
            val altRes = tts?.setLanguage(altLocale) ?: TextToSpeech.LANG_NOT_SUPPORTED
            langOk = (altRes != TextToSpeech.LANG_MISSING_DATA && altRes != TextToSpeech.LANG_NOT_SUPPORTED)
        }
        ttsReady = langOk || offlineEnglishVoices.isNotEmpty()
        if (!ttsReady) {
            Toast.makeText(this, "기기에 영어 TTS 음성 데이터가 없습니다. 설정 > 텍스트 음성 변환에서 영어를 설치해 주세요.", Toast.LENGTH_LONG).show()
        }

        updateVoiceButtonLabel()
        renderCurrent()
        activeVoicePickerRefresh?.invoke()
        activeSettingsVoiceRefresh?.invoke()
        if (notifyTtsReloadResult) {
            notifyTtsReloadResult = false
            Toast.makeText(
                this,
                "🔄 오프라인 영어 음성 목록 갱신됨 (${offlineEnglishVoices.size}개)",
                Toast.LENGTH_SHORT
            ).show()
        }

        tts?.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                override fun onStart(utteranceId: String?) {}
                override fun onDone(utteranceId: String?) {
                    handler.post {
                        if (isDestroyed || isFinishing || gen != ttsGeneration) return@post
                        when (utteranceId) {
                            "SHADOW_ITEM" -> {
                                if (isShadowing) {
                                    val list = getActiveList()
                                    if (list.isNotEmpty()) {
                                        currentIndex = (currentIndex + 1) % list.size
                                        resetFeedbackPanels()
                                        renderCurrent()
                                        savePrefs()
                                        speakCurrent("SHADOW_ITEM")
                                    }
                                }
                            }
                            "HANDSFREE_ITEM" -> {
                                if (isHandsFree) {
                                    val item = getActiveList().getOrNull(currentIndex)
                                    val wordCount = item?.en?.split(Regex("\\s+"))?.size ?: 6
                                    val pauseMs = (wordCount * 430L + 1400L).coerceIn(2200L, 6500L)
                                    btnHandsFree.text = "🗣️ 따라말하기"
                                    val nextTask = Runnable {
                                        if (isHandsFree) {
                                            btnHandsFree.text = "⏹ 핸즈프리"
                                            val list = getActiveList()
                                            if (list.isNotEmpty()) {
                                                currentIndex = (currentIndex + 1) % list.size
                                                resetFeedbackPanels()
                                                renderCurrent()
                                                savePrefs()
                                                speakCurrent("HANDSFREE_ITEM")
                                            }
                                        }
                                    }
                                    handsFreeRunnable = nextTask
                                    handler.postDelayed(nextTask, pauseMs)
                                }
                            }
                            "TIKITAKA_PARTNER" -> {
                                isPartnerSpeaking = false
                                if (isTikiTakaActiveContext()) {
                                    val list = getActiveList()
                                    val cur = list.getOrNull(currentIndex)
                                    val next = list.getOrNull(currentIndex + 1)
                                    if (cur != null && next != null && next.env == cur.env && next.category == cur.category) {
                                        currentIndex += 1
                                        revealTemp = false
                                        renderCurrent()
                                        savePrefs()
                                        if (next.speaker.equals("Partner", true)) {
                                            startCurrentTikiTakaTurnIfPartner()
                                        } else {
                                            // 내 차례 도착!
                                            tvSttResult.text = "🎤 이제 내 차례입니다! [🎯 말하기·채점] 버튼을 눌러 대답해 보세요."
                                            if (autoMicAfterPartner && hasMicPermission()) {
                                                val micTask = Runnable {
                                                    if (isTikiTakaActiveContext() && !isSttListening && !isRecording) {
                                                        toggleSttCheck()
                                                    }
                                                }
                                                autoMicRunnable = micTask
                                                handler.postDelayed(micTask, 450L)
                                            }
                                        }
                                    } else {
                                        // 상대방의 마지막 마무리 대사로 카테고리 종료
                                        dialogueFinishedFlag = true
                                        renderCurrent()
                                        tvSttResult.text = "🎉 이 상황 티키타카 대화를 모두 마쳤습니다!"
                                    }
                                } else {
                                    renderCurrent()
                                }
                            }
                            "AB_COMPARE" -> {
                                val delayedPlay = Runnable { playMyRecording() }
                                abCompareRunnable = delayedPlay
                                handler.postDelayed(delayedPlay, 350L)
                            }
                            "SYNTH_REF" -> {
                                synthTimeoutRunnable?.let { handler.removeCallbacks(it) }
                                synthTimeoutRunnable = null
                                runPitchAnalysisInBackground()
                            }
                        }
                    }
                }
                override fun onError(utteranceId: String?) {
                    handler.post {
                        if (isDestroyed || isFinishing || gen != ttsGeneration) return@post
                        if (utteranceId == "TIKITAKA_PARTNER") {
                            isPartnerSpeaking = false
                            renderCurrent()
                        } else if (utteranceId == "SYNTH_REF") {
                            synthTimeoutRunnable?.let { handler.removeCallbacks(it) }
                            synthTimeoutRunnable = null
                            runPitchAnalysisInBackground()
                        }
                    }
                }
            })

        if (pendingPartnerSpeak && ttsReady) {
            pendingPartnerSpeak = false
            startCurrentTikiTakaTurnIfPartner()
        }
    }

    private fun isOfflineInstalledEnglishVoice(v: Voice): Boolean {
        if (!v.locale?.language.equals("en", ignoreCase = true)) return false
        if (v.isNetworkConnectionRequired) return false
        val feats = v.features.orEmpty()
        if (feats.contains(TextToSpeech.Engine.KEY_FEATURE_NOT_INSTALLED)) return false
        if (feats.any { it.equals("notInstalled", ignoreCase = true) }) return false
        return true
    }

    private fun countryKoreanLabel(locale: Locale?): String {
        return when (locale?.country?.uppercase(Locale.US).orEmpty()) {
            "US" -> "미국"
            "GB", "UK" -> "영국"
            "AU" -> "호주"
            "IN" -> "인도"
            "CA" -> "캐나다"
            "IE" -> "아일랜드"
            "NZ" -> "뉴질랜드"
            "SG" -> "싱가포르"
            "ZA" -> "남아공"
            "PH" -> "필리핀"
            else -> locale?.getDisplayCountry(Locale.KOREAN)?.takeIf { it.isNotBlank() } ?: "영어"
        }
    }

    private fun countrySortOrder(locale: Locale?): Int = when (locale?.country?.uppercase(Locale.US).orEmpty()) {
        "US" -> 0
        "GB", "UK" -> 1
        "AU" -> 2
        "CA" -> 3
        "IN" -> 4
        "IE" -> 5
        "NZ" -> 6
        else -> 9
    }

    private fun detectVoiceGender(v: Voice): String {
        val nameTokens = v.name.lowercase(Locale.US).split(Regex("[^a-z0-9]+")).filter { it.isNotBlank() }.toSet()
        val featTokens = v.features
            ?.flatMap { it.lowercase(Locale.US).split(Regex("[^a-z0-9]+")) }
            ?.filter { it.isNotBlank() }
            ?.toSet()
            .orEmpty()
        val allTokens = nameTokens + featTokens

        // Google / Samsung 오프라인 영어 TTS 음성 코드 및 성별 토큰 정확 매칭 (부분 문자열 오탐 방지)
        val femaleTokens = setOf(
            "sfg", "tpf", "iob", "iog", "sfb", "sfc", "tpa", "tpb",
            "fis", "gba", "gbb", "gbg", "aue", "auf", "inc", "ind",
            "female", "woman", "samantha", "karen", "victoria", "jenny", "aria",
            "f", "f00", "f01", "f02", "f03", "f04"
        )
        val maleTokens = setOf(
            "tpd", "iom", "iol", "tpc", "sfd", "sfe", "sfa",
            "gbd", "gbm", "aud", "aub", "ine", "inf",
            "male", "man", "daniel", "alex", "guy", "davis",
            "m", "m00", "m01", "m02", "m03", "m04"
        )

        if (allTokens.any { it in femaleTokens }) return "여성"
        if (allTokens.any { it in maleTokens }) return "남성"
        return "기본"
    }

    private fun resolveGenderVoices() {
        val offlineEn = try {
            tts?.voices
                ?.filter { isOfflineInstalledEnglishVoice(it) }
                .orEmpty()
        } catch (_: Exception) {
            emptyList()
        }

        // 국가 우선순위 -> 성별(여성/남성/기본) -> 음성 ID 순 정렬 후 한글 라벨 부여
        val sortedOffline = offlineEn.sortedWith(
            compareBy<Voice> { countrySortOrder(it.locale) }
                .thenBy {
                    when (detectVoiceGender(it)) {
                        "여성" -> 0
                        "남성" -> 1
                        else -> 2
                    }
                }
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
            builtOptions.add(OfflineVoiceOption(id = v.name, label = finalLabel, voice = v))
            byId[v.name] = v
        }

        offlineEnglishVoices = builtOptions
        offlineVoiceById = byId

        // 기본 음성 1(여성) / 음성 2(남성) 자동 매칭 (미국 오프라인 우선, 없으면 전체 오프라인 영어)
        val offlineUs = sortedOffline.filter { it.locale?.country.equals("US", true) }
        val pool = when {
            offlineUs.size >= 2 -> offlineUs
            sortedOffline.size >= 2 -> sortedOffline
            offlineUs.isNotEmpty() -> offlineUs
            else -> sortedOffline
        }

        val matchedFemale = pool.firstOrNull { detectVoiceGender(it) == "여성" }
        val matchedMale = pool.firstOrNull { it.name != matchedFemale?.name && detectVoiceGender(it) == "남성" }

        if (matchedFemale != null && matchedMale != null) {
            femaleVoice = matchedFemale
            maleVoice = matchedMale
            hasDistinctGenderVoices = true
        } else if (pool.size >= 2) {
            femaleVoice = matchedFemale ?: pool[0]
            maleVoice = matchedMale ?: pool.firstOrNull { it.name != femaleVoice?.name } ?: pool[1]
            hasDistinctGenderVoices = (matchedFemale != null && matchedMale != null)
        } else {
            femaleVoice = pool.firstOrNull()
            maleVoice = pool.firstOrNull()
            hasDistinctGenderVoices = false
        }

        // 저장된 음성 3·4 라벨 최신화 (현재 엔진에 있으면 동기화)
        if (voice3Id.isNotBlank()) {
            builtOptions.firstOrNull { it.id == voice3Id }?.let { voice3Label = it.label }
        }
        if (voice4Id.isNotBlank()) {
            builtOptions.firstOrNull { it.id == voice4Id }?.let { voice4Label = it.label }
        }
    }

    private fun applyVoiceSlot(slot: Int, rate: Float) {
        // 음성 3·4 지정 음성이 엔진 변경/삭제로 사라진 경우 기본 음성 1로 안전하게 폴백
        val customVoice: Voice? = when (slot) {
            VOICE_CUSTOM_3 -> if (voice3Id.isNotBlank()) offlineVoiceById[voice3Id] else null
            VOICE_CUSTOM_4 -> if (voice4Id.isNotBlank()) offlineVoiceById[voice4Id] else null
            else -> null
        }

        if (customVoice != null) {
            try {
                tts?.voice = customVoice
            } catch (_: Exception) {
                tts?.language = Locale.US
            }
            tts?.setPitch(1.0f)
            tts?.setSpeechRate(rate)
            return
        }

        val effectiveFallbackSlot = if (slot == VOICE_MALE) VOICE_MALE else VOICE_FEMALE
        val targetVoice = if (effectiveFallbackSlot == VOICE_FEMALE) femaleVoice else maleVoice
        if (targetVoice != null) {
            try {
                tts?.voice = targetVoice
            } catch (_: Exception) {
                tts?.language = Locale.US
            }
        } else {
            tts?.language = Locale.US
        }

        val pitch = if (hasDistinctGenderVoices) {
            if (effectiveFallbackSlot == VOICE_FEMALE) 1.02f else 0.96f
        } else {
            if (effectiveFallbackSlot == VOICE_FEMALE) 1.12f else 0.82f
        }
        tts?.setPitch(pitch)
        tts?.setSpeechRate(rate)
    }

    private fun speakPreview(slot: Int, sampleText: String) {
        if (!ttsReady) {
            Toast.makeText(this, "음성 엔진 준비 중입니다. 잠시 후 다시 눌러주세요.", Toast.LENGTH_SHORT).show()
            return
        }
        stopAllAudio(keepRecording = false)
        applyVoiceSlot(slot, speechRate)
        tts?.speak(sampleText, TextToSpeech.QUEUE_FLUSH, null, "VOICE_PREVIEW")
    }

    private fun configureVoiceForItem(item: DialogueItem, overrideRate: Float? = null) {
        val isPartner = (selectedEnv != ENV_CUSTOM) && item.speaker.equals("Partner", ignoreCase = true)
        val slot = if (isPartner) partnerVoiceSlot else effectiveExampleVoiceSlot()
        applyVoiceSlot(slot, overrideRate ?: speechRate)
    }

    private fun getActivePracticeTargetItem(): DialogueItem? {
        val list = getActiveList()
        val item = list.getOrNull(currentIndex) ?: return null
        if (isTikiTakaActiveContext() && item.speaker.equals("Partner", true)) {
            val next = list.getOrNull(currentIndex + 1)
            if (next != null && next.env == item.env && next.category == item.category && !next.speaker.equals("Partner", true)) {
                return next
            }
        }
        return item
    }

    private fun speakCurrent(utteranceId: String) {
        if (!ttsReady) {
            Toast.makeText(this, "음성 엔진 준비 중입니다. 잠시 후 다시 눌러주세요.", Toast.LENGTH_SHORT).show()
            return
        }
        if (dialogueFinishedFlag && utteranceId == "SINGLE_ITEM") {
            Toast.makeText(this, "이 상황 대화가 완료되었습니다. 다시 티키타카 또는 [다음 ▶]을 눌러주세요.", Toast.LENGTH_SHORT).show()
            return
        }
        val useDirectIndex = utteranceId == "TIKITAKA_PARTNER" ||
            utteranceId == "SHADOW_ITEM" ||
            utteranceId == "HANDSFREE_ITEM"
        val item = if (useDirectIndex) {
            getActiveList().getOrNull(currentIndex)
        } else {
            getActivePracticeTargetItem()
        } ?: return
        configureVoiceForItem(item)
        tts?.speak(item.en, TextToSpeech.QUEUE_FLUSH, null, utteranceId)
    }

    private fun startShadowing() {
        if (getActiveList().isEmpty()) return
        if (!ttsReady) {
            Toast.makeText(this, "음성 엔진 준비 중입니다. 잠시 후 다시 눌러주세요.", Toast.LENGTH_SHORT).show()
            return
        }
        stopAllAudio(keepRecording = false)
        dialogueFinishedFlag = false
        isShadowing = true
        btnShadow.text = "⏹ 정지"
        btnShadow.background = roundedBg("#B45309")
        renderCurrent()
        speakCurrent("SHADOW_ITEM")
    }

    private fun startHandsFree() {
        if (getActiveList().isEmpty()) return
        if (!ttsReady) {
            Toast.makeText(this, "음성 엔진 준비 중입니다. 잠시 후 다시 눌러주세요.", Toast.LENGTH_SHORT).show()
            return
        }
        stopAllAudio(keepRecording = false)
        dialogueFinishedFlag = false
        isHandsFree = true
        btnHandsFree.text = "⏹ 핸즈프리"
        btnHandsFree.background = roundedBg("#047857")
        Toast.makeText(this, "핸즈프리 모드: 원음 후 따라 말할 시간을 자동으로 줍니다.", Toast.LENGTH_SHORT).show()
        renderCurrent()
        speakCurrent("HANDSFREE_ITEM")
    }

    private fun stopAutoLoops() {
        val wasRunning = isShadowing || isHandsFree
        isShadowing = false
        isHandsFree = false
        handsFreeRunnable?.let { handler.removeCallbacks(it) }
        handsFreeRunnable = null
        btnShadow.text = "🔁 쉐도잉"
        btnShadow.background = roundedBg("#CC374151")
        btnHandsFree.text = "🎧 핸즈프리"
        btnHandsFree.background = roundedBg("#CC374151")
        tts?.stop()
        if (wasRunning && !isDestroyed && !isFinishing) renderCurrent()
    }

    private fun startABCompare() {
        val targetItem = getActivePracticeTargetItem() ?: return
        if (!userWavFile.exists() || userWavFile.length() <= 44L || recordedItemKey != itemKey(targetItem)) {
            Toast.makeText(this, "먼저 현재 문장을 🎙️ 녹음·억양 버튼으로 녹음해 주세요.", Toast.LENGTH_SHORT).show()
            return
        }
        stopAllAudio(keepRecording = false)
        speakCurrent("AB_COMPARE")
    }

    // --- 16kHz PCM WAV 녹음 & 백그라운드 피치 억양 분석 ---
    private fun toggleRecording() {
        if (!hasMicPermission()) {
            pendingMicAction = "RECORD"
            micPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
            return
        }
        if (getActiveList().isEmpty()) return
        if (isTikiTakaActiveContext() && dialogueFinishedFlag) {
            Toast.makeText(this, "이 상황 대화가 완료되었습니다. [다시 티키타카] 또는 [다음 ▶]을 눌러주세요.", Toast.LENGTH_SHORT).show()
            return
        }
        stopAllAudio(keepRecording = true)
        if (!isRecording) {
            startPcmRecording()
        } else {
            stopPcmRecordingAndAnalyze()
        }
    }

    private fun createAudioRecorder(sampleRate: Int, bufSize: Int): AudioRecord? {
        val sources = intArrayOf(
            MediaRecorder.AudioSource.VOICE_RECOGNITION,
            MediaRecorder.AudioSource.MIC
        )
        for (src in sources) {
            try {
                val rec = AudioRecord(
                    src,
                    sampleRate,
                    AudioFormat.CHANNEL_IN_MONO,
                    AudioFormat.ENCODING_PCM_16BIT,
                    bufSize
                )
                if (rec.state == AudioRecord.STATE_INITIALIZED) return rec
                rec.release()
            } catch (_: Exception) {}
        }
        return null
    }

    private fun startPcmRecording() {
        val sampleRate = 16000
        val minBuf = AudioRecord.getMinBufferSize(
            sampleRate,
            AudioFormat.CHANNEL_IN_MONO,
            AudioFormat.ENCODING_PCM_16BIT
        ).coerceAtLeast(4096)

        try {
            val recorder = createAudioRecorder(sampleRate, minBuf * 2)
            if (recorder == null) {
                Toast.makeText(this, "마이크 초기화에 실패했습니다. 다른 앱이 마이크를 사용 중인지 확인해 주세요.", Toast.LENGTH_LONG).show()
                return
            }
            audioRecord = recorder
            isRecording = true
            recordedItemKey = getActivePracticeTargetItem()?.let { itemKey(it) }
            btnRecord.text = "⏹ 분석하기"
            btnRecord.background = roundedBg("#991B1B")
            tvPitchSummary.text = "🎙️ 녹음 중... 문장을 말한 뒤 [⏹ 분석하기]를 누르세요."

            recorder.startRecording()
            recordThread = Thread {
                writePcmToWav(recorder, userWavFile, sampleRate, minBuf)
            }.apply { start() }
        } catch (_: SecurityException) {
            Toast.makeText(this, "마이크 권한이 필요합니다.", Toast.LENGTH_SHORT).show()
        } catch (_: Exception) {
            Toast.makeText(this, "녹음을 시작할 수 없습니다. 마이크 상태를 확인해 주세요.", Toast.LENGTH_SHORT).show()
        }
    }

    private fun writePcmToWav(recorder: AudioRecord, outFile: File, sampleRate: Int, bufSize: Int) {
        val buffer = ByteArray(bufSize)
        val maxAudioBytes = sampleRate * 2L * 60L // 최대 60초 제한 (메모리/저장공간 보호)
        var totalAudioLen = 0L
        var hitLimit = false
        try {
            FileOutputStream(outFile).use { fos ->
                fos.write(ByteArray(44))
                while (isRecording && totalAudioLen < maxAudioBytes) {
                    val read = recorder.read(buffer, 0, buffer.size)
                    if (read > 0) {
                        fos.write(buffer, 0, read)
                        totalAudioLen += read
                    } else if (read < 0) {
                        break
                    }
                }
                if (isRecording && totalAudioLen >= maxAudioBytes) {
                    hitLimit = true
                }
            }
            RandomAccessFile(outFile, "rw").use { raf ->
                val byteRate = sampleRate * 2L
                val totalDataLen = totalAudioLen + 36L
                val header = ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN)
                header.put("RIFF".toByteArray(Charsets.US_ASCII))
                header.putInt(totalDataLen.toInt())
                header.put("WAVE".toByteArray(Charsets.US_ASCII))
                header.put("fmt ".toByteArray(Charsets.US_ASCII))
                header.putInt(16)
                header.putShort(1)
                header.putShort(1)
                header.putInt(sampleRate)
                header.putInt(byteRate.toInt())
                header.putShort(2)
                header.putShort(16)
                header.put("data".toByteArray(Charsets.US_ASCII))
                header.putInt(totalAudioLen.toInt())
                raf.seek(0)
                raf.write(header.array())
            }
        } catch (_: Exception) {}
        if (hitLimit) {
            handler.post {
                if (!isDestroyed && !isFinishing && isRecording) {
                    Toast.makeText(this, "최대 녹음 시간(60초)에 도달해 자동으로 분석을 시작합니다.", Toast.LENGTH_SHORT).show()
                    stopPcmRecordingAndAnalyze()
                }
            }
        }
    }

    private fun stopPcmRecordingSilently() {
        isRecording = false
        try {
            audioRecord?.stop()
        } catch (_: Exception) {}
        try {
            recordThread?.join(700)
        } catch (_: Exception) {}
        try {
            audioRecord?.release()
        } catch (_: Exception) {}
        audioRecord = null
        recordThread = null
        btnRecord.text = "🎙️ 녹음·억양"
        btnRecord.background = roundedBg("#DC2626")
    }

    private fun stopPcmRecordingAndAnalyze() {
        stopPcmRecordingSilently()
        val item = getActivePracticeTargetItem() ?: return
        tvPitchSummary.text = "⏳ 원어민 피치 곡선과 내 억양을 비교 분석 중..."

        if (tts != null && ttsReady) {
            if (refWavFile.exists()) refWavFile.delete()
            configureVoiceForItem(item, overrideRate = 1.0f)
            val params = Bundle()
            val res = tts?.synthesizeToFile(item.en, params, refWavFile, "SYNTH_REF")
            if (res != TextToSpeech.SUCCESS) {
                runPitchAnalysisInBackground()
            } else {
                // 일부 기기 TTS 엔진이 synthesizeToFile 콜백을 누락할 경우 대비 3.5초 타임아웃 폴백
                val timeoutTask = Runnable {
                    synthTimeoutRunnable = null
                    runPitchAnalysisInBackground()
                }
                synthTimeoutRunnable = timeoutTask
                handler.postDelayed(timeoutTask, 3500L)
            }
        } else {
            runPitchAnalysisInBackground()
        }
    }

    private fun runPitchAnalysisInBackground() {
        val item = getActivePracticeTargetItem() ?: return
        val jobId = pitchJobCounter.incrementAndGet()
        val targetEn = item.en

        Thread {
            try {
            val userAudio = readWavSamples(userWavFile)
            if (userAudio == null || userAudio.first.size < 1600) {
                handler.post {
                    if (!isDestroyed && !isFinishing && pitchJobCounter.get() == jobId) {
                        tvPitchSummary.text = "⚠️ 녹음 길이가 너무 짧습니다. 문장 전체를 녹음해 주세요."
                    }
                }
                return@Thread
            }

            val userResult = extractNormalizedContour(userAudio.first, userAudio.second, targetPoints = 60)
            val refAudio = readWavSamples(refWavFile)
            val refContour = if (refAudio != null && refAudio.first.size >= 1600) {
                extractNormalizedContour(refAudio.first, refAudio.second, targetPoints = 60).contour
            } else {
                emptyList()
            }

            val wordCount = targetEn.split(Regex("\\s+")).count { it.isNotBlank() }
            val activeSec = userResult.activeDurationSec.coerceAtLeast(0.5f)
            val wpm = ((wordCount / activeSec) * 60f).toInt()
            val speedFeedback = when {
                wpm < 95 -> "조금 느림 (${wpm} WPM · 권장 110~165)"
                wpm > 185 -> "조금 빠름 (${wpm} WPM · 권장 110~165)"
                else -> "자연스러운 속도 (${wpm} WPM)"
            }

            val isQuestion = targetEn.trim().endsWith("?")
            val validPoints = userResult.contour.mapIndexedNotNull { idx, v -> if (v != null) idx to v else null }
            val endingFeedback = if (validPoints.size >= 8) {
                val midSlice = validPoints.filter { it.first in 15..44 }.map { it.second }
                val endSlice = validPoints.filter { it.first >= 45 }.map { it.second }
                val midAvg = if (midSlice.isNotEmpty()) midSlice.average().toFloat() else 0f
                val endAvg = if (endSlice.isNotEmpty()) endSlice.average().toFloat() else midAvg
                val diffSt = endAvg - midAvg
                if (isQuestion) {
                    if (diffSt >= 0.7f) "의문문 끝음 상승(↗ +${String.format(Locale.US, "%.1f", diffSt)}st) 자연스러움"
                    else "의문문 끝음을 조금 더 올려보세요(↗ 현재 ${String.format(Locale.US, "%+.1f", diffSt)}st)"
                } else {
                    if (diffSt <= 0.6f) "평서문 어미 마무리(↘ ${String.format(Locale.US, "%+.1f", diffSt)}st) 안정적"
                    else "평서문 끝음을 조금 차분히 내려보세요(↘ 현재 ${String.format(Locale.US, "%+.1f", diffSt)}st)"
                }
            } else {
                "유성음 구간이 짧아 억양 기울기 측정 제한됨"
            }

            val contourScoreStr = if (refContour.size == 60 && userResult.contour.size == 60) {
                var sqErr = 0.0
                var pairs = 0
                for (i in 0 until 60) {
                    val r = refContour[i]
                    val u = userResult.contour[i]
                    if (r != null && u != null) {
                        val d = (r - u).toDouble()
                        sqErr += d * d
                        pairs++
                    }
                }
                if (pairs >= 10) {
                    val rmse = sqrt(sqErr / pairs)
                    val sim = (100.0 - rmse * 12.5).toInt().coerceIn(25, 99)
                    "억양 패턴 일치도: ${sim}% | "
                } else ""
            } else ""

            val summaryText = "📈 ${contourScoreStr}${endingFeedback}\n⏱️ 말하기 속도: ${speedFeedback}"
            handler.post {
                if (!isDestroyed && !isFinishing && pitchJobCounter.get() == jobId) {
                    pitchGraphView.setContours(refContour, userResult.contour)
                    tvPitchSummary.text = summaryText
                }
            }
            } catch (_: Exception) {
                handler.post {
                    if (!isDestroyed && !isFinishing && pitchJobCounter.get() == jobId) {
                        tvPitchSummary.text = "⚠️ 억양 분석 중 오류가 발생했습니다. 다시 녹음해 주세요."
                    }
                }
            }
        }.start()
    }

    private fun readWavSamples(file: File): Pair<FloatArray, Int>? {
        val len = file.length()
        if (!file.exists() || len <= 44L || len > MAX_WAV_BYTES) return null
        return try {
            val bytes = file.readBytes()
            if (bytes.size <= 44) return null
            val bb = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
            if (bb.getInt(0) != 0x46464952) return null

            var pos = 12
            var sampleRate = 16000
            var channels = 1
            var bitsPerSample = 16
            var dataOffset = -1
            var dataSize = 0

            while (pos + 8 <= bytes.size) {
                val chunkId = bb.getInt(pos)
                val chunkSize = bb.getInt(pos + 4)
                if (chunkSize < 0 || chunkSize > bytes.size - pos - 8) break
                if (chunkId == 0x20746d66 && pos + 24 <= bytes.size) {
                    channels = bb.getShort(pos + 10).toInt()
                    sampleRate = bb.getInt(pos + 12)
                    bitsPerSample = bb.getShort(pos + 22).toInt()
                } else if (chunkId == 0x61746164) {
                    dataOffset = pos + 8
                    dataSize = chunkSize.coerceAtMost(bytes.size - dataOffset)
                    break
                }
                pos += 8 + chunkSize + (chunkSize and 1)
            }

            if (dataOffset < 0 || dataSize <= 2 || bitsPerSample != 16) return null
            if (channels !in 1..2 || sampleRate !in 8000..96000) return null
            val totalShorts = dataSize / 2
            val frameCount = totalShorts / channels
            val out = FloatArray(frameCount)
            for (i in 0 until frameCount) {
                var sum = 0f
                for (c in 0 until channels) {
                    val s = bb.getShort(dataOffset + (i * channels + c) * 2).toFloat()
                    sum += s / 32768f
                }
                out[i] = sum / channels
            }
            out to sampleRate
        } catch (_: Exception) {
            null
        }
    }

    private data class ContourExtractionResult(
        val contour: List<Float?>,
        val activeDurationSec: Float
    )

    private fun extractNormalizedContour(
        samples: FloatArray,
        sampleRate: Int,
        targetPoints: Int
    ): ContourExtractionResult {
        val frameSize = (sampleRate * 0.030).toInt().coerceAtLeast(256)
        val hopSize = (sampleRate * 0.012).toInt().coerceAtLeast(128)
        if (samples.size < frameSize * 2) {
            return ContourExtractionResult(emptyList(), 0.5f)
        }

        val frameRms = mutableListOf<Float>()
        var idx = 0
        while (idx + frameSize <= samples.size) {
            var sumSq = 0.0
            var j = 0
            while (j < frameSize) {
                val v = samples[idx + j].toDouble()
                sumSq += v * v
                j += 2
            }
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
            if (frameRms[f] < silenceThresh) {
                rawF0.add(null)
                continue
            }
            val start = f * hopSize
            var energy0 = 0.0
            var j = 0
            while (j < corrLen) {
                val v = samples[start + j].toDouble()
                energy0 += v * v
                j += 2
            }
            if (energy0 <= 1e-8) {
                rawF0.add(null)
                continue
            }

            var bestCorr = 0.0
            var bestLag = -1
            var lag = minLag
            while (lag <= maxLag) {
                val corr = computeNormCorr(samples, start, corrLen, lag, energy0, step = 2)
                if (corr > bestCorr) {
                    bestCorr = corr
                    bestLag = lag
                }
                lag += 2
            }

            if (bestLag > 0) {
                val refineStart = (bestLag - 2).coerceAtLeast(minLag)
                val refineEnd = (bestLag + 2).coerceAtMost(maxLag)
                for (rLag in refineStart..refineEnd) {
                    val corr = computeNormCorr(samples, start, corrLen, rLag, energy0, step = 2)
                    if (corr > bestCorr) {
                        bestCorr = corr
                        bestLag = rLag
                    }
                }
            }

            if (bestCorr >= 0.45 && bestLag > 0) {
                rawF0.add(sampleRate.toFloat() / bestLag)
            } else {
                rawF0.add(null)
            }
        }

        // 3-포인트 중앙값 필터로 1프레임 옥타브 점프 노이즈 제거
        val smoothedF0 = ArrayList<Float?>(rawF0.size)
        for (i in rawF0.indices) {
            val curHz = rawF0[i]
            if (curHz == null) {
                smoothedF0.add(null)
            } else {
                val win = mutableListOf(curHz)
                if (i > 0) rawF0[i - 1]?.let { win.add(it) }
                if (i < rawF0.lastIndex) rawF0[i + 1]?.let { win.add(it) }
                win.sort()
                smoothedF0.add(win[win.size / 2])
            }
        }
        val validHz = smoothedF0.filterNotNull().sorted()
        if (validHz.size < 4) {
            return ContourExtractionResult(emptyList(), activeDurationSec)
        }
        val medianHz = validHz[validHz.size / 2]

        val semitones = smoothedF0.map { hz ->
            if (hz == null || hz <= 0f) null
            else (12.0 * (ln(hz.toDouble() / medianHz.toDouble()) / ln(2.0))).toFloat()
        }

        val resampled = ArrayList<Float?>(targetPoints)
        for (i in 0 until targetPoints) {
            val pos = (i.toFloat() / (targetPoints - 1)) * (semitones.size - 1)
            val lo = pos.toInt().coerceIn(0, semitones.lastIndex)
            val hi = (lo + 1).coerceIn(0, semitones.lastIndex)
            val frac = pos - lo
            val vLo = semitones[lo]
            val vHi = semitones[hi]
            val interp = when {
                vLo != null && vHi != null -> vLo * (1f - frac) + vHi * frac
                vLo != null -> vLo
                vHi != null -> vHi
                else -> null
            }
            resampled.add(interp)
        }
        return ContourExtractionResult(resampled, activeDurationSec)
    }

    private fun computeNormCorr(
        samples: FloatArray,
        start: Int,
        corrLen: Int,
        lag: Int,
        energy0: Double,
        step: Int
    ): Double {
        var cross = 0.0
        var energyLag = 0.0
        var j = 0
        while (j < corrLen) {
            val a = samples[start + j].toDouble()
            val b = samples[start + j + lag].toDouble()
            cross += a * b
            energyLag += b * b
            j += step
        }
        val denom = sqrt(energy0 * energyLag)
        return if (denom > 1e-8) cross / denom else 0.0
    }

    private fun playMyRecording() {
        val targetItem = getActivePracticeTargetItem()
        if (!userWavFile.exists() || userWavFile.length() <= 44L) {
            Toast.makeText(this, "먼저 🎙️ 녹음·억양 버튼으로 녹음해 주세요.", Toast.LENGTH_SHORT).show()
            return
        }
        if (targetItem != null && recordedItemKey != null && recordedItemKey != itemKey(targetItem)) {
            Toast.makeText(this, "현재 문장의 녹음이 없습니다. 🎙️ 녹음·억양으로 새로 녹음해 주세요.", Toast.LENGTH_SHORT).show()
            return
        }
        stopAllAudio(keepRecording = false)
        try {
            mediaPlayer = MediaPlayer().apply {
                setDataSource(userWavFile.absolutePath)
                setOnCompletionListener { mp ->
                    try { mp.release() } catch (_: Exception) {}
                    if (mediaPlayer === mp) mediaPlayer = null
                }
                prepare()
                start()
            }
        } catch (_: Exception) {
            Toast.makeText(this, "녹음 재생 오류: 다시 녹음해 주세요.", Toast.LENGTH_SHORT).show()
        }
    }

    // --- STT N-Best + 실시간 부분 인식 + 티키타카 자동 다음 턴 ---
    private fun initSpeechRecognizer() {
        if (!SpeechRecognizer.isRecognitionAvailable(this)) return
        speechRecognizer = SpeechRecognizer.createSpeechRecognizer(this).apply {
            setRecognitionListener(object : RecognitionListener {
                override fun onReadyForSpeech(params: Bundle?) {
                    tvSttResult.text = "🎤 지금 영어로 말씀해 주세요..."
                }
                override fun onBeginningOfSpeech() {}
                override fun onRmsChanged(rmsdB: Float) {}
                override fun onBufferReceived(buffer: ByteArray?) {}
                override fun onEndOfSpeech() {
                    tvSttResult.text = "⏳ 발음 분석 중..."
                }
                override fun onError(error: Int) {
                    isSttListening = false
                    btnStt.text = "🎯 말하기·채점"
                    btnStt.background = roundedBg("#7C3AED")
                    val reason = when (error) {
                        SpeechRecognizer.ERROR_NETWORK, SpeechRecognizer.ERROR_NETWORK_TIMEOUT ->
                            "네트워크 오류 (설정에서 오프라인 영어 음성 팩 설치 권장)"
                        SpeechRecognizer.ERROR_AUDIO ->
                            "오디오 입력 오류 (다른 앱이 마이크를 사용 중일 수 있습니다)"
                        SpeechRecognizer.ERROR_SPEECH_TIMEOUT ->
                            "음성 입력 시간이 초과되었습니다. 버튼 누른 뒤 바로 말씀해 보세요."
                        SpeechRecognizer.ERROR_NO_MATCH ->
                            "음성이 뚜렷하게 인식되지 않았습니다. 조금 더 크게 말해 보세요."
                        SpeechRecognizer.ERROR_RECOGNIZER_BUSY -> {
                            try { speechRecognizer?.cancel() } catch (_: Exception) {}
                            "음성인식기가 바쁩니다. 잠시 후 다시 눌러주세요."
                        }
                        SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS ->
                            "마이크 권한이 필요합니다."
                        else -> "인식 실패 (코드: $error)"
                    }
                    tvSttResult.text = "⚠️ $reason"
                }
                override fun onResults(results: Bundle?) {
                    isSttListening = false
                    btnStt.text = "🎯 말하기·채점"
                    btnStt.background = roundedBg("#7C3AED")
                    val candidates = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                        ?.filter { it.isNotBlank() }
                        .orEmpty()
                    evaluatePronunciation(candidates)
                }
                override fun onPartialResults(partialResults: Bundle?) {
                    val partial = partialResults?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                        ?.firstOrNull().orEmpty()
                    if (partial.isNotBlank()) {
                        tvSttResult.text = "🎤 듣는 중: \"$partial\""
                    }
                }
                override fun onEvent(eventType: Int, params: Bundle?) {}
            })
        }
    }

    private fun toggleSttCheck() {
        if (!hasMicPermission()) {
            pendingMicAction = "STT"
            micPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
            return
        }
        if (getActiveList().isEmpty()) return
        if (isTikiTakaActiveContext() && dialogueFinishedFlag) {
            Toast.makeText(this, "이 상황 대화가 완료되었습니다. [다시 티키타카] 또는 [다음 ▶]을 눌러주세요.", Toast.LENGTH_SHORT).show()
            return
        }
        if (speechRecognizer == null) {
            initSpeechRecognizer()
            if (speechRecognizer == null) {
                Toast.makeText(this, "이 기기에서 Google 음성인식 서비스를 사용할 수 없습니다.", Toast.LENGTH_LONG).show()
                return
            }
        }
        if (isSttListening) {
            cancelStt()
            tvSttResult.text = "음성인식이 취소되었습니다."
            return
        }
        // 티키타카에서 현재 인덱스가 Partner인데 사용자가 바로 내 문장을 말하려 눌렀다면 내 차례로 맞춰줌
        val list = getActiveList()
        val cur = list.getOrNull(currentIndex)
        if (isTikiTakaActiveContext() && cur != null && cur.speaker.equals("Partner", true)) {
            val next = list.getOrNull(currentIndex + 1)
            if (next != null && next.env == cur.env && next.category == cur.category && !next.speaker.equals("Partner", true)) {
                currentIndex += 1
            }
        }
        stopAllAudio(keepRecording = false)
        renderCurrent()
        isSttListening = true
        btnStt.text = "⏹ 듣는중"
        btnStt.background = roundedBg("#5B21B6")
        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, "en-US")
            putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 5)
            putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
        }
        speechRecognizer?.startListening(intent)
    }

    private fun evaluatePronunciation(candidates: List<String>) {
        val item = getActivePracticeTargetItem() ?: return
        if (candidates.isEmpty()) return

        val topSpoken = candidates.first()
        val topNorm = expandAndNormalize(topSpoken)
        val topWords = buildExpandedTokenSet(topNorm)
        val allCandidateWords = candidates.flatMap { buildExpandedTokenSet(expandAndNormalize(it)) }.toSet()

        val targetTokens = item.en.split(Regex("\\s+"))
        val builder = SpannableStringBuilder()
        var weightedScore = 0.0
        var greenCount = 0
        var yellowCount = 0

        targetTokens.forEachIndexed { idx, token ->
            val clean = expandAndNormalize(token)
            val normParts = clean.split(Regex("\\s+")).filter { it.isNotBlank() }

            val tier = when {
                normParts.isEmpty() -> 2
                normParts.all { it in topWords } -> 2
                normParts.all { it in allCandidateWords } -> 1
                normParts.any { p -> isPhoneticallyClose(p, allCandidateWords) } -> 1
                else -> 0
            }

            when (tier) {
                2 -> {
                    greenCount++
                    weightedScore += 1.0
                }
                1 -> {
                    yellowCount++
                    weightedScore += 0.65
                }
            }

            val start = builder.length
            builder.append(token)
            val color = when (tier) {
                2 -> Color.parseColor("#4ADE80")
                1 -> Color.parseColor("#FACC15")
                else -> Color.parseColor("#F87171")
            }
            val cleanWord = token.replace('’', '\'').trim { !it.isLetterOrDigit() && it != '\'' && it != '-' }
            val clickSpan = object : ClickableSpan() {
                override fun onClick(widget: View) {
                    val isPartnerCard = (selectedEnv != ENV_CUSTOM) && item.speaker.equals("Partner", true)
                    speakSingleWordAt1x(cleanWord, usePartnerVoice = isPartnerCard)
                }

                override fun updateDrawState(ds: TextPaint) {
                    ds.color = color
                    ds.isUnderlineText = false
                }
            }
            builder.setSpan(clickSpan, start, builder.length, Spannable.SPAN_EXCLUSIVE_EXCLUSIVE)
            builder.setSpan(ForegroundColorSpan(color), start, builder.length, Spannable.SPAN_EXCLUSIVE_EXCLUSIVE)
            if (idx < targetTokens.lastIndex) builder.append(" ")
        }

        val score = if (targetTokens.isNotEmpty()) {
            ((weightedScore / targetTokens.size) * 100.0).toInt().coerceIn(0, 100)
        } else 0

        val key = itemKey(item)
        val wasWeak = key in weakSet
        if (score < 80) {
            weakSet.add(key)
        } else {
            weakSet.remove(key)
            if (wasWeak && weakOnly) {
                Toast.makeText(this, "✅ 약점 극복 ($score%)! 약점 목록에서 해제되었습니다.", Toast.LENGTH_SHORT).show()
            }
        }
        sttHasResult = true
        todayPracticeCount++
        todayScoreSum += score
        savePrefs()
        updateStatsBanner()
        renderCurrent()

        // 티키타카 자동 진행 판정
        val statusPrefix = if (isTikiTakaActiveContext()) {
            val list = getActiveList()
            val next = list.getOrNull(currentIndex + 1)
            val hasNextInCat = next != null && next.env == item.env && next.category == item.category
            if (score >= tikiTakaPassThreshold) {
                if (hasNextInCat) {
                    scheduleTikiTakaNextTurn()
                    "✅ 통과! ($score%) 잠시 후 상대방이 대답합니다...\n"
                } else {
                    dialogueFinishedFlag = true
                    renderCurrent()
                    "🎉 통과! ($score%) 이 상황 티키타카 대화를 완료했습니다!\n"
                }
            } else {
                "🔁 다시 도전해 보세요! ($score% · 통과 기준 ${tikiTakaPassThreshold}%)\n"
            }
        } else {
            "🎯 집중 채점: $score% (정확 $greenCount · 주의 $yellowCount / ${targetTokens.size})\n"
        }

        val out = SpannableStringBuilder(
            "${statusPrefix}인식됨: \"$topSpoken\"\n결과(단어 터치 1.0x): "
        )
        out.append(builder)
        tvSttResult.text = out
        tvSttResult.movementMethod = LinkMovementMethod.getInstance()
    }

    private fun scheduleTikiTakaNextTurn() {
        tikiTakaAdvanceRunnable?.let { handler.removeCallbacks(it) }
        val task = Runnable {
            if (!isTikiTakaActiveContext()) return@Runnable
            val list = getActiveList()
            val cur = list.getOrNull(currentIndex) ?: return@Runnable
            val next = list.getOrNull(currentIndex + 1)
            if (next != null && next.env == cur.env && next.category == cur.category) {
                currentIndex += 1
                revealTemp = false
                renderCurrent()
                savePrefs()
                if (next.speaker.equals("Partner", true)) {
                    startCurrentTikiTakaTurnIfPartner()
                }
            }
        }
        tikiTakaAdvanceRunnable = task
        handler.postDelayed(task, 1250L)
    }

    private fun buildExpandedTokenSet(normalized: String): Set<String> {
        val raw = normalized.split(Regex("\\s+")).filter { it.isNotBlank() }
        val out = raw.toMutableSet()
        for (i in raw.indices) {
            val sb = StringBuilder(raw[i])
            for (len in 2..4) {
                if (i + len <= raw.size) {
                    sb.append(raw[i + len - 1])
                    out.add(sb.toString())
                }
            }
        }
        return out
    }

    private fun isPhoneticallyClose(targetWord: String, spokenSet: Set<String>): Boolean {
        if (targetWord.length !in 3..40) return false
        val targetCons = consonantSkeleton(targetWord)
        for (sw in spokenSet) {
            if (sw.length > 40 || abs(sw.length - targetWord.length) > 2) continue
            val dist = levenshtein(targetWord, sw)
            val maxLen = max(targetWord.length, sw.length).toFloat()
            val sim = 1f - (dist / maxLen)
            if (sim >= 0.72f) return true
            if (targetCons.length >= 2 && targetCons == consonantSkeleton(sw)) return true
        }
        return false
    }

    private fun consonantSkeleton(w: String): String =
        w.replace(Regex("[aeiouy]"), "")

    // O(min(N, M)) 1차원 롤링 배열로 메모리 폭주(OOM) 방지
    private fun levenshtein(a: String, b: String): Int {
        val s1 = if (a.length <= b.length) a else b
        val s2 = if (a.length <= b.length) b else a
        var prev = IntArray(s1.length + 1) { it }
        var curr = IntArray(s1.length + 1)
        for (i in 1..s2.length) {
            curr[0] = i
            for (j in 1..s1.length) {
                val cost = if (s2[i - 1] == s1[j - 1]) 0 else 1
                curr[j] = min(min(prev[j] + 1, curr[j - 1] + 1), prev[j - 1] + cost)
            }
            val tmp = prev
            prev = curr
            curr = tmp
        }
        return prev[s1.length]
    }

    private fun expandAndNormalize(s: String): String {
        var text = s
            .replace('’', '\'')
            .replace('‘', '\'')
            .replace('“', '"')
            .replace('”', '"')
            .lowercase(Locale.US)

        val contractions = mapOf(
            "i'm" to "i am", "you're" to "you are", "we're" to "we are", "they're" to "they are",
            "he's" to "he is", "she's" to "she is", "it's" to "it is", "that's" to "that is",
            "there's" to "there is", "here's" to "here is", "what's" to "what is",
            "who's" to "who is", "where's" to "where is", "how's" to "how is", "let's" to "let us",
            "don't" to "do not", "doesn't" to "does not", "didn't" to "did not",
            "isn't" to "is not", "aren't" to "are not", "wasn't" to "was not", "weren't" to "were not",
            "can't" to "can not", "cannot" to "can not", "won't" to "will not",
            "wouldn't" to "would not", "couldn't" to "could not", "shouldn't" to "should not",
            "haven't" to "have not", "hasn't" to "has not",
            "i'll" to "i will", "we'll" to "we will", "you'll" to "you will", "they'll" to "they will",
            "he'll" to "he will", "she'll" to "she will", "it'll" to "it will", "that'll" to "that will",
            "i've" to "i have", "we've" to "we have", "you've" to "you have", "they've" to "they have",
            "could've" to "could have", "would've" to "would have", "should've" to "should have",
            "o'clock" to "oclock"
        )
        for ((k, v) in contractions) {
            text = Regex("\\b${Regex.escape(k)}\\b").replace(text, v)
        }
        val ordinals = mapOf(
            "1st" to "first", "2nd" to "second", "3rd" to "third", "4th" to "fourth",
            "5th" to "fifth", "6th" to "sixth", "7th" to "seventh", "8th" to "eighth",
            "9th" to "ninth", "10th" to "tenth", "11th" to "eleventh", "12th" to "twelfth"
        )
        for ((k, v) in ordinals) {
            text = Regex("\\b${Regex.escape(k)}\\b").replace(text, v)
        }
        val techAliases = mapOf(
            "s/w" to "software", "h/w" to "hardware", "sw" to "software", "hw" to "hardware",
            "iso/sae" to "iso sae", "bus-off" to "bus off", "carry-on" to "carry on",
            "hil" to "hill", "hils" to "hills", "ota" to "ota", "ecu" to "ecu", "oem" to "oem",
            "asil" to "asil", "uds" to "uds", "dtc" to "dtc", "crc" to "crc"
        )
        for ((k, v) in techAliases) {
            text = Regex("\\b${Regex.escape(k)}\\b").replace(text, v)
        }
        text = Regex("(\\d{1,2}):(\\d{2})").replace(text) { m ->
            val h = numberToWords(m.groupValues[1].toIntOrNull() ?: 0)
            val minVal = m.groupValues[2].toIntOrNull() ?: 0
            if (minVal == 0) h else "$h ${numberToWords(minVal)}"
        }
        text = Regex("\\$(\\d+)\\.(\\d{2})").replace(text) { m ->
            val d = numberToWords(m.groupValues[1].toIntOrNull() ?: 0)
            val c = numberToWords(m.groupValues[2].toIntOrNull() ?: 0)
            "$d $c"
        }
        text = Regex("\\b\\d{1,2}\\b").replace(text) { m ->
            numberToWords(m.value.toIntOrNull() ?: 0)
        }
        return text.replace("'", "")
            .replace("-", " ")
            .replace(Regex("[^a-z0-9\\s]"), " ")
            .replace(Regex("\\s+"), " ")
            .trim()
    }

    private fun numberToWords(n: Int): String {
        val ones = arrayOf(
            "zero", "one", "two", "three", "four", "five", "six", "seven", "eight", "nine",
            "ten", "eleven", "twelve", "thirteen", "fourteen", "fifteen", "sixteen",
            "seventeen", "eighteen", "nineteen"
        )
        val tens = arrayOf("", "", "twenty", "thirty", "forty", "fifty", "sixty", "seventy", "eighty", "ninety")
        return when {
            n < 0 -> ""
            n < 20 -> ones[n]
            n < 100 -> {
                val t = tens[n / 10]
                val r = n % 10
                if (r == 0) t else "$t ${ones[r]}"
            }
            else -> n.toString()
        }
    }

    // --- 사용자 지정 CSV 업로드·직접 추가·수정·삭제 ---
    private fun showCustomUploadPrompt() {
        val options = arrayOf(
            "📂 CSV 파일 선택해서 올리기 (UTF-8 / 엑셀 한글 자동 인식)",
            "📋 CSV 텍스트 직접 붙여넣기",
            "✍️ 사용자 지정 1문장 직접 추가"
        )
        AlertDialog.Builder(this)
            .setTitle("⭐ 사용자 지정 문장 등록")
            .setItems(options) { _, which ->
                when (which) {
                    0 -> importCustomCsvLauncher.launch(arrayOf("text/*", "*/*"))
                    1 -> showCustomPasteDialog()
                    2 -> showAddOrEditCustomSentenceDialog(editTarget = null)
                }
            }
            .setNegativeButton("취소", null)
            .show()
    }

    private fun showCsvDialog() {
        val options = mutableListOf(
            "⭐ 사용자 지정 CSV 파일 불러오기",
            "⭐ 사용자 지정 CSV 텍스트 붙여넣기",
            "✍️ 사용자 지정 1문장 직접 추가"
        )
        val curCustomItem = if (selectedEnv == ENV_CUSTOM) getActiveList().getOrNull(currentIndex) else null
        if (curCustomItem != null) {
            options.add("✏️ 현재 사용자 지정 문장 수정 / 삭제")
        }
        options.addAll(
            listOf(
                "⭐ 사용자 지정 목록 CSV 내보내기 (${customItems.size}문장)",
                "⭐ 사용자 지정 세트 삭제 / 전체 비우기",
                "기본 문장 CSV 내보내기 (${defaultItems.size}문장)",
                "약점 기록 초기화",
                "기본 문장 초기화 (사용자 지정 유지)"
            )
        )

        AlertDialog.Builder(this)
            .setTitle("CSV 데이터 관리 (기본 ${defaultItems.size} · 사용자 ${customItems.size})")
            .setItems(options.toTypedArray()) { _, which ->
                when (options[which]) {
                    "⭐ 사용자 지정 CSV 파일 불러오기" -> importCustomCsvLauncher.launch(arrayOf("text/*", "*/*"))
                    "⭐ 사용자 지정 CSV 텍스트 붙여넣기" -> showCustomPasteDialog()
                    "✍️ 사용자 지정 1문장 직접 추가" -> showAddOrEditCustomSentenceDialog(editTarget = null)
                    "✏️ 현재 사용자 지정 문장 수정 / 삭제" -> curCustomItem?.let { showAddOrEditCustomSentenceDialog(editTarget = it) }
                    "⭐ 사용자 지정 목록 CSV 내보내기 (${customItems.size}문장)" -> {
                        if (customItems.isEmpty()) {
                            Toast.makeText(this, "내보낼 사용자 지정 문장이 없습니다.", Toast.LENGTH_SHORT).show()
                        } else {
                            exportCustomMode = true
                            exportCsvLauncher.launch("custom_speaking.csv")
                        }
                    }
                    "⭐ 사용자 지정 세트 삭제 / 전체 비우기" -> showDeleteCustomMenu()
                    "기본 문장 CSV 내보내기 (${defaultItems.size}문장)" -> {
                        exportCustomMode = false
                        exportCsvLauncher.launch("default_speaking.csv")
                    }
                    "약점 기록 초기화" -> {
                        weakSet.clear()
                        weakOnly = false
                        btnWeakFilter.background = roundedBg("#CC262B34")
                        savePrefs()
                        updateModeButtonUi()
                        updateStatsBanner()
                        renderCurrent()
                        Toast.makeText(this, "약점 목록이 초기화되었습니다.", Toast.LENGTH_SHORT).show()
                    }
                    "기본 문장 초기화 (사용자 지정 유지)" -> {
                        defaultItems.clear()
                        defaultItems.addAll(readDefaultCsvFromAssets())
                        saveDefaultDataToLocal()
                        if (selectedEnv != ENV_CUSTOM) {
                            selectedEnv = ENV_ALL
                            selectedCategory = "전체"
                            currentIndex = 0
                        }
                        dialogueFinishedFlag = false
                        rebuildEnvChips()
                        rebuildCategoryChips()
                        updateModeButtonUi()
                        updateVoiceButtonLabel()
                        renderCurrent()
                        Toast.makeText(this, "기본 ${defaultItems.size}문장이 초기화되었습니다. (사용자 지정 유지)", Toast.LENGTH_SHORT).show()
                    }
                }
            }.show()
    }

    private fun showAddOrEditCustomSentenceDialog(editTarget: DialogueItem?) {
        val layout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(8), dp(16), dp(4))
        }
        val defaultCat = editTarget?.category
            ?: (if (selectedEnv == ENV_CUSTOM && selectedCategory != "전체") selectedCategory else "실무_연습")

        val etCat = EditText(this).apply {
            hint = "세트(카테고리) 이름"
            setText(defaultCat)
            setTextColor(Color.WHITE)
            setHintTextColor(Color.parseColor("#6B7280"))
        }
        val etKr = EditText(this).apply {
            hint = "한글 상황 / 문장"
            setText(editTarget?.kr.orEmpty())
            setTextColor(Color.WHITE)
            setHintTextColor(Color.parseColor("#6B7280"))
        }
        val etEn = EditText(this).apply {
            hint = "영어 문장"
            setText(editTarget?.en.orEmpty())
            setTextColor(Color.WHITE)
            setHintTextColor(Color.parseColor("#6B7280"))
        }
        val etTip = EditText(this).apply {
            hint = "발음·표현 팁 (선택)"
            setText(editTarget?.tip.orEmpty())
            setTextColor(Color.WHITE)
            setHintTextColor(Color.parseColor("#6B7280"))
        }
        layout.addView(etCat)
        layout.addView(spaceV(6))
        layout.addView(etKr)
        layout.addView(spaceV(6))
        layout.addView(etEn)
        layout.addView(spaceV(6))
        layout.addView(etTip)

        val scroll = ScrollView(this).apply { addView(layout) }
        val builder = AlertDialog.Builder(this)
            .setTitle(if (editTarget == null) "✍️ 사용자 지정 1문장 추가" else "✏️ 사용자 지정 문장 수정")
            .setView(scroll)
            .setPositiveButton("저장") { _, _ ->
                val cat = sanitizeTextField(etCat.text.toString(), 80).ifBlank { "사용자 지정" }
                val kr = sanitizeTextField(etKr.text.toString(), 500)
                val en = sanitizeTextField(etEn.text.toString(), 500)
                val tip = sanitizeTextField(etTip.text.toString(), 500)
                if (kr.isBlank() || en.isBlank()) {
                    Toast.makeText(this, "한글과 영어 문장을 모두 입력해 주세요.", Toast.LENGTH_SHORT).show()
                    return@setPositiveButton
                }
                val newItem = DialogueItem(
                    env = ENV_CUSTOM,
                    category = cat,
                    speaker = "Me",
                    kr = kr,
                    en = en,
                    tip = tip,
                    bookmarked = editTarget?.bookmarked ?: false
                )
                if (editTarget != null) {
                    val idx = customItems.indexOf(editTarget)
                    if (idx >= 0) customItems[idx] = newItem
                } else {
                    customItems.add(newItem)
                }
                saveCustomDataToLocal()
                selectedEnv = ENV_CUSTOM
                selectedCategory = cat
                if (editTarget == null) {
                    currentIndex = (getActiveList().size - 1).coerceAtLeast(0)
                }
                rebuildEnvChips()
                rebuildCategoryChips()
                updateModeButtonUi()
                updateVoiceButtonLabel()
                updateStatsBanner()
                renderCurrent()
                savePrefs()
                Toast.makeText(this, if (editTarget == null) "문장이 추가되었습니다." else "문장이 수정되었습니다.", Toast.LENGTH_SHORT).show()
            }
            .setNegativeButton("취소", null)

        if (editTarget != null) {
            builder.setNeutralButton("삭제") { _, _ ->
                customItems.remove(editTarget)
                saveCustomDataToLocal()
                if (currentIndex > 0) currentIndex--
                rebuildEnvChips()
                rebuildCategoryChips()
                updateStatsBanner()
                renderCurrent()
                savePrefs()
                Toast.makeText(this, "문장이 삭제되었습니다.", Toast.LENGTH_SHORT).show()
            }
        }
        builder.show()
    }

    private fun showDeleteCustomMenu() {
        if (customItems.isEmpty()) {
            Toast.makeText(this, "삭제할 사용자 지정 문장이 없습니다.", Toast.LENGTH_SHORT).show()
            return
        }
        val cats = customItems.map { it.category }.distinct()
        val options = (cats.map { "세트 삭제: $it" } + "⚠️ 사용자 지정 전체 비우기").toTypedArray()
        AlertDialog.Builder(this)
            .setTitle("사용자 지정 삭제")
            .setItems(options) { _, which ->
                if (which < cats.size) {
                    confirmDeleteCustomCategory(cats[which])
                } else {
                    AlertDialog.Builder(this)
                        .setTitle("전체 비우기")
                        .setMessage("등록된 사용자 지정 문장 ${customItems.size}개를 모두 삭제할까요? (기본 문장은 유지됩니다)")
                        .setPositiveButton("삭제") { _, _ ->
                            customItems.clear()
                            saveCustomDataToLocal()
                            if (selectedEnv == ENV_CUSTOM) {
                                selectedCategory = "전체"
                                currentIndex = 0
                            }
                            rebuildEnvChips()
                            rebuildCategoryChips()
                            updateStatsBanner()
                            renderCurrent()
                            savePrefs()
                            Toast.makeText(this, "사용자 지정 목록을 비웠습니다.", Toast.LENGTH_SHORT).show()
                        }
                        .setNegativeButton("취소", null)
                        .show()
                }
            }.show()
    }

    private fun confirmDeleteCustomCategory(catName: String) {
        val count = customItems.count { it.category == catName }
        AlertDialog.Builder(this)
            .setTitle("세트 삭제")
            .setMessage("'$catName' 세트(${count}문장)를 삭제할까요?")
            .setPositiveButton("삭제") { _, _ ->
                customItems.removeAll { it.category == catName }
                saveCustomDataToLocal()
                selectedCategory = "전체"
                currentIndex = 0
                rebuildEnvChips()
                rebuildCategoryChips()
                updateStatsBanner()
                renderCurrent()
                savePrefs()
                Toast.makeText(this, "'$catName' 세트가 삭제되었습니다.", Toast.LENGTH_SHORT).show()
            }
            .setNegativeButton("취소", null)
            .show()
    }

    private fun showCustomPasteDialog() {
        val layout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(8), dp(16), dp(4))
        }
        val defaultName = "연습_${SimpleDateFormat("MMdd", Locale.US).format(Date())}"
        val etSetName = EditText(this).apply {
            hint = "세트 이름 (예: 기능안전_1205)"
            setText(defaultName)
            setTextColor(Color.WHITE)
            setHintTextColor(Color.parseColor("#6B7280"))
        }
        val etCsv = EditText(this).apply {
            hint = "한글,영어 또는 카테고리,한글,영어,팁 (엑셀 탭 복사도 지원)"
            minLines = 6
            setTextColor(Color.WHITE)
            setHintTextColor(Color.parseColor("#6B7280"))
        }
        layout.addView(etSetName)
        layout.addView(spaceV(8))
        layout.addView(etCsv)

        val scroll = ScrollView(this).apply { addView(layout) }
        AlertDialog.Builder(this)
            .setTitle("⭐ 사용자 지정 CSV 붙여넣기")
            .setView(scroll)
            .setPositiveButton("추가") { _, _ ->
                val setName = sanitizeTextField(etSetName.text.toString(), 80).ifBlank { defaultName }
                val parsed = parseCustomCsvLines(etCsv.text.toString().lines(), setName)
                if (parsed.isEmpty()) {
                    Toast.makeText(this, "추가할 수 있는 유효한 CSV 줄을 찾지 못했습니다.", Toast.LENGTH_SHORT).show()
                } else {
                    mergeCustomItems(parsed, preferredCategory = parsed.first().category)
                }
            }
            .setNegativeButton("취소", null)
            .show()
    }

    private fun decodeCsvBytesSmart(bytes: ByteArray): String {
        if (bytes.size >= 3 &&
            bytes[0] == 0xEF.toByte() &&
            bytes[1] == 0xBB.toByte() &&
            bytes[2] == 0xBF.toByte()
        ) {
            return String(bytes, 3, bytes.size - 3, Charsets.UTF_8)
        }
        return try {
            val decoder = Charsets.UTF_8.newDecoder()
                .onMalformedInput(CodingErrorAction.REPORT)
                .onUnmappableCharacter(CodingErrorAction.REPORT)
            decoder.decode(ByteBuffer.wrap(bytes)).toString()
        } catch (_: Exception) {
            try {
                String(bytes, Charset.forName("MS949"))
            } catch (_: Exception) {
                try {
                    String(bytes, Charset.forName("EUC-KR"))
                } catch (_: Exception) {
                    String(bytes, Charsets.UTF_8)
                }
            }
        }
    }

    private fun readBoundedBytes(stream: InputStream, maxBytes: Int): ByteArray? {
        val out = ByteArrayOutputStream()
        val buf = ByteArray(8192)
        var total = 0
        while (true) {
            val n = stream.read(buf)
            if (n <= 0) break
            total += n
            if (total > maxBytes) return null
            out.write(buf, 0, n)
        }
        return out.toByteArray()
    }

    private fun loadCustomCsvFromUri(uri: Uri) {
        val setName = extractFileNameWithoutExt(uri)
            .ifBlank { "세트_${SimpleDateFormat("MMdd_HHmm", Locale.US).format(Date())}" }
        try {
            contentResolver.openInputStream(uri)?.use { stream ->
                val rawBytes = readBoundedBytes(stream, maxBytes = 5 * 1024 * 1024)
                if (rawBytes == null) {
                    Toast.makeText(this, "CSV 파일 크기가 너무 큽니다 (최대 5MB).", Toast.LENGTH_LONG).show()
                    return
                }
                val text = decodeCsvBytesSmart(rawBytes)
                val parsed = parseCustomCsvLines(text.lines(), setName)
                if (parsed.isEmpty()) {
                    Toast.makeText(this, "CSV에서 읽을 수 있는 문장을 찾지 못했습니다.", Toast.LENGTH_LONG).show()
                    return
                }
                mergeCustomItems(parsed, preferredCategory = parsed.first().category)
            }
        } catch (_: Exception) {
            Toast.makeText(this, "CSV 파일을 읽는 중 오류가 발생했습니다. 파일 형식을 확인해 주세요.", Toast.LENGTH_SHORT).show()
        }
    }

    private fun mergeCustomItems(parsed: List<DialogueItem>, preferredCategory: String) {
        val existingKeys = customItems.map { "${it.category}|${it.en.lowercase(Locale.US).trim()}" }.toMutableSet()
        var addedCount = 0
        var skippedCount = 0
        var cappedCount = 0
        for (item in parsed) {
            if (customItems.size >= MAX_CUSTOM_TOTAL_ROWS) {
                cappedCount++
                continue
            }
            val dupKey = "${item.category}|${item.en.lowercase(Locale.US).trim()}"
            if (dupKey in existingKeys) {
                skippedCount++
            } else {
                existingKeys.add(dupKey)
                customItems.add(item)
                addedCount++
            }
        }
        saveCustomDataToLocal()
        selectedEnv = ENV_CUSTOM
        selectedCategory = preferredCategory
        currentIndex = 0
        dialogueFinishedFlag = false
        resetFeedbackPanels()
        rebuildEnvChips()
        rebuildCategoryChips()
        updateModeButtonUi()
        updateVoiceButtonLabel()
        updateStatsBanner()
        renderCurrent()
        savePrefs()

        val msg = when {
            cappedCount > 0 -> "새 문장 ${addedCount}개 추가됨 (최대 ${MAX_CUSTOM_TOTAL_ROWS}문장 제한으로 ${cappedCount}개 생략)"
            skippedCount > 0 -> "새 문장 ${addedCount}개 추가됨 (중복 ${skippedCount}개 건너뜀)"
            else -> "사용자 지정 ${addedCount}개 문장 등록 완료!"
        }
        Toast.makeText(this, msg, Toast.LENGTH_SHORT).show()
    }

    private fun extractFileNameWithoutExt(uri: Uri): String {
        var name = ""
        try {
            contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
                if (cursor.moveToFirst()) {
                    val idx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    if (idx >= 0) name = cursor.getString(idx).orEmpty()
                }
            }
        } catch (_: Exception) {}
        if (name.isBlank()) {
            name = uri.lastPathSegment?.substringAfterLast('/').orEmpty()
        }
        return sanitizeTextField(name.substringBeforeLast('.'), 80)
    }

    private fun saveCsvToUri(uri: Uri, isCustom: Boolean) {
        val list = if (isCustom) customItems else defaultItems
        try {
            contentResolver.openOutputStream(uri)?.use { stream ->
                val bom = byteArrayOf(0xEF.toByte(), 0xBB.toByte(), 0xBF.toByte())
                stream.write(bom)
                stream.write(buildCsvText(list, sanitizeForExcel = true).toByteArray(Charsets.UTF_8))
                Toast.makeText(this, "CSV 내보내기 완료 (${list.size}문장)", Toast.LENGTH_SHORT).show()
            }
        } catch (_: Exception) {
            Toast.makeText(this, "CSV 파일을 저장하는 중 오류가 발생했습니다. 저장 공간을 확인해 주세요.", Toast.LENGTH_SHORT).show()
        }
    }

    private fun loadInitialData() {
        val bundled = try {
            readDefaultCsvFromAssets()
        } catch (_: Exception) {
            emptyList()
        }
        val defaultLocal = File(filesDir, "user_dialogues.csv")
        if (defaultLocal.exists()) {
            try {
                val saved = parseDefaultCsvLines(defaultLocal.readLines(Charsets.UTF_8))
                defaultItems.addAll(saved)
                val existingKeys = defaultItems.map { itemKey(it) }.toHashSet()
                var newlyMerged = 0
                for (bItem in bundled) {
                    if (itemKey(bItem) !in existingKeys) {
                        defaultItems.add(bItem)
                        existingKeys.add(itemKey(bItem))
                        newlyMerged++
                    }
                }
                if (newlyMerged > 0) saveDefaultDataToLocal()
            } catch (_: Exception) {
                defaultItems.clear()
            }
        }
        if (defaultItems.isEmpty() && bundled.isNotEmpty()) {
            defaultItems.addAll(bundled)
            saveDefaultDataToLocal()
        }

        val customLocal = File(filesDir, "custom_sentences.csv")
        if (customLocal.exists()) {
            try {
                customItems.addAll(parseCustomCsvLines(customLocal.readLines(Charsets.UTF_8), "사용자 지정"))
            } catch (_: Exception) {}
        }
    }

    private fun readDefaultCsvFromAssets(): List<DialogueItem> =
        assets.open("starter_sentences.csv").bufferedReader(Charsets.UTF_8).use {
            parseDefaultCsvLines(it.readLines())
        }

    private fun atomicWriteUtf8(target: File, text: String) {
        try {
            val tmp = File(target.parentFile, "${target.name}.tmp")
            tmp.writeText(text, Charsets.UTF_8)
            if (!tmp.renameTo(target)) {
                target.writeText(text, Charsets.UTF_8)
                tmp.delete()
            }
        } catch (_: Exception) {
            try {
                target.writeText(text, Charsets.UTF_8)
            } catch (_: Exception) {}
        }
    }

    private fun saveDefaultDataToLocal() {
        atomicWriteUtf8(File(filesDir, "user_dialogues.csv"), buildCsvText(defaultItems))
    }

    private fun saveCustomDataToLocal() {
        atomicWriteUtf8(File(filesDir, "custom_sentences.csv"), buildCsvText(customItems))
    }

    private fun buildCsvText(items: List<DialogueItem>, sanitizeForExcel: Boolean = false): String {
        val sb = StringBuilder("Env,Category,Speaker,KR,EN,Tip,Bookmarked\n")
        items.forEach {
            sb.append(
                "\"${escCsvCell(it.env, sanitizeForExcel)}\"," +
                    "\"${escCsvCell(it.category, sanitizeForExcel)}\"," +
                    "\"${escCsvCell(it.speaker, sanitizeForExcel)}\"," +
                    "\"${escCsvCell(it.kr, sanitizeForExcel)}\"," +
                    "\"${escCsvCell(it.en, sanitizeForExcel)}\"," +
                    "\"${escCsvCell(it.tip, sanitizeForExcel)}\"," +
                    "${it.bookmarked}\n"
            )
        }
        return sb.toString()
    }

    // 외부 엑셀 내보내기 시 수식 인젝션(=, +, -, @, TAB, CR) 방어 (CWE-1236)
    private fun escCsvCell(raw: String, sanitizeForExcel: Boolean): String {
        val safe = if (sanitizeForExcel) {
            val trimmedStart = raw.trimStart(' ')
            val first = trimmedStart.firstOrNull()
            if (first != null && first in charArrayOf('=', '+', '-', '@', '\t', '\r')) {
                "'$raw"
            } else {
                raw
            }
        } else {
            raw
        }
        return esc(safe)
    }

    // 제어 문자 및 Unicode BiDi 스푸핑 문자 제거 + 길이 제한
    private fun sanitizeTextField(raw: String, maxLen: Int): String {
        val sb = StringBuilder(min(raw.length, maxLen))
        for (ch in raw) {
            if (sb.length >= maxLen) break
            val code = ch.code
            val isControl = (code in 0x00..0x1F && ch != ' ') || code == 0x7F
            val isBidi = code in 0x202A..0x202E || code in 0x2066..0x2069 || code == 0x200E || code == 0x200F
            if (ch == '\n' || ch == '\r' || ch == '\t') {
                sb.append(' ')
            } else if (!isControl && !isBidi) {
                sb.append(ch)
            }
        }
        return sb.toString().trim()
    }

    private fun parseDefaultCsvLines(lines: List<String>): List<DialogueItem> {
        val out = mutableListOf<DialogueItem>()
        var seenFirstNonBlank = false
        lines.forEach { raw ->
            val cleanLine = raw.removePrefix("\uFEFF")
            if (cleanLine.isBlank()) return@forEach
            val cols = splitCsvRow(cleanLine)
            if (!seenFirstNonBlank) {
                seenFirstNonBlank = true
                if (isHeaderRow(cols)) return@forEach
            }
            if (cols.size >= 5) {
                out.add(
                    DialogueItem(
                        env = cols[0].ifBlank { "기타" },
                        category = cols[1].ifBlank { "일반" },
                        speaker = cols[2].ifBlank { "Me" },
                        kr = cols[3],
                        en = cols[4],
                        tip = cols.getOrElse(5) { "" },
                        bookmarked = cols.getOrElse(6) { "false" }.equals("true", ignoreCase = true)
                    )
                )
            }
        }
        return out
    }

    private fun parseCustomCsvLines(lines: List<String>, defaultSetName: String): List<DialogueItem> {
        val out = mutableListOf<DialogueItem>()
        val safeDefaultSet = sanitizeTextField(defaultSetName, 80).ifBlank { "사용자 지정" }
        var seenFirstNonBlank = false
        for (raw in lines) {
            if (out.size >= MAX_CUSTOM_IMPORT_ROWS) break
            val cleanLine = raw.removePrefix("\uFEFF")
                .replace('“', '"')
                .replace('”', '"')
            if (cleanLine.isBlank()) continue
            val cols = if ('\t' in cleanLine) {
                cleanLine.split('\t').map { it.trim().trim('"') }
            } else {
                splitCsvRow(cleanLine)
            }
            if (!seenFirstNonBlank) {
                seenFirstNonBlank = true
                if (isHeaderRow(cols)) continue
            }

            when {
                cols.size >= 5 -> {
                    val cat = sanitizeTextField(cols[1], 80).ifBlank { safeDefaultSet }
                    val kr = sanitizeTextField(cols[3], 500)
                    val en = sanitizeTextField(cols[4], 500)
                    val tip = sanitizeTextField(cols.getOrElse(5) { "" }, 500)
                    if (kr.isNotBlank() && en.isNotBlank()) {
                        out.add(
                            DialogueItem(
                                env = ENV_CUSTOM,
                                category = cat,
                                speaker = "Me",
                                kr = kr,
                                en = en,
                                tip = tip,
                                bookmarked = cols.getOrElse(6) { "false" }.equals("true", ignoreCase = true)
                            )
                        )
                    }
                }
                cols.size == 4 -> {
                    val cat = sanitizeTextField(cols[0], 80).ifBlank { safeDefaultSet }
                    val kr = sanitizeTextField(cols[1], 500)
                    val en = sanitizeTextField(cols[2], 500)
                    val tip = sanitizeTextField(cols[3], 500)
                    if (kr.isNotBlank() && en.isNotBlank()) {
                        out.add(
                            DialogueItem(
                                env = ENV_CUSTOM,
                                category = cat,
                                speaker = "Me",
                                kr = kr,
                                en = en,
                                tip = tip
                            )
                        )
                    }
                }
                cols.size == 3 -> {
                    val col1LooksEnglish = looksLikeEnglishSentence(cols[1])
                    val col2LooksEnglish = looksLikeEnglishSentence(cols[2])
                    if (col1LooksEnglish && !col2LooksEnglish) {
                        val kr = sanitizeTextField(cols[0], 500)
                        val en = sanitizeTextField(cols[1], 500)
                        val tip = sanitizeTextField(cols[2], 500)
                        if (kr.isNotBlank() && en.isNotBlank()) {
                            out.add(
                                DialogueItem(
                                    env = ENV_CUSTOM,
                                    category = safeDefaultSet,
                                    speaker = "Me",
                                    kr = kr,
                                    en = en,
                                    tip = tip
                                )
                            )
                        }
                    } else {
                        val cat = sanitizeTextField(cols[0], 80).ifBlank { safeDefaultSet }
                        val kr = sanitizeTextField(cols[1], 500)
                        val en = sanitizeTextField(cols[2], 500)
                        if (kr.isNotBlank() && en.isNotBlank()) {
                            out.add(
                                DialogueItem(
                                    env = ENV_CUSTOM,
                                    category = cat,
                                    speaker = "Me",
                                    kr = kr,
                                    en = en,
                                    tip = ""
                                )
                            )
                        }
                    }
                }
                cols.size == 2 -> {
                    val swap = looksLikeEnglishSentence(cols[0]) && !looksLikeEnglishSentence(cols[1])
                    val kr = sanitizeTextField(if (swap) cols[1] else cols[0], 500)
                    val en = sanitizeTextField(if (swap) cols[0] else cols[1], 500)
                    if (kr.isNotBlank() && en.isNotBlank()) {
                        out.add(
                            DialogueItem(
                                env = ENV_CUSTOM,
                                category = safeDefaultSet,
                                speaker = "Me",
                                kr = kr,
                                en = en,
                                tip = ""
                            )
                        )
                    }
                }
            }
        }
        return out
    }

    private fun isHeaderRow(cols: List<String>): Boolean {
        val first = cols.firstOrNull()?.lowercase(Locale.US)?.trim().orEmpty()
        val second = cols.getOrNull(1)?.lowercase(Locale.US)?.trim().orEmpty()
        val headerKeywords = setOf(
            "env", "category", "speaker", "kr", "en", "korean", "english",
            "prompt_kr", "target_en", "한글", "한국어", "영어", "카테고리", "상황", "환경", "번호", "no"
        )
        return first in headerKeywords || (second in headerKeywords && first.length <= 12)
    }

    private fun looksLikeEnglishSentence(s: String): Boolean {
        val latinCount = s.count { it in 'A'..'Z' || it in 'a'..'z' }
        val hangulCount = s.count { it in '\uAC00'..'\uD7A3' }
        return latinCount >= 3 && latinCount > hangulCount
    }

    private fun splitCsvRow(line: String): List<String> {
        val res = mutableListOf<String>()
        val cur = StringBuilder()
        var inQuotes = false
        var i = 0
        while (i < line.length) {
            val ch = line[i]
            when {
                ch == '"' && inQuotes && i + 1 < line.length && line[i + 1] == '"' -> {
                    cur.append('"')
                    i++
                }
                ch == '"' -> inQuotes = !inQuotes
                ch == ',' && !inQuotes -> {
                    res.add(cur.toString().trim())
                    cur.clear()
                }
                else -> cur.append(ch)
            }
            i++
        }
        res.add(cur.toString().trim())
        return res
    }

    private fun esc(s: String) = s.replace("\"", "\"\"")

    private fun loadPrefs() {
        val p = getSharedPreferences("speak_prefs_v3", Context.MODE_PRIVATE)
        isTikiTakaMode = p.getBoolean("isTikiTakaMode", true)
        tikiTakaPassThreshold = p.getInt("tikiTakaPassThreshold", 70).coerceIn(60, 80)
        autoMicAfterPartner = p.getBoolean("autoMicAfterPartner", false)
        isLargeFont = p.getBoolean("isLargeFont", false)
        speechRate = p.getFloat("speechRate", 1.0f)
        partnerVoiceSlot = p.getInt("partnerVoiceSlot", VOICE_FEMALE).coerceIn(VOICE_FEMALE, VOICE_CUSTOM_4)
        voice3Id = sanitizeTextField(p.getString("voice3Id", "").orEmpty(), 120)
        voice3Label = sanitizeTextField(p.getString("voice3Label", "").orEmpty(), 60)
        voice4Id = sanitizeTextField(p.getString("voice4Id", "").orEmpty(), 120)
        voice4Label = sanitizeTextField(p.getString("voice4Label", "").orEmpty(), 60)
        exampleVoiceMode = p.getInt("exampleVoiceMode", EXAMPLE_VOICE_AUTO).coerceIn(EXAMPLE_VOICE_AUTO, VOICE_MALE)
        defaultBgIndex = p.getInt("defaultBgIndex", 0).coerceIn(0, ThemeRegistry.defaultBackgroundPresets.lastIndex)
        forceDefaultBg = p.getBoolean("forceDefaultBg", false)
        hideEnglish = p.getBoolean("hideEnglish", false)
        selectedEnv = p.getString("selectedEnv", ENV_ALL) ?: ENV_ALL
        selectedCategory = p.getString("selectedCategory", "전체") ?: "전체"
        currentIndex = p.getInt("currentIndex", 0)
        todayDateStr = p.getString("todayDateStr", "").orEmpty()
        todayPracticeCount = p.getInt("todayPracticeCount", 0)
        todayScoreSum = p.getInt("todayScoreSum", 0)
        weakSet.clear()
        weakSet.addAll(p.getStringSet("weakSet", emptySet()).orEmpty())
    }

    private fun savePrefs() {
        getSharedPreferences("speak_prefs_v3", Context.MODE_PRIVATE).edit()
            .putBoolean("isTikiTakaMode", isTikiTakaMode)
            .putInt("tikiTakaPassThreshold", tikiTakaPassThreshold)
            .putBoolean("autoMicAfterPartner", autoMicAfterPartner)
            .putBoolean("isLargeFont", isLargeFont)
            .putFloat("speechRate", speechRate)
            .putInt("partnerVoiceSlot", partnerVoiceSlot)
            .putString("voice3Id", voice3Id)
            .putString("voice3Label", voice3Label)
            .putString("voice4Id", voice4Id)
            .putString("voice4Label", voice4Label)
            .putInt("exampleVoiceMode", exampleVoiceMode)
            .putInt("defaultBgIndex", defaultBgIndex)
            .putBoolean("forceDefaultBg", forceDefaultBg)
            .putBoolean("hideEnglish", hideEnglish)
            .putString("selectedEnv", selectedEnv)
            .putString("selectedCategory", selectedCategory)
            .putInt("currentIndex", currentIndex)
            .putString("todayDateStr", todayDateStr)
            .putInt("todayPracticeCount", todayPracticeCount)
            .putInt("todayScoreSum", todayScoreSum)
            .putStringSet("weakSet", weakSet.toSet())
            .apply()
    }

    private fun hasMicPermission(): Boolean =
        ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED

    private fun makeSmallChip(label: String, onClick: () -> Unit): Button =
        Button(this).apply {
            text = label
            setTextColor(Color.WHITE)
            textSize = 11.5f
            isAllCaps = false
            background = roundedBg("#CC262B34")
            setPadding(dp(9), dp(4), dp(9), dp(4))
            minHeight = 0
            minimumHeight = 0
            minWidth = 0
            minimumWidth = 0
            setOnClickListener { onClick() }
        }

    private fun makeThemedCategoryChip(
        label: String,
        active: Boolean,
        activeColor: Int,
        inactiveColor: Int,
        borderColor: Int,
        onClick: () -> Unit
    ): Button =
        Button(this).apply {
            text = label
            setTextColor(if (active) Color.WHITE else Color.parseColor("#E2E8F0"))
            textSize = 12f
            isAllCaps = false
            setTypeface(null, if (active) Typeface.BOLD else Typeface.NORMAL)
            background = if (active) {
                borderedBg(activeColor, Color.parseColor("#80FFFFFF"), 9)
            } else {
                borderedBg(inactiveColor, borderColor, 9)
            }
            setPadding(dp(11), dp(5), dp(11), dp(5))
            minHeight = 0
            minimumHeight = 0
            minWidth = 0
            minimumWidth = 0
            setOnClickListener { onClick() }
        }

    private fun makeActionBtn(label: String, hexColor: String, weight: Float, onClick: () -> Unit): Button =
        Button(this).apply {
            text = label
            setTextColor(Color.WHITE)
            textSize = 11.5f
            isAllCaps = false
            background = roundedBg(hexColor)
            layoutParams = LinearLayout.LayoutParams(0, dp(40), weight)
            setPadding(dp(2), 0, dp(2), 0)
            setOnClickListener { onClick() }
        }

    private fun roundedBg(hexColor: String) = roundedBgInt(Color.parseColor(hexColor))

    private fun roundedBgInt(colorInt: Int) = GradientDrawable().apply {
        setColor(colorInt)
        cornerRadius = dp(8).toFloat()
    }

    private fun borderedBg(fillColor: Int, strokeColor: Int, radiusDp: Int) = GradientDrawable().apply {
        setColor(fillColor)
        cornerRadius = dp(radiusDp).toFloat()
        setStroke(dp(1), strokeColor)
    }

    private fun dp(v: Int): Int = (v * resources.displayMetrics.density).toInt()
    private fun space(wDp: Int) = View(this).apply { layoutParams = LinearLayout.LayoutParams(dp(wDp), 1) }
    private fun spaceV(hDp: Int) = View(this).apply { layoutParams = LinearLayout.LayoutParams(1, dp(hDp)) }

    override fun onResume() {
        super.onResume()
        if (needsTtsReloadOnResume) {
            needsTtsReloadOnResume = false
            reinitializeTts(notifyUser = true)
        }
    }

    override fun onPause() {
        super.onPause()
        stopAllAudio(keepRecording = false)
        savePrefs()
    }

    private fun cleanupTempAudioFiles() {
        try {
            if (userWavFile.exists()) userWavFile.delete()
        } catch (_: Exception) {}
        try {
            if (refWavFile.exists()) refWavFile.delete()
        } catch (_: Exception) {}
    }

    override fun onDestroy() {
        ttsGeneration++
        try { activeVoicePickerDialog?.dismiss() } catch (_: Exception) {}
        try { activeSettingsDialog?.dismiss() } catch (_: Exception) {}
        activeVoicePickerDialog = null
        activeSettingsDialog = null
        activeVoicePickerRefresh = null
        activeSettingsVoiceRefresh = null
        stopAllAudio(keepRecording = false)
        cleanupTempAudioFiles()
        try { tts?.shutdown() } catch (_: Exception) {}
        try { speechRecognizer?.destroy() } catch (_: Exception) {}
        super.onDestroy()
    }
}
