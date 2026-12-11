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
         * Midas 0.47 "맑음": 옅은 회색 바탕 위 흰 카드, 먹 글자, 강조는 에메랄드 하나 (돈이 자라는 색).
         * 그라데이션·빛 없이 깔끔하게. 수입은 파랑, 지출은 빨강 (가계부 관례), 게임(모의 지갑·집)은 보라.
         */
        val Light = DonPalette(
            dark = false,
            bg = Color(0xFFF2F4F6), surface = Color(0xFFFFFFFF), surfaceAlt = Color(0xFFF0F2F5),
            ink = Color(0xFF191F28), inkSoft = Color(0xFF4E5968), inkMuted = Color(0xFF636E7C), inkFaint = Color(0xFFB0B8C1),
            line = Color(0xFFE5E8EB), onInk = Color(0xFFFFFFFF),
            real = Color(0xFF087F57), realDeep = Color(0xFF06664A), realSurface = Color(0xFFEAF7F1),
            game = Color(0xFF6E4CE0), gameDeep = Color(0xFF4E2FBF), gameSurface = Color(0xFFF1EDFD),
            highlight = Color(0xFFF2A900),
            income = Color(0xFF2B6BE6), expense = Color(0xFFD92D33), transfer = Color(0xFF8B95A1),
            warn = Color(0xFFD92D33), warnSurface = Color(0xFFFDECEC), good = Color(0xFF087F57), goodSurface = Color(0xFFEAF7F1),
            fire = Color(0xFFE8590C), fireSurface = Color(0xFFFFF0E6), track = Color(0xFFECEFF2),
            realFill = Color(0xFF087F57), gameFill = Color(0xFF6345D6), goodFill = Color(0xFF087F57), warnFill = Color(0xFFD2282E),
        )

        /** 어두운 화면: 푸른 기 도는 먹색 바탕, 카드는 한 단계 밝게. 강조색은 글자용으로 밝게, 흰 글자 버튼은 진하게 */
        val Dark = DonPalette(
            dark = true,
            bg = Color(0xFF0E1013), surface = Color(0xFF17191E), surfaceAlt = Color(0xFF22252B),
            ink = Color(0xFFECEEF1), inkSoft = Color(0xFFC2C7CF), inkMuted = Color(0xFF8D95A1), inkFaint = Color(0xFF4C535D),
            line = Color(0xFF2A2E35), onInk = Color(0xFF121418),
            real = Color(0xFF3DD29C), realDeep = Color(0xFF7FE6C1), realSurface = Color(0xFF0F2A21),
            game = Color(0xFFA48BFF), gameDeep = Color(0xFFC9B9FF), gameSurface = Color(0xFF211B36),
            highlight = Color(0xFFFFC53D),
            income = Color(0xFF6FA2FF), expense = Color(0xFFFF6B6E), transfer = Color(0xFF8D95A1),
            warn = Color(0xFFFF6B6E), warnSurface = Color(0xFF3A1A1C), good = Color(0xFF3DD29C), goodSurface = Color(0xFF0F2A21),
            fire = Color(0xFFFF922B), fireSurface = Color(0xFF3A2612), track = Color(0xFF262A31),
            realFill = Color(0xFF087F57), gameFill = Color(0xFF6345D6), goodFill = Color(0xFF087F57), warnFill = Color(0xFFD2282E),
        )
    }
}

/** 화면 색 모드 (설정) */
enum class ThemeMode(val label: String) { SYSTEM("폰 설정 따라"), LIGHT("밝게"), DARK("어둡게") }

/**
 * 색. 옅은 회색 바탕 위에 흰 카드를 올리는 화면 (어둡게 모드에서는 먹색 바탕 위 짙은 카드).
 * 현실 돈(원)은 에메랄드, 게임(모의 지갑·집)은 보라 카드로 나눈다. 두 영역이 섞여 보이면 안 된다.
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
    val Toast: Color get() = if (palette.dark) Color(0xFF2E3239) else Color(0xFF191F28)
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
