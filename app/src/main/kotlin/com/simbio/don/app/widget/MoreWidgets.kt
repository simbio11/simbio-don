package com.simbio.don.app.widget

import android.content.Context
import android.view.View
import android.widget.RemoteViews
import com.simbio.don.app.MainActivity
import com.simbio.don.app.R
import com.simbio.don.app.data.DonRepository
import com.simbio.don.app.data.EntryEntity
import com.simbio.don.app.data.HomeState
import com.simbio.don.app.data.enumOr
import com.simbio.don.app.data.toEntry
import com.simbio.don.app.ui.compactWon
import com.simbio.don.app.ui.entryAmountText
import com.simbio.don.app.ui.timeText
import com.simbio.don.budget.Category
import com.simbio.don.budget.EntryType
import com.simbio.don.budget.Stats
import com.simbio.don.budget.Won
import java.time.LocalDate
import java.time.temporal.ChronoUnit

/**
 * 최근 기록 (0.51): 가장 최근에 적힌 돈 기록을 한 줄씩 (분류 이모지 · 이름 · 시각 · 금액).
 * 줄 수는 위젯 높이에 맞추고 남는 높이는 줄마다 나눠 채운다. 위에 오늘 쓴 돈과 이번 주 남은 돈.
 */
class RecentWidget : DonWidget() {
    override val fallbackSize = 250f to 180f

    override suspend fun views(context: Context, id: Int, widthDp: Float, heightDp: Float): RemoteViews {
        val home = Widgets.home(context)
        val today = home?.today ?: LocalDate.now()
        val list = if (home == null) emptyList() else DonRepository.get(context).recentEntries(today, rows(heightDp, context.resources.configuration.fontScale))
        return render(context, home, list, heightDp)
    }

    /** 한 줄에 보일 것 */
    data class Line(val icon: String, val label: String, val meta: String, val amount: String)

