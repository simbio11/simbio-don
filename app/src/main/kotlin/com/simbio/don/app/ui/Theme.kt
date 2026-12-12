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

/** 한 벌의 색 (밝게 · 어둡게). 바탕색·강조색을 고르면 [of]로 만든다 */
data class DonPalette(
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
    /** 스낵바 바탕과 그 위 버튼 글자 (짙은 바탕 위 밝은 강조색) */
    val toast: Color = if (dark) Color(0xFF3A352D) else Color(0xFF1E1B16),
    val toastAction: Color = Color(0xFFEBD08A),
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

        /**
         * 고른 바탕색·강조색의 색 벌 (0.50). 수입 파랑·지출 빨강·좋음 초록·게임 보라 같은 뜻 있는 색은 그대로 두고
         * 바탕·카드·글자(바탕에서)와 강조(금 자리)만 바꾼다. 양피지 + 옛 금이면 [Light]·[Dark] 그대로.
         */
        fun of(dark: Boolean, bg: ThemeBg = ThemeBg.PARCHMENT, accent: ThemeAccent = ThemeAccent.GOLD): DonPalette {
            val base = if (dark) Dark else Light
            val t = if (dark) bg.dark else bg.light
            val a = if (dark) accent.dark else accent.light
            return base.copy(
                bg = Color(t.bg), surface = Color(t.surface), surfaceAlt = Color(t.surfaceAlt), line = Color(t.line), track = Color(t.track),
                ink = Color(t.ink), inkSoft = Color(t.inkSoft), inkMuted = Color(t.inkMuted), inkFaint = Color(t.inkFaint), onInk = Color(t.onInk),
                real = Color(a.real), realDeep = Color(a.realDeep), realSurface = Color(a.realSurface), realFill = Color(a.realFill),
                highlight = Color(a.highlight),
                toast = Color(t.toast), toastAction = Color(accent.dark.realDeep),
            )
        }
    }
}

/** 화면 색 모드 (설정) */
enum class ThemeMode(val label: String) { SYSTEM("폰 설정 따라"), LIGHT("밝게"), DARK("어둡게") }

/** 바탕 한 벌 (ARGB): 화면 바탕·카드·입력칸·선·막대 바탕, 그 위 글자, 스낵바 바탕 */
class Tone(
    val bg: Long, val surface: Long, val surfaceAlt: Long, val line: Long, val track: Long,
    val ink: Long, val inkSoft: Long, val inkMuted: Long, val inkFaint: Long, val onInk: Long, val toast: Long,
)

/** 강조 한 벌 (ARGB): 글자용 강조, 진한 강조, 옅은 강조 바탕, 흰 글자 버튼 바탕, 별·뱃지 */
class Accent(val real: Long, val realDeep: Long, val realSurface: Long, val realFill: Long, val highlight: Long)

/**
 * 바탕색 (설정 › 화면, 0.50). 기본은 신화 시리즈 양피지. 밝게·어둡게 둘 다 있고, 어느 강조색과 섞어도 글자 대비 4.5:1이 넘는다
 * (PaletteContrastTest). 보라 바탕은 게임(모의 지갑·집) 카드와 섞여 보여서 두지 않는다.
 */
