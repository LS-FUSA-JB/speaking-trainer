package com.jb.speaklab

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.DashPathEffect
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.Shader
import android.view.View
import kotlin.math.cos
import kotlin.math.sin

enum class BackdropMotif {
    DEFAULT_WAVE,
    DEFAULT_AURORA,
    DEFAULT_WARM_ARC,
    AIRPORT_FLIGHT,
    HOTEL_ARCH,
    CAFE_STEAM,
    TRANSIT_LINES,
    SHOPPING_RIBBON,
    OFFICE_SKYLINE,
    HOME_WINDOW,
    PARTY_BOKEH,
    SCHOOL_CHALKBOARD,
    CYBER_CIRCUIT,
    AUTO_GEAR
}

data class EnvTheme(
    val icon: String,
    val bgTop: Int,
    val bgMid: Int,
    val bgBottom: Int,
    val accent: Int,
    val accentDark: Int,
    val subAccent: Int,
    val cardBg: Int,
    val cardBorder: Int,
    val panelBg: Int,
    val chipInactiveBg: Int,
    val accentText: Int,
    val motif: BackdropMotif
)

data class DefaultBgPreset(
    val id: Int,
    val title: String,
    val description: String,
    val theme: EnvTheme
)

/**
 * 카테고리별 배경·색상·아이콘 테마 레지스트리.
 * - 기본 9개 환경 + 기능안전/사이버보안 전용 테마 제공
 * - 전용 배경화면이 없는 신규/사용자 지정 카테고리에는 설정에서 고른 3종 기본 배경 중 하나가 자동 적용됩니다.
 */
object ThemeRegistry {

    private fun c(hex: String): Int = Color.parseColor(hex)

    // 배경화면이 없는 카테고리용 기본 배경 프리셋 3종
    val defaultBackgroundPresets: List<DefaultBgPreset> = listOf(
        DefaultBgPreset(
            id = 0,
            title = "기본 배경 1 · 미드나잇 웨이브",
            description = "딥 네이비 블루 + 은은한 음파 곡선",
            theme = EnvTheme(
                icon = "🌊",
                bgTop = c("#0D1526"),
                bgMid = c("#121D33"),
                bgBottom = c("#090E1A"),
                accent = c("#2563EB"),
                accentDark = c("#1D4ED8"),
                subAccent = c("#38BDF8"),
                cardBg = c("#E6162033"),
                cardBorder = c("#354D75"),
                panelBg = c("#D9111929"),
                chipInactiveBg = c("#CC182338"),
                accentText = c("#93C5FD"),
                motif = BackdropMotif.DEFAULT_WAVE
            )
        ),
        DefaultBgPreset(
            id = 1,
            title = "기본 배경 2 · 에메랄드 오로라",
            description = "다크 딥 틸 그린 + 부드러운 오로라 리본",
            theme = EnvTheme(
                icon = "🌌",
                bgTop = c("#0A1D1B"),
                bgMid = c("#0F2926"),
                bgBottom = c("#071312"),
                accent = c("#059669"),
                accentDark = c("#047857"),
                subAccent = c("#14B8A6"),
                cardBg = c("#E6122624"),
                cardBorder = c("#275E57"),
                panelBg = c("#D90D1D1B"),
                chipInactiveBg = c("#CC142B28"),
                accentText = c("#6EE7B7"),
                motif = BackdropMotif.DEFAULT_AURORA
            )
        ),
        DefaultBgPreset(
            id = 2,
            title = "기본 배경 3 · 웜 슬레이트 골드",
            description = "차콜 슬레이트 + 따뜻한 골드 아크 포인트",
            theme = EnvTheme(
                icon = "✨",
                bgTop = c("#1B1714"),
                bgMid = c("#221E1B"),
                bgBottom = c("#12100E"),
                accent = c("#D97706"),
                accentDark = c("#B45309"),
                subAccent = c("#F59E0B"),
                cardBg = c("#E6241F1B"),
                cardBorder = c("#634B2E"),
                panelBg = c("#D91B1714"),
                chipInactiveBg = c("#CC29231D"),
                accentText = c("#FCD34D"),
                motif = BackdropMotif.DEFAULT_WARM_ARC
            )
        )
    )

    fun defaultPreset(index: Int): EnvTheme {
        val safeIdx = index.coerceIn(0, defaultBackgroundPresets.lastIndex)
        return defaultBackgroundPresets[safeIdx].theme
    }

