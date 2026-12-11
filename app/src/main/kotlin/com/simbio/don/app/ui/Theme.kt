package com.simbio.don.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.size
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Text
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import com.simbio.don.app.ui.kit.card

/** 한 벌의 색 (밝게 · 어둡게) */
class DonPalette(
    val dark: Boolean,
    val bg: Color,
    val surface: Color,
    val surfaceAlt: Color,
    val ink: Color,
    val inkSoft: Color,
    val inkMuted: Color,
    val inkFaint: Color,
    val line: Color,
    val onInk: Color,
    val real: Color,
    val realDeep: Color,
    val realSurface: Color,
    val game: Color,
    val gameDeep: Color,
    val gameSurface: Color,
    val highlight: Color,
    val income: Color,
    val expense: Color,
    val transfer: Color,
    val warn: Color,
    val warnSurface: Color,
    val good: Color,
    val goodSurface: Color,
    val fire: Color,
    val fireSurface: Color,
    val track: Color,
    /** 흰 글자를 올리는 버튼 바탕 (글자가 잘 읽히게 4.5:1 넘게 진하게) */
    val realFill: Color = real,
    val gameFill: Color = game,
    val goodFill: Color = good,
    val warnFill: Color = warn,
) {
    companion object {
        /**
         * Midas 0.48 (신화 시리즈 바탕 — Helios·Mneme와 같은 양피지·상아·먹, docs/icon-series.md): 강조는 아이콘의 옛 금.
         * 수입은 청금석 파랑, 지출은 로마 빨강, 좋음은 월계수 초록, 게임(모의 지갑·집)은 보라. 0.47의 게이지·모션·빠른 기록은 그대로
         */
        val Light = DonPalette(
            dark = false,
            bg = Color(0xFFF4F0E6), surface = Color(0xFFFFFDF8), surfaceAlt = Color(0xFFEFE9DC),
            ink = Color(0xFF1E1B16), inkSoft = Color(0xFF4A4439), inkMuted = Color(0xFF6B6356), inkFaint = Color(0xFFB3AA99),
            line = Color(0xFFE2DACA), onInk = Color(0xFFFFFDF8),
            real = Color(0xFF8A6A1F), realDeep = Color(0xFF6B5016), realSurface = Color(0xFFF6EDD6),
            game = Color(0xFF7A4A8C), gameDeep = Color(0xFF5B3069), gameSurface = Color(0xFFF5EEF6),
            highlight = Color(0xFFC9A227),
            income = Color(0xFF2F5D9E), expense = Color(0xFFB3362C), transfer = Color(0xFF8E877A),
            warn = Color(0xFFB3362C), warnSurface = Color(0xFFFBEDEA), good = Color(0xFF3F6B2A), goodSurface = Color(0xFFEEF4E6),
            fire = Color(0xFFC25A16), fireSurface = Color(0xFFFBEEE2), track = Color(0xFFEEE8DC),
            realFill = Color(0xFF8A6A1F), gameFill = Color(0xFF6E3F80), goodFill = Color(0xFF3F6B2A), warnFill = Color(0xFFA8322A),
        )

        /** 어두운 화면: 따뜻한 먹색 바탕, 카드는 한 단계 밝게, 글자는 상아색. 금은 글자용으로 밝게, 흰 글자 버튼은 진한 금 */
        val Dark = DonPalette(
            dark = true,
            bg = Color(0xFF11100D), surface = Color(0xFF1C1A16), surfaceAlt = Color(0xFF282520),
            ink = Color(0xFFEFE9DC), inkSoft = Color(0xFFC8BFAD), inkMuted = Color(0xFF9A917F), inkFaint = Color(0xFF625B4F),
            line = Color(0xFF36322B), onInk = Color(0xFF1E1B16),
            real = Color(0xFFD8B45C), realDeep = Color(0xFFEBD08A), realSurface = Color(0xFF2C2414),
            game = Color(0xFFB892C9), gameDeep = Color(0xFFD6BEE2), gameSurface = Color(0xFF261D2B),
            highlight = Color(0xFFE3BE4F),
            income = Color(0xFF7EA6E0), expense = Color(0xFFE8766B), transfer = Color(0xFF8E877A),
            warn = Color(0xFFE8766B), warnSurface = Color(0xFF3A1F1B), good = Color(0xFF8DBA6A), goodSurface = Color(0xFF1D2A17),
            fire = Color(0xFFE99155), fireSurface = Color(0xFF3A2717), track = Color(0xFF2A2722),
            // 어두운 화면의 금·보라·초록·빨강은 글자용으로 밝아서, 흰 글자를 올리는 버튼은 진하게
            realFill = Color(0xFF8A6A1F), gameFill = Color(0xFF6E3F80), goodFill = Color(0xFF3F6B2A), warnFill = Color(0xFFA8322A),
        )
    }
}

