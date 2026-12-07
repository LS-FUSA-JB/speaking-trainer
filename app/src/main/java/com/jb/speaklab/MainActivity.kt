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
import android.text.TextUtils
import android.text.TextWatcher
import android.text.method.LinkMovementMethod
import android.text.style.ClickableSpan
import android.text.style.ForegroundColorSpan
import android.util.TypedValue
import android.view.Gravity
import android.view.MotionEvent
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
    val speaker: String,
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

enum class AppScreen {
    HOME,
    SUBCATS,
    FOCUS_LIST,
    PRACTICE
}

class PitchGraphView(context: Context) : View(context) {
    private var refContour: List<Float?> = emptyList()
    private var userContour: List<Float?> = emptyList()

    private val density = resources.displayMetrics.density
    private fun dpF(v: Float): Float = v * density
    private fun spF(v: Float): Float = TypedValue.applyDimension(
        TypedValue.COMPLEX_UNIT_SP, v, resources.displayMetrics
    )

    private val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = dpF(1f) }
    private val gridPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = dpF(0.8f)
        pathEffect = DashPathEffect(floatArrayOf(dpF(4f), dpF(4f)), 0f)
    }
    private val refPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#2563EB")
        style = Paint.Style.STROKE
        strokeWidth = dpF(2.2f)
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }
    private val userPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#059669")
        style = Paint.Style.STROKE
        strokeWidth = dpF(2.6f)
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }
    private val labelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { textSize = spF(10.5f) }
    private var hintTextColor = Color.parseColor("#6B7280")

    fun applyTheme(theme: AppTheme) {
        bgPaint.color = theme.surfaceMuted
        borderPaint.color = theme.divider
        gridPaint.color = theme.divider
        refPaint.color = theme.accent
        userPaint.color = theme.success
        hintTextColor = theme.textSecondary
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

        val radius = dpF(12f)
        val padL = dpF(12f)
        val padR = dpF(12f)
        val padT = dpF(24f)
        val padB = dpF(12f)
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

        val legendY = dpF(15f)
        val refLabel = "━ 원어민"
        labelPaint.color = refPaint.color
        canvas.drawText(refLabel, padL, legendY, labelPaint)
        val refLabelW = labelPaint.measureText(refLabel)
        labelPaint.color = userPaint.color
        canvas.drawText("━ 내 억양", padL + refLabelW + dpF(14f), legendY, labelPaint)

        if (refContour.isEmpty() && userContour.isEmpty()) {
            labelPaint.color = hintTextColor
            canvas.drawText("녹음 후 원어민과 내 억양 곡선이 여기에 표시됩니다.", padL, midY + dpF(4f), labelPaint)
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
            if (st == null) { started = false; continue }
            val clamped = st.coerceIn(-maxSemitone, maxSemitone)
            val normY = 0.5f - (clamped / (2f * maxSemitone))
            val x = padL + (i.toFloat() / (data.size - 1)) * plotW
            val y = padT + normY * plotH
            if (!started) { path.moveTo(x, y); started = true } else path.lineTo(x, y)
        }
        canvas.drawPath(path, paint)
    }
}

class MainActivity : AppCompatActivity(), TextToSpeech.OnInitListener {

    companion object {
        private const val ENV_ALL = "전체"
        private const val ENV_CUSTOM = "사용자 지정"
        private const val VOICE_FEMALE = 1
        private const val VOICE_MALE = 2
        private const val VOICE_CUSTOM_3 = 3
        private const val VOICE_CUSTOM_4 = 4
        private const val EXAMPLE_VOICE_AUTO = 0

        private const val STT_MODE_PTT = 0     // 꾹 눌러서 말하기 (기본)
        private const val STT_MODE_MANUAL = 1  // 여유 모드 (시작/완료)
        private const val STT_MODE_AUTO = 2    // 자동 종료

        private const val TAB_LEARN = 0
        private const val TAB_REVIEW = 1
        private const val TAB_MY_DATA = 2

        private const val MAX_CUSTOM_IMPORT_ROWS = 3000
        private const val MAX_CUSTOM_TOTAL_ROWS = 5000
        private const val MAX_WRONG_WORDS = 500
        private const val MAX_WAV_BYTES = 10L * 1024L * 1024L
        private const val MAX_STT_SEGMENTS = 8
        private const val MAX_STT_SESSION_MS = 45_000L
    }

    private val defaultItems = mutableListOf<DialogueItem>()
    private val customItems = mutableListOf<DialogueItem>()
    private val weakSet = mutableSetOf<String>()
    private val wrongWords = mutableListOf<String>()

    // Navigation state
    private var currentScreen = AppScreen.HOME
    private var activeHomeTab = TAB_LEARN
    private var browsingEnv = ENV_ALL
    private var selectedEnv = ENV_ALL
    private var selectedCategory = "전체"
    private var searchQuery = ""
    private var showHomeSearch = false
    private var bookmarkOnly = false
    private var weakOnly = false
    private var currentIndex = 0
    private var exportCustomMode = true

    // Settings (persisted)
    private var appThemeIndex = 0               // 0: 클린 라이트(기본), 1: 퓨어 다크, 2: 웜 오프화이트
    private var isTikiTakaMode = true
    private var isRoleSwapped = false
    private var sttInputMode = STT_MODE_PTT
    private var tikiTakaPassThreshold = 70
    private var autoMicAfterPartner = false
    private var isLargeFont = false
    private var speechRate = 1.0f
    private var partnerVoiceSlot = VOICE_FEMALE
    private var voice3Id = ""
    private var voice3Label = ""
    private var voice4Id = ""
    private var voice4Label = ""
    private var exampleVoiceMode = EXAMPLE_VOICE_AUTO
    private var hideEnglish = false

    private val uiTheme: AppTheme
        get() = ThemeRegistry.get(appThemeIndex)

    // Runtime states
    private var isShadowing = false
    private var isHandsFree = false
    @Volatile private var isRecording = false
    private var isSttListening = false
    private var isPttHolding = false
    private var pttPressStartMs = 0L
    private var isPartnerSpeaking = false
    private var dialogueFinishedFlag = false
    private var revealTemp = false
    private var resultCardVisible = false
    private var recordedItemKey: String? = null
    private var pendingMicAction: String? = null
    private var pendingPartnerSpeak = false
    private val pitchJobCounter = AtomicInteger(0)

    // Continuous STT state
    private val accumulatedTopChunks = mutableListOf<String>()
    private val accumulatedAllCandidates = mutableListOf<String>()
    private var lastPartialText = ""
    private var sttSessionStartMs = 0L
    private var sttSegmentCount = 0
    private var sttFinishRequested = false
    private var sttRestartRunnable: Runnable? = null
    private var sttFinishFallbackRunnable: Runnable? = null

    // Wrong Words drill state
    private var activeWrongWordsDialog: AlertDialog? = null
    private var activeWrongWordsRefresh: (() -> Unit)? = null
    private var activeWrongWordBannerUpdate: ((String) -> Unit)? = null
    private var drillTargetWord: String? = null
    private val passedDrillWords = mutableSetOf<String>()
    private var isWrongWordLooping = false
    private var wrongWordLoopIndex = 0
    private var wrongWordLoopRunnable: Runnable? = null

    // Pitch Dialog references (kept cleanly outside Practice screen!)
    private var activePitchDialog: AlertDialog? = null
    private var activePitchGraphView: PitchGraphView? = null
    private var activePitchSummaryView: TextView? = null
    private var activePitchRecBtn: Button? = null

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
    private var lastBackPressMs = 0L

    // ==================== ROOT SCREEN CONTAINERS ====================
    private lateinit var rootFrame: FrameLayout

    // Screen 1: Home Shell (Top Bar + Scroll Body + Bottom 3-Tab Bar)
    private lateinit var homeRoot: LinearLayout
    private lateinit var homeTopBar: LinearLayout
    private lateinit var tvHomeHeaderTitle: TextView
    private lateinit var btnHomeSearchToggle: ImageView
    private lateinit var btnHomeSettings: ImageView
    private lateinit var homeSearchWrap: LinearLayout
    private lateinit var etHomeSearch: EditText
    private lateinit var homeScroll: ScrollView
    private lateinit var homeBody: LinearLayout
    private lateinit var homeBottomDivider: View
    private lateinit var homeBottomNav: LinearLayout
    private val tabIcons = mutableListOf<ImageView>()
    private val tabLabels = mutableListOf<TextView>()

    // Screen 2: Subcategory Picker
    private lateinit var subcatRoot: LinearLayout
    private lateinit var subcatTopBar: LinearLayout
    private lateinit var btnSubcatBack: ImageView
    private lateinit var tvSubcatTitle: TextView
    private lateinit var btnSubcatSettings: ImageView
    private lateinit var subcatScroll: ScrollView
    private lateinit var subcatBody: LinearLayout

    // Screen 3: Full-Screen Bilingual Focus List
    private lateinit var focusListRoot: LinearLayout
    private lateinit var focusTopBar: LinearLayout
    private lateinit var btnFocusBack: ImageView
    private lateinit var tvFocusTitle: TextView
    private lateinit var tvFocusCount: TextView
    private lateinit var btnFocusSettings: ImageView
    private lateinit var focusScroll: ScrollView
    private lateinit var focusBody: LinearLayout

    // Screen 4: Scroll-Free 1-Screen Practice View (Speak / ELSA style)
    private lateinit var practiceRoot: LinearLayout
    private lateinit var practiceTopBar: LinearLayout
    private lateinit var btnPracticeBack: ImageView
    private lateinit var tvPracticeTitle: TextView
    private lateinit var tvPracticeProgressText: TextView
    private lateinit var btnPracticeMore: ImageView
    private lateinit var btnPracticeSettings: ImageView
    private lateinit var progressTrack: FrameLayout
    private lateinit var progressFill: View

    private lateinit var practiceCenterScroll: ScrollView
    private lateinit var practiceStage: LinearLayout
    private lateinit var tvModePill: TextView
    private lateinit var partnerBubbleCard: LinearLayout
    private lateinit var tvPartnerMeta: TextView
    private lateinit var btnPartnerPlay: ImageView
    private lateinit var tvPartnerEn: TextView
    private lateinit var tvPartnerKr: TextView

    private lateinit var mainCard: LinearLayout
    private lateinit var tvCardBadge: TextView
    private lateinit var btnCardHideEn: ImageView
    private lateinit var btnCardBookmark: ImageView
    private lateinit var tvCardKr: TextView
    private lateinit var tvCardEn: TextView
    private lateinit var tvCardTip: TextView

    // On-demand Bottom Result / Live Transcript Sheet (hidden when idle!)
    private lateinit var resultSheetCard: LinearLayout
    private lateinit var tvResultHeader: TextView
    private lateinit var btnResultClose: ImageView
    private lateinit var tvResultBody: TextView