enum class ThemeBg(val label: String, val light: Tone, val dark: Tone) {
    PARCHMENT(
        "양피지",
        Tone(0xFFF4F0E6, 0xFFFFFDF8, 0xFFEFE9DC, 0xFFE2DACA, 0xFFEEE8DC, 0xFF1E1B16, 0xFF4A4439, 0xFF6B6356, 0xFFB3AA99, 0xFFFFFDF8, 0xFF1E1B16),
        Tone(0xFF11100D, 0xFF1C1A16, 0xFF282520, 0xFF36322B, 0xFF2A2722, 0xFFEFE9DC, 0xFFC8BFAD, 0xFF9A917F, 0xFF625B4F, 0xFF1E1B16, 0xFF3A352D),
    ),
    PAPER(
        "흰 종이",
        Tone(0xFFF2F3F5, 0xFFFFFFFF, 0xFFECEEF1, 0xFFE0E3E7, 0xFFEAECEF, 0xFF191B1F, 0xFF41454C, 0xFF60656D, 0xFFABAFB6, 0xFFFFFFFF, 0xFF191B1F),
        Tone(0xFF0F1012, 0xFF1B1C1F, 0xFF27292D, 0xFF35373C, 0xFF292A2E, 0xFFECEDEF, 0xFFC4C6CB, 0xFF979BA2, 0xFF5C6067, 0xFF191B1F, 0xFF3A3C41),
    ),
    SAND(
        "모래",
        Tone(0xFFF1EEE9, 0xFFFCFBF9, 0xFFEAE6E0, 0xFFDDD8D0, 0xFFE8E4DE, 0xFF1F1D1A, 0xFF46423D, 0xFF67625B, 0xFFAFA9A1, 0xFFFCFBF9, 0xFF1F1D1A),
        Tone(0xFF121110, 0xFF1D1C1A, 0xFF292826, 0xFF373532, 0xFF2B2A27, 0xFFEEECE8, 0xFFC8C4BE, 0xFF9A958E, 0xFF605C56, 0xFF1F1D1A, 0xFF3B3936),
    ),
    SKY(
        "하늘",
        Tone(0xFFE8EFF7, 0xFFFAFCFF, 0xFFE0E9F3, 0xFFD2DDEA, 0xFFDEE7F1, 0xFF14202C, 0xFF3B4755, 0xFF586575, 0xFFA2AEBC, 0xFFFAFCFF, 0xFF14202C),
        Tone(0xFF0B1117, 0xFF16202A, 0xFF212C37, 0xFF2E3A47, 0xFF25303B, 0xFFE7EEF5, 0xFFBEC9D5, 0xFF8E9CAB, 0xFF556271, 0xFF14202C, 0xFF33404D),
    ),
    FOREST(
        "숲",
        Tone(0xFFEAF1E8, 0xFFFBFDF9, 0xFFE2EBDF, 0xFFD4E1D1, 0xFFE0E9DD, 0xFF172119, 0xFF3D4A3F, 0xFF5B695D, 0xFFA5B2A6, 0xFFFBFDF9, 0xFF172119),
        Tone(0xFF0C120D, 0xFF162018, 0xFF212B22, 0xFF2E3A2F, 0xFF252F26, 0xFFE7EEE7, 0xFFC0CBC1, 0xFF8F9C91, 0xFF566258, 0xFF172119, 0xFF333F34),
    ),
    BLOSSOM(
        "벚꽃",
        Tone(0xFFF7ECEE, 0xFFFFFBFB, 0xFFF1E3E6, 0xFFE8D5D9, 0xFFEFE1E4, 0xFF241A1C, 0xFF4C3F42, 0xFF6C5E61, 0xFFB8A8AC, 0xFFFFFBFB, 0xFF241A1C),
        Tone(0xFF140E0F, 0xFF201819, 0xFF2C2325, 0xFF3B3033, 0xFF2F2628, 0xFFF2E8EA, 0xFFCEC0C3, 0xFFA08E92, 0xFF66575B, 0xFF241A1C, 0xFF42363A),
    ),
}

/**
 * 강조색 (설정 › 화면, 0.50): 현실 돈·고른 칩·큰 버튼의 색. 기본은 아이콘의 옛 금.
 * 보라는 게임 색이라 두지 않는다 (현실 돈과 게임이 섞여 보이면 안 된다).
 */
enum class ThemeAccent(val label: String, val light: Accent, val dark: Accent) {
    GOLD("옛 금", Accent(0xFF8A6A1F, 0xFF6B5016, 0xFFF6EDD6, 0xFF8A6A1F, 0xFFC9A227), Accent(0xFFD8B45C, 0xFFEBD08A, 0xFF2C2414, 0xFF8A6A1F, 0xFFE3BE4F)),
    BLUE("파랑", Accent(0xFF1F5FBF, 0xFF184A94, 0xFFE5EEFA, 0xFF1F5FBF, 0xFFC9A227), Accent(0xFF7FAEF0, 0xFFAECBF6, 0xFF15233A, 0xFF2858A8, 0xFFE3BE4F)),
    TEAL("청록", Accent(0xFF0E7178, 0xFF0A5960, 0xFFDFF1F1, 0xFF0E7178, 0xFFC9A227), Accent(0xFF5CC4CA, 0xFF96DCE0, 0xFF102B2D, 0xFF0E6A70, 0xFFE3BE4F)),
    GREEN("초록", Accent(0xFF2E6B3F, 0xFF22522F, 0xFFE4F1E6, 0xFF2E6B3F, 0xFFC9A227), Accent(0xFF7CC48F, 0xFFA9DAB5, 0xFF152A1B, 0xFF2E6B3F, 0xFFE3BE4F)),
    ROSE("장미", Accent(0xFFA8325A, 0xFF862746, 0xFFF9E4EB, 0xFFA8325A, 0xFFC9A227), Accent(0xFFF08EAE, 0xFFF5B6CB, 0xFF3A1823, 0xFFA23055, 0xFFE3BE4F)),
    INK("먹", Accent(0xFF2B2926, 0xFF1C1B19, 0xFFE9E7E3, 0xFF2B2926, 0xFFC9A227), Accent(0xFFE6E2DA, 0xFFFFFFFF, 0xFF2E2C28, 0xFF4A4741, 0xFFE3BE4F)),
}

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
    val Toast: Color get() = palette.toast

    /** 짙은 스낵바 위 버튼 글자 (밝은 강조색) */
    val ToastAction: Color get() = palette.toastAction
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