/** 화면 색 모드 (설정) */
enum class ThemeMode(val label: String) { SYSTEM("폰 설정 따라"), LIGHT("밝게"), DARK("어둡게") }

/**
 * 색. 양피지 바탕 위에 상아 카드를 올리는 화면 (어둡게 모드에서는 따뜻한 먹색 바탕 위 짙은 카드) — 신화 시리즈(Midas·Mneme·Helios) 공통 바탕.
 * 현실 돈(원)은 옛 금(아이콘 색), 게임(모의 지갑·집)은 보라 카드로 나눈다. 두 영역이 섞여 보이면 안 된다.
 * 지금 색 벌은 [palette] — 앱이 켜질 때와 설정을 바꿀 때 바꾸고, 읽는 화면은 저절로 다시 그려진다.
 */
object DonColors {
    var palette by mutableStateOf(DonPalette.Light)

    val dark: Boolean get() = palette.dark

    /** 화면 바탕 */
    val Bg: Color get() = palette.bg

    /** 카드 */
    val Surface: Color get() = palette.surface

    /** 입력칸·보조 버튼 바탕 */
    val SurfaceAlt: Color get() = palette.surfaceAlt

    val Ink: Color get() = palette.ink
    val InkSoft: Color get() = palette.inkSoft
    val InkMuted: Color get() = palette.inkMuted
    val InkFaint: Color get() = palette.inkFaint
    val Line: Color get() = palette.line

    /** [Ink]를 바탕으로 쓸 때 그 위 글자 (밝게: 흰색, 어둡게: 검정) */
    val OnInk: Color get() = palette.onInk

    /** 현실 돈 */
    val Real: Color get() = palette.real
    val RealDeep: Color get() = palette.realDeep
    val RealSurface: Color get() = palette.realSurface

    /** 게임 */
    val Game: Color get() = palette.game
    val GameDeep: Color get() = palette.gameDeep
    val GameSurface: Color get() = palette.gameSurface

    /** 별·뱃지 */
    val Highlight: Color get() = palette.highlight

    /** 가계부 금액: 수입 청금석 파랑, 지출 빨강, 이체 회색 (가계부 앱 관례) */
    val Income: Color get() = palette.income
    val Expense: Color get() = palette.expense
    val Transfer: Color get() = palette.transfer

    val Warn: Color get() = palette.warn
    val WarnSurface: Color get() = palette.warnSurface
    val Good: Color get() = palette.good
    val GoodSurface: Color get() = palette.goodSurface

    /** 연속 기록 불꽃 */
    val Fire: Color get() = palette.fire
    val FireSurface: Color get() = palette.fireSurface

    /** 막대 바탕·눈금 */
    val Track: Color get() = palette.track

    /** 흰 글자 버튼 바탕 (두 모드 모두 글자가 잘 읽히게) */
    val RealFill: Color get() = palette.realFill
    val GameFill: Color get() = palette.gameFill
    val GoodFill: Color get() = palette.goodFill
    val WarnFill: Color get() = palette.warnFill

