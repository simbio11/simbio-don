package com.simbio.don.app.widget

import android.content.Context
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import com.simbio.don.app.UiPrefs
import com.simbio.don.app.ui.DonPalette
import com.simbio.don.app.ui.ThemeAccent
import com.simbio.don.app.ui.ThemeBg
import com.simbio.don.app.ui.ThemeMode
import com.simbio.don.budget.GrassLevel

/**
 * 위젯 색: 밝게·어둡게와 바탕 투명도(0 = 투명, 100 = 꽉 참), 앱에서 고른 바탕색·강조색 (0.50).
 * 투명하게 두면 배경화면이 비치므로, 어두운 배경화면이면 "어둡게"(밝은 글자)를 고른다.
 */
data class WidgetStyle(
    val dark: Boolean,
    val opacity: Int = 100,
    val tone: ThemeBg = ThemeBg.PARCHMENT,
    val accent: ThemeAccent = ThemeAccent.GOLD,
) {
    private val p: DonPalette get() = DonPalette.of(dark, tone, accent)

    /** [c]에 투명도 [alpha](0~255)를 씌운 ARGB */
    private fun withAlpha(alpha: Int, c: Color): Int = (alpha shl 24) or (c.toArgb() and 0xFFFFFF)

    val bg: Int get() = p.surface.toArgb()

    /** 내 캐릭터 위젯 바탕 (옅은 보라) */
    val buddyBg: Int get() = if (dark) 0xFF261D2B.toInt() else 0xFFF5EEF6.toInt()
    val bgAlpha: Int get() = opacity.coerceIn(0, 100) * 255 / 100

    /** 바탕이 반 넘게 비치면 배경화면 위에서도 읽히게 흐린 글자를 한 단계씩 진하게 */
    val clear: Boolean get() = opacity < 50

    /** 비치는 바탕에서 글자 둘레에 두르는 테두리 색 (글자와 반대 밝기) */
    val halo: Int get() = if (dark) withAlpha(0xE6, p.bg) else withAlpha(0xEB, p.surface)

    /** 비치는 바탕에서 달력 칸 뒤에 까는 반투명 바탕 (밖의 날은 더 옅게) */
    val scrim: Int get() = withAlpha(0xD9, p.surface)
    val scrimFaint: Int get() = withAlpha(0x8C, p.surface)

    /** 비치는 바탕: 배경화면 위 흰 글자 + 그림자 (시스템 위젯처럼), 색은 밝은 쪽 */
    private val light: Boolean get() = dark || clear

    val ink: Int get() = if (clear) 0xFFFFFFFF.toInt() else p.ink.toArgb()
    val inkSoft: Int get() = if (clear) 0xF2FFFFFF.toInt() else p.inkSoft.toArgb()
    val inkMuted: Int get() = if (clear) 0xE0FFFFFF.toInt() else p.inkMuted.toArgb()
    val inkFaint: Int get() = if (clear) 0xA6FFFFFF.toInt() else p.inkFaint.toArgb()

    /** 강조 (비치는 바탕에서는 어둡게 모드의 밝은 강조) */
    val real: Int get() = if (clear) DonPalette.of(true, tone, accent).realDeep.toArgb() else p.real.toArgb()
    val expense: Int get() = if (clear) 0xFFFF9198.toInt() else if (dark) 0xFFE8766B.toInt() else 0xFFB3362C.toInt()
    val good: Int get() = if (clear) 0xFF6FE3A6.toInt() else if (dark) 0xFF8DBA6A.toInt() else 0xFF3F6B2A.toInt()
    val goodSurface: Int get() = if (dark) 0xFF1D2A17.toInt() else 0xFFEEF4E6.toInt()
    val game: Int get() = if (dark) 0xFFD6BEE2.toInt() else 0xFF5B3069.toInt()

    /** 수입·환불 (파랑) */
    val income: Int get() = if (clear) 0xFF9CC2FF.toInt() else p.income.toArgb()

    /** 이체 (회색) */
    val transfer: Int get() = if (clear) 0xD9FFFFFF.toInt() else p.transfer.toArgb()

    /** + 버튼 바탕: 흰 글자가 올라가는 진한 강조 (0.51, 고른 강조색을 따른다) */
    val fill: Int get() = p.realFill.toArgb()

    /** 막대 바탕 (비치는 바탕에서는 옅은 흰 유리) */
    val track: Int get() = if (clear) 0x38FFFFFF else p.track.toArgb()

    /** 목록 한 줄 바탕과 투명도 (0.51): 꽉 찬 바탕이면 한 단계 진한 칸, 비치면 옅은 검은 유리 */
    val rowBg: Int get() = if (clear) 0xFF000000.toInt() else p.surfaceAlt.toArgb()
    val rowAlpha: Int get() = if (clear) 0x3D else bgAlpha

    /** 달력 칸 바탕: 그날 잔디 색을 흐리게 (덜 쓸수록 조금 더 진한 초록, 넘긴 날은 옅은 빨강) */
    fun grassFaint(level: GrassLevel): Int = if (dark) {
        when (level) {
            GrassLevel.EMPTY -> p.track.toArgb()
            GrassLevel.OK -> 0xFF1B2E24.toInt()
            GrassLevel.LOW -> 0xFF1D3D2A.toInt()
            GrassLevel.NO_SPEND -> 0xFF1F4D31.toInt()
            GrassLevel.OVER -> 0xFF4A2A2A.toInt()
        }
    } else {
        when (level) {
            GrassLevel.EMPTY -> p.surfaceAlt.toArgb()
            GrassLevel.OK -> 0xFFEDF9EF.toInt()
            GrassLevel.LOW -> 0xFFDDF4E3.toInt()
            GrassLevel.NO_SPEND -> 0xFFC9EDD4.toInt()
            GrassLevel.OVER -> 0xFFFFE5E1.toInt()
        }
    }

    /** 깃허브 잔디 색: 무지출이 가장 진하다 (어둡게는 가장 밝다) */
    fun grass(level: GrassLevel): Int = if (light) {
        when (level) {
            // 비치는 바탕에서는 빈칸을 옅은 흰 유리처럼
            GrassLevel.EMPTY -> if (clear) 0x40FFFFFF else 0xFF2A2F37.toInt()
            GrassLevel.OK -> 0xFF0E4429.toInt()
            GrassLevel.LOW -> 0xFF26A641.toInt()
            GrassLevel.NO_SPEND -> 0xFF39D353.toInt()
            GrassLevel.OVER -> 0xFFA8413B.toInt()
        }
    } else {
        when (level) {
            GrassLevel.EMPTY -> 0xFFEBEDF0.toInt()
            GrassLevel.OK -> 0xFF9BE9A8.toInt()
            GrassLevel.LOW -> 0xFF40C463.toInt()
            GrassLevel.NO_SPEND -> 0xFF216E39.toInt()
            GrassLevel.OVER -> 0xFFFF9C8F.toInt()
        }
    }

    companion object {
        val Light = WidgetStyle(false)
        val Dark = WidgetStyle(true)

        /** 바탕 투명도 고르기 (설정) */
        val OPACITIES = listOf(100, 75, 50, 25, 0)

        fun of(context: Context): WidgetStyle {
            val dark = when (UiPrefs.widgetTheme(context)) {
                ThemeMode.SYSTEM -> UiPrefs.systemDark(context)
                ThemeMode.LIGHT -> false
                ThemeMode.DARK -> true
            }
            return WidgetStyle(dark, UiPrefs.widgetOpacity(context), UiPrefs.themeBg(context), UiPrefs.themeAccent(context))
        }
    }
}