    // 기본 9개 환경 전용 테마
    private val exactEnvThemes: Map<String, EnvTheme> = mapOf(
        "공항·비행" to EnvTheme(
            icon = "✈️",
            bgTop = c("#0A1A33"),
            bgMid = c("#102542"),
            bgBottom = c("#091324"),
            accent = c("#0284C7"),
            accentDark = c("#0369A1"),
            subAccent = c("#0EA5E9"),
            cardBg = c("#E612243D"),
            cardBorder = c("#285580"),
            panelBg = c("#D90E1C30"),
            chipInactiveBg = c("#CC132640"),
            accentText = c("#7DD3FC"),
            motif = BackdropMotif.AIRPORT_FLIGHT
        ),
        "호텔·숙박" to EnvTheme(
            icon = "🏨",
            bgTop = c("#1F1526"),
            bgMid = c("#281B2E"),
            bgBottom = c("#140E19"),
            accent = c("#B45309"),
            accentDark = c("#92400E"),
            subAccent = c("#D97706"),
            cardBg = c("#E6281C30"),
            cardBorder = c("#6B4E32"),
            panelBg = c("#D91E1524"),
            chipInactiveBg = c("#CC2A1E33"),
            accentText = c("#FDE68A"),
            motif = BackdropMotif.HOTEL_ARCH
        ),
        "식당·카페" to EnvTheme(
            icon = "☕",
            bgTop = c("#241711"),
            bgMid = c("#2C1D15"),
            bgBottom = c("#160F0B"),
            accent = c("#C2410C"),
            accentDark = c("#9A3412"),
            subAccent = c("#EA580C"),
            cardBg = c("#E62B1E17"),
            cardBorder = c("#6E412A"),
            panelBg = c("#D9201611"),
            chipInactiveBg = c("#CC2E2018"),
            accentText = c("#FDBA74"),
            motif = BackdropMotif.CAFE_STEAM
        ),
        "교통·길찾기" to EnvTheme(
            icon = "🚇",
            bgTop = c("#0A2024"),
            bgMid = c("#102D33"),
            bgBottom = c("#08161A"),
            accent = c("#0D9488"),
            accentDark = c("#0F766E"),
            subAccent = c("#14B8A6"),
            cardBg = c("#E6122B30"),
            cardBorder = c("#24636B"),
            panelBg = c("#D90D2024"),
            chipInactiveBg = c("#CC132F35"),
            accentText = c("#5EEAD4"),
            motif = BackdropMotif.TRANSIT_LINES
        ),
        "쇼핑·편의" to EnvTheme(
            icon = "🛍️",
            bgTop = c("#241229"),
            bgMid = c("#2E1733"),
            bgBottom = c("#160C1A"),
            accent = c("#DB2777"),
            accentDark = c("#BE185D"),
            subAccent = c("#EC4899"),
            cardBg = c("#E62B1833"),
            cardBorder = c("#70305A"),
            panelBg = c("#D9201226"),
            chipInactiveBg = c("#CC2F1B38"),
            accentText = c("#F9A8D4"),
            motif = BackdropMotif.SHOPPING_RIBBON
        ),
        "사무실·업무" to EnvTheme(
            icon = "💼",
            bgTop = c("#111829"),
            bgMid = c("#182238"),
            bgBottom = c("#0C111E"),
            accent = c("#4F46E5"),
            accentDark = c("#4338CA"),
            subAccent = c("#6366F1"),
            cardBg = c("#E61A2338"),
            cardBorder = c("#3D4A78"),
            panelBg = c("#D9131A2B"),
            chipInactiveBg = c("#CC1D263D"),
            accentText = c("#A5B4FC"),
            motif = BackdropMotif.OFFICE_SKYLINE
        ),
        "집·일상" to EnvTheme(
            icon = "🏠",
            bgTop = c("#101F17"),
            bgMid = c("#162B20"),
            bgBottom = c("#0B1610"),
            accent = c("#16A34A"),
            accentDark = c("#15803D"),
            subAccent = c("#22C55E"),
            cardBg = c("#E6172920"),
            cardBorder = c("#2E6145"),
            panelBg = c("#D9111F18"),
            chipInactiveBg = c("#CC192E23"),
            accentText = c("#86EFAC"),
            motif = BackdropMotif.HOME_WINDOW
        ),
        "친구집·모임" to EnvTheme(
            icon = "🎉",
            bgTop = c("#1E132B"),
            bgMid = c("#28193B"),
            bgBottom = c("#130C1C"),
            accent = c("#9333EA"),
            accentDark = c("#7E22CE"),
            subAccent = c("#A855F7"),
            cardBg = c("#E6251936"),
            cardBorder = c("#5B3A82"),
            panelBg = c("#D91B1229"),
            chipInactiveBg = c("#CC291C3D"),
            accentText = c("#D8B4FE"),
            motif = BackdropMotif.PARTY_BOKEH
        ),
        "학교·학원" to EnvTheme(
            icon = "🎓",
            bgTop = c("#11211D"),
            bgMid = c("#172C27"),
            bgBottom = c("#0B1613"),
            accent = c("#CA8A04"),
            accentDark = c("#A16207"),
            subAccent = c("#EAB308"),
            cardBg = c("#E6162924"),
            cardBorder = c("#4F5D3A"),
            panelBg = c("#D9101F1B"),
            chipInactiveBg = c("#CC192E28"),
            accentText = c("#FEF08A"),
            motif = BackdropMotif.SCHOOL_CHALKBOARD
        )
    )