    /** 글자색으로 쓰던 강조색 → 흰 글자를 올릴 버튼 바탕 */
    fun fillFor(c: Color): Color = when (c) {
        palette.real, palette.income -> palette.realFill
        palette.game -> palette.gameFill
        palette.good -> palette.goodFill
        palette.warn, palette.expense -> palette.warnFill
        else -> c
    }

    /** 스낵바 (두 모드 모두 짙은 바탕) */
    val Toast: Color get() = if (palette.dark) Color(0xFF3A352D) else Color(0xFF1E1B16)
}

private fun Typography.tuned(): Typography {
    // 줄 높이를 모두 글자 크기 비례(em)로: 큰 글자가 두 줄이 돼도 겹치지 않고,
    // 머티리얼 입력창이 스타일 사이를 섞을 때 단위가 같아야 한다
    // 숫자는 고정폭(tnum): 금액이 바뀌거나 굴러가도 글자 폭이 흔들리지 않고, 줄마다 자리가 맞는다
    fun TextStyle.g() = copy(lineHeight = 1.4.em, letterSpacing = (-0.01).em, fontFeatureSettings = "tnum")
    return copy(
        displayLarge = displayLarge.g(), displayMedium = displayMedium.g(), displaySmall = displaySmall.g(),
        headlineLarge = headlineLarge.g(), headlineMedium = headlineMedium.g(), headlineSmall = headlineSmall.g(),
        titleLarge = titleLarge.g(), titleMedium = titleMedium.g(), titleSmall = titleSmall.g(),
        bodyLarge = bodyLarge.g().copy(fontSize = 15.sp),
        bodyMedium = bodyMedium.g(), bodySmall = bodySmall.g(),
        labelLarge = labelLarge.g(), labelMedium = labelMedium.g(), labelSmall = labelSmall.g(),
    )
}

@Composable
fun DonTheme(content: @Composable () -> Unit) {
    val scheme = if (DonColors.dark) darkColorScheme(
        primary = DonColors.Real,
        onPrimary = Color.White,
        primaryContainer = DonColors.RealSurface,
        onPrimaryContainer = DonColors.RealDeep,
        secondary = DonColors.Game,
        onSecondary = Color.White,
        secondaryContainer = DonColors.GameSurface,
        onSecondaryContainer = DonColors.GameDeep,
        background = DonColors.Bg,
        onBackground = DonColors.Ink,
        surface = DonColors.Surface,
        onSurface = DonColors.Ink,
        surfaceVariant = DonColors.SurfaceAlt,
        onSurfaceVariant = DonColors.InkSoft,
        surfaceContainer = DonColors.Surface,
        surfaceContainerLow = DonColors.Surface,
        surfaceContainerHigh = DonColors.SurfaceAlt,
        surfaceContainerHighest = DonColors.SurfaceAlt,
        surfaceContainerLowest = DonColors.Bg,
        outline = DonColors.InkFaint,
        outlineVariant = DonColors.Line,
        error = DonColors.Warn,
        inverseSurface = DonColors.Ink,
        inverseOnSurface = DonColors.OnInk,
    ) else lightColorScheme(
            primary = DonColors.Real,
            onPrimary = Color.White,
            primaryContainer = DonColors.RealSurface,
            onPrimaryContainer = DonColors.RealDeep,
            secondary = DonColors.Game,
            onSecondary = Color.White,
            secondaryContainer = DonColors.GameSurface,
            onSecondaryContainer = DonColors.GameDeep,
            background = DonColors.Bg,
            onBackground = DonColors.Ink,
            surface = DonColors.Surface,
            onSurface = DonColors.Ink,
            surfaceVariant = DonColors.SurfaceAlt,
            onSurfaceVariant = DonColors.InkSoft,
            surfaceContainer = DonColors.Surface,
            surfaceContainerLow = DonColors.Surface,
            surfaceContainerHigh = DonColors.Surface,
            surfaceContainerHighest = DonColors.SurfaceAlt,
            surfaceContainerLowest = DonColors.Surface,
            outline = DonColors.InkFaint,
            outlineVariant = DonColors.Line,
            error = DonColors.Warn,
        )
    MaterialTheme(
        colorScheme = scheme,
        typography = Typography().tuned(),
        shapes = Shapes(
            extraSmall = RoundedCornerShape(8.dp),
            small = RoundedCornerShape(10.dp),
            medium = RoundedCornerShape(14.dp),
            large = RoundedCornerShape(20.dp),
            extraLarge = RoundedCornerShape(28.dp),
        ),
        content = content,
    )
}

