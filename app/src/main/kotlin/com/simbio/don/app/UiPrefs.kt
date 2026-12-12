package com.simbio.don.app

import android.content.Context
import android.content.res.Configuration
import android.provider.Settings
import com.simbio.don.app.ui.DonPalette
import com.simbio.don.app.ui.ThemeAccent
import com.simbio.don.app.ui.ThemeBg
import com.simbio.don.app.ui.ThemeMode

/** 화면 설정 (이 폰에만): 밝게·어둡게, 화면 효과, 누를 때 진동 */
object UiPrefs {
    private const val PREFS = "ui"
    private fun prefs(c: Context) = c.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun themeMode(c: Context): ThemeMode =
        prefs(c).getString("theme", null)?.let { n -> ThemeMode.entries.firstOrNull { it.name == n } } ?: ThemeMode.SYSTEM

    fun setThemeMode(c: Context, m: ThemeMode) = prefs(c).edit().putString("theme", m.name).apply()

    /** 폰이 어둡게 모드인지 */
    fun systemDark(c: Context): Boolean =
        (c.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES

    fun dark(c: Context, mode: ThemeMode = themeMode(c)): Boolean = when (mode) {
        ThemeMode.SYSTEM -> systemDark(c)
        ThemeMode.LIGHT -> false
        ThemeMode.DARK -> true
    }

    /** 바탕색 (0.50, 기본 양피지) */
    fun themeBg(c: Context): ThemeBg =
        prefs(c).getString("theme_bg", null)?.let { n -> ThemeBg.entries.firstOrNull { it.name == n } } ?: ThemeBg.PARCHMENT

    fun setThemeBg(c: Context, b: ThemeBg) = prefs(c).edit().putString("theme_bg", b.name).apply()

    /** 강조색 (0.50, 기본 옛 금) */
    fun themeAccent(c: Context): ThemeAccent =
        prefs(c).getString("theme_accent", null)?.let { n -> ThemeAccent.entries.firstOrNull { it.name == n } } ?: ThemeAccent.GOLD

    fun setThemeAccent(c: Context, a: ThemeAccent) = prefs(c).edit().putString("theme_accent", a.name).apply()

    fun palette(c: Context): DonPalette = DonPalette.of(dark(c), themeBg(c), themeAccent(c))

    /** 폰 설정에서 애니메이션을 껐는지 ("애니메이션 효과 제거"·개발자 옵션 배율 0) */
    fun systemAnimationsOff(c: Context): Boolean =
        runCatching { Settings.Global.getFloat(c.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f }.getOrDefault(false)

    /** 폰에서 애니메이션을 꺼도 이 앱의 화면 효과는 보이게 */
    fun effectsAlways(c: Context): Boolean = prefs(c).getBoolean("effects_always", false)

    fun setEffectsAlways(c: Context, on: Boolean) = prefs(c).edit().putBoolean("effects_always", on).apply()

    /** 누를 때 짧은 진동 */
    fun haptics(c: Context): Boolean = prefs(c).getBoolean("haptics", true)

    fun setHaptics(c: Context, on: Boolean) = prefs(c).edit().putBoolean("haptics", on).apply()

    /** 위젯 색 (폰 설정 따라 · 밝게 · 어둡게) */
    fun widgetTheme(c: Context): ThemeMode =
        prefs(c).getString("widget_theme", null)?.let { n -> ThemeMode.entries.firstOrNull { it.name == n } } ?: ThemeMode.SYSTEM

    fun setWidgetTheme(c: Context, m: ThemeMode) = prefs(c).edit().putString("widget_theme", m.name).apply()

    /** 위젯 바탕 불투명도 (0 = 투명 ~ 100) */
    fun widgetOpacity(c: Context): Int = prefs(c).getInt("widget_opacity", 100).coerceIn(0, 100)

    fun setWidgetOpacity(c: Context, v: Int) = prefs(c).edit().putInt("widget_opacity", v.coerceIn(0, 100)).apply()

    /** 캘린더 탭에 가계부(날마다 쓴 돈·그날 기록)도 보이기 */
    fun calendarMoney(c: Context): Boolean = prefs(c).getBoolean("calendar_money", true)

    fun setCalendarMoney(c: Context, on: Boolean) = prefs(c).edit().putBoolean("calendar_money", on).apply()

}
