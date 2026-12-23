package com.jb.speaklab

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.ColorStateList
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
import android.text.InputType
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
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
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
import org.json.JSONArray
import org.json.JSONObject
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

data class WordGradeItem(val tok: String, val tier: Int, val clean: String)

data class SavedGradeResult(
    val score: Int,
    val topSpoken: String,
    val words: List<WordGradeItem>,
    val isPartner: Boolean,
    val ts: Long
)

data class GradedRecordRef(
    val key: String,
    val env: String,
    val category: String,
    val result: SavedGradeResult
)

data class ResumeSession(
    val isCustom: Boolean,
    val env: String,
    val category: String,
    val useTikiTaka: Boolean,
    val index: Int
)

data class ProgressInfo(val done: Int, val total: Int, val status: String)

data class OfflineVoiceOption(
    val id: String,
    val label: String,
    val localeTag: String,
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

class MainActivity : AppCompatActivity() {

    companion object {
        private const val ENV_ALL = "전체"
        private const val ENV_CUSTOM = "사용자 지정"
        private const val VOICE_FEMALE = 1
        private const val VOICE_MALE = 2
        private const val VOICE_CUSTOM_3 = 3
        private const val VOICE_CUSTOM_4 = 4
        private const val EXAMPLE_VOICE_AUTO = 0

        private const val STT_MODE_PTT = 0     // 꾹 눌러서 말하기
        private const val STT_MODE_MANUAL = 1  // 여유 모드 (시작/완료 · 기본)
        private const val STT_MODE_AUTO = 2    // 자동 종료

        private const val PASS_ACTION_NONE = 0
        private const val PASS_ACTION_NEXT_TURN = 1
        private const val PASS_ACTION_FINISH_DIALOGUE = 2
        private const val PASS_ACTION_NEXT_FOCUS = 3

        private const val TAB_LEARN = 0
        private const val TAB_REVIEW = 1
        private const val TAB_MY_DATA = 2

        private const val MAX_CUSTOM_IMPORT_ROWS = 3000
        private const val MAX_CUSTOM_TOTAL_ROWS = 5000
        private const val MAX_WAV_BYTES = 10L * 1024L * 1024L
        private const val MAX_STT_SEGMENTS = 8
        private const val MAX_STT_SESSION_MS = 45_000L
    }

    private val defaultItems = mutableListOf<DialogueItem>()
    private val customItems = mutableListOf<DialogueItem>()
    private val weakSet = mutableSetOf<String>()

    // Navigation state
    private var currentScreen = AppScreen.HOME
    private var activeHomeTab = TAB_LEARN
    private var browsingIsCustom = false
    private var browsingEnv = ENV_ALL
    private var selectedIsCustom = false
    private var selectedEnv = ENV_ALL
    private var selectedCategory = "전체"
    private var searchQuery = ""
    private var showHomeSearch = false
    private var bookmarkOnly = false
    private var weakOnly = false
    private var currentIndex = 0
    private var exportCustomMode = true

    // Settings (persisted)
    private var appThemeIndex = 0               // 0: 웜 오프화이트(기본), 1: 클린 라이트, 2: 퓨어 다크
    private var isTikiTakaMode = true
    private var isRoleSwapped = false
    private var scoreCheckEnabled = true
    private var sttInputMode = STT_MODE_MANUAL
    private var tikiTakaPassThreshold = 70
    private var partnerSpeakDelayMs = 1000L
    private var tikiTakaAutoAdvance = false
    private var skipAcronymsInGrading = true
    private var customSkipWordsRaw = ""
    private var autoMicAfterPartner = false
    private var isLargeFont = false
    private var speechRate = 1.0f
    private var partnerVoiceSlot = VOICE_MALE
    private var voice3Id = ""
    private var voice3Label = ""
    private var voice4Id = ""
    private var voice4Label = ""
    private var exampleVoiceMode = EXAMPLE_VOICE_AUTO
    private var hideEnglish = false

    private val uiTheme: AppTheme
        get() = ThemeRegistry.get(appThemeIndex)

    // Runtime states
    private var isListenAll = false
    private var listenAllLoop = false
    private var isShadowing = false
    private var isHandsFree = false
    @Volatile private var isRecording = false
    private var isSttListening = false
    private var isPttHolding = false
    private var pttPressStartMs = 0L
    private var isPartnerWaiting = false
    private var isPartnerSpeaking = false
    private var dialogueFinishedFlag = false
    private var revealTemp = false
    private var resultCardVisible = false
    private var isSttTransientBanner = false
    private var pendingPassAction = PASS_ACTION_NONE
    private var resultSheetPassedStyle = false
    private var recordedItemKey: String? = null
    private var activeResultItem: DialogueItem? = null
    private var abCompareTargetItem: DialogueItem? = null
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

    // Pitch Dialog references (kept cleanly outside Practice screen!)
    private var activePitchDialog: AlertDialog? = null
    private var activePitchGraphView: PitchGraphView? = null
    private var activePitchSummaryView: TextView? = null
    private var activePitchRecBtn: Button? = null

    // Daily stats
    private var todayDateStr = ""
    private var todayPracticeCount = 0
    private var todayScoreSum = 0

    // Progress (pass-threshold completion), saved results & per-category resume state
    private val completedSet = mutableSetOf<String>()
    private val bestScores = mutableMapOf<String, Int>()
    private val lastResults = LinkedHashMap<String, SavedGradeResult>()
    private val resumePositions = mutableMapOf<String, Int>()
    private var lastSession: ResumeSession? = null
    private var lastCustomSession: ResumeSession? = null
    private var lastGradedRecord: GradedRecordRef? = null

    // Neural Offline Engine (Sherpa-ONNX: Whisper STT)
    private lateinit var neuralEngine: NeuralSpeechEngine
    private val neuralSttGen = AtomicInteger(0)
    @Volatile private var isNeuralSttSession = false
    @Volatile private var isNeuralSttRecording = false
    @Volatile private var isNeuralSttAnalyzing = false
    @Volatile private var neuralSttStopAtMs = 0L
    @Volatile private var neuralSttAudioRecord: AudioRecord? = null
    private var neuralSttThread: Thread? = null
    private var activeSettingsEngineStatusView: TextView? = null

    // Audio / TTS / STT
    private var tts: TextToSpeech? = null
    private var ttsReady = false
    private var ttsInitializing = false
    private var femaleVoice: Voice? = null
    private var maleVoice: Voice? = null
    private var hasDistinctGenderVoices = false
    private var offlineEnglishVoices: List<OfflineVoiceOption> = emptyList()
    private var offlineVoiceById: Map<String, Voice> = emptyMap()
    private var needsTtsReloadOnResume = false
    private var notifyTtsReloadResult = false
    private var ttsReloadRetryPending = false
    private var ttsReloadRetryRunnable: Runnable? = null
    private var ttsGeneration = 0
    private var activeSettingsDialog: AlertDialog? = null
    private var activeMissingTtsDialog: AlertDialog? = null
    private var activeQuickVoiceDialog: AlertDialog? = null
    private var activeVoicePickerDialog: AlertDialog? = null
    private var activeDirectAddDialog: AlertDialog? = null
    private var activeEditSentenceDialog: AlertDialog? = null
    private var activeSkipWordsDialog: AlertDialog? = null
    private var activeVoicePickerRefresh: (() -> Unit)? = null
    private var activeSettingsVoiceRefresh: (() -> Unit)? = null
    private var speechRecognizer: SpeechRecognizer? = null
    private var mediaPlayer: MediaPlayer? = null
    private var audioRecord: AudioRecord? = null
    private var recordThread: Thread? = null
    private val handler = Handler(Looper.getMainLooper())
    private var listenAllRunnable: Runnable? = null
    private var handsFreeRunnable: Runnable? = null
    private var abCompareRunnable: Runnable? = null
    private var tikiTakaAdvanceRunnable: Runnable? = null
    private var partnerSpeakDelayRunnable: Runnable? = null
    private var autoMicRunnable: Runnable? = null
    private var synthTimeoutRunnable: Runnable? = null
    private var wordBadgeHideRunnable: Runnable? = null
    private val wordBadgeGen = AtomicInteger(0)
    private val ttsUtteranceGen = AtomicInteger(0)
    private var lastBackPressMs = 0L

    // ==================== ROOT SCREEN CONTAINERS ====================
    private lateinit var rootFrame: FrameLayout
    private lateinit var tvWordBadge: TextView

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
    private lateinit var focusListenBar: LinearLayout
    private lateinit var btnFocusListenAll: TextView
    private lateinit var btnFocusListenSpeed: TextView
    private lateinit var btnFocusListenLoop: TextView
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
    private lateinit var btnCardResult: TextView
    private lateinit var btnCardHideEn: ImageView
    private lateinit var btnCardBookmark: ImageView
    private lateinit var tvCardKr: TextView
    private lateinit var tvCardEn: TextView
    private lateinit var tvCardTip: TextView

    // On-demand Bottom Result Sheet (hidden while speaking so sentence is NEVER covered!)
    private lateinit var resultSheetCard: LinearLayout
    private lateinit var resHeadRow: LinearLayout
    private lateinit var tvResultHeader: TextView
    private lateinit var btnResultPause: TextView
    private lateinit var btnResultClose: ImageView
    private lateinit var tvResultBody: TextView
    private lateinit var resultAudioRow: LinearLayout
    private lateinit var btnResultPlayMine: TextView
    private lateinit var btnResultAbCompare: TextView
    private lateinit var btnResultNext: TextView

    // Pinned Bottom Control Dock
    private lateinit var practiceDockDivider: View
    private lateinit var practiceDock: LinearLayout
    private lateinit var dockPttRow: LinearLayout
    private lateinit var btnDockPrevWrap: LinearLayout
    private lateinit var ivDockPrev: ImageView
    private lateinit var tvDockPrev: TextView
    private lateinit var btnDockSpeakerWrap: FrameLayout
    private lateinit var ivDockSpeaker: ImageView
    private lateinit var btnDockMicWrap: FrameLayout
    private lateinit var ivDockMic: ImageView
    private lateinit var btnDockSpeed: TextView
    private lateinit var btnDockNextWrap: LinearLayout
    private lateinit var ivDockNext: ImageView
    private lateinit var tvDockNext: TextView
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

    private fun customSetHasDialogue(env: String, category: String = "전체"): Boolean {
        val pool = customItems.filter {
            (env == ENV_ALL || it.env == env) && (category == "전체" || it.category == category)
        }
        return pool.any { it.speaker.equals("Partner", ignoreCase = true) } &&
            pool.any { !it.speaker.equals("Partner", ignoreCase = true) }
    }

    private fun supportsTikiTakaFor(isCustom: Boolean, env: String, category: String, bmOnly: Boolean, wkOnly: Boolean, query: String): Boolean {
        if (bmOnly || wkOnly || query.isNotBlank()) return false
        return if (isCustom) customSetHasDialogue(env, category) else true
    }

    private fun isAiPartnerTurn(item: DialogueItem): Boolean {
        val isCustomItem = selectedIsCustom || customItems.any { it === item }
        if (isCustomItem && !customSetHasDialogue(item.env, item.category)) return false
        val origIsPartner = item.speaker.equals("Partner", ignoreCase = true)
        return if (currentScreen == AppScreen.PRACTICE && isTikiTakaVisualActive() && isRoleSwapped) !origIsPartner else origIsPartner
    }

    private fun isNeuralSttActive(): Boolean =
        ::neuralEngine.isInitialized && neuralEngine.isSttReady()

    private fun isCustomSlotInstalled(slot: Int): Boolean = when (slot) {
        VOICE_CUSTOM_3 -> voice3Id.isNotBlank() && offlineVoiceById.containsKey(voice3Id)
        VOICE_CUSTOM_4 -> voice4Id.isNotBlank() && offlineVoiceById.containsKey(voice4Id)
        else -> true
    }

    private fun effectivePartnerVoiceSlot(): Int = when (partnerVoiceSlot) {
        VOICE_CUSTOM_3 -> if (isCustomSlotInstalled(VOICE_CUSTOM_3)) VOICE_CUSTOM_3 else VOICE_MALE
        VOICE_CUSTOM_4 -> if (isCustomSlotInstalled(VOICE_CUSTOM_4)) VOICE_CUSTOM_4 else VOICE_MALE
        VOICE_FEMALE -> VOICE_FEMALE
        else -> VOICE_MALE
    }

    private fun voiceSlotDisplayLabel(slot: Int): String = when (slot) {
        VOICE_FEMALE -> "미국 여성"
        VOICE_CUSTOM_3 -> if (isCustomSlotInstalled(VOICE_CUSTOM_3)) "음성 3 · ${voice3Label.ifBlank { "추가" }}" else "미국 남성"
        VOICE_CUSTOM_4 -> if (isCustomSlotInstalled(VOICE_CUSTOM_4)) "음성 4 · ${voice4Label.ifBlank { "추가" }}" else "미국 남성"
        else -> "미국 남성"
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
        VOICE_CUSTOM_3 -> if (isCustomSlotInstalled(VOICE_CUSTOM_3)) VOICE_CUSTOM_3 else (if (isEffectivePartnerVoiceFemale()) VOICE_MALE else VOICE_FEMALE)
        VOICE_CUSTOM_4 -> if (isCustomSlotInstalled(VOICE_CUSTOM_4)) VOICE_CUSTOM_4 else (if (isEffectivePartnerVoiceFemale()) VOICE_MALE else VOICE_FEMALE)
        else -> if (isEffectivePartnerVoiceFemale()) VOICE_MALE else VOICE_FEMALE
    }

    private fun isTikiTakaActiveContext(): Boolean =
        isTikiTakaMode && supportsTikiTakaFor(selectedIsCustom, selectedEnv, selectedCategory, bookmarkOnly, weakOnly, searchQuery)

    private fun isTikiTakaVisualActive(): Boolean =
        isTikiTakaActiveContext() && !isShadowing && !isHandsFree && !isListenAll

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        volumeControlStream = AudioManager.STREAM_MUSIC
        WindowCompat.setDecorFitsSystemWindows(window, false)
        loadPrefs()
        loadInitialData()
        pruneOrphanWeakKeys()
        syncProgressSetsWithThreshold(persist = true)
        validateRestoredSelection()
        neuralEngine = NeuralSpeechEngine(applicationContext)
        setupUi()
        setupBackPressHandler()
        initTtsEngine(notifyUser = false)
        initSpeechRecognizer()
        neuralEngine.initAsync {
            handler.post {
                if (isDestroyed || isFinishing) return@post
                activeSettingsEngineStatusView?.text = neuralEngine.statusSummaryText()
            }
        }
        showScreen(AppScreen.HOME)
    }

    private fun setupBackPressHandler() {
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                if (isRecording || isSttListening || isListenAll || isShadowing || isHandsFree || isPartnerWaiting || isPartnerSpeaking) {
                    stopAllAudio(keepRecording = false)
                    if (currentScreen == AppScreen.PRACTICE) renderPractice()
                    Toast.makeText(this@MainActivity, "재생/녹음을 중지했습니다.", Toast.LENGTH_SHORT).show()
                    return
                }
                when (currentScreen) {
                    AppScreen.PRACTICE -> navigateBackFromPractice()
                    AppScreen.FOCUS_LIST -> navigateBackFromFocusList()
                    AppScreen.SUBCATS -> {
                        activeHomeTab = if (browsingIsCustom) TAB_MY_DATA else TAB_LEARN
                        showScreen(AppScreen.HOME)
                    }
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
        val pool = if (selectedIsCustom) customItems else defaultItems
        val validEnvs = setOf(ENV_ALL) + pool.map { it.env }
        if (selectedEnv !in validEnvs) {
            selectedIsCustom = false; selectedEnv = ENV_ALL; selectedCategory = "전체"; currentIndex = 0; return
        }
        val base = if (selectedEnv == ENV_ALL) pool else pool.filter { it.env == selectedEnv }
        val validCats = setOf("전체") + base.map { it.category }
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

        // Instant in-app floating pill for tapped single-word pronunciation (replaces queued OS Toast)
        tvWordBadge = TextView(this).apply {
            textSize = 13.5f
            setTypeface(null, Typeface.BOLD)
            setPadding(dp(16), dp(8), dp(16), dp(8))
            gravity = Gravity.CENTER
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            elevation = dp(6).toFloat()
            isClickable = false
            isFocusable = false
            visibility = View.GONE
            layoutParams = FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.WRAP_CONTENT,
                FrameLayout.LayoutParams.WRAP_CONTENT,
                Gravity.TOP or Gravity.CENTER_HORIZONTAL
            ).apply {
                leftMargin = dp(24)
                rightMargin = dp(24)
                topMargin = dp(62)
            }
        }
        rootFrame.addView(tvWordBadge)

        ViewCompat.setOnApplyWindowInsetsListener(rootFrame) { _, insets ->
            val sysBars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            val ime = insets.getInsets(WindowInsetsCompat.Type.ime())
            val bottomPad = max(sysBars.bottom, ime.bottom)
            homeRoot.setPadding(sysBars.left, sysBars.top, sysBars.right, bottomPad)
            subcatRoot.setPadding(sysBars.left, sysBars.top, sysBars.right, bottomPad)
            focusListRoot.setPadding(sysBars.left, sysBars.top, sysBars.right, bottomPad)
            practiceRoot.setPadding(sysBars.left, sysBars.top, sysBars.right, bottomPad)
            val badgeLp = tvWordBadge.layoutParams as FrameLayout.LayoutParams
            badgeLp.topMargin = sysBars.top + dp(62)
            tvWordBadge.layoutParams = badgeLp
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
                hideKeyboard()
            }
            renderHome()
            if (showHomeSearch) etHomeSearch.requestFocus()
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
                        hideKeyboard()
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
        btnSubcatBack = makeIconBtn(R.drawable.ic_back, 40) {
            activeHomeTab = if (browsingIsCustom) TAB_MY_DATA else TAB_LEARN
            showScreen(AppScreen.HOME)
        }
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

        // Pinned 1-tap Continuous Listening bar (전체 듣기 | 배속 | 반복)
        focusListenBar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(16), dp(2), dp(16), dp(10))
        }
        btnFocusListenAll = TextView(this).apply {
            text = "▶ 전체 듣기"
            textSize = 13f
            setTypeface(null, Typeface.BOLD)
            gravity = Gravity.CENTER
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            setPadding(dp(12), dp(9), dp(12), dp(9))
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            setOnClickListener {
                if (isListenAll) stopAutoLoops() else startListenAll(fromStart = false)
            }
        }
        btnFocusListenSpeed = TextView(this).apply {
            text = "${speechRate}x"
            textSize = 12.5f
            setTypeface(null, Typeface.BOLD)
            gravity = Gravity.CENTER
            maxLines = 1
            minWidth = dp(52)
            setPadding(dp(10), dp(9), dp(10), dp(9))
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT)
            setOnClickListener {
                speechRate = when (speechRate) { 1.0f -> 0.8f; 0.8f -> 1.2f; else -> 1.0f }
                text = "${speechRate}x"
                savePrefs()
            }
        }
        btnFocusListenLoop = TextView(this).apply {
            text = "반복"
            textSize = 12.5f
            setTypeface(null, Typeface.BOLD)
            gravity = Gravity.CENTER
            maxLines = 1
            isSingleLine = true
            minWidth = dp(64)
            setPadding(dp(11), dp(9), dp(11), dp(9))
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT)
            setOnClickListener {
                listenAllLoop = !listenAllLoop
                savePrefs()
                updateFocusListenLoopButtonUi()
            }
        }
        focusListenBar.addView(btnFocusListenAll)
        focusListenBar.addView(space(8))
        focusListenBar.addView(btnFocusListenSpeed)
        focusListenBar.addView(space(8))
        focusListenBar.addView(btnFocusListenLoop)
        focusListRoot.addView(focusListenBar)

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
                when {
                    isListenAll || isShadowing || isHandsFree -> {
                        stopAutoLoops()
                        Toast.makeText(this@MainActivity, "자동 듣기를 중지했습니다.", Toast.LENGTH_SHORT).show()
                    }
                    isTikiTakaActiveContext() -> toggleRoleSwap()
                    else -> showScreen(AppScreen.FOCUS_LIST)
                }
            }
        }
        practiceStage.addView(tvModePill)
        practiceStage.addView(spaceV(14))

        // Partner Chat Bubble (Tiki-Taka only)
        partnerBubbleCard = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(14), dp(16), dp(14))
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = dp(12) }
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
                if (customItems.any { c -> c === it }) saveCustomDataToLocal() else saveDefaultDataToLocal()
                val updated = getActiveList()
                if (updated.isNotEmpty() && currentIndex !in updated.indices) {
                    currentIndex = updated.lastIndex
                }
                renderPractice()
            }
        }
        btnCardResult = TextView(this).apply {
            textSize = 11.5f
            setTypeface(null, Typeface.BOLD)
            setPadding(dp(9), dp(4), dp(9), dp(4))
            visibility = View.GONE
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { rightMargin = dp(4) }
        }
        cardTop.addView(tvCardBadge)
        cardTop.addView(cardSpacer)
        cardTop.addView(btnCardResult)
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
            setOnClickListener {
                if (pendingPassAction != PASS_ACTION_NONE) executePendingPassAction()
            }
        }
        resHeadRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setOnClickListener {
                if (pendingPassAction != PASS_ACTION_NONE) executePendingPassAction()
            }
        }
        tvResultHeader = TextView(this).apply {
            textSize = 12.5f
            setTypeface(null, Typeface.BOLD)
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }
        btnResultPause = TextView(this).apply {
            text = "계속 보기"
            textSize = 11.5f
            setTypeface(null, Typeface.BOLD)
            setPadding(dp(9), dp(4), dp(9), dp(4))
            visibility = View.GONE
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { rightMargin = dp(6) }
            setOnClickListener {
                if (pauseTikiTakaAutoAdvance()) {
                    Toast.makeText(this@MainActivity, "자동 넘김을 멈췄습니다. 확인 후 [다음 대사]를 눌러 주세요.", Toast.LENGTH_SHORT).show()
                }
            }
        }
        btnResultClose = makeIconBtn(R.drawable.ic_close, 28) {
            pauseTikiTakaAutoAdvance()
            pendingPassAction = PASS_ACTION_NONE
            activeResultItem = null
            resultCardVisible = false
            resultSheetCard.visibility = View.GONE
        }
        resHeadRow.addView(tvResultHeader)
        resHeadRow.addView(btnResultPause)
        resHeadRow.addView(btnResultClose)
        resultSheetCard.addView(resHeadRow)
        resultSheetCard.addView(spaceV(4))

        tvResultBody = TextView(this).apply {
            textSize = 13.5f
            setLineSpacing(0f, 1.32f)
            highlightColor = Color.TRANSPARENT
        }
        resultSheetCard.addView(tvResultBody)

        resultAudioRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            visibility = View.GONE
            setPadding(0, dp(9), 0, 0)
        }
        btnResultPlayMine = TextView(this).apply {
            text = "내 발음"
            textSize = 11.5f
            setTypeface(null, Typeface.BOLD)
            setPadding(dp(10), dp(6), dp(10), dp(6))
            setOnClickListener {
                pauseTikiTakaAutoAdvance()
                playMyRecording(preferResultItem = true)
            }
        }
        btnResultAbCompare = TextView(this).apply {
            text = "A/B 비교"
            textSize = 11.5f
            setTypeface(null, Typeface.BOLD)
            setPadding(dp(10), dp(6), dp(10), dp(6))
            setOnClickListener {
                pauseTikiTakaAutoAdvance()
                startABCompare(preferResultItem = true)
            }
        }
        val resultRowSpacer = View(this).apply {
            layoutParams = LinearLayout.LayoutParams(0, 1, 1f)
        }
        btnResultNext = TextView(this).apply {
            text = "다음 대사 →"
            textSize = 12f
            setTypeface(null, Typeface.BOLD)
            setPadding(dp(13), dp(6), dp(13), dp(6))
            visibility = View.GONE
            setOnClickListener { executePendingPassAction() }
        }
        resultAudioRow.addView(btnResultPlayMine)
        resultAudioRow.addView(space(6))
        resultAudioRow.addView(btnResultAbCompare)
        resultAudioRow.addView(resultRowSpacer)
        resultAudioRow.addView(btnResultNext)
        resultSheetCard.addView(resultAudioRow)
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
        btnDockPrevWrap = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            layoutParams = LinearLayout.LayoutParams(dp(46), dp(48))
            setOnClickListener { navigateTurn(-1) }
        }
        ivDockPrev = ImageView(this).apply {
            setImageResource(R.drawable.ic_prev)
            layoutParams = LinearLayout.LayoutParams(dp(20), dp(20))
        }
        tvDockPrev = TextView(this).apply {
            text = "이전"
            textSize = 10f
            setTypeface(null, Typeface.BOLD)
            gravity = Gravity.CENTER
        }
        btnDockPrevWrap.addView(ivDockPrev)
        btnDockPrevWrap.addView(tvDockPrev)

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
                if (!scoreCheckEnabled) advanceWithoutScoreCheck()
                else if (sttInputMode != STT_MODE_PTT && !isNeuralSttAnalyzing) startSttSession(fromPtt = false)
            }
            setOnTouchListener { v, event ->
                if (!scoreCheckEnabled || sttInputMode != STT_MODE_PTT) return@setOnTouchListener false
                when (event.actionMasked) {
                    MotionEvent.ACTION_DOWN -> {
                        v.parent?.requestDisallowInterceptTouchEvent(true)
                        handlePttPressDown()
                        true
                    }
                    MotionEvent.ACTION_UP -> {
                        v.parent?.requestDisallowInterceptTouchEvent(false)
                        v.performClick()
                        handlePttRelease()
                        true
                    }
                    MotionEvent.ACTION_CANCEL -> {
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

        btnDockNextWrap = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            layoutParams = LinearLayout.LayoutParams(dp(46), dp(48))
            setOnClickListener { navigateTurn(1) }
        }
        ivDockNext = ImageView(this).apply {
            setImageResource(R.drawable.ic_next)
            layoutParams = LinearLayout.LayoutParams(dp(20), dp(20))
        }
        tvDockNext = TextView(this).apply {
            text = "다음"
            textSize = 10f
            setTypeface(null, Typeface.BOLD)
            gravity = Gravity.CENTER
        }
        btnDockNextWrap.addView(ivDockNext)
        btnDockNextWrap.addView(tvDockNext)

        dockPttRow.addView(btnDockPrevWrap)
        dockPttRow.addView(space(12))
        dockPttRow.addView(btnDockSpeakerWrap)
        dockPttRow.addView(space(16))
        dockPttRow.addView(btnDockMicWrap)
        dockPttRow.addView(space(16))
        dockPttRow.addView(btnDockSpeed)
        dockPttRow.addView(space(12))
        dockPttRow.addView(btnDockNextWrap)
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
            textSize = 12f
            gravity = Gravity.CENTER
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.START
            setPadding(dp(4), dp(8), dp(4), 0)
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)
        }
        practiceDock.addView(tvDockCaption)
        practiceRoot.addView(practiceDock)
    }

    // ==================== SCREEN ROUTING ====================
    private fun showScreen(screen: AppScreen) {
        if (currentScreen != screen) {
            stopAllAudio(keepRecording = false)
            hideKeyboard()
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
        if (pendingPassAction == PASS_ACTION_FINISH_DIALOGUE && isTikiTakaActiveContext()) {
            dialogueFinishedFlag = true
            saveCurrentResumePosition(true)
        } else {
            if ((tikiTakaAdvanceRunnable != null || pendingPassAction == PASS_ACTION_NEXT_TURN) && isTikiTakaActiveContext()) {
                val list = getActiveList()
                val cur = list.getOrNull(currentIndex)
                val next = list.getOrNull(currentIndex + 1)
                if (cur != null && next != null && next.env == cur.env && next.category == cur.category) {
                    currentIndex += 1
                }
            }
            if (!dialogueFinishedFlag) saveCurrentResumePosition(false)
        }
        pendingPassAction = PASS_ACTION_NONE
        stopAllAudio(keepRecording = false)
        dialogueFinishedFlag = false
        if (!isTikiTakaActiveContext()) {
            showScreen(AppScreen.FOCUS_LIST)
        } else {
            browsingIsCustom = selectedIsCustom
            browsingEnv = selectedEnv
            showScreen(AppScreen.SUBCATS)
        }
    }

    private fun navigateBackFromFocusList() {
        stopAllAudio(keepRecording = false)
        if (bookmarkOnly || weakOnly || searchQuery.isNotBlank() || selectedEnv == ENV_ALL) {
            bookmarkOnly = false
            weakOnly = false
            showScreen(AppScreen.HOME)
        } else {
            browsingIsCustom = selectedIsCustom
            browsingEnv = selectedEnv
            showScreen(AppScreen.SUBCATS)
        }
    }

    private fun enterCategory(
        isCustom: Boolean,
        env: String,
        category: String,
        useTikiTaka: Boolean,
        bmOnly: Boolean = false,
        wkOnly: Boolean = false,
        query: String = "",
        openFocusListFirst: Boolean = false,
        directPractice: Boolean = false,
        resumeIndex: Int? = null,
        restartFromZero: Boolean = false,
        silentResumeToast: Boolean = false,
        preserveTikiMode: Boolean = false
    ) {
        stopAllAudio(keepRecording = false)
        selectedIsCustom = isCustom
        selectedEnv = env
        selectedCategory = category
        val canTiki = supportsTikiTakaFor(isCustom, env, category, bmOnly, wkOnly, query)
        if (canTiki && !preserveTikiMode) isTikiTakaMode = useTikiTaka
        bookmarkOnly = bmOnly
        weakOnly = wkOnly
        searchQuery = query
        val activeList = getActiveList()
        val useTikiNow = if (preserveTikiMode) useTikiTaka && canTiki else isTikiTakaActiveContext()
        currentIndex = when {
            resumeIndex != null && resumeIndex in activeList.indices -> resumeIndex
            !restartFromZero && !bmOnly && !wkOnly && query.isBlank() && env != ENV_ALL && category != "전체" ->
                getSavedResumeIndex(isCustom, env, category, activeList.size)
            else -> 0
        }
        dialogueFinishedFlag = false
        resultCardVisible = false
        resetFeedbackPanels()
        if (!openFocusListFirst) saveCurrentResumePosition(false) else savePrefs()

        if (openFocusListFirst || (!useTikiNow && !directPractice)) {
            showScreen(AppScreen.FOCUS_LIST)
        } else {
            showScreen(AppScreen.PRACTICE)
            if (currentIndex > 0 && !silentResumeToast) {
                Toast.makeText(this, "${currentIndex + 1}번 문장부터 이어서 시작합니다.", Toast.LENGTH_SHORT).show()
            }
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
        if (::tvWordBadge.isInitialized) {
            tvWordBadge.background = roundedBgInt(t.accent, 20)
            tvWordBadge.setTextColor(t.onAccent)
        }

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
        if (searchQuery.isEmpty() && etHomeSearch.text.isNotEmpty()) {
            etHomeSearch.setText("")
        }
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
                        enterCategory(isCustom = false, env = ENV_ALL, category = "전체", useTikiTaka = false, query = searchQuery, openFocusListFirst = true)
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
            text = if (cnt > 0) "${cnt}문장 연습 · 평균 정확도 ${avg}%" else "상황을 선택해 대화를 시작해 보세요"
            setTextColor(t.textPrimary); textSize = 15f; setTypeface(null, Typeface.BOLD); setPadding(0, dp(3), 0, 0)
        })
        sumRow.addView(leftCol)
        summaryCard.addView(sumRow)
        val validResume = resolveValidSession(lastSession)
        if (validResume != null) {
            summaryCard.addView(View(this).apply {
                setBackgroundColor(t.divider)
                layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 1).apply {
                    topMargin = dp(12); bottomMargin = dp(11)
                }
            })
            val resRow = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setOnClickListener {
                    enterCategory(
                        isCustom = validResume.first.isCustom,
                        env = validResume.first.env,
                        category = validResume.first.category,
                        useTikiTaka = validResume.first.useTikiTaka,
                        openFocusListFirst = false,
                        directPractice = true,
                        resumeIndex = validResume.first.index,
                        silentResumeToast = true
                    )
                }
            }
            resRow.addView(TextView(this).apply {
                text = "이어하기"
                setTextColor(t.accentText); textSize = 11f; setTypeface(null, Typeface.BOLD)
                setPadding(dp(9), dp(4), dp(9), dp(4))
                background = roundedBgInt(t.accentSoft, 20)
            })
            resRow.addView(space(10))
            val resCol = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            }
            resCol.addView(TextView(this).apply {
                text = "${validResume.first.env} · ${validResume.first.category}"
                setTextColor(t.textPrimary); textSize = 13f; setTypeface(null, Typeface.BOLD)
                maxLines = 1; ellipsize = TextUtils.TruncateAt.END
            })
            resCol.addView(TextView(this).apply {
                val modeTxt = if (validResume.first.useTikiTaka) "티키타카" else "선택 집중"
                text = "$modeTxt · ${validResume.first.index + 1}/${validResume.second}번 문장"
                setTextColor(t.textSecondary); textSize = 11.5f; setPadding(0, dp(1), 0, 0)
            })
            resRow.addView(resCol)
            resRow.addView(ImageView(this).apply {
                setImageResource(R.drawable.ic_next); setColorFilter(t.accent)
                layoutParams = LinearLayout.LayoutParams(dp(18), dp(18))
            })
            summaryCard.addView(resRow)
        }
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
        val envItems = defaultItems.filter { it.env == env }
        val prog = getProgressForItems(envItems, isCustom = false, modeIsTiki = isTikiTakaMode)
        val pct = if (prog.total > 0) ((prog.done * 100f) / prog.total).toInt() else 0
        return makeCleanCard(15, 15).apply {
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            when (prog.status) {
                "done" -> background = borderedBg(t.doneBg, t.success, 14, 2)
                "progress" -> background = borderedBg(t.progBg, t.accent, 14, 2)
            }
            setOnClickListener {
                browsingIsCustom = false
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
                when (prog.status) {
                    "done" -> { text = "✓ 완료 ${prog.done}/${prog.total}"; setTextColor(t.success); setTypeface(null, Typeface.BOLD) }
                    "progress" -> { text = "진행 ${prog.done}/${prog.total} (${pct}%)"; setTextColor(t.accentText); setTypeface(null, Typeface.BOLD) }
                    else -> { text = "${envItems.size}문장"; setTextColor(t.textTertiary) }
                }
                textSize = 11f
                setPadding(0, dp(6), 0, 0)
            })
            if (prog.done > 0) addView(makeMiniProgressBar(pct, prog.status == "done", 7))
        }
    }

    // Tab 2: 복습 (북마크 문장 + 약점 문장)
    private fun renderReviewTab() {
        val t = uiTheme
        pruneOrphanWeakKeys()
        val bmCount = defaultItems.count { it.bookmarked } + customItems.count { it.bookmarked }

        val topRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        val cardBm = makeCleanCard(15, 14).apply {
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            setOnClickListener {
                if (bmCount == 0) Toast.makeText(this@MainActivity, "저장한 북마크 문장이 없습니다.", Toast.LENGTH_SHORT).show()
                else enterCategory(isCustom = false, env = ENV_ALL, category = "전체", useTikiTaka = false, bmOnly = true, openFocusListFirst = true)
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
                else enterCategory(isCustom = false, env = ENV_ALL, category = "전체", useTikiTaka = false, wkOnly = true, openFocusListFirst = true)
            }
        }
        cardWeak.addView(TextView(this).apply { text = "약점 문장"; setTextColor(t.textSecondary); textSize = 12.5f })
        cardWeak.addView(TextView(this).apply {
            text = "${weakSet.size}문장"; setTextColor(if (weakSet.isNotEmpty()) t.danger else t.textPrimary); textSize = 18f; setTypeface(null, Typeface.BOLD); setPadding(0, dp(4), 0, 0)
        })

        topRow.addView(cardBm); topRow.addView(space(12)); topRow.addView(cardWeak)
        homeBody.addView(topRow)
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

        // Secondary clean tonal row (직접 추가 | 내보내기)
        val secRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        secRow.addView(makeTonalBtn("직접 추가", 1.15f) { showDirectAddDialogueDialog() })
        secRow.addView(space(8))
        secRow.addView(makeTonalBtn("내보내기", 0.85f) {
            if (customItems.isEmpty()) Toast.makeText(this, "내보낼 사용자 지정 문장이 없습니다.", Toast.LENGTH_SHORT).show()
            else { exportCustomMode = true; exportCsvLauncher.launch("custom_speaking.csv") }
        })
        homeBody.addView(secRow)
        homeBody.addView(spaceV(16))

        val customResume = resolveValidSession(lastCustomSession)
        if (customResume != null) {
            val rCard = makeCleanCard(14, 12).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                background = borderedBg(t.progBg, t.accent, 14, 2)
                setOnClickListener {
                    enterCategory(
                        isCustom = true,
                        env = customResume.first.env,
                        category = customResume.first.category,
                        useTikiTaka = customResume.first.useTikiTaka,
                        openFocusListFirst = false,
                        directPractice = true,
                        resumeIndex = customResume.first.index,
                        silentResumeToast = true
                    )
                }
            }
            rCard.addView(TextView(this).apply {
                text = "이어하기"
                setTextColor(t.accentText); textSize = 11f; setTypeface(null, Typeface.BOLD)
                setPadding(dp(9), dp(4), dp(9), dp(4))
                background = roundedBgInt(t.accentSoft, 20)
            })
            rCard.addView(space(10))
            val rCol = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            }
            rCol.addView(TextView(this).apply {
                text = "${customResume.first.env} · ${customResume.first.category}"
                setTextColor(t.textPrimary); textSize = 13.5f; setTypeface(null, Typeface.BOLD)
                maxLines = 1; ellipsize = TextUtils.TruncateAt.END
            })
            rCol.addView(TextView(this).apply {
                val mTxt = if (customResume.first.useTikiTaka) "티키타카" else "선택 집중"
                text = "$mTxt · ${customResume.first.index + 1}/${customResume.second}번 문장"
                setTextColor(t.textSecondary); textSize = 11.5f; setPadding(0, dp(2), 0, 0)
            })
            rCard.addView(rCol)
            rCard.addView(ImageView(this).apply {
                setImageResource(R.drawable.ic_next); setColorFilter(t.accent)
                layoutParams = LinearLayout.LayoutParams(dp(18), dp(18))
            })
            homeBody.addView(rCard)
            homeBody.addView(spaceV(16))
        }

        val groups = customItems.map { it.env }.distinct()
        homeBody.addView(TextView(this).apply {
            text = "대분류 선택 (${groups.size}개 · 총 ${customItems.size}문장)"
            setTextColor(t.textSecondary); textSize = 13f; setTypeface(null, Typeface.BOLD)
            setPadding(dp(2), 0, 0, dp(10))
        })

        if (groups.isEmpty()) {
            val emptyCard = makeCleanCard(16, 28).apply { gravity = Gravity.CENTER }
            emptyCard.addView(TextView(this).apply {
                text = "등록된 사용자 지정 자료가 없습니다."
                setTextColor(t.textSecondary); textSize = 14.5f; setTypeface(null, Typeface.BOLD); gravity = Gravity.CENTER
            })
            emptyCard.addView(TextView(this).apply {
                text = "[직접 추가]로 상대방·내 대화를 이어서 만들거나,\nCSV 파일을 불러와 대분류·소분류별로 티키타카와 선택 집중을 연습할 수 있습니다."
                setTextColor(t.textTertiary); textSize = 12.5f; gravity = Gravity.CENTER; setPadding(0, dp(6), 0, 0)
            })
            homeBody.addView(emptyCard)
        } else {
            groups.forEach { grp ->
                val grpItems = customItems.filter { it.env == grp }
                val subCats = grpItems.map { it.category }.distinct()
                val isDialogue = customSetHasDialogue(grp)
                val prog = getProgressForItems(grpItems, isCustom = true, modeIsTiki = isDialogue && isTikiTakaMode)
                val pct = if (prog.total > 0) ((prog.done * 100f) / prog.total).toInt() else 0
                val row = makeCleanCard(16, 15).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                    when (prog.status) {
                        "done" -> background = borderedBg(t.doneBg, t.success, 14, 2)
                        "progress" -> background = borderedBg(t.progBg, t.accent, 14, 2)
                    }
                    setOnClickListener {
                        browsingIsCustom = true
                        browsingEnv = grp
                        showScreen(AppScreen.SUBCATS)
                    }
                }
                val iconBadge = FrameLayout(this).apply {
                    layoutParams = LinearLayout.LayoutParams(dp(42), dp(42))
                    background = roundedBgInt(t.accentSoft, 12)
                }
                iconBadge.addView(ImageView(this).apply {
                    setImageResource(ThemeRegistry.envIconRes(grp))
                    setColorFilter(t.accent)
                    layoutParams = FrameLayout.LayoutParams(dp(21), dp(21), Gravity.CENTER)
                })
                row.addView(iconBadge)
                row.addView(space(14))

                val col = LinearLayout(this).apply {
                    orientation = LinearLayout.VERTICAL
                    layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
                }
                col.addView(TextView(this).apply {
                    text = grp; setTextColor(t.textPrimary); textSize = 16f; setTypeface(null, Typeface.BOLD)
                })
                val subPreview = subCats.take(3).joinToString(" · ")
                val typeTag = if (isDialogue) "대화형 · " else ""
                val progSuffix = when (prog.status) {
                    "done" -> " · ✓ 완료 ${prog.done}/${prog.total}"
                    "progress" -> " · 진행 ${prog.done}/${prog.total} (${pct}%)"
                    else -> ""
                }
                col.addView(TextView(this).apply {
                    text = "$typeTag${subCats.size}개 소분류 · ${grpItems.size}문장$progSuffix"
                    setTextColor(when (prog.status) { "done" -> t.success; "progress" -> t.accentText; else -> t.textSecondary })
                    if (prog.status != "none") setTypeface(null, Typeface.BOLD)
                    textSize = 12f; setPadding(0, dp(3), 0, 0)
                })
                col.addView(TextView(this).apply {
                    text = subPreview
                    setTextColor(t.textTertiary); textSize = 11.5f
                    maxLines = 1; ellipsize = TextUtils.TruncateAt.END; setPadding(0, dp(2), 0, 0)
                })
                if (prog.done > 0) col.addView(makeMiniProgressBar(pct, prog.status == "done", 6))
                row.addView(col)
                row.addView(makeIconBtn(R.drawable.ic_trash, 36, t.textTertiary) { confirmDeleteCustomGroup(grp) })
                row.addView(ImageView(this).apply {
                    setImageResource(R.drawable.ic_next); setColorFilter(t.textTertiary)
                    layoutParams = LinearLayout.LayoutParams(dp(18), dp(18))
                })
                homeBody.addView(row)
                homeBody.addView(spaceV(10))
            }
        }
    }

    // ==================== SCREEN 2: SUBCATEGORIES (BUILTIN + CUSTOM 2-TIER) ====================
    private fun renderSubcats() {
        val t = uiTheme
        btnSubcatBack.setColorFilter(t.textPrimary)
        btnSubcatSettings.setColorFilter(t.textSecondary)
        tvSubcatTitle.text = browsingEnv
        tvSubcatTitle.setTextColor(t.textPrimary)

        subcatBody.removeAllViews()

        val itemsInEnv = (if (browsingIsCustom) customItems else defaultItems).filter { it.env == browsingEnv }
        val rawCats = itemsInEnv.map { it.category }.distinct()
        val cats = if (browsingIsCustom && rawCats.any { looksLikeDateLabel(it) }) {
            rawCats.sortedWith(
                compareByDescending<String> { looksLikeDateLabel(it) }
                    .thenByDescending { dateSortKey(it) }
            )
        } else rawCats
        val canTikiGroup = !browsingIsCustom || customSetHasDialogue(browsingEnv)

        // Clean Segmented Mode Switch: 티키타카 대화 | 선택 집중 (목록)
        if (canTikiGroup) {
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
        }

        if (cats.isEmpty()) {
            subcatBody.addView(TextView(this).apply {
                text = "소분류 항목이 없습니다."
                setTextColor(t.textSecondary); textSize = 14f; gravity = Gravity.CENTER; setPadding(0, dp(40), 0, dp(40))
            })
            return
        }

        // 기본 상황별 회화에서만 대분류 전체 듣기 노출 (내 자료는 각 날짜/소분류별 전체듣기 버튼 사용)
        if (!browsingIsCustom) {
            val listenAllGroupBtn = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(15), dp(12), dp(15), dp(12))
                background = borderedBg(t.accentSoft, t.accent, 13, 1)
                setOnClickListener {
                    enterCategory(
                        isCustom = false,
                        env = browsingEnv,
                        category = "전체",
                        useTikiTaka = false,
                        openFocusListFirst = true,
                        restartFromZero = true,
                        preserveTikiMode = true
                    )
                    startListenAll(fromStart = true)
                }
            }
            listenAllGroupBtn.addView(ImageView(this).apply {
                setImageResource(R.drawable.ic_speaker)
                setColorFilter(t.accent)
                layoutParams = LinearLayout.LayoutParams(dp(18), dp(18))
            })
            listenAllGroupBtn.addView(space(9))
            listenAllGroupBtn.addView(TextView(this).apply {
                text = "$browsingEnv 전체 듣기 (상대방 + 내 말 · ${itemsInEnv.size}문장)"
                setTextColor(t.accentText); textSize = 13.5f; setTypeface(null, Typeface.BOLD)
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            })
            listenAllGroupBtn.addView(TextView(this).apply {
                text = "▶ 재생"
                setTextColor(t.accentText); textSize = 12f; setTypeface(null, Typeface.BOLD)
            })
            subcatBody.addView(listenAllGroupBtn)
            subcatBody.addView(spaceV(12))
        }

        cats.forEach { cat ->
            val catItems = itemsInEnv.filter { it.category == cat }
            val catCanTiki = !browsingIsCustom || customSetHasDialogue(browsingEnv, cat)
            val launchTiki = catCanTiki && isTikiTakaMode
            val prog = getProgressForItems(catItems, browsingIsCustom, launchTiki)
            val savedResumeIdx = getSavedResumeIndex(browsingIsCustom, browsingEnv, cat, catItems.size)
            val pct = if (prog.total > 0) ((prog.done * 100f) / prog.total).toInt() else 0
            val preview = catItems.firstOrNull()?.en.orEmpty()
            val resumeHint = if (savedResumeIdx > 0) "이어하기 ${savedResumeIdx + 1}/${catItems.size} · " else ""
            val row = makeCleanCard(14, 13).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                when {
                    prog.status == "done" -> background = borderedBg(t.doneBg, t.success, 14, 2)
                    prog.status == "progress" || savedResumeIdx > 0 -> background = borderedBg(t.progBg, t.accent, 14, 2)
                }
                setOnClickListener {
                    enterCategory(browsingIsCustom, browsingEnv, cat, useTikiTaka = launchTiki, openFocusListFirst = !launchTiki)
                }
            }
            val col = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            }
            val titleRow = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
            }
            titleRow.addView(TextView(this).apply {
                text = cat; setTextColor(t.textPrimary); textSize = 15f; setTypeface(null, Typeface.BOLD)
                maxLines = 1; ellipsize = TextUtils.TruncateAt.END
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            })
            titleRow.addView(space(6))
            when {
                prog.status == "done" -> titleRow.addView(TextView(this).apply {
                    text = "✓ 완료"; setTextColor(t.success); textSize = 10.5f; setTypeface(null, Typeface.BOLD)
                    setPadding(dp(7), dp(2), dp(7), dp(2)); background = roundedBgInt(t.successSoft, 20)
                })
                prog.status == "progress" -> titleRow.addView(TextView(this).apply {
                    text = "${prog.done}/${prog.total}"; setTextColor(t.accentText); textSize = 10.5f; setTypeface(null, Typeface.BOLD)
                    setPadding(dp(7), dp(2), dp(7), dp(2)); background = roundedBgInt(t.accentSoft, 20)
                })
                savedResumeIdx > 0 -> titleRow.addView(TextView(this).apply {
                    text = "이어하기"; setTextColor(t.accentText); textSize = 10.5f; setTypeface(null, Typeface.BOLD)
                    setPadding(dp(7), dp(2), dp(7), dp(2)); background = roundedBgInt(t.accentSoft, 20)
                })
                else -> titleRow.addView(TextView(this).apply {
                    text = "${catItems.size}"; setTextColor(t.textTertiary); textSize = 11.5f; setPadding(dp(2), 0, dp(2), 0)
                })
            }
            col.addView(titleRow)

            val subLine = resumeHint + (if (browsingIsCustom && catCanTiki) "대화형 · $preview" else preview)
            col.addView(TextView(this).apply {
                text = subLine; setTextColor(t.textSecondary); textSize = 12f
                maxLines = 1; ellipsize = TextUtils.TruncateAt.END; setPadding(0, dp(4), 0, 0)
            })
            if (prog.done > 0) col.addView(makeMiniProgressBar(pct, prog.status == "done", 7))
            row.addView(col)
            row.addView(space(8))

            // 소분류(그날 대화) 하나만 1탭으로 상대방+내 말 전체듣기
            val btnListenCat = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER
                contentDescription = "$cat 전체 듣기"
                setPadding(dp(7), dp(6), dp(8), dp(6))
                background = roundedBgInt(t.accentSoft, 10)
                isClickable = true
                setOnClickListener {
                    enterCategory(
                        isCustom = browsingIsCustom,
                        env = browsingEnv,
                        category = cat,
                        useTikiTaka = false,
                        openFocusListFirst = true,
                        restartFromZero = true,
                        preserveTikiMode = true
                    )
                    startListenAll(fromStart = true)
                }
            }
            btnListenCat.addView(ImageView(this).apply {
                setImageResource(R.drawable.ic_speaker)
                setColorFilter(t.accent)
                layoutParams = LinearLayout.LayoutParams(dp(14), dp(14))
            })
            btnListenCat.addView(space(3))
            btnListenCat.addView(TextView(this).apply {
                text = "전체듣기"
                setTextColor(t.accentText); textSize = 11f; setTypeface(null, Typeface.BOLD)
                maxLines = 1; isSingleLine = true
            })
            row.addView(btnListenCat)

            if (browsingIsCustom) {
                row.addView(space(2))
                row.addView(makeIconBtn(R.drawable.ic_trash, 32, t.textTertiary) { confirmDeleteCustomSubCategory(browsingEnv, cat) })
            }
            row.addView(space(2))
            row.addView(ImageView(this).apply {
                setImageResource(R.drawable.ic_next); setColorFilter(t.textTertiary)
                layoutParams = LinearLayout.LayoutParams(dp(16), dp(16))
            })
            subcatBody.addView(row)
            subcatBody.addView(spaceV(10))
        }
    }

    // ==================== SCREEN 3: FULL-SCREEN BILINGUAL FOCUS LIST ====================
    private fun updateFocusListenLoopButtonUi() {
        val t = uiTheme
        btnFocusListenLoop.text = if (listenAllLoop) "반복 ON" else "반복"
        btnFocusListenLoop.background = if (listenAllLoop) borderedBg(t.accentSoft, t.accent, 12, 1) else roundedBgInt(t.surfaceMuted, 12)
        btnFocusListenLoop.setTextColor(if (listenAllLoop) t.accentText else t.textSecondary)
    }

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
            selectedCategory == "전체" -> if (selectedEnv == ENV_ALL) "전체 문장" else selectedEnv
            else -> selectedCategory
        }
        val focusProg = getProgressForItems(list, isCustom = selectedIsCustom, modeIsTiki = false)
        tvFocusCount.text = if (focusProg.total in 1 until list.size) {
            "내 문장 ${focusProg.done}/${focusProg.total}"
        } else {
            "${list.size}문장"
        }

        focusListenBar.visibility = if (list.isEmpty()) View.GONE else View.VISIBLE
        if (isListenAll) {
            val safePos = currentIndex.coerceIn(0, (list.size - 1).coerceAtLeast(0)) + 1
            btnFocusListenAll.text = "■ 듣기 중지 ($safePos/${list.size})"
            btnFocusListenAll.background = roundedBgInt(t.danger, 12)
            btnFocusListenAll.setTextColor(Color.WHITE)
        } else {
            btnFocusListenAll.text = "▶ 전체 듣기 (${list.size}문장)"
            btnFocusListenAll.background = roundedBgInt(t.accent, 12)
            btnFocusListenAll.setTextColor(t.onAccent)
        }
        btnFocusListenSpeed.text = "${speechRate}x"
        btnFocusListenSpeed.background = roundedBgInt(t.surfaceMuted, 12)
        btnFocusListenSpeed.setTextColor(t.textPrimary)
        updateFocusListenLoopButtonUi()

        focusBody.removeAllViews()
        if (list.isEmpty()) {
            focusBody.addView(TextView(this).apply {
                text = "표시할 문장이 없습니다."
                setTextColor(t.textSecondary); textSize = 14.5f; gravity = Gravity.CENTER; setPadding(0, dp(48), 0, dp(48))
            })
            return
        }

        var activeRowView: View? = null
        list.forEachIndexed { idx, item ->
            if (idx > 0) focusBody.addView(spaceV(10))
            val k = itemKey(item)
            val isWeak = k in weakSet
            val isDone = k in completedSet
            val best = bestScores[k] ?: 0
            val isCurrent = (idx == currentIndex)
            val isNowPlaying = isListenAll && isCurrent
            val row = makeCleanCard(16, 13).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                background = when {
                    isNowPlaying -> borderedBg(t.progBg, t.accent, 14, 2)
                    isDone && isCurrent -> borderedBg(t.doneBg, t.accent, 14, 2)
                    isDone -> borderedBg(t.doneBg, t.success, 14, 2)
                    isCurrent -> borderedBg(t.cardBg, t.accent, 14, 2)
                    else -> background
                }
                setOnClickListener {
                    stopAllAudio(keepRecording = false)
                    if (supportsTikiTakaFor(selectedIsCustom, selectedEnv, selectedCategory, bookmarkOnly, weakOnly, searchQuery)) {
                        isTikiTakaMode = false
                    }
                    currentIndex = idx
                    dialogueFinishedFlag = false
                    resultCardVisible = false
                    resetFeedbackPanels()
                    saveCurrentResumePosition(false)
                    showScreen(AppScreen.PRACTICE)
                }
            }
            if (isCurrent) activeRowView = row

            val col = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            }

            val isCustomItem = selectedIsCustom || customItems.any { it === item }
            val metaLine = buildString {
                append(String.format(Locale.US, "%02d", idx + 1))
                if (!isCustomItem || customSetHasDialogue(item.env, item.category)) {
                    append(if (item.speaker.equals("Partner", true)) " · 상대" else " · 나")
                } else {
                    append(" · 내 자료")
                }
                if (isDone) append(if (best > 0) " · ✓ 완료 (${best}%)" else " · ✓ 완료")
                if (item.bookmarked) append(" · 북마크")
                if (isWeak) append(" · 약점")
                if (isNowPlaying) {
                    val isP = isAiPartnerTurn(item)
                    val vLabel = voiceSlotDisplayLabel(if (isP) effectivePartnerVoiceSlot() else effectiveExampleVoiceSlot())
                    if (!isCustomItem || customSetHasDialogue(item.env, item.category)) {
                        append(if (isP) " · ▶ 상대방 듣는 중 ($vLabel)" else " · ▶ 내 말 듣는 중 ($vLabel)")
                    } else {
                        append(" · ▶ 듣는 중 ($vLabel)")
                    }
                } else if (isCurrent && idx > 0) append(" · 이어하기")
            }
            col.addView(TextView(this).apply {
                text = metaLine
                setTextColor(when {
                    isNowPlaying -> t.accentText
                    isWeak -> t.danger
                    isDone -> t.success
                    isCurrent && idx > 0 -> t.accentText
                    else -> t.textTertiary
                })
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
                val slot = if (isAiPartnerTurn(item)) effectivePartnerVoiceSlot() else effectiveExampleVoiceSlot()
                speakTextUnified(item.en, slot, speechRate, "SINGLE_ITEM")
            }

            row.addView(col)
            row.addView(space(8))
            row.addView(btnListen)
            focusBody.addView(row)
        }
        val targetRow = activeRowView
        if (targetRow != null && (currentIndex > 0 || isListenAll)) {
            focusScroll.post { focusScroll.smoothScrollTo(0, (targetRow.top - dp(40)).coerceAtLeast(0)) }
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
            selectedCategory == "전체" -> if (selectedEnv == ENV_ALL) "전체" else selectedEnv
            else -> selectedCategory
        }

        // Progress bar styling
        progressTrack.background = roundedBgInt(t.surfaceMuted, 2)
        progressFill.background = roundedBgInt(t.accent, 2)

        // Dock styling
        practiceDockDivider.setBackgroundColor(t.divider)
        practiceDock.setBackgroundColor(t.navBg)
        btnDockPrevWrap.background = roundedBgInt(t.surfaceMuted, 14)
        ivDockPrev.setColorFilter(t.textPrimary)
        tvDockPrev.setTextColor(t.textPrimary)
        btnDockNextWrap.background = roundedBgInt(t.surfaceMuted, 14)
        ivDockNext.setColorFilter(t.textPrimary)
        tvDockNext.setTextColor(t.textPrimary)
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
        val sheetBorder = when {
            pendingPassAction == PASS_ACTION_NONE -> t.divider
            resultSheetPassedStyle -> t.success
            else -> t.accent
        }
        resultSheetCard.background = borderedBg(t.cardBg, sheetBorder, 14, if (pendingPassAction != PASS_ACTION_NONE) 2 else 1)
        btnResultPause.background = roundedBgInt(t.accentSoft, 8)
        btnResultPause.setTextColor(t.accentText)
        btnResultPlayMine.background = roundedBgInt(t.surfaceMuted, 16)
        btnResultPlayMine.setTextColor(t.textPrimary)
        btnResultAbCompare.background = roundedBgInt(t.accentSoft, 16)
        btnResultAbCompare.setTextColor(t.accentText)
        btnResultNext.background = roundedBgInt(t.accent, 16)
        btnResultNext.setTextColor(t.onAccent)
        btnResultClose.setColorFilter(t.textTertiary)
        if (!scoreCheckEnabled) resultCardVisible = false
        resultSheetCard.visibility = if (resultCardVisible) View.VISIBLE else View.GONE

        if (list.isNotEmpty() && currentIndex !in list.indices) currentIndex = 0
        updatePracticeDockMicUi()

        if (list.isEmpty()) {
            tvPracticeProgressText.text = "0 / 0"
            progressFill.layoutParams = FrameLayout.LayoutParams(0, FrameLayout.LayoutParams.MATCH_PARENT)
            tvModePill.visibility = View.GONE
            partnerBubbleCard.visibility = View.GONE
            btnCardResult.visibility = View.GONE
            btnCardResult.setOnClickListener(null)
            btnCardHideEn.visibility = View.GONE
            btnCardBookmark.visibility = View.GONE
            btnDockPrevWrap.alpha = 0.35f
            btnDockNextWrap.alpha = 0.35f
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

        btnCardHideEn.visibility = View.VISIBLE
        btnCardBookmark.visibility = View.VISIBLE
        if (currentIndex !in list.indices) currentIndex = 0
        tvPracticeProgressText.text = "${currentIndex + 1} / ${list.size}"
        val progressRatio = (currentIndex + 1).toFloat() / list.size.coerceAtLeast(1)
        progressTrack.post {
            if (progressTrack.width > 0 && getActiveList().isNotEmpty()) {
                progressFill.layoutParams = FrameLayout.LayoutParams((progressTrack.width * progressRatio).toInt().coerceAtLeast(dp(6)), FrameLayout.LayoutParams.MATCH_PARENT)
            }
        }

        val item = list[currentIndex]
        val tikiVisual = isTikiTakaVisualActive()
        val isAiTurn = isAiPartnerTurn(item)

        // Top Mode Pill
        tvModePill.visibility = View.VISIBLE
        tvModePill.background = roundedBgInt(t.accentSoft, 20)
        tvModePill.setTextColor(t.accentText)
        tvModePill.text = when {
            isListenAll -> "대화 전체 듣기 중 (${currentIndex + 1}/${list.size}) · 탭하여 중지"
            isShadowing -> "쉐도잉 반복 중 · 탭하여 중지"
            isHandsFree -> "핸즈프리 진행 중 · 탭하여 중지"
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
                val voiceInfo = voiceSlotDisplayLabel(effectivePartnerVoiceSlot())
                tvPartnerMeta.text = when {
                    isAiTurn && isPartnerWaiting -> "상대방 곧 말함 · $voiceInfo"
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
        val nextItemSameCat = list.getOrNull(currentIndex + 1)?.takeIf {
            it.env == item.env && it.category == item.category && !isAiPartnerTurn(it)
        }
        val mainCardItem = if (tikiVisual && isAiTurn && nextItemSameCat != null) nextItemSameCat else item
        val mainCardIsAi = isAiPartnerTurn(mainCardItem)
        val mainKey = itemKey(mainCardItem)
        val mainCardIsWeak = mainKey in weakSet
        val mainCardIsDone = mainKey in completedSet
        val mainBest = bestScores[mainKey] ?: 0
        mainCard.background = when {
            mainCardIsDone && !dialogueFinishedFlag -> borderedBg(t.cardBg, t.success, 18, 2)
            t.isDark -> borderedBg(t.cardBg, t.divider, 18)
            else -> roundedBgInt(t.cardBg, 18)
        }

        // Update Previous / Next dock button visual disabled alpha
        var canGoPrev = false
        var canGoNext = false
        if (!isTikiTakaActiveContext()) {
            canGoPrev = currentIndex > 0
            canGoNext = currentIndex < list.lastIndex
        } else if (dialogueFinishedFlag) {
            canGoPrev = list.any { !isAiPartnerTurn(it) }
            canGoNext = false
        } else {
            val curSpeakIdx = if (isAiTurn && nextItemSameCat != null) currentIndex + 1 else currentIndex
            for (pIdx in (curSpeakIdx - 1) downTo 0) {
                if (!isAiPartnerTurn(list[pIdx])) { canGoPrev = true; break }
            }
            val step = if (isAiTurn && nextItemSameCat != null) 2 else 1
            canGoNext = (currentIndex + step < list.size) || (pendingPassAction == PASS_ACTION_FINISH_DIALOGUE)
        }
        btnDockPrevWrap.alpha = if (canGoPrev) 1f else 0.35f
        btnDockNextWrap.alpha = if (canGoNext) 1f else 0.35f

        // Result / Previous Result 1-tap toggle button (strictly scoped to current category/list)
        val curSavedRes = lastResults[mainKey]
        val prevInScope = lastGradedRecord?.takeIf { rec ->
            (rec.env == mainCardItem.env && rec.category == mainCardItem.category) ||
                list.any { itemKey(it) == rec.key }
        }
        val prevSavedRes = prevInScope?.takeIf { it.key != mainKey }
        val finRec = if (dialogueFinishedFlag) (curSavedRes ?: prevInScope?.result) else null
        when {
            !scoreCheckEnabled -> {
                btnCardResult.visibility = View.GONE
                btnCardResult.setOnClickListener(null)
            }
            finRec != null -> {
                val finItem = if (curSavedRes != null) mainCardItem else prevInScope?.let { ref -> list.firstOrNull { itemKey(it) == ref.key } }
                btnCardResult.visibility = View.VISIBLE
                btnCardResult.text = "마지막 결과 ${finRec.score}%"
                btnCardResult.background = roundedBgInt(if (finRec.score >= tikiTakaPassThreshold) t.doneBg else t.accentSoft, 9)
                btnCardResult.setTextColor(if (finRec.score >= tikiTakaPassThreshold) t.success else t.accentText)
                btnCardResult.setOnClickListener {
                    if (resultCardVisible && !isSttTransientBanner) {
                        activeResultItem = null
                        resultCardVisible = false; resultSheetCard.visibility = View.GONE
                    } else {
                        renderSavedResultToSheet(finRec, "마지막 문장 결과", finItem)
                    }
                }
            }
            curSavedRes != null && !dialogueFinishedFlag -> {
                btnCardResult.visibility = View.VISIBLE
                btnCardResult.text = "결과 ${curSavedRes.score}%"
                btnCardResult.background = roundedBgInt(if (curSavedRes.score >= tikiTakaPassThreshold) t.doneBg else t.surfaceMuted, 9)
                btnCardResult.setTextColor(if (curSavedRes.score >= tikiTakaPassThreshold) t.success else t.textSecondary)
                btnCardResult.setOnClickListener {
                    if (pauseTikiTakaAutoAdvance()) {
                        Toast.makeText(this, "자동 넘김을 멈췄습니다. 확인 후 [다음]을 눌러 주세요.", Toast.LENGTH_SHORT).show()
                        return@setOnClickListener
                    }
                    if (resultCardVisible && !isSttTransientBanner) {
                        activeResultItem = null
                        resultCardVisible = false; resultSheetCard.visibility = View.GONE
                    } else {
                        renderSavedResultToSheet(curSavedRes, "내 채점 결과", mainCardItem)
                    }
                }
            }
            prevSavedRes != null -> {
                val prevItem = list.firstOrNull { itemKey(it) == prevSavedRes.key }
                btnCardResult.visibility = View.VISIBLE
                btnCardResult.text = "이전 결과 ${prevSavedRes.result.score}%"
                btnCardResult.background = roundedBgInt(t.accentSoft, 9)
                btnCardResult.setTextColor(t.accentText)
                btnCardResult.setOnClickListener {
                    if (pauseTikiTakaAutoAdvance()) {
                        Toast.makeText(this, "자동 넘김을 멈췄습니다.", Toast.LENGTH_SHORT).show()
                        return@setOnClickListener
                    }
                    if (resultCardVisible && !isSttTransientBanner) {
                        activeResultItem = null
                        resultCardVisible = false; resultSheetCard.visibility = View.GONE
                    } else {
                        renderSavedResultToSheet(prevSavedRes.result, "이전 문장 결과", prevItem)
                    }
                }
            }
            else -> {
                btnCardResult.visibility = View.GONE
                btnCardResult.setOnClickListener(null)
            }
        }

        when {
            isListenAll || isShadowing || isHandsFree -> {
                val vLabel = voiceSlotDisplayLabel(if (isAiTurn) effectivePartnerVoiceSlot() else effectiveExampleVoiceSlot())
                val roleLabel = if (isAiTurn) "상대방 대사" else "내 대사"
                tvCardBadge.text = if (isListenAll) "$roleLabel · $vLabel" else roleLabel
                tvCardBadge.setTextColor(t.accentText); tvCardBadge.background = roundedBgInt(t.accentSoft, 8)
            }
            tikiVisual -> {
                when {
                    dialogueFinishedFlag -> {
                        tvCardBadge.text = "대화 완료"
                        tvCardBadge.setTextColor(t.success); tvCardBadge.background = roundedBgInt(t.successSoft, 8)
                    }
                    isAiTurn && nextItemSameCat != null -> {
                        tvCardBadge.text = if (isPartnerWaiting || isPartnerSpeaking) "곧 내 차례" else "내 차례 준비"
                        tvCardBadge.setTextColor(t.textSecondary); tvCardBadge.background = roundedBgInt(t.surfaceMuted, 8)
                    }
                    isAiTurn && nextItemSameCat == null -> {
                        tvCardBadge.text = "상대방 마무리"
                        tvCardBadge.setTextColor(t.textSecondary); tvCardBadge.background = roundedBgInt(t.surfaceMuted, 8)
                    }
                    else -> {
                        tvCardBadge.text = when {
                            mainCardIsWeak -> "내 차례 · 약점"
                            mainCardIsDone -> "내 차례 · ✓ 완료${if (mainBest > 0) " (${mainBest}%)" else ""}"
                            else -> "내 차례"
                        }
                        tvCardBadge.setTextColor(when { mainCardIsWeak -> t.danger; mainCardIsDone -> t.success; else -> t.accentText })
                        tvCardBadge.background = roundedBgInt(when { mainCardIsWeak -> t.dangerSoft; mainCardIsDone -> t.successSoft; else -> t.accentSoft }, 8)
                    }
                }
            }
            else -> {
                val isCustomItem = selectedIsCustom || customItems.any { it === mainCardItem }
                val showSpeakerRole = !isCustomItem || customSetHasDialogue(mainCardItem.env, mainCardItem.category)
                val baseTag = if (!showSpeakerRole) "내 자료" else if (mainCardItem.speaker.equals("Partner", true)) "상대방 문장" else "내 문장"
                tvCardBadge.text = when {
                    mainCardIsWeak -> "$baseTag · 약점"
                    mainCardIsDone -> "$baseTag · ✓ 완료${if (mainBest > 0) " (${mainBest}%)" else ""}"
                    else -> baseTag
                }
                tvCardBadge.setTextColor(when { mainCardIsWeak -> t.danger; mainCardIsDone -> t.success; else -> t.accentText })
                tvCardBadge.background = roundedBgInt(when { mainCardIsWeak -> t.dangerSoft; mainCardIsDone -> t.successSoft; else -> t.accentSoft }, 8)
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
            tvCardKr.text = if (isPartnerWaiting || isPartnerSpeaking) "상대방의 마무리 대사를 듣고 있습니다." else "상단 스피커를 누르면 마무리 대사가 재생됩니다."
            tvCardEn.setOnClickListener(null)
            tvCardEn.setTextColor(t.textSecondary)
            tvCardEn.text = buildClickableSentence(mainCardItem.en, t.textSecondary, usePartnerVoice = true)
            tvCardEn.movementMethod = LinkMovementMethod.getInstance()
            tvCardTip.text = mainCardItem.tip
            return
        }

        tvCardKr.text = mainCardItem.kr
        val shouldMask = hideEnglish && !revealTemp && (!tikiVisual || !isAiTurn || nextItemSameCat != null)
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
        if (!scoreCheckEnabled) {
            val list = getActiveList()
            dockPttRow.visibility = View.VISIBLE
            dockManualActiveRow.visibility = View.GONE
            btnDockMicWrap.background = ovalBg(t.accent)
            btnDockMicWrap.alpha = if (list.isEmpty()) 0.35f else 1f
            ivDockMic.setImageResource(R.drawable.ic_review)
            ivDockMic.setColorFilter(t.onAccent)
            tvDockCaption.setTextColor(t.textTertiary)
            val isLastTikiTurn = if (isTikiTakaVisualActive() && list.isNotEmpty()) {
                val safeIdx = currentIndex.coerceIn(0, list.lastIndex)
                val cur = list[safeIdx]
                val nxt = list.getOrNull(safeIdx + 1)
                val showingPair = isAiPartnerTurn(cur) && nxt != null && nxt.env == cur.env && nxt.category == cur.category && !isAiPartnerTurn(nxt)
                val nextItem = list.getOrNull(safeIdx + if (showingPair) 2 else 1)
                nextItem == null || nextItem.env != cur.env || nextItem.category != cur.category
            } else false
            tvDockCaption.text = when {
                list.isEmpty() -> "연습할 문장이 없습니다"
                dialogueFinishedFlag -> "대화 완료 · 탭하여 처음부터 다시"
                isTikiTakaVisualActive() -> if (isLastTikiTurn) "점수 체크 꺼짐 · 말한 뒤 탭하여 대화 완료" else "점수 체크 꺼짐 · 말한 뒤 탭하여 다음 대사"
                currentIndex >= list.lastIndex -> "점수 체크 꺼짐 · 마지막 문장입니다"
                else -> "점수 체크 꺼짐 · 말한 뒤 탭하여 다음 문장"
            }
            return
        }
        btnDockMicWrap.alpha = 1f
        tvDockCaption.setTextColor(if (isPttHolding || isSttListening) t.success else t.textTertiary)
        if (sttInputMode == STT_MODE_PTT) {
            dockPttRow.visibility = View.VISIBLE
            dockManualActiveRow.visibility = View.GONE
            if (isNeuralSttAnalyzing) {
                btnDockMicWrap.background = ovalBg(t.accent)
                ivDockMic.setImageResource(R.drawable.ic_mic)
                ivDockMic.setColorFilter(t.onAccent)
                tvDockCaption.setTextColor(t.accentText)
                tvDockCaption.text = "Whisper AI 분석 중..."
            } else if (isPttHolding || isSttListening) {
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
                if (isNeuralSttAnalyzing) {
                    btnManualFinish.isEnabled = false
                    btnManualFinish.alpha = 0.65f
                    btnManualFinish.text = "Whisper AI 분석 중..."
                    tvDockCaption.setTextColor(t.accentText)
                    tvDockCaption.text = "Whisper AI 분석 중..."
                } else {
                    btnManualFinish.isEnabled = true
                    btnManualFinish.alpha = 1f
                    btnManualFinish.text = if (sttInputMode == STT_MODE_MANUAL) "말하기 완료 · 채점" else "지금 채점하기"
                    tvDockCaption.text = if (sttInputMode == STT_MODE_MANUAL) "잠시 생각해도 끊기지 않습니다" else "말이 끝나면 자동 채점됩니다"
                }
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
        val canUseTikiTaka = supportsTikiTakaFor(selectedIsCustom, selectedEnv, selectedCategory, bookmarkOnly, weakOnly, searchQuery)
        val options = mutableListOf<String>()
        if (canUseTikiTaka) {
            options.add(if (isTikiTakaActiveContext()) "선택 집중 모드로 전환 (문장 목록)" else "티키타카 대화 모드로 전환")
            if (isTikiTakaActiveContext()) {
                options.add(if (isRoleSwapped) "역할 교대 해제 (기본 나 역할)" else "역할 교대 (상대방 역할 말하기)")
            }
        } else {
            options.add("전체 문장 목록 보기")
        }
        val sttModeLabel = when (sttInputMode) {
            STT_MODE_MANUAL -> "여유 모드"
            STT_MODE_AUTO -> "자동 종료"
            else -> "꾹 눌러 말하기"
        }
        options.add(if (scoreCheckEnabled) "점수 체크 끄기 (자유 말하기)" else "점수 체크 켜기 (발음 채점)")
        if (scoreCheckEnabled) {
            options.add("말하기 방식 변경 ($sttModeLabel)")
        }
        options.add("음성 변경 (상대방 · 내 음성)")
        options.add(if (isListenAll) "전체 듣기 중지" else "대화 전체 듣기 (상대방 + 내 말)")
        options.add(if (isShadowing) "쉐도잉 자동 반복 중지" else "쉐도잉 자동 반복 시작")
        options.add(if (isHandsFree) "핸즈프리 따라말하기 중지" else "핸즈프리 따라말하기 시작")
        if (currentIndex > 0) options.add("처음부터 다시 시작 (1번 문장)")
        options.add("녹음 및 억양(Pitch) 분석")
        val editableCustomTarget = getActivePracticeTargetItem()?.takeIf { target -> customItems.any { it === target } }
        if (editableCustomTarget != null) {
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
                        stopAllAudio(false); isTikiTakaMode = true; dialogueFinishedFlag = false; saveCurrentResumePosition(false)
                        resetFeedbackPanels(); renderPractice(); startCurrentTikiTakaTurnIfPartner()
                    }
                    "처음부터 다시 시작 (1번 문장)" -> restartCurrentCategoryDialogue()
                    "역할 교대 (상대방 역할 말하기)", "역할 교대 해제 (기본 나 역할)" -> toggleRoleSwap()
                    "전체 문장 목록 보기" -> showScreen(AppScreen.FOCUS_LIST)
                    "점수 체크 끄기 (자유 말하기)", "점수 체크 켜기 (발음 채점)" -> {
                        scoreCheckEnabled = !scoreCheckEnabled
                        if (!scoreCheckEnabled) {
                            pauseTikiTakaAutoAdvance()
                            autoMicRunnable?.let { handler.removeCallbacks(it) }; autoMicRunnable = null
                            cancelStt()
                            resultCardVisible = false
                        }
                        savePrefs()
                        renderPractice()
                        Toast.makeText(
                            this,
                            if (scoreCheckEnabled) "점수 체크가 켜졌습니다." else "점수 체크가 꺼졌습니다. 자유롭게 말한 뒤 다음으로 넘어가세요.",
                            Toast.LENGTH_SHORT
                        ).show()
                    }
                    "말하기 방식 변경 ($sttModeLabel)" -> showQuickSttModeDialog()
                    "음성 변경 (상대방 · 내 음성)" -> showQuickVoiceDialog()
                    "대화 전체 듣기 (상대방 + 내 말)" -> startListenAll(fromStart = false)
                    "전체 듣기 중지" -> stopAutoLoops()
                    "쉐도잉 자동 반복 시작" -> startShadowing()
                    "쉐도잉 자동 반복 중지" -> stopAutoLoops()
                    "핸즈프리 따라말하기 시작" -> startHandsFree()
                    "핸즈프리 따라말하기 중지" -> stopAutoLoops()
                    "녹음 및 억양(Pitch) 분석" -> showPitchAnalysisDialog()
                    "현재 문장 수정 / 삭제" -> editableCustomTarget?.let { showEditCustomSentenceDialog(it) }
                }
            }
            .show()
    }

    private fun showQuickSttModeDialog() {
        val labels = arrayOf(
            "꾹 눌러서 말하기 (무전기)",
            "여유 모드 (시작/완료 버튼 · 추천)",
            "자동 종료 모드 (말 멈춤 시 채점)"
        )
        dialogBuilder()
            .setTitle("말하기 인식 방식")
            .setSingleChoiceItems(labels, sttInputMode) { dlg, which ->
                sttInputMode = which.coerceIn(STT_MODE_PTT, STT_MODE_AUTO)
                savePrefs()
                if (currentScreen == AppScreen.PRACTICE) updatePracticeDockMicUi()
                Toast.makeText(this, "변경됨: ${labels[sttInputMode]}", Toast.LENGTH_SHORT).show()
                dlg.dismiss()
            }
            .setNegativeButton("닫기", null)
            .show()
    }

    private fun showCustomSkipWordsDialog(onUpdated: (Int) -> Unit) {
        if (activeSkipWordsDialog?.isShowing == true) return
        val t = uiTheme
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(18), dp(12), dp(18), dp(6))
        }
        box.addView(TextView(this).apply {
            text = "대문자 약자(TARA, HARA, ECU, PDF 등), 슬래시/숫자 코드(S/W, ISO/SAE, 21434)는 기본으로 자동 제외됩니다.\n추가로 빼고 싶은 단어나 고유명사를 쉼표(,)로 구분해 입력하세요."
            setTextColor(t.textSecondary); textSize = 12f; setLineSpacing(0f, 1.3f)
        })
        box.addView(spaceV(10))
        val et = EditText(this).apply {
            hint = "예: Renesas, Zephyr, CANoe"
            setText(customSkipWordsRaw)
            setTextColor(t.textPrimary); setHintTextColor(t.textTertiary); textSize = 13.5f
            setPadding(dp(12), dp(10), dp(12), dp(10))
            background = borderedBg(t.cardBg, t.divider, 10)
            inputType = InputType.TYPE_CLASS_TEXT
            setHorizontallyScrolling(false)
            maxLines = 4
        }
        box.addView(et)

        activeSkipWordsDialog = dialogBuilder()
            .setTitle("채점 제외 단어 직접 추가")
            .setView(box)
            .setPositiveButton("저장") { _, _ ->
                val cleaned = et.text.toString()
                    .split(',', ';', '\n')
                    .map { sanitizeTextField(it, 40) }
                    .filter { it.isNotBlank() }
                    .distinctBy { it.lowercase(Locale.US) }
                    .take(150)
                    .joinToString(", ")
                customSkipWordsRaw = cleaned
                savePrefs()
                val cnt = parseCustomSkipWordSet().size
                onUpdated(cnt)
                Toast.makeText(this, if (cnt > 0) "제외 단어 ${cnt}개 저장됨" else "추가 제외 단어 초기화됨", Toast.LENGTH_SHORT).show()
            }
            .setNeutralButton("비우기") { _, _ ->
                customSkipWordsRaw = ""
                savePrefs()
                onUpdated(0)
                Toast.makeText(this, "추가 제외 단어를 비웠습니다.", Toast.LENGTH_SHORT).show()
            }
            .setNegativeButton("취소", null)
            .setOnDismissListener { hideKeyboard(); activeSkipWordsDialog = null }
            .show()
    }

    private fun showQuickVoiceDialog() {
        if (activeQuickVoiceDialog?.isShowing == true) return
        if (ttsReady && offlineEnglishVoices.isEmpty()) resolveGenderVoices()
        val t = uiTheme
        val scroll = ScrollView(this)
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(10), dp(20), dp(12))
        }
        scroll.addView(root)

        val refreshQuick = buildVoiceSelectionSection(root, t, showSectionHeaders = true)
        activeSettingsVoiceRefresh = refreshQuick

        activeQuickVoiceDialog = dialogBuilder()
            .setTitle("음성 변경 (상대방 · 내 음성)")
            .setView(scroll)
            .setPositiveButton("닫기", null)
            .setOnDismissListener {
                if (activeSettingsVoiceRefresh === refreshQuick) activeSettingsVoiceRefresh = null
                activeQuickVoiceDialog = null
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
                stopPlayback()
                tts?.stop()
                pitchJobCounter.incrementAndGet()
                activePitchGraphView = null
                activePitchSummaryView = null
                activePitchRecBtn = null
                activePitchDialog = null
            }
            .show()
    }

    // ==================== TIKI-TAKA & ROLE SWAP ====================
    private fun toggleRoleSwap() {
        if (!isTikiTakaActiveContext()) return
        stopAllAudio(false); dialogueFinishedFlag = false; resultCardVisible = false
        isRoleSwapped = !isRoleSwapped
        val list = getActiveList()
        if (list.isNotEmpty()) {
            if (currentIndex !in list.indices) currentIndex = 0
            val cur = list[currentIndex]
            currentIndex = list.indexOfFirst { it.env == cur.env && it.category == cur.category }.coerceAtLeast(0)
        }
        saveCurrentResumePosition(false); resetFeedbackPanels(); renderPractice()
        Toast.makeText(this, if (isRoleSwapped) "역할 교대: 상대방 역할을 직접 말합니다." else "기본 역할(나)로 돌아왔습니다.", Toast.LENGTH_SHORT).show()
        startCurrentTikiTakaTurnIfPartner()
    }

    private fun startCurrentTikiTakaTurnIfPartner() {
        partnerSpeakDelayRunnable?.let { handler.removeCallbacks(it) }; partnerSpeakDelayRunnable = null
        isPartnerWaiting = false
        if (!isTikiTakaActiveContext()) return
        val item = getActiveList().getOrNull(currentIndex) ?: return
        if (!isAiPartnerTurn(item)) return
        if (ttsInitializing) {
            pendingPartnerSpeak = true; renderPractice(); return
        }
        if (!ensureEnglishTtsReadyOrPrompt()) {
            isPartnerSpeaking = false; renderPractice(); return
        }
        if (partnerSpeakDelayMs > 0L) {
            isPartnerWaiting = true
            isPartnerSpeaking = false
            renderPractice()
            val expectedIndex = currentIndex
            val task = Runnable {
                partnerSpeakDelayRunnable = null
                isPartnerWaiting = false
                if (isDestroyed || isFinishing || currentScreen != AppScreen.PRACTICE || !isTikiTakaActiveContext()) return@Runnable
                if (currentIndex != expectedIndex || isSttListening || isRecording || isShadowing || isHandsFree) return@Runnable
                val curItem = getActiveList().getOrNull(currentIndex) ?: return@Runnable
                if (!isAiPartnerTurn(curItem)) return@Runnable
                isPartnerSpeaking = true
                renderPractice()
                speakCurrent("TIKITAKA_PARTNER")
            }
            partnerSpeakDelayRunnable = task
            handler.postDelayed(task, partnerSpeakDelayMs)
        } else {
            isPartnerSpeaking = true
            renderPractice()
            speakCurrent("TIKITAKA_PARTNER")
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
        if (!ensureEnglishTtsReadyOrPrompt()) return
        stopAllAudio(false)
        val cur = list.getOrNull(currentIndex)
        val slot = effectivePartnerVoiceSlot()
        if (isTikiTakaActiveContext() && !dialogueFinishedFlag && cur != null && isAiPartnerTurn(cur)) {
            isPartnerSpeaking = true; renderPractice()
            if (!speakTextUnified(partnerItem.en, slot, speechRate, "TIKITAKA_PARTNER")) {
                isPartnerSpeaking = false; renderPractice()
            }
        } else {
            speakTextUnified(partnerItem.en, slot, speechRate, "PARTNER_REPLAY")
        }
    }

    private fun navigateTurn(delta: Int) {
        val list = getActiveList()
        if (list.isEmpty()) return
        val wasFinished = dialogueFinishedFlag

        if (!isTikiTakaActiveContext()) {
            val target = currentIndex + delta
            if (target < 0) { Toast.makeText(this, "첫 번째 문장입니다.", Toast.LENGTH_SHORT).show(); return }
            if (target >= list.size) { Toast.makeText(this, "마지막 문장입니다.", Toast.LENGTH_SHORT).show(); return }
            stopAllAudio(false); dialogueFinishedFlag = false
            currentIndex = target
            saveCurrentResumePosition(false)
            resetFeedbackPanels(); renderPractice()
            if (scoreCheckEnabled) { val curTarget = list[currentIndex]; lastResults[itemKey(curTarget)]?.let { renderSavedResultToSheet(it, "이전 채점 결과", curTarget) } }
            return
        }

        if (currentIndex !in list.indices) currentIndex = 0
        val n = list.size
        if (delta < 0) {
            if (wasFinished) {
                stopAllAudio(false); dialogueFinishedFlag = false
                var lastMe = n - 1
                while (lastMe > 0 && isAiPartnerTurn(list[lastMe])) lastMe--
                currentIndex = lastMe
                saveCurrentResumePosition(false)
                resetFeedbackPanels(); renderPractice()
                if (scoreCheckEnabled) { val curTarget = list[currentIndex]; lastResults[itemKey(curTarget)]?.let { renderSavedResultToSheet(it, "이전 채점 결과", curTarget) } }
                return
            }
            val curItem = list[currentIndex]
            val curNext = list.getOrNull(currentIndex + 1)
            val curSpeakIdx = if (isAiPartnerTurn(curItem) && curNext != null && curNext.env == curItem.env && curNext.category == curItem.category && !isAiPartnerTurn(curNext)) {
                currentIndex + 1
            } else currentIndex
            var prevMe = curSpeakIdx - 1
            while (prevMe >= 0 && isAiPartnerTurn(list[prevMe])) prevMe--
            if (prevMe < 0) {
                Toast.makeText(this, "첫 번째 문장입니다.", Toast.LENGTH_SHORT).show()
                return
            }
            stopAllAudio(false); dialogueFinishedFlag = false
            currentIndex = prevMe
            saveCurrentResumePosition(false)
            resetFeedbackPanels(); renderPractice()
            if (scoreCheckEnabled) { val curTarget = list[currentIndex]; lastResults[itemKey(curTarget)]?.let { renderSavedResultToSheet(it, "이전 채점 결과", curTarget) } }
            return
        }

        if (pendingPassAction == PASS_ACTION_FINISH_DIALOGUE) {
            executePendingPassAction()
            return
        }
        val cur = list[currentIndex]
        val nxt = list.getOrNull(currentIndex + 1)
        val showingPair = !wasFinished && isAiPartnerTurn(cur) && nxt != null && nxt.env == cur.env && nxt.category == cur.category && !isAiPartnerTurn(nxt)
        val nextIdx = currentIndex + if (showingPair) 2 else 1
        if (nextIdx >= n) {
            Toast.makeText(this, "마지막 문장입니다.", Toast.LENGTH_SHORT).show()
            return
        }
        stopAllAudio(false); dialogueFinishedFlag = false
        currentIndex = nextIdx
        saveCurrentResumePosition(false)
        resetFeedbackPanels(); renderPractice(); startCurrentTikiTakaTurnIfPartner()
    }

    private fun advanceWithoutScoreCheck() {
        val list = getActiveList()
        if (list.isEmpty()) return
        if (isTikiTakaActiveContext() && dialogueFinishedFlag) {
            restartCurrentCategoryDialogue()
            return
        }
        if (isTikiTakaActiveContext()) {
            if (currentIndex !in list.indices) currentIndex = 0
            val cur = list[currentIndex]
            val nxt = list.getOrNull(currentIndex + 1)
            val showingPair = isAiPartnerTurn(cur) && nxt != null && nxt.env == cur.env && nxt.category == cur.category && !isAiPartnerTurn(nxt)
            val nextIdx = currentIndex + if (showingPair) 2 else 1
            val nextItem = list.getOrNull(nextIdx)
            if (nextItem == null || nextItem.env != cur.env || nextItem.category != cur.category) {
                stopAllAudio(false)
                dialogueFinishedFlag = true
                saveCurrentResumePosition(true)
                renderPractice()
                Toast.makeText(this, "이 상황의 대화를 완료했습니다.", Toast.LENGTH_SHORT).show()
                return
            }
        }
        navigateTurn(1)
    }

    private fun restartCurrentCategoryDialogue() {
        val list = getActiveList()
        if (list.isEmpty()) return
        if (currentIndex !in list.indices) currentIndex = 0
        val cur = list[currentIndex]
        val firstOfCat = list.indexOfFirst { it.env == cur.env && it.category == cur.category }.coerceAtLeast(0)
        stopAllAudio(false); dialogueFinishedFlag = false; resultCardVisible = false
        currentIndex = firstOfCat; saveCurrentResumePosition(false); resetFeedbackPanels(); renderPractice()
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

        // 1. 화면 디자인 테마 3종 선택 (웜 오프화이트 기본 / 클린 라이트 / 퓨어 다크)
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

        // 1.5. 오프라인 AI 말하기 인식 상태 (Whisper 기본 고정)
        root.addView(sectionTitle("AI 오프라인 말하기 인식"))
        val engineStatusCard = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(12), dp(10), dp(12), dp(10))
            background = borderedBg(t.surfaceMuted, t.divider, 12)
        }
        val tvEngineStatus = TextView(this).apply {
            text = neuralEngine.statusSummaryText()
            setTextColor(t.accentText); textSize = 12.5f; setTypeface(null, Typeface.BOLD)
        }
        engineStatusCard.addView(tvEngineStatus)
        engineStatusCard.addView(TextView(this).apply {
            text = "로컬 Whisper base.en 오프라인 모델로 침묵 끊김·효과음 없이 인식합니다."
            setTextColor(t.textSecondary); textSize = 11.5f; setPadding(0, dp(3), 0, 0)
        })
        activeSettingsEngineStatusView = tvEngineStatus
        root.addView(engineStatusCard)

        // 2. 점수 체크 (말하기 채점) ON/OFF
        root.addView(sectionTitle("점수 체크 (말하기 채점)"))
        val scoreSwitchRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(12), dp(10), dp(10), dp(10))
            background = borderedBg(t.surfaceMuted, t.divider, 12)
        }
        val scoreSwitchTextCol = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }
        scoreSwitchTextCol.addView(TextView(this).apply {
            text = "말하기 점수 체크 사용"
            setTextColor(t.textPrimary); textSize = 13.5f; setTypeface(null, Typeface.BOLD)
        })
        scoreSwitchTextCol.addView(TextView(this).apply {
            text = "끄면 음성 채점·점수 기록 없이 자유롭게 듣고 말하며 다음으로 넘어갑니다."
            setTextColor(t.textSecondary); textSize = 11.5f; setPadding(0, dp(3), dp(8), 0)
        })
        val swScoreCheck = Switch(this).apply {
            isChecked = scoreCheckEnabled
            val states = arrayOf(intArrayOf(android.R.attr.state_checked), intArrayOf())
            thumbTintList = ColorStateList(states, intArrayOf(t.accent, t.cardBg))
            trackTintList = ColorStateList(states, intArrayOf(t.accentSoft, t.divider))
        }
        scoreSwitchRow.addView(scoreSwitchTextCol)
        scoreSwitchRow.addView(swScoreCheck)
        scoreSwitchRow.setOnClickListener { swScoreCheck.toggle() }
        root.addView(scoreSwitchRow)

        // 3. 말하기 인식 방식
        root.addView(sectionTitle("말하기 인식 방식"))
        val rgStt = RadioGroup(this).apply { orientation = RadioGroup.VERTICAL }
        val rbPtt = RadioButton(this).apply {
            id = View.generateViewId(); text = "꾹 눌러서 말하기\n누르는 동안 계속 듣고 손을 떼면 채점"
            setTextColor(t.textPrimary); textSize = 13f; setPadding(dp(6), dp(4), 0, dp(4))
        }
        val rbManual = RadioButton(this).apply {
            id = View.generateViewId(); text = "여유 모드 (시작/완료 버튼 · 추천)\n생각해도 끊기지 않고 완료를 눌러 채점"
            setTextColor(t.textPrimary); textSize = 13f; setPadding(dp(6), dp(4), 0, dp(4))
        }
        val rbAuto = RadioButton(this).apply {
            id = View.generateViewId(); text = "자동 종료 모드 (말 멈춤 시 자동 채점)"
            setTextColor(t.textPrimary); textSize = 13f; setPadding(dp(6), dp(4), 0, dp(4))
        }
        rgStt.addView(rbPtt); rgStt.addView(rbManual); rgStt.addView(rbAuto)
        rgStt.check(when (sttInputMode) { STT_MODE_PTT -> rbPtt.id; STT_MODE_AUTO -> rbAuto.id; else -> rbManual.id })
        rgStt.setOnCheckedChangeListener { _, checkedId ->
            sttInputMode = when (checkedId) { rbPtt.id -> STT_MODE_PTT; rbAuto.id -> STT_MODE_AUTO; else -> STT_MODE_MANUAL }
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

        // 4. 상대방 음성 & 내 음성 선택 (추가된 음성 3·4 포함!)
        if (ttsReady && offlineEnglishVoices.isEmpty()) resolveGenderVoices()
        activeSettingsVoiceRefresh = buildVoiceSelectionSection(root, t, showSectionHeaders = true)

        // 4.5. 티키타카 상대방 말하기 전 호흡 간격
        root.addView(sectionTitle("티키타카 상대방 말하기 전 간격"))
        val rgDelay = RadioGroup(this).apply { orientation = RadioGroup.HORIZONTAL }
        val rbD0 = RadioButton(this).apply { id = View.generateViewId(); text = "바로"; setTextColor(t.textPrimary); textSize = 12.5f; setPadding(dp(2), 0, dp(8), 0) }
        val rbD1 = RadioButton(this).apply { id = View.generateViewId(); text = "한 호흡(1초)"; setTextColor(t.textPrimary); textSize = 12.5f; setPadding(dp(2), 0, dp(8), 0) }
        val rbD2 = RadioButton(this).apply { id = View.generateViewId(); text = "여유(1.5초)"; setTextColor(t.textPrimary); textSize = 12.5f }
        rgDelay.addView(rbD0); rgDelay.addView(rbD1); rgDelay.addView(rbD2)
        rgDelay.check(when (partnerSpeakDelayMs) { 0L -> rbD0.id; 1500L -> rbD2.id; else -> rbD1.id })
        rgDelay.setOnCheckedChangeListener { _, checkedId ->
            partnerSpeakDelayMs = when (checkedId) { rbD0.id -> 0L; rbD2.id -> 1500L; else -> 1000L }
            savePrefs()
        }
        root.addView(rgDelay)

        // 5. 통과 · 완료 기준 (티키타카 통과 및 문장 완료·약점 분류에 동일 적용)
        root.addView(sectionTitle("통과 · 완료 기준"))
        val rgPass = RadioGroup(this).apply { orientation = RadioGroup.HORIZONTAL }
        val rbP60 = RadioButton(this).apply { id = View.generateViewId(); text = "60%"; setTextColor(t.textPrimary); textSize = 13f; setPadding(dp(2), 0, dp(12), 0) }
        val rbP70 = RadioButton(this).apply { id = View.generateViewId(); text = "70% (추천)"; setTextColor(t.textPrimary); textSize = 13f; setPadding(dp(2), 0, dp(12), 0) }
        val rbP80 = RadioButton(this).apply { id = View.generateViewId(); text = "80%"; setTextColor(t.textPrimary); textSize = 13f }
        rgPass.addView(rbP60); rgPass.addView(rbP70); rgPass.addView(rbP80)
        rgPass.check(when (tikiTakaPassThreshold) { 60 -> rbP60.id; 80 -> rbP80.id; else -> rbP70.id })
        root.addView(rgPass)

        val cbAutoAdvance = CheckBox(this).apply {
            text = "통과 시 자동으로 다음 대사 넘어가기 (끄면 결과 창 탭 시 이동)"
            isChecked = tikiTakaAutoAdvance; setTextColor(t.textSecondary); textSize = 12f
            setOnCheckedChangeListener { _, checked -> tikiTakaAutoAdvance = checked; savePrefs() }
        }
        root.addView(cbAutoAdvance)

        val cbAutoMic = CheckBox(this).apply {
            text = "상대방 말 끝난 뒤 자동 마이크 켜기 (여유/자동 모드)"
            isChecked = autoMicAfterPartner; setTextColor(t.textSecondary); textSize = 12f
            setOnCheckedChangeListener { _, checked -> autoMicAfterPartner = checked; savePrefs() }
        }
        root.addView(cbAutoMic)

        val cbSkipAcronyms = CheckBox(this).apply {
            text = "약자·코드 단어 채점 제외 (TARA, ECU, S/W 등 자동 패스)"
            isChecked = skipAcronymsInGrading; setTextColor(t.textPrimary); textSize = 12.2f
        }
        root.addView(cbSkipAcronyms)

        val btnSkipWords = Button(this).apply {
            val cnt = parseCustomSkipWordSet().size
            text = if (cnt > 0) "채점 제외 단어 추가 관리 (직접 등록 ${cnt}개)" else "채점 제외 단어 직접 추가 (선택)"
            setTextColor(t.accentText); textSize = 12.2f; isAllCaps = false; minHeight = 0; minimumHeight = 0
            background = borderedBg(t.surfaceMuted, t.divider, 10)
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(38)).apply {
                topMargin = dp(4)
            }
            setOnClickListener {
                showCustomSkipWordsDialog { newCnt ->
                    text = if (newCnt > 0) "채점 제외 단어 추가 관리 (직접 등록 ${newCnt}개)" else "채점 제외 단어 직접 추가 (선택)"
                }
            }
        }
        root.addView(btnSkipWords)

        cbSkipAcronyms.setOnCheckedChangeListener { _, checked ->
            skipAcronymsInGrading = checked
            btnSkipWords.isEnabled = scoreCheckEnabled && checked
            btnSkipWords.alpha = if (scoreCheckEnabled && checked) 1f else 0.45f
            savePrefs()
        }

        fun applyScoreCheckUiState(enabled: Boolean) {
            val alpha = if (enabled) 1f else 0.45f
            listOf(rbPtt, rbManual, rbAuto, rbP60, rbP70, rbP80, cbAutoAdvance, cbAutoMic, cbSkipAcronyms).forEach { v ->
                v.isEnabled = enabled
                v.alpha = alpha
            }
            btnSkipWords.isEnabled = enabled && skipAcronymsInGrading
            btnSkipWords.alpha = if (enabled && skipAcronymsInGrading) 1f else 0.45f
        }
        applyScoreCheckUiState(scoreCheckEnabled)
        swScoreCheck.setOnCheckedChangeListener { _, isChecked ->
            scoreCheckEnabled = isChecked
            if (!scoreCheckEnabled) {
                cancelStt()
                resultCardVisible = false
            }
            applyScoreCheckUiState(scoreCheckEnabled)
            savePrefs()
            if (currentScreen == AppScreen.PRACTICE) renderPractice()
        }

        // 6. 학습 진행도 & 초기화
        root.addView(sectionTitle("학습 진행도"))
        val tvProgressSummary = TextView(this).apply {
            text = "${tikiTakaPassThreshold}% 이상 통과 완료 ${completedSet.size}문장 · 이어하기 저장 ${resumePositions.size}곳"
            setTextColor(t.textSecondary); textSize = 12f; setPadding(0, 0, 0, dp(8))
        }
        root.addView(tvProgressSummary)

        rgPass.setOnCheckedChangeListener { _, checkedId ->
            tikiTakaPassThreshold = when (checkedId) { rbP60.id -> 60; rbP80.id -> 80; else -> 70 }
            syncProgressSetsWithThreshold(persist = false)
            tvProgressSummary.text = "${tikiTakaPassThreshold}% 이상 통과 완료 ${completedSet.size}문장 · 이어하기 저장 ${resumePositions.size}곳"
            savePrefs()
            when (currentScreen) {
                AppScreen.HOME -> renderHome()
                AppScreen.SUBCATS -> renderSubcats()
                AppScreen.FOCUS_LIST -> renderFocusList()
                AppScreen.PRACTICE -> renderPractice()
            }
        }

        root.addView(Button(this).apply {
            text = "진행 표시 · 이어하기 초기화"
            setTextColor(t.danger); textSize = 13f; setTypeface(null, Typeface.BOLD); isAllCaps = false
            background = roundedBgInt(t.surfaceMuted, 11)
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(40))
            setOnClickListener {
                if (completedSet.isEmpty() && resumePositions.isEmpty() && lastSession == null && lastCustomSession == null && lastResults.isEmpty()) {
                    Toast.makeText(this@MainActivity, "초기화할 진행 기록이 없습니다.", Toast.LENGTH_SHORT).show()
                    return@setOnClickListener
                }
                dialogBuilder()
                    .setTitle("진행도 초기화")
                    .setMessage("완료 표시(${tikiTakaPassThreshold}% 이상 통과), 채점 결과, 이어하기 위치를 모두 초기화할까요?\n(북마크와 내 자료 문장은 유지됩니다.)")
                    .setPositiveButton("초기화") { _, _ ->
                        completedSet.clear()
                        bestScores.clear()
                        lastResults.clear()
                        lastGradedRecord = null
                        resumePositions.clear()
                        lastSession = null
                        lastCustomSession = null
                        savePrefs()
                        activeSettingsDialog?.dismiss()
                        when (currentScreen) {
                            AppScreen.HOME -> renderHome()
                            AppScreen.SUBCATS -> renderSubcats()
                            AppScreen.FOCUS_LIST -> renderFocusList()
                            AppScreen.PRACTICE -> renderPractice()
                        }
                        Toast.makeText(this@MainActivity, "학습 진행도와 이어하기 기록이 초기화되었습니다.", Toast.LENGTH_SHORT).show()
                    }
                    .setNegativeButton("취소", null)
                    .show()
            }
        })

        // 7. 앱 정보
        root.addView(sectionTitle("앱 정보"))
        val activeSttName = if (isNeuralSttActive()) "Whisper base.en AI (오프라인)" else "Android 기본 음성인식"
        root.addView(TextView(this).apply {
            text = "Speaking Trainer ${getAppVersionDisplay()}\n제작: Made by JB\n음성: 기기 TTS (미국 여성·남성) · 인식: $activeSttName\n기본 ${defaultItems.size}문장 (9개 환경 · 45개 주제) · 내 자료 ${customItems.size}문장"
            setTextColor(t.textSecondary); textSize = 12f; setLineSpacing(0f, 1.3f)
            setPadding(dp(12), dp(10), dp(12), dp(10))
            background = roundedBgInt(t.surfaceMuted, 10)
        })

        activeSettingsDialog = dialogBuilder()
            .setTitle("설정")
            .setView(scroll)
            .setPositiveButton("닫기", null)
            .setOnDismissListener { activeSettingsEngineStatusView = null; activeSettingsVoiceRefresh = null; activeSettingsDialog = null }
            .show()
    }

    private fun buildVoiceSelectionSection(
        root: LinearLayout,
        t: AppTheme,
        showSectionHeaders: Boolean
    ): () -> Unit {
        fun header(txt: String) = TextView(this).apply {
            text = txt; setTextColor(t.accentText); textSize = 12.5f; setTypeface(null, Typeface.BOLD)
            setPadding(0, dp(12), 0, dp(6))
        }

        // A. 상대방 음성 선택 (미국 여성 · 미국 남성 · 음성 3 · 4)
        if (showSectionHeaders) root.addView(header("상대방 음성 선택"))
        val rgPartner = RadioGroup(this).apply { orientation = RadioGroup.VERTICAL }
        val rbP1 = RadioButton(this).apply { id = View.generateViewId(); text = "미국 여성 (기본)"; setTextColor(t.textPrimary); textSize = 13f; setPadding(dp(6), dp(3), 0, dp(3)) }
        val rbP2 = RadioButton(this).apply { id = View.generateViewId(); text = "미국 남성 (기본)"; setTextColor(t.textPrimary); textSize = 13f; setPadding(dp(6), dp(3), 0, dp(3)) }
        val rbP3 = RadioButton(this).apply { id = View.generateViewId(); setTextColor(t.textPrimary); textSize = 13f; setPadding(dp(6), dp(3), 0, dp(3)) }
        val rbP4 = RadioButton(this).apply { id = View.generateViewId(); setTextColor(t.textPrimary); textSize = 13f; setPadding(dp(6), dp(3), 0, dp(3)) }
        rgPartner.addView(rbP1); rgPartner.addView(rbP2); rgPartner.addView(rbP3); rgPartner.addView(rbP4)
        root.addView(rgPartner)

        // B. 내 음성 선택 (예시 발음 · 사용자 지정 단독 문장 · 단어)
        if (showSectionHeaders) root.addView(header("내 음성 · 예시 발음 선택"))
        val rgMy = RadioGroup(this).apply { orientation = RadioGroup.VERTICAL }
        val rbM0 = RadioButton(this).apply { id = View.generateViewId(); text = "자동 (상대방과 다른 성별)"; setTextColor(t.textPrimary); textSize = 13f; setPadding(dp(6), dp(3), 0, dp(3)) }
        val rbM1 = RadioButton(this).apply { id = View.generateViewId(); text = "미국 여성 (기본)"; setTextColor(t.textPrimary); textSize = 13f; setPadding(dp(6), dp(3), 0, dp(3)) }
        val rbM2 = RadioButton(this).apply { id = View.generateViewId(); text = "미국 남성 (기본)"; setTextColor(t.textPrimary); textSize = 13f; setPadding(dp(6), dp(3), 0, dp(3)) }
        val rbM3 = RadioButton(this).apply { id = View.generateViewId(); setTextColor(t.textPrimary); textSize = 13f; setPadding(dp(6), dp(3), 0, dp(3)) }
        val rbM4 = RadioButton(this).apply { id = View.generateViewId(); setTextColor(t.textPrimary); textSize = 13f; setPadding(dp(6), dp(3), 0, dp(3)) }
        rgMy.addView(rbM0); rgMy.addView(rbM1); rgMy.addView(rbM2); rgMy.addView(rbM3); rgMy.addView(rbM4)
        root.addView(rgMy)

        // C. 미리듣기 4버튼 + 내장 음성 3·4 지정 버튼
        val previewRow1 = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; setPadding(0, dp(8), 0, dp(6)) }
        previewRow1.addView(makeTonalBtn("미국 여성", 1.15f) { speakPreview(VOICE_FEMALE, "Hello, how can I help you today?") })
        previewRow1.addView(space(5))
        previewRow1.addView(makeTonalBtn("미국 남성", 1.15f) { speakPreview(VOICE_MALE, "Hello, how can I help you today?") })
        previewRow1.addView(space(5))
        previewRow1.addView(makeTonalBtn("음성 3", 0.85f) {
            if (isCustomSlotInstalled(VOICE_CUSTOM_3)) speakPreview(VOICE_CUSTOM_3, "Hello, how can I help you today?")
            else showCustomVoicePickerDialog(VOICE_CUSTOM_3, assignRole = 2)
        })
        previewRow1.addView(space(5))
        previewRow1.addView(makeTonalBtn("음성 4", 0.85f) {
            if (isCustomSlotInstalled(VOICE_CUSTOM_4)) speakPreview(VOICE_CUSTOM_4, "Hello, how can I help you today?")
            else showCustomVoicePickerDialog(VOICE_CUSTOM_4, assignRole = 2)
        })
        root.addView(previewRow1)

        root.addView(Button(this).apply {
            text = "기기 내장 음성 3 · 4 지정하기"
            setTextColor(t.onAccent); textSize = 13f; setTypeface(null, Typeface.BOLD); isAllCaps = false
            background = roundedBgInt(t.accent, 11)
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(42))
            setOnClickListener { showCustomVoicePickerDialog(VOICE_CUSTOM_3, assignRole = 2) }
        })

        val tvVoiceNote = TextView(this).apply { setTextColor(t.textSecondary); textSize = 11.5f; setPadding(0, dp(5), 0, dp(2)) }
        root.addView(tvVoiceNote)

        var suppress = false
        val refreshFn = {
            suppress = true
            val v3Ok = isCustomSlotInstalled(VOICE_CUSTOM_3)
            val v4Ok = isCustomSlotInstalled(VOICE_CUSTOM_4)
            val v3Txt = when {
                voice3Id.isBlank() -> "음성 3 (탭하여 내장 음성 지정)"
                v3Ok -> "음성 3 (${voice3Label.ifBlank { "사용자 지정" }})"
                else -> "음성 3 (${voice3Label.ifBlank { "미설치" }} · 탭하여 다시 지정)"
            }
            val v4Txt = when {
                voice4Id.isBlank() -> "음성 4 (탭하여 내장 음성 지정)"
                v4Ok -> "음성 4 (${voice4Label.ifBlank { "사용자 지정" }})"
                else -> "음성 4 (${voice4Label.ifBlank { "미설치" }} · 탭하여 다시 지정)"
            }
            rbP3.text = v3Txt; rbP4.text = v4Txt
            rbM3.text = v3Txt; rbM4.text = v4Txt

            rgPartner.check(when (effectivePartnerVoiceSlot()) {
                VOICE_FEMALE -> rbP1.id; VOICE_CUSTOM_3 -> rbP3.id; VOICE_CUSTOM_4 -> rbP4.id; else -> rbP2.id
            })
            val checkedMyId = when (exampleVoiceMode) {
                VOICE_FEMALE -> rbM1.id
                VOICE_MALE -> rbM2.id
                VOICE_CUSTOM_3 -> if (v3Ok) rbM3.id else rbM0.id
                VOICE_CUSTOM_4 -> if (v4Ok) rbM4.id else rbM0.id
                else -> rbM0.id
            }
            rgMy.check(checkedMyId)
            val usCount = offlineEnglishVoices.count { it.localeTag.equals("en-US", true) }
            tvVoiceNote.text = if (usCount > 0 || offlineEnglishVoices.isEmpty()) {
                "설치된 오프라인 영어 음성 ${offlineEnglishVoices.size}개 (미국 ${usCount}개) · 음성 3·4를 상대방과 내 음성에 각각 배정할 수 있습니다."
            } else {
                "미국 영어 음성이 없어 설치된 영어 음성(${offlineEnglishVoices.size}개)으로 재생 중입니다 · [지정하기 → 음성 더 받기]에서 미국 영어를 받을 수 있습니다."
            }
            suppress = false
        }
        refreshFn()

        rgPartner.setOnCheckedChangeListener { _, checkedId ->
            if (suppress) return@setOnCheckedChangeListener
            when (checkedId) {
                rbP1.id -> { partnerVoiceSlot = VOICE_FEMALE; savePrefs(); if (currentScreen == AppScreen.PRACTICE) renderPractice() }
                rbP2.id -> { partnerVoiceSlot = VOICE_MALE; savePrefs(); if (currentScreen == AppScreen.PRACTICE) renderPractice() }
                rbP3.id -> {
                    if (isCustomSlotInstalled(VOICE_CUSTOM_3)) {
                        partnerVoiceSlot = VOICE_CUSTOM_3; savePrefs(); if (currentScreen == AppScreen.PRACTICE) renderPractice()
                    } else {
                        refreshFn(); showCustomVoicePickerDialog(VOICE_CUSTOM_3, assignRole = 0)
                    }
                }
                rbP4.id -> {
                    if (isCustomSlotInstalled(VOICE_CUSTOM_4)) {
                        partnerVoiceSlot = VOICE_CUSTOM_4; savePrefs(); if (currentScreen == AppScreen.PRACTICE) renderPractice()
                    } else {
                        refreshFn(); showCustomVoicePickerDialog(VOICE_CUSTOM_4, assignRole = 0)
                    }
                }
            }
        }

        rgMy.setOnCheckedChangeListener { _, checkedId ->
            if (suppress) return@setOnCheckedChangeListener
            when (checkedId) {
                rbM0.id -> { exampleVoiceMode = EXAMPLE_VOICE_AUTO; savePrefs(); if (currentScreen == AppScreen.PRACTICE) renderPractice() }
                rbM1.id -> { exampleVoiceMode = VOICE_FEMALE; savePrefs(); if (currentScreen == AppScreen.PRACTICE) renderPractice() }
                rbM2.id -> { exampleVoiceMode = VOICE_MALE; savePrefs(); if (currentScreen == AppScreen.PRACTICE) renderPractice() }
                rbM3.id -> {
                    if (isCustomSlotInstalled(VOICE_CUSTOM_3)) {
                        exampleVoiceMode = VOICE_CUSTOM_3; savePrefs(); if (currentScreen == AppScreen.PRACTICE) renderPractice()
                    } else {
                        refreshFn(); showCustomVoicePickerDialog(VOICE_CUSTOM_3, assignRole = 1)
                    }
                }
                rbM4.id -> {
                    if (isCustomSlotInstalled(VOICE_CUSTOM_4)) {
                        exampleVoiceMode = VOICE_CUSTOM_4; savePrefs(); if (currentScreen == AppScreen.PRACTICE) renderPractice()
                    } else {
                        refreshFn(); showCustomVoicePickerDialog(VOICE_CUSTOM_4, assignRole = 1)
                    }
                }
            }
        }

        return refreshFn
    }

    // assignRole: 0 = 상대방 음성에 즉시 적용, 1 = 내 음성에 즉시 적용, 2 = 슬롯만 지정(현재 상대방/내 선택 유지)
    private fun showCustomVoicePickerDialog(initialSlot: Int = VOICE_CUSTOM_3, assignRole: Int = 2) {
        if (activeVoicePickerDialog?.isShowing == true) return
        stopAllAudio(false)
        if (ttsReady) resolveGenderVoices()
        val t = uiTheme
        var editingSlot = if (initialSlot == VOICE_CUSTOM_4) VOICE_CUSTOM_4 else VOICE_CUSTOM_3

        val outer = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(18), dp(14), dp(18), dp(14))
        }

        // 1. 지정할 슬롯 선택 (음성 3에 지정 | 음성 4에 지정)
        outer.addView(TextView(this).apply {
            text = "지정할 슬롯 선택"
            setTextColor(t.textSecondary); textSize = 12.5f; setPadding(dp(2), 0, 0, dp(8))
        })

        val slotRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        val btnSlot3 = Button(this).apply {
            text = "음성 3에 지정"; textSize = 13.5f; isAllCaps = false; minHeight = 0; minimumHeight = 0
            layoutParams = LinearLayout.LayoutParams(0, dp(42), 1f)
        }
        val btnSlot4 = Button(this).apply {
            text = "음성 4에 지정"; textSize = 13.5f; isAllCaps = false; minHeight = 0; minimumHeight = 0
            layoutParams = LinearLayout.LayoutParams(0, dp(42), 1f)
        }
        slotRow.addView(btnSlot3); slotRow.addView(space(8)); slotRow.addView(btnSlot4)
        outer.addView(slotRow)
        outer.addView(spaceV(10))

        // 2. 현재 선택된 슬롯 지정 상태 박스
        val statusBox = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(12), dp(10), dp(12), dp(10))
            background = borderedBg(t.surfaceMuted, t.divider, 11)
        }
        val tvSlotStatus = TextView(this).apply {
            textSize = 12.5f; layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }
        val tvSlotClear = TextView(this).apply {
            text = "해제"; setTextColor(t.danger); textSize = 12.5f; setTypeface(null, Typeface.BOLD)
            setPadding(dp(8), dp(2), dp(2), dp(2))
        }
        statusBox.addView(tvSlotStatus); statusBox.addView(tvSlotClear)
        outer.addView(statusBox)
        outer.addView(spaceV(12))

        // 3. 목록 헤더 + 새로고침 버튼
        val listHeadRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        val tvHeader = TextView(this).apply {
            setTextColor(t.textSecondary); textSize = 12f
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }
        val btnRefresh = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(10), dp(6), dp(10), dp(6))
            background = roundedBgInt(t.accentSoft, 10)
            setOnClickListener {
                if (ttsInitializing) {
                    Toast.makeText(this@MainActivity, "음성 목록을 불러오는 중입니다...", Toast.LENGTH_SHORT).show()
                    return@setOnClickListener
                }
                if (ttsReady) {
                    resolveGenderVoices()
                    activeVoicePickerRefresh?.invoke()
                    activeSettingsVoiceRefresh?.invoke()
                    if (offlineEnglishVoices.isEmpty()) reinitializeTts(notifyUser = true)
                    else Toast.makeText(this@MainActivity, "오프라인 영어 음성 ${offlineEnglishVoices.size}개 확인됨", Toast.LENGTH_SHORT).show()
                } else {
                    reinitializeTts(notifyUser = true)
                }
            }
        }
        btnRefresh.addView(ImageView(this).apply {
            setImageResource(R.drawable.ic_refresh); setColorFilter(t.accent)
            layoutParams = LinearLayout.LayoutParams(dp(15), dp(15))
        })
        btnRefresh.addView(space(4))
        btnRefresh.addView(TextView(this).apply {
            text = "새로고침"; setTextColor(t.accentText); textSize = 12f; setTypeface(null, Typeface.BOLD)
        })
        listHeadRow.addView(tvHeader); listHeadRow.addView(space(8)); listHeadRow.addView(btnRefresh)
        outer.addView(listHeadRow)
        outer.addView(spaceV(8))

        // 4. 설치된 오프라인 영어 음성 카드 목록 (카드 전체 탭 -> 현재 슬롯에 즉시 지정!)
        val listH = (resources.displayMetrics.heightPixels * 0.34f).toInt().coerceIn(dp(160), dp(290))
        val scroll = ScrollView(this).apply { layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, listH) }
        val container = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        scroll.addView(container)
        outer.addView(scroll)
        outer.addView(spaceV(12))

        // 5. 하단 외부 도구 2버튼 (기기에서 음성 더 받기 | TTS 엔진 설정)
        val extRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        fun makeIconActionPill(iconRes: Int, label: String, onClick: () -> Unit): LinearLayout =
            LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER
                setPadding(dp(10), dp(10), dp(10), dp(10))
                background = borderedBg(t.surfaceMuted, t.divider, 11)
                layoutParams = LinearLayout.LayoutParams(0, dp(42), 1f)
                setOnClickListener { onClick() }
                addView(ImageView(context).apply {
                    setImageResource(iconRes); setColorFilter(t.textPrimary)
                    layoutParams = LinearLayout.LayoutParams(dp(16), dp(16))
                })
                addView(space(5))
                addView(TextView(context).apply {
                    text = label; setTextColor(t.textPrimary); textSize = 12f; setTypeface(null, Typeface.BOLD)
                    maxLines = 1; ellipsize = TextUtils.TruncateAt.END
                })
            }
        extRow.addView(makeIconActionPill(R.drawable.ic_download, "기기에서 음성 더 받기") { openDeviceTtsInstallData() })
        extRow.addView(space(8))
        extRow.addView(makeIconActionPill(R.drawable.ic_settings, "TTS 엔진 설정") { openDeviceTtsSettings() })
        outer.addView(extRow)
        outer.addView(spaceV(10))

        // 6. 안내 박스
        outer.addView(TextView(this).apply {
            text = "이미 설치된 오프라인 음성은 다운로드 없이 바로 선택할 수 있습니다. 새 음성을 내려받고 돌아오면 목록에 자동 반영됩니다."
            setTextColor(t.textSecondary); textSize = 11.5f; setLineSpacing(0f, 1.3f)
            setPadding(dp(12), dp(10), dp(12), dp(10))
            background = roundedBgInt(t.surfaceMuted, 11)
        })
        outer.addView(spaceV(12))

        // 7. 깔끔한 하단 닫기 버튼
        val btnClose = Button(this).apply {
            text = "닫기"; setTextColor(t.textPrimary); textSize = 14f; setTypeface(null, Typeface.BOLD); isAllCaps = false
            background = borderedBg(t.surfaceMuted, t.divider, 12)
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(44))
            setOnClickListener { activeVoicePickerDialog?.dismiss() }
        }
        outer.addView(btnClose)

        lateinit var refresh: () -> Unit
        refresh = {
            // Update slot toggle buttons
            val sel3 = (editingSlot == VOICE_CUSTOM_3)
            btnSlot3.background = if (sel3) borderedBg(t.accentSoft, t.accent, 11) else borderedBg(t.surfaceMuted, t.divider, 11)
            btnSlot3.setTextColor(if (sel3) t.accentText else t.textSecondary)
            btnSlot3.setTypeface(null, if (sel3) Typeface.BOLD else Typeface.NORMAL)

            btnSlot4.background = if (!sel3) borderedBg(t.accentSoft, t.accent, 11) else borderedBg(t.surfaceMuted, t.divider, 11)
            btnSlot4.setTextColor(if (!sel3) t.accentText else t.textSecondary)
            btnSlot4.setTypeface(null, if (!sel3) Typeface.BOLD else Typeface.NORMAL)

            // Update current slot status
            val curId = if (sel3) voice3Id else voice4Id
            val curLbl = if (sel3) voice3Label else voice4Label
            val curOk = isCustomSlotInstalled(editingSlot)
            tvSlotStatus.text = when {
                curId.isBlank() -> "음성 $editingSlot: 아직 지정되지 않음"
                curOk -> "음성 $editingSlot: ${curLbl.ifBlank { "사용자 지정" }}"
                else -> "음성 $editingSlot: ${curLbl.ifBlank { "미설치" }} (목록에서 다시 선택)"
            }
            tvSlotStatus.setTextColor(when { curId.isBlank() -> t.textSecondary; curOk -> t.accentText; else -> t.warning })
            tvSlotClear.visibility = if (curId.isNotBlank()) View.VISIBLE else View.GONE
            tvSlotClear.setOnClickListener { clearCustomVoiceSlot(editingSlot); refresh() }

            tvHeader.text = "설치된 오프라인 영어 음성 ${offlineEnglishVoices.size}개 · 눌러서 지정"
            container.removeAllViews()

            if (offlineEnglishVoices.isEmpty()) {
                container.addView(TextView(this).apply {
                    text = "설치된 오프라인 영어 TTS 음성이 감지되지 않았습니다.\n상단 [새로고침]을 누르거나 아래 [기기에서 음성 더 받기]에서 영어 오프라인 음성을 설치해 주세요."
                    setTextColor(t.textSecondary); textSize = 12.5f; setLineSpacing(0f, 1.35f)
                    gravity = Gravity.CENTER; setPadding(dp(12), dp(24), dp(12), dp(24))
                })
            } else {
                offlineEnglishVoices.forEachIndexed { idx, opt ->
                    if (idx > 0) container.addView(spaceV(8))
                    val is3 = (voice3Id == opt.id)
                    val is4 = (voice4Id == opt.id)
                    val isSelectedForEditing = (sel3 && is3) || (!sel3 && is4)

                    val card = LinearLayout(this).apply {
                        orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
                        setPadding(dp(14), dp(12), dp(10), dp(12))
                        background = if (isSelectedForEditing) borderedBg(t.accentSoft, t.accent, 12)
                        else borderedBg(t.cardBg, t.divider, 12)
                        setOnClickListener {
                            assignCustomVoiceSlot(editingSlot, opt, assignRole)
                            refresh()
                        }
                    }

                    val textCol = LinearLayout(this).apply {
                        orientation = LinearLayout.VERTICAL
                        layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
                    }
                    val badgeSuffix = when {
                        is3 -> "  ·  음성 3"
                        is4 -> "  ·  음성 4"
                        else -> ""
                    }
                    textCol.addView(TextView(this).apply {
                        text = "${opt.label}$badgeSuffix"
                        setTextColor(if (isSelectedForEditing) t.accentText else t.textPrimary)
                        textSize = 14.5f; setTypeface(null, Typeface.BOLD)
                    })
                    textCol.addView(TextView(this).apply {
                        text = "${opt.localeTag} · 오프라인 내장"
                        setTextColor(t.textSecondary); textSize = 12f; setPadding(0, dp(3), 0, 0)
                    })

                    val spkWrap = FrameLayout(this).apply {
                        layoutParams = LinearLayout.LayoutParams(dp(40), dp(40))
                        background = roundedBgInt(t.surfaceMuted, 11)
                        setOnClickListener { previewOfflineVoice(opt) }
                    }
                    spkWrap.addView(ImageView(this).apply {
                        setImageResource(R.drawable.ic_speaker); setColorFilter(t.accent)
                        layoutParams = FrameLayout.LayoutParams(dp(19), dp(19), Gravity.CENTER)
                    })

                    card.addView(textCol)
                    card.addView(space(10))
                    card.addView(spkWrap)
                    container.addView(card)
                }
            }
        }

        btnSlot3.setOnClickListener { editingSlot = VOICE_CUSTOM_3; refresh() }
        btnSlot4.setOnClickListener { editingSlot = VOICE_CUSTOM_4; refresh() }

        refresh()
        activeVoicePickerRefresh = refresh

        activeVoicePickerDialog = dialogBuilder()
            .setTitle("기기 내장 영어 음성 선택")
            .setView(outer)
            .setOnDismissListener { activeVoicePickerRefresh = null; activeVoicePickerDialog = null }
            .show()
    }

    private fun assignCustomVoiceSlot(slot: Int, option: OfflineVoiceOption, assignRole: Int = 2) {
        val cleanLabel = sanitizeTextField(option.label, 40)
        when (slot) {
            VOICE_CUSTOM_3 -> {
                if (voice4Id == option.id) {
                    voice4Id = ""; voice4Label = ""
                    if (partnerVoiceSlot == VOICE_CUSTOM_4) partnerVoiceSlot = VOICE_MALE
                    if (exampleVoiceMode == VOICE_CUSTOM_4) exampleVoiceMode = EXAMPLE_VOICE_AUTO
                }
                voice3Id = option.id; voice3Label = cleanLabel
            }
            VOICE_CUSTOM_4 -> {
                if (voice3Id == option.id) {
                    voice3Id = ""; voice3Label = ""
                    if (partnerVoiceSlot == VOICE_CUSTOM_3) partnerVoiceSlot = VOICE_MALE
                    if (exampleVoiceMode == VOICE_CUSTOM_3) exampleVoiceMode = EXAMPLE_VOICE_AUTO
                }
                voice4Id = option.id; voice4Label = cleanLabel
            }
        }
        when (assignRole) {
            0 -> partnerVoiceSlot = slot
            1 -> exampleVoiceMode = slot
        }
        savePrefs()
        if (currentScreen == AppScreen.PRACTICE) renderPractice()
        activeSettingsVoiceRefresh?.invoke()
        val roleSuffix = when (assignRole) { 0 -> " (상대방 적용)"; 1 -> " (내 음성 적용)"; else -> "" }
        Toast.makeText(this, "음성 $slot 지정: $cleanLabel$roleSuffix", Toast.LENGTH_SHORT).show()
    }

    private fun clearCustomVoiceSlot(slot: Int) {
        when (slot) {
            VOICE_CUSTOM_3 -> { voice3Id = ""; voice3Label = "" }
            VOICE_CUSTOM_4 -> { voice4Id = ""; voice4Label = "" }
        }
        if (partnerVoiceSlot == slot) partnerVoiceSlot = VOICE_MALE
        if (exampleVoiceMode == slot) exampleVoiceMode = EXAMPLE_VOICE_AUTO
        savePrefs()
        if (currentScreen == AppScreen.PRACTICE) renderPractice()
        activeSettingsVoiceRefresh?.invoke()
    }

    private fun previewOfflineVoice(option: OfflineVoiceOption) {
        if (!ensureEnglishTtsReadyOrPrompt()) return
        stopAllAudio(false)
        try { tts?.voice = option.voice } catch (_: Exception) { tts?.language = Locale.US }
        tts?.setPitch(1.0f); tts?.setSpeechRate(speechRate)
        tts?.speak("Hello, nice to meet you. How can I help you today?", TextToSpeech.QUEUE_FLUSH, null, "VOICE_PREVIEW")
    }

    private fun openDeviceTtsInstallData() {
        stopAllAudio(false); needsTtsReloadOnResume = true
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

    private fun initTtsEngine(notifyUser: Boolean, isAutoRetry: Boolean = false) {
        ttsReloadRetryRunnable?.let { handler.removeCallbacks(it) }; ttsReloadRetryRunnable = null
        if (!isAutoRetry) ttsReloadRetryPending = notifyUser
        val gen = ++ttsGeneration; ttsReady = false; ttsInitializing = true; notifyTtsReloadResult = notifyUser
        try { tts?.stop() } catch (_: Exception) {}
        try { tts?.shutdown() } catch (_: Exception) {}
        tts = TextToSpeech(this) { status ->
            handler.post { if (!isDestroyed && !isFinishing && gen == ttsGeneration) handleTtsInitialized(status, gen) }
        }
    }

    private fun reinitializeTts(notifyUser: Boolean) { stopAllAudio(false); initTtsEngine(notifyUser) }

    // --- Instant Non-Queued Word Pill (replaces delayed/queued Android Toast) ---
    private fun showWordBadge(label: String, gen: Int) {
        if (!::tvWordBadge.isInitialized) return
        wordBadgeHideRunnable?.let { handler.removeCallbacks(it) }; wordBadgeHideRunnable = null
        val t = uiTheme
        tvWordBadge.background = roundedBgInt(t.accent, 20)
        tvWordBadge.setTextColor(t.onAccent)
        tvWordBadge.text = label
        tvWordBadge.visibility = View.VISIBLE
        // Safety fallback timeout in case a TTS engine never triggers onDone
        hideWordBadgeAfter(2200L, gen)
    }

    private fun hideWordBadgeAfter(delayMs: Long, expectedGen: Int) {
        wordBadgeHideRunnable?.let { handler.removeCallbacks(it) }
        val hideTask = Runnable {
            if (wordBadgeGen.get() == expectedGen) {
                wordBadgeHideRunnable = null
                if (::tvWordBadge.isInitialized) tvWordBadge.visibility = View.GONE
            }
        }
        wordBadgeHideRunnable = hideTask
        handler.postDelayed(hideTask, delayMs)
    }

    private fun hideWordBadge() {
        wordBadgeGen.incrementAndGet()
        wordBadgeHideRunnable?.let { handler.removeCallbacks(it) }; wordBadgeHideRunnable = null
        if (::tvWordBadge.isInitialized) tvWordBadge.visibility = View.GONE
    }

    // --- Clickable 1.0x Single Word Pronunciation ---
    private fun speakSingleWordAt1x(rawToken: String, usePartnerVoice: Boolean = false) {
        val cleanWord = rawToken.trim()
            .trim { ch -> !ch.isLetterOrDigit() && ch != '\'' && ch != '-' && ch != '/' && ch != '&' }
            .trim('/', '&', '-')
        if (cleanWord.isBlank()) return
        stopAllAudio(false)
        val gen = wordBadgeGen.incrementAndGet()
        val slot = if (usePartnerVoice) effectivePartnerVoiceSlot() else effectiveExampleVoiceSlot()
        if (speakTextUnified(cleanWord, slot, 1.0f, "SINGLE_WORD_1X:$gen")) {
            showWordBadge("\"$cleanWord\" (1.0x)", gen)
        }
    }

    private fun buildClickableSentence(sentence: String, textColor: Int, usePartnerVoice: Boolean = false): SpannableStringBuilder {
        val sb = SpannableStringBuilder(sentence)
        for (match in Regex("[A-Za-z0-9'’]+(?:[/'’&-][A-Za-z0-9'’]+)*").findAll(sentence)) {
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

    private fun pruneOrphanWeakKeys() {
        if (defaultItems.isEmpty()) return
        val validKeys = HashSet<String>(defaultItems.size + customItems.size)
        val validCats = HashSet<String>()
        defaultItems.forEach { validKeys.add(itemKey(it)); validCats.add("D|${it.env}|${it.category}") }
        customItems.forEach { validKeys.add(itemKey(it)); validCats.add("C|${it.env}|${it.category}") }
        var changed = false
        if (weakSet.retainAll(validKeys)) changed = true
        if (completedSet.retainAll(validKeys)) changed = true
        if (bestScores.keys.retainAll(validKeys)) changed = true
        if (lastResults.keys.retainAll(validKeys)) changed = true
        val badResKeys = resumePositions.keys.filter { it !in validCats }
        if (badResKeys.isNotEmpty()) { badResKeys.forEach { resumePositions.remove(it) }; changed = true }
        lastSession?.let { s ->
            val sig = "${if (s.isCustom) "C" else "D"}|${s.env}|${s.category}"
            if (sig !in validCats) { lastSession = null; changed = true }
        }
        lastCustomSession?.let { s ->
            if ("C|${s.env}|${s.category}" !in validCats) { lastCustomSession = null; changed = true }
        }
        if (changed) savePrefs()
    }

    private fun syncProgressSetsWithThreshold(persist: Boolean) {
        if (bestScores.isEmpty()) return
        var changed = false
        for ((k, best) in bestScores) {
            if (best >= tikiTakaPassThreshold) {
                if (completedSet.add(k)) changed = true
                if (weakSet.remove(k)) changed = true
            } else {
                if (completedSet.remove(k)) changed = true
                if (weakSet.add(k)) changed = true
            }
        }
        if (changed && persist) savePrefs()
    }

    private fun resumeKey(isCustom: Boolean, env: String, category: String): String =
        "${if (isCustom) "C" else "D"}|$env|$category"

    private fun getSavedResumeIndex(isCustom: Boolean, env: String, category: String, totalLen: Int): Int {
        if (totalLen <= 1) return 0
        val idx = resumePositions[resumeKey(isCustom, env, category)] ?: return 0
        return if (idx in 1 until totalLen) idx else 0
    }

    private fun saveCurrentResumePosition(isFinished: Boolean = false) {
        if (bookmarkOnly || weakOnly || searchQuery.isNotBlank() || selectedEnv == ENV_ALL || selectedCategory == "전체") return
        val isTiki = isTikiTakaActiveContext()
        val rk = resumeKey(selectedIsCustom, selectedEnv, selectedCategory)
        val list = getActiveList()
        if (isFinished || list.isEmpty()) {
            resumePositions.remove(rk)
            lastSession?.let { s ->
                if (s.isCustom == selectedIsCustom && s.env == selectedEnv && s.category == selectedCategory) lastSession = null
            }
            if (selectedIsCustom) {
                lastCustomSession?.let { s ->
                    if (s.env == selectedEnv && s.category == selectedCategory) lastCustomSession = null
                }
            }
            savePrefs()
            return
        }
        val safeIdx = currentIndex.coerceIn(0, list.lastIndex)
        if (safeIdx > 0) resumePositions[rk] = safeIdx else resumePositions.remove(rk)
        val sess = ResumeSession(selectedIsCustom, selectedEnv, selectedCategory, isTiki, safeIdx)
        lastSession = sess
        if (selectedIsCustom) lastCustomSession = sess
        savePrefs()
    }

    private fun getProgressForItems(items: List<DialogueItem>, isCustom: Boolean, @Suppress("UNUSED_PARAMETER") modeIsTiki: Boolean = false): ProgressInfo {
        if (items.isEmpty()) return ProgressInfo(0, 0, "none")
        // 대화형 주제는 티키타카·선택 집중 모두 '내 역할 문장' 기준으로 완료도를 일관되게 판정
        val dlgCache = HashMap<String, Boolean>()
        val targets = items.filter { it ->
            val sig = "${it.env}|${it.category}"
            val hasDlg = dlgCache.getOrPut(sig) {
                if (isCustom || customItems.any { c -> c === it }) customSetHasDialogue(it.env, it.category) else true
            }
            if (!hasDlg) true else {
                val isP = it.speaker.equals("Partner", true)
                if (isRoleSwapped) isP else !isP
            }
        }
        val total = targets.size
        val done = targets.count { itemKey(it) in completedSet }
        val status = when {
            done <= 0 -> "none"
            total > 0 && done >= total -> "done"
            else -> "progress"
        }
        return ProgressInfo(done, total, status)
    }

    private fun resolveValidSession(sess: ResumeSession?): Pair<ResumeSession, Int>? {
        if (sess == null || sess.env.isBlank() || sess.category.isBlank()) return null
        val pool = if (sess.isCustom) customItems else defaultItems
        val list = pool.filter { it.env == sess.env && it.category == sess.category }
        if (list.isEmpty()) return null
        val canTiki = !sess.isCustom || customSetHasDialogue(sess.env, sess.category)
        val useTiki = canTiki && sess.useTikiTaka
        val savedIdx = getSavedResumeIndex(sess.isCustom, sess.env, sess.category, list.size)
        val idx = if (savedIdx > 0) savedIdx else sess.index.coerceIn(0, list.lastIndex)
        return sess.copy(useTikiTaka = useTiki, index = idx) to list.size
    }

    private fun makeMiniProgressBar(pct: Int, isDone: Boolean, topMarginDp: Int): FrameLayout {
        val t = uiTheme
        val track = FrameLayout(this).apply {
            background = roundedBgInt(t.divider, 3)
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(4)).apply {
                topMargin = dp(topMarginDp)
            }
        }
        val fill = View(this).apply {
            background = roundedBgInt(if (isDone) t.success else t.accent, 3)
            layoutParams = FrameLayout.LayoutParams(0, FrameLayout.LayoutParams.MATCH_PARENT)
        }
        track.addView(fill)
        val clamped = pct.coerceIn(4, 100)
        track.post {
            if (track.width > 0) {
                fill.layoutParams = FrameLayout.LayoutParams((track.width * clamped / 100f).toInt().coerceAtLeast(dp(4)), FrameLayout.LayoutParams.MATCH_PARENT)
            }
        }
        return track
    }

    private fun getActiveList(): List<DialogueItem> {
        val unifiedFilter = !selectedIsCustom && selectedEnv == ENV_ALL && (bookmarkOnly || weakOnly || searchQuery.isNotBlank())
        val baseList = when {
            unifiedFilter -> defaultItems + customItems
            selectedIsCustom -> customItems
            else -> defaultItems
        }
        return baseList.filter { item ->
            val envOk = (selectedEnv == ENV_ALL) || (item.env == selectedEnv)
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
        isSttTransientBanner = false
        pendingPassAction = PASS_ACTION_NONE
        activeResultItem = null
        resultSheetPassedStyle = false
        btnResultPause.visibility = View.GONE
        btnResultNext.visibility = View.GONE
        resultSheetCard.visibility = View.GONE
        pitchJobCounter.incrementAndGet()
        activePitchGraphView?.setContours(emptyList(), emptyList())
    }

    private fun showResultSheet(
        header: String,
        body: CharSequence,
        headerColor: Int = uiTheme.textPrimary,
        isTransient: Boolean = false,
        showPause: Boolean = false,
        passAction: Int = PASS_ACTION_NONE,
        sourceItem: DialogueItem? = null
    ) {
        val t = uiTheme
        resultCardVisible = true
        isSttTransientBanner = isTransient
        pendingPassAction = passAction
        activeResultItem = if (isTransient) null else (sourceItem ?: getActivePracticeTargetItem())
        tvResultHeader.text = header
        tvResultHeader.setTextColor(headerColor)
        btnResultPause.visibility = if (showPause) View.VISIBLE else View.GONE
        tvResultBody.text = body
        tvResultBody.setTextColor(t.textSecondary)
        tvResultBody.movementMethod = LinkMovementMethod.getInstance()

        val curTarget = activeResultItem
        val hasCurrentRec = !isTransient && curTarget != null &&
            recordedItemKey == itemKey(curTarget) && userWavFile.exists() && userWavFile.length() > 44L
        btnResultPlayMine.visibility = if (hasCurrentRec) View.VISIBLE else View.GONE
        btnResultAbCompare.visibility = if (hasCurrentRec) View.VISIBLE else View.GONE

        val hasNextBtn = (passAction != PASS_ACTION_NONE)
        btnResultNext.visibility = if (hasNextBtn) View.VISIBLE else View.GONE
        btnResultNext.text = when (passAction) {
            PASS_ACTION_FINISH_DIALOGUE -> "대화 완료 →"
            PASS_ACTION_NEXT_FOCUS -> "다음 문장 →"
            else -> "다음 대사 →"
        }
        resultSheetPassedStyle = hasNextBtn && (headerColor == t.success)
        val borderColor = when {
            !hasNextBtn -> t.divider
            resultSheetPassedStyle -> t.success
            else -> t.accent
        }
        resultSheetCard.background = borderedBg(t.cardBg, borderColor, 14, if (hasNextBtn) 2 else 1)
        resultAudioRow.visibility = if (hasCurrentRec || hasNextBtn) View.VISIBLE else View.GONE
        resultSheetCard.visibility = View.VISIBLE
    }

    private fun executePendingPassAction() {
        val action = pendingPassAction
        if (action == PASS_ACTION_NONE) return
        pauseTikiTakaAutoAdvance()
        pendingPassAction = PASS_ACTION_NONE
        when (action) {
            PASS_ACTION_NEXT_TURN -> {
                val list = getActiveList()
                val cur = list.getOrNull(currentIndex)
                val next = list.getOrNull(currentIndex + 1)
                if (isTikiTakaActiveContext() && cur != null && next != null && next.env == cur.env && next.category == cur.category) {
                    stopAllAudio(false)
                    activeResultItem = null
                    currentIndex += 1
                    revealTemp = false
                    resultCardVisible = false
                    btnResultPause.visibility = View.GONE
                    saveCurrentResumePosition(false)
                    renderPractice()
                    if (isAiPartnerTurn(next)) startCurrentTikiTakaTurnIfPartner()
                } else {
                    activeResultItem = null
                    resultCardVisible = false
                    resultSheetCard.visibility = View.GONE
                }
            }
            PASS_ACTION_FINISH_DIALOGUE -> {
                stopAllAudio(false)
                activeResultItem = null
                dialogueFinishedFlag = true
                resultCardVisible = false
                btnResultPause.visibility = View.GONE
                saveCurrentResumePosition(true)
                renderPractice()
            }
            PASS_ACTION_NEXT_FOCUS -> {
                navigateTurn(1)
            }
        }
    }

    private fun pauseTikiTakaAutoAdvance(): Boolean {
        val r = tikiTakaAdvanceRunnable ?: return false
        handler.removeCallbacks(r)
        tikiTakaAdvanceRunnable = null
        btnResultPause.visibility = View.GONE
        val cur = tvResultHeader.text?.toString().orEmpty()
        if (cur.contains("자동")) {
            tvResultHeader.text = cur.replace(" · 잠시 후 자동 이동", " · 확인 후 탭하여 이동")
        }
        return true
    }

    private fun renderSavedResultToSheet(rec: SavedGradeResult, labelPrefix: String, sourceItem: DialogueItem? = null) {
        val t = uiTheme
        val builder = SpannableStringBuilder("인식: \"${rec.topSpoken}\"\n")
        val skippedLabels = ArrayList<String>()
        rec.words.forEachIndexed { idx, w ->
            val start = builder.length
            builder.append(w.tok)
            if (w.tier == -1) skippedLabels.add(w.clean.ifBlank { w.tok })
            val color = when (w.tier) { 2 -> t.wordGreen; 1 -> t.wordYellow; -1 -> t.textTertiary; else -> t.wordRed }
            val clickSpan = object : ClickableSpan() {
                override fun onClick(widget: View) {
                    pauseTikiTakaAutoAdvance()
                    speakSingleWordAt1x(w.clean, usePartnerVoice = rec.isPartner)
                }
                override fun updateDrawState(ds: TextPaint) { ds.color = color; ds.isUnderlineText = false }
            }
            builder.setSpan(clickSpan, start, builder.length, Spannable.SPAN_EXCLUSIVE_EXCLUSIVE)
            builder.setSpan(ForegroundColorSpan(color), start, builder.length, Spannable.SPAN_EXCLUSIVE_EXCLUSIVE)
            if (idx < rec.words.lastIndex) builder.append(" ")
        }
        if (skippedLabels.isNotEmpty()) {
            val noteStart = builder.length
            builder.append("\n※ 제외(${skippedLabels.joinToString(", ")}): 약자·코드 채점 제외")
            builder.setSpan(ForegroundColorSpan(t.textTertiary), noteStart, builder.length, Spannable.SPAN_EXCLUSIVE_EXCLUSIVE)
        }
        val passScore = tikiTakaPassThreshold
        val doneTag = if (rec.score >= passScore) " · 완료 ✓" else " · ${passScore}% 미만"
        val skipTag = if (skippedLabels.isNotEmpty()) " (제외 ${skippedLabels.size})" else ""
        val hdr = "$labelPrefix · 정확도 ${rec.score}%$skipTag$doneTag"
        showResultSheet(hdr, builder, if (rec.score >= passScore) t.success else t.warning, isTransient = false, showPause = false, sourceItem = sourceItem)
    }

    // ==================== UNIFIED AUDIO CLEANUP ====================
    private fun stopPlayback() {
        ttsUtteranceGen.incrementAndGet()
        hideWordBadge()
        partnerSpeakDelayRunnable?.let { handler.removeCallbacks(it) }; partnerSpeakDelayRunnable = null
        isPartnerWaiting = false
        abCompareRunnable?.let { handler.removeCallbacks(it) }; abCompareRunnable = null
        abCompareTargetItem = null
        tikiTakaAdvanceRunnable?.let { handler.removeCallbacks(it) }; tikiTakaAdvanceRunnable = null
        btnResultPause.visibility = View.GONE
        autoMicRunnable?.let { handler.removeCallbacks(it) }; autoMicRunnable = null
        synthTimeoutRunnable?.let { handler.removeCallbacks(it) }; synthTimeoutRunnable = null
        tts?.stop()
        isPartnerSpeaking = false
        try { mediaPlayer?.stop() } catch (_: Exception) {}
        try { mediaPlayer?.release() } catch (_: Exception) {}
        mediaPlayer = null
    }

    private fun stopNeuralSttRecorderSilently() {
        neuralSttStopAtMs = 0L
        isNeuralSttRecording = false
        isNeuralSttAnalyzing = false
        isNeuralSttSession = false
        // Stop unblocks recorder.read(); worker thread exclusively calls recorder.release() in finally
        try { neuralSttAudioRecord?.stop() } catch (_: Exception) {}
        val th = neuralSttThread
        neuralSttThread = null
        if (th != null && th !== Thread.currentThread()) {
            try { th.join(600) } catch (_: Exception) {}
        }
    }

    private fun cancelStt() {
        neuralSttGen.incrementAndGet()
        sttRestartRunnable?.let { handler.removeCallbacks(it) }; sttRestartRunnable = null
        sttFinishFallbackRunnable?.let { handler.removeCallbacks(it) }; sttFinishFallbackRunnable = null
        sttFinishRequested = false; isPttHolding = false
        accumulatedTopChunks.clear(); accumulatedAllCandidates.clear(); lastPartialText = ""
        stopNeuralSttRecorderSilently()
        if (isSttListening) {
            try { speechRecognizer?.cancel() } catch (_: Exception) {}
            isSttListening = false
            updatePracticeDockMicUi()
        }
        if (isSttTransientBanner) {
            isSttTransientBanner = false
            activeResultItem = null
            resultCardVisible = false
            resultSheetCard.visibility = View.GONE
        }
    }

    private fun stopAllAudio(keepRecording: Boolean) {
        stopAutoLoops(); stopPlayback(); cancelStt()
        if (!keepRecording && isRecording) stopPcmRecordingSilently()
    }

    // ==================== TTS ENGINE ====================
    private fun hasInstalledEnglishTts(): Boolean {
        if (!ttsReady) return false
        if (offlineEnglishVoices.isNotEmpty()) return true
        val totalVoices = try { tts?.voices?.size ?: 0 } catch (_: Exception) { 0 }
        if (totalVoices > 0) return false
        val usAvail = try { tts?.isLanguageAvailable(Locale.US) ?: TextToSpeech.LANG_NOT_SUPPORTED } catch (_: Exception) { TextToSpeech.LANG_NOT_SUPPORTED }
        return usAvail >= TextToSpeech.LANG_AVAILABLE
    }

    private fun showMissingEnglishTtsDialog(reasonMsg: String? = null) {
        if (isDestroyed || isFinishing) return
        if (activeMissingTtsDialog?.isShowing == true) return
        val t = uiTheme
        val bodyText = reasonMsg ?: (
            "원어민 발음 재생과 말하기 연습을 위해 기기에 영어(미국) 오프라인 TTS 음성이 필요합니다.\n\n" +
                "[지금 설치하기]를 눌러 영어(미국) 음성을 받은 뒤 뒤로가기를 누르면 자동으로 적용됩니다."
            )
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(12), dp(20), dp(8))
        }
        box.addView(TextView(this).apply {
            text = bodyText; setTextColor(t.textPrimary); textSize = 13.5f; setLineSpacing(0f, 1.32f)
        })
        box.addView(spaceV(14))
        val subBtnRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        subBtnRow.addView(makeTonalBtn("설치 완료 · 다시 확인", 1.15f) {
            activeMissingTtsDialog?.dismiss()
            reinitializeTts(notifyUser = true)
        })
        subBtnRow.addView(space(8))
        subBtnRow.addView(makeTonalBtn("TTS 엔진 설정", 0.95f) {
            activeMissingTtsDialog?.dismiss()
            openDeviceTtsSettings()
        })
        box.addView(subBtnRow)

        activeMissingTtsDialog = dialogBuilder()
            .setTitle("영어 음성 데이터 설치 필요")
            .setView(box)
            .setPositiveButton("지금 설치하기") { _, _ -> openDeviceTtsInstallData() }
            .setNegativeButton("나중에", null)
            .setOnDismissListener { activeMissingTtsDialog = null }
            .show()
    }

    private fun ensureEnglishTtsReadyOrPrompt(): Boolean {
        if (hasInstalledEnglishTts()) return true
        if (ttsInitializing) {
            Toast.makeText(this, "음성 엔진 준비 중입니다. 잠시 후 다시 눌러 주세요.", Toast.LENGTH_SHORT).show()
            return false
        }
        showMissingEnglishTtsDialog()
        return false
    }

    private fun handleTtsInitialized(status: Int, gen: Int) {
        ttsInitializing = false
        if (status != TextToSpeech.SUCCESS) {
            ttsReady = false; pendingPartnerSpeak = false
            offlineEnglishVoices = emptyList(); offlineVoiceById = emptyMap()
            if (currentScreen == AppScreen.PRACTICE) renderPractice()
            activeVoicePickerRefresh?.invoke(); activeSettingsVoiceRefresh?.invoke()
            notifyTtsReloadResult = false
            showMissingEnglishTtsDialog(
                "기기에서 TTS 음성 엔진을 시작할 수 없습니다.\n[TTS 엔진 설정]에서 Google 또는 Samsung TTS를 선택한 뒤 영어(미국) 음성을 설치해 주세요."
            )
            return
        }

        // 언어 먼저 바인딩 후 음성 테이블 조회 (일부 Samsung/Google TTS 엔진에서 초기 voices 빈 목록 방지)
        val usRes = tts?.setLanguage(Locale.US) ?: TextToSpeech.LANG_NOT_SUPPORTED
        var langOk = (usRes != TextToSpeech.LANG_MISSING_DATA && usRes != TextToSpeech.LANG_NOT_SUPPORTED)
        resolveGenderVoices()
        if (!langOk) {
            val altLocale = offlineEnglishVoices.firstOrNull()?.voice?.locale ?: Locale.ENGLISH
            val altRes = tts?.setLanguage(altLocale) ?: TextToSpeech.LANG_NOT_SUPPORTED
            langOk = (altRes != TextToSpeech.LANG_MISSING_DATA && altRes != TextToSpeech.LANG_NOT_SUPPORTED)
        }
        ttsReady = langOk || offlineEnglishVoices.isNotEmpty()

        if (currentScreen == AppScreen.PRACTICE) renderPractice()
        activeVoicePickerRefresh?.invoke(); activeSettingsVoiceRefresh?.invoke()

        val wasReload = notifyTtsReloadResult
        notifyTtsReloadResult = false

        var autoStartPartnerAfterReload = false
        if (hasInstalledEnglishTts()) {
            // 영어 음성이 설치되어 있으면 팝업 없이 바로 정상 동작!
            ttsReloadRetryPending = false
            try { activeMissingTtsDialog?.dismiss() } catch (_: Exception) {}
            activeMissingTtsDialog = null
            if (wasReload) {
                val cntInfo = if (offlineEnglishVoices.isNotEmpty()) " (${offlineEnglishVoices.size}개)" else ""
                Toast.makeText(this, "영어 음성 준비 완료$cntInfo · 바로 연습할 수 있습니다.", Toast.LENGTH_SHORT).show()
                if (currentScreen == AppScreen.PRACTICE && isTikiTakaActiveContext()) {
                    autoStartPartnerAfterReload = true
                }
            }
        } else if (wasReload && ttsReloadRetryPending) {
            // 방금 설치 화면에서 돌아온 직후 엔진이 새 음성 팩을 반영 중일 수 있어 1.5초 후 1회 자동 재확인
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
            // 영어 오프라인 음성이 없으면 설치 화면으로 안내 후 복귀 시 자동 적용
            showMissingEnglishTtsDialog()
        }

        tts?.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
            override fun onStart(utteranceId: String?) {}
            override fun onDone(utteranceId: String?) {
                handler.post {
                    if (isDestroyed || isFinishing || gen != ttsGeneration) return@post
                    onUnifiedTtsDone(utteranceId)
                }
            }
            private fun handleUtteranceError(utteranceId: String?) {
                handler.post {
                    if (isDestroyed || isFinishing || gen != ttsGeneration) return@post
                    onUnifiedTtsError(utteranceId)
                }
            }
            @Deprecated("Deprecated in Java")
            override fun onError(utteranceId: String?) { handleUtteranceError(utteranceId) }
            override fun onError(utteranceId: String?, errorCode: Int) { handleUtteranceError(utteranceId) }
            override fun onStop(utteranceId: String?, interrupted: Boolean) {
                handler.post {
                    if (isDestroyed || isFinishing || gen != ttsGeneration) return@post
                    onUnifiedTtsStopped(utteranceId)
                }
            }
        })

        val shouldTriggerPartner = pendingPartnerSpeak || autoStartPartnerAfterReload
        pendingPartnerSpeak = false
        if (shouldTriggerPartner && hasInstalledEnglishTts() && currentScreen == AppScreen.PRACTICE) startCurrentTikiTakaTurnIfPartner()
    }

    private fun normalizeCountryCode(locale: Locale?): String = when (locale?.country?.uppercase(Locale.US).orEmpty()) {
        "US", "USA" -> "US"
        "GB", "GBR", "UK" -> "GB"
        "AU", "AUS" -> "AU"
        "CA", "CAN" -> "CA"
        "IN", "IND" -> "IN"
        "IE", "IRL" -> "IE"
        "NZ", "NZL" -> "NZ"
        "SG", "SGP" -> "SG"
        "ZA", "ZAF" -> "ZA"
        "PH", "PHL" -> "PH"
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
                .thenByDescending { it.quality }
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
            builtOptions.add(OfflineVoiceOption(v.name, finalLabel, locTag, v))
            byId[v.name] = v
        }
        offlineEnglishVoices = builtOptions
        offlineVoiceById = byId

        val offlineUs = sortedOffline.filter { normalizeCountryCode(it.locale) == "US" }
        // 미국 영어 음성이 1개라도 있으면 미국 여성/남성은 미국 음성만 사용 (인도·영국 억양 혼입 방지)
        val pool = if (offlineUs.isNotEmpty()) offlineUs else sortedOffline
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
        val hasTwoVoices = (femaleVoice != null && maleVoice != null && femaleVoice?.name != maleVoice?.name)
        val pitch = if (hasDistinctGenderVoices || hasTwoVoices) 1.0f else (if (effectiveSlot == VOICE_FEMALE) 1.06f else 0.90f)
        tts?.setPitch(pitch); tts?.setSpeechRate(rate)
    }

    private fun resolveManagedUtteranceBase(utteranceId: String?): String? {
        if (utteranceId == null) return null
        if (utteranceId.startsWith("SINGLE_WORD_1X:") || utteranceId == "SYNTH_REF") return utteranceId
        val sep = utteranceId.lastIndexOf(':')
        if (sep > 0) {
            val gen = utteranceId.substring(sep + 1).toIntOrNull() ?: return null
            if (gen != ttsUtteranceGen.get()) return null
            return utteranceId.substring(0, sep)
        }
        return utteranceId
    }

    private fun onUnifiedTtsDone(utteranceId: String?) {
        val baseId = resolveManagedUtteranceBase(utteranceId) ?: return
        when (baseId) {
            "LISTEN_ALL_ITEM" -> {
                if (isListenAll) {
                    val list = getActiveList()
                    if (list.isEmpty()) { stopAutoLoops(); return }
                    val curItem = list.getOrNull(currentIndex)
                    val nextIdx = currentIndex + 1
                    if (nextIdx >= list.size && !listenAllLoop) {
                        isListenAll = false
                        listenAllRunnable = null
                        currentIndex = 0
                        savePrefs()
                        if (currentScreen == AppScreen.FOCUS_LIST) renderFocusList()
                        else if (currentScreen == AppScreen.PRACTICE) renderPractice()
                        Toast.makeText(this, "전체 듣기를 완료했습니다.", Toast.LENGTH_SHORT).show()
                        return
                    }
                    val targetIdx = if (nextIdx < list.size) nextIdx else 0
                    val nextItem = list.getOrNull(targetIdx)
                    // Partner→Me reply: crisp 650ms beat; Me→next Partner exchange: natural 1.0s breath
                    val pauseMs = if (curItem != null && nextItem != null && !isAiPartnerTurn(curItem) && isAiPartnerTurn(nextItem)) 1000L else 650L
                    val expectedGen = ttsUtteranceGen.get()
                    val nextTask = Runnable {
                        listenAllRunnable = null
                        if (!isListenAll || expectedGen != ttsUtteranceGen.get() || isDestroyed || isFinishing) return@Runnable
                        val curList = getActiveList()
                        if (curList.isEmpty()) { stopAutoLoops(); return@Runnable }
                        currentIndex = if (currentIndex + 1 < curList.size) currentIndex + 1 else 0
                        resetFeedbackPanels()
                        if (currentScreen == AppScreen.FOCUS_LIST) renderFocusList()
                        else if (currentScreen == AppScreen.PRACTICE) renderPractice()
                        speakCurrent("LISTEN_ALL_ITEM")
                    }
                    listenAllRunnable = nextTask
                    handler.postDelayed(nextTask, pauseMs)
                }
            }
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
                    val expectedGen = ttsUtteranceGen.get()
                    val nextTask = Runnable {
                        if (isHandsFree && expectedGen == ttsUtteranceGen.get() && !isDestroyed && !isFinishing) {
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
            "TIKITAKA_PARTNER" -> {
                isPartnerSpeaking = false
                if (isTikiTakaActiveContext()) {
                    val list = getActiveList()
                    val cur = list.getOrNull(currentIndex)
                    val next = list.getOrNull(currentIndex + 1)
                    if (cur != null && next != null && next.env == cur.env && next.category == cur.category) {
                        currentIndex += 1; revealTemp = false; saveCurrentResumePosition(false); renderPractice()
                        if (isAiPartnerTurn(next)) {
                            startCurrentTikiTakaTurnIfPartner()
                        } else if (scoreCheckEnabled && autoMicAfterPartner && sttInputMode != STT_MODE_PTT && hasMicPermission()) {
                            val micTask = Runnable {
                                if (currentScreen == AppScreen.PRACTICE && isTikiTakaActiveContext() && !isSttListening && !isRecording) startSttSession(false)
                            }
                            autoMicRunnable = micTask
                            handler.postDelayed(micTask, 450L)
                        }
                    } else {
                        dialogueFinishedFlag = true; saveCurrentResumePosition(true); renderPractice()
                    }
                } else renderPractice()
            }
            "AB_COMPARE" -> {
                val savedAbItem = abCompareTargetItem
                abCompareTargetItem = null
                val delayedPlay = Runnable { playMyRecording(explicitTarget = savedAbItem) }
                abCompareRunnable = delayedPlay; handler.postDelayed(delayedPlay, 350L)
            }
            "SYNTH_REF" -> {
                synthTimeoutRunnable?.let { handler.removeCallbacks(it) }; synthTimeoutRunnable = null
                runPitchAnalysisInBackground()
            }
            else -> {
                if (baseId.startsWith("SINGLE_WORD_1X:")) {
                    val doneGen = baseId.removePrefix("SINGLE_WORD_1X:").toIntOrNull()
                    if (doneGen != null && doneGen == wordBadgeGen.get()) {
                        hideWordBadgeAfter(250L, doneGen)
                    }
                }
            }
        }
    }

    private fun onUnifiedTtsError(utteranceId: String?) {
        val baseId = resolveManagedUtteranceBase(utteranceId) ?: return
        when (baseId) {
            "TIKITAKA_PARTNER" -> { isPartnerSpeaking = false; renderPractice() }
            "LISTEN_ALL_ITEM", "SHADOW_ITEM", "HANDSFREE_ITEM" -> {
                stopAutoLoops()
                Toast.makeText(this@MainActivity, "음성 재생 오류로 자동 반복을 중지했습니다.", Toast.LENGTH_SHORT).show()
            }
            "SYNTH_REF" -> { synthTimeoutRunnable?.let { handler.removeCallbacks(it) }; synthTimeoutRunnable = null; runPitchAnalysisInBackground() }
            else -> {
                if (baseId.startsWith("SINGLE_WORD_1X:")) {
                    val errGen = baseId.removePrefix("SINGLE_WORD_1X:").toIntOrNull()
                    if (errGen != null && errGen == wordBadgeGen.get()) {
                        hideWordBadge()
                    }
                }
            }
        }
    }

    private fun onUnifiedTtsStopped(utteranceId: String?) {
        val baseId = resolveManagedUtteranceBase(utteranceId) ?: return
        when {
            baseId == "TIKITAKA_PARTNER" -> {
                if (isPartnerSpeaking) {
                    isPartnerSpeaking = false
                    if (currentScreen == AppScreen.PRACTICE) renderPractice()
                }
            }
            baseId.startsWith("SINGLE_WORD_1X:") -> {
                val stoppedGen = baseId.removePrefix("SINGLE_WORD_1X:").toIntOrNull()
                if (stoppedGen != null && stoppedGen == wordBadgeGen.get()) {
                    hideWordBadge()
                }
            }
        }
    }

    // Pronounceable engineering acronyms read naturally instead of spelled letter-by-letter
    private fun prepareTextForTts(raw: String): String {
        var s = raw
        val wordMap = mapOf(
            "TARA" to "Tara",
            "HARA" to "Hara",
            "ASPICE" to "A-spice",
            "AUTOSAR" to "Auto-sar",
            "S/W" to "software",
            "H/W" to "hardware",
            "ISO/SAE" to "ISO SAE",
            "Q&A" to "Q and A",
            "M&M" to "M and M"
        )
        for ((k, v) in wordMap) {
            s = Regex("\\b${Regex.escape(k)}\\b", RegexOption.IGNORE_CASE).replace(s, v)
        }
        return s
    }

    private fun speakTextUnified(text: String, slot: Int, rate: Float, utteranceId: String): Boolean {
        if (text.isBlank()) return false
        if (!ensureEnglishTtsReadyOrPrompt()) return false
        applyVoiceSlot(slot, rate)
        val ttsText = prepareTextForTts(text)
        val isManaged = utteranceId in setOf("LISTEN_ALL_ITEM", "SHADOW_ITEM", "HANDSFREE_ITEM", "TIKITAKA_PARTNER", "AB_COMPARE")
        val taggedId = if (isManaged) "$utteranceId:${ttsUtteranceGen.incrementAndGet()}" else utteranceId
        val res = tts?.speak(ttsText, TextToSpeech.QUEUE_FLUSH, null, taggedId) ?: TextToSpeech.ERROR
        if (res != TextToSpeech.SUCCESS) {
            onUnifiedTtsError(taggedId)
            Toast.makeText(this, "음성 재생에 실패했습니다. 기기 TTS 설정을 확인해 주세요.", Toast.LENGTH_SHORT).show()
            return false
        }
        return true
    }

    private fun speakPreview(slot: Int, sampleText: String) {
        stopAllAudio(false)
        speakTextUnified(sampleText, slot, speechRate, "VOICE_PREVIEW")
    }

    private fun configureVoiceForItem(item: DialogueItem, overrideRate: Float? = null) {
        applyVoiceSlot(if (isAiPartnerTurn(item)) effectivePartnerVoiceSlot() else effectiveExampleVoiceSlot(), overrideRate ?: speechRate)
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
        if (!ensureEnglishTtsReadyOrPrompt()) {
            if (isPartnerSpeaking || isListenAll || isShadowing || isHandsFree) {
                isPartnerSpeaking = false; isListenAll = false; isShadowing = false; isHandsFree = false
                if (currentScreen == AppScreen.PRACTICE) renderPractice()
                else if (currentScreen == AppScreen.FOCUS_LIST) renderFocusList()
            }
            return
        }
        if (dialogueFinishedFlag && utteranceId == "SINGLE_ITEM") { Toast.makeText(this, "이 상황 대화가 완료되었습니다.", Toast.LENGTH_SHORT).show(); return }
        val useDirectIndex = utteranceId == "TIKITAKA_PARTNER" || utteranceId == "LISTEN_ALL_ITEM" || utteranceId == "SHADOW_ITEM" || utteranceId == "HANDSFREE_ITEM"
        val item = (if (useDirectIndex) getActiveList().getOrNull(currentIndex) else getActivePracticeTargetItem()) ?: return
        val slot = if (isAiPartnerTurn(item)) effectivePartnerVoiceSlot() else effectiveExampleVoiceSlot()
        if (!speakTextUnified(item.en, slot, speechRate, utteranceId)) {
            isPartnerSpeaking = false; isListenAll = false; isShadowing = false; isHandsFree = false
            if (currentScreen == AppScreen.PRACTICE) renderPractice()
            else if (currentScreen == AppScreen.FOCUS_LIST) renderFocusList()
        }
    }

    private fun startListenAll(fromStart: Boolean = false) {
        val list = getActiveList()
        if (list.isEmpty() || !ensureEnglishTtsReadyOrPrompt()) return
        val wasFinished = dialogueFinishedFlag
        stopAllAudio(false)
        resetFeedbackPanels()
        dialogueFinishedFlag = false
        if (fromStart || wasFinished || currentIndex !in list.indices || (list.size > 1 && currentIndex >= list.lastIndex)) currentIndex = 0
        isListenAll = true
        if (currentScreen == AppScreen.FOCUS_LIST) renderFocusList()
        else if (currentScreen == AppScreen.PRACTICE) renderPractice()
        speakCurrent("LISTEN_ALL_ITEM")
    }

    private fun startShadowing() {
        if (getActiveList().isEmpty() || !ensureEnglishTtsReadyOrPrompt()) return
        stopAllAudio(false); dialogueFinishedFlag = false; isShadowing = true
        renderPractice(); speakCurrent("SHADOW_ITEM")
    }

    private fun startHandsFree() {
        if (getActiveList().isEmpty() || !ensureEnglishTtsReadyOrPrompt()) return
        stopAllAudio(false); dialogueFinishedFlag = false; isHandsFree = true
        Toast.makeText(this, "핸즈프리 모드: 원음 후 따라 말할 시간을 자동으로 줍니다.", Toast.LENGTH_SHORT).show()
        renderPractice(); speakCurrent("HANDSFREE_ITEM")
    }

    private fun stopAutoLoops() {
        val wasRunning = isListenAll || isShadowing || isHandsFree
        ttsUtteranceGen.incrementAndGet()
        isListenAll = false; isShadowing = false; isHandsFree = false
        listenAllRunnable?.let { handler.removeCallbacks(it) }; listenAllRunnable = null
        handsFreeRunnable?.let { handler.removeCallbacks(it) }; handsFreeRunnable = null
        tts?.stop()
        if (wasRunning && !isDestroyed && !isFinishing) {
            if (currentScreen == AppScreen.PRACTICE) renderPractice()
            else if (currentScreen == AppScreen.FOCUS_LIST) renderFocusList()
        }
    }

    private fun startABCompare(preferResultItem: Boolean = false) {
        val targetItem = (if (preferResultItem) activeResultItem else null) ?: getActivePracticeTargetItem() ?: return
        if (!userWavFile.exists() || userWavFile.length() <= 44L || recordedItemKey != itemKey(targetItem)) {
            Toast.makeText(this, "먼저 현재 문장을 녹음해 주세요.", Toast.LENGTH_SHORT).show(); return
        }
        stopAllAudio(false)
        abCompareTargetItem = targetItem
        val slot = if (isAiPartnerTurn(targetItem)) effectivePartnerVoiceSlot() else effectiveExampleVoiceSlot()
        if (!speakTextUnified(targetItem.en, slot, speechRate, "AB_COMPARE")) {
            abCompareTargetItem = null
        }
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
            stopPcmRecordingSilently()
            Toast.makeText(this, "마이크 권한이 필요합니다.", Toast.LENGTH_SHORT).show()
        } catch (_: Exception) {
            stopPcmRecordingSilently()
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
        if (tts != null && hasInstalledEnglishTts()) {
            if (refWavFile.exists()) refWavFile.delete()
            configureVoiceForItem(item, overrideRate = 1.0f)
            val res = tts?.synthesizeToFile(prepareTextForTts(item.en), Bundle(), refWavFile, "SYNTH_REF")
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

    private fun playMyRecording(preferResultItem: Boolean = false, explicitTarget: DialogueItem? = null) {
        val targetItem = explicitTarget ?: (if (preferResultItem) activeResultItem else null) ?: getActivePracticeTargetItem()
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
        if (isPttHolding || isNeuralSttAnalyzing) return
        pttPressStartMs = System.currentTimeMillis()
        isPttHolding = true
        startSttSession(fromPtt = true)
    }

    private fun handlePttRelease() {
        if (!isPttHolding) return
        isPttHolding = false
        if (!isSttListening || isNeuralSttAnalyzing) { updatePracticeDockMicUi(); return }
        val heldMs = System.currentTimeMillis() - pttPressStartMs
        if (heldMs < 350L && (isNeuralSttRecording || (accumulatedTopChunks.isEmpty() && lastPartialText.isBlank()))) {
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
                override fun onReadyForSpeech(params: Bundle?) {
                    if (!isSttListening) return
                    updateLiveListeningBanner()
                }
                override fun onBeginningOfSpeech() {}
                override fun onRmsChanged(rmsdB: Float) {}
                override fun onBufferReceived(buffer: ByteArray?) {}
                override fun onEndOfSpeech() {
                    if (!isSttListening) return
                    if (sttFinishRequested || !isContinuousActive()) showResultSheet("채점 중", "발음을 분석하고 있습니다...", uiTheme.accentText, isTransient = true)
                }
                override fun onError(error: Int) {
                    if (error == SpeechRecognizer.ERROR_RECOGNIZER_BUSY) { try { speechRecognizer?.cancel() } catch (_: Exception) {} }
                    if (!isSttListening) return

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
                    if (!isSttListening) return
                    val candidates = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.filter { it.isNotBlank() }.orEmpty()

                    lastPartialText = ""
                    if (candidates.isNotEmpty()) {
                        accumulatedTopChunks.add(candidates.first())
                        accumulatedAllCandidates.addAll(candidates)
                    }
                    if (!isContinuousActive() || sttFinishRequested || !canContinueSttSession()) finalizeAccumulatedStt()
                    else { updateLiveListeningBanner(); scheduleNextSttSegment() }
                }

                override fun onPartialResults(partialResults: Bundle?) {
                    if (!isSttListening) return
                    val partial = partialResults?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull().orEmpty().trim()
                    if (partial.isBlank()) return
                    lastPartialText = partial
                    updateLiveListeningBanner()
                }
                override fun onEvent(eventType: Int, params: Bundle?) {}
            })
        }
    }

    private fun canContinueSttSession(): Boolean =
        sttSegmentCount < MAX_STT_SEGMENTS && (System.currentTimeMillis() - sttSessionStartMs) < MAX_STT_SESSION_MS

    private fun updateLiveListeningBanner() {
        // 말하는 동안 읽을 문장을 가리지 않도록 결과 시트는 숨기고 하단 1줄 자막으로만 표시
        if (resultCardVisible) {
            resultCardVisible = false
            isSttTransientBanner = false
            btnResultPause.visibility = View.GONE
            resultSheetCard.visibility = View.GONE
        }
        val combinedPreview = buildString {
            if (accumulatedTopChunks.isNotEmpty()) append(accumulatedTopChunks.joinToString(" "))
            if (lastPartialText.isNotBlank()) { if (isNotEmpty()) append(" "); append(lastPartialText) }
        }
        tvDockCaption.setTextColor(uiTheme.success)
        tvDockCaption.text = when {
            combinedPreview.isNotBlank() -> "듣는 중 · \"$combinedPreview\""
            sttInputMode == STT_MODE_PTT -> "듣는 중 · 손을 떼면 채점"
            sttInputMode == STT_MODE_MANUAL -> "듣는 중 · 다 말하면 [완료]를 누르세요"
            else -> "듣는 중 · 영어로 말씀해 주세요..."
        }
    }

    private fun startSttSession(fromPtt: Boolean) {
        if (!scoreCheckEnabled) { isPttHolding = false; return }
        if (!hasMicPermission()) {
            isPttHolding = false; pendingMicAction = "STT"
            micPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO); return
        }
        if (getActiveList().isEmpty()) { isPttHolding = false; return }
        if (isTikiTakaActiveContext() && dialogueFinishedFlag) { isPttHolding = false; Toast.makeText(this, "대화가 완료되었습니다. 카드를 탭해 처음부터 다시 시작하세요.", Toast.LENGTH_SHORT).show(); return }

        val useWhisperNow = isNeuralSttActive()
        if (!useWhisperNow && speechRecognizer == null) {
            initSpeechRecognizer()
            if (speechRecognizer == null) { isPttHolding = false; Toast.makeText(this, "음성인식 서비스를 사용할 수 없습니다.", Toast.LENGTH_LONG).show(); return }
        }

        val list = getActiveList()
        val cur = list.getOrNull(currentIndex)
        if (isTikiTakaActiveContext() && cur != null && isAiPartnerTurn(cur)) {
            val next = list.getOrNull(currentIndex + 1)
            if (next != null && next.env == cur.env && next.category == cur.category && !isAiPartnerTurn(next)) {
                currentIndex += 1
                saveCurrentResumePosition(false)
            } else {
                isPttHolding = false
                Toast.makeText(this, "상대방 마무리 대사입니다. 스피커를 눌러 들어보세요.", Toast.LENGTH_SHORT).show()
                return
            }
        }

        pendingPassAction = PASS_ACTION_NONE
        activeResultItem = null
        stopAllAudio(false)
        isPttHolding = fromPtt
        renderPractice()

        accumulatedTopChunks.clear(); accumulatedAllCandidates.clear(); lastPartialText = ""
        sttSessionStartMs = System.currentTimeMillis(); sttSegmentCount = 0; sttFinishRequested = false; isSttListening = true
        updatePracticeDockMicUi()
        updateLiveListeningBanner()
        if (useWhisperNow) {
            startLocalWhisperRecording()
        } else {
            launchSttSegment()
        }
    }

    private fun startLocalWhisperRecording() {
        val sampleRate = 16000
        val minBuf = AudioRecord.getMinBufferSize(sampleRate, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT).coerceAtLeast(4096)
        val recorder = createAudioRecorder(sampleRate, minBuf * 2)
        if (recorder == null) {
            isSttListening = false; isPttHolding = false; updatePracticeDockMicUi()
            showResultSheet("오디오 오류", "마이크 초기화에 실패했습니다. 잠시 후 다시 시도해 주세요.", uiTheme.danger)
            return
        }
        val gen = neuralSttGen.incrementAndGet()
        val autoVad = (sttInputMode == STT_MODE_AUTO)
        val targetItemKey = getActivePracticeTargetItem()?.let { itemKey(it) }
        neuralSttAudioRecord = recorder
        neuralSttStopAtMs = 0L
        isNeuralSttSession = true
        isNeuralSttRecording = true
        isNeuralSttAnalyzing = false

        try {
            recorder.startRecording()
        } catch (_: Exception) {
            try { recorder.release() } catch (_: Exception) {}
            neuralSttAudioRecord = null
            isNeuralSttSession = false; isNeuralSttRecording = false; isNeuralSttAnalyzing = false
            isSttListening = false; isPttHolding = false; updatePracticeDockMicUi()
            showResultSheet("마이크 오류", "마이크 녹음을 시작할 수 없습니다.", uiTheme.danger)
            return
        }

        neuralSttThread = Thread {
            // Smaller read chunks (~64ms) give snappy live meter & accurate tail capture
            val readChunkSamples = (minBuf / 2).coerceIn(1024, 2048)
            val shortBuf = ShortArray(readChunkSamples)
            val maxSamples = sampleRate * 28
            var pcmBuf = ShortArray(sampleRate * 8)
            var totalSamples = 0
            var noiseFloorRms = 0.008f
            var speechDetected = false
            var lastVoiceMs = System.currentTimeMillis()
            val startMs = lastVoiceMs
            var lastUiMeterMs = 0L

            try {
                while (isNeuralSttRecording && totalSamples < maxSamples) {
                    val stopAt = neuralSttStopAtMs
                    if (stopAt > 0L && System.currentTimeMillis() >= stopAt) {
                        isNeuralSttRecording = false
                        break
                    }
                    val read = try { recorder.read(shortBuf, 0, shortBuf.size) } catch (_: Exception) { -1 }
                    if (read <= 0) break
                    val toCopy = min(read, maxSamples - totalSamples)
                    if (totalSamples + toCopy > pcmBuf.size) {
                        val newCap = min(maxSamples, max(pcmBuf.size * 2, totalSamples + toCopy))
                        pcmBuf = pcmBuf.copyOf(newCap)
                    }
                    System.arraycopy(shortBuf, 0, pcmBuf, totalSamples, toCopy)

                    var sumSq = 0.0
                    for (i in 0 until toCopy) {
                        val f = shortBuf[i] / 32768.0
                        sumSq += f * f
                    }
                    totalSamples += toCopy

                    val rms = sqrt(sumSq / toCopy).toFloat()
                    val now = System.currentTimeMillis()
                    if (!speechDetected && (now - startMs) < 350L) {
                        noiseFloorRms = (noiseFloorRms * 0.7f + rms * 0.3f).coerceIn(0.002f, 0.030f)
                    } else if (rms < noiseFloorRms) {
                        noiseFloorRms = (noiseFloorRms * 0.85f + rms * 0.15f).coerceIn(0.002f, 0.030f)
                    }
                    val vadThresh = max(0.009f, noiseFloorRms * 2.2f)
                    if (rms > vadThresh) {
                        speechDetected = true
                        lastVoiceMs = now
                    }

                    if (neuralSttStopAtMs == 0L && now - lastUiMeterMs >= 100L) {
                        lastUiMeterMs = now
                        val bars = ((rms * 38f).toInt()).coerceIn(0, 5)
                        val meter = "▁▂▄▆█".take(bars.coerceAtLeast(1))
                        handler.post {
                            if (isSttListening && isNeuralSttRecording && !isNeuralSttAnalyzing && gen == neuralSttGen.get()) {
                                tvDockCaption.setTextColor(uiTheme.success)
                                tvDockCaption.text = when (sttInputMode) {
                                    STT_MODE_PTT -> "AI 듣는 중 $meter · 손을 떼면 채점"
                                    STT_MODE_MANUAL -> "AI 듣는 중 $meter · 다 말하면 [완료]"
                                    else -> if (speechDetected) "AI 듣는 중 $meter · 말 끝나면 자동 채점" else "AI 대기 중 · 영어로 말씀해 주세요..."
                                }
                            }
                        }
                    }
                    if (autoVad && neuralSttStopAtMs == 0L) {
                        if (speechDetected && (now - lastVoiceMs) >= 1650L) {
                            isNeuralSttRecording = false
                            break
                        }
                        if (!speechDetected && (now - startMs) >= 6500L) {
                            isNeuralSttRecording = false
                            break
                        }
                    }
                }
            } finally {
                isNeuralSttRecording = false
                neuralSttStopAtMs = 0L
                try { recorder.stop() } catch (_: Exception) {}
                try { recorder.release() } catch (_: Exception) {}
                if (neuralSttAudioRecord === recorder) neuralSttAudioRecord = null
            }

            if (gen != neuralSttGen.get() || isDestroyed || isFinishing) return@Thread

            if (totalSamples < sampleRate / 5) {
                handler.post {
                    if (gen != neuralSttGen.get() || isDestroyed || isFinishing) return@post
                    isNeuralSttSession = false; isNeuralSttAnalyzing = false
                    isSttListening = false; isPttHolding = false; sttFinishRequested = false
                    updatePracticeDockMicUi()
                    showResultSheet("음성 없음", "녹음이 너무 짧습니다. 문장을 끝까지 말씀해 보세요.", uiTheme.warning)
                }
                return@Thread
            }

            // 1) Skip initial 50ms screen-tap click on PTT + 1st-order High-Pass Filter (~82Hz) to kill DC & handling thumps
            val skipHead = if (sttInputMode == STT_MODE_PTT && totalSamples > sampleRate / 2) (sampleRate * 0.05f).toInt() else 0
            val cleanLen = (totalSamples - skipHead).coerceAtLeast(1)
            val rawFloats = FloatArray(cleanLen)
            var prevX = 0f
            var prevY = 0f
            val hpAlpha = 0.968f
            for (i in 0 until cleanLen) {
                val x = pcmBuf[skipHead + i] / 32768f
                val y = hpAlpha * (prevY + x - prevX)
                prevX = x
                prevY = y
                rawFloats[i] = y
            }

            // 2) Analyze 20ms frames for adaptive silence detection (protects soft voices & unvoiced consonants)
            val frameLen = 320
            val frameCount = (cleanLen / frameLen).coerceAtLeast(1)
            val frameRmsArr = FloatArray(frameCount)
            var maxFrameRms = 0f
            var maxAbsAll = 0f
            for (fIdx in 0 until frameCount) {
                val off = fIdx * frameLen
                val end = min(off + frameLen, cleanLen)
                var sq = 0.0
                for (k in off until end) {
                    val v = rawFloats[k]
                    val av = abs(v)
                    if (av > maxAbsAll) maxAbsAll = av
                    sq += v * v
                }
                val fRms = sqrt(sq / (end - off)).toFloat()
                frameRmsArr[fIdx] = fRms
                if (fRms > maxFrameRms) maxFrameRms = fRms
            }

            if (maxFrameRms < 0.0035f && maxAbsAll < 0.015f) {
                handler.post {
                    if (gen != neuralSttGen.get() || isDestroyed || isFinishing) return@post
                    isNeuralSttSession = false; isNeuralSttAnalyzing = false
                    isSttListening = false; isPttHolding = false; sttFinishRequested = false
                    updatePracticeDockMicUi()
                    showResultSheet("음성 없음", "인식된 음성이 없습니다. 마이크에 가까이 대고 다시 말씀해 보세요.", uiTheme.warning)
                }
                return@Thread
            }

            val sortedRms = frameRmsArr.copyOf().apply { sort() }
            val estNoiseFloor = sortedRms[(sortedRms.size * 0.20f).toInt().coerceIn(0, sortedRms.lastIndex)]
            val trimThresh = max(0.005f, max(estNoiseFloor * 1.8f, maxFrameRms * 0.08f))
            var firstActiveFrame = -1
            var lastActiveFrame = -1
            var activeRmsSum = 0.0
            var activeFrameCnt = 0
            for (fIdx in 0 until frameCount) {
                if (frameRmsArr[fIdx] >= trimThresh) {
                    if (firstActiveFrame < 0) firstActiveFrame = fIdx
                    lastActiveFrame = fIdx
                    activeRmsSum += frameRmsArr[fIdx]
                    activeFrameCnt++
                }
            }
            val padSamples = (sampleRate * 0.35f).toInt()
            val trimStart = if (firstActiveFrame >= 0) (firstActiveFrame * frameLen - padSamples).coerceAtLeast(0) else 0
            val trimEnd = if (lastActiveFrame >= firstActiveFrame && firstActiveFrame >= 0) {
                ((lastActiveFrame + 1) * frameLen + padSamples).coerceAtMost(cleanLen)
            } else cleanLen
            val outLen = (trimEnd - trimStart).coerceAtLeast(1)

            // 3) RMS-based normalization (target active RMS 0.14, bounded by peak 0.90 and max 4.5x gain to avoid noise hallucinations)
            var trimmedPeak = 0f
            for (i in trimStart until trimEnd) {
                val av = abs(rawFloats[i])
                if (av > trimmedPeak) trimmedPeak = av
            }
            val activeRms = if (activeFrameCnt > 0) (activeRmsSum / activeFrameCnt).toFloat() else maxFrameRms
            val rmsGain = if (activeRms > 0.004f) (0.14f / activeRms) else 1.0f
            val peakCap = if (trimmedPeak > 0.005f) (0.90f / trimmedPeak) else 1.0f
            val gain = min(rmsGain, peakCap).coerceIn(1.0f, 4.5f)
            val normFloats = FloatArray(outLen) { idx ->
                (rawFloats[trimStart + idx] * gain).coerceIn(-0.98f, 0.98f)
            }

            try {
                NeuralSpeechEngine.writeFloatSamplesToWav(normFloats, sampleRate, userWavFile)
                recordedItemKey = targetItemKey
            } catch (_: Exception) {}

            // 4) Pad 150ms leading + 350ms trailing silence for crisp Whisper decoding of short phrases
            val leadSil = (sampleRate * 0.15f).toInt()
            val tailSil = (sampleRate * 0.35f).toInt()
            val maxWhisperLen = sampleRate * 29
            val copyLen = min(normFloats.size, (maxWhisperLen - leadSil - tailSil).coerceAtLeast(1))
            val whisperInput = FloatArray(leadSil + copyLen + tailSil)
            System.arraycopy(normFloats, 0, whisperInput, leadSil, copyLen)

            isNeuralSttAnalyzing = true
            handler.post {
                if (gen != neuralSttGen.get() || isDestroyed || isFinishing) return@post
                isPttHolding = false
                updatePracticeDockMicUi()
            }

            neuralEngine.transcribeAsync(whisperInput, sampleRate) { transcript ->
                handler.post {
                    if (gen != neuralSttGen.get() || isDestroyed || isFinishing) return@post
                    isNeuralSttSession = false; isNeuralSttAnalyzing = false
                    isSttListening = false; isPttHolding = false; sttFinishRequested = false
                    updatePracticeDockMicUi()
                    if (transcript.isBlank()) {
                        showResultSheet("음성 없음", "음성이 뚜렷하게 인식되지 않았습니다. 다시 말씀해 보세요.", uiTheme.warning)
                    } else {
                        evaluatePronunciation(listOf(transcript))
                    }
                }
            }
        }.apply { start() }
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
        if (isNeuralSttSession) {
            if (!isNeuralSttRecording || isNeuralSttAnalyzing) return // Already finishing/analyzing with Whisper
            sttFinishRequested = true; isPttHolding = false
            if (neuralSttStopAtMs == 0L) {
                // Capture 260ms tail audio so releasing the button never clips the last word
                neuralSttStopAtMs = System.currentTimeMillis() + 260L
            }
            isNeuralSttAnalyzing = true
            updatePracticeDockMicUi()
            return
        }
        sttFinishRequested = true; isPttHolding = false
        sttRestartRunnable?.let { handler.removeCallbacks(it) }; sttRestartRunnable = null
        updatePracticeDockMicUi()
        tvDockCaption.setTextColor(uiTheme.accentText)
        tvDockCaption.text = "채점 중 · 발음을 분석하고 있습니다..."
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
        val topNorm = expandAndNormalize(topSpoken)
        val topWords = buildExpandedTokenSet(topNorm)
        val topAcronyms = buildProjectedAcronymSet(topNorm)
        val allCandidateNorms = candidates.map { expandAndNormalize(it) }
        val allCandidateWords = allCandidateNorms.flatMap { buildExpandedTokenSet(it) }.toSet()
        val allCandidateAcronyms = allCandidateNorms.flatMap { buildProjectedAcronymSet(it) }.toSet()

        val targetTokens = item.en.trim().split(Regex("\\s+")).filter { it.isNotBlank() }
        val builder = SpannableStringBuilder()
        var weightedScore = 0.0; var greenCount = 0; var yellowCount = 0; var skipCount = 0
        val skippedWords = ArrayList<String>()
        val customSkipSet = parseCustomSkipWordSet()
        val isPartner = isAiPartnerTurn(item)
        val wordGrades = ArrayList<WordGradeItem>(targetTokens.size)

        targetTokens.forEachIndexed { idx, token ->
            val isExcluded = shouldExcludeFromGrading(token, customSkipSet)
            val isAcronymTok = isAcronymOrCodeToken(token)
            val normParts = expandAndNormalize(token).split(Regex("\\s+")).filter { it.isNotBlank() }
            val normJoined = if (normParts.size >= 2) normParts.joinToString("") else ""
            val rawAlnum = token.lowercase(Locale.US).replace(Regex("[^a-z0-9]"), "")
            val effectiveTop = if (isAcronymTok) (topWords + topAcronyms) else topWords
            val effectiveAll = if (isAcronymTok) (allCandidateWords + allCandidateAcronyms) else allCandidateWords
            val tier = if (isExcluded) {
                -1
            } else {
                when {
                    normParts.isEmpty() -> 2
                    normParts.all { it in effectiveTop } -> 2
                    normJoined.isNotEmpty() && normJoined in effectiveTop -> 2
                    isAcronymTok && rawAlnum.length >= 2 && rawAlnum in effectiveTop -> 2
                    normParts.all { it in effectiveAll } -> 1
                    normJoined.isNotEmpty() && normJoined in effectiveAll -> 1
                    isAcronymTok && rawAlnum.length >= 2 && rawAlnum in effectiveAll -> 1
                    normParts.any { p -> isPhoneticallyClose(p, effectiveAll) } -> 1
                    normJoined.isNotEmpty() && isPhoneticallyClose(normJoined, effectiveAll) -> 1
                    else -> 0
                }
            }
            val cleanWord = token.replace('’', '\'').trim { !it.isLetterOrDigit() && it != '\'' && it != '-' && it != '/' && it != '&' }.trim('/', '&', '-')
            when (tier) {
                2 -> { greenCount++; weightedScore += 1.0 }
                1 -> { yellowCount++; weightedScore += 0.65 }
                -1 -> { skipCount++; skippedWords.add(cleanWord.ifBlank { token }) }
            }
            val start = builder.length
            builder.append(token)
            val color = when (tier) { 2 -> t.wordGreen; 1 -> t.wordYellow; -1 -> t.textTertiary; else -> t.wordRed }
            wordGrades.add(WordGradeItem(token, tier, cleanWord))
            val clickSpan = object : ClickableSpan() {
                override fun onClick(widget: View) {
                    pauseTikiTakaAutoAdvance()
                    speakSingleWordAt1x(cleanWord, usePartnerVoice = isPartner)
                }
                override fun updateDrawState(ds: TextPaint) { ds.color = color; ds.isUnderlineText = false }
            }
            builder.setSpan(clickSpan, start, builder.length, Spannable.SPAN_EXCLUSIVE_EXCLUSIVE)
            builder.setSpan(ForegroundColorSpan(color), start, builder.length, Spannable.SPAN_EXCLUSIVE_EXCLUSIVE)
            if (idx < targetTokens.lastIndex) builder.append(" ")
        }
        if (skippedWords.isNotEmpty()) {
            val noteStart = builder.length
            builder.append("\n※ 제외(${skippedWords.joinToString(", ")}): 약자·코드 채점 제외")
            builder.setSpan(ForegroundColorSpan(t.textTertiary), noteStart, builder.length, Spannable.SPAN_EXCLUSIVE_EXCLUSIVE)
        }

        val gradedCount = (targetTokens.size - skipCount).coerceAtLeast(0)
        val score = if (gradedCount > 0) ((weightedScore / gradedCount) * 100.0).toInt().coerceIn(0, 100) else 100
        val passScore = tikiTakaPassThreshold
        val key = itemKey(item)
        val clearedWeakItem = weakOnly && score >= passScore && key in weakSet
        if (score < passScore) weakSet.add(key) else { weakSet.remove(key); completedSet.add(key) }
        bestScores[key] = max(bestScores[key] ?: 0, score)

        val savedRec = SavedGradeResult(score, topSpoken, wordGrades, isPartner, System.currentTimeMillis())
        lastResults[key] = savedRec
        lastGradedRecord = GradedRecordRef(key, item.env, item.category, savedRec)

        updateDailyStatsData(); todayPracticeCount++; todayScoreSum += score
        saveCurrentResumePosition(false)
        savePrefs()
        val updatedList = getActiveList()
        if (updatedList.isNotEmpty() && currentIndex !in updatedList.indices) {
            currentIndex = updatedList.lastIndex
        }
        renderPractice()

        val headerText: String
        val headerColor: Int
        var willAutoAdvance = false
        var passAction = PASS_ACTION_NONE
        val skipPart = if (skipCount > 0) " · 제외 $skipCount" else ""
        val skipParen = if (skipCount > 0) " (제외 $skipCount)" else ""
        if (isTikiTakaActiveContext()) {
            val list = getActiveList()
            val next = list.getOrNull(currentIndex + 1)
            val hasNext = next != null && next.env == item.env && next.category == item.category
            if (score >= passScore) {
                if (hasNext) {
                    passAction = PASS_ACTION_NEXT_TURN
                    if (tikiTakaAutoAdvance) {
                        scheduleTikiTakaNextTurn()
                        willAutoAdvance = true
                        headerText = "완료 ✓ · ${score}%$skipParen · 잠시 후 자동 이동"
                    } else {
                        headerText = "완료 ✓ · ${score}%$skipParen · 확인 후 탭하여 이동"
                    }
                } else {
                    if (tikiTakaAutoAdvance) {
                        dialogueFinishedFlag = true; saveCurrentResumePosition(true); renderPractice()
                        headerText = "대화 완료 · ${score}%$skipParen ✓"
                    } else {
                        passAction = PASS_ACTION_FINISH_DIALOGUE
                        headerText = "대화 완료 · ${score}%$skipParen ✓ · 탭하여 마무리"
                    }
                }
                headerColor = t.success
            } else {
                headerText = "다시 도전 · ${score}% (기준 ${passScore}%$skipPart)"
                headerColor = t.warning
            }
        } else {
            val yellowPart = if (yellowCount > 0) " · 주의 $yellowCount" else ""
            val prefix = if (clearedWeakItem) "약점 해결 · " else if (score >= passScore) "완료 ✓ · " else ""
            headerText = "${prefix}정확도 ${score}% (정확 $greenCount$yellowPart$skipPart / $gradedCount)"
            headerColor = if (score >= passScore) t.success else t.warning
            if (score >= passScore && !clearedWeakItem && currentIndex < updatedList.lastIndex) {
                passAction = PASS_ACTION_NEXT_FOCUS
            }
        }

        val out = SpannableStringBuilder("인식: \"$topSpoken\"\n")
        out.append(builder)
        showResultSheet(headerText, out, headerColor, isTransient = false, showPause = willAutoAdvance, passAction = passAction, sourceItem = item)
    }

    private fun scheduleTikiTakaNextTurn() {
        tikiTakaAdvanceRunnable?.let { handler.removeCallbacks(it) }
        val task = Runnable {
            tikiTakaAdvanceRunnable = null
            if (currentScreen != AppScreen.PRACTICE || !isTikiTakaActiveContext()) return@Runnable
            if (pendingPassAction == PASS_ACTION_NEXT_TURN) {
                executePendingPassAction()
            }
        }
        tikiTakaAdvanceRunnable = task; handler.postDelayed(task, 3000L)
    }

    private val homophoneLookup: Map<String, Set<String>> by lazy {
        val groups = listOf(
            setOf("to", "too", "two"),
            setOf("there", "their", "theyre"),
            setOf("for", "four", "fore"),
            setOf("know", "no"),
            setOf("right", "write"),
            setOf("here", "hear"),
            setOf("one", "won"),
            setOf("our", "hour"),
            setOf("buy", "by", "bye"),
            setOf("see", "sea"),
            setOf("be", "bee"),
            setOf("in", "inn"),
            setOf("meet", "meat"),
            setOf("wait", "weight"),
            setOf("week", "weak"),
            setOf("break", "brake"),
            setOf("read", "red"),
            setOf("wear", "where"),
            setOf("weather", "whether"),
            setOf("peace", "piece"),
            setOf("son", "sun"),
            setOf("ate", "eight"),
            setOf("mail", "male"),
            setOf("made", "maid"),
            setOf("new", "knew"),
            setOf("not", "knot"),
            setOf("pair", "pear"),
            setOf("plain", "plane"),
            setOf("road", "rode"),
            setOf("role", "roll"),
            setOf("sale", "sail"),
            setOf("sent", "cent", "scent"),
            setOf("some", "sum"),
            setOf("steal", "steel"),
            setOf("tail", "tale"),
            setOf("whole", "hole"),
            setOf("than", "then"),
            setOf("aloud", "allowed"),
            setOf("board", "bored"),
            setOf("coarse", "course"),
            setOf("fair", "fare"),
            setOf("flower", "flour"),
            setOf("night", "knight"),
            setOf("pause", "paws"),
            setOf("rain", "reign"),
            setOf("scene", "seen"),
            setOf("sight", "site"),
            setOf("threw", "through"),
            setOf("waist", "waste"),
            setOf("way", "weigh"),
            setOf("check", "cheque"),
            setOf("would", "wood"),
            setOf("ok", "okay"),
            setOf("percent", "percentage"),
            setOf("color", "colour"),
            setOf("favor", "favour"),
            setOf("behavior", "behaviour"),
            setOf("center", "centre"),
            setOf("theater", "theatre"),
            setOf("canceled", "cancelled"),
            setOf("traveling", "travelling"),
            setOf("organize", "organise"),
            setOf("realize", "realise"),
            setOf("apologize", "apologise"),
            setOf("recognize", "recognise"),
            setOf("program", "programme"),
            setOf("license", "licence"),
            setOf("practice", "practise"),
            setOf("gray", "grey"),
            // 약자 ↔ 풀네임 및 자주 오인식되는 전문 약자 양방향 매칭
            setOf("sw", "software"),
            setOf("hw", "hardware"),
            setOf("ac", "airconditioning", "airconditioner"),
            setOf("bbq", "barbecue", "barbeque"),
            setOf("asil", "aseal", "acell", "aisle", "aysil"),
            setOf("hara", "horror", "harah"),
            setOf("tara", "terra", "terror"),
            setOf("aspice", "aspace"),
            setOf("hil", "hill"),
            setOf("hils", "hills"),
            setOf("ecu", "easyu", "isyu"),
            setOf("oem", "ohem", "om"),
            setOf("uds", "youds")
        )
        val map = HashMap<String, Set<String>>(200)
        for (g in groups) {
            for (w in g) map[w] = g
        }
        map
    }

    private val letterSpokenMap: Map<String, String> = mapOf(
        "a" to "a", "ay" to "a", "eh" to "a",
        "b" to "b", "be" to "b", "bee" to "b",
        "c" to "c", "see" to "c", "sea" to "c",
        "d" to "d", "dee" to "d",
        "e" to "e",
        "f" to "f", "ef" to "f",
        "g" to "g", "gee" to "g",
        "h" to "h", "aitch" to "h", "age" to "h",
        "i" to "i", "eye" to "i",
        "j" to "j", "jay" to "j",
        "k" to "k", "kay" to "k",
        "l" to "l", "el" to "l", "ell" to "l",
        "m" to "m", "em" to "m",
        "n" to "n", "en" to "n",
        "o" to "o", "oh" to "o",
        "p" to "p", "pea" to "p", "pee" to "p",
        "q" to "q", "cue" to "q", "queue" to "q",
        "r" to "r", "are" to "r",
        "s" to "s", "es" to "s",
        "t" to "t", "tea" to "t", "tee" to "t",
        "u" to "u", "you" to "u",
        "v" to "v", "vee" to "v",
        "w" to "w", "doubleyou" to "w", "doubleu" to "w",
        "x" to "x", "ex" to "x",
        "y" to "y", "why" to "y",
        "z" to "z", "zee" to "z", "zed" to "z"
    )

    private val digitSpokenMap: Map<String, String> = mapOf(
        "zero" to "0", "oh" to "0", "o" to "0", "0" to "0",
        "one" to "1", "1" to "1",
        "two" to "2", "to" to "2", "too" to "2", "2" to "2",
        "three" to "3", "3" to "3",
        "four" to "4", "for" to "4", "4" to "4",
        "five" to "5", "5" to "5",
        "six" to "6", "6" to "6",
        "seven" to "7", "7" to "7",
        "eight" to "8", "ate" to "8", "8" to "8",
        "nine" to "9", "9" to "9"
    )

    private val shoutedCommonWords: Set<String> = setOf(
        "OK", "OKAY", "YES", "NO", "GO", "HI", "BYE", "HEY", "MY", "WE", "ME", "US",
        "UP", "ON", "OFF", "IN", "OUT", "AT", "TO", "BY", "SO", "IF", "IS", "IT",
        "BE", "DO", "OR", "AS", "AN", "ALL", "NEW", "NOW", "NOT", "AND", "THE", "FOR"
    )

    // 일반 영단어(can, doors, outlook, abs 등)와 겹치지 않는 소문자 전문/고유 용어만 유지.
    // 대문자 약자(CAN, DOORS, ABS, ESC, USB, PDF 등)는 shouldExcludeFromGrading()의 대문자 판별에서 자동 제외됨.
    private val knownExcludedTerms: Set<String> = setOf(
        "tara", "hara", "asil", "aspice", "autosar", "fusa", "fmea", "fmeda",
        "sbom", "uds", "dtc", "crc", "ecu", "ecus", "oem", "oems", "hil", "hils",
        "csms", "jtag", "misra", "canfd", "secoc", "reqif", "bsw", "mcal", "rfq",
        "cve", "cves", "ctas", "adas", "obd", "rtos", "vcu", "tcu", "bms",
        "bev", "hev", "phev", "renesas", "infineon", "nxp", "stellantis", "mahindra",
        "hyundai", "kia", "mazda", "mitsubishi", "renault", "nissan", "bosch",
        "continental", "denso", "aptiv", "valeo", "jungbae", "polyspace",
        "simulink", "canoe", "dspace", "lauterbach", "jira", "sharepoint", "carplay"
    )

    private fun parseCustomSkipWordSet(): Set<String> {
        if (customSkipWordsRaw.isBlank()) return emptySet()
        return customSkipWordsRaw
            .split(',', ';', '\n')
            .map { it.trim().lowercase(Locale.US).replace(Regex("[^a-z0-9]"), "") }
            .filter { it.isNotBlank() }
            .toSet()
    }

    private fun shouldExcludeFromGrading(rawToken: String, customSkipSet: Set<String>): Boolean {
        if (!skipAcronymsInGrading) return false
        val core = rawToken.trim { it in ".,!?;:\"'()[]{}<>‘’“”" }
        if (core.isEmpty()) return false
        if ('—' in core || '–' in core) return false
        val base = Regex("['’]s$").replace(core, "")
        if (base.isEmpty()) return false
        val lowBase = base.lowercase(Locale.US).replace('’', '\'')
        val alnum = lowBase.replace(Regex("[^a-z0-9]"), "")
        if (alnum.isNotEmpty() && alnum in customSkipSet) return true
        if ('/' in base || '&' in base || '_' in base) return true
        if (alnum in knownExcludedTerms) return true
        val hasLetter = base.any { it.isLetter() }
        val hasDigit = base.any { it.isDigit() }
        if (hasLetter && hasDigit && !Regex("^\\d+(st|nd|rd|th)$").matches(lowBase)) return true
        if (hasDigit && !hasLetter && base.count { it.isDigit() } >= 4) return true
        val noPlural = if (base.endsWith("s") && base.length >= 3 && base.dropLast(1).any { it.isUpperCase() }) base.dropLast(1) else base
        val letters = noPlural.filter { it.isLetter() }
        if (letters.length >= 2 && letters.all { it.isUpperCase() } && letters !in shoutedCommonWords) return true
        if ('\'' !in base && '’' !in base && lowBase != "wi-fi" && base.length >= 3) {
            if (base.split('-').any { p -> p.length >= 2 && p.substring(1).any { it.isUpperCase() } }) return true
        }
        return false
    }

    private fun isAcronymOrCodeToken(rawToken: String): Boolean {
        val core = rawToken.trim { !it.isLetterOrDigit() && it != '/' }
        if (core.length < 2) return false
        val upperCount = core.count { it in 'A'..'Z' }
        val hasDigit = core.any { it in '0'..'9' }
        return upperCount >= 2 || hasDigit || '/' in core
    }

    private fun buildProjectedAcronymSet(normalized: String): Set<String> {
        val raw = normalized.split(Regex("\\s+")).filter { it.isNotBlank() }
        if (raw.isEmpty()) return emptySet()
        val out = HashSet<String>()

        // 1) 알파벳 스펠링 발음(예: "E see you" -> "ecu", "S double you" -> "sw") 조합
        val letters = ArrayList<String?>(raw.size)
        var i = 0
        while (i < raw.size) {
            val w = raw[i]
            if (w == "double" && i + 1 < raw.size && (raw[i + 1] == "you" || raw[i + 1] == "u")) {
                letters.add("w")
                i += 2
                continue
            }
            letters.add(letterSpokenMap[w])
            i++
        }
        for (start in letters.indices) {
            val first = letters[start] ?: continue
            val sb = StringBuilder(first)
            for (len in 2..6) {
                if (start + len <= letters.size) {
                    val nxt = letters[start + len - 1] ?: break
                    sb.append(nxt)
                    val joined = sb.toString()
                    out.add(joined)
                    homophoneLookup[joined]?.let { out.addAll(it) }
                } else break
            }
        }

        // 2) 표준 번호·코드 숫자 스펠링(예: "two six two six two" -> "26262") 조합
        val digits = ArrayList<String?>(raw.size)
        for (w in raw) {
            if (w.all { it.isDigit() }) {
                for (ch in w) digits.add(ch.toString())
            } else {
                digits.add(digitSpokenMap[w])
            }
        }
        for (start in digits.indices) {
            val first = digits[start] ?: continue
            val sb = StringBuilder(first)
            for (len in 2..7) {
                if (start + len <= digits.size) {
                    val nxt = digits[start + len - 1] ?: break
                    sb.append(nxt)
                    out.add(sb.toString())
                } else break
            }
        }
        return out
    }

    private fun buildExpandedTokenSet(normalized: String): Set<String> {
        val raw = normalized.split(Regex("\\s+")).filter { it.isNotBlank() }
        val out = raw.toMutableSet()
        for (i in raw.indices) {
            homophoneLookup[raw[i]]?.let { out.addAll(it) }
            val sb = StringBuilder(raw[i])
            for (len in 2..4) {
                if (i + len <= raw.size) {
                    sb.append(raw[i + len - 1])
                    val joined = sb.toString()
                    out.add(joined)
                    homophoneLookup[joined]?.let { out.addAll(it) }
                }
            }
        }
        return out
    }

    private fun isPhoneticallyClose(targetWord: String, spokenSet: Set<String>): Boolean {
        if (targetWord.length !in 3..40) return false
        val targetCons = consonantSkeleton(targetWord)
        val targetPhon = if (targetWord.length >= 4) phoneticKey(targetWord) else ""
        for (sw in spokenSet) {
            if (sw.length > 40 || abs(sw.length - targetWord.length) > 2) continue
            if (1f - (levenshtein(targetWord, sw) / max(targetWord.length, sw.length).toFloat()) >= 0.72f) return true
            if (targetCons.length >= 2 && targetCons == consonantSkeleton(sw)) return true
            if (targetPhon.length >= 3 && sw.length >= 4 && targetPhon == phoneticKey(sw)) return true
        }
        return false
    }

    private fun consonantSkeleton(w: String): String = w
        .replace("ph", "f")
        .replace("ck", "k")
        .replace("c", "k")
        .replace(Regex("[aeiouy]"), "")

    private fun phoneticKey(w: String): String {
        var s = w.lowercase(Locale.US)
            .replace("sch", "sk")
            .replace("ph", "f")
            .replace("ck", "k")
            .replace("qu", "k")
            .replace("gh", "")
            .replace("kn", "n")
            .replace("wr", "r")
            .replace("wh", "w")
            .replace("th", "t")
            .replace("sh", "s")
            .replace("ch", "s")
            .replace("dg", "j")
        val sb = StringBuilder(s.length)
        for (i in s.indices) {
            val mapped = when (s[i]) {
                'v', 'f', 'p' -> 'b'
                'd' -> 't'
                'z', 'j' -> 's'
                'c', 'g', 'q' -> 'k'
                'l' -> 'r'
                else -> s[i]
            }
            val isVowel = mapped in "aeiouy"
            if (isVowel) {
                if (i == 0) sb.append('a')
            } else {
                if (sb.isEmpty() || sb[sb.length - 1] != mapped) sb.append(mapped)
            }
        }
        return sb.toString()
    }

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
            "haven't" to "have not", "hasn't" to "has not", "hadn't" to "had not",
            "mustn't" to "must not", "mightn't" to "might not", "needn't" to "need not",
            "i'll" to "i will", "we'll" to "we will", "you'll" to "you will", "they'll" to "they will",
            "he'll" to "he will", "she'll" to "she will", "it'll" to "it will", "that'll" to "that will",
            "there'll" to "there will", "who'll" to "who will", "what'll" to "what will",
            "i've" to "i have", "we've" to "we have", "you've" to "you have", "they've" to "they have", "who've" to "who have",
            "i'd" to "i would", "you'd" to "you would", "he'd" to "he would", "she'd" to "she would",
            "we'd" to "we would", "they'd" to "they would", "it'd" to "it would", "who'd" to "who would",
            "when's" to "when is", "why's" to "why is", "how'd" to "how did", "what'd" to "what did",
            "could've" to "could have", "would've" to "would have", "should've" to "should have",
            "gonna" to "going to", "wanna" to "want to", "gotta" to "got to",
            "o'clock" to "oclock"
        )
        for ((k, v) in contractions) text = Regex("\\b${Regex.escape(k)}\\b").replace(text, v)
        val ordinals = mapOf(
            "1st" to "first", "2nd" to "second", "3rd" to "third", "4th" to "fourth", "5th" to "fifth", "6th" to "sixth",
            "7th" to "seventh", "8th" to "eighth", "9th" to "ninth", "10th" to "tenth", "11th" to "eleventh", "12th" to "twelfth"
        )
        for ((k, v) in ordinals) text = Regex("\\b${Regex.escape(k)}\\b").replace(text, v)
        val techAliases = mapOf(
            "s/w" to "sw", "h/w" to "hw",
            "iso/sae" to "iso sae", "bus-off" to "bus off", "carry-on" to "carry on",
            "kinda" to "kind of", "sorta" to "sort of", "outta" to "out of", "alright" to "all right"
        )
        for ((k, v) in techAliases) text = Regex("\\b${Regex.escape(k)}\\b").replace(text, v)
        text = text.replace("%", " percent ").replace("&", " and ")
        text = Regex("(\\d{1,2}):(\\d{2})").replace(text) { m ->
            val h = numberToWords(m.groupValues[1].toIntOrNull() ?: 0)
            val minVal = m.groupValues[2].toIntOrNull() ?: 0
            if (minVal == 0) h else "$h ${numberToWords(minVal)}"
        }
        text = Regex("\\$(\\d+)\\.(\\d{2})").replace(text) { m ->
            "${numberToWords(m.groupValues[1].toIntOrNull() ?: 0)} ${numberToWords(m.groupValues[2].toIntOrNull() ?: 0)}"
        }
        text = Regex("\\$(\\d+)").replace(text) { m ->
            "${numberToWords(m.groupValues[1].toIntOrNull() ?: 0)} dollars"
        }
        text = Regex("\\b\\d{1,3}\\b").replace(text) { m -> numberToWords(m.value.toIntOrNull() ?: 0) }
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
            n < 1000 -> { val h = "${ones[n / 100]} hundred"; val r = n % 100; if (r == 0) h else "$h ${numberToWords(r)}" }
            else -> n.toString()
        }
    }

    // ==================== CSV DATA MANAGEMENT ====================
    private class DirectTurnFields(
        val tvTitle: TextView,
        val btnRemove: TextView,
        val etPartnerKr: EditText,
        val etPartnerEn: EditText,
        val etMeKr: EditText,
        val etMeEn: EditText,
        val etTip: EditText
    )

    private fun showDirectAddDialogueDialog() {
        if (activeDirectAddDialog?.isShowing == true) return
        stopAllAudio(false)
        val t = uiTheme
        val todayTag = todayDateTag()
        // 내 자료 탭에서 새 대화를 만들 때는 항상 깔끔하게 개인연습 · 오늘 날짜 기본값 적용
        val defaultGroup = "개인연습"
        val defaultCat = todayTag

        fun makeStyledEt(
            hintStr: String,
            initVal: String = "",
            singleLineField: Boolean = false,
            capitalizeSentence: Boolean = false
        ): EditText = EditText(this).apply {
            hint = hintStr; setText(initVal)
            setTextColor(t.textPrimary); setHintTextColor(t.textTertiary); textSize = 13.5f
            setPadding(dp(11), dp(9), dp(11), dp(9))
            background = borderedBg(t.cardBg, t.divider, 10)
            inputType = if (capitalizeSentence) {
                InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
            } else {
                InputType.TYPE_CLASS_TEXT
            }
            imeOptions = EditorInfo.IME_ACTION_NEXT
            if (singleLineField) {
                isSingleLine = true
            } else {
                setHorizontallyScrolling(false)
                maxLines = 3
            }
        }

        val scroll = ScrollView(this)
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(18), dp(10), dp(18), dp(10))
        }
        scroll.addView(root)

        // 1. 공통 분류 입력 (대분류 · 소분류)
        root.addView(TextView(this).apply {
            text = "분류 설정"
            setTextColor(t.accentText); textSize = 12f; setTypeface(null, Typeface.BOLD)
            setPadding(dp(2), 0, 0, dp(6))
        })
        val etGroup = makeStyledEt("대분류 (예: 개인연습, 기능안전, 사이버보안)", defaultGroup, singleLineField = true)
        val etCat = makeStyledEt("소분류 (예: $todayTag, HARA·안전목표)", defaultCat, singleLineField = true)
        root.addView(etGroup); root.addView(spaceV(6)); root.addView(etCat)
        root.addView(spaceV(12))

        root.addView(TextView(this).apply {
            text = "상대방 말과 내 말을 한 세트로 입력하세요. 한쪽만 입력해도 저장됩니다."
            setTextColor(t.textSecondary); textSize = 11.5f; setPadding(dp(2), 0, 0, dp(8))
        })

        // 2. 동적 대화 턴 카드 컨테이너
        val turnsContainer = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val turnRows = mutableListOf<DirectTurnFields>()
        root.addView(turnsContainer)

        fun refreshTurnHeaders() {
            turnRows.forEachIndexed { idx, row ->
                row.tvTitle.text = "대화 ${idx + 1}"
                row.btnRemove.visibility = if (turnRows.size > 1) View.VISIBLE else View.GONE
            }
        }

        fun addTurnCard(focusNew: Boolean = false) {
            if (turnRows.size >= 20) {
                Toast.makeText(this, "한 번에 최대 20개 대화(40문장)까지 추가할 수 있습니다.", Toast.LENGTH_SHORT).show()
                return
            }
            val card = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(dp(12), dp(11), dp(12), dp(12))
                background = borderedBg(t.surfaceMuted, t.divider, 12)
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply { bottomMargin = dp(10) }
            }

            val headRow = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
            }
            val tvTitle = TextView(this).apply {
                setTextColor(t.textPrimary); textSize = 13.5f; setTypeface(null, Typeface.BOLD)
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            }
            val btnRemove = TextView(this).apply {
                text = "삭제"; setTextColor(t.danger); textSize = 12f; setTypeface(null, Typeface.BOLD)
                setPadding(dp(8), dp(2), dp(2), dp(2))
            }
            headRow.addView(tvTitle); headRow.addView(btnRemove)
            card.addView(headRow)
            card.addView(spaceV(8))

            // 상대방 (Partner) 입력 영역
            card.addView(TextView(this).apply {
                text = "상대방 말 (Partner)"
                setTextColor(t.textSecondary); textSize = 11.5f; setTypeface(null, Typeface.BOLD)
                setPadding(dp(2), 0, 0, dp(4))
            })
            val etPartnerKr = makeStyledEt("상대방 한글 (예: 어떻게 도와드릴까요?)")
            val etPartnerEn = makeStyledEt("상대방 영어 (예: How can I help you?)", capitalizeSentence = true)
            card.addView(etPartnerKr); card.addView(spaceV(5)); card.addView(etPartnerEn)
            card.addView(spaceV(10))

            // 내 말 (Me) 입력 영역
            card.addView(TextView(this).apply {
                text = "내 말 (Me)"
                setTextColor(t.accentText); textSize = 11.5f; setTypeface(null, Typeface.BOLD)
                setPadding(dp(2), 0, 0, dp(4))
            })
            val etMeKr = makeStyledEt("내 한글 (예: 아메리카노 한 잔 주세요.)")
            val etMeEn = makeStyledEt("내 영어 (예: I'd like an Americano, please.)", capitalizeSentence = true)
            val etTip = makeStyledEt("발음·표현 팁 (선택)")
            card.addView(etMeKr); card.addView(spaceV(5)); card.addView(etMeEn); card.addView(spaceV(5)); card.addView(etTip)

            val tf = DirectTurnFields(tvTitle, btnRemove, etPartnerKr, etPartnerEn, etMeKr, etMeEn, etTip)
            btnRemove.setOnClickListener {
                if (turnRows.size > 1) {
                    turnRows.remove(tf)
                    turnsContainer.removeView(card)
                    refreshTurnHeaders()
                }
            }
            turnRows.add(tf)
            turnsContainer.addView(card)
            refreshTurnHeaders()

            if (focusNew) {
                scroll.post {
                    scroll.smoothScrollTo(0, card.top)
                    etPartnerKr.requestFocus()
                }
            }
        }

        // 기본 1세트 생성
        addTurnCard(focusNew = false)

        // 3. 다음 대화 이어서 추가 버튼
        val btnAddNextTurn = Button(this).apply {
            text = "+ 다음 대화 추가"
            setTextColor(t.accentText); textSize = 13.5f; setTypeface(null, Typeface.BOLD); isAllCaps = false
            background = borderedBg(t.accentSoft, t.accent, 11)
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(44))
            setOnClickListener { addTurnCard(focusNew = true) }
        }
        root.addView(btnAddNextTurn)

        val dlg = dialogBuilder()
            .setTitle("대화 직접 추가")
            .setView(scroll)
            .setPositiveButton("저장", null)
            .setNegativeButton("취소", null)
            .setOnDismissListener { hideKeyboard(); activeDirectAddDialog = null }
            .create()
        // 바깥 영역 오터치로 작성 중인 대화가 날아가는 사고 방지
        dlg.setCanceledOnTouchOutside(false)

        activeDirectAddDialog = dlg
        dlg.show()

        // 유효성 검사 실패 시 창이 닫혀 입력 내용이 사라지지 않도록 커스텀 클릭 핸들러 연결
        dlg.getButton(AlertDialog.BUTTON_POSITIVE)?.setOnClickListener {
            val rawGrp = sanitizeTextField(etGroup.text.toString(), 60)
            val grp = if (rawGrp.isBlank() || rawGrp == ENV_CUSTOM || rawGrp == ENV_ALL) "개인연습" else rawGrp
            val rawCat = sanitizeTextField(etCat.text.toString(), 80)
            val cat = if (rawCat.isBlank() || rawCat == "전체") todayTag else rawCat
            val built = mutableListOf<DialogueItem>()

            for ((idx, row) in turnRows.withIndex()) {
                val pKr = sanitizeTextField(row.etPartnerKr.text.toString(), 500)
                val pEn = sanitizeTextField(row.etPartnerEn.text.toString(), 500)
                val mKr = sanitizeTextField(row.etMeKr.text.toString(), 500)
                val mEn = sanitizeTextField(row.etMeEn.text.toString(), 500)
                val tip = sanitizeTextField(row.etTip.text.toString(), 500)

                val pHasAny = pKr.isNotBlank() || pEn.isNotBlank()
                val mHasAny = mKr.isNotBlank() || mEn.isNotBlank()

                if (pHasAny && (pKr.isBlank() || pEn.isBlank())) {
                    Toast.makeText(this, "대화 ${idx + 1}의 상대방 한글과 영어를 모두 입력해 주세요.", Toast.LENGTH_SHORT).show()
                    if (pKr.isBlank()) row.etPartnerKr.requestFocus() else row.etPartnerEn.requestFocus()
                    return@setOnClickListener
                }
                if (mHasAny && (mKr.isBlank() || mEn.isBlank())) {
                    Toast.makeText(this, "대화 ${idx + 1}의 내 한글과 영어를 모두 입력해 주세요.", Toast.LENGTH_SHORT).show()
                    if (mKr.isBlank()) row.etMeKr.requestFocus() else row.etMeEn.requestFocus()
                    return@setOnClickListener
                }
                if (pHasAny) {
                    val pTip = if (!mHasAny) tip else ""
                    built.add(DialogueItem(grp, cat, "Partner", pKr, pEn, pTip, false))
                }
                if (mHasAny) {
                    built.add(DialogueItem(grp, cat, "Me", mKr, mEn, tip, false))
                }
            }

            if (built.isEmpty()) {
                Toast.makeText(this, "최소 1개 이상의 문장을 입력해 주세요.", Toast.LENGTH_SHORT).show()
                return@setOnClickListener
            }

            val remain = (MAX_CUSTOM_TOTAL_ROWS - customItems.size).coerceAtLeast(0)
            if (remain == 0) {
                Toast.makeText(this, "최대 ${MAX_CUSTOM_TOTAL_ROWS}문장까지 저장할 수 있습니다.", Toast.LENGTH_LONG).show()
                return@setOnClickListener
            }
            val toAdd = built.take(remain)
            val firstAdded = toAdd.first()
            customItems.addAll(toAdd)
            saveCustomDataToLocal()
            dlg.dismiss()

            val catList = customItems.filter { it.env == grp && it.category == cat }
            val firstNewIdx = catList.indexOfFirst { it === firstAdded }.coerceAtLeast(0)
            val launchTiki = customSetHasDialogue(grp, cat) && isTikiTakaMode
            enterCategory(isCustom = true, env = grp, category = cat, useTikiTaka = launchTiki, openFocusListFirst = !launchTiki, resumeIndex = firstNewIdx, silentResumeToast = true)
            val capSuffix = if (toAdd.size < built.size) " (최대 ${MAX_CUSTOM_TOTAL_ROWS}문장 제한)" else ""
            Toast.makeText(this, "${toAdd.size}개 문장 저장 완료 ($grp · $cat)$capSuffix", Toast.LENGTH_SHORT).show()
        }
    }

    private fun showEditCustomSentenceDialog(editTarget: DialogueItem) {
        if (activeEditSentenceDialog?.isShowing == true) return
        stopAllAudio(false)
        val t = uiTheme
        val layout = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(18), dp(10), dp(18), dp(4)) }
        val todayTag = todayDateTag()
        fun makeEt(
            hintStr: String,
            initVal: String,
            singleLineField: Boolean = false,
            capitalizeSentence: Boolean = false
        ) = EditText(this).apply {
            hint = hintStr; setText(initVal)
            setTextColor(t.textPrimary); setHintTextColor(t.textTertiary); textSize = 14f
            setPadding(dp(11), dp(9), dp(11), dp(9))
            background = borderedBg(t.cardBg, t.divider, 10)
            inputType = if (capitalizeSentence) {
                InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
            } else {
                InputType.TYPE_CLASS_TEXT
            }
            imeOptions = EditorInfo.IME_ACTION_NEXT
            if (singleLineField) {
                isSingleLine = true
            } else {
                setHorizontallyScrolling(false)
                maxLines = 3
            }
        }
        val etGroup = makeEt("대분류 (예: 개인연습, 기능안전, 사이버보안)", editTarget.env, singleLineField = true)
        val etCat = makeEt("소분류 (예: $todayTag, HARA·안전목표)", editTarget.category, singleLineField = true)
        val rgSpeaker = RadioGroup(this).apply { orientation = RadioGroup.HORIZONTAL }
        val rbSpkMe = RadioButton(this).apply {
            id = View.generateViewId(); text = "나 (Me)"; setTextColor(t.textPrimary); textSize = 13f; setPadding(dp(4), 0, dp(16), 0)
        }
        val rbSpkPartner = RadioButton(this).apply {
            id = View.generateViewId(); text = "상대방 (Partner)"; setTextColor(t.textPrimary); textSize = 13f
        }
        rgSpeaker.addView(rbSpkMe); rgSpeaker.addView(rbSpkPartner)
        rgSpeaker.check(if (editTarget.speaker.equals("Partner", true)) rbSpkPartner.id else rbSpkMe.id)

        val etKr = makeEt("한글 상황 / 문장", editTarget.kr)
        val etEn = makeEt("영어 문장", editTarget.en, capitalizeSentence = true)
        val etTip = makeEt("발음·표현 팁 (선택)", editTarget.tip)
        layout.addView(etGroup); layout.addView(spaceV(6)); layout.addView(etCat); layout.addView(spaceV(6))
        layout.addView(rgSpeaker); layout.addView(spaceV(6))
        layout.addView(etKr); layout.addView(spaceV(8)); layout.addView(etEn); layout.addView(spaceV(8)); layout.addView(etTip)

        val scroll = ScrollView(this).apply { addView(layout) }
        val dlg = dialogBuilder()
            .setTitle("문장 수정")
            .setView(scroll)
            .setPositiveButton("저장", null)
            .setNeutralButton("삭제") { _, _ ->
                val rmIdx = customItems.indexOfFirst { it === editTarget }.takeIf { it >= 0 } ?: customItems.indexOf(editTarget)
                if (rmIdx >= 0) customItems.removeAt(rmIdx)
                pruneOrphanWeakKeys()
                saveCustomDataToLocal()
                val remaining = getActiveList()
                if (remaining.isEmpty()) {
                    currentIndex = 0; activeHomeTab = TAB_MY_DATA; savePrefs(); showScreen(AppScreen.HOME)
                } else {
                    currentIndex = currentIndex.coerceIn(0, remaining.lastIndex); savePrefs(); showScreen(AppScreen.FOCUS_LIST)
                }
            }
            .setNegativeButton("취소", null)
            .setOnDismissListener { hideKeyboard(); activeEditSentenceDialog = null }
            .create()
        dlg.setCanceledOnTouchOutside(false)
        activeEditSentenceDialog = dlg
        dlg.show()

        dlg.getButton(AlertDialog.BUTTON_POSITIVE)?.setOnClickListener {
            val rawGrp = sanitizeTextField(etGroup.text.toString(), 60)
            val grp = if (rawGrp.isBlank() || rawGrp == ENV_CUSTOM || rawGrp == ENV_ALL) "개인연습" else rawGrp
            val rawCat = sanitizeTextField(etCat.text.toString(), 80)
            val cat = if (rawCat.isBlank() || rawCat == "전체") todayTag else rawCat
            val speaker = if (rgSpeaker.checkedRadioButtonId == rbSpkPartner.id) "Partner" else "Me"
            val kr = sanitizeTextField(etKr.text.toString(), 500)
            val en = sanitizeTextField(etEn.text.toString(), 500)
            val tip = sanitizeTextField(etTip.text.toString(), 500)
            if (kr.isBlank() || en.isBlank()) {
                Toast.makeText(this, "한글과 영어 문장을 모두 입력해 주세요.", Toast.LENGTH_SHORT).show()
                if (kr.isBlank()) etKr.requestFocus() else etEn.requestFocus()
                return@setOnClickListener
            }
            val newItem = DialogueItem(grp, cat, speaker, kr, en, tip, editTarget.bookmarked)
            val idx = customItems.indexOfFirst { it === editTarget }.takeIf { it >= 0 } ?: customItems.indexOf(editTarget)
            if (idx >= 0) customItems[idx] = newItem
            pruneOrphanWeakKeys()
            saveCustomDataToLocal()
            dlg.dismiss()
            val catList = customItems.filter { it.env == grp && it.category == cat }
            val editedIdx = catList.indexOfFirst { it === newItem }.coerceAtLeast(0)
            val launchTiki = customSetHasDialogue(grp, cat) && isTikiTakaMode
            enterCategory(isCustom = true, env = grp, category = cat, useTikiTaka = launchTiki, openFocusListFirst = !launchTiki, resumeIndex = editedIdx, silentResumeToast = true)
        }
    }

    private fun confirmDeleteCustomGroup(groupName: String) {
        val count = customItems.count { it.env == groupName }
        dialogBuilder()
            .setTitle("대분류 삭제")
            .setMessage("'$groupName' 대분류 전체(${count}문장)를 삭제할까요?")
            .setPositiveButton("삭제") { _, _ ->
                customItems.removeAll { it.env == groupName }
                if (selectedIsCustom && selectedEnv == groupName) {
                    selectedIsCustom = false; selectedEnv = ENV_ALL; selectedCategory = "전체"; currentIndex = 0; savePrefs()
                }
                pruneOrphanWeakKeys(); saveCustomDataToLocal()
                activeHomeTab = TAB_MY_DATA
                if (currentScreen == AppScreen.HOME) renderHomeBody() else showScreen(AppScreen.HOME)
                Toast.makeText(this, "'$groupName' 대분류가 삭제되었습니다.", Toast.LENGTH_SHORT).show()
            }
            .setNegativeButton("취소", null)
            .show()
    }

    private fun confirmDeleteCustomSubCategory(groupName: String, catName: String) {
        val count = customItems.count { it.env == groupName && it.category == catName }
        dialogBuilder()
            .setTitle("소분류 삭제")
            .setMessage("'$groupName > $catName' (${count}문장)를 삭제할까요?")
            .setPositiveButton("삭제") { _, _ ->
                customItems.removeAll { it.env == groupName && it.category == catName }
                if (selectedIsCustom && selectedEnv == groupName && selectedCategory == catName) {
                    selectedCategory = "전체"; currentIndex = 0; savePrefs()
                }
                pruneOrphanWeakKeys(); saveCustomDataToLocal()
                if (customItems.none { it.env == groupName }) {
                    activeHomeTab = TAB_MY_DATA; showScreen(AppScreen.HOME)
                } else {
                    renderSubcats()
                }
                Toast.makeText(this, "'$catName' 소분류가 삭제되었습니다.", Toast.LENGTH_SHORT).show()
            }
            .setNegativeButton("취소", null)
            .show()
    }

    private fun todayDateTag(): String = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date())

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

    private fun deriveDefaultGroupAndSubFromFileName(fileName: String): Pair<String, String> {
        val clean = sanitizeTextField(fileName, 80)
        val today = todayDateTag()
        if (clean.isBlank()) return "개인연습" to today
        if (looksLikeDateLabel(clean)) return "개인연습" to dateSortKey(clean)
        val dateMatch = Regex("(20\\d{2})[-./_]?(\\d{2})[-./_]?(\\d{2})").find(clean)
        if (dateMatch != null) {
            val formattedDate = "${dateMatch.groupValues[1]}-${dateMatch.groupValues[2]}-${dateMatch.groupValues[3]}"
            val prefix = clean.substring(0, dateMatch.range.first).trim(' ', '_', '-', '·')
            val suffix = clean.substring(dateMatch.range.last + 1).trim(' ', '_', '-', '·')
            val grp = prefix.ifBlank { "개인연습" }
            val sub = if (suffix.isNotBlank()) "${formattedDate}_$suffix" else formattedDate
            return grp to sub
        }
        return clean to today
    }

    private fun loadCustomCsvFromUri(uri: Uri) {
        val (defGroup, defSub) = deriveDefaultGroupAndSubFromFileName(extractFileNameWithoutExt(uri))
        try {
            contentResolver.openInputStream(uri)?.use { stream ->
                val rawBytes = readBoundedBytes(stream, 5 * 1024 * 1024)
                if (rawBytes == null) { Toast.makeText(this, "CSV 파일 크기가 너무 큽니다 (최대 5MB).", Toast.LENGTH_LONG).show(); return }
                val parsed = parseCustomCsvLines(decodeCsvBytesSmart(rawBytes).lines(), defGroup, defSub)
                if (parsed.isEmpty()) { Toast.makeText(this, "CSV에서 읽을 수 있는 문장을 찾지 못했습니다.", Toast.LENGTH_LONG).show(); return }
                mergeCustomItems(parsed)
            }
        } catch (_: Exception) { Toast.makeText(this, "CSV 파일을 읽는 중 오류가 발생했습니다.", Toast.LENGTH_SHORT).show() }
    }

    private fun mergeCustomItems(parsed: List<DialogueItem>) {
        if (parsed.isEmpty()) return
        val existingKeys = customItems.map { "${it.env}|${it.category}|${it.speaker}|${it.en.lowercase(Locale.US).trim()}" }.toMutableSet()
        var addedCount = 0; var skippedCount = 0; var cappedCount = 0
        for (item in parsed) {
            if (customItems.size >= MAX_CUSTOM_TOTAL_ROWS) { cappedCount++; continue }
            val dupKey = "${item.env}|${item.category}|${item.speaker}|${item.en.lowercase(Locale.US).trim()}"
            if (dupKey in existingKeys) skippedCount++ else { existingKeys.add(dupKey); customItems.add(item); addedCount++ }
        }
        saveCustomDataToLocal()
        activeHomeTab = TAB_MY_DATA
        val distinctGroups = parsed.map { it.env }.distinct()
        val distinctSubCats = parsed.map { "${it.env}|${it.category}" }.distinct()
        val singleGrp = distinctGroups.singleOrNull()
        if (singleGrp != null && customItems.any { it.env == singleGrp }) {
            browsingIsCustom = true
            browsingEnv = singleGrp
            showScreen(AppScreen.SUBCATS)
        } else {
            showScreen(AppScreen.HOME)
        }
        val msg = when {
            cappedCount > 0 -> "새 문장 ${addedCount}개 추가됨 (최대 ${MAX_CUSTOM_TOTAL_ROWS}문장 제한)"
            skippedCount > 0 -> "새 문장 ${addedCount}개 추가됨 (중복 ${skippedCount}개 건너뜀)"
            else -> "${addedCount}개 문장 등록 완료 (${distinctGroups.size}개 대분류 · ${distinctSubCats.size}개 소분류)"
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
        val savedBookmarkedKeys = HashSet<String>()
        if (defaultLocal.exists()) {
            try {
                parseDefaultCsvLines(defaultLocal.readLines(Charsets.UTF_8)).forEach { item ->
                    if (item.bookmarked) savedBookmarkedKeys.add(itemKey(item))
                }
            } catch (_: Exception) {}
        }
        if (bundled.isNotEmpty()) {
            defaultItems.clear()
            bundled.forEach { bItem ->
                if (itemKey(bItem) in savedBookmarkedKeys) bItem.bookmarked = true
                defaultItems.add(bItem)
            }
            saveDefaultDataToLocal()
        } else if (defaultLocal.exists()) {
            try { defaultItems.addAll(parseDefaultCsvLines(defaultLocal.readLines(Charsets.UTF_8))) } catch (_: Exception) {}
        }
        val customLocal = File(filesDir, "custom_sentences.csv")
        if (customLocal.exists()) {
            try {
                customItems.addAll(
                    parseCustomCsvLines(
                        lines = customLocal.readLines(Charsets.UTF_8),
                        defaultGroupName = "개인연습",
                        defaultSubName = "일반",
                        maxRows = MAX_CUSTOM_TOTAL_ROWS,
                        preserveExactSaved = true
                    )
                )
            } catch (_: Exception) {}
        }
    }

    private fun readDefaultCsvFromAssets(): List<DialogueItem> =
        assets.open("starter_sentences.dat").bufferedReader(Charsets.UTF_8).use { parseDefaultCsvLines(it.readLines()) }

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

    private fun isSpeakerToken(raw: String): Boolean {
        val v = raw.trim().lowercase(Locale.US)
        return v in setOf(
            "partner", "상대", "상대방", "a", "ai", "oem", "customer", "assessor",
            "coach", "tutor", "teacher", "interviewer", "reviewer", "manager", "client", "lead",
            "코치", "강사", "면접관", "고객", "심사원", "평가자",
            "me", "나", "본인", "b", "user", "engineer", "learner", "student", "엔지니어"
        )
    }

    private fun normalizeSpeaker(raw: String): String {
        val v = raw.trim().lowercase(Locale.US)
        return if (v in setOf(
                "partner", "상대", "상대방", "a", "ai", "oem", "customer", "assessor",
                "coach", "tutor", "teacher", "interviewer", "reviewer", "manager", "client", "lead",
                "코치", "강사", "면접관", "고객", "심사원", "평가자"
            )
        ) "Partner" else "Me"
    }

    private fun looksLikeDateLabel(s: String): Boolean =
        Regex("^20\\d{2}[-./_]?\\d{2}[-./_]?\\d{2}(?:\\b|[^\\d]).*").matches(s.trim())

    private fun dateSortKey(s: String): String {
        val m = Regex("^(20\\d{2})[-./_]?(\\d{2})[-./_]?(\\d{2})(.*)$").find(s.trim())
        return if (m != null) "${m.groupValues[1]}-${m.groupValues[2]}-${m.groupValues[3]}${m.groupValues[4]}" else s.trim()
    }

    private fun splitGroupAndSub(
        rawGroup: String,
        rawSub: String,
        fallbackGroup: String,
        fallbackSub: String
    ): Pair<String, String> {
        val g = sanitizeTextField(rawGroup, 60)
        val s = sanitizeTextField(rawSub, 80)
        val safeSubFallback = fallbackSub.ifBlank { todayDateTag() }
        val isLegacyGeneric = g.isBlank() || g == ENV_CUSTOM || g == ENV_ALL || g.contains("사용자 지정")
        if (!isLegacyGeneric) {
            if (looksLikeDateLabel(g) && (s.isBlank() || s == "일반" || s == "전체")) {
                return "개인연습" to dateSortKey(g)
            }
            val finalSub = if (s.isBlank() || s == "일반" || s == "전체") safeSubFallback else if (looksLikeDateLabel(s)) dateSortKey(s) else s
            return g to finalSub
        }
        // 기존 "사이버보안·주간현황/취약점", "개인연습·2026-12-07", "기능안전 > HARA" 자동 2단계 분리
        for (sep in listOf(">", "·", "|")) {
            if (sep in s) {
                val left = s.substringBefore(sep).trim()
                val right = s.substringAfter(sep).trim()
                if (left.isNotBlank() && right.isNotBlank()) {
                    return left to (if (looksLikeDateLabel(right)) dateSortKey(right) else right)
                }
            }
        }
        if (looksLikeDateLabel(s)) {
            val targetGroup = if (fallbackGroup.isBlank() || fallbackGroup == ENV_CUSTOM || looksLikeDateLabel(fallbackGroup)) "개인연습" else fallbackGroup
            return targetGroup to dateSortKey(s)
        }
        if (looksLikeDateLabel(fallbackGroup) && (s.isBlank() || s == "일반")) {
            return "개인연습" to dateSortKey(fallbackGroup)
        }
        val finalGroup = if (fallbackGroup.isBlank() || fallbackGroup == ENV_ALL || fallbackGroup == ENV_CUSTOM) "개인연습" else fallbackGroup
        val finalSub = if (s.isBlank() || s == "일반" || s == "전체") safeSubFallback else s
        return finalGroup to finalSub
    }

    private fun parseCustomCsvLines(
        lines: List<String>,
        defaultGroupName: String,
        defaultSubName: String = todayDateTag(),
        maxRows: Int = MAX_CUSTOM_IMPORT_ROWS,
        preserveExactSaved: Boolean = false
    ): List<DialogueItem> {
        val out = mutableListOf<DialogueItem>()
        val safeDefaultGroup = sanitizeTextField(defaultGroupName, 60).ifBlank { "개인연습" }
        val safeDefaultSub = sanitizeTextField(defaultSubName, 80).ifBlank { todayDateTag() }
        var seenFirstNonBlank = false
        for (raw in lines) {
            if (out.size >= maxRows) break
            val cleanLine = raw.removePrefix("\uFEFF").replace('“', '"').replace('”', '"')
            if (cleanLine.isBlank()) continue
            val cols = if ('\t' in cleanLine) cleanLine.split('\t').map { it.trim().trim('"') } else splitCsvRow(cleanLine)
            if (!seenFirstNonBlank) { seenFirstNonBlank = true; if (isHeaderRow(cols)) continue }
            when {
                cols.size >= 6 -> {
                    // 6~7열 표준: MainCategory(대분류), SubCategory(소분류·날짜), Speaker, KR, EN, Tip [, Bookmarked]
                    val (grp, sub) = if (preserveExactSaved && cols[0].isNotBlank() && cols[0] != ENV_CUSTOM && !cols[0].contains("사용자 지정")) {
                        sanitizeTextField(cols[0], 60) to sanitizeTextField(cols[1], 80).ifBlank { safeDefaultSub }
                    } else {
                        splitGroupAndSub(cols[0], cols[1], safeDefaultGroup, safeDefaultSub)
                    }
                    val spk = if (isSpeakerToken(cols[2])) normalizeSpeaker(cols[2]) else "Me"
                    val kr = sanitizeTextField(cols[3], 500); val en = sanitizeTextField(cols[4], 500)
                    val tip = sanitizeTextField(cols.getOrElse(5) { "" }, 500)
                    if (kr.isNotBlank() && en.isNotBlank()) {
                        out.add(DialogueItem(grp, sub, spk, kr, en, tip, cols.getOrElse(6) { "false" }.equals("true", true)))
                    }
                }
                cols.size == 5 -> {
                    when {
                        isSpeakerToken(cols[1]) -> {
                            // 5열 대화형: SubCategory(날짜 또는 대분류·소분류), Speaker, KR, EN, Tip
                            val (grp, sub) = splitGroupAndSub("", cols[0], safeDefaultGroup, safeDefaultSub)
                            val spk = normalizeSpeaker(cols[1])
                            val kr = sanitizeTextField(cols[2], 500); val en = sanitizeTextField(cols[3], 500)
                            val tip = sanitizeTextField(cols[4], 500)
                            if (kr.isNotBlank() && en.isNotBlank()) out.add(DialogueItem(grp, sub, spk, kr, en, tip))
                        }
                        isSpeakerToken(cols[2]) -> {
                            // 5열 2단계 대화형(팁 없음): MainCategory, SubCategory(날짜), Speaker, KR, EN
                            val (grp, sub) = splitGroupAndSub(cols[0], cols[1], safeDefaultGroup, safeDefaultSub)
                            val spk = normalizeSpeaker(cols[2])
                            val kr = sanitizeTextField(cols[3], 500); val en = sanitizeTextField(cols[4], 500)
                            if (kr.isNotBlank() && en.isNotBlank()) out.add(DialogueItem(grp, sub, spk, kr, en, ""))
                        }
                        else -> {
                            // 5열 2단계 단독 문장: MainCategory, SubCategory(날짜), KR, EN, Tip
                            val (grp, sub) = splitGroupAndSub(cols[0], cols[1], safeDefaultGroup, safeDefaultSub)
                            val kr = sanitizeTextField(cols[2], 500); val en = sanitizeTextField(cols[3], 500)
                            val tip = sanitizeTextField(cols[4], 500)
                            if (kr.isNotBlank() && en.isNotBlank()) out.add(DialogueItem(grp, sub, "Me", kr, en, tip))
                        }
                    }
                }
                cols.size == 4 -> {
                    when {
                        isSpeakerToken(cols[1]) -> {
                            val (grp, sub) = splitGroupAndSub("", cols[0], safeDefaultGroup, safeDefaultSub)
                            val spk = normalizeSpeaker(cols[1])
                            val kr = sanitizeTextField(cols[2], 500); val en = sanitizeTextField(cols[3], 500)
                            if (kr.isNotBlank() && en.isNotBlank()) out.add(DialogueItem(grp, sub, spk, kr, en, ""))
                        }
                        isSpeakerToken(cols[0]) -> {
                            val spk = normalizeSpeaker(cols[0])
                            val kr = sanitizeTextField(cols[1], 500); val en = sanitizeTextField(cols[2], 500)
                            val tip = sanitizeTextField(cols[3], 500)
                            if (kr.isNotBlank() && en.isNotBlank()) out.add(DialogueItem(safeDefaultGroup, safeDefaultSub, spk, kr, en, tip))
                        }
                        else -> {
                            val (grp, sub) = splitGroupAndSub("", cols[0], safeDefaultGroup, safeDefaultSub)
                            val kr = sanitizeTextField(cols[1], 500); val en = sanitizeTextField(cols[2], 500)
                            val tip = sanitizeTextField(cols[3], 500)
                            if (kr.isNotBlank() && en.isNotBlank()) out.add(DialogueItem(grp, sub, "Me", kr, en, tip))
                        }
                    }
                }
                cols.size == 3 -> {
                    if (isSpeakerToken(cols[0])) {
                        val spk = normalizeSpeaker(cols[0])
                        val kr = sanitizeTextField(cols[1], 500); val en = sanitizeTextField(cols[2], 500)
                        if (kr.isNotBlank() && en.isNotBlank()) out.add(DialogueItem(safeDefaultGroup, safeDefaultSub, spk, kr, en, ""))
                    } else if (looksLikeEnglishSentence(cols[1]) && !looksLikeEnglishSentence(cols[2])) {
                        val kr = sanitizeTextField(cols[0], 500); val en = sanitizeTextField(cols[1], 500); val tip = sanitizeTextField(cols[2], 500)
                        if (kr.isNotBlank() && en.isNotBlank()) out.add(DialogueItem(safeDefaultGroup, safeDefaultSub, "Me", kr, en, tip))
                    } else {
                        val (grp, sub) = splitGroupAndSub("", cols[0], safeDefaultGroup, safeDefaultSub)
                        val kr = sanitizeTextField(cols[1], 500); val en = sanitizeTextField(cols[2], 500)
                        if (kr.isNotBlank() && en.isNotBlank()) out.add(DialogueItem(grp, sub, "Me", kr, en, ""))
                    }
                }
                cols.size == 2 -> {
                    val swap = looksLikeEnglishSentence(cols[0]) && !looksLikeEnglishSentence(cols[1])
                    val kr = sanitizeTextField(if (swap) cols[1] else cols[0], 500); val en = sanitizeTextField(if (swap) cols[0] else cols[1], 500)
                    if (kr.isNotBlank() && en.isNotBlank()) out.add(DialogueItem(safeDefaultGroup, safeDefaultSub, "Me", kr, en, ""))
                }
            }
        }
        return out
    }

    private fun isHeaderRow(cols: List<String>): Boolean {
        val first = cols.firstOrNull()?.lowercase(Locale.US)?.trim().orEmpty()
        val second = cols.getOrNull(1)?.lowercase(Locale.US)?.trim().orEmpty()
        val third = cols.getOrNull(2)?.lowercase(Locale.US)?.trim().orEmpty()
        val keys = setOf(
            "env", "group", "maincategory", "main_category", "subcategory", "sub_category",
            "category", "speaker", "kr", "en", "korean", "english", "prompt_kr", "target_en",
            "date", "topic", "tip", "대분류", "소분류", "날짜", "화자", "한글", "한국어", "영어",
            "카테고리", "상황", "환경", "주제", "팁", "번호", "no"
        )
        return first in keys || (second in keys && third in keys)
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
        appThemeIndex = p.getInt("appThemeIndex_v2", 0).coerceIn(0, ThemeRegistry.themes.lastIndex)
        selectedIsCustom = p.getBoolean("selectedIsCustom", false)
        isTikiTakaMode = p.getBoolean("isTikiTakaMode", true)
        isRoleSwapped = p.getBoolean("isRoleSwapped", false)
        scoreCheckEnabled = p.getBoolean("scoreCheckEnabled", true)
        val defaultsV24Applied = p.getBoolean("defaults_v24_applied", false)
        if (!defaultsV24Applied) {
            sttInputMode = STT_MODE_MANUAL
            partnerVoiceSlot = VOICE_MALE
            p.edit()
                .putBoolean("defaults_v24_applied", true)
                .putInt("sttInputMode", STT_MODE_MANUAL)
                .putInt("partnerVoiceSlot", VOICE_MALE)
                .apply()
        } else {
            sttInputMode = p.getInt("sttInputMode", STT_MODE_MANUAL).coerceIn(STT_MODE_PTT, STT_MODE_AUTO)
            partnerVoiceSlot = p.getInt("partnerVoiceSlot", VOICE_MALE).coerceIn(VOICE_FEMALE, VOICE_CUSTOM_4)
        }
        tikiTakaPassThreshold = p.getInt("tikiTakaPassThreshold", 70).coerceIn(60, 80)
        val rawDelay = p.getLong("partnerSpeakDelayMs", 1000L)
        partnerSpeakDelayMs = if (rawDelay in setOf(0L, 1000L, 1500L)) rawDelay else 1000L
        tikiTakaAutoAdvance = p.getBoolean("tikiTakaAutoAdvance", false)
        skipAcronymsInGrading = p.getBoolean("skipAcronymsInGrading", true)
        customSkipWordsRaw = sanitizeTextField(p.getString("customSkipWordsRaw", "").orEmpty(), 1200)
        autoMicAfterPartner = p.getBoolean("autoMicAfterPartner", false)
        isLargeFont = p.getBoolean("isLargeFont", false)
        speechRate = p.getFloat("speechRate", 1.0f)
        voice3Id = sanitizeTextField(p.getString("voice3Id", "").orEmpty(), 120)
        voice3Label = sanitizeTextField(p.getString("voice3Label", "").orEmpty(), 60)
        voice4Id = sanitizeTextField(p.getString("voice4Id", "").orEmpty(), 120)
        voice4Label = sanitizeTextField(p.getString("voice4Label", "").orEmpty(), 60)
        exampleVoiceMode = p.getInt("exampleVoiceMode", EXAMPLE_VOICE_AUTO).coerceIn(EXAMPLE_VOICE_AUTO, VOICE_CUSTOM_4)
        hideEnglish = p.getBoolean("hideEnglish", false)
        listenAllLoop = p.getBoolean("listenAllLoop", false)
        selectedEnv = p.getString("selectedEnv", ENV_ALL) ?: ENV_ALL
        selectedCategory = p.getString("selectedCategory", "전체") ?: "전체"
        currentIndex = p.getInt("currentIndex", 0)
        todayDateStr = p.getString("todayDateStr", "").orEmpty()
        todayPracticeCount = p.getInt("todayPracticeCount", 0)
        todayScoreSum = p.getInt("todayScoreSum", 0)
        weakSet.clear(); weakSet.addAll(p.getStringSet("weakSet", emptySet()).orEmpty())
        completedSet.clear(); completedSet.addAll(p.getStringSet("completedSet_v1", emptySet()).orEmpty())

        bestScores.clear()
        try {
            val bs = JSONObject(p.getString("bestScores_json", "{}").orEmpty())
            val it = bs.keys()
            while (it.hasNext()) { val k = it.next(); bestScores[k] = bs.optInt(k, 0) }
        } catch (_: Exception) {}

        resumePositions.clear()
        try {
            val rp = JSONObject(p.getString("resumePositions_json", "{}").orEmpty())
            val it = rp.keys()
            while (it.hasNext()) {
                val k = it.next()
                val v = rp.optInt(k, 0)
                if (v > 0) resumePositions[k] = v
            }
        } catch (_: Exception) {}

        lastSession = parseResumeSessionJson(p.getString("lastSession_json", ""))
        lastCustomSession = parseResumeSessionJson(p.getString("lastCustomSession_json", ""))

        lastResults.clear()
        try {
            val lr = JSONObject(p.getString("lastResults_json", "{}").orEmpty())
            val it = lr.keys()
            while (it.hasNext()) {
                val k = it.next()
                val o = lr.optJSONObject(k) ?: continue
                val wArr = o.optJSONArray("words")
                val words = mutableListOf<WordGradeItem>()
                if (wArr != null) {
                    for (wi in 0 until wArr.length()) {
                        val wo = wArr.optJSONObject(wi) ?: continue
                        words.add(WordGradeItem(wo.optString("tok"), wo.optInt("tier"), wo.optString("clean")))
                    }
                }
                lastResults[k] = SavedGradeResult(
                    score = o.optInt("score", 0),
                    topSpoken = o.optString("topSpoken", ""),
                    words = words,
                    isPartner = o.optBoolean("isPartner", false),
                    ts = o.optLong("ts", 0L)
                )
            }
        } catch (_: Exception) {}
    }

    private fun savePrefs() {
        getSharedPreferences("speak_prefs_v3", Context.MODE_PRIVATE).edit()
            .putInt("appThemeIndex_v2", appThemeIndex)
            .putBoolean("selectedIsCustom", selectedIsCustom)
            .putBoolean("isTikiTakaMode", isTikiTakaMode)
            .putBoolean("isRoleSwapped", isRoleSwapped)
            .putBoolean("scoreCheckEnabled", scoreCheckEnabled)
            .remove("useNeuralStt")
            .putBoolean("defaults_v24_applied", true)
            .putInt("sttInputMode", sttInputMode)
            .putInt("tikiTakaPassThreshold", tikiTakaPassThreshold)
            .putLong("partnerSpeakDelayMs", partnerSpeakDelayMs)
            .putBoolean("tikiTakaAutoAdvance", tikiTakaAutoAdvance)
            .putBoolean("skipAcronymsInGrading", skipAcronymsInGrading)
            .putString("customSkipWordsRaw", customSkipWordsRaw)
            .remove("useNeuralTts")
            .remove("neuralVoice3Sid")
            .remove("neuralVoice4Sid")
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
            .putBoolean("listenAllLoop", listenAllLoop)
            .putString("selectedEnv", selectedEnv)
            .putString("selectedCategory", selectedCategory)
            .putInt("currentIndex", currentIndex)
            .putString("todayDateStr", todayDateStr)
            .putInt("todayPracticeCount", todayPracticeCount)
            .putInt("todayScoreSum", todayScoreSum)
            .putStringSet("weakSet", weakSet.toSet())
            .putStringSet("completedSet_v1", completedSet.toSet())
            .putString("bestScores_json", JSONObject().apply { bestScores.forEach { (k, v) -> put(k, v) } }.toString())
            .putString("resumePositions_json", JSONObject().apply { resumePositions.forEach { (k, v) -> put(k, v) } }.toString())
            .putString("lastSession_json", serializeResumeSession(lastSession))
            .putString("lastCustomSession_json", serializeResumeSession(lastCustomSession))
            .putString("lastResults_json", serializeLastResults())
            .remove("wrongWordsOrder")
            .apply()
    }

    private fun serializeResumeSession(s: ResumeSession?): String {
        if (s == null) return ""
        return JSONObject()
            .put("isCustom", s.isCustom)
            .put("env", s.env)
            .put("category", s.category)
            .put("useTikiTaka", s.useTikiTaka)
            .put("index", s.index)
            .toString()
    }

    private fun parseResumeSessionJson(raw: String?): ResumeSession? {
        if (raw.isNullOrBlank()) return null
        return try {
            val o = JSONObject(raw)
            val env = o.optString("env", "")
            val cat = o.optString("category", "")
            if (env.isBlank() || cat.isBlank()) null
            else ResumeSession(o.optBoolean("isCustom", false), env, cat, o.optBoolean("useTikiTaka", true), o.optInt("index", 0))
        } catch (_: Exception) { null }
    }

    private fun serializeLastResults(): String {
        val entries = lastResults.entries.sortedByDescending { it.value.ts }.take(200)
        val root = JSONObject()
        entries.forEach { (k, r) ->
            val wArr = JSONArray()
            r.words.forEach { w -> wArr.put(JSONObject().put("tok", w.tok).put("tier", w.tier).put("clean", w.clean)) }
            root.put(k, JSONObject()
                .put("score", r.score)
                .put("topSpoken", r.topSpoken)
                .put("isPartner", r.isPartner)
                .put("ts", r.ts)
                .put("words", wArr))
        }
        return root.toString()
    }

    private fun hasMicPermission(): Boolean =
        ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED

    private fun hideKeyboard() {
        try {
            val imm = getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager
            val target = currentFocus ?: window?.decorView
            target?.windowToken?.let { imm?.hideSoftInputFromWindow(it, 0) }
        } catch (_: Exception) {}
    }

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

    private fun roundedBgInt(colorInt: Int, radiusDp: Int = 10) = GradientDrawable().apply {
        setColor(colorInt); cornerRadius = dp(radiusDp).toFloat()
    }

    private fun ovalBg(colorInt: Int) = GradientDrawable().apply {
        shape = GradientDrawable.OVAL; setColor(colorInt)
    }

    private fun borderedBg(fillColor: Int, strokeColor: Int, radiusDp: Int, strokeWidthDp: Int = 1) = GradientDrawable().apply {
        setColor(fillColor); cornerRadius = dp(radiusDp).toFloat(); setStroke(dp(strokeWidthDp), strokeColor)
    }

    private fun dp(v: Int): Int = (v * resources.displayMetrics.density).toInt()
    private fun space(wDp: Int) = View(this).apply { layoutParams = LinearLayout.LayoutParams(dp(wDp), 1) }
    private fun spaceV(hDp: Int) = View(this).apply { layoutParams = LinearLayout.LayoutParams(1, dp(hDp)) }

    override fun onResume() {
        super.onResume()
        if (needsTtsReloadOnResume) { needsTtsReloadOnResume = false; reinitializeTts(notifyUser = true) }
    }

    override fun onPause() {
        super.onPause()
        if (currentScreen == AppScreen.PRACTICE && !dialogueFinishedFlag) saveCurrentResumePosition(false)
        ttsReloadRetryRunnable?.let { handler.removeCallbacks(it) }; ttsReloadRetryRunnable = null
        stopAllAudio(false); savePrefs()
    }

    private fun cleanupTempAudioFiles() {
        try { if (userWavFile.exists()) userWavFile.delete() } catch (_: Exception) {}
        try { if (refWavFile.exists()) refWavFile.delete() } catch (_: Exception) {}
    }

    override fun onDestroy() {
        ttsGeneration++
        try { activePitchDialog?.dismiss() } catch (_: Exception) {}
        try { activeVoicePickerDialog?.dismiss() } catch (_: Exception) {}
        try { activeDirectAddDialog?.dismiss() } catch (_: Exception) {}
        try { activeEditSentenceDialog?.dismiss() } catch (_: Exception) {}
        try { activeSkipWordsDialog?.dismiss() } catch (_: Exception) {}
        try { activeQuickVoiceDialog?.dismiss() } catch (_: Exception) {}
        try { activeMissingTtsDialog?.dismiss() } catch (_: Exception) {}
        try { activeSettingsDialog?.dismiss() } catch (_: Exception) {}
        activePitchDialog = null; activePitchGraphView = null; activePitchSummaryView = null; activePitchRecBtn = null
        activeVoicePickerDialog = null; activeDirectAddDialog = null; activeEditSentenceDialog = null; activeSkipWordsDialog = null; activeQuickVoiceDialog = null; activeSettingsDialog = null; activeMissingTtsDialog = null
        activeSettingsEngineStatusView = null
        activeVoicePickerRefresh = null; activeSettingsVoiceRefresh = null
        stopAllAudio(false); handler.removeCallbacksAndMessages(null); cleanupTempAudioFiles()
        if (::neuralEngine.isInitialized) {
            try { neuralEngine.release() } catch (_: Exception) {}
        }
        try { tts?.shutdown() } catch (_: Exception) {}
        try { speechRecognizer?.destroy() } catch (_: Exception) {}
        super.onDestroy()
    }
}