    // Pinned Bottom Control Dock
    private lateinit var practiceDockDivider: View
    private lateinit var practiceDock: LinearLayout
    private lateinit var dockPttRow: LinearLayout
    private lateinit var btnDockPrev: ImageView
    private lateinit var btnDockSpeakerWrap: FrameLayout
    private lateinit var ivDockSpeaker: ImageView
    private lateinit var btnDockMicWrap: FrameLayout
    private lateinit var ivDockMic: ImageView
    private lateinit var btnDockSpeed: TextView
    private lateinit var btnDockNext: ImageView
    private lateinit var dockManualActiveRow: LinearLayout
    private lateinit var btnManualFinish: Button
    private lateinit var btnManualCancel: Button
    private lateinit var tvDockCaption: TextView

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
                "STT" -> {
                    if (sttInputMode == STT_MODE_PTT) {
                        Toast.makeText(this, "마이크 권한이 허용되었습니다. 버튼을 꾹 누른 채로 말씀하세요.", Toast.LENGTH_SHORT).show()
                    } else {
                        startSttSession(fromPtt = false)
                    }
                }
                "DRILL" -> drillTargetWord?.let { startSingleWordDrillStt(it) }
            }
        } else {
            if (!shouldShowRequestPermissionRationale(Manifest.permission.RECORD_AUDIO)) {
                dialogBuilder()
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

    private val importCustomCsvLauncher = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        uri?.let { loadCustomCsvFromUri(it) }
    }

    private val exportCsvLauncher = registerForActivityResult(ActivityResultContracts.CreateDocument("text/csv")) { uri: Uri? ->
        uri?.let { saveCsvToUri(it, exportCustomMode) }
    }

    private fun dialogBuilder(): AlertDialog.Builder {
        val styleRes = if (uiTheme.isDark) {
            androidx.appcompat.R.style.Theme_AppCompat_Dialog_Alert
        } else {
            androidx.appcompat.R.style.Theme_AppCompat_Light_Dialog_Alert
        }
        return AlertDialog.Builder(this, styleRes)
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

    private fun isAiPartnerTurn(item: DialogueItem): Boolean {
        if (selectedEnv == ENV_CUSTOM) return false
        val origIsPartner = item.speaker.equals("Partner", ignoreCase = true)
        return if (isRoleSwapped) !origIsPartner else origIsPartner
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

    private fun partnerVoiceDisplayLabel(slot: Int): String = when (slot) {
        VOICE_MALE -> "음성 2 · 남성"
        VOICE_CUSTOM_3 -> if (isCustomSlotInstalled(VOICE_CUSTOM_3)) "음성 3 · ${voice3Label.ifBlank { "지정" }}" else "음성 1 · 여성"
        VOICE_CUSTOM_4 -> if (isCustomSlotInstalled(VOICE_CUSTOM_4)) "음성 4 · ${voice4Label.ifBlank { "지정" }}" else "음성 1 · 여성"
        else -> "음성 1 · 여성"
    }

    private fun isEffectivePartnerVoiceFemale(): Boolean {
        return when (effectivePartnerVoiceSlot()) {
            VOICE_FEMALE -> true
            VOICE_MALE -> false
            VOICE_CUSTOM_3 -> offlineVoiceById[voice3Id]?.let { detectVoiceGender(it) != "남성" } ?: !voice3Label.contains("남성")
            VOICE_CUSTOM_4 -> offlineVoiceById[voice4Id]?.let { detectVoiceGender(it) != "남성" } ?: !voice4Label.contains("남성")
            else -> true
        }
    }

    private fun effectiveExampleVoiceSlot(): Int = when (exampleVoiceMode) {
        VOICE_FEMALE -> VOICE_FEMALE
        VOICE_MALE -> VOICE_MALE
        else -> if (isEffectivePartnerVoiceFemale()) VOICE_MALE else VOICE_FEMALE
    }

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
        loadPrefs()
        loadInitialData()
        validateRestoredSelection()
        setupUi()
        setupBackPressHandler()
        initTtsEngine(notifyUser = false)
        initSpeechRecognizer()
        showScreen(AppScreen.HOME)
    }

    private fun setupBackPressHandler() {
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                if (isRecording || isSttListening || isShadowing || isHandsFree || isPartnerSpeaking) {
                    stopAllAudio(keepRecording = false)
                    if (currentScreen == AppScreen.PRACTICE) renderPractice()
                    Toast.makeText(this@MainActivity, "재생/녹음을 중지했습니다.", Toast.LENGTH_SHORT).show()
                    return
                }
                when (currentScreen) {
                    AppScreen.PRACTICE -> navigateBackFromPractice()
                    AppScreen.FOCUS_LIST -> navigateBackFromFocusList()
                    AppScreen.SUBCATS -> showScreen(AppScreen.HOME)
                    AppScreen.HOME -> {
                        if (showHomeSearch) {
                            showHomeSearch = false
                            searchQuery = ""
                            etHomeSearch.setText("")
                            renderHome()
                            return
                        }
                        if (activeHomeTab != TAB_LEARN) {
                            activeHomeTab = TAB_LEARN
                            renderHome()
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
                }
            }
        })
    }

    private fun validateRestoredSelection() {
        val validEnvs = setOf(ENV_ALL, ENV_CUSTOM) + defaultItems.map { it.env }
        if (selectedEnv !in validEnvs) {
            selectedEnv = ENV_ALL; selectedCategory = "전체"; currentIndex = 0; return
        }
        val validCats = if (selectedEnv == ENV_CUSTOM) {
            setOf("전체") + customItems.map { it.category }
        } else {
            val base = if (selectedEnv == ENV_ALL) defaultItems else defaultItems.filter { it.env == selectedEnv }
            setOf("전체") + base.map { it.category }
        }
        if (selectedCategory !in validCats) { selectedCategory = "전체"; currentIndex = 0 }
    }

    // ==================== COMMERCIAL-GRADE 4-SCREEN UI ====================
    private fun setupUi() {
        rootFrame = FrameLayout(this)

        buildHomeScreen()
        buildSubcatScreen()
        buildFocusListScreen()
        buildPracticeScreen()

        rootFrame.addView(homeRoot)
        rootFrame.addView(subcatRoot)
        rootFrame.addView(focusListRoot)
        rootFrame.addView(practiceRoot)

        ViewCompat.setOnApplyWindowInsetsListener(rootFrame) { _, insets ->
            val sysBars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            homeRoot.setPadding(sysBars.left, sysBars.top, sysBars.right, sysBars.bottom)
            subcatRoot.setPadding(sysBars.left, sysBars.top, sysBars.right, sysBars.bottom)
            focusListRoot.setPadding(sysBars.left, sysBars.top, sysBars.right, sysBars.bottom)
            practiceRoot.setPadding(sysBars.left, sysBars.top, sysBars.right, sysBars.bottom)
            insets
        }

        setContentView(rootFrame)
    }

    private fun buildHomeScreen() {
        homeRoot = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT)
        }

        // Top Bar: App Title (Left) ... Search + Settings (Far Right Edge)
        homeTopBar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(20), dp(12), dp(12), dp(10))
        }
        tvHomeHeaderTitle = TextView(this).apply {
            text = "Speaking Trainer"
            textSize = 20f
            setTypeface(null, Typeface.BOLD)
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }
        btnHomeSearchToggle = makeIconBtn(R.drawable.ic_search, 40) {
            showHomeSearch = !showHomeSearch
            if (!showHomeSearch) {
                searchQuery = ""
                etHomeSearch.setText("")
            }
            renderHome()
        }
        btnHomeSettings = makeIconBtn(R.drawable.ic_settings, 40) { showSettingsDialog() }

        homeTopBar.addView(tvHomeHeaderTitle)
        homeTopBar.addView(btnHomeSearchToggle)
        homeTopBar.addView(space(2))
        homeTopBar.addView(btnHomeSettings)
        homeRoot.addView(homeTopBar)

        // Toggleable clean search bar
        homeSearchWrap = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(18), 0, dp(18), dp(10))
            visibility = View.GONE
        }
        etHomeSearch = EditText(this).apply {
            hint = "영어·한글 문장 또는 주제 검색"
            textSize = 14f
            isSingleLine = true
            setPadding(dp(14), dp(10), dp(14), dp(10))
            addTextChangedListener(object : TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
                override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {
                    searchQuery = s?.toString()?.trim().orEmpty()
                    if (currentScreen == AppScreen.HOME) renderHomeBody()
                }
                override fun afterTextChanged(s: Editable?) {}
            })
        }
        homeSearchWrap.addView(etHomeSearch)
        homeRoot.addView(homeSearchWrap)

        // Scrollable tab content
        homeScroll = ScrollView(this).apply {
            isFillViewport = true
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f)
        }
        homeBody = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(18), dp(4), dp(18), dp(24))
        }
        homeScroll.addView(homeBody)
        homeRoot.addView(homeScroll)

        // Crisp 1dp hairline divider + Bottom 3-Tab Navigation Bar
        homeBottomDivider = View(this).apply {
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 1)
        }
        homeRoot.addView(homeBottomDivider)

        homeBottomNav = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(8), dp(6), dp(8), dp(8))
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(60))
        }
        val tabDefs = listOf(
            Triple(TAB_LEARN, R.drawable.ic_home, "학습"),
            Triple(TAB_REVIEW, R.drawable.ic_review, "복습"),
            Triple(TAB_MY_DATA, R.drawable.ic_folder, "내 자료")
        )
        tabIcons.clear()
        tabLabels.clear()
        tabDefs.forEach { (tabId, iconRes, labelText) ->
            val tabItem = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1f)
                setOnClickListener {
                    if (activeHomeTab != tabId) {
                        stopWrongWordLoop()
                        if (drillTargetWord != null) { cancelStt(); drillTargetWord = null }
                        activeHomeTab = tabId
                        homeScroll.scrollTo(0, 0)
                        renderHome()
                    }
                }
            }
            val iv = ImageView(this).apply {
                setImageResource(iconRes)
                layoutParams = LinearLayout.LayoutParams(dp(22), dp(22))
            }
            val tv = TextView(this).apply {
                text = labelText
                textSize = 11f
                setPadding(0, dp(3), 0, 0)
            }
            tabIcons.add(iv)
            tabLabels.add(tv)
            tabItem.addView(iv)
            tabItem.addView(tv)
            homeBottomNav.addView(tabItem)
        }
        homeRoot.addView(homeBottomNav)
    }

    private fun buildSubcatScreen() {
        subcatRoot = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            visibility = View.GONE
            layoutParams = FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT)
        }
        subcatTopBar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(10), dp(8), dp(12), dp(8))
        }
        btnSubcatBack = makeIconBtn(R.drawable.ic_back, 40) { showScreen(AppScreen.HOME) }
        tvSubcatTitle = TextView(this).apply {
            textSize = 17f
            setTypeface(null, Typeface.BOLD)
            setPadding(dp(6), 0, dp(6), 0)
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }
        btnSubcatSettings = makeIconBtn(R.drawable.ic_settings, 40) { showSettingsDialog() }

        subcatTopBar.addView(btnSubcatBack)
        subcatTopBar.addView(tvSubcatTitle)
        subcatTopBar.addView(btnSubcatSettings)
        subcatRoot.addView(subcatTopBar)

        subcatScroll = ScrollView(this).apply {
            isFillViewport = true
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f)
        }
        subcatBody = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(18), dp(6), dp(18), dp(24))
        }
        subcatScroll.addView(subcatBody)
        subcatRoot.addView(subcatScroll)
    }

    private fun buildFocusListScreen() {
        focusListRoot = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            visibility = View.GONE
            layoutParams = FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT)
        }
        focusTopBar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(10), dp(8), dp(12), dp(8))
        }
        btnFocusBack = makeIconBtn(R.drawable.ic_back, 40) { navigateBackFromFocusList() }
        tvFocusTitle = TextView(this).apply {
            textSize = 16.5f
            setTypeface(null, Typeface.BOLD)
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            setPadding(dp(6), 0, dp(6), 0)
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }
        tvFocusCount = TextView(this).apply {
            textSize = 12f
            setPadding(dp(6), 0, dp(4), 0)
        }
        btnFocusSettings = makeIconBtn(R.drawable.ic_settings, 40) { showSettingsDialog() }

        focusTopBar.addView(btnFocusBack)
        focusTopBar.addView(tvFocusTitle)
        focusTopBar.addView(tvFocusCount)
        focusTopBar.addView(btnFocusSettings)
        focusListRoot.addView(focusTopBar)

        focusScroll = ScrollView(this).apply {
            isFillViewport = true
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f)
        }
        focusBody = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(4), dp(16), dp(24))
        }
        focusScroll.addView(focusBody)
        focusListRoot.addView(focusScroll)
    }

    private fun buildPracticeScreen() {
        practiceRoot = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            visibility = View.GONE
            layoutParams = FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT)
        }

        // 1. Ultra-clean Top Bar: [←] | Title + Progress | [⋮] [설정]
        practiceTopBar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(10), dp(8), dp(10), dp(6))
        }
        btnPracticeBack = makeIconBtn(R.drawable.ic_back, 40) { navigateBackFromPractice() }
        val titleStack = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setPadding(dp(6), 0, dp(6), 0)
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }
        tvPracticeTitle = TextView(this).apply {
            textSize = 15f
            setTypeface(null, Typeface.BOLD)
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            gravity = Gravity.CENTER
        }
        tvPracticeProgressText = TextView(this).apply {
            textSize = 11.5f
            gravity = Gravity.CENTER
        }
        titleStack.addView(tvPracticeTitle)
        titleStack.addView(tvPracticeProgressText)

        btnPracticeMore = makeIconBtn(R.drawable.ic_more, 40) { showPracticeMoreMenu() }
        btnPracticeSettings = makeIconBtn(R.drawable.ic_settings, 40) { showSettingsDialog() }

        practiceTopBar.addView(btnPracticeBack)
        practiceTopBar.addView(titleStack)
        practiceTopBar.addView(btnPracticeMore)
        practiceTopBar.addView(btnPracticeSettings)
        practiceRoot.addView(practiceTopBar)

        // Thin 3dp Duolingo/Speak-style progress bar
        progressTrack = FrameLayout(this).apply {
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(3)).apply {
                setMargins(dp(18), dp(2), dp(18), dp(4))
            }
        }
        progressFill = View(this).apply {
            layoutParams = FrameLayout.LayoutParams(0, FrameLayout.LayoutParams.MATCH_PARENT)
        }
        progressTrack.addView(progressFill)
        practiceRoot.addView(progressTrack)

        // 2. Generous Center Stage (Scroll-free on normal screens, safe fallback on tiny screens)
        practiceCenterScroll = ScrollView(this).apply {
            isFillViewport = true
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f)
        }
        practiceStage = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(20), dp(12), dp(20), dp(12))
        }
        practiceCenterScroll.addView(practiceStage)
        practiceRoot.addView(practiceCenterScroll)

        // Top subtle mode pill inside stage (tappable: role swap in Tiki-Taka or full list in Focus!)
        tvModePill = TextView(this).apply {
            textSize = 12f
            setTypeface(null, Typeface.BOLD)
            setPadding(dp(12), dp(5), dp(12), dp(5))
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                gravity = Gravity.CENTER_HORIZONTAL
            }
            setOnClickListener {
                if (isTikiTakaActiveContext()) {
                    toggleRoleSwap()
                } else {
                    showScreen(AppScreen.FOCUS_LIST)
                }
            }
        }
        practiceStage.addView(tvModePill)
        practiceStage.addView(spaceV(14))

        // Partner Chat Bubble (Tiki-Taka only)
        partnerBubbleCard = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(14), dp(16), dp(14))
        }
        val partnerHead = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        tvPartnerMeta = TextView(this).apply {
            textSize = 11.5f
            setTypeface(null, Typeface.BOLD)
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }
        btnPartnerPlay = makeIconBtn(R.drawable.ic_speaker, 34) { replayPartnerBubble() }
        partnerHead.addView(tvPartnerMeta)
        partnerHead.addView(btnPartnerPlay)
        partnerBubbleCard.addView(partnerHead)
        partnerBubbleCard.addView(spaceV(4))

        tvPartnerEn = TextView(this).apply {
            textSize = 15.5f
            setTypeface(null, Typeface.BOLD)
            setLineSpacing(0f, 1.28f)
            highlightColor = Color.TRANSPARENT
        }
        partnerBubbleCard.addView(tvPartnerEn)
        partnerBubbleCard.addView(spaceV(4))

        tvPartnerKr = TextView(this).apply {
            textSize = 12.5f
        }
        partnerBubbleCard.addView(tvPartnerKr)
        practiceStage.addView(partnerBubbleCard)
        practiceStage.addView(spaceV(12))

        // Main Active Sentence Card (Clean borderless elevated surface!)
        mainCard = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(18), dp(20), dp(18))
            elevation = dp(2).toFloat()
        }
        val cardTop = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        tvCardBadge = TextView(this).apply {
            textSize = 11.5f
            setTypeface(null, Typeface.BOLD)
            setPadding(dp(9), dp(3), dp(9), dp(3))
        }
        val cardSpacer = View(this).apply { layoutParams = LinearLayout.LayoutParams(0, 1, 1f) }
        btnCardHideEn = makeIconBtn(R.drawable.ic_eye, 34) {
            hideEnglish = !hideEnglish
            revealTemp = false
            savePrefs()
            renderPractice()
        }
        btnCardBookmark = makeIconBtn(R.drawable.ic_bookmark_outline, 34) {
            getActivePracticeTargetItem()?.let {
                it.bookmarked = !it.bookmarked
                if (selectedEnv == ENV_CUSTOM) saveCustomDataToLocal() else saveDefaultDataToLocal()
                renderPractice()
            }
        }
        cardTop.addView(tvCardBadge)
        cardTop.addView(cardSpacer)
        cardTop.addView(btnCardHideEn)
        cardTop.addView(space(2))
        cardTop.addView(btnCardBookmark)
        mainCard.addView(cardTop)
        mainCard.addView(spaceV(14))

        tvCardKr = TextView(this).apply {
            setLineSpacing(0f, 1.28f)
        }
        mainCard.addView(tvCardKr)
        mainCard.addView(spaceV(12))

        tvCardEn = TextView(this).apply {
            setTypeface(null, Typeface.BOLD)
            setLineSpacing(0f, 1.32f)
            highlightColor = Color.TRANSPARENT
        }
        mainCard.addView(tvCardEn)
        mainCard.addView(spaceV(12))

        tvCardTip = TextView(this).apply {
            textSize = 12f
            setLineSpacing(0f, 1.25f)
        }
        mainCard.addView(tvCardTip)
        practiceStage.addView(mainCard)

        // 3. On-Demand Floating Result / Live Transcript Sheet (GONE when idle!)
        resultSheetCard = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(12), dp(14), dp(12))
            elevation = dp(4).toFloat()
            visibility = View.GONE
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply {
                setMargins(dp(16), 0, dp(16), dp(10))
            }
        }
        val resHead = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        tvResultHeader = TextView(this).apply {
            textSize = 12.5f
            setTypeface(null, Typeface.BOLD)
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }
        btnResultClose = makeIconBtn(R.drawable.ic_close, 28) {
            resultCardVisible = false
            resultSheetCard.visibility = View.GONE
        }
        resHead.addView(tvResultHeader)
        resHead.addView(btnResultClose)
        resultSheetCard.addView(resHead)
        resultSheetCard.addView(spaceV(4))

        tvResultBody = TextView(this).apply {
            textSize = 13.5f
            setLineSpacing(0f, 1.32f)
            highlightColor = Color.TRANSPARENT
        }
        resultSheetCard.addView(tvResultBody)
        practiceRoot.addView(resultSheetCard)

        // 4. Pinned Bottom Control Dock (Speak / ELSA clean circular icon dock!)
        practiceDockDivider = View(this).apply {
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 1)
        }
        practiceRoot.addView(practiceDockDivider)

        practiceDock = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(dp(16), dp(12), dp(16), dp(14))
        }

        // Standard circular dock row
        dockPttRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)
        }
        btnDockPrev = makeIconBtn(R.drawable.ic_prev, 42) { navigateTurn(-1) }

        btnDockSpeakerWrap = FrameLayout(this).apply {
            layoutParams = LinearLayout.LayoutParams(dp(48), dp(48))
            setOnClickListener {
                stopAllAudio(keepRecording = false)
                speakCurrent("SINGLE_ITEM")
            }
        }
        ivDockSpeaker = ImageView(this).apply {
            setImageResource(R.drawable.ic_speaker)
            layoutParams = FrameLayout.LayoutParams(dp(22), dp(22), Gravity.CENTER)
        }
        btnDockSpeakerWrap.addView(ivDockSpeaker)

        // Hero 68dp Circular Microphone Button
        btnDockMicWrap = FrameLayout(this).apply {
            layoutParams = LinearLayout.LayoutParams(dp(68), dp(68))
            elevation = dp(4).toFloat()
            setOnClickListener {
                if (sttInputMode != STT_MODE_PTT) startSttSession(fromPtt = false)
            }
            setOnTouchListener { v, event ->
                if (sttInputMode != STT_MODE_PTT) return@setOnTouchListener false
                when (event.actionMasked) {
                    MotionEvent.ACTION_DOWN -> {
                        v.parent?.requestDisallowInterceptTouchEvent(true)
                        handlePttPressDown()
                        true
                    }
                    MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                        v.parent?.requestDisallowInterceptTouchEvent(false)
                        handlePttRelease()
                        true
                    }
                    else -> true
                }
            }
        }
        ivDockMic = ImageView(this).apply {
            setImageResource(R.drawable.ic_mic)
            layoutParams = FrameLayout.LayoutParams(dp(30), dp(30), Gravity.CENTER)
        }
        btnDockMicWrap.addView(ivDockMic)

        btnDockSpeed = TextView(this).apply {
            text = "${speechRate}x"
            textSize = 12.5f
            setTypeface(null, Typeface.BOLD)
            gravity = Gravity.CENTER
            layoutParams = LinearLayout.LayoutParams(dp(48), dp(48))
            setOnClickListener {
                speechRate = when (speechRate) { 1.0f -> 0.8f; 0.8f -> 1.2f; else -> 1.0f }
                text = "${speechRate}x"
                savePrefs()
            }
        }

        btnDockNext = makeIconBtn(R.drawable.ic_next, 42) { navigateTurn(1) }

        dockPttRow.addView(btnDockPrev)
        dockPttRow.addView(space(14))
        dockPttRow.addView(btnDockSpeakerWrap)
        dockPttRow.addView(space(20))
        dockPttRow.addView(btnDockMicWrap)
        dockPttRow.addView(space(20))
        dockPttRow.addView(btnDockSpeed)
        dockPttRow.addView(space(14))
        dockPttRow.addView(btnDockNext)
        practiceDock.addView(dockPttRow)

        // Active Manual/Auto Listening Row (replaces dock cleanly while in Manual mode listening)
        dockManualActiveRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            visibility = View.GONE
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(52))
        }
        btnManualFinish = Button(this).apply {
            text = "말하기 완료 · 채점"
            textSize = 14.5f
            setTypeface(null, Typeface.BOLD)
            isAllCaps = false
            layoutParams = LinearLayout.LayoutParams(0, dp(48), 1.8f)
            setOnClickListener { requestSttFinishAndGrade() }
        }
        btnManualCancel = Button(this).apply {
            text = "취소"
            textSize = 14f
            isAllCaps = false
            layoutParams = LinearLayout.LayoutParams(0, dp(48), 0.7f)
            setOnClickListener {
                cancelStt()
                resultCardVisible = false
                resultSheetCard.visibility = View.GONE
            }
        }
        dockManualActiveRow.addView(btnManualFinish)
        dockManualActiveRow.addView(space(10))
        dockManualActiveRow.addView(btnManualCancel)
        practiceDock.addView(dockManualActiveRow)

        tvDockCaption = TextView(this).apply {
            textSize = 11.5f
            gravity = Gravity.CENTER
            setPadding(0, dp(8), 0, 0)
        }
        practiceDock.addView(tvDockCaption)
        practiceRoot.addView(practiceDock)
    }

    // ==================== SCREEN ROUTING ====================
    private fun showScreen(screen: AppScreen) {
        if (currentScreen == AppScreen.PRACTICE && screen != AppScreen.PRACTICE) {
            stopAllAudio(keepRecording = false)
        }
        currentScreen = screen
        homeRoot.visibility = if (screen == AppScreen.HOME) View.VISIBLE else View.GONE
        subcatRoot.visibility = if (screen == AppScreen.SUBCATS) View.VISIBLE else View.GONE
        focusListRoot.visibility = if (screen == AppScreen.FOCUS_LIST) View.VISIBLE else View.GONE
        practiceRoot.visibility = if (screen == AppScreen.PRACTICE) View.VISIBLE else View.GONE

        applyGlobalThemeChrome()
        when (screen) {
            AppScreen.HOME -> renderHome()
            AppScreen.SUBCATS -> renderSubcats()
            AppScreen.FOCUS_LIST -> renderFocusList()
            AppScreen.PRACTICE -> renderPractice()
        }
    }

    private fun navigateBackFromPractice() {
        stopAllAudio(keepRecording = false)
        dialogueFinishedFlag = false
        if (!isTikiTakaActiveContext()) {
            // 선택 집중 / 사용자 지정 / 복습 필터에서는 전체 문장 리스트로 돌아감
            showScreen(AppScreen.FOCUS_LIST)
        } else {
            browsingEnv = selectedEnv
            showScreen(AppScreen.SUBCATS)
        }
    }

    private fun navigateBackFromFocusList() {
        stopAllAudio(keepRecording = false)
        if (bookmarkOnly || weakOnly || searchQuery.isNotBlank() || selectedEnv == ENV_CUSTOM || selectedEnv == ENV_ALL) {
            bookmarkOnly = false
            weakOnly = false
            showScreen(AppScreen.HOME)
        } else {
            browsingEnv = selectedEnv
            showScreen(AppScreen.SUBCATS)
        }
    }

    private fun enterCategory(
        env: String,
        category: String,
        useTikiTaka: Boolean,
        bmOnly: Boolean = false,
        wkOnly: Boolean = false,
        query: String = "",
        openFocusListFirst: Boolean = false
    ) {
        stopAllAudio(keepRecording = false)
        selectedEnv = env
        selectedCategory = category
        isTikiTakaMode = if (env == ENV_CUSTOM || bmOnly || wkOnly || query.isNotBlank()) false else useTikiTaka
        bookmarkOnly = bmOnly
        weakOnly = wkOnly
        searchQuery = query
        currentIndex = 0
        dialogueFinishedFlag = false
        resultCardVisible = false
        resetFeedbackPanels()
        savePrefs()

        if (openFocusListFirst || !isTikiTakaActiveContext()) {
            showScreen(AppScreen.FOCUS_LIST)
        } else {
            showScreen(AppScreen.PRACTICE)
            startCurrentTikiTakaTurnIfPartner()
        }
    }

    private fun applyGlobalThemeChrome() {
        val t = uiTheme
        rootFrame.setBackgroundColor(t.bg)
        homeRoot.setBackgroundColor(t.bg)
        subcatRoot.setBackgroundColor(t.bg)
        focusListRoot.setBackgroundColor(t.bg)
        practiceRoot.setBackgroundColor(t.bg)

        try {
            @Suppress("DEPRECATION") window.statusBarColor = t.bg
            @Suppress("DEPRECATION") window.navigationBarColor = if (currentScreen == AppScreen.HOME || currentScreen == AppScreen.PRACTICE) t.navBg else t.bg
        } catch (_: Exception) {}

        WindowInsetsControllerCompat(window, window.decorView).apply {
            isAppearanceLightStatusBars = !t.isDark
            isAppearanceLightNavigationBars = !t.isDark
        }
    }

    // ==================== SCREEN 1: HOME (3 TABS) ====================
    private fun updateDailyStatsData(): Pair<Int, Int> {
        val today = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date())
        if (todayDateStr != today) {
            todayDateStr = today; todayPracticeCount = 0; todayScoreSum = 0; savePrefs()
        }
        val avg = if (todayPracticeCount > 0) todayScoreSum / todayPracticeCount else 0
        return todayPracticeCount to avg
    }

    private fun renderHome() {
        val t = uiTheme
        applyGlobalThemeChrome()

        tvHomeHeaderTitle.text = when (activeHomeTab) {
            TAB_REVIEW -> "복습"
            TAB_MY_DATA -> "내 자료"
            else -> "Speaking Trainer"
        }
        tvHomeHeaderTitle.setTextColor(t.textPrimary)
        btnHomeSearchToggle.setColorFilter(if (showHomeSearch) t.accent else t.textSecondary)
        btnHomeSettings.setColorFilter(t.textSecondary)

        homeSearchWrap.visibility = if (showHomeSearch) View.VISIBLE else View.GONE
        etHomeSearch.setTextColor(t.textPrimary)
        etHomeSearch.setHintTextColor(t.textTertiary)
        etHomeSearch.background = roundedBgInt(t.surfaceMuted, 12)

        homeBottomDivider.setBackgroundColor(t.divider)
        homeBottomNav.setBackgroundColor(t.navBg)
        tabIcons.forEachIndexed { idx, iv ->
            val active = (idx == activeHomeTab)
            iv.setColorFilter(if (active) t.accent else t.textTertiary)
            tabLabels[idx].setTextColor(if (active) t.accent else t.textTertiary)
            tabLabels[idx].setTypeface(null, if (active) Typeface.BOLD else Typeface.NORMAL)
        }

        renderHomeBody()
    }

    private fun renderHomeBody() {
        val t = uiTheme
        homeBody.removeAllViews()

        if (searchQuery.isNotBlank()) {
            val matches = (defaultItems + customItems).filter { item ->
                item.kr.contains(searchQuery, true) || item.en.contains(searchQuery, true) ||
                    item.category.contains(searchQuery, true) || item.env.contains(searchQuery, true)
            }
            val card = makeCleanCard(16, 14).apply {
                setOnClickListener {
                    if (matches.isNotEmpty()) {
                        val allCustom = matches.all { it.env == ENV_CUSTOM }
                        enterCategory(if (allCustom) ENV_CUSTOM else ENV_ALL, "전체", useTikiTaka = false, query = searchQuery, openFocusListFirst = true)
                    }
                }
            }
            card.addView(TextView(this).apply {
                text = "\"$searchQuery\" 검색 결과 ${matches.size}문장"
                setTextColor(t.textPrimary); textSize = 15f; setTypeface(null, Typeface.BOLD)
            })
            card.addView(TextView(this).apply {
                text = if (matches.isNotEmpty()) "탭하여 문장 목록 보기" else "일치하는 문장이 없습니다."
                setTextColor(t.accentText); textSize = 12.5f; setPadding(0, dp(4), 0, 0)
            })
            homeBody.addView(card)
            homeBody.addView(spaceV(14))
        }

        when (activeHomeTab) {
            TAB_LEARN -> renderLearnTab()
            TAB_REVIEW -> renderReviewTab()
            TAB_MY_DATA -> renderMyDataTab()
        }
    }

    private fun renderLearnTab() {
        val t = uiTheme
        val (cnt, avg) = updateDailyStatsData()

        // Minimal Daily Progress Banner (Clean card, zero clutter)
        val summaryCard = makeCleanCard(16, 14)
        val sumRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        val leftCol = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }
        leftCol.addView(TextView(this).apply {
            text = "오늘의 연습"
            setTextColor(t.textSecondary); textSize = 12f
        })
        leftCol.addView(TextView(this).apply {
            text = if (cnt > 0) "${cnt}문장 완료 · 평균 정확도 ${avg}%" else "상황을 선택해 대화를 시작해 보세요"
            setTextColor(t.textPrimary); textSize = 15f; setTypeface(null, Typeface.BOLD); setPadding(0, dp(3), 0, 0)
        })
        sumRow.addView(leftCol)
        if (wrongWords.isNotEmpty()) {
            sumRow.addView(TextView(this).apply {
                text = "틀린 단어 ${wrongWords.size}"
                setTextColor(t.accentText); textSize = 12f; setTypeface(null, Typeface.BOLD)
                setPadding(dp(10), dp(6), dp(10), dp(6))
                background = roundedBgInt(t.accentSoft, 20)
                setOnClickListener { activeHomeTab = TAB_REVIEW; renderHome() }
            })
        }
        summaryCard.addView(sumRow)
        homeBody.addView(summaryCard)
        homeBody.addView(spaceV(20))

        homeBody.addView(TextView(this).apply {
            text = "상황별 회화"
            setTextColor(t.textSecondary); textSize = 13f; setTypeface(null, Typeface.BOLD)
            setPadding(dp(2), 0, 0, dp(10))
        })

        // Clean 2-Column Environment Grid (9 built-in environments, crisp monochrome vector icons!)
        val envNames = defaultItems.map { it.env }.distinct()
        var i = 0
        while (i < envNames.size) {
            val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
            row.addView(makeEnvCard(envNames[i]))
            row.addView(space(12))
            val rightEnv = envNames.getOrNull(i + 1)
            if (rightEnv != null) row.addView(makeEnvCard(rightEnv))
            else row.addView(View(this).apply { layoutParams = LinearLayout.LayoutParams(0, 1, 1f) })
            homeBody.addView(row)
            homeBody.addView(spaceV(12))
            i += 2
        }

        homeBody.addView(spaceV(8))
        homeBody.addView(TextView(this).apply {
            text = "Speaking Trainer ${getShortVersionName()}  ·  Made by JB"
            setTextColor(t.textTertiary); textSize = 11.5f; gravity = Gravity.CENTER; setPadding(0, dp(6), 0, dp(4))
        })
    }

    private fun makeEnvCard(env: String): LinearLayout {
        val t = uiTheme
        val count = defaultItems.count { it.env == env }
        return makeCleanCard(15, 15).apply {
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            setOnClickListener {
                browsingEnv = env
                showScreen(AppScreen.SUBCATS)
            }

            val iconBadge = FrameLayout(context).apply {
                layoutParams = LinearLayout.LayoutParams(dp(40), dp(40))
                background = roundedBgInt(t.accentSoft, 12)
            }
            iconBadge.addView(ImageView(context).apply {
                setImageResource(ThemeRegistry.envIconRes(env))
                setColorFilter(t.accent)
                layoutParams = FrameLayout.LayoutParams(dp(20), dp(20), Gravity.CENTER)
            })
            addView(iconBadge)
            addView(spaceV(12))

            addView(TextView(context).apply {
                text = env
                setTextColor(t.textPrimary); textSize = 15f; setTypeface(null, Typeface.BOLD)
                maxLines = 1; ellipsize = TextUtils.TruncateAt.END
            })
            addView(TextView(context).apply {
                text = ThemeRegistry.envSubtitle(env)
                setTextColor(t.textSecondary); textSize = 11.5f
                maxLines = 1; ellipsize = TextUtils.TruncateAt.END
                setPadding(0, dp(3), 0, 0)
            })
            addView(TextView(context).apply {
                text = "${count}문장"
                setTextColor(t.textTertiary); textSize = 11f
                setPadding(0, dp(6), 0, 0)
            })
        }
    }

    // Tab 2: 복습 (북마크 문장 + 약점 문장 + 틀린 단어 직접 관리/재도전/1탭 삭제!)
    private fun renderReviewTab() {
        val t = uiTheme
        val bmCount = defaultItems.count { it.bookmarked } + customItems.count { it.bookmarked }

        val topRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        val cardBm = makeCleanCard(15, 14).apply {
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            setOnClickListener {
                if (bmCount == 0) Toast.makeText(this@MainActivity, "저장한 북마크 문장이 없습니다.", Toast.LENGTH_SHORT).show()
                else enterCategory(if (defaultItems.any { it.bookmarked }) ENV_ALL else ENV_CUSTOM, "전체", useTikiTaka = false, bmOnly = true, openFocusListFirst = true)
            }
        }
        cardBm.addView(TextView(this).apply { text = "북마크 문장"; setTextColor(t.textSecondary); textSize = 12.5f })
        cardBm.addView(TextView(this).apply {
            text = "${bmCount}문장"; setTextColor(t.textPrimary); textSize = 18f; setTypeface(null, Typeface.BOLD); setPadding(0, dp(4), 0, 0)
        })

        val cardWeak = makeCleanCard(15, 14).apply {
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            setOnClickListener {
                if (weakSet.isEmpty()) Toast.makeText(this@MainActivity, "약점 문장이 없습니다.", Toast.LENGTH_SHORT).show()
                else enterCategory(if (defaultItems.any { itemKey(it) in weakSet }) ENV_ALL else ENV_CUSTOM, "전체", useTikiTaka = false, wkOnly = true, openFocusListFirst = true)
            }
        }
        cardWeak.addView(TextView(this).apply { text = "약점 문장"; setTextColor(t.textSecondary); textSize = 12.5f })
        cardWeak.addView(TextView(this).apply {
            text = "${weakSet.size}문장"; setTextColor(if (weakSet.isNotEmpty()) t.danger else t.textPrimary); textSize = 18f; setTypeface(null, Typeface.BOLD); setPadding(0, dp(4), 0, 0)
        })

        topRow.addView(cardBm); topRow.addView(space(12)); topRow.addView(cardWeak)
        homeBody.addView(topRow)
        homeBody.addView(spaceV(20))

        // Inline Wrong Words Section (4번: 틀린 단어 모아두고 재도전 & 원탭 삭제!)
        val wwHeader = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        wwHeader.addView(TextView(this).apply {
            text = "틀린 단어 (${wrongWords.size})"
            setTextColor(t.textPrimary); textSize = 16f; setTypeface(null, Typeface.BOLD)
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        })
        if (wrongWords.isNotEmpty()) {
            wwHeader.addView(TextView(this).apply {
                text = if (isWrongWordLooping) "듣기 중지" else "연속 듣기"
                setTextColor(t.accentText); textSize = 12.5f; setTypeface(null, Typeface.BOLD)
                setPadding(dp(10), dp(5), dp(10), dp(5))
                background = roundedBgInt(t.accentSoft, 16)
                setOnClickListener {
                    if (isWrongWordLooping) { stopWrongWordLoop(); renderHomeBody() }
                    else {
                        if (!ttsReady) { Toast.makeText(this@MainActivity, "음성 엔진 준비 중입니다.", Toast.LENGTH_SHORT).show(); return@setOnClickListener }
                        stopAllAudio(keepRecording = false)
                        isWrongWordLooping = true; wrongWordLoopIndex = 0
                        renderHomeBody()
                        speakNextWrongWordInLoop()
                    }
                }
            })
            wwHeader.addView(space(6))
            wwHeader.addView(TextView(this).apply {
                text = "전체 삭제"
                setTextColor(t.danger); textSize = 12.5f
                setPadding(dp(8), dp(5), dp(6), dp(5))
                setOnClickListener {
                    dialogBuilder()
                        .setTitle("틀린 단어 전체 삭제")
                        .setMessage("모아둔 틀린 단어 ${wrongWords.size}개를 모두 삭제할까요?")
                        .setPositiveButton("삭제") { _, _ ->
                            stopWrongWordLoop(); cancelStt(); drillTargetWord = null
                            wrongWords.clear(); passedDrillWords.clear(); savePrefs(); renderHomeBody()
                        }
                        .setNegativeButton("취소", null)
                        .show()
                }
            })
        }
        homeBody.addView(wwHeader)
        homeBody.addView(spaceV(10))

        // Live Drill Status Pill (only shown when practicing a word or looping)
        val drillBanner = TextView(this).apply {
            textSize = 12.5f
            setTextColor(t.accentText)
            setPadding(dp(12), dp(8), dp(12), dp(8))
            background = roundedBgInt(t.accentSoft, 10)
            visibility = View.GONE
        }
        homeBody.addView(drillBanner)
        activeWrongWordBannerUpdate = { msg ->
            drillBanner.text = msg
            drillBanner.visibility = View.VISIBLE
        }

        if (wrongWords.isEmpty()) {
            val emptyCard = makeCleanCard(16, 26).apply { gravity = Gravity.CENTER }
            emptyCard.addView(TextView(this).apply {
                text = "모아둔 틀린 단어가 없습니다."
                setTextColor(t.textSecondary); textSize = 14f; setTypeface(null, Typeface.BOLD); gravity = Gravity.CENTER
            })
            emptyCard.addView(TextView(this).apply {
                text = "말하기 채점에서 틀리거나 주의 표시된 단어가\n자동으로 이곳에 저장됩니다."
                setTextColor(t.textTertiary); textSize = 12.5f; gravity = Gravity.CENTER; setPadding(0, dp(6), 0, 0)
            })
            homeBody.addView(emptyCard)
        } else {
            homeBody.addView(spaceV(6))
            wrongWords.toList().forEachIndexed { idx, word ->
                if (idx > 0) homeBody.addView(spaceV(8))
                val isPassed = word.lowercase(Locale.US) in passedDrillWords
                val isDrilling = drillTargetWord?.equals(word, ignoreCase = true) == true
                val row = makeCleanCard(14, 10).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                    if (isDrilling) background = borderedBg(t.accentSoft, t.accent, 14)
                    else if (isPassed) background = borderedBg(t.successSoft, t.success, 14)
                }
                row.addView(TextView(this).apply {
                    text = word
                    setTextColor(if (isPassed) t.success else t.textPrimary)
                    textSize = 15f; setTypeface(null, Typeface.BOLD)
                    layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
                    setOnClickListener { stopWrongWordLoop(); speakSingleWordAt1x(word, false) }
                })
                if (isPassed) {
                    row.addView(TextView(this).apply {
                        text = "통과"
                        setTextColor(t.success); textSize = 11.5f; setTypeface(null, Typeface.BOLD)
                        setPadding(0, 0, dp(8), 0)
                    })
                }
                row.addView(makeIconBtn(R.drawable.ic_speaker, 36, t.textSecondary) {
                    stopWrongWordLoop(); speakSingleWordAt1x(word, false)
                })
                row.addView(space(2))
                row.addView(makeIconBtn(if (isDrilling) R.drawable.ic_stop else R.drawable.ic_mic, 36, if (isDrilling) t.accent else t.textSecondary) {
                    stopWrongWordLoop()
                    if (isDrilling && isSttListening) {
                        cancelStt(); drillTargetWord = null; renderHomeBody()
                    } else {
                        startSingleWordDrillStt(word)
                    }
                })
                row.addView(space(2))
                row.addView(makeIconBtn(R.drawable.ic_close, 34, t.textTertiary) {
                    stopWrongWordLoop()
                    if (drillTargetWord?.equals(word, true) == true) { cancelStt(); drillTargetWord = null }
                    removeWrongWord(word)
                    Toast.makeText(this, "삭제됨: $word", Toast.LENGTH_SHORT).show()
                })
                homeBody.addView(row)
            }
        }
    }

    // Tab 3: 내 자료 (사용자 지정 CSV 관리)
    private fun renderMyDataTab() {
        val t = uiTheme

        // Clean Primary Upload Button
        val btnUpload = Button(this).apply {
            text = "CSV 파일 불러오기"
            setTextColor(t.onAccent); textSize = 14.5f; setTypeface(null, Typeface.BOLD); isAllCaps = false
            background = roundedBgInt(t.accent, 14)
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(48))
            setOnClickListener { importCustomCsvLauncher.launch(arrayOf("text/*", "*/*")) }
        }
        homeBody.addView(btnUpload)
        homeBody.addView(spaceV(10))

        // Secondary clean tonal row
        val secRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        secRow.addView(makeTonalBtn("텍스트 붙여넣기", 1f) { showCustomPasteDialog() })
        secRow.addView(space(8))
        secRow.addView(makeTonalBtn("1문장 추가", 0.85f) { showAddOrEditCustomSentenceDialog(null) })
        secRow.addView(space(8))
        secRow.addView(makeTonalBtn("내보내기", 0.75f) {
            if (customItems.isEmpty()) Toast.makeText(this, "내보낼 사용자 지정 문장이 없습니다.", Toast.LENGTH_SHORT).show()
            else { exportCustomMode = true; exportCsvLauncher.launch("custom_speaking.csv") }
        })
        homeBody.addView(secRow)
        homeBody.addView(spaceV(20))

        val cats = customItems.map { it.category }.distinct()
        homeBody.addView(TextView(this).apply {
            text = "등록된 세트 (${cats.size}개 · ${customItems.size}문장)"
            setTextColor(t.textSecondary); textSize = 13f; setTypeface(null, Typeface.BOLD)
            setPadding(dp(2), 0, 0, dp(10))
        })

        if (cats.isEmpty()) {
            val emptyCard = makeCleanCard(16, 28).apply { gravity = Gravity.CENTER }
            emptyCard.addView(TextView(this).apply {
                text = "등록된 사용자 지정 자료가 없습니다."
                setTextColor(t.textSecondary); textSize = 14.5f; setTypeface(null, Typeface.BOLD); gravity = Gravity.CENTER
            })
            emptyCard.addView(TextView(this).apply {
                text = "사이버보안·기능안전 회의 문장 CSV를 올리면\n선택 집중 화면에서 바로 연습할 수 있습니다."
                setTextColor(t.textTertiary); textSize = 12.5f; gravity = Gravity.CENTER; setPadding(0, dp(6), 0, 0)
            })
            homeBody.addView(emptyCard)
        } else {
            cats.forEach { cat ->
                val list = customItems.filter { it.category == cat }
                val preview = list.firstOrNull()?.en.orEmpty()
                val row = makeCleanCard(15, 13).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                    setOnClickListener { enterCategory(ENV_CUSTOM, cat, useTikiTaka = false, openFocusListFirst = true) }
                }
                val iconBadge = FrameLayout(this).apply {
                    layoutParams = LinearLayout.LayoutParams(dp(38), dp(38))
                    background = roundedBgInt(t.accentSoft, 11)
                }
                iconBadge.addView(ImageView(this).apply {
                    setImageResource(ThemeRegistry.envIconRes(cat))
                    setColorFilter(t.accent)
                    layoutParams = FrameLayout.LayoutParams(dp(19), dp(19), Gravity.CENTER)
                })
                row.addView(iconBadge)
                row.addView(space(12))

                val col = LinearLayout(this).apply {
                    orientation = LinearLayout.VERTICAL
                    layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
                }
                col.addView(TextView(this).apply {
                    text = cat; setTextColor(t.textPrimary); textSize = 14.5f; setTypeface(null, Typeface.BOLD)
                })
                col.addView(TextView(this).apply {
                    text = "${list.size}문장 · $preview"; setTextColor(t.textSecondary); textSize = 12f
                    maxLines = 1; ellipsize = TextUtils.TruncateAt.END; setPadding(0, dp(3), 0, 0)
                })
                row.addView(col)
                row.addView(makeIconBtn(R.drawable.ic_trash, 36, t.textTertiary) { confirmDeleteCustomCategory(cat) })
                homeBody.addView(row)
                homeBody.addView(spaceV(10))
            }
        }
    }

    // ==================== SCREEN 2: SUBCATEGORIES ====================
    private fun renderSubcats() {
        val t = uiTheme
        btnSubcatBack.setColorFilter(t.textPrimary)
        btnSubcatSettings.setColorFilter(t.textSecondary)
        tvSubcatTitle.text = browsingEnv
        tvSubcatTitle.setTextColor(t.textPrimary)

        subcatBody.removeAllViews()

        // Clean Segmented Mode Switch: 티키타카 대화 | 선택 집중
        val segWrap = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(dp(4), dp(4), dp(4), dp(4))
            background = roundedBgInt(t.surfaceMuted, 13)
        }
        val btnTiki = Button(this).apply {
            text = "티키타카 대화"
            textSize = 13.5f; isAllCaps = false; minHeight = 0; minimumHeight = 0
            setTextColor(if (isTikiTakaMode) t.textPrimary else t.textSecondary)
            setTypeface(null, if (isTikiTakaMode) Typeface.BOLD else Typeface.NORMAL)
            background = if (isTikiTakaMode) roundedBgInt(t.cardBg, 10) else roundedBgInt(Color.TRANSPARENT, 10)
            elevation = if (isTikiTakaMode && !t.isDark) dp(1).toFloat() else 0f
            layoutParams = LinearLayout.LayoutParams(0, dp(38), 1f)
            setOnClickListener { isTikiTakaMode = true; savePrefs(); renderSubcats() }
        }
        val btnFocus = Button(this).apply {
            text = "선택 집중 (목록)"
            textSize = 13.5f; isAllCaps = false; minHeight = 0; minimumHeight = 0
            setTextColor(if (!isTikiTakaMode) t.textPrimary else t.textSecondary)
            setTypeface(null, if (!isTikiTakaMode) Typeface.BOLD else Typeface.NORMAL)
            background = if (!isTikiTakaMode) roundedBgInt(t.cardBg, 10) else roundedBgInt(Color.TRANSPARENT, 10)
            elevation = if (!isTikiTakaMode && !t.isDark) dp(1).toFloat() else 0f
            layoutParams = LinearLayout.LayoutParams(0, dp(38), 1f)
            setOnClickListener { isTikiTakaMode = false; savePrefs(); renderSubcats() }
        }
        segWrap.addView(btnTiki); segWrap.addView(space(4)); segWrap.addView(btnFocus)
        subcatBody.addView(segWrap)
        subcatBody.addView(spaceV(14))

        val itemsInEnv = defaultItems.filter { it.env == browsingEnv }
        val cats = itemsInEnv.map { it.category }.distinct()

        cats.forEach { cat ->
            val catItems = itemsInEnv.filter { it.category == cat }
            val preview = catItems.firstOrNull()?.en.orEmpty()
            val row = makeCleanCard(16, 15).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setOnClickListener {
                    enterCategory(browsingEnv, cat, useTikiTaka = isTikiTakaMode, openFocusListFirst = !isTikiTakaMode)
                }
            }
            val col = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            }
            col.addView(TextView(this).apply {
                text = cat; setTextColor(t.textPrimary); textSize = 15.5f; setTypeface(null, Typeface.BOLD)
            })
            col.addView(TextView(this).apply {
                text = preview; setTextColor(t.textSecondary); textSize = 12.5f
                maxLines = 1; ellipsize = TextUtils.TruncateAt.END; setPadding(0, dp(4), 0, 0)
            })
            row.addView(col)
            row.addView(TextView(this).apply {
                text = "${catItems.size}"; setTextColor(t.textTertiary); textSize = 12.5f; setPadding(dp(8), 0, dp(4), 0)
            })
            row.addView(ImageView(this).apply {
                setImageResource(R.drawable.ic_next); setColorFilter(t.textTertiary)
                layoutParams = LinearLayout.LayoutParams(dp(18), dp(18))
            })
            subcatBody.addView(row)
            subcatBody.addView(spaceV(10))
        }
    }

    // ==================== SCREEN 3: FULL-SCREEN BILINGUAL FOCUS LIST ====================
    private fun renderFocusList() {
        val t = uiTheme
        val list = getActiveList()
        btnFocusBack.setColorFilter(t.textPrimary)
        btnFocusSettings.setColorFilter(t.textSecondary)
        tvFocusTitle.setTextColor(t.textPrimary)
        tvFocusCount.setTextColor(t.textSecondary)

        tvFocusTitle.text = when {
            bookmarkOnly -> "북마크 문장"
            weakOnly -> "약점 문장"
            searchQuery.isNotBlank() -> "\"$searchQuery\""
            selectedEnv == ENV_CUSTOM -> if (selectedCategory == "전체") "내 자료" else selectedCategory
            selectedCategory == "전체" -> selectedEnv
            else -> selectedCategory
        }
        tvFocusCount.text = "${list.size}문장"

        focusBody.removeAllViews()
        if (list.isEmpty()) {
            focusBody.addView(TextView(this).apply {
                text = "표시할 문장이 없습니다."
                setTextColor(t.textSecondary); textSize = 14.5f; gravity = Gravity.CENTER; setPadding(0, dp(48), 0, dp(48))
            })
            return
        }

        list.forEachIndexed { idx, item ->
            if (idx > 0) focusBody.addView(spaceV(10))
            val isCurrent = (idx == currentIndex)
            val row = makeCleanCard(16, 13).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                if (isCurrent) background = borderedBg(t.cardBg, t.accent, 14)
                setOnClickListener {
                    stopAllAudio(keepRecording = false)
                    currentIndex = idx
                    dialogueFinishedFlag = false
                    resultCardVisible = false
                    resetFeedbackPanels()
                    savePrefs()
                    showScreen(AppScreen.PRACTICE)
                }
            }

            val col = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            }

            val metaLine = buildString {
                append(String.format(Locale.US, "%02d", idx + 1))
                if (selectedEnv != ENV_CUSTOM) append(if (item.speaker.equals("Partner", true)) " · 상대" else " · 나")
                if (item.bookmarked) append(" · 북마크")
                if (itemKey(item) in weakSet) append(" · 약점")
            }
            col.addView(TextView(this).apply {
                text = metaLine
                setTextColor(if (itemKey(item) in weakSet) t.danger else t.textTertiary)
                textSize = 11f; setTypeface(null, Typeface.BOLD)
            })
            col.addView(spaceV(4))
            col.addView(TextView(this).apply {
                text = item.en; setTextColor(t.textPrimary); textSize = 15f; setTypeface(null, Typeface.BOLD); setLineSpacing(0f, 1.25f)
            })
            col.addView(TextView(this).apply {
                text = item.kr; setTextColor(t.textSecondary); textSize = 13f; setPadding(0, dp(4), 0, 0)
            })

            val btnListen = makeIconBtn(R.drawable.ic_speaker, 38, t.accent) {
                stopAllAudio(keepRecording = false)
                if (!ttsReady) { Toast.makeText(this, "음성 엔진 준비 중입니다.", Toast.LENGTH_SHORT).show(); return@makeIconBtn }
                configureVoiceForItem(item)
                tts?.speak(item.en, TextToSpeech.QUEUE_FLUSH, null, "SINGLE_ITEM")
            }

            row.addView(col)
            row.addView(space(8))
            row.addView(btnListen)
            focusBody.addView(row)
        }
    }

    // ==================== SCREEN 4: SCROLL-FREE 1-SCREEN PRACTICE ====================
    private fun renderPractice() {
        val t = uiTheme
        val list = getActiveList()

        btnPracticeBack.setColorFilter(t.textPrimary)
        btnPracticeMore.setColorFilter(t.textSecondary)
        btnPracticeSettings.setColorFilter(t.textSecondary)
        tvPracticeTitle.setTextColor(t.textPrimary)
        tvPracticeProgressText.setTextColor(t.textTertiary)

        tvPracticeTitle.text = when {
            bookmarkOnly -> "북마크 복습"
            weakOnly -> "약점 복습"
            searchQuery.isNotBlank() -> "\"$searchQuery\""
            selectedEnv == ENV_CUSTOM -> if (selectedCategory == "전체") "내 자료" else selectedCategory
            selectedCategory == "전체" -> selectedEnv
            else -> selectedCategory
        }

        // Progress bar styling
        progressTrack.background = roundedBgInt(t.surfaceMuted, 2)
        progressFill.background = roundedBgInt(t.accent, 2)

        // Dock styling
        practiceDockDivider.setBackgroundColor(t.divider)
        practiceDock.setBackgroundColor(t.navBg)
        btnDockPrev.setColorFilter(t.textSecondary)
        btnDockNext.setColorFilter(t.textSecondary)
        btnDockSpeakerWrap.background = ovalBg(t.surfaceMuted)
        ivDockSpeaker.setColorFilter(t.textPrimary)
        btnDockSpeed.background = ovalBg(t.surfaceMuted)
        btnDockSpeed.setTextColor(t.textPrimary)
        btnDockSpeed.text = "${speechRate}x"
        btnManualFinish.background = roundedBgInt(t.success, 14)
        btnManualFinish.setTextColor(t.onAccent)
        btnManualCancel.background = roundedBgInt(t.surfaceMuted, 14)
        btnManualCancel.setTextColor(t.textSecondary)
        tvDockCaption.setTextColor(t.textTertiary)

        // Result sheet styling
        resultSheetCard.background = borderedBg(t.cardBg, t.divider, 14)
        btnResultClose.setColorFilter(t.textTertiary)
        resultSheetCard.visibility = if (resultCardVisible) View.VISIBLE else View.GONE

        updatePracticeDockMicUi()

        if (list.isEmpty()) {
            tvPracticeProgressText.text = "0 / 0"
            tvModePill.visibility = View.GONE
            partnerBubbleCard.visibility = View.GONE
            mainCard.background = roundedBgInt(t.cardBg, 18)
            tvCardBadge.text = "비어 있음"
            tvCardBadge.setTextColor(t.textSecondary)
            tvCardBadge.background = roundedBgInt(t.surfaceMuted, 8)
            tvCardKr.text = "연습할 문장이 없습니다."
            tvCardKr.setTextColor(t.textPrimary)
            tvCardEn.text = ""
            tvCardTip.text = ""
            return
        }

        if (currentIndex !in list.indices) currentIndex = 0
        tvPracticeProgressText.text = "${currentIndex + 1} / ${list.size}"
        progressTrack.post {
            val ratio = (currentIndex + 1).toFloat() / list.size.coerceAtLeast(1)
            progressFill.layoutParams = FrameLayout.LayoutParams((progressTrack.width * ratio).toInt().coerceAtLeast(dp(6)), FrameLayout.LayoutParams.MATCH_PARENT)
        }

        val item = list[currentIndex]
        val isCustomMode = (selectedEnv == ENV_CUSTOM)
        val tikiVisual = isTikiTakaVisualActive()
        val isAiTurn = isAiPartnerTurn(item)

        // Top Mode Pill
        tvModePill.visibility = View.VISIBLE
        tvModePill.background = roundedBgInt(t.accentSoft, 20)
        tvModePill.setTextColor(t.accentText)
        tvModePill.text = when {
            isShadowing -> "쉐도잉 반복 중 · 더보기에서 중지"
            isHandsFree -> "핸즈프리 진행 중 · 더보기에서 중지"
            tikiVisual -> if (isRoleSwapped) "티키타카 · 상대방 역할 (탭하여 교대)" else "티키타카 · 내 역할 (탭하여 교대)"
            else -> "선택 집중 · 전체 문장 목록"
        }

        // Partner Chat Bubble
        if (tikiVisual) {
            partnerBubbleCard.visibility = View.VISIBLE
            partnerBubbleCard.background = roundedBgInt(t.partnerBubbleBg, 16)
            tvPartnerMeta.setTextColor(t.textSecondary)
            tvPartnerEn.setTextColor(t.textPrimary)
            tvPartnerKr.setTextColor(t.textSecondary)
            btnPartnerPlay.setColorFilter(t.accent)

            val partnerForBubble = findPartnerForCurrentBubble(list, currentIndex)
            if (partnerForBubble != null) {
                val voiceInfo = partnerVoiceDisplayLabel(effectivePartnerVoiceSlot())
                tvPartnerMeta.text = when {
                    isAiTurn && isPartnerSpeaking -> "상대방 말하는 중 · $voiceInfo"
                    dialogueFinishedFlag -> "상대방 마무리 · $voiceInfo"
                    else -> "상대방 · $voiceInfo"
                }
                btnPartnerPlay.visibility = View.VISIBLE
                tvPartnerEn.text = buildClickableSentence(partnerForBubble.en, t.textPrimary, usePartnerVoice = true)
                tvPartnerEn.movementMethod = LinkMovementMethod.getInstance()
                tvPartnerKr.text = partnerForBubble.kr
                tvPartnerKr.visibility = View.VISIBLE
            } else {
                tvPartnerMeta.text = if (isRoleSwapped) "역할 교대 · 내가 먼저 시작" else "대화 시작"
                btnPartnerPlay.visibility = View.GONE
                tvPartnerEn.movementMethod = null
                tvPartnerEn.text = "아래 문장을 먼저 영어로 말해 대화를 시작해 보세요."
                tvPartnerKr.visibility = View.GONE
            }
        } else {
            partnerBubbleCard.visibility = View.GONE
        }

        // Main Sentence Card
        mainCard.background = if (t.isDark) borderedBg(t.cardBg, t.divider, 18) else roundedBgInt(t.cardBg, 18)
        val nextItemSameCat = list.getOrNull(currentIndex + 1)?.takeIf {
            it.env == item.env && it.category == item.category && !isAiPartnerTurn(it)
        }
        val mainCardItem = if (tikiVisual && isAiTurn && nextItemSameCat != null) nextItemSameCat else item
        val mainCardIsAi = isAiPartnerTurn(mainCardItem)
        val mainCardIsWeak = itemKey(mainCardItem) in weakSet

        when {
            isShadowing || isHandsFree -> {
                tvCardBadge.text = if (isAiTurn) "상대방 대사" else "내 대사"
                tvCardBadge.setTextColor(t.accentText); tvCardBadge.background = roundedBgInt(t.accentSoft, 8)
            }
            tikiVisual -> {
                when {
                    dialogueFinishedFlag -> {
                        tvCardBadge.text = "대화 완료"
                        tvCardBadge.setTextColor(t.success); tvCardBadge.background = roundedBgInt(t.successSoft, 8)
                    }
                    isAiTurn && nextItemSameCat != null -> {
                        tvCardBadge.text = if (isPartnerSpeaking) "곧 내 차례" else "내 차례 준비"
                        tvCardBadge.setTextColor(t.textSecondary); tvCardBadge.background = roundedBgInt(t.surfaceMuted, 8)
                    }
                    isAiTurn && nextItemSameCat == null -> {
                        tvCardBadge.text = "상대방 마무리"
                        tvCardBadge.setTextColor(t.textSecondary); tvCardBadge.background = roundedBgInt(t.surfaceMuted, 8)
                    }
                    else -> {
                        tvCardBadge.text = if (mainCardIsWeak) "내 차례 · 약점" else "내 차례"
                        tvCardBadge.setTextColor(if (mainCardIsWeak) t.danger else t.accentText)
                        tvCardBadge.background = roundedBgInt(if (mainCardIsWeak) t.dangerSoft else t.accentSoft, 8)
                    }
                }
            }
            else -> {
                val baseTag = if (isCustomMode) "내 자료" else if (mainCardItem.speaker.equals("Partner", true)) "상대방 문장" else "내 문장"
                tvCardBadge.text = if (mainCardIsWeak) "$baseTag · 약점" else baseTag
                tvCardBadge.setTextColor(if (mainCardIsWeak) t.danger else t.accentText)
                tvCardBadge.background = roundedBgInt(if (mainCardIsWeak) t.dangerSoft else t.accentSoft, 8)
            }
        }

        btnCardHideEn.setImageResource(if (hideEnglish) R.drawable.ic_eye_off else R.drawable.ic_eye)
        btnCardHideEn.setColorFilter(if (hideEnglish) t.accent else t.textTertiary)
        btnCardBookmark.setImageResource(if (mainCardItem.bookmarked) R.drawable.ic_bookmark_filled else R.drawable.ic_bookmark_outline)
        btnCardBookmark.setColorFilter(if (mainCardItem.bookmarked) t.warning else t.textTertiary)

        tvCardKr.setTextSize(TypedValue.COMPLEX_UNIT_SP, if (isLargeFont) 17f else 14.5f)
        tvCardEn.setTextSize(TypedValue.COMPLEX_UNIT_SP, if (isLargeFont) 23f else 20f)
        tvCardKr.setTextColor(t.textSecondary)
        tvCardTip.setTextColor(t.textTertiary)

        if (tikiVisual && dialogueFinishedFlag) {
            tvCardKr.text = "이 상황의 대화를 끝까지 완료했습니다."
            tvCardEn.movementMethod = null
            tvCardEn.text = "처음부터 다시 대화하기"
            tvCardEn.setTextColor(t.accent)
            tvCardEn.isClickable = true
            tvCardEn.setOnClickListener { restartCurrentCategoryDialogue() }
            tvCardTip.text = "상단 역할 버튼을 눌러 반대 역할로도 연습해 보세요."
            return
        }

        if (tikiVisual && isAiTurn && nextItemSameCat == null) {
            tvCardKr.text = if (isPartnerSpeaking) "상대방의 마무리 대사를 듣고 있습니다." else "상단 스피커를 누르면 마무리 대사가 재생됩니다."
            tvCardEn.setOnClickListener(null)
            tvCardEn.setTextColor(t.textSecondary)
            tvCardEn.text = buildClickableSentence(mainCardItem.en, t.textSecondary, usePartnerVoice = true)
            tvCardEn.movementMethod = LinkMovementMethod.getInstance()
            tvCardTip.text = mainCardItem.tip
            return
        }

        tvCardKr.text = mainCardItem.kr
        val shouldMask = hideEnglish && !revealTemp && (tikiVisual || !isAiTurn)
        if (shouldMask) {
            tvCardEn.movementMethod = null
            tvCardEn.text = "탭하여 영어 문장 보기"
            tvCardEn.setTextColor(t.accent)
            tvCardEn.isClickable = true
            tvCardEn.setOnClickListener { revealTemp = true; renderPractice() }
        } else {
            tvCardEn.setOnClickListener(null)
            tvCardEn.setTextColor(t.textPrimary)
            tvCardEn.text = buildClickableSentence(mainCardItem.en, t.textPrimary, usePartnerVoice = mainCardIsAi)
            tvCardEn.movementMethod = LinkMovementMethod.getInstance()
        }
        tvCardTip.text = mainCardItem.tip
        tvCardTip.visibility = if (mainCardItem.tip.isNotBlank()) View.VISIBLE else View.GONE
    }

    private fun updatePracticeDockMicUi() {
        val t = uiTheme
        if (sttInputMode == STT_MODE_PTT) {
            dockPttRow.visibility = View.VISIBLE
            dockManualActiveRow.visibility = View.GONE
            if (isPttHolding || isSttListening) {
                btnDockMicWrap.background = ovalBg(t.success)
                ivDockMic.setImageResource(R.drawable.ic_mic)
                ivDockMic.setColorFilter(Color.WHITE)
                tvDockCaption.text = "듣는 중 · 손을 떼면 채점"
            } else {
                btnDockMicWrap.background = ovalBg(t.accent)
                ivDockMic.setImageResource(R.drawable.ic_mic)
                ivDockMic.setColorFilter(t.onAccent)
                tvDockCaption.text = "꾹 눌러서 말하기"
            }
        } else {
            if (isSttListening) {
                dockPttRow.visibility = View.GONE
                dockManualActiveRow.visibility = View.VISIBLE
                btnManualFinish.text = if (sttInputMode == STT_MODE_MANUAL) "말하기 완료 · 채점" else "지금 채점하기"
                tvDockCaption.text = if (sttInputMode == STT_MODE_MANUAL) "잠시 생각해도 끊기지 않습니다" else "말이 끝나면 자동 채점됩니다"
            } else {
                dockPttRow.visibility = View.VISIBLE
                dockManualActiveRow.visibility = View.GONE
                btnDockMicWrap.background = ovalBg(t.accent)
                ivDockMic.setImageResource(R.drawable.ic_mic)
                ivDockMic.setColorFilter(t.onAccent)
                tvDockCaption.text = if (sttInputMode == STT_MODE_MANUAL) "탭하여 말하기 (여유 모드)" else "탭하여 말하기"
            }
        }
    }

    // ==================== PRACTICE MORE MENU (⋮) ====================
    private fun showPracticeMoreMenu() {
        val isCustomOrFiltered = (selectedEnv == ENV_CUSTOM || bookmarkOnly || weakOnly || searchQuery.isNotBlank())
        val options = mutableListOf<String>()
        if (!isCustomOrFiltered) {
            options.add(if (isTikiTakaMode) "선택 집중 모드로 전환 (문장 목록)" else "티키타카 대화 모드로 전환")
            if (isTikiTakaActiveContext()) {
                options.add(if (isRoleSwapped) "역할 교대 해제 (기본 나 역할)" else "역할 교대 (상대방 역할 말하기)")
            }
        } else {
            options.add("전체 문장 목록 보기")
        }
        options.add(if (isShadowing) "쉐도잉 자동 반복 중지" else "쉐도잉 자동 반복 시작")
        options.add(if (isHandsFree) "핸즈프리 따라말하기 중지" else "핸즈프리 따라말하기 시작")
        options.add("녹음 및 억양(Pitch) 분석")
        options.add("틀린 단어 모아보기 (${wrongWords.size})")
        if (selectedEnv == ENV_CUSTOM && getActiveList().getOrNull(currentIndex) != null) {
            options.add("현재 문장 수정 / 삭제")
        }

        dialogBuilder()
            .setTitle("연습 도구")
            .setItems(options.toTypedArray()) { _, which ->
                when (options[which]) {
                    "선택 집중 모드로 전환 (문장 목록)" -> {
                        stopAllAudio(false); isTikiTakaMode = false; savePrefs(); showScreen(AppScreen.FOCUS_LIST)
                    }
                    "티키타카 대화 모드로 전환" -> {
                        stopAllAudio(false); isTikiTakaMode = true; dialogueFinishedFlag = false; savePrefs()
                        resetFeedbackPanels(); renderPractice(); startCurrentTikiTakaTurnIfPartner()
                    }
                    "역할 교대 (상대방 역할 말하기)", "역할 교대 해제 (기본 나 역할)" -> toggleRoleSwap()
                    "전체 문장 목록 보기" -> showScreen(AppScreen.FOCUS_LIST)
                    "쉐도잉 자동 반복 시작" -> startShadowing()
                    "쉐도잉 자동 반복 중지" -> stopAutoLoops()
                    "핸즈프리 따라말하기 시작" -> startHandsFree()
                    "핸즈프리 따라말하기 중지" -> stopAutoLoops()
                    "녹음 및 억양(Pitch) 분석" -> showPitchAnalysisDialog()
                    "틀린 단어 모아보기 (${wrongWords.size})" -> showWrongWordsDialog()
                    "현재 문장 수정 / 삭제" -> getActiveList().getOrNull(currentIndex)?.let { showAddOrEditCustomSentenceDialog(it) }
                }
            }
            .show()
    }

    // Dedicated Pitch / Recording Dialog (keeps Practice screen pure & uncluttered!)
    private fun showPitchAnalysisDialog() {
        if (activePitchDialog?.isShowing == true) return
        val t = uiTheme
        val item = getActivePracticeTargetItem() ?: return

        val outer = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(18), dp(14), dp(18), dp(10))
        }
        outer.addView(TextView(this).apply {
            text = item.en
            setTextColor(t.textPrimary); textSize = 14.5f; setTypeface(null, Typeface.BOLD); setLineSpacing(0f, 1.25f)
        })
        outer.addView(spaceV(12))

        val graph = PitchGraphView(this).apply {
            applyTheme(t)
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(135))
        }
        outer.addView(graph)
        outer.addView(spaceV(10))

        val summaryTv = TextView(this).apply {
            text = "녹음 버튼을 눌러 문장을 말한 뒤 중지하면 원어민과 내 억양을 비교합니다."
            setTextColor(t.textSecondary); textSize = 12.5f; setLineSpacing(0f, 1.25f)
        }
        outer.addView(summaryTv)
        outer.addView(spaceV(14))

        val btnRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        val btnRec = Button(this).apply {
            text = if (isRecording) "중지 · 분석" else "억양 녹음"
            setTextColor(t.onAccent); textSize = 13f; setTypeface(null, Typeface.BOLD); isAllCaps = false
            background = roundedBgInt(if (isRecording) t.danger else t.accent, 11)
            layoutParams = LinearLayout.LayoutParams(0, dp(42), 1.2f)
            setOnClickListener { toggleRecording() }
        }
        val btnPlay = makeTonalBtn("내 발음", 0.9f) { playMyRecording() }
        val btnAb = makeTonalBtn("A/B 비교", 0.95f) { startABCompare() }
        btnRow.addView(btnRec); btnRow.addView(space(8)); btnRow.addView(btnPlay); btnRow.addView(space(8)); btnRow.addView(btnAb)
        outer.addView(btnRow)

        activePitchGraphView = graph
        activePitchSummaryView = summaryTv
        activePitchRecBtn = btnRec

        activePitchDialog = dialogBuilder()
            .setTitle("녹음 · 억양 분석")
            .setView(outer)
            .setPositiveButton("닫기", null)
            .setOnDismissListener {
                if (isRecording) stopPcmRecordingSilently()
                activePitchGraphView = null
                activePitchSummaryView = null
                activePitchRecBtn = null
                activePitchDialog = null
            }
            .show()
    }

    // ==================== WRONG WORDS COLLECTION & DRILL ====================
    private fun extractCleanWordForWrongList(rawToken: String): String {
        val cleaned = rawToken.replace('’', '\'').trim { !it.isLetterOrDigit() && it != '\'' && it != '-' }
        if (cleaned.length !in 2..40) return ""
        if (cleaned.count { it in 'A'..'Z' || it in 'a'..'z' } < 2) return ""
        val upperCount = cleaned.count { it in 'A'..'Z' }
        val hasInnerUpper = cleaned.drop(1).any { it in 'A'..'Z' }
        return if (upperCount >= 2 || hasInnerUpper) cleaned else cleaned.lowercase(Locale.US)
    }

    private fun recordWrongWord(rawToken: String) {
        val word = extractCleanWordForWrongList(rawToken)
        if (word.isBlank()) return
        wrongWords.removeAll { it.equals(word, ignoreCase = true) }
        wrongWords.add(0, word)
        while (wrongWords.size > MAX_WRONG_WORDS) wrongWords.removeAt(wrongWords.lastIndex)
    }

    private fun removeWrongWord(word: String) {
        wrongWords.removeAll { it.equals(word, ignoreCase = true) }
        passedDrillWords.remove(word.lowercase(Locale.US))
        savePrefs()
        if (currentScreen == AppScreen.HOME) renderHomeBody()
        activeWrongWordsRefresh?.invoke()
    }

    private fun stopWrongWordLoop() {
        isWrongWordLooping = false
        wrongWordLoopRunnable?.let { handler.removeCallbacks(it) }; wrongWordLoopRunnable = null
        tts?.stop()
    }

    private fun showWrongWordsDialog() {
        if (activeWrongWordsDialog?.isShowing == true) return
        val t = uiTheme
        stopAllAudio(false); stopWrongWordLoop(); passedDrillWords.clear()

        val outer = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(16), dp(12), dp(16), dp(8)) }
        val tvBanner = TextView(this).apply {
            text = "단어를 눌러 1.0x 발음을 듣거나 마이크 아이콘으로 재도전하세요."
            setTextColor(t.textSecondary); textSize = 12f; setPadding(dp(12), dp(8), dp(12), dp(8))
            background = roundedBgInt(t.surfaceMuted, 10)
        }
        outer.addView(tvBanner); outer.addView(spaceV(10))

        val listH = (resources.displayMetrics.heightPixels * 0.40f).toInt().coerceIn(dp(160), dp(300))
        val scroll = ScrollView(this).apply { layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, listH) }
        val container = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        scroll.addView(container)
        outer.addView(scroll); outer.addView(spaceV(10))

        val bottomRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        val btnLoop = Button(this).apply {
            text = "전체 연속 듣기"; setTextColor(t.onAccent); textSize = 13f; setTypeface(null, Typeface.BOLD); isAllCaps = false
            background = roundedBgInt(t.accent, 10); layoutParams = LinearLayout.LayoutParams(0, dp(42), 1.2f)
        }
        val btnClear = makeTonalBtn("전체 삭제", 0.85f) {}
        bottomRow.addView(btnLoop); bottomRow.addView(space(8)); bottomRow.addView(btnClear)
        outer.addView(bottomRow)

        lateinit var refresh: () -> Unit
        refresh = {
            container.removeAllViews()
            btnLoop.text = if (isWrongWordLooping) "연속 듣기 중지" else "전체 연속 듣기 (${wrongWords.size})"
            btnLoop.background = roundedBgInt(if (isWrongWordLooping) t.warning else t.accent, 10)
            btnClear.isEnabled = wrongWords.isNotEmpty()
            btnClear.alpha = if (wrongWords.isNotEmpty()) 1f else 0.45f

            if (wrongWords.isEmpty()) {
                container.addView(TextView(this).apply {
                    text = "모아둔 틀린 단어가 없습니다."
                    setTextColor(t.textTertiary); textSize = 13.5f; gravity = Gravity.CENTER; setPadding(dp(12), dp(28), dp(12), dp(28))
                })
            } else {
                wrongWords.toList().forEachIndexed { idx, word ->
                    if (idx > 0) container.addView(spaceV(8))
                    val isPassed = word.lowercase(Locale.US) in passedDrillWords
                    val isDrilling = drillTargetWord?.equals(word, true) == true
                    val row = LinearLayout(this).apply {
                        orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; setPadding(dp(12), dp(8), dp(8), dp(8))
                        background = when {
                            isDrilling -> borderedBg(t.accentSoft, t.accent, 11)
                            isPassed -> borderedBg(t.successSoft, t.success, 11)
                            else -> roundedBgInt(t.surfaceMuted, 11)
                        }
                    }
                    row.addView(TextView(this).apply {
                        text = word; setTextColor(if (isPassed) t.success else t.textPrimary); textSize = 14.5f; setTypeface(null, Typeface.BOLD)
                        layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
                        setOnClickListener { stopWrongWordLoop(); speakSingleWordAt1x(word, false) }
                    })
                    row.addView(makeIconBtn(R.drawable.ic_speaker, 34, t.textSecondary) { stopWrongWordLoop(); speakSingleWordAt1x(word, false) })
                    row.addView(makeIconBtn(if (isDrilling) R.drawable.ic_stop else R.drawable.ic_mic, 34, if (isDrilling) t.accent else t.textSecondary) {
                        stopWrongWordLoop()
                        if (isDrilling && isSttListening) { cancelStt(); drillTargetWord = null; refresh() }
                        else startSingleWordDrillStt(word)
                    })
                    row.addView(makeIconBtn(R.drawable.ic_close, 34, t.textTertiary) {
                        stopWrongWordLoop()
                        if (drillTargetWord?.equals(word, true) == true) { cancelStt(); drillTargetWord = null }
                        removeWrongWord(word)
                    })
                    container.addView(row)
                }
            }
        }

        btnLoop.setOnClickListener {
            if (isWrongWordLooping) { stopWrongWordLoop(); refresh() }
            else {
                if (wrongWords.isEmpty()) return@setOnClickListener
                if (!ttsReady) { Toast.makeText(this, "음성 엔진 준비 중입니다.", Toast.LENGTH_SHORT).show(); return@setOnClickListener }
                stopAllAudio(false); isWrongWordLooping = true; wrongWordLoopIndex = 0; refresh(); speakNextWrongWordInLoop()
            }
        }
        btnClear.setOnClickListener {
            if (wrongWords.isEmpty()) return@setOnClickListener
            dialogBuilder()
                .setTitle("틀린 단어 전체 삭제")
                .setMessage("모아둔 틀린 단어 ${wrongWords.size}개를 모두 삭제할까요?")
                .setPositiveButton("삭제") { _, _ ->
                    stopWrongWordLoop(); cancelStt(); drillTargetWord = null
                    wrongWords.clear(); passedDrillWords.clear(); savePrefs(); refresh()
                }
                .setNegativeButton("취소", null)
                .show()
        }

        activeWrongWordsRefresh = refresh
        activeWrongWordBannerUpdate = { msg -> tvBanner.text = msg }
        refresh()

        activeWrongWordsDialog = dialogBuilder()
            .setTitle("틀린 단어 모아보기")
            .setView(outer)
            .setPositiveButton("닫기", null)
            .setOnDismissListener {
                stopWrongWordLoop()
                if (drillTargetWord != null) { cancelStt(); drillTargetWord = null }
                activeWrongWordsRefresh = null; activeWrongWordBannerUpdate = null; activeWrongWordsDialog = null
            }
            .show()
    }

    private fun speakNextWrongWordInLoop() {
        if (!isWrongWordLooping || wrongWords.isEmpty()) {
            stopWrongWordLoop(); activeWrongWordsRefresh?.invoke(); if (currentScreen == AppScreen.HOME) renderHomeBody(); return
        }
        if (wrongWordLoopIndex >= wrongWords.size) {
            stopWrongWordLoop(); activeWrongWordBannerUpdate?.invoke("전체 틀린 단어 듣기를 완료했습니다.")
            activeWrongWordsRefresh?.invoke(); if (currentScreen == AppScreen.HOME) renderHomeBody(); return
        }
        val word = wrongWords[wrongWordLoopIndex]
        activeWrongWordBannerUpdate?.invoke("연속 듣기 (${wrongWordLoopIndex + 1}/${wrongWords.size}): $word")
        applyVoiceSlot(effectiveExampleVoiceSlot(), rate = 1.0f)
        tts?.speak(word, TextToSpeech.QUEUE_FLUSH, null, "WRONG_WORD_LOOP")
    }

    private fun startSingleWordDrillStt(word: String) {
        if (!hasMicPermission()) {
            drillTargetWord = word; pendingMicAction = "DRILL"
            micPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO); return
        }
        if (speechRecognizer == null) {
            initSpeechRecognizer()
            if (speechRecognizer == null) { Toast.makeText(this, "음성인식 서비스를 사용할 수 없습니다.", Toast.LENGTH_LONG).show(); return }
        }
        stopAllAudio(false)
        drillTargetWord = word; isSttListening = true
        activeWrongWordBannerUpdate?.invoke("\"$word\" 발음해 보세요...")
        activeWrongWordsRefresh?.invoke()
        if (currentScreen == AppScreen.HOME) renderHomeBody()

        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, "en-US")
            putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 5)
            putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
            putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_COMPLETE_SILENCE_LENGTH_MILLIS, 2200L)
        }
        try { speechRecognizer?.startListening(intent) } catch (_: Exception) {
            isSttListening = false; drillTargetWord = null
            activeWrongWordBannerUpdate?.invoke("음성인식을 시작할 수 없습니다.")
            activeWrongWordsRefresh?.invoke()
        }
    }

    private fun evaluateSingleWordDrill(targetWord: String, candidates: List<String>) {
        drillTargetWord = null; isSttListening = false
        val targetParts = expandAndNormalize(targetWord).split(Regex("\\s+")).filter { it.isNotBlank() }
        val spokenSet = candidates.flatMap { buildExpandedTokenSet(expandAndNormalize(it)) }.toSet()
        val matched = targetParts.isNotEmpty() && (
            targetParts.all { it in spokenSet } || targetParts.all { p -> p in spokenSet || isPhoneticallyClose(p, spokenSet) }
            )
        val heard = candidates.firstOrNull().orEmpty()
        if (matched) {
            passedDrillWords.add(targetWord.lowercase(Locale.US))
            activeWrongWordBannerUpdate?.invoke("\"$targetWord\" 통과 (인식: \"$heard\") · 우측 X 버튼으로 바로 삭제할 수 있습니다.")
        } else {
            activeWrongWordBannerUpdate?.invoke("\"$targetWord\" 다시 도전해 보세요 (인식: \"$heard\")")
        }
        activeWrongWordsRefresh?.invoke()
        if (currentScreen == AppScreen.HOME) renderHomeBody()
    }

    // ==================== TIKI-TAKA & ROLE SWAP ====================
    private fun toggleRoleSwap() {
        if (!isTikiTakaActiveContext()) return
        stopAllAudio(false); dialogueFinishedFlag = false; resultCardVisible = false
        isRoleSwapped = !isRoleSwapped
        val list = getActiveList()
        if (list.isNotEmpty()) {
            val cur = list[currentIndex]
            currentIndex = list.indexOfFirst { it.env == cur.env && it.category == cur.category }.coerceAtLeast(0)
        }
        savePrefs(); resetFeedbackPanels(); renderPractice()
        Toast.makeText(this, if (isRoleSwapped) "역할 교대: 상대방 역할을 직접 말합니다." else "기본 역할(나)로 돌아왔습니다.", Toast.LENGTH_SHORT).show()
        startCurrentTikiTakaTurnIfPartner()
    }

    private fun startCurrentTikiTakaTurnIfPartner() {
        if (!isTikiTakaActiveContext()) return
        val item = getActiveList().getOrNull(currentIndex) ?: return
        if (isAiPartnerTurn(item)) {
            if (!ttsReady) { pendingPartnerSpeak = true; renderPractice(); return }
            isPartnerSpeaking = true; renderPractice(); speakCurrent("TIKITAKA_PARTNER")
        }
    }

    private fun findPartnerForCurrentBubble(list: List<DialogueItem>, index: Int): DialogueItem? {
        val cur = list.getOrNull(index) ?: return null
        if (isAiPartnerTurn(cur)) return cur
        val prev = list.getOrNull(index - 1)
        return if (prev != null && prev.env == cur.env && prev.category == cur.category && isAiPartnerTurn(prev)) prev else null
    }

    private fun replayPartnerBubble() {
        val list = getActiveList()
        val partnerItem = findPartnerForCurrentBubble(list, currentIndex) ?: return
        if (!ttsReady) { Toast.makeText(this, "음성 엔진 준비 중입니다.", Toast.LENGTH_SHORT).show(); return }
        stopAllAudio(false); applyVoiceSlot(partnerVoiceSlot, speechRate)
        val cur = list.getOrNull(currentIndex)
        if (isTikiTakaActiveContext() && !dialogueFinishedFlag && cur != null && isAiPartnerTurn(cur)) {
            isPartnerSpeaking = true; renderPractice()
            tts?.speak(partnerItem.en, TextToSpeech.QUEUE_FLUSH, null, "TIKITAKA_PARTNER")
        } else {
            tts?.speak(partnerItem.en, TextToSpeech.QUEUE_FLUSH, null, "PARTNER_REPLAY")
        }
    }

    private fun navigateTurn(delta: Int) {
        val list = getActiveList()
        if (list.isEmpty()) return
        val wasFinished = dialogueFinishedFlag
        stopAllAudio(false); dialogueFinishedFlag = false; resultCardVisible = false

        if (!isTikiTakaActiveContext()) {
            currentIndex = (currentIndex + delta + list.size) % list.size
            resetFeedbackPanels(); renderPractice(); savePrefs(); return
        }

        val n = list.size; val cur = list[currentIndex]
        val nextIdx = if (delta > 0) {
            if (wasFinished) (currentIndex + 1) % n
            else {
                val nxt = list.getOrNull(currentIndex + 1)
                val showingPair = isAiPartnerTurn(cur) && nxt != null && nxt.env == cur.env && nxt.category == cur.category && !isAiPartnerTurn(nxt)
                if (showingPair) (currentIndex + 2) % n else (currentIndex + 1) % n
            }
        } else {
            val prev = list.getOrNull(currentIndex - 1)
            val onPairSecond = !isAiPartnerTurn(cur) && prev != null && prev.env == cur.env && prev.category == cur.category && isAiPartnerTurn(prev)
            var target = if (onPairSecond) (currentIndex - 2 + n) % n else (currentIndex - 1 + n) % n
            val targetItem = list[target]; val beforeTarget = list.getOrNull(target - 1)
            if (!isAiPartnerTurn(targetItem) && beforeTarget != null && beforeTarget.env == targetItem.env && beforeTarget.category == targetItem.category && isAiPartnerTurn(beforeTarget)) {
                target -= 1
            }
            target
        }

        currentIndex = nextIdx
        resetFeedbackPanels(); renderPractice(); savePrefs(); startCurrentTikiTakaTurnIfPartner()
    }

    private fun restartCurrentCategoryDialogue() {
        val list = getActiveList()
        if (list.isEmpty()) return
        val cur = list[currentIndex]
        val firstOfCat = list.indexOfFirst { it.env == cur.env && it.category == cur.category }.coerceAtLeast(0)
        stopAllAudio(false); dialogueFinishedFlag = false; resultCardVisible = false
        currentIndex = firstOfCat; resetFeedbackPanels(); renderPractice(); savePrefs()
        if (isTikiTakaActiveContext()) startCurrentTikiTakaTurnIfPartner()
    }

    // ==================== SETTINGS DIALOG (3 THEMES + VOICE 1~4 + STT MODE) ====================
    private fun showSettingsDialog() {
        if (activeSettingsDialog?.isShowing == true) return
        stopAllAudio(false)
        val t = uiTheme

        val scroll = ScrollView(this)
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(10), dp(20), dp(12))
        }
        scroll.addView(root)

        fun sectionTitle(txt: String) = TextView(this).apply {
            text = txt; setTextColor(t.accentText); textSize = 12.5f; setTypeface(null, Typeface.BOLD)
            setPadding(0, dp(14), 0, dp(6))
        }

        // 1. 화면 디자인 테마 3종 선택 (클린 라이트 기본 / 퓨어 다크 / 웜 오프화이트)
        root.addView(sectionTitle("화면 테마"))
        val rgTheme = RadioGroup(this).apply { orientation = RadioGroup.VERTICAL }
        val themeRadioIds = mutableListOf<Int>()
        ThemeRegistry.themes.forEach { preset ->
            val rb = RadioButton(this).apply {
                id = View.generateViewId()
                text = "${preset.title}\n${preset.description}"
                setTextColor(t.textPrimary); textSize = 13f; setPadding(dp(6), dp(5), 0, dp(5))
            }
            themeRadioIds.add(rb.id)
            rgTheme.addView(rb)
        }
        rgTheme.check(themeRadioIds[appThemeIndex.coerceIn(0, themeRadioIds.lastIndex)])
        rgTheme.setOnCheckedChangeListener { _, checkedId ->
            val idx = themeRadioIds.indexOf(checkedId)
            if (idx >= 0 && idx != appThemeIndex) {
                appThemeIndex = idx
                savePrefs()
                activeSettingsDialog?.dismiss()
                showScreen(currentScreen)
                handler.post { if (!isDestroyed && !isFinishing) showSettingsDialog() }
            }
        }
        root.addView(rgTheme)

        // 2. 말하기 인식 방식
        root.addView(sectionTitle("말하기 인식 방식"))
        val rgStt = RadioGroup(this).apply { orientation = RadioGroup.VERTICAL }
        val rbPtt = RadioButton(this).apply {
            id = View.generateViewId(); text = "꾹 눌러서 말하기 (추천)\n누르는 동안 계속 듣고 손을 떼면 채점"
            setTextColor(t.textPrimary); textSize = 13f; setPadding(dp(6), dp(4), 0, dp(4))
        }
        val rbManual = RadioButton(this).apply {
            id = View.generateViewId(); text = "여유 모드 (시작/완료 버튼)\n생각해도 끊기지 않고 완료를 눌러 채점"
            setTextColor(t.textPrimary); textSize = 13f; setPadding(dp(6), dp(4), 0, dp(4))
        }
        val rbAuto = RadioButton(this).apply {
            id = View.generateViewId(); text = "자동 종료 모드 (말 멈춤 시 자동 채점)"
            setTextColor(t.textPrimary); textSize = 13f; setPadding(dp(6), dp(4), 0, dp(4))
        }
        rgStt.addView(rbPtt); rgStt.addView(rbManual); rgStt.addView(rbAuto)
        rgStt.check(when (sttInputMode) { STT_MODE_MANUAL -> rbManual.id; STT_MODE_AUTO -> rbAuto.id; else -> rbPtt.id })
        rgStt.setOnCheckedChangeListener { _, checkedId ->
            sttInputMode = when (checkedId) { rbManual.id -> STT_MODE_MANUAL; rbAuto.id -> STT_MODE_AUTO; else -> STT_MODE_PTT }
            savePrefs()
            if (currentScreen == AppScreen.PRACTICE) updatePracticeDockMicUi()
        }
        root.addView(rgStt)

        // 3. 문장 글자 크기
        root.addView(sectionTitle("문장 글자 크기"))
        val rgFont = RadioGroup(this).apply { orientation = RadioGroup.HORIZONTAL }
        val rbF1 = RadioButton(this).apply { id = View.generateViewId(); text = "보통"; setTextColor(t.textPrimary); textSize = 13f; setPadding(dp(4), 0, dp(18), 0) }
        val rbF2 = RadioButton(this).apply { id = View.generateViewId(); text = "크게"; setTextColor(t.textPrimary); textSize = 13f }
        rgFont.addView(rbF1); rgFont.addView(rbF2)
        rgFont.check(if (isLargeFont) rbF2.id else rbF1.id)
        rgFont.setOnCheckedChangeListener { _, checkedId ->
            isLargeFont = (checkedId == rbF2.id); savePrefs()
            if (currentScreen == AppScreen.PRACTICE) renderPractice()
        }
        root.addView(rgFont)

        // 4. 상대방 음성 선택 (음성 1 ~ 4)
        root.addView(sectionTitle("상대방 음성 선택 (음성 1 ~ 4)"))
        val rgVoice = RadioGroup(this).apply { orientation = RadioGroup.VERTICAL }
        val rbV1 = RadioButton(this).apply { id = View.generateViewId(); text = "음성 1 (여성 · 기본)"; setTextColor(t.textPrimary); textSize = 13f; setPadding(dp(6), dp(3), 0, dp(3)) }
        val rbV2 = RadioButton(this).apply { id = View.generateViewId(); text = "음성 2 (남성 · 기본)"; setTextColor(t.textPrimary); textSize = 13f; setPadding(dp(6), dp(3), 0, dp(3)) }
        val rbV3 = RadioButton(this).apply { id = View.generateViewId(); setTextColor(t.textPrimary); textSize = 13f; setPadding(dp(6), dp(3), 0, dp(3)) }
        val rbV4 = RadioButton(this).apply { id = View.generateViewId(); setTextColor(t.textPrimary); textSize = 13f; setPadding(dp(6), dp(3), 0, dp(3)) }
        rgVoice.addView(rbV1); rgVoice.addView(rbV2); rgVoice.addView(rbV3); rgVoice.addView(rbV4)
        root.addView(rgVoice)

        val vBtnRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; setPadding(0, dp(6), 0, dp(4)) }
        vBtnRow.addView(makeTonalBtn("음성1 듣기", 1f) { speakPreview(VOICE_FEMALE, "Hello, how can I help you today?") })
        vBtnRow.addView(space(6))
        vBtnRow.addView(makeTonalBtn("음성2 듣기", 1f) { speakPreview(VOICE_MALE, "Hello, how can I help you today?") })
        vBtnRow.addView(space(6))
        vBtnRow.addView(Button(this).apply {
            text = "음성 3·4 지정"; setTextColor(t.onAccent); textSize = 12.5f; setTypeface(null, Typeface.BOLD); isAllCaps = false
            background = roundedBgInt(t.accent, 10); layoutParams = LinearLayout.LayoutParams(0, dp(40), 1.25f)
            setOnClickListener { showCustomVoicePickerDialog() }
        })
        root.addView(vBtnRow)

        val tvVoiceNote = TextView(this).apply { setTextColor(t.textSecondary); textSize = 11.5f; setPadding(0, dp(3), 0, dp(4)) }
        root.addView(tvVoiceNote)

        var suppressVoice = false
        val refreshSettingsVoice = {
            suppressVoice = true
            val v3Ok = isCustomSlotInstalled(VOICE_CUSTOM_3)
            val v4Ok = isCustomSlotInstalled(VOICE_CUSTOM_4)
            rbV3.text = when {
                voice3Id.isBlank() -> "음성 3 (미지정)"
                v3Ok -> "음성 3 (${voice3Label.ifBlank { "사용자 지정" }})"
                else -> "음성 3 (${voice3Label.ifBlank { "미설치" }} · 음성 1 폴백)"
            }
            rbV3.isEnabled = v3Ok; rbV3.alpha = if (v3Ok) 1f else 0.5f

            rbV4.text = when {
                voice4Id.isBlank() -> "음성 4 (미지정)"
                v4Ok -> "음성 4 (${voice4Label.ifBlank { "사용자 지정" }})"
                else -> "음성 4 (${voice4Label.ifBlank { "미설치" }} · 음성 1 폴백)"
            }
            rbV4.isEnabled = v4Ok; rbV4.alpha = if (v4Ok) 1f else 0.5f

            rgVoice.check(when (effectivePartnerVoiceSlot()) {
                VOICE_MALE -> rbV2.id; VOICE_CUSTOM_3 -> rbV3.id; VOICE_CUSTOM_4 -> rbV4.id; else -> rbV1.id
            })
            tvVoiceNote.text = "오프라인 영어 음성 ${offlineEnglishVoices.size}개 감지됨"
            suppressVoice = false
        }
        refreshSettingsVoice()
        activeSettingsVoiceRefresh = refreshSettingsVoice

        rgVoice.setOnCheckedChangeListener { _, checkedId ->
            if (suppressVoice) return@setOnCheckedChangeListener
            partnerVoiceSlot = when (checkedId) {
                rbV2.id -> VOICE_MALE
                rbV3.id -> if (isCustomSlotInstalled(VOICE_CUSTOM_3)) VOICE_CUSTOM_3 else VOICE_FEMALE
                rbV4.id -> if (isCustomSlotInstalled(VOICE_CUSTOM_4)) VOICE_CUSTOM_4 else VOICE_FEMALE
                else -> VOICE_FEMALE
            }
            savePrefs()
            if (currentScreen == AppScreen.PRACTICE) renderPractice()
        }

        // 5. 티키타카 통과 기준
        root.addView(sectionTitle("티키타카 통과 기준"))
        val rgPass = RadioGroup(this).apply { orientation = RadioGroup.HORIZONTAL }
        val rbP60 = RadioButton(this).apply { id = View.generateViewId(); text = "60%"; setTextColor(t.textPrimary); textSize = 13f; setPadding(dp(2), 0, dp(12), 0) }
        val rbP70 = RadioButton(this).apply { id = View.generateViewId(); text = "70% (추천)"; setTextColor(t.textPrimary); textSize = 13f; setPadding(dp(2), 0, dp(12), 0) }
        val rbP80 = RadioButton(this).apply { id = View.generateViewId(); text = "80%"; setTextColor(t.textPrimary); textSize = 13f }
        rgPass.addView(rbP60); rgPass.addView(rbP70); rgPass.addView(rbP80)
        rgPass.check(when (tikiTakaPassThreshold) { 60 -> rbP60.id; 80 -> rbP80.id; else -> rbP70.id })
        rgPass.setOnCheckedChangeListener { _, checkedId ->
            tikiTakaPassThreshold = when (checkedId) { rbP60.id -> 60; rbP80.id -> 80; else -> 70 }
            savePrefs()
        }
        root.addView(rgPass)

        root.addView(CheckBox(this).apply {
            text = "상대방 말 끝난 뒤 자동 마이크 켜기 (여유/자동 모드)"
            isChecked = autoMicAfterPartner; setTextColor(t.textSecondary); textSize = 12f
            setOnCheckedChangeListener { _, checked -> autoMicAfterPartner = checked; savePrefs() }
        })

        // 6. 앱 정보
        root.addView(sectionTitle("앱 정보"))
        root.addView(TextView(this).apply {
            text = "Speaking Trainer ${getAppVersionDisplay()}\n제작: Made by JB\n기본 ${defaultItems.size}문장 (9개 환경 · 45개 주제) · 내 자료 ${customItems.size}문장"
            setTextColor(t.textSecondary); textSize = 12f; setLineSpacing(0f, 1.3f)
            setPadding(dp(12), dp(10), dp(12), dp(10))
            background = roundedBgInt(t.surfaceMuted, 10)
        })

        activeSettingsDialog = dialogBuilder()
            .setTitle("설정")
            .setView(scroll)
            .setPositiveButton("닫기", null)
            .setOnDismissListener { activeSettingsVoiceRefresh = null; activeSettingsDialog = null }
            .show()
    }

    private fun showCustomVoicePickerDialog() {
        if (activeVoicePickerDialog?.isShowing == true) return
        stopAllAudio(false)
        val t = uiTheme

        val outer = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(16), dp(10), dp(16), dp(8)) }
        val statusBox = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL; setPadding(dp(12), dp(10), dp(12), dp(10))
            background = roundedBgInt(t.surfaceMuted, 11)
        }
        outer.addView(statusBox); outer.addView(spaceV(10))

        val tvHeader = TextView(this).apply {
            setTextColor(t.textSecondary); textSize = 12f; setTypeface(null, Typeface.BOLD); setPadding(dp(2), 0, dp(2), dp(6))
        }
        outer.addView(tvHeader)

        val listH = (resources.displayMetrics.heightPixels * 0.36f).toInt().coerceIn(dp(140), dp(270))
        val scroll = ScrollView(this).apply { layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, listH) }
        val container = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        scroll.addView(container)
        outer.addView(scroll); outer.addView(spaceV(10))

        val extRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        extRow.addView(Button(this).apply {
            text = "기기에서 음성 더 받기"; setTextColor(t.onAccent); textSize = 12.5f; setTypeface(null, Typeface.BOLD); isAllCaps = false
            background = roundedBgInt(t.accent, 10); layoutParams = LinearLayout.LayoutParams(0, dp(40), 1.15f)
            setOnClickListener { openDeviceTtsInstallData() }
        })
        extRow.addView(space(8))
        extRow.addView(makeTonalBtn("TTS 엔진 설정", 0.95f) { openDeviceTtsSettings() })
        outer.addView(extRow)

        outer.addView(TextView(this).apply {
            text = "음성을 추가 설치하거나 엔진을 바꾸고 돌아오면 목록이 자동 새로고침됩니다."
            setTextColor(t.textTertiary); textSize = 11f; setPadding(dp(2), dp(6), dp(2), 0)
        })

        fun slotRow(slotNum: Int, savedId: String, savedLabel: String, onClear: () -> Unit): LinearLayout {
            val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; setPadding(0, dp(2), 0, dp(2)) }
            val ok = isCustomSlotInstalled(slotNum)
            row.addView(TextView(this).apply {
                text = when {
                    savedId.isBlank() -> "음성 $slotNum: 미지정"
                    ok -> "음성 $slotNum: ${savedLabel.ifBlank { "사용자 지정" }}"
                    else -> "음성 $slotNum: ${savedLabel.ifBlank { "미설치" }} (음성 1 폴백)"
                }
                setTextColor(when { savedId.isBlank() -> t.textSecondary; ok -> t.success; else -> t.warning })
                textSize = 12.5f; layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            })
            if (savedId.isNotBlank()) {
                row.addView(TextView(this).apply {
                    text = "비우기"; setTextColor(t.danger); textSize = 12f; setTypeface(null, Typeface.BOLD)
                    setPadding(dp(8), dp(4), dp(4), dp(4)); setOnClickListener { onClear() }
                })
            }
            return row
        }

        lateinit var refresh: () -> Unit
        refresh = {
            statusBox.removeAllViews()
            statusBox.addView(slotRow(VOICE_CUSTOM_3, voice3Id, voice3Label) { clearCustomVoiceSlot(VOICE_CUSTOM_3); refresh() })
            statusBox.addView(slotRow(VOICE_CUSTOM_4, voice4Id, voice4Label) { clearCustomVoiceSlot(VOICE_CUSTOM_4); refresh() })
            tvHeader.text = "내장 오프라인 영어 음성 (${offlineEnglishVoices.size}개)"
            container.removeAllViews()

            if (offlineEnglishVoices.isEmpty()) {
                container.addView(TextView(this).apply {
                    text = "설치된 오프라인 영어 TTS 음성이 없습니다.\n아래 버튼에서 오프라인 영어 음성을 설치해 주세요."
                    setTextColor(t.textSecondary); textSize = 13f; gravity = Gravity.CENTER; setPadding(dp(8), dp(20), dp(8), dp(20))
                })
            } else {
                offlineEnglishVoices.forEachIndexed { idx, opt ->
                    if (idx > 0) container.addView(spaceV(6))
                    val is3 = (voice3Id == opt.id); val is4 = (voice4Id == opt.id)
                    val row = LinearLayout(this).apply {
                        orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; setPadding(dp(12), dp(8), dp(8), dp(8))
                        background = if (is3 || is4) borderedBg(t.accentSoft, t.accent, 10) else roundedBgInt(t.surfaceMuted, 10)
                    }
                    row.addView(TextView(this).apply {
                        text = buildString { append(opt.label); if (is3) append(" [3]"); if (is4) append(" [4]") }
                        setTextColor(t.textPrimary); textSize = 13f; setTypeface(null, if (is3 || is4) Typeface.BOLD else Typeface.NORMAL)
                        layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
                    })
                    row.addView(makeIconBtn(R.drawable.ic_speaker, 34, t.accent) { previewOfflineVoice(opt) })
                    row.addView(space(4))
                    row.addView(makePillTag(if (is3) "3해제" else "음성3", is3) {
                        if (is3) clearCustomVoiceSlot(VOICE_CUSTOM_3) else assignCustomVoiceSlot(VOICE_CUSTOM_3, opt); refresh()
                    })
                    row.addView(space(4))
                    row.addView(makePillTag(if (is4) "4해제" else "음성4", is4) {
                        if (is4) clearCustomVoiceSlot(VOICE_CUSTOM_4) else assignCustomVoiceSlot(VOICE_CUSTOM_4, opt); refresh()
                    })
                    container.addView(row)
                }
            }
        }

        refresh()
        activeVoicePickerRefresh = refresh

        activeVoicePickerDialog = dialogBuilder()
            .setTitle("오프라인 영어 음성 (음성 3 · 4)")
            .setView(outer)
            .setPositiveButton("완료", null)
            .setOnDismissListener { activeVoicePickerRefresh = null; activeVoicePickerDialog = null }
            .show()
    }

    private fun assignCustomVoiceSlot(slot: Int, option: OfflineVoiceOption) {
        val cleanLabel = sanitizeTextField(option.label, 40)
        when (slot) {
            VOICE_CUSTOM_3 -> {
                if (voice4Id == option.id) { voice4Id = ""; voice4Label = "" }
                voice3Id = option.id; voice3Label = cleanLabel
            }
            VOICE_CUSTOM_4 -> {
                if (voice3Id == option.id) { voice3Id = ""; voice3Label = "" }
                voice4Id = option.id; voice4Label = cleanLabel
            }
        }
        partnerVoiceSlot = slot; savePrefs()
        if (currentScreen == AppScreen.PRACTICE) renderPractice()
        activeSettingsVoiceRefresh?.invoke()
        Toast.makeText(this, "음성 $slot 지정: $cleanLabel", Toast.LENGTH_SHORT).show()
    }

    private fun clearCustomVoiceSlot(slot: Int) {
        when (slot) {
            VOICE_CUSTOM_3 -> { voice3Id = ""; voice3Label = "" }
            VOICE_CUSTOM_4 -> { voice4Id = ""; voice4Label = "" }
        }
        if (partnerVoiceSlot == slot) partnerVoiceSlot = VOICE_FEMALE
        savePrefs()
        if (currentScreen == AppScreen.PRACTICE) renderPractice()
        activeSettingsVoiceRefresh?.invoke()
    }

    private fun previewOfflineVoice(option: OfflineVoiceOption) {
        if (!ttsReady) { Toast.makeText(this, "음성 엔진 준비 중입니다.", Toast.LENGTH_SHORT).show(); return }
        stopAllAudio(false)
        try { tts?.voice = option.voice } catch (_: Exception) { tts?.language = Locale.US }
        tts?.setPitch(1.0f); tts?.setSpeechRate(speechRate)
        tts?.speak("Hello, nice to meet you. How can I help you today?", TextToSpeech.QUEUE_FLUSH, null, "VOICE_PREVIEW")
    }

    private fun openDeviceTtsInstallData() {
        stopAllAudio(false); needsTtsReloadOnResume = true
        try { startActivity(Intent(TextToSpeech.Engine.ACTION_INSTALL_TTS_DATA)) } catch (_: Exception) { openDeviceTtsSettings() }
    }

    private fun openDeviceTtsSettings() {
        stopAllAudio(false); needsTtsReloadOnResume = true
        try { startActivity(Intent("com.android.settings.TTS_SETTINGS")) }
        catch (_: Exception) {
            try { startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)) }
            catch (_: Exception) {
                try { startActivity(Intent(Settings.ACTION_SETTINGS)) }
                catch (_: Exception) { needsTtsReloadOnResume = false; Toast.makeText(this, "TTS 설정을 열 수 없습니다.", Toast.LENGTH_SHORT).show() }
            }
        }
    }

    private fun initTtsEngine(notifyUser: Boolean) {
        val gen = ++ttsGeneration; ttsReady = false; notifyTtsReloadResult = notifyUser
        try { tts?.stop() } catch (_: Exception) {}
        try { tts?.shutdown() } catch (_: Exception) {}
        tts = TextToSpeech(this) { status ->
            handler.post { if (!isDestroyed && !isFinishing && gen == ttsGeneration) handleTtsInitialized(status, gen) }
        }
    }

    private fun reinitializeTts(notifyUser: Boolean) { stopAllAudio(false); initTtsEngine(notifyUser) }

    // --- Clickable 1.0x Single Word Pronunciation ---
    private fun speakSingleWordAt1x(rawToken: String, usePartnerVoice: Boolean = false) {
        val cleanWord = rawToken.trim().trim { ch -> !ch.isLetterOrDigit() && ch != '\'' && ch != '-' }
        if (cleanWord.isBlank()) return
        if (!ttsReady) { Toast.makeText(this, "음성 엔진 준비 중입니다.", Toast.LENGTH_SHORT).show(); return }
        stopAllAudio(false)
        applyVoiceSlot(if (usePartnerVoice) partnerVoiceSlot else effectiveExampleVoiceSlot(), 1.0f)
        tts?.speak(cleanWord, TextToSpeech.QUEUE_FLUSH, null, "SINGLE_WORD_1X")
        Toast.makeText(this, "\"$cleanWord\" (1.0x)", Toast.LENGTH_SHORT).show()
    }

    private fun buildClickableSentence(sentence: String, textColor: Int, usePartnerVoice: Boolean = false): SpannableStringBuilder {
        val sb = SpannableStringBuilder(sentence)
        for (match in Regex("[A-Za-z0-9'’-]+").findAll(sentence)) {
            val word = match.value.replace('’', '\'')
            val span = object : ClickableSpan() {
                override fun onClick(widget: View) { speakSingleWordAt1x(word, usePartnerVoice = usePartnerVoice) }
                override fun updateDrawState(ds: TextPaint) { ds.color = textColor; ds.isUnderlineText = false }
            }
            sb.setSpan(span, match.range.first, match.range.last + 1, Spannable.SPAN_EXCLUSIVE_EXCLUSIVE)
        }
        return sb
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
                item.kr.contains(searchQuery, true) || item.en.contains(searchQuery, true) ||
                item.category.contains(searchQuery, true) || item.env.contains(searchQuery, true)
            envOk && catOk && bmOk && wkOk && qOk
        }
    }

    private fun resetFeedbackPanels() {
        revealTemp = false
        resultCardVisible = false
        resultSheetCard.visibility = View.GONE
        pitchJobCounter.incrementAndGet()
        activePitchGraphView?.setContours(emptyList(), emptyList())
    }

    private fun showResultSheet(header: String, body: CharSequence, headerColor: Int = uiTheme.textPrimary) {
        resultCardVisible = true
        tvResultHeader.text = header
        tvResultHeader.setTextColor(headerColor)
        tvResultBody.text = body
        tvResultBody.setTextColor(uiTheme.textSecondary)
        tvResultBody.movementMethod = LinkMovementMethod.getInstance()
        resultSheetCard.visibility = View.VISIBLE
    }

    // ==================== UNIFIED AUDIO CLEANUP ====================
    private fun stopPlayback() {
        abCompareRunnable?.let { handler.removeCallbacks(it) }; abCompareRunnable = null
        tikiTakaAdvanceRunnable?.let { handler.removeCallbacks(it) }; tikiTakaAdvanceRunnable = null
        autoMicRunnable?.let { handler.removeCallbacks(it) }; autoMicRunnable = null
        synthTimeoutRunnable?.let { handler.removeCallbacks(it) }; synthTimeoutRunnable = null
        stopWrongWordLoop()
        isPartnerSpeaking = false
        try { mediaPlayer?.stop() } catch (_: Exception) {}
        try { mediaPlayer?.release() } catch (_: Exception) {}
        mediaPlayer = null
    }

    private fun cancelStt() {
        sttRestartRunnable?.let { handler.removeCallbacks(it) }; sttRestartRunnable = null
        sttFinishFallbackRunnable?.let { handler.removeCallbacks(it) }; sttFinishFallbackRunnable = null
        sttFinishRequested = false; isPttHolding = false
        accumulatedTopChunks.clear(); accumulatedAllCandidates.clear(); lastPartialText = ""
        if (isSttListening) {
            try { speechRecognizer?.cancel() } catch (_: Exception) {}
            isSttListening = false
            updatePracticeDockMicUi()
        }
    }

    private fun stopAllAudio(keepRecording: Boolean) {
        stopAutoLoops(); stopPlayback(); cancelStt()
        if (!keepRecording && isRecording) stopPcmRecordingSilently()
    }

    // ==================== TTS ENGINE ====================
    override fun onInit(status: Int) {
        val gen = ttsGeneration
        handler.post { if (!isDestroyed && !isFinishing && gen == ttsGeneration) handleTtsInitialized(status, gen) }
    }

    private fun handleTtsInitialized(status: Int, gen: Int) {
        if (status != TextToSpeech.SUCCESS) {
            ttsReady = false; offlineEnglishVoices = emptyList(); offlineVoiceById = emptyMap()
            if (currentScreen == AppScreen.PRACTICE) renderPractice()
            activeVoicePickerRefresh?.invoke(); activeSettingsVoiceRefresh?.invoke()
            if (notifyTtsReloadResult) { notifyTtsReloadResult = false; Toast.makeText(this, "TTS 엔진 초기화에 실패했습니다.", Toast.LENGTH_LONG).show() }
            return
        }

        resolveGenderVoices()
        val usRes = tts?.setLanguage(Locale.US) ?: TextToSpeech.LANG_NOT_SUPPORTED
        var langOk = (usRes != TextToSpeech.LANG_MISSING_DATA && usRes != TextToSpeech.LANG_NOT_SUPPORTED)
        if (!langOk) {
            val altLocale = offlineEnglishVoices.firstOrNull()?.voice?.locale ?: Locale.ENGLISH
            val altRes = tts?.setLanguage(altLocale) ?: TextToSpeech.LANG_NOT_SUPPORTED
            langOk = (altRes != TextToSpeech.LANG_MISSING_DATA && altRes != TextToSpeech.LANG_NOT_SUPPORTED)
        }
        ttsReady = langOk || offlineEnglishVoices.isNotEmpty()
        if (!ttsReady) Toast.makeText(this, "기기에 영어 TTS 음성 데이터가 없습니다.", Toast.LENGTH_LONG).show()

        if (currentScreen == AppScreen.PRACTICE) renderPractice()
        activeVoicePickerRefresh?.invoke(); activeSettingsVoiceRefresh?.invoke()
        if (notifyTtsReloadResult) {
            notifyTtsReloadResult = false
            Toast.makeText(this, "오프라인 영어 음성 목록 갱신됨 (${offlineEnglishVoices.size}개)", Toast.LENGTH_SHORT).show()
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
                                    resetFeedbackPanels(); renderPractice(); savePrefs(); speakCurrent("SHADOW_ITEM")
                                }
                            }
                        }
                        "HANDSFREE_ITEM" -> {
                            if (isHandsFree) {
                                val item = getActiveList().getOrNull(currentIndex)
                                val pauseMs = ((item?.en?.split(Regex("\\s+"))?.size ?: 6) * 430L + 1400L).coerceIn(2200L, 6500L)
                                tvDockCaption.text = "따라 말해 보세요..."
                                val nextTask = Runnable {
                                    if (isHandsFree) {
                                        val list = getActiveList()
                                        if (list.isNotEmpty()) {
                                            currentIndex = (currentIndex + 1) % list.size
                                            resetFeedbackPanels(); renderPractice(); savePrefs(); speakCurrent("HANDSFREE_ITEM")
                                        }
                                    }
                                }
                                handsFreeRunnable = nextTask
                                handler.postDelayed(nextTask, pauseMs)
                            }
                        }
                        "WRONG_WORD_LOOP" -> {
                            if (isWrongWordLooping) {
                                wrongWordLoopIndex++
                                val task = Runnable { speakNextWrongWordInLoop() }
                                wrongWordLoopRunnable = task
                                handler.postDelayed(task, 1100L)
                            }
                        }
                        "TIKITAKA_PARTNER" -> {
                            isPartnerSpeaking = false
                            if (isTikiTakaActiveContext()) {
                                val list = getActiveList()
                                val cur = list.getOrNull(currentIndex)
                                val next = list.getOrNull(currentIndex + 1)
                                if (cur != null && next != null && next.env == cur.env && next.category == cur.category) {
                                    currentIndex += 1; revealTemp = false; renderPractice(); savePrefs()
                                    if (isAiPartnerTurn(next)) {
                                        startCurrentTikiTakaTurnIfPartner()
                                    } else if (autoMicAfterPartner && sttInputMode != STT_MODE_PTT && hasMicPermission()) {
                                        val micTask = Runnable {
                                            if (isTikiTakaActiveContext() && !isSttListening && !isRecording) startSttSession(false)
                                        }
                                        autoMicRunnable = micTask
                                        handler.postDelayed(micTask, 450L)
                                    }
                                } else {
                                    dialogueFinishedFlag = true; renderPractice()
                                }
                            } else renderPractice()
                        }
                        "AB_COMPARE" -> {
                            val delayedPlay = Runnable { playMyRecording() }
                            abCompareRunnable = delayedPlay; handler.postDelayed(delayedPlay, 350L)
                        }
                        "SYNTH_REF" -> {
                            synthTimeoutRunnable?.let { handler.removeCallbacks(it) }; synthTimeoutRunnable = null
                            runPitchAnalysisInBackground()
                        }
                    }
                }
            }
            override fun onError(utteranceId: String?) {
                handler.post {
                    if (isDestroyed || isFinishing || gen != ttsGeneration) return@post
                    when (utteranceId) {
                        "TIKITAKA_PARTNER" -> { isPartnerSpeaking = false; renderPractice() }
                        "SYNTH_REF" -> { synthTimeoutRunnable?.let { handler.removeCallbacks(it) }; synthTimeoutRunnable = null; runPitchAnalysisInBackground() }
                        "WRONG_WORD_LOOP" -> { stopWrongWordLoop(); activeWrongWordsRefresh?.invoke(); if (currentScreen == AppScreen.HOME) renderHomeBody() }
                    }
                }
            }
        })

        if (pendingPartnerSpeak && ttsReady) { pendingPartnerSpeak = false; startCurrentTikiTakaTurnIfPartner() }
    }

    private fun isOfflineInstalledEnglishVoice(v: Voice): Boolean {
        if (!v.locale?.language.equals("en", ignoreCase = true)) return false
        if (v.isNetworkConnectionRequired) return false
        val feats = v.features.orEmpty()
        if (feats.contains(TextToSpeech.Engine.KEY_FEATURE_NOT_INSTALLED)) return false
        if (feats.any { it.equals("notInstalled", ignoreCase = true) }) return false
        return true
    }

    private fun countryKoreanLabel(locale: Locale?): String = when (locale?.country?.uppercase(Locale.US).orEmpty()) {
        "US" -> "미국"; "GB", "UK" -> "영국"; "AU" -> "호주"; "IN" -> "인도"; "CA" -> "캐나다"
        "IE" -> "아일랜드"; "NZ" -> "뉴질랜드"; "SG" -> "싱가포르"; "ZA" -> "남아공"; "PH" -> "필리핀"
        else -> locale?.getDisplayCountry(Locale.KOREAN)?.takeIf { it.isNotBlank() } ?: "영어"
    }

    private fun countrySortOrder(locale: Locale?): Int = when (locale?.country?.uppercase(Locale.US).orEmpty()) {
        "US" -> 0; "GB", "UK" -> 1; "AU" -> 2; "CA" -> 3; "IN" -> 4; "IE" -> 5; "NZ" -> 6; else -> 9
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
            builtOptions.add(OfflineVoiceOption(v.name, finalLabel, v))
            byId[v.name] = v
        }
        offlineEnglishVoices = builtOptions
        offlineVoiceById = byId

        val offlineUs = sortedOffline.filter { it.locale?.country.equals("US", true) }
        val pool = when { offlineUs.size >= 2 -> offlineUs; sortedOffline.size >= 2 -> sortedOffline; offlineUs.isNotEmpty() -> offlineUs; else -> sortedOffline }
        val matchedFemale = pool.firstOrNull { detectVoiceGender(it) == "여성" }
        val matchedMale = pool.firstOrNull { it.name != matchedFemale?.name && detectVoiceGender(it) == "남성" }
        if (matchedFemale != null && matchedMale != null) {
            femaleVoice = matchedFemale; maleVoice = matchedMale; hasDistinctGenderVoices = true
        } else if (pool.size >= 2) {
            femaleVoice = matchedFemale ?: pool[0]
            maleVoice = matchedMale ?: pool.firstOrNull { it.name != femaleVoice?.name } ?: pool[1]
            hasDistinctGenderVoices = (matchedFemale != null && matchedMale != null)
        } else {
            femaleVoice = pool.firstOrNull(); maleVoice = pool.firstOrNull(); hasDistinctGenderVoices = false
        }
        if (voice3Id.isNotBlank()) builtOptions.firstOrNull { it.id == voice3Id }?.let { voice3Label = it.label }
        if (voice4Id.isNotBlank()) builtOptions.firstOrNull { it.id == voice4Id }?.let { voice4Label = it.label }
    }

    private fun applyVoiceSlot(slot: Int, rate: Float) {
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
        } else tts?.language = Locale.US
        val pitch = if (hasDistinctGenderVoices) (if (effectiveSlot == VOICE_FEMALE) 1.02f else 0.96f) else (if (effectiveSlot == VOICE_FEMALE) 1.12f else 0.82f)
        tts?.setPitch(pitch); tts?.setSpeechRate(rate)
    }

    private fun speakPreview(slot: Int, sampleText: String) {
        if (!ttsReady) { Toast.makeText(this, "음성 엔진 준비 중입니다.", Toast.LENGTH_SHORT).show(); return }
        stopAllAudio(false); applyVoiceSlot(slot, speechRate)
        tts?.speak(sampleText, TextToSpeech.QUEUE_FLUSH, null, "VOICE_PREVIEW")
    }

    private fun configureVoiceForItem(item: DialogueItem, overrideRate: Float? = null) {
        applyVoiceSlot(if (isAiPartnerTurn(item)) partnerVoiceSlot else effectiveExampleVoiceSlot(), overrideRate ?: speechRate)
    }

    private fun getActivePracticeTargetItem(): DialogueItem? {
        val list = getActiveList()
        val item = list.getOrNull(currentIndex) ?: return null
        if (isTikiTakaActiveContext() && isAiPartnerTurn(item)) {
            val next = list.getOrNull(currentIndex + 1)
            if (next != null && next.env == item.env && next.category == item.category && !isAiPartnerTurn(next)) return next
        }
        return item
    }

    private fun speakCurrent(utteranceId: String) {
        if (!ttsReady) { Toast.makeText(this, "음성 엔진 준비 중입니다.", Toast.LENGTH_SHORT).show(); return }
        if (dialogueFinishedFlag && utteranceId == "SINGLE_ITEM") { Toast.makeText(this, "이 상황 대화가 완료되었습니다.", Toast.LENGTH_SHORT).show(); return }
        val useDirectIndex = utteranceId == "TIKITAKA_PARTNER" || utteranceId == "SHADOW_ITEM" || utteranceId == "HANDSFREE_ITEM"
        val item = (if (useDirectIndex) getActiveList().getOrNull(currentIndex) else getActivePracticeTargetItem()) ?: return
        configureVoiceForItem(item)
        tts?.speak(item.en, TextToSpeech.QUEUE_FLUSH, null, utteranceId)
    }

    private fun startShadowing() {
        if (getActiveList().isEmpty() || !ttsReady) return
        stopAllAudio(false); dialogueFinishedFlag = false; isShadowing = true
        renderPractice(); speakCurrent("SHADOW_ITEM")
    }

    private fun startHandsFree() {
        if (getActiveList().isEmpty() || !ttsReady) return
        stopAllAudio(false); dialogueFinishedFlag = false; isHandsFree = true
        Toast.makeText(this, "핸즈프리 모드: 원음 후 따라 말할 시간을 자동으로 줍니다.", Toast.LENGTH_SHORT).show()
        renderPractice(); speakCurrent("HANDSFREE_ITEM")
    }

    private fun stopAutoLoops() {
        val wasRunning = isShadowing || isHandsFree
        isShadowing = false; isHandsFree = false
        handsFreeRunnable?.let { handler.removeCallbacks(it) }; handsFreeRunnable = null
        tts?.stop()
        if (wasRunning && !isDestroyed && !isFinishing && currentScreen == AppScreen.PRACTICE) renderPractice()
    }

    private fun startABCompare() {
        val targetItem = getActivePracticeTargetItem() ?: return
        if (!userWavFile.exists() || userWavFile.length() <= 44L || recordedItemKey != itemKey(targetItem)) {
            Toast.makeText(this, "먼저 현재 문장을 녹음해 주세요.", Toast.LENGTH_SHORT).show(); return
        }
        stopAllAudio(false); speakCurrent("AB_COMPARE")
    }

    // ==================== 16kHz PCM RECORDING & PITCH ANALYSIS ====================
    private fun toggleRecording() {
        if (!hasMicPermission()) { pendingMicAction = "RECORD"; micPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO); return }
        if (getActiveList().isEmpty()) return
        stopAllAudio(keepRecording = true)
        if (!isRecording) startPcmRecording() else stopPcmRecordingAndAnalyze()
    }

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

    private fun startPcmRecording() {
        val sampleRate = 16000
        val minBuf = AudioRecord.getMinBufferSize(sampleRate, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT).coerceAtLeast(4096)
        try {
            val recorder = createAudioRecorder(sampleRate, minBuf * 2)
            if (recorder == null) { Toast.makeText(this, "마이크 초기화에 실패했습니다.", Toast.LENGTH_LONG).show(); return }
            audioRecord = recorder; isRecording = true
            recordedItemKey = getActivePracticeTargetItem()?.let { itemKey(it) }
            activePitchRecBtn?.apply { text = "중지 · 분석"; background = roundedBgInt(uiTheme.danger, 11) }
            activePitchSummaryView?.text = "녹음 중입니다. 문장을 말한 뒤 중지 버튼을 누르세요."
            recorder.startRecording()
            recordThread = Thread { writePcmToWav(recorder, userWavFile, sampleRate, minBuf) }.apply { start() }
        } catch (_: SecurityException) {
            Toast.makeText(this, "마이크 권한이 필요합니다.", Toast.LENGTH_SHORT).show()
        } catch (_: Exception) {
            Toast.makeText(this, "녹음을 시작할 수 없습니다.", Toast.LENGTH_SHORT).show()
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
            handler.post { if (!isDestroyed && !isFinishing && isRecording) stopPcmRecordingAndAnalyze() }
        }
    }

    private fun stopPcmRecordingSilently() {
        isRecording = false
        try { audioRecord?.stop() } catch (_: Exception) {}
        try { recordThread?.join(700) } catch (_: Exception) {}
        try { audioRecord?.release() } catch (_: Exception) {}
        audioRecord = null; recordThread = null
        activePitchRecBtn?.apply { text = "억양 녹음"; background = roundedBgInt(uiTheme.accent, 11) }
    }

    private fun stopPcmRecordingAndAnalyze() {
        stopPcmRecordingSilently()
        val item = getActivePracticeTargetItem() ?: return
        activePitchSummaryView?.text = "원어민 억양과 비교 분석 중..."
        if (tts != null && ttsReady) {
            if (refWavFile.exists()) refWavFile.delete()
            configureVoiceForItem(item, overrideRate = 1.0f)
            val res = tts?.synthesizeToFile(item.en, Bundle(), refWavFile, "SYNTH_REF")
            if (res != TextToSpeech.SUCCESS) runPitchAnalysisInBackground()
            else {
                val timeoutTask = Runnable { synthTimeoutRunnable = null; runPitchAnalysisInBackground() }
                synthTimeoutRunnable = timeoutTask; handler.postDelayed(timeoutTask, 3500L)
            }
        } else runPitchAnalysisInBackground()
    }

    private fun runPitchAnalysisInBackground() {
        val item = getActivePracticeTargetItem() ?: return
        val jobId = pitchJobCounter.incrementAndGet()
        val targetEn = item.en
        Thread {
            try {
                val userAudio = readWavSamples(userWavFile)
                if (userAudio == null || userAudio.first.size < 1600) {
                    handler.post { if (!isDestroyed && !isFinishing && pitchJobCounter.get() == jobId) activePitchSummaryView?.text = "녹음 길이가 너무 짧습니다." }
                    return@Thread
                }
                val userResult = extractNormalizedContour(userAudio.first, userAudio.second, 60)
                val refAudio = readWavSamples(refWavFile)
                val refContour = if (refAudio != null && refAudio.first.size >= 1600) extractNormalizedContour(refAudio.first, refAudio.second, 60).contour else emptyList()

                val wordCount = targetEn.split(Regex("\\s+")).count { it.isNotBlank() }
                val wpm = ((wordCount / userResult.activeDurationSec.coerceAtLeast(0.5f)) * 60f).toInt()
                val speedFeedback = when { wpm < 95 -> "조금 느림 (${wpm} WPM)"; wpm > 185 -> "조금 빠름 (${wpm} WPM)"; else -> "자연스러운 속도 (${wpm} WPM)" }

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

                val summaryText = "${contourScoreStr}${endingFeedback}\n속도: $speedFeedback"
                handler.post {
                    if (!isDestroyed && !isFinishing && pitchJobCounter.get() == jobId) {
                        activePitchGraphView?.setContours(refContour, userResult.contour)
                        activePitchSummaryView?.text = summaryText
                    }
                }
            } catch (_: Exception) {
                handler.post { if (!isDestroyed && !isFinishing && pitchJobCounter.get() == jobId) activePitchSummaryView?.text = "억양 분석 중 오류가 발생했습니다." }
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

    private fun playMyRecording() {
        val targetItem = getActivePracticeTargetItem()
        if (!userWavFile.exists() || userWavFile.length() <= 44L) { Toast.makeText(this, "먼저 현재 문장을 녹음해 주세요.", Toast.LENGTH_SHORT).show(); return }
        if (targetItem != null && recordedItemKey != null && recordedItemKey != itemKey(targetItem)) { Toast.makeText(this, "현재 문장의 녹음이 없습니다.", Toast.LENGTH_SHORT).show(); return }
        stopAllAudio(false)
        try {
            mediaPlayer = MediaPlayer().apply {
                setDataSource(userWavFile.absolutePath)
                setOnCompletionListener { mp -> try { mp.release() } catch (_: Exception) {}; if (mediaPlayer === mp) mediaPlayer = null }
                prepare(); start()
            }
        } catch (_: Exception) { Toast.makeText(this, "녹음 재생 오류. 다시 녹음해 주세요.", Toast.LENGTH_SHORT).show() }
    }

    // ==================== PUSH-TO-TALK + CONTINUOUS STT ====================
    private fun handlePttPressDown() {
        if (isPttHolding) return
        pttPressStartMs = System.currentTimeMillis()
        isPttHolding = true
        startSttSession(fromPtt = true)
    }

    private fun handlePttRelease() {
        if (!isPttHolding) return
        isPttHolding = false
        if (!isSttListening) { updatePracticeDockMicUi(); return }
        val heldMs = System.currentTimeMillis() - pttPressStartMs
        if (heldMs < 350L && accumulatedTopChunks.isEmpty() && lastPartialText.isBlank()) {
            cancelStt()
            showResultSheet("안내", "마이크 버튼을 꾹 누른 채로 말씀하고, 다 말하면 손을 떼세요.", uiTheme.accentText)
            return
        }
        requestSttFinishAndGrade()
    }

    private fun isContinuousActive(): Boolean =
        (sttInputMode == STT_MODE_PTT && isPttHolding) || sttInputMode == STT_MODE_MANUAL

    private fun initSpeechRecognizer() {
        if (!SpeechRecognizer.isRecognitionAvailable(this)) return
        speechRecognizer = SpeechRecognizer.createSpeechRecognizer(this).apply {
            setRecognitionListener(object : RecognitionListener {
                override fun onReadyForSpeech(params: Bundle?) { if (drillTargetWord == null) updateLiveListeningBanner() }
                override fun onBeginningOfSpeech() {}
                override fun onRmsChanged(rmsdB: Float) {}
                override fun onBufferReceived(buffer: ByteArray?) {}
                override fun onEndOfSpeech() {
                    if (drillTargetWord != null) activeWrongWordBannerUpdate?.invoke("발음 확인 중...")
                    else if (sttFinishRequested || !isContinuousActive()) showResultSheet("채점 중", "발음을 분석하고 있습니다...", uiTheme.accentText)
                }
                override fun onError(error: Int) {
                    if (error == SpeechRecognizer.ERROR_RECOGNIZER_BUSY) { try { speechRecognizer?.cancel() } catch (_: Exception) {} }

                    val drillWord = drillTargetWord
                    if (drillWord != null) {
                        drillTargetWord = null; isSttListening = false
                        activeWrongWordBannerUpdate?.invoke("\"$drillWord\" 인식이 잘 안 됐습니다. 다시 시도해 보세요.")
                        activeWrongWordsRefresh?.invoke(); if (currentScreen == AppScreen.HOME) renderHomeBody()
                        return
                    }

                    val isSoftCutoff = (error == SpeechRecognizer.ERROR_SPEECH_TIMEOUT || error == SpeechRecognizer.ERROR_NO_MATCH)
                    if (isSttListening && isContinuousActive() && !sttFinishRequested && isSoftCutoff) {
                        if (canContinueSttSession()) { scheduleNextSttSegment(); return }
                        else if (accumulatedTopChunks.isNotEmpty() || lastPartialText.isNotBlank()) { finalizeAccumulatedStt(); return }
                    }

                    if (sttFinishRequested && (accumulatedTopChunks.isNotEmpty() || lastPartialText.isNotBlank())) {
                        finalizeAccumulatedStt(); return
                    }

                    sttFinishFallbackRunnable?.let { handler.removeCallbacks(it) }; sttFinishFallbackRunnable = null
                    isSttListening = false; isPttHolding = false; sttFinishRequested = false
                    updatePracticeDockMicUi()

                    val reason = when (error) {
                        SpeechRecognizer.ERROR_NETWORK, SpeechRecognizer.ERROR_NETWORK_TIMEOUT -> "네트워크 오류 (기기 설정에서 오프라인 영어 음성 팩 설치 권장)"
                        SpeechRecognizer.ERROR_AUDIO -> "오디오 입력 오류 (다른 앱이 마이크를 사용 중일 수 있습니다)"
                        SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> "음성 입력 시간이 초과되었습니다."
                        SpeechRecognizer.ERROR_NO_MATCH -> "음성이 뚜렷하게 인식되지 않았습니다."
                        SpeechRecognizer.ERROR_RECOGNIZER_BUSY -> "음성인식기가 바쁩니다. 잠시 후 다시 시도해 주세요."
                        SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> "마이크 권한이 필요합니다."
                        else -> "인식 실패 (코드: $error)"
                    }
                    showResultSheet("인식 실패", reason, uiTheme.danger)
                }

                override fun onResults(results: Bundle?) {
                    val candidates = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.filter { it.isNotBlank() }.orEmpty()
                    val drillWord = drillTargetWord
                    if (drillWord != null) { evaluateSingleWordDrill(drillWord, candidates); return }

                    lastPartialText = ""
                    if (candidates.isNotEmpty()) {
                        accumulatedTopChunks.add(candidates.first())
                        accumulatedAllCandidates.addAll(candidates)
                    }
                    if (!isContinuousActive() || sttFinishRequested || !canContinueSttSession()) finalizeAccumulatedStt()
                    else { updateLiveListeningBanner(); scheduleNextSttSegment() }
                }

                override fun onPartialResults(partialResults: Bundle?) {
                    val partial = partialResults?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull().orEmpty().trim()
                    if (partial.isBlank()) return
                    if (drillTargetWord != null) activeWrongWordBannerUpdate?.invoke("듣는 중: \"$partial\"")
                    else { lastPartialText = partial; updateLiveListeningBanner() }
                }
                override fun onEvent(eventType: Int, params: Bundle?) {}
            })
        }
    }

    private fun canContinueSttSession(): Boolean =
        sttSegmentCount < MAX_STT_SEGMENTS && (System.currentTimeMillis() - sttSessionStartMs) < MAX_STT_SESSION_MS

    private fun updateLiveListeningBanner() {
        val combinedPreview = buildString {
            if (accumulatedTopChunks.isNotEmpty()) append(accumulatedTopChunks.joinToString(" "))
            if (lastPartialText.isNotBlank()) { if (isNotEmpty()) append(" "); append(lastPartialText) }
        }
        val title = if (sttInputMode == STT_MODE_PTT) "듣는 중 · 손을 떼면 채점" else "듣는 중"
        val body = if (combinedPreview.isNotBlank()) "\"$combinedPreview\"" else "영어로 말씀해 주세요..."
        showResultSheet(title, body, uiTheme.success)
    }

    private fun startSttSession(fromPtt: Boolean) {
        if (!hasMicPermission()) {
            isPttHolding = false; pendingMicAction = "STT"
            micPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO); return
        }
        if (getActiveList().isEmpty()) { isPttHolding = false; return }
        if (isTikiTakaActiveContext() && dialogueFinishedFlag) { isPttHolding = false; return }
        if (speechRecognizer == null) {
            initSpeechRecognizer()
            if (speechRecognizer == null) { isPttHolding = false; Toast.makeText(this, "음성인식 서비스를 사용할 수 없습니다.", Toast.LENGTH_LONG).show(); return }
        }

        val list = getActiveList()
        val cur = list.getOrNull(currentIndex)
        if (isTikiTakaActiveContext() && cur != null && isAiPartnerTurn(cur)) {
            val next = list.getOrNull(currentIndex + 1)
            if (next != null && next.env == cur.env && next.category == cur.category && !isAiPartnerTurn(next)) currentIndex += 1
        }

        stopAllAudio(false)
        drillTargetWord = null; isPttHolding = fromPtt
        renderPractice()

        accumulatedTopChunks.clear(); accumulatedAllCandidates.clear(); lastPartialText = ""
        sttSessionStartMs = System.currentTimeMillis(); sttSegmentCount = 0; sttFinishRequested = false; isSttListening = true
        updatePracticeDockMicUi()
        updateLiveListeningBanner()
        launchSttSegment()
    }

    private fun launchSttSegment() {
        if (!isSttListening || isDestroyed || isFinishing) return
        sttSegmentCount++
        val isLongWait = (sttInputMode != STT_MODE_AUTO)
        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, "en-US")
            putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 5)
            putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
            putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_COMPLETE_SILENCE_LENGTH_MILLIS, if (isLongWait) 5500L else 4000L)
            putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_POSSIBLY_COMPLETE_SILENCE_LENGTH_MILLIS, if (isLongWait) 4500L else 3200L)
            putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_MINIMUM_LENGTH_MILLIS, if (isLongWait) 8000L else 4000L)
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
        sttFinishRequested = true; isPttHolding = false
        sttRestartRunnable?.let { handler.removeCallbacks(it) }; sttRestartRunnable = null
        showResultSheet("채점 중", "발음을 분석하고 있습니다...", uiTheme.accentText)
        updatePracticeDockMicUi()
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
        val combinedCandidates = mutableListOf<String>()
        if (combinedTop.isNotBlank()) combinedCandidates.add(combinedTop)
        combinedCandidates.addAll(accumulatedAllCandidates)

        accumulatedTopChunks.clear(); accumulatedAllCandidates.clear()
        sttFinishRequested = false; isPttHolding = false; isSttListening = false
        try { speechRecognizer?.cancel() } catch (_: Exception) {}
        updatePracticeDockMicUi()

        if (combinedCandidates.isEmpty()) {
            showResultSheet("음성 없음", "인식된 음성이 없습니다. 다시 말씀해 보세요.", uiTheme.warning)
            return
        }
        evaluatePronunciation(combinedCandidates)
    }

    private fun evaluatePronunciation(candidates: List<String>) {
        val t = uiTheme
        val item = getActivePracticeTargetItem() ?: return
        if (candidates.isEmpty()) return

        val topSpoken = candidates.first()
        val topWords = buildExpandedTokenSet(expandAndNormalize(topSpoken))
        val allCandidateWords = candidates.flatMap { buildExpandedTokenSet(expandAndNormalize(it)) }.toSet()

        val targetTokens = item.en.split(Regex("\\s+"))
        val builder = SpannableStringBuilder()
        var weightedScore = 0.0; var greenCount = 0; var yellowCount = 0; var addedWrongCount = 0

        targetTokens.forEachIndexed { idx, token ->
            val normParts = expandAndNormalize(token).split(Regex("\\s+")).filter { it.isNotBlank() }
            val tier = when {
                normParts.isEmpty() -> 2
                normParts.all { it in topWords } -> 2
                normParts.all { it in allCandidateWords } -> 1
                normParts.any { p -> isPhoneticallyClose(p, allCandidateWords) } -> 1
                else -> 0
            }
            when (tier) {
                2 -> { greenCount++; weightedScore += 1.0 }
                1 -> { yellowCount++; weightedScore += 0.65; recordWrongWord(token); addedWrongCount++ }
                else -> { recordWrongWord(token); addedWrongCount++ }
            }
            val start = builder.length
            builder.append(token)
            val color = when (tier) { 2 -> t.wordGreen; 1 -> t.wordYellow; else -> t.wordRed }
            val cleanWord = token.replace('’', '\'').trim { !it.isLetterOrDigit() && it != '\'' && it != '-' }
            val clickSpan = object : ClickableSpan() {
                override fun onClick(widget: View) { speakSingleWordAt1x(cleanWord, usePartnerVoice = isAiPartnerTurn(item)) }
                override fun updateDrawState(ds: TextPaint) { ds.color = color; ds.isUnderlineText = false }
            }
            builder.setSpan(clickSpan, start, builder.length, Spannable.SPAN_EXCLUSIVE_EXCLUSIVE)
            builder.setSpan(ForegroundColorSpan(color), start, builder.length, Spannable.SPAN_EXCLUSIVE_EXCLUSIVE)
            if (idx < targetTokens.lastIndex) builder.append(" ")
        }

        val score = if (targetTokens.isNotEmpty()) ((weightedScore / targetTokens.size) * 100.0).toInt().coerceIn(0, 100) else 0
        val key = itemKey(item)
        if (score < 80) weakSet.add(key) else weakSet.remove(key)

        updateDailyStatsData(); todayPracticeCount++; todayScoreSum += score; savePrefs()
        renderPractice()

        val headerText: String
        val headerColor: Int
        if (isTikiTakaActiveContext()) {
            val list = getActiveList()
            val next = list.getOrNull(currentIndex + 1)
            val hasNext = next != null && next.env == item.env && next.category == item.category
            if (score >= tikiTakaPassThreshold) {
                if (hasNext) {
                    scheduleTikiTakaNextTurn()
                    headerText = "통과 · ${score}% · 다음 대사로 넘어갑니다"
                } else {
                    dialogueFinishedFlag = true; renderPractice()
                    headerText = "대화 완료 · ${score}%"
                }
                headerColor = t.success
            } else {
                headerText = "다시 도전 · ${score}% (기준 ${tikiTakaPassThreshold}%)"
                headerColor = t.warning
            }
        } else {
            val note = if (addedWrongCount > 0) " · 틀린 단어 저장됨" else ""
            headerText = "정확도 ${score}% (정확 $greenCount / ${targetTokens.size}$note)"
            headerColor = if (score >= 80) t.success else t.warning
        }

        val out = SpannableStringBuilder("인식: \"$topSpoken\"\n")
        out.append(builder)
        showResultSheet(headerText, out, headerColor)
    }

    private fun scheduleTikiTakaNextTurn() {
        tikiTakaAdvanceRunnable?.let { handler.removeCallbacks(it) }
        val task = Runnable {
            if (!isTikiTakaActiveContext()) return@Runnable
            val list = getActiveList()
            val cur = list.getOrNull(currentIndex) ?: return@Runnable
            val next = list.getOrNull(currentIndex + 1)
            if (next != null && next.env == cur.env && next.category == cur.category) {
                currentIndex += 1; revealTemp = false; resultCardVisible = false
                renderPractice(); savePrefs()
                if (isAiPartnerTurn(next)) startCurrentTikiTakaTurnIfPartner()
            }
        }
        tikiTakaAdvanceRunnable = task; handler.postDelayed(task, 1250L)
    }

    private fun buildExpandedTokenSet(normalized: String): Set<String> {
        val raw = normalized.split(Regex("\\s+")).filter { it.isNotBlank() }
        val out = raw.toMutableSet()
        for (i in raw.indices) {
            val sb = StringBuilder(raw[i])
            for (len in 2..4) { if (i + len <= raw.size) { sb.append(raw[i + len - 1]); out.add(sb.toString()) } }
        }
        return out
    }

    private fun isPhoneticallyClose(targetWord: String, spokenSet: Set<String>): Boolean {
        if (targetWord.length !in 3..40) return false
        val targetCons = consonantSkeleton(targetWord)
        for (sw in spokenSet) {
            if (sw.length > 40 || abs(sw.length - targetWord.length) > 2) continue
            if (1f - (levenshtein(targetWord, sw) / max(targetWord.length, sw.length).toFloat()) >= 0.72f) return true
            if (targetCons.length >= 2 && targetCons == consonantSkeleton(sw)) return true
        }
        return false
    }

    private fun consonantSkeleton(w: String): String = w.replace(Regex("[aeiouy]"), "")

    private fun levenshtein(a: String, b: String): Int {
        val s1 = if (a.length <= b.length) a else b; val s2 = if (a.length <= b.length) b else a
        var prev = IntArray(s1.length + 1) { it }; var curr = IntArray(s1.length + 1)
        for (i in 1..s2.length) {
            curr[0] = i
            for (j in 1..s1.length) {
                val cost = if (s2[i - 1] == s1[j - 1]) 0 else 1
                curr[j] = min(min(prev[j] + 1, curr[j - 1] + 1), prev[j - 1] + cost)
            }
            val tmp = prev; prev = curr; curr = tmp
        }
        return prev[s1.length]
    }

    private fun expandAndNormalize(s: String): String {
        var text = s.replace('’', '\'').replace('‘', '\'').replace('“', '"').replace('”', '"').lowercase(Locale.US)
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
        for ((k, v) in contractions) text = Regex("\\b${Regex.escape(k)}\\b").replace(text, v)
        val ordinals = mapOf(
            "1st" to "first", "2nd" to "second", "3rd" to "third", "4th" to "fourth", "5th" to "fifth", "6th" to "sixth",
            "7th" to "seventh", "8th" to "eighth", "9th" to "ninth", "10th" to "tenth", "11th" to "eleventh", "12th" to "twelfth"
        )
        for ((k, v) in ordinals) text = Regex("\\b${Regex.escape(k)}\\b").replace(text, v)
        val techAliases = mapOf(
            "s/w" to "software", "h/w" to "hardware", "sw" to "software", "hw" to "hardware",
            "iso/sae" to "iso sae", "bus-off" to "bus off", "carry-on" to "carry on",
            "hil" to "hill", "hils" to "hills", "ota" to "ota", "ecu" to "ecu", "oem" to "oem",
            "asil" to "asil", "uds" to "uds", "dtc" to "dtc", "crc" to "crc", "sbom" to "sbom", "tara" to "tara"
        )
        for ((k, v) in techAliases) text = Regex("\\b${Regex.escape(k)}\\b").replace(text, v)
        text = Regex("(\\d{1,2}):(\\d{2})").replace(text) { m ->
            val h = numberToWords(m.groupValues[1].toIntOrNull() ?: 0)
            val minVal = m.groupValues[2].toIntOrNull() ?: 0
            if (minVal == 0) h else "$h ${numberToWords(minVal)}"
        }
        text = Regex("\\$(\\d+)\\.(\\d{2})").replace(text) { m ->
            "${numberToWords(m.groupValues[1].toIntOrNull() ?: 0)} ${numberToWords(m.groupValues[2].toIntOrNull() ?: 0)}"
        }
        text = Regex("\\b\\d{1,2}\\b").replace(text) { m -> numberToWords(m.value.toIntOrNull() ?: 0) }
        return text.replace("'", "").replace("-", " ").replace(Regex("[^a-z0-9\\s]"), " ").replace(Regex("\\s+"), " ").trim()
    }

    private fun numberToWords(n: Int): String {
        val ones = arrayOf(
            "zero", "one", "two", "three", "four", "five", "six", "seven", "eight", "nine",
            "ten", "eleven", "twelve", "thirteen", "fourteen", "fifteen", "sixteen", "seventeen", "eighteen", "nineteen"
        )
        val tens = arrayOf("", "", "twenty", "thirty", "forty", "fifty", "sixty", "seventy", "eighty", "ninety")
        return when {
            n < 0 -> ""; n < 20 -> ones[n]
            n < 100 -> { val t = tens[n / 10]; val r = n % 10; if (r == 0) t else "$t ${ones[r]}" }
            else -> n.toString()
        }
    }

    // ==================== CSV DATA MANAGEMENT ====================
    private fun showAddOrEditCustomSentenceDialog(editTarget: DialogueItem?) {
        val t = uiTheme
        val layout = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(18), dp(10), dp(18), dp(4)) }
        val defaultCat = editTarget?.category ?: (if (selectedEnv == ENV_CUSTOM && selectedCategory != "전체") selectedCategory else "실무_연습")
        fun makeEt(hintStr: String, initVal: String, lines: Int = 1) = EditText(this).apply {
            hint = hintStr; setText(initVal); minLines = lines
            setTextColor(t.textPrimary); setHintTextColor(t.textTertiary); textSize = 14f
        }
        val etCat = makeEt("세트(카테고리) 이름", defaultCat)
        val etKr = makeEt("한글 상황 / 문장", editTarget?.kr.orEmpty())
        val etEn = makeEt("영어 문장", editTarget?.en.orEmpty())
        val etTip = makeEt("발음·표현 팁 (선택)", editTarget?.tip.orEmpty())
        layout.addView(etCat); layout.addView(spaceV(8)); layout.addView(etKr); layout.addView(spaceV(8)); layout.addView(etEn); layout.addView(spaceV(8)); layout.addView(etTip)

        val scroll = ScrollView(this).apply { addView(layout) }
        val builder = dialogBuilder()
            .setTitle(if (editTarget == null) "문장 추가" else "문장 수정")
            .setView(scroll)
            .setPositiveButton("저장") { _, _ ->
                val cat = sanitizeTextField(etCat.text.toString(), 80).ifBlank { "사용자 지정" }
                val kr = sanitizeTextField(etKr.text.toString(), 500)
                val en = sanitizeTextField(etEn.text.toString(), 500)
                val tip = sanitizeTextField(etTip.text.toString(), 500)
                if (kr.isBlank() || en.isBlank()) { Toast.makeText(this, "한글과 영어 문장을 모두 입력해 주세요.", Toast.LENGTH_SHORT).show(); return@setPositiveButton }
                val newItem = DialogueItem(ENV_CUSTOM, cat, "Me", kr, en, tip, editTarget?.bookmarked ?: false)
                if (editTarget != null) { val idx = customItems.indexOf(editTarget); if (idx >= 0) customItems[idx] = newItem }
                else customItems.add(newItem)
                saveCustomDataToLocal()
                enterCategory(ENV_CUSTOM, cat, useTikiTaka = false, openFocusListFirst = true)
            }
            .setNegativeButton("취소", null)
        if (editTarget != null) {
            builder.setNeutralButton("삭제") { _, _ ->
                customItems.remove(editTarget); saveCustomDataToLocal()
                if (currentIndex > 0) currentIndex--
                showScreen(if (getActiveList().isEmpty()) AppScreen.HOME else AppScreen.FOCUS_LIST)
            }
        }
        builder.show()
    }

    private fun confirmDeleteCustomCategory(catName: String) {
        val count = customItems.count { it.category == catName }
        dialogBuilder()
            .setTitle("세트 삭제")
            .setMessage("'$catName' 세트(${count}문장)를 삭제할까요?")
            .setPositiveButton("삭제") { _, _ ->
                customItems.removeAll { it.category == catName }; saveCustomDataToLocal()
                if (currentScreen == AppScreen.HOME) renderHomeBody() else showScreen(AppScreen.HOME)
                Toast.makeText(this, "'$catName' 세트가 삭제되었습니다.", Toast.LENGTH_SHORT).show()
            }
            .setNegativeButton("취소", null)
            .show()
    }

    private fun showCustomPasteDialog() {
        val t = uiTheme
        val layout = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(18), dp(10), dp(18), dp(4)) }
        val defaultName = "연습_${SimpleDateFormat("MMdd", Locale.US).format(Date())}"
        val etSetName = EditText(this).apply { hint = "세트 이름"; setText(defaultName); setTextColor(t.textPrimary); setHintTextColor(t.textTertiary) }
        val etCsv = EditText(this).apply { hint = "한글,영어 또는 카테고리,한글,영어,팁"; minLines = 6; setTextColor(t.textPrimary); setHintTextColor(t.textTertiary) }
        layout.addView(etSetName); layout.addView(spaceV(10)); layout.addView(etCsv)
        val scroll = ScrollView(this).apply { addView(layout) }
        dialogBuilder()
            .setTitle("CSV 텍스트 붙여넣기")
            .setView(scroll)
            .setPositiveButton("추가") { _, _ ->
                val setName = sanitizeTextField(etSetName.text.toString(), 80).ifBlank { defaultName }
                val parsed = parseCustomCsvLines(etCsv.text.toString().lines(), setName)
                if (parsed.isEmpty()) Toast.makeText(this, "유효한 CSV 줄을 찾지 못했습니다.", Toast.LENGTH_SHORT).show()
                else mergeCustomItems(parsed, preferredCategory = parsed.first().category)
            }
            .setNegativeButton("취소", null)
            .show()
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

    private fun readBoundedBytes(stream: InputStream, maxBytes: Int): ByteArray? {
        val out = ByteArrayOutputStream(); val buf = ByteArray(8192); var total = 0
        while (true) { val n = stream.read(buf); if (n <= 0) break; total += n; if (total > maxBytes) return null; out.write(buf, 0, n) }
        return out.toByteArray()
    }

    private fun loadCustomCsvFromUri(uri: Uri) {
        val setName = extractFileNameWithoutExt(uri).ifBlank { "세트_${SimpleDateFormat("MMdd_HHmm", Locale.US).format(Date())}" }
        try {
            contentResolver.openInputStream(uri)?.use { stream ->
                val rawBytes = readBoundedBytes(stream, 5 * 1024 * 1024)
                if (rawBytes == null) { Toast.makeText(this, "CSV 파일 크기가 너무 큽니다 (최대 5MB).", Toast.LENGTH_LONG).show(); return }
                val parsed = parseCustomCsvLines(decodeCsvBytesSmart(rawBytes).lines(), setName)
                if (parsed.isEmpty()) { Toast.makeText(this, "CSV에서 읽을 수 있는 문장을 찾지 못했습니다.", Toast.LENGTH_LONG).show(); return }
                mergeCustomItems(parsed, preferredCategory = parsed.first().category)
            }
        } catch (_: Exception) { Toast.makeText(this, "CSV 파일을 읽는 중 오류가 발생했습니다.", Toast.LENGTH_SHORT).show() }
    }

    private fun mergeCustomItems(parsed: List<DialogueItem>, preferredCategory: String) {
        val existingKeys = customItems.map { "${it.category}|${it.en.lowercase(Locale.US).trim()}" }.toMutableSet()
        var addedCount = 0; var skippedCount = 0; var cappedCount = 0
        for (item in parsed) {
            if (customItems.size >= MAX_CUSTOM_TOTAL_ROWS) { cappedCount++; continue }
            val dupKey = "${item.category}|${item.en.lowercase(Locale.US).trim()}"
            if (dupKey in existingKeys) skippedCount++ else { existingKeys.add(dupKey); customItems.add(item); addedCount++ }
        }
        saveCustomDataToLocal()
        activeHomeTab = TAB_MY_DATA
        enterCategory(ENV_CUSTOM, preferredCategory, useTikiTaka = false, openFocusListFirst = true)
        val msg = when {
            cappedCount > 0 -> "새 문장 ${addedCount}개 추가됨 (최대 ${MAX_CUSTOM_TOTAL_ROWS}문장 제한)"
            skippedCount > 0 -> "새 문장 ${addedCount}개 추가됨 (중복 ${skippedCount}개 건너뜀)"
            else -> "${addedCount}개 문장 등록 완료"
        }
        Toast.makeText(this, msg, Toast.LENGTH_SHORT).show()
    }

    private fun extractFileNameWithoutExt(uri: Uri): String {
        var name = ""
        try {
            contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
                if (c.moveToFirst()) { val idx = c.getColumnIndex(OpenableColumns.DISPLAY_NAME); if (idx >= 0) name = c.getString(idx).orEmpty() }
            }
        } catch (_: Exception) {}
        if (name.isBlank()) name = uri.lastPathSegment?.substringAfterLast('/').orEmpty()
        return sanitizeTextField(name.substringBeforeLast('.'), 80)
    }

    private fun saveCsvToUri(uri: Uri, isCustom: Boolean) {
        val list = if (isCustom) customItems else defaultItems
        try {
            contentResolver.openOutputStream(uri)?.use { stream ->
                stream.write(byteArrayOf(0xEF.toByte(), 0xBB.toByte(), 0xBF.toByte()))
                stream.write(buildCsvText(list, sanitizeForExcel = true).toByteArray(Charsets.UTF_8))
                Toast.makeText(this, "CSV 내보내기 완료 (${list.size}문장)", Toast.LENGTH_SHORT).show()
            }
        } catch (_: Exception) { Toast.makeText(this, "CSV 저장 중 오류가 발생했습니다.", Toast.LENGTH_SHORT).show() }
    }

    private fun loadInitialData() {
        val bundled = try { readDefaultCsvFromAssets() } catch (_: Exception) { emptyList() }
        val defaultLocal = File(filesDir, "user_dialogues.csv")
        if (defaultLocal.exists()) {
            try {
                defaultItems.addAll(parseDefaultCsvLines(defaultLocal.readLines(Charsets.UTF_8)))
                val existingKeys = defaultItems.map { itemKey(it) }.toHashSet()
                var newlyMerged = 0
                for (bItem in bundled) {
                    if (itemKey(bItem) !in existingKeys) { defaultItems.add(bItem); existingKeys.add(itemKey(bItem)); newlyMerged++ }
                }
                if (newlyMerged > 0) saveDefaultDataToLocal()
            } catch (_: Exception) { defaultItems.clear() }
        }
        if (defaultItems.isEmpty() && bundled.isNotEmpty()) { defaultItems.addAll(bundled); saveDefaultDataToLocal() }
        val customLocal = File(filesDir, "custom_sentences.csv")
        if (customLocal.exists()) {
            try { customItems.addAll(parseCustomCsvLines(customLocal.readLines(Charsets.UTF_8), "사용자 지정")) } catch (_: Exception) {}
        }
    }

    private fun readDefaultCsvFromAssets(): List<DialogueItem> =
        assets.open("starter_sentences.csv").bufferedReader(Charsets.UTF_8).use { parseDefaultCsvLines(it.readLines()) }

    private fun atomicWriteUtf8(target: File, text: String) {
        try {
            val tmp = File(target.parentFile, "${target.name}.tmp")
            tmp.writeText(text, Charsets.UTF_8)
            if (!tmp.renameTo(target)) { target.writeText(text, Charsets.UTF_8); tmp.delete() }
        } catch (_: Exception) { try { target.writeText(text, Charsets.UTF_8) } catch (_: Exception) {} }
    }

    private fun saveDefaultDataToLocal() = atomicWriteUtf8(File(filesDir, "user_dialogues.csv"), buildCsvText(defaultItems))
    private fun saveCustomDataToLocal() = atomicWriteUtf8(File(filesDir, "custom_sentences.csv"), buildCsvText(customItems))

    private fun buildCsvText(items: List<DialogueItem>, sanitizeForExcel: Boolean = false): String {
        val sb = StringBuilder("Env,Category,Speaker,KR,EN,Tip,Bookmarked\n")
        items.forEach {
            sb.append(
                "\"${escCsvCell(it.env, sanitizeForExcel)}\",\"${escCsvCell(it.category, sanitizeForExcel)}\"," +
                    "\"${escCsvCell(it.speaker, sanitizeForExcel)}\",\"${escCsvCell(it.kr, sanitizeForExcel)}\"," +
                    "\"${escCsvCell(it.en, sanitizeForExcel)}\",\"${escCsvCell(it.tip, sanitizeForExcel)}\",${it.bookmarked}\n"
            )
        }
        return sb.toString()
    }

    private fun escCsvCell(raw: String, sanitizeForExcel: Boolean): String {
        val safe = if (sanitizeForExcel) {
            val first = raw.trimStart(' ').firstOrNull()
            if (first != null && first in charArrayOf('=', '+', '-', '@', '\t', '\r')) "'$raw" else raw
        } else raw
        return esc(safe)
    }

    private fun sanitizeTextField(raw: String, maxLen: Int): String {
        val sb = StringBuilder(min(raw.length, maxLen))
        for (ch in raw) {
            if (sb.length >= maxLen) break
            val code = ch.code
            val isControl = (code in 0x00..0x1F && ch != ' ') || code == 0x7F
            val isBidi = code in 0x202A..0x202E || code in 0x2066..0x2069 || code == 0x200E || code == 0x200F
            if (ch == '\n' || ch == '\r' || ch == '\t') sb.append(' ')
            else if (!isControl && !isBidi) sb.append(ch)
        }
        return sb.toString().trim()
    }

    private fun parseDefaultCsvLines(lines: List<String>): List<DialogueItem> {
        val out = mutableListOf<DialogueItem>(); var seenFirstNonBlank = false
        lines.forEach { raw ->
            val cleanLine = raw.removePrefix("\uFEFF")
            if (cleanLine.isBlank()) return@forEach
            val cols = splitCsvRow(cleanLine)
            if (!seenFirstNonBlank) { seenFirstNonBlank = true; if (isHeaderRow(cols)) return@forEach }
            if (cols.size >= 5) {
                out.add(DialogueItem(cols[0].ifBlank { "기타" }, cols[1].ifBlank { "일반" }, cols[2].ifBlank { "Me" }, cols[3], cols[4], cols.getOrElse(5) { "" }, cols.getOrElse(6) { "false" }.equals("true", true)))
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
            val cleanLine = raw.removePrefix("\uFEFF").replace('“', '"').replace('”', '"')
            if (cleanLine.isBlank()) continue
            val cols = if ('\t' in cleanLine) cleanLine.split('\t').map { it.trim().trim('"') } else splitCsvRow(cleanLine)
            if (!seenFirstNonBlank) { seenFirstNonBlank = true; if (isHeaderRow(cols)) continue }
            when {
                cols.size >= 5 -> {
                    val cat = sanitizeTextField(cols[1], 80).ifBlank { safeDefaultSet }
                    val kr = sanitizeTextField(cols[3], 500); val en = sanitizeTextField(cols[4], 500); val tip = sanitizeTextField(cols.getOrElse(5) { "" }, 500)
                    if (kr.isNotBlank() && en.isNotBlank()) out.add(DialogueItem(ENV_CUSTOM, cat, "Me", kr, en, tip, cols.getOrElse(6) { "false" }.equals("true", true)))
                }
                cols.size == 4 -> {
                    val cat = sanitizeTextField(cols[0], 80).ifBlank { safeDefaultSet }
                    val kr = sanitizeTextField(cols[1], 500); val en = sanitizeTextField(cols[2], 500); val tip = sanitizeTextField(cols[3], 500)
                    if (kr.isNotBlank() && en.isNotBlank()) out.add(DialogueItem(ENV_CUSTOM, cat, "Me", kr, en, tip))
                }
                cols.size == 3 -> {
                    if (looksLikeEnglishSentence(cols[1]) && !looksLikeEnglishSentence(cols[2])) {
                        val kr = sanitizeTextField(cols[0], 500); val en = sanitizeTextField(cols[1], 500); val tip = sanitizeTextField(cols[2], 500)
                        if (kr.isNotBlank() && en.isNotBlank()) out.add(DialogueItem(ENV_CUSTOM, safeDefaultSet, "Me", kr, en, tip))
                    } else {
                        val cat = sanitizeTextField(cols[0], 80).ifBlank { safeDefaultSet }
                        val kr = sanitizeTextField(cols[1], 500); val en = sanitizeTextField(cols[2], 500)
                        if (kr.isNotBlank() && en.isNotBlank()) out.add(DialogueItem(ENV_CUSTOM, cat, "Me", kr, en, ""))
                    }
                }
                cols.size == 2 -> {
                    val swap = looksLikeEnglishSentence(cols[0]) && !looksLikeEnglishSentence(cols[1])
                    val kr = sanitizeTextField(if (swap) cols[1] else cols[0], 500); val en = sanitizeTextField(if (swap) cols[0] else cols[1], 500)
                    if (kr.isNotBlank() && en.isNotBlank()) out.add(DialogueItem(ENV_CUSTOM, safeDefaultSet, "Me", kr, en, ""))
                }
            }
        }
        return out
    }

    private fun isHeaderRow(cols: List<String>): Boolean {
        val first = cols.firstOrNull()?.lowercase(Locale.US)?.trim().orEmpty()
        val second = cols.getOrNull(1)?.lowercase(Locale.US)?.trim().orEmpty()
        val keys = setOf("env", "category", "speaker", "kr", "en", "korean", "english", "prompt_kr", "target_en", "한글", "한국어", "영어", "카테고리", "상황", "환경", "번호", "no")
        return first in keys || (second in keys && first.length <= 12)
    }

    private fun looksLikeEnglishSentence(s: String): Boolean {
        val latinCount = s.count { it in 'A'..'Z' || it in 'a'..'z' }
        val hangulCount = s.count { it in '\uAC00'..'\uD7A3' }
        return latinCount >= 3 && latinCount > hangulCount
    }

    private fun splitCsvRow(line: String): List<String> {
        val res = mutableListOf<String>(); val cur = StringBuilder(); var inQuotes = false; var i = 0
        while (i < line.length) {
            val ch = line[i]
            when {
                ch == '"' && inQuotes && i + 1 < line.length && line[i + 1] == '"' -> { cur.append('"'); i++ }
                ch == '"' -> inQuotes = !inQuotes
                ch == ',' && !inQuotes -> { res.add(cur.toString().trim()); cur.clear() }
                else -> cur.append(ch)
            }
            i++
        }
        res.add(cur.toString().trim())
        return res
    }

    private fun esc(s: String) = s.replace("\"", "\"\"")

    // ==================== PREFERENCES & CLEAN UI HELPERS ====================
    private fun loadPrefs() {
        val p = getSharedPreferences("speak_prefs_v3", Context.MODE_PRIVATE)
        appThemeIndex = p.getInt("appThemeIndex", 0).coerceIn(0, ThemeRegistry.themes.lastIndex)
        isTikiTakaMode = p.getBoolean("isTikiTakaMode", true)
        isRoleSwapped = p.getBoolean("isRoleSwapped", false)
        sttInputMode = p.getInt("sttInputMode", STT_MODE_PTT).coerceIn(STT_MODE_PTT, STT_MODE_AUTO)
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
        hideEnglish = p.getBoolean("hideEnglish", false)
        selectedEnv = p.getString("selectedEnv", ENV_ALL) ?: ENV_ALL
        selectedCategory = p.getString("selectedCategory", "전체") ?: "전체"
        currentIndex = p.getInt("currentIndex", 0)
        todayDateStr = p.getString("todayDateStr", "").orEmpty()
        todayPracticeCount = p.getInt("todayPracticeCount", 0)
        todayScoreSum = p.getInt("todayScoreSum", 0)
        weakSet.clear(); weakSet.addAll(p.getStringSet("weakSet", emptySet()).orEmpty())

        wrongWords.clear()
        p.getString("wrongWordsOrder", "").orEmpty().split('\n').forEach { w ->
            val clean = extractCleanWordForWrongList(w)
            if (clean.isNotBlank() && wrongWords.none { it.equals(clean, true) } && wrongWords.size < MAX_WRONG_WORDS) wrongWords.add(clean)
        }
    }

    private fun savePrefs() {
        getSharedPreferences("speak_prefs_v3", Context.MODE_PRIVATE).edit()
            .putInt("appThemeIndex", appThemeIndex)
            .putBoolean("isTikiTakaMode", isTikiTakaMode)
            .putBoolean("isRoleSwapped", isRoleSwapped)
            .putInt("sttInputMode", sttInputMode)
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
            .putBoolean("hideEnglish", hideEnglish)
            .putString("selectedEnv", selectedEnv)
            .putString("selectedCategory", selectedCategory)
            .putInt("currentIndex", currentIndex)
            .putString("todayDateStr", todayDateStr)
            .putInt("todayPracticeCount", todayPracticeCount)
            .putInt("todayScoreSum", todayScoreSum)
            .putStringSet("weakSet", weakSet.toSet())
            .putString("wrongWordsOrder", wrongWords.joinToString("\n"))
            .apply()
    }

    private fun hasMicPermission(): Boolean =
        ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED

    private fun makeCleanCard(padHDp: Int, padVDp: Int): LinearLayout {
        val t = uiTheme
        return LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(padHDp), dp(padVDp), dp(padHDp), dp(padVDp))
            background = if (t.isDark) borderedBg(t.cardBg, t.divider, 14) else roundedBgInt(t.cardBg, 14)
            elevation = if (t.isDark) 0f else dp(1).toFloat()
        }
    }

    private fun makeIconBtn(iconRes: Int, sizeDp: Int, tintColor: Int? = null, onClick: () -> Unit): ImageView =
        ImageView(this).apply {
            setImageResource(iconRes)
            tintColor?.let { setColorFilter(it) }
            scaleType = ImageView.ScaleType.CENTER_INSIDE
            val pad = dp((sizeDp - 20).coerceAtLeast(6) / 2)
            setPadding(pad, pad, pad, pad)
            layoutParams = LinearLayout.LayoutParams(dp(sizeDp), dp(sizeDp))
            setOnClickListener { onClick() }
        }

    private fun makeTonalBtn(label: String, weight: Float, onClick: () -> Unit): Button {
        val t = uiTheme
        return Button(this).apply {
            text = label; setTextColor(t.textPrimary); textSize = 12.5f; isAllCaps = false
            background = roundedBgInt(t.surfaceMuted, 11)
            layoutParams = LinearLayout.LayoutParams(0, dp(40), weight)
            setPadding(dp(4), 0, dp(4), 0)
            setOnClickListener { onClick() }
        }
    }

    private fun makePillTag(label: String, active: Boolean, onClick: () -> Unit): TextView {
        val t = uiTheme
        return TextView(this).apply {
            text = label; textSize = 11.5f; setTypeface(null, if (active) Typeface.BOLD else Typeface.NORMAL)
            setTextColor(if (active) t.onAccent else t.textSecondary)
            background = roundedBgInt(if (active) t.accent else t.cardBg, 8)
            setPadding(dp(9), dp(5), dp(9), dp(5))
            setOnClickListener { onClick() }
        }
    }

    private fun roundedBgInt(colorInt: Int, radiusDp: Int = 10) = GradientDrawable().apply {
        setColor(colorInt); cornerRadius = dp(radiusDp).toFloat()
    }

    private fun ovalBg(colorInt: Int) = GradientDrawable().apply {
        shape = GradientDrawable.OVAL; setColor(colorInt)
    }

    private fun borderedBg(fillColor: Int, strokeColor: Int, radiusDp: Int) = GradientDrawable().apply {
        setColor(fillColor); cornerRadius = dp(radiusDp).toFloat(); setStroke(dp(1), strokeColor)
    }

    private fun dp(v: Int): Int = (v * resources.displayMetrics.density).toInt()
    private fun space(wDp: Int) = View(this).apply { layoutParams = LinearLayout.LayoutParams(dp(wDp), 1) }
    private fun spaceV(hDp: Int) = View(this).apply { layoutParams = LinearLayout.LayoutParams(1, dp(hDp)) }

    override fun onResume() {
        super.onResume()
        if (needsTtsReloadOnResume) { needsTtsReloadOnResume = false; reinitializeTts(notifyUser = true) }
    }

    override fun onPause() {
        super.onPause(); stopAllAudio(false); savePrefs()
    }

    private fun cleanupTempAudioFiles() {
        try { if (userWavFile.exists()) userWavFile.delete() } catch (_: Exception) {}
        try { if (refWavFile.exists()) refWavFile.delete() } catch (_: Exception) {}
    }

    override fun onDestroy() {
        ttsGeneration++
        try { activePitchDialog?.dismiss() } catch (_: Exception) {}
        try { activeWrongWordsDialog?.dismiss() } catch (_: Exception) {}
        try { activeVoicePickerDialog?.dismiss() } catch (_: Exception) {}
        try { activeSettingsDialog?.dismiss() } catch (_: Exception) {}
        activePitchDialog = null; activePitchGraphView = null; activePitchSummaryView = null; activePitchRecBtn = null
        activeWrongWordsDialog = null; activeVoicePickerDialog = null; activeSettingsDialog = null
        activeWrongWordsRefresh = null; activeWrongWordBannerUpdate = null
        activeVoicePickerRefresh = null; activeSettingsVoiceRefresh = null
        stopAllAudio(false); cleanupTempAudioFiles()
        try { tts?.shutdown() } catch (_: Exception) {}
        try { speechRecognizer?.destroy() } catch (_: Exception) {}
        super.onDestroy()
    }
}
