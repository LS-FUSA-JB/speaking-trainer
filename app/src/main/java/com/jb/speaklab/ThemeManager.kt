package com.jb.speaklab

import android.graphics.Color

data class AppTheme(
    val id: Int,
    val title: String,
    val description: String,
    val isDark: Boolean,
    val bg: Int,
    val cardBg: Int,
    val surfaceMuted: Int,
    val navBg: Int,
    val divider: Int,
    val textPrimary: Int,
    val textSecondary: Int,
    val textTertiary: Int,
    val accent: Int,
    val accentSoft: Int,
    val accentText: Int,
    val onAccent: Int,
    val partnerBubbleBg: Int,
    val success: Int,
    val successSoft: Int,
    val doneBg: Int,
    val progBg: Int,
    val warning: Int,
    val danger: Int,
    val dangerSoft: Int,
    val wordGreen: Int,
    val wordYellow: Int,
    val wordRed: Int
)

/**
 * 상용 스피킹 앱 기준 3종 디자인 테마 시스템.
 * - 기본값(0): 웜 오프화이트 (말해보카 스타일 · 부드러운 아이보리)
 * - 1: 클린 라이트 (스픽·토스 스타일)
 * - 2: 퓨어 미니멀 다크 (ChatGPT 보이스·ELSA 스타일)
 */
object ThemeRegistry {

    private fun c(hex: String): Int = Color.parseColor(hex)

    val themes: List<AppTheme> = listOf(
        // 0. 웜 오프화이트 (기본)
        AppTheme(
            id = 0,
            title = "웜 오프화이트 (기본)",
            description = "말해보카 스타일의 부드러운 아이보리 화면",
            isDark = false,
            bg = c("#FAF7F2"),
            cardBg = c("#FFFFFF"),
            surfaceMuted = c("#F1EBE1"),
            navBg = c("#FFFFFF"),
            divider = c("#E8E0D4"),
            textPrimary = c("#1C1917"),
            textSecondary = c("#57534E"),
            textTertiary = c("#A8A29E"),
            accent = c("#C2651A"),
            accentSoft = c("#FEF3E7"),
            accentText = c("#9A4D10"),
            onAccent = c("#FFFFFF"),
            partnerBubbleBg = c("#F3ECE1"),
            success = c("#15803D"),
            successSoft = c("#F0FDF4"),
            doneBg = c("#DCFCE7"),
            progBg = c("#FFF7ED"),
            warning = c("#B45309"),
            danger = c("#DC2626"),
            dangerSoft = c("#FEF2F2"),
            wordGreen = c("#15803D"),
            wordYellow = c("#B45309"),
            wordRed = c("#DC2626")
        ),
        // 1. 클린 라이트
        AppTheme(
            id = 1,
            title = "클린 라이트",
            description = "스픽·토스 스타일의 깔끔한 라이트 화면",
            isDark = false,
            bg = c("#F5F7FA"),
            cardBg = c("#FFFFFF"),
            surfaceMuted = c("#ECEFF4"),
            navBg = c("#FFFFFF"),
            divider = c("#E5E7EB"),
            textPrimary = c("#111827"),
            textSecondary = c("#4B5563"),
            textTertiary = c("#9CA3AF"),
            accent = c("#2563EB"),
            accentSoft = c("#EFF6FF"),
            accentText = c("#1D4ED8"),
            onAccent = c("#FFFFFF"),
            partnerBubbleBg = c("#EAEFF7"),
            success = c("#059669"),
            successSoft = c("#ECFDF5"),
            doneBg = c("#DCFCE7"),
            progBg = c("#EFF6FF"),
            warning = c("#D97706"),
            danger = c("#DC2626"),
            dangerSoft = c("#FEF2F2"),
            wordGreen = c("#059669"),
            wordYellow = c("#B45309"),
            wordRed = c("#DC2626")
        ),
        // 2. 퓨어 미니멀 다크
        AppTheme(
            id = 2,
            title = "퓨어 미니멀 다크",
            description = "ChatGPT·ELSA 스타일의 눈이 편한 다크 화면",
            isDark = true,
            bg = c("#0E1015"),
            cardBg = c("#171A22"),
            surfaceMuted = c("#222632"),
            navBg = c("#14171F"),
            divider = c("#262B38"),
            textPrimary = c("#F9FAFB"),
            textSecondary = c("#A1A9B8"),
            textTertiary = c("#6B7280"),
            accent = c("#3B82F6"),
            accentSoft = c("#1A263D"),
            accentText = c("#93C5FD"),
            onAccent = c("#FFFFFF"),
            partnerBubbleBg = c("#1E222D"),
            success = c("#10B981"),
            successSoft = c("#102921"),
            doneBg = c("#0F2E22"),
            progBg = c("#17233B"),
            warning = c("#F59E0B"),
            danger = c("#F87171"),
            dangerSoft = c("#2D161A"),
            wordGreen = c("#34D399"),
            wordYellow = c("#FBBF24"),
            wordRed = c("#F87171")
        )
    )

    fun get(index: Int): AppTheme = themes[index.coerceIn(0, themes.lastIndex)]

    fun envIconRes(env: String): Int = when {
        env.contains("개인연습") || env.contains("개인") || env.contains("스피킹연습") -> R.drawable.ic_env_personal
        env.contains("기능안전") || env.contains("26262") || env.contains("fusa", true) || env.contains("안전") -> R.drawable.ic_env_safety
        env.contains("사이버") || env.contains("보안") || env.contains("21434") || env.contains("cyber", true) -> R.drawable.ic_env_shield
        env.contains("공항") || env.contains("비행") -> R.drawable.ic_env_flight
        env.contains("호텔") || env.contains("숙박") -> R.drawable.ic_env_hotel
        env.contains("식당") || env.contains("카페") -> R.drawable.ic_env_cafe
        env.contains("교통") || env.contains("길찾기") -> R.drawable.ic_env_transit
        env.contains("쇼핑") || env.contains("편의") -> R.drawable.ic_env_shop
        env.contains("사무실") || env.contains("업무") -> R.drawable.ic_env_office
        env.contains("집") || env.contains("일상") -> R.drawable.ic_env_home
        env.contains("친구") || env.contains("모임") -> R.drawable.ic_env_party
        env.contains("학교") || env.contains("학원") -> R.drawable.ic_env_school
        else -> R.drawable.ic_folder
    }

    fun envSubtitle(env: String): String = when (env) {
        "공항·비행" -> "체크인 · 보안 · 기내"
        "호텔·숙박" -> "예약 · 어메니티 · 문의"
        "식당·카페" -> "주문 · 추천 · 계산"
        "교통·길찾기" -> "지하철 · 택시 · 렌터카"
        "쇼핑·편의" -> "사이즈 · 교환 · 약국"
        "사무실·업무" -> "회의 · 일정 · 협업"
        "집·일상" -> "생활 · 배달 · 계획"
        "친구집·모임" -> "초대 · 수다 · 약속"
        "학교·학원" -> "수업 · 과제 · 스터디"
        "기능안전" -> "ISO 26262 · HARA · HIL · 심사"
        "사이버보안" -> "ISO/SAE 21434 · TARA · 침투테스트"
        "개인연습" -> "날짜별 영어 말하기 연습 기록"
        else -> "맞춤 문장 연습"
    }
}