    companion object {
        /** 줄 하나: 바탕, 이모지, 이름, 시각, 금액 */
        private val ROWS = listOf(
            intArrayOf(R.id.widget_row1, R.id.widget_row1_bg, R.id.widget_row1_icon, R.id.widget_row1_label, R.id.widget_row1_meta, R.id.widget_row1_amount),
            intArrayOf(R.id.widget_row2, R.id.widget_row2_bg, R.id.widget_row2_icon, R.id.widget_row2_label, R.id.widget_row2_meta, R.id.widget_row2_amount),
            intArrayOf(R.id.widget_row3, R.id.widget_row3_bg, R.id.widget_row3_icon, R.id.widget_row3_label, R.id.widget_row3_meta, R.id.widget_row3_amount),
            intArrayOf(R.id.widget_row4, R.id.widget_row4_bg, R.id.widget_row4_icon, R.id.widget_row4_label, R.id.widget_row4_meta, R.id.widget_row4_amount),
            intArrayOf(R.id.widget_row5, R.id.widget_row5_bg, R.id.widget_row5_icon, R.id.widget_row5_label, R.id.widget_row5_meta, R.id.widget_row5_amount),
            intArrayOf(R.id.widget_row6, R.id.widget_row6_bg, R.id.widget_row6_icon, R.id.widget_row6_label, R.id.widget_row6_meta, R.id.widget_row6_amount),
        )

        /** 가장 많이 보일 줄 */
        val MAX_ROWS: Int get() = ROWS.size

        /** 위아래 여백 24 + 제목 두 줄 38(폰 글자 크기만큼) + 줄마다 34dp(틈 4 포함)로 몇 줄 들어가는지 (1~6) */
        fun rows(heightDp: Float, fontScale: Float = 1f): Int =
            ((heightDp - 28f - 38f * fontScale.coerceIn(0.85f, 2f)) / 34f).toInt().coerceIn(1, MAX_ROWS)

        /** "☕ 스타벅스 · 14:20 · −4,500원" — 오늘은 시각(모르면 "오늘"), 어제는 "어제", 그 전은 "12/18" */
        fun line(e: EntryEntity, today: LocalDate): Line {
            val type = enumOr(e.type, EntryType.SPEND)
            val c = Category.of(e.category)
            val day = LocalDate.ofEpochDay(e.epochDay)
            val meta = when (day) {
                today -> e.minuteOfDay?.let { timeText(it) } ?: "오늘"
                today.minusDays(1) -> "어제"
                else -> "${day.monthValue}/${day.dayOfMonth}"
            }
            val icon = if (type == EntryType.TRANSFER) "↔" else c.emoji
            return Line(icon, e.label.ifBlank { c.label }, meta, entryAmountText(e))
        }

        /** 앱 가계부와 같게: 수입·환불 파랑, 이체 회색, 지출 빨강 */
        fun amountColor(e: EntryEntity, st: WidgetStyle): Int = when (e.type) {
            EntryType.INCOME.name, EntryType.REFUND.name -> st.income
            EntryType.TRANSFER.name -> st.transfer
            else -> st.expense
        }

        /** 제목 아래 한 줄: 오늘 쓴 돈 · 이번 주 남은 돈 */
        fun subtitle(home: HomeState?): String {
            if (home == null) return "앱을 열어 처음 설정을 해 주세요"
            val week = home.currentWeek ?: return "오늘 쓴 돈 ${Won.format(home.day.spentToday)}"
            val left = if (week.available >= 0) "이번 주 ${compactWon(week.available)}원 남음" else "이번 주 ${compactWon(-week.available)}원 넘음"
            return "오늘 쓴 돈 ${Won.format(home.day.spentToday)} · $left"
        }

        internal fun render(context: Context, home: HomeState?, list: List<EntryEntity>, heightDp: Float): RemoteViews {
            val st = WidgetStyle.of(context)
            val v = RemoteViews(context.packageName, Widgets.layout(st, R.layout.widget_recent, R.layout.widget_recent_clear))
            Widgets.background(v, st)
            Widgets.addButton(v, st)
            Widgets.colors(v, R.id.widget_title to st.ink, R.id.widget_sub to st.inkMuted)
            v.setOnClickPendingIntent(R.id.widget_root, Widgets.open(context, MainActivity.ACTION_LEDGER, 16))
            v.setOnClickPendingIntent(R.id.widget_add, Widgets.open(context, MainActivity.ACTION_ADD, 17))
            v.setTextViewText(R.id.widget_sub, subtitle(home))
            val today = home?.today ?: LocalDate.now()
            val n = rows(heightDp, context.resources.configuration.fontScale)
            ROWS.forEachIndexed { i, ids ->
                val row = ids[0]
                val bg = ids[1]
                val icon = ids[2]
                val label = ids[3]
                val meta = ids[4]
                val amount = ids[5]
                // 기록이 없으면 첫 줄에 안내만
                val e = list.getOrNull(i)
                val show = i < n && (e != null || (i == 0 && home != null))
                v.setViewVisibility(row, if (show) View.VISIBLE else View.GONE)
                if (!show) return@forEachIndexed
                v.setInt(bg, "setColorFilter", st.rowBg)
                v.setInt(bg, "setImageAlpha", st.rowAlpha)
                v.setTextColor(label, st.ink)
                v.setTextColor(meta, st.inkMuted)
                if (e == null) {
                    v.setTextViewText(icon, "✏️")
                    v.setTextViewText(label, "아직 적은 기록이 없어요")
                    v.setTextViewText(meta, "")
                    v.setTextViewText(amount, "")
                    return@forEachIndexed
                }
                val l = line(e, today)
                v.setTextViewText(icon, l.icon)
                v.setTextViewText(label, l.label)
                v.setTextViewText(meta, l.meta)
                v.setTextViewText(amount, l.amount)
                v.setTextColor(amount, amountColor(e, st))
            }
            return v
        }
    }
}

/**
 * 이번 달 한눈에 (0.51): 남은 생활비 · 쓴 생활비 · 수입, 날짜보다 빨리 쓰는지(페이스 막대), 많이 쓴 분류.
 * 낮으면 그림 없이 숫자와 페이스 한 줄만.
 */
class MonthWidget : DonWidget() {
    override val fallbackSize = 250f to 180f

    override suspend fun views(context: Context, id: Int, widthDp: Float, heightDp: Float): RemoteViews =
        render(context, Widgets.home(context), widthDp, heightDp)

    data class Summary(
        val left: Long,
        val living: Long,
        val income: Long,
        val bars: MonthBars,
        val pace: String,
        /** 날짜보다 덜 썼으면 true */
        val paceGood: Boolean,
        /** 다음 월급날까지 남은 날 */
        val daysToPay: Long,
    )