    private val cyberTheme = EnvTheme(
        icon = "🛡️",
        bgTop = c("#091C24"),
        bgMid = c("#0E2733"),
        bgBottom = c("#071218"),
        accent = c("#0891B2"),
        accentDark = c("#0E7490"),
        subAccent = c("#06B6D4"),
        cardBg = c("#E60F242E"),
        cardBorder = c("#1F6275"),
        panelBg = c("#D90B1A22"),
        chipInactiveBg = c("#CC112833"),
        accentText = c("#67E8F9"),
        motif = BackdropMotif.CYBER_CIRCUIT
    )

    private val autoSafetyTheme = EnvTheme(
        icon = "⚙️",
        bgTop = c("#121A26"),
        bgMid = c("#1A2636"),
        bgBottom = c("#0C121B"),
        accent = c("#2563EB"),
        accentDark = c("#1E40AF"),
        subAccent = c("#3B82F6"),
        cardBg = c("#E61A2536"),
        cardBorder = c("#3B5580"),
        panelBg = c("#D9131C29"),
        chipInactiveBg = c("#CC1C293B"),
        accentText = c("#93C5FD"),
        motif = BackdropMotif.AUTO_GEAR
    )

    private val subcategoryIcons: Map<String, String> = mapOf(
        "전체" to "📋",
        "체크인·수하물" to "🛂",
        "보안검색·출국" to "🔍",
        "탑승·지연 문의" to "🕒",
        "기내 요청" to "🛫",
        "입국·짐 분실" to "🧳",
        "체크인·예약" to "🛎️",
        "객실 어메니티" to "🧴",
        "시설 고장·문의" to "🔧",
        "컨시어지·주변 안내" to "🗺️",
        "체크아웃·짐 보관" to "🗝️",
        "카페 주문" to "🧋",
        "입장·웨이팅" to "🪑",
        "메뉴 추천·주문" to "🍽️",
        "식사 중 요청" to "🧂",
        "계산·포장" to "🧾",
        "도보 길 묻기" to "🚶",
        "지하철·버스" to "🚌",
        "택시·우버" to "🚕",
        "렌터카·주유" to "⛽",
        "기차·티켓 변경" to "🚄",
        "사이즈·피팅룸" to "👕",
        "교환·환불" to "🔄",
        "마트·결제" to "🛒",
        "약국·병원" to "💊",
        "분실·도움 요청" to "🆘",
        "출근·스몰토크" to "👋",
        "회의 일정 조율" to "📅",
        "진행 상황 공유" to "📈",
        "자료 검토 요청" to "📄",
        "전화·화상회의" to "💻",
        "아침·식사 준비" to "🍳",
        "집안일·정리" to "🧹",
        "가전·인터넷 고장" to "📡",
        "배달·고객센터" to "📦",
        "주말·운동 계획" to "🏃",
        "방문 인사·집 구경" to "🏡",
        "음식·음료 권하기" to "🍷",
        "근황·영화 수다" to "🎬",
        "게임·함께 놀기" to "🎲",
        "작별·다음 약속" to "🌙",
        "수업 질문·이해" to "🙋",
        "과제·팀 프로젝트" to "👥",
        "시험·성적 상담" to "📝",
        "학원 등록·레벨테스트" to "🏫",
        "도서관·스터디 모임" to "📚"
    )

    private val fallbackIcons = listOf("📘", "🧭", "📌", "🗂️", "🎯", "✨")

    fun envIcon(env: String): String {
        if (env == "전체") return "🌐"
        if (env == "⭐ 사용자 지정") return "⭐"
        exactEnvThemes[env]?.let { return it.icon }
        matchByKeyword(env)?.let { return it.icon }
        return fallbackIcons[(env.hashCode() and 0x7fffffff) % fallbackIcons.size]
    }

    fun categoryIcon(category: String): String {
        subcategoryIcons[category]?.let { return it }
        matchByKeyword(category)?.let { return it.icon }
        val lower = category.lowercase()
        return when {
            lower.contains("일정") || lower.contains("스케줄") || lower.contains("릴리즈") -> "📅"
            lower.contains("로그") || lower.contains("진단") || lower.contains("디버그") -> "🔍"
            lower.contains("테스트") || lower.contains("시험") || lower.contains("검증") -> "🧪"
            lower.contains("리뷰") || lower.contains("문서") || lower.contains("보고") -> "📝"
            else -> fallbackIcons[(category.hashCode() and 0x7fffffff) % fallbackIcons.size]
        }
    }