/** 카드 제목 줄: (선택) 아이콘 + 제목 + 오른쪽 끝 무엇이든 */
@Composable
fun PanelTitle(
    title: String,
    color: Color = DonColors.Ink,
    icon: (@Composable () -> Unit)? = null,
    trailing: (@Composable () -> Unit)? = null,
) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        icon?.let {
            it()
            Spacer(Modifier.width(6.dp))
        }
        Text(title, color = color, fontWeight = FontWeight.Bold, fontSize = 16.sp, letterSpacing = (-0.01).em, modifier = Modifier.weight(1f))
        trailing?.invoke()
    }
}

/** 실제 내 돈 영역 (흰 카드) */
@Composable
fun RealCard(
    title: String,
    modifier: Modifier = Modifier,
    icon: (@Composable () -> Unit)? = null,
    trailing: (@Composable () -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    Column(modifier.fillMaxWidth().card().padding(horizontal = 18.dp, vertical = 16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        PanelTitle(title, DonColors.Ink, icon, trailing)
        content()
    }
}

/** 게임 영역 (옅은 보라 카드) */
@Composable
fun GameCard(
    title: String,
    modifier: Modifier = Modifier,
    icon: (@Composable () -> Unit)? = null,
    trailing: (@Composable () -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    Column(modifier.fillMaxWidth().card(DonColors.GameSurface).padding(horizontal = 18.dp, vertical = 16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        PanelTitle(title, DonColors.GameDeep, icon, trailing)
        content()
    }
}

/** 화면 제목 */
@Composable
fun ScreenTitle(text: String, modifier: Modifier = Modifier, trailing: (@Composable () -> Unit)? = null) {
    Row(modifier.fillMaxWidth().padding(top = 8.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(text, fontSize = 26.sp, fontWeight = FontWeight.ExtraBold, letterSpacing = (-0.02).em, color = DonColors.Ink, modifier = Modifier.weight(1f))
        trailing?.invoke()
    }
}

/** 앱 이름 "Midas" — 월계관 옆얼굴(앱 아이콘 그림)을 흰 동그라미에 넣고, 이름은 고전풍(세리프) */
@Composable
fun AppName(fontSize: androidx.compose.ui.unit.TextUnit = 22.sp, modifier: Modifier = Modifier, logo: Boolean = true) {
    Row(modifier, verticalAlignment = Alignment.CenterVertically) {
        if (logo) {
            androidx.compose.foundation.Image(
                androidx.compose.ui.res.painterResource(com.simbio.don.app.R.mipmap.ic_launcher_foreground),
                contentDescription = null,
                modifier = Modifier.size((fontSize.value * 1.7f).dp)
                    .clip(androidx.compose.foundation.shape.CircleShape)
                    .background(Color.White)
                    .border(1.dp, DonColors.Line, androidx.compose.foundation.shape.CircleShape),
            )
            Spacer(Modifier.width((fontSize.value * 0.35f).dp))
        }
        Text(
            "Midas",
            fontSize = fontSize,
            fontWeight = FontWeight.Bold,
            fontFamily = androidx.compose.ui.text.font.FontFamily.Serif,
            letterSpacing = 0.04.em,
            color = DonColors.Ink,
        )
    }
}

/** 한 줄 소개 */
const val TAGLINE = "쓰는 척은 마음껏, 진짜 돈은 차곡차곡"