    companion object {
        /** 그림 자리: 양옆 여백 34, 고정 높이 — 여백 26 + 제목 18 + 숫자 6+38 + 페이스 6+15 + 그림 위 6 (글자는 폰 글자 크기만큼) */
        fun chartSize(widthDp: Float, heightDp: Float, fontScale: Float = 1f): Pair<Float, Float> =
            (widthDp - 34f).coerceAtLeast(80f) to (heightDp - 44f - 71f * fontScale.coerceIn(0.85f, 2f))

        fun summary(home: HomeState): Summary {
            val disposable = home.plan.disposable
            val living = home.monthLiving
            val elapsed = ((ChronoUnit.DAYS.between(home.cycle.start, home.today) + 1).toFloat() / home.cycle.days.coerceAtLeast(1)).coerceIn(0f, 1f)
            val spent = if (disposable > 0) living.toFloat() / disposable else if (living > 0) 1f else 0f
            val expected = (disposable * elapsed).toLong()
            val diff = living - expected
            val e = (elapsed * 100).toInt()
            val s = (spent * 100).toInt()
            val pace = when {
                disposable <= 0 -> "이번 달 생활비를 정해 주세요"
                diff <= 0 -> "지난 날 $e% · 쓴 돈 $s% (${compactWon(-diff)}원 여유)"
                else -> "지난 날 $e% · 쓴 돈 $s% (${compactWon(diff)}원 빨라요)"
            }
            val entries = home.entries.mapNotNull { runCatching { it.toEntry() }.getOrNull() }
                .filter { it.type == EntryType.SPEND || it.type == EntryType.EXCEPTION || it.type == EntryType.REFUND }
            val cats = Stats.byCategory(entries).map { "${it.category.emoji} ${it.category.label}" to it.amount }
            return Summary(
                left = disposable - living,
                living = living,
                income = home.monthIncome,
                bars = MonthBars(spent, elapsed, cats),
                pace = pace,
                paceGood = diff <= 0,
                daysToPay = ChronoUnit.DAYS.between(home.today, home.nextExpectedPayday),
            )
        }

        internal fun render(context: Context, home: HomeState?, widthDp: Float, heightDp: Float): RemoteViews {
            val st = WidgetStyle.of(context)
            val v = RemoteViews(context.packageName, Widgets.layout(st, R.layout.widget_month, R.layout.widget_month_clear))
            Widgets.background(v, st)
            Widgets.colors(
                v,
                R.id.widget_title to st.inkMuted, R.id.widget_range to st.inkFaint, R.id.widget_badge to st.real,
                R.id.widget_s1_label to st.inkMuted, R.id.widget_s2_label to st.inkMuted, R.id.widget_s3_label to st.inkMuted,
                R.id.widget_s1_value to st.ink, R.id.widget_s2_value to st.ink, R.id.widget_s3_value to st.income, R.id.widget_pace to st.inkMuted,
            )
            v.setOnClickPendingIntent(R.id.widget_root, Widgets.open(context, MainActivity.ACTION_STATS, 18))
            if (home == null) {
                v.setTextViewText(R.id.widget_pace, "앱을 열어 처음 설정을 해 주세요")
                v.setViewVisibility(R.id.widget_chart, View.GONE)
                return v
            }
            val s = summary(home)
            v.setTextViewText(R.id.widget_range, "${home.cycle.start.monthValue}/${home.cycle.start.dayOfMonth} ~ ${home.cycle.end.monthValue}/${home.cycle.end.dayOfMonth}")
            v.setTextViewText(
                R.id.widget_badge,
                when {
                    s.daysToPay > 0 -> "월급까지 ${s.daysToPay}일"
                    s.daysToPay == 0L -> "오늘 월급날"
                    else -> ""
                },
            )
            // 칸이 좁으면 "123.5만원"처럼 줄여 적는다
            val full = (widthDp - 34f) / 3f >= 108f
            fun money(a: Long) = if (full) Won.format(a) else "${compactWon(a)}원"
            v.setTextViewText(R.id.widget_s1_value, money(s.left))
            v.setTextColor(R.id.widget_s1_value, if (s.left >= 0) st.ink else st.expense)
            v.setTextViewText(R.id.widget_s2_value, money(s.living))
            v.setTextViewText(R.id.widget_s3_value, money(s.income))
            v.setTextViewText(R.id.widget_pace, s.pace)
            v.setTextColor(R.id.widget_pace, if (home.plan.disposable <= 0) st.inkMuted else if (s.paceGood) st.good else st.expense)
            val (cw, ch) = chartSize(widthDp, heightDp, context.resources.configuration.fontScale)
            if (ch < 30f) {
                v.setViewVisibility(R.id.widget_chart, View.GONE)
            } else {
                v.setViewVisibility(R.id.widget_chart, View.VISIBLE)
                v.setImageViewBitmap(R.id.widget_chart, WidgetArt.month(s.bars, cw, ch, context.resources.displayMetrics.density, st))
                v.setContentDescription(
                    R.id.widget_chart,
                    s.bars.categories.take(3).joinToString(", ") { (n, a) -> "${n.substringAfter(' ')} ${Won.format(a)}" }.ifEmpty { "이번 달 많이 쓴 분류" },
                )
            }
            return v
        }
    }
}