    fun resolve(
        selectedEnv: String,
        selectedCategory: String,
        currentItem: DialogueItem?,
        defaultBgIndex: Int = 0,
        forceDefaultBg: Boolean = false
    ): EnvTheme {
        val chosenDefault = defaultPreset(defaultBgIndex)
        if (forceDefaultBg) return chosenDefault

        // 1) 사용자 지정 모드: 키워드 전용 테마가 있으면 적용, 없으면 사용자가 고른 기본 배경 3종 중 1개 적용
        if (selectedEnv == "⭐ 사용자 지정") {
            val targetName = if (selectedCategory != "전체") selectedCategory else currentItem?.category.orEmpty()
            if (targetName.isNotBlank()) {
                matchByKeyword(targetName)?.let { return it }
            }
            return chosenDefault
        }

        // 2) 전체 보기: 현재 문장에 전용 환경 테마가 있으면 적용, 없으면 사용자가 고른 기본 배경 적용
        if (selectedEnv == "전체") {
            val itemEnv = currentItem?.env
            if (!itemEnv.isNullOrBlank()) {
                exactEnvThemes[itemEnv]?.let { return it }
                matchByKeyword(itemEnv)?.let { return it }
            }
            return chosenDefault
        }

        // 3) 기본 9개 환경 정확 매칭
        exactEnvThemes[selectedEnv]?.let { return it }

        // 4) 신규 CSV 환경/카테고리 키워드 추론 -> 매칭 없으면 사용자가 고른 기본 배경 3종 중 1개 적용
        matchByKeyword("$selectedEnv $selectedCategory")?.let { return it }
        return chosenDefault
    }

    private fun matchByKeyword(raw: String): EnvTheme? {
        val s = raw.lowercase()
        return when {
            listOf("사이버", "보안", "security", "cyber", "21434", "ota", "부팅", "서명", "암호", "cve", "취약점", "해킹").any { it in s } ->
                cyberTheme
            listOf("기능안전", "안전", "26262", "ecu", "can", "hil", "제어기", "진단", "고장", "워치독", "aspice", "자동차", "차량").any { it in s } ->
                autoSafetyTheme
            listOf("공항", "비행", "기내", "여행", "출국", "입국", "airport", "flight", "travel").any { it in s } ->
                exactEnvThemes["공항·비행"]
            listOf("호텔", "숙박", "객실", "체크인", "hotel", "stay").any { it in s } ->
                exactEnvThemes["호텔·숙박"]
            listOf("식당", "카페", "커피", "음식", "주문", "cafe", "restaurant", "food").any { it in s } ->
                exactEnvThemes["식당·카페"]
            listOf("교통", "지하철", "택시", "버스", "기차", "렌터카", "길찾기", "transit", "subway").any { it in s } ->
                exactEnvThemes["교통·길찾기"]
            listOf("쇼핑", "마트", "병원", "약국", "환불", "교환", "shopping", "store", "hospital").any { it in s } ->
                exactEnvThemes["쇼핑·편의"]
            listOf("사무실", "업무", "회의", "회사", "미팅", "협업", "office", "work", "meeting", "business").any { it in s } ->
                exactEnvThemes["사무실·업무"]
            listOf("집", "일상", "청소", "배달", "운동", "가전", "home", "daily").any { it in s } ->
                exactEnvThemes["집·일상"]
            listOf("친구", "모임", "파티", "영화", "게임", "수다", "friend", "party").any { it in s } ->
                exactEnvThemes["친구집·모임"]
            listOf("학교", "학원", "수업", "과제", "시험", "도서관", "스터디", "강의", "교수", "school", "academy", "class", "study", "exam", "library").any { it in s } ->
                exactEnvThemes["학교·학원"]
            else -> null
        }
    }
}

/**
 * 카테고리별 분위기 있는 다크 그라데이션 + 은은한 벡터 일러스트 배경 뷰.
 * DPI 밀도 비례 스케일링 및 셰이더 캐싱 적용.
 */
class ThemeBackdropView(context: Context) : View(context) {

    private var theme: EnvTheme = ThemeRegistry.defaultPreset(0)
    private var lastW = 0
    private var lastH = 0
    private var shaderDirty = true

    private val density = resources.displayMetrics.density
    private fun dpF(v: Float): Float = v * density

    private val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val topGlowPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val botGlowPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }
    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
    }
    private val flightDash = DashPathEffect(floatArrayOf(dpF(6f), dpF(5f)), 0f)
    private val gearDash = DashPathEffect(floatArrayOf(dpF(4f), dpF(4f)), 0f)

    fun setTheme(newTheme: EnvTheme) {
        if (theme == newTheme) return
        theme = newTheme
        shaderDirty = true
        invalidate()
    }

    private fun withAlpha(color: Int, alpha: Int): Int =
        Color.argb(alpha.coerceIn(0, 255), Color.red(color), Color.green(color), Color.blue(color))

    private fun updateShaders(w: Float, h: Float) {
        bgPaint.shader = LinearGradient(
            0f, 0f, 0f, h,
            intArrayOf(theme.bgTop, theme.bgMid, theme.bgBottom),
            floatArrayOf(0f, 0.48f, 1f),
            Shader.TileMode.CLAMP
        )
        topGlowPaint.shader = RadialGradient(
            w * 0.85f, h * 0.14f, (w * 0.72f).coerceAtLeast(1f),
            intArrayOf(withAlpha(theme.accent, 52), withAlpha(theme.accent, 14), Color.TRANSPARENT),
            floatArrayOf(0f, 0.45f, 1f),
            Shader.TileMode.CLAMP
        )
        botGlowPaint.shader = RadialGradient(
            w * 0.12f, h * 0.88f, (w * 0.62f).coerceAtLeast(1f),
            intArrayOf(withAlpha(theme.subAccent, 36), Color.TRANSPARENT),
            floatArrayOf(0f, 1f),
            Shader.TileMode.CLAMP
        )
        shaderDirty = false
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f) return

        if (shaderDirty || width != lastW || height != lastH) {
            lastW = width
            lastH = height
            updateShaders(w, h)
        }

        canvas.drawRect(0f, 0f, w, h, bgPaint)
        canvas.drawRect(0f, 0f, w, h, topGlowPaint)
        canvas.drawRect(0f, 0f, w, h, botGlowPaint)

        strokePaint.pathEffect = null
        when (theme.motif) {
            BackdropMotif.DEFAULT_WAVE -> drawDefaultWaveMotif(canvas, w, h)
            BackdropMotif.DEFAULT_AURORA -> drawDefaultAuroraMotif(canvas, w, h)
            BackdropMotif.DEFAULT_WARM_ARC -> drawDefaultWarmArcMotif(canvas, w, h)
            BackdropMotif.AIRPORT_FLIGHT -> drawAirportMotif(canvas, w, h)
            BackdropMotif.HOTEL_ARCH -> drawHotelMotif(canvas, w, h)
            BackdropMotif.CAFE_STEAM -> drawCafeMotif(canvas, w, h)
            BackdropMotif.TRANSIT_LINES -> drawTransitMotif(canvas, w, h)
            BackdropMotif.SHOPPING_RIBBON -> drawShoppingMotif(canvas, w, h)
            BackdropMotif.OFFICE_SKYLINE -> drawOfficeMotif(canvas, w, h)
            BackdropMotif.HOME_WINDOW -> drawHomeMotif(canvas, w, h)
            BackdropMotif.PARTY_BOKEH -> drawPartyMotif(canvas, w, h)
            BackdropMotif.SCHOOL_CHALKBOARD -> drawSchoolMotif(canvas, w, h)
            BackdropMotif.CYBER_CIRCUIT -> drawCyberMotif(canvas, w, h)
            BackdropMotif.AUTO_GEAR -> drawAutoGearMotif(canvas, w, h)
        }
    }

    // 기본 배경 1: 미드나잇 웨이브
    private fun drawDefaultWaveMotif(canvas: Canvas, w: Float, h: Float) {
        strokePaint.color = withAlpha(theme.accentText, 24)
        strokePaint.strokeWidth = dpF(1.2f)
        canvas.drawCircle(w * 0.88f, h * 0.16f, w * 0.20f, strokePaint)
        canvas.drawCircle(w * 0.88f, h * 0.16f, w * 0.32f, strokePaint)
        strokePaint.color = withAlpha(theme.subAccent, 22)
        val wave = Path().apply {
            moveTo(0f, h * 0.88f)
            cubicTo(w * 0.30f, h * 0.80f, w * 0.65f, h * 0.95f, w, h * 0.86f)
        }
        canvas.drawPath(wave, strokePaint)
        fillPaint.color = withAlpha(theme.accentText, 38)
        drawFourPointStar(canvas, w * 0.78f, h * 0.12f, dpF(4f), fillPaint)
    }

    // 기본 배경 2: 에메랄드 오로라
    private fun drawDefaultAuroraMotif(canvas: Canvas, w: Float, h: Float) {
        strokePaint.color = withAlpha(theme.accentText, 26)
        strokePaint.strokeWidth = dpF(2.2f)
        val ribbon1 = Path().apply {
            moveTo(-w * 0.05f, h * 0.22f)
            cubicTo(w * 0.28f, h * 0.08f, w * 0.62f, h * 0.30f, w * 1.05f, h * 0.14f)
        }
        canvas.drawPath(ribbon1, strokePaint)
        strokePaint.color = withAlpha(theme.subAccent, 20)
        strokePaint.strokeWidth = dpF(1.4f)
        val ribbon2 = Path().apply {
            moveTo(-w * 0.05f, h * 0.27f)
            cubicTo(w * 0.30f, h * 0.14f, w * 0.64f, h * 0.34f, w * 1.05f, h * 0.19f)
        }
        canvas.drawPath(ribbon2, strokePaint)
        fillPaint.color = withAlpha(theme.accent, 18)
        canvas.drawCircle(w * 0.16f, h * 0.90f, w * 0.26f, fillPaint)
    }

    // 기본 배경 3: 웜 슬레이트 골드
    private fun drawDefaultWarmArcMotif(canvas: Canvas, w: Float, h: Float) {
        strokePaint.color = withAlpha(theme.accentText, 26)
        strokePaint.strokeWidth = dpF(1.3f)
        canvas.drawArc(w * 0.45f, -w * 0.22f, w * 1.25f, w * 0.58f, 90f, 180f, false, strokePaint)
        canvas.drawArc(-w * 0.25f, h * 0.72f, w * 0.55f, h * 0.72f + w * 0.80f, 270f, 180f, false, strokePaint)
        fillPaint.color = withAlpha(theme.accentText, 42)
        val pts = listOf(0.72f to 0.12f, 0.84f to 0.18f, 0.90f to 0.11f)
        for ((rx, ry) in pts) {
            drawFourPointStar(canvas, w * rx, h * ry, dpF(4.2f), fillPaint)
        }
    }

    private fun drawAirportMotif(canvas: Canvas, w: Float, h: Float) {
        strokePaint.color = withAlpha(theme.accentText, 38)
        strokePaint.strokeWidth = dpF(1.3f)
        strokePaint.pathEffect = flightDash
        val arc = Path().apply {
            moveTo(-w * 0.05f, h * 0.34f)
            quadTo(w * 0.45f, h * 0.08f, w * 0.86f, h * 0.22f)
        }
        canvas.drawPath(arc, strokePaint)
        strokePaint.pathEffect = null

        fillPaint.color = withAlpha(theme.accentText, 34)
        val cx = w * 0.86f
        val cy = h * 0.22f
        val plane = Path().apply {
            moveTo(cx + dpF(15f), cy - dpF(4f))
            lineTo(cx - dpF(10f), cy - dpF(10f))
            lineTo(cx - dpF(5f), cy - dpF(1f))
            lineTo(cx - dpF(11f), cy + dpF(8f))
            close()
        }
        canvas.drawPath(plane, fillPaint)

        fillPaint.color = withAlpha(theme.accent, 18)
        canvas.drawCircle(w * 0.15f, h * 0.94f, w * 0.22f, fillPaint)
        canvas.drawCircle(w * 0.38f, h * 0.97f, w * 0.26f, fillPaint)
        canvas.drawCircle(w * 0.82f, h * 0.95f, w * 0.24f, fillPaint)
    }

    private fun drawHotelMotif(canvas: Canvas, w: Float, h: Float) {
        strokePaint.color = withAlpha(theme.accentText, 28)
        strokePaint.strokeWidth = dpF(1.2f)
        val archW = w * 0.34f
        for (i in 0..2) {
            val left = w * 0.04f + i * (archW * 0.95f)
            canvas.drawArc(left, h * 0.72f, left + archW, h * 1.12f, 180f, 180f, false, strokePaint)
        }
        fillPaint.color = withAlpha(theme.accentText, 42)
        val stars = listOf(0.74f to 0.11f, 0.82f to 0.15f, 0.89f to 0.10f, 0.92f to 0.21f)
        for ((rx, ry) in stars) {
            drawFourPointStar(canvas, w * rx, h * ry, dpF(4.5f), fillPaint)
        }
    }

    private fun drawCafeMotif(canvas: Canvas, w: Float, h: Float) {
        strokePaint.color = withAlpha(theme.accentText, 30)
        strokePaint.strokeWidth = dpF(2f)
        for (i in 0..2) {
            val baseX = w * (0.72f + i * 0.075f)
            val steam = Path().apply {
                moveTo(baseX, h * 0.30f)
                cubicTo(baseX - dpF(10f), h * 0.24f, baseX + dpF(10f), h * 0.18f, baseX - dpF(2f), h * 0.11f)
            }
            canvas.drawPath(steam, strokePaint)
        }
        strokePaint.color = withAlpha(theme.accent, 26)
        strokePaint.strokeWidth = dpF(1.6f)
        canvas.drawCircle(w * 0.16f, h * 0.88f, w * 0.20f, strokePaint)
        canvas.drawCircle(w * 0.16f, h * 0.88f, w * 0.14f, strokePaint)
    }

    private fun drawTransitMotif(canvas: Canvas, w: Float, h: Float) {
        strokePaint.color = withAlpha(theme.accentText, 30)
        strokePaint.strokeWidth = dpF(2f)
        val line1 = Path().apply {
            moveTo(0f, h * 0.24f)
            lineTo(w * 0.58f, h * 0.24f)
            lineTo(w * 0.78f, h * 0.14f)
            lineTo(w, h * 0.14f)
        }
        canvas.drawPath(line1, strokePaint)

        strokePaint.color = withAlpha(theme.accent, 28)
        val line2 = Path().apply {
            moveTo(w * 0.12f, h)
            lineTo(w * 0.12f, h * 0.82f)
            lineTo(w * 0.42f, h * 0.82f)
            lineTo(w * 0.58f, h * 0.92f)
            lineTo(w, h * 0.92f)
        }
        canvas.drawPath(line2, strokePaint)

        fillPaint.color = withAlpha(theme.accentText, 44)
        for ((rx, ry) in listOf(0.58f to 0.24f, 0.78f to 0.14f, 0.42f to 0.82f, 0.58f to 0.92f)) {
            canvas.drawCircle(w * rx, h * ry, dpF(3.2f), fillPaint)
        }
    }

    private fun drawShoppingMotif(canvas: Canvas, w: Float, h: Float) {
        strokePaint.color = withAlpha(theme.accentText, 24)
        strokePaint.strokeWidth = dpF(9f)
        canvas.drawLine(w * 0.62f, -dpF(8f), w * 1.05f, h * 0.26f, strokePaint)
        strokePaint.strokeWidth = dpF(4f)
        canvas.drawLine(w * 0.55f, -dpF(8f), w * 1.05f, h * 0.31f, strokePaint)

        fillPaint.color = withAlpha(theme.accentText, 36)
        drawFourPointStar(canvas, w * 0.86f, h * 0.28f, dpF(5.5f), fillPaint)
        drawFourPointStar(canvas, w * 0.14f, h * 0.84f, dpF(4.8f), fillPaint)
    }

    private fun drawOfficeMotif(canvas: Canvas, w: Float, h: Float) {
        fillPaint.color = withAlpha(theme.accent, 20)
        val bars = floatArrayOf(0.11f, 0.17f, 0.09f, 0.21f, 0.14f, 0.18f, 0.10f, 0.15f)
        val barW = w / bars.size
        val gap = dpF(2f)
        bars.forEachIndexed { idx, ratio ->
            val left = idx * barW + gap
            canvas.drawRect(left, h * (1f - ratio), left + barW - gap * 2f, h, fillPaint)
        }
        strokePaint.color = withAlpha(theme.accentText, 16)
        strokePaint.strokeWidth = dpF(0.7f)
        for (i in 1..4) {
            canvas.drawLine(0f, h * (i * 0.08f), w, h * (i * 0.08f), strokePaint)
        }
    }

    private fun drawHomeMotif(canvas: Canvas, w: Float, h: Float) {
        fillPaint.color = withAlpha(theme.accentText, 18)
        val beam = Path().apply {
            moveTo(w * 0.62f, 0f)
            lineTo(w * 0.96f, 0f)
            lineTo(w * 0.52f, h * 0.42f)
            lineTo(w * 0.26f, h * 0.42f)
            close()
        }
        canvas.drawPath(beam, fillPaint)

        strokePaint.color = withAlpha(theme.subAccent, 28)
        strokePaint.strokeWidth = dpF(1.6f)
        val leaf = Path().apply {
            moveTo(w * 0.08f, h)
            quadTo(w * 0.16f, h * 0.84f, w * 0.30f, h * 0.80f)
        }
        canvas.drawPath(leaf, strokePaint)
        val leaf2 = Path().apply {
            moveTo(w * 0.05f, h)
            quadTo(w * 0.04f, h * 0.86f, w * 0.18f, h * 0.77f)
        }
        canvas.drawPath(leaf2, strokePaint)
    }

    private fun drawPartyMotif(canvas: Canvas, w: Float, h: Float) {
        val spots = listOf(
            Triple(0.18f, 0.16f, dpF(18f)),
            Triple(0.84f, 0.18f, dpF(25f)),
            Triple(0.74f, 0.28f, dpF(11f)),
            Triple(0.22f, 0.86f, dpF(22f)),
            Triple(0.82f, 0.88f, dpF(19f))
        )
        for ((rx, ry, r) in spots) {
            fillPaint.color = withAlpha(theme.accentText, 20)
            canvas.drawCircle(w * rx, h * ry, r, fillPaint)
        }
        strokePaint.color = withAlpha(theme.accentText, 30)
        strokePaint.strokeWidth = dpF(1f)
        val garland = Path().apply {
            moveTo(0f, h * 0.05f)
            quadTo(w * 0.5f, h * 0.14f, w, h * 0.04f)
        }
        canvas.drawPath(garland, strokePaint)
    }

    private fun drawSchoolMotif(canvas: Canvas, w: Float, h: Float) {
        strokePaint.color = withAlpha(theme.accentText, 18)
        strokePaint.strokeWidth = dpF(0.8f)
        for (i in 1..4) {
            val y = h * (0.09f + i * 0.055f)
            canvas.drawLine(w * 0.06f, y, w * 0.94f, y, strokePaint)
        }
        fillPaint.color = withAlpha(theme.accentText, 30)
        val cx = w * 0.84f
        val cy = h * 0.19f
        val capTop = Path().apply {
            moveTo(cx, cy - dpF(11f))
            lineTo(cx + dpF(24f), cy)
            lineTo(cx, cy + dpF(11f))
            lineTo(cx - dpF(24f), cy)
            close()
        }
        canvas.drawPath(capTop, fillPaint)
        strokePaint.color = withAlpha(theme.accentText, 34)
        strokePaint.strokeWidth = dpF(1.6f)
        canvas.drawLine(cx + dpF(21f), cy + dpF(2f), cx + dpF(21f), cy + dpF(16f), strokePaint)
        canvas.drawCircle(cx + dpF(21f), cy + dpF(18f), dpF(2.2f), fillPaint)

        strokePaint.color = withAlpha(theme.accent, 28)
        strokePaint.strokeWidth = dpF(1.8f)
        val bx = w * 0.22f
        val by = h * 0.91f
        val leftPage = Path().apply {
            moveTo(bx, by)
            quadTo(bx - dpF(24f), by - dpF(14f), bx - dpF(48f), by - dpF(4f))
        }
        val rightPage = Path().apply {
            moveTo(bx, by)
            quadTo(bx + dpF(24f), by - dpF(14f), bx + dpF(48f), by - dpF(4f))
        }
        canvas.drawPath(leftPage, strokePaint)
        canvas.drawPath(rightPage, strokePaint)
    }

    private fun drawCyberMotif(canvas: Canvas, w: Float, h: Float) {
        strokePaint.color = withAlpha(theme.accentText, 30)
        strokePaint.strokeWidth = dpF(1.1f)
        val traces = listOf(
            Path().apply { moveTo(w * 0.65f, 0f); lineTo(w * 0.65f, h * 0.12f); lineTo(w * 0.78f, h * 0.18f); lineTo(w, h * 0.18f) },
            Path().apply { moveTo(w * 0.76f, 0f); lineTo(w * 0.76f, h * 0.09f); lineTo(w * 0.88f, h * 0.14f) },
            Path().apply { moveTo(0f, h * 0.86f); lineTo(w * 0.22f, h * 0.86f); lineTo(w * 0.30f, h * 0.94f); lineTo(w * 0.30f, h) }
        )
        traces.forEach { canvas.drawPath(it, strokePaint) }
        fillPaint.color = withAlpha(theme.accentText, 48)
        canvas.drawCircle(w * 0.88f, h * 0.14f, dpF(2.5f), fillPaint)
        canvas.drawCircle(w * 0.22f, h * 0.86f, dpF(2.5f), fillPaint)
    }

    private fun drawAutoGearMotif(canvas: Canvas, w: Float, h: Float) {
        val cx = w * 0.86f
        val cy = h * 0.20f
        val outerR = dpF(34f)
        val innerR = dpF(24f)
        val toothEnd = dpF(39f)
        strokePaint.color = withAlpha(theme.accentText, 28)
        strokePaint.strokeWidth = dpF(1.6f)
        canvas.drawCircle(cx, cy, outerR, strokePaint)
        strokePaint.strokeWidth = dpF(1f)
        strokePaint.pathEffect = gearDash
        canvas.drawCircle(cx, cy, innerR, strokePaint)
        strokePaint.pathEffect = null

        for (deg in 0 until 360 step 30) {
            val rad = Math.toRadians(deg.toDouble())
            val x1 = cx + (outerR * cos(rad)).toFloat()
            val y1 = cy + (outerR * sin(rad)).toFloat()
            val x2 = cx + (toothEnd * cos(rad)).toFloat()
            val y2 = cy + (toothEnd * sin(rad)).toFloat()
            canvas.drawLine(x1, y1, x2, y2, strokePaint)
        }
    }

    private fun drawFourPointStar(canvas: Canvas, cx: Float, cy: Float, r: Float, paint: Paint) {
        val inner = r * 0.30f
        val path = Path().apply {
            moveTo(cx, cy - r)
            lineTo(cx + inner, cy - inner)
            lineTo(cx + r, cy)
            lineTo(cx + inner, cy + inner)
            lineTo(cx, cy + r)
            lineTo(cx - inner, cy + inner)
            lineTo(cx - r, cy)
            lineTo(cx - inner, cy - inner)
            close()
        }
        canvas.drawPath(path, paint)
    }
}
