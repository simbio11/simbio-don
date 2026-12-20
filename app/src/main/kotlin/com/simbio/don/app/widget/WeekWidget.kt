package com.simbio.don.app.widget

import android.content.Context
import android.view.Gravity
import android.view.View
import android.widget.RemoteViews
import com.simbio.don.app.MainActivity
import com.simbio.don.app.R
import com.simbio.don.app.data.DonRepository
import com.simbio.don.app.data.EntryEntity
import com.simbio.don.app.data.HomeState
import com.simbio.don.budget.CycleLedger
import com.simbio.don.budget.Won

/**
 * 홈 화면 위젯: 이번 주 남은 돈 + 오늘 쓸 수 있는 돈 + 지출 입력 버튼. 이 기기 안에서만 읽는다.
 * 0.51: 크기에 맞춰 채운다 — 작으면 금액·오늘·막대, 2칸 높이부터 이번 주 날마다 막대 그림, 더 크면 최근 기록 3줄.
 */
class WeekWidget : DonWidget() {
    override val fallbackSize = 250f to 130f

    override suspend fun views(context: Context, id: Int, widthDp: Float, heightDp: Float): RemoteViews {
        val home = Widgets.home(context)
        val lay = plan(widthDp, heightDp, context.resources.configuration.fontScale)
        val recent = if (home != null && lay.recent > 0) DonRepository.get(context).recentEntries(home.today, lay.recent) else emptyList()
        return render(context, home, widthDp, heightDp, recent)
    }

    /**
     * 크기에 따른 배치: 막대 그림을 넣을지, 오늘 남은 돈을 금액 옆에 둘지, 최근 기록 몇 줄,
     * (그림 없을 때) 아래 "쓴 돈 / 예산" 줄을 넣을지, 글자 묶음을 위아래 가운데로 둘지
     */
    data class Layout(
        val chart: Boolean,
        val sideToday: Boolean,
        val recent: Int,
        val chartW: Float,
        val chartH: Float,
        val barW: Float,
        val showSub: Boolean = true,
        val center: Boolean = false,
        /** 작은 위젯이 빠듯하면 안쪽 여백을 줄인다 (위 10 · 아래 6) */
        val tight: Boolean = false,
        val showBar: Boolean = true,
    )

    companion object {
        /** 기록이 바뀐 뒤 부른다. 위젯이 없으면 아무것도 안 한다. */
        fun refresh(context: Context) = Widgets.refresh(context)

        /**
         * 레이아웃의 높이(dp, 글자는 폰 글자 크기[fontScale]만큼)로 칸을 나눈다 — 실제 그린 위젯(4×2)에서 잰 값:
         * 안쪽 여백 14+12, 제목 줄 34(+ 버튼), 금액 줄 43(오늘 남은 돈을 옆에 두면)·39, 오늘 줄 19(옆에 두면 0),
         * 쓴 돈 막대 16(그림이 있으면 뺌 — 그림이 같은 걸 보여 줌), 아래 줄 6+18, 그림 위 8, 최근 기록 8 + 22×3.
         * 그림은 4dp 낮게 그린다 (조금 남으면 위아래로 비고, 모자라면 옆이 줄어들어서). 그림이 40dp보다 낮으면 넣지 않는다.
         */
        fun plan(widthDp: Float, heightDp: Float, fontScale: Float = 1f): Layout {
            val fs = fontScale.coerceIn(0.85f, 2f)
            val inner = (widthDp - 32f).coerceAtLeast(60f)
            val side = widthDp >= 280f
            val recent = if (heightDp >= 300f && widthDp >= 250f) 3 else 0
            val subRow = 6f + 18f * fs
            val fixed = 26f + 34f + (if (side) 43f * fs else 39f * fs + 19f * fs) + 8f + subRow + (if (recent > 0) 8f + 22f * recent else 0f) + 4f
            val chartH = heightDp - fixed
            val chart = heightDp >= 150f && chartH >= 40f
            if (chart) return Layout(true, side, recent, inner, chartH, inner)
            // 그림 없이 글자만: 아래 줄까지 들어가면 넣고, 남으면 위아래 가운데로
            val withSub = 26f + 34f + 39f * fs + 19f * fs + 16f + subRow
            val noSub = withSub - subRow
            val showSub = heightDp >= withSub
            val center = heightDp >= (if (showSub) withSub else noSub)
            // 그래도 넘치면 여백을 10dp 줄이고, 그래도 안 되면 쓴 돈 막대도 뺀다
            val tight = !showSub && !center
            return Layout(false, false, 0, inner, 0f, inner, showSub, center, tight, !tight || heightDp >= noSub - 10f)
        }

        /** 이번 주 막대: 날마다 이번 주 예산에서 쓴 돈 (장부와 같은 셈 — 더하면 이번 주 쓴 돈) */
        fun bars(home: HomeState): WeekBars? {
            val week = home.currentWeek ?: return null
            val w = week.week
            val byDay = home.ledger.entries.filter { it.date in w }.groupBy { it.date }.mapValues { (_, l) -> l.sumOf { CycleLedger.weekly(it) } }
            val days = generateSequence(w.start) { it.plusDays(1) }.takeWhile { !it.isAfter(w.end) }.map { WeekBar(it, byDay[it] ?: 0L) }.toList()
            val share = ((week.budget + week.carryIn - week.exceptionOverflow) / w.days.coerceAtLeast(1)).coerceAtLeast(0)
            return WeekBars(days, home.today, share, home.day.allowance.coerceAtLeast(0), home.day.over)
        }

        /** 테스트·미리보기: 크기를 안 주면 예전 크기(작은 위젯) */
        internal fun render(context: Context, home: HomeState?, widthDp: Float = 250f, heightDp: Float = 130f, recent: List<EntryEntity> = emptyList()): RemoteViews {
            val st = WidgetStyle.of(context)
            val lay = plan(widthDp, heightDp, context.resources.configuration.fontScale)
            val density = context.resources.displayMetrics.density
            val v = RemoteViews(context.packageName, Widgets.layout(st, R.layout.widget_week, R.layout.widget_week_clear))
            Widgets.background(v, st)
            Widgets.addButton(v, st)
            Widgets.colors(
                v,
                R.id.widget_title to st.inkMuted, R.id.widget_range to st.inkFaint, R.id.widget_amount to st.ink, R.id.widget_today to st.real,
                R.id.widget_today_label to st.inkMuted, R.id.widget_today_value to st.real, R.id.widget_sub to st.inkMuted, R.id.widget_sub_right to st.inkMuted,
            )
            v.setViewVisibility(R.id.widget_today_box, if (lay.sideToday) View.VISIBLE else View.GONE)
            v.setViewVisibility(R.id.widget_today, if (lay.sideToday) View.GONE else View.VISIBLE)
            v.setViewVisibility(R.id.widget_chart, View.GONE)
            v.setViewVisibility(R.id.widget_range, View.GONE)
            v.setViewVisibility(R.id.widget_sub_right, View.GONE)
            v.setViewVisibility(R.id.widget_recent, View.GONE)
            // 그림이 없고 자리가 남으면 글자 묶음을 위아래 가운데로 (아래만 비어 보이지 않게). 넘치면 위부터
            v.setInt(R.id.widget_content, "setGravity", if (lay.center) Gravity.CENTER_VERTICAL else Gravity.TOP)
            v.setViewVisibility(R.id.widget_bar, if (lay.showBar) View.VISIBLE else View.GONE)
            v.setViewVisibility(R.id.widget_sub, if (lay.showSub) View.VISIBLE else View.GONE)
            if (lay.tight) {
                fun px(dp: Int) = (dp * density).toInt()
                v.setViewPadding(R.id.widget_content, px(18), px(10), px(14), px(6))
            }
            v.setOnClickPendingIntent(R.id.widget_root, Widgets.open(context, null, 0))
            v.setOnClickPendingIntent(R.id.widget_add, Widgets.open(context, MainActivity.ACTION_ADD, 1))
            val week = home?.currentWeek
            if (home == null || week == null) {
                v.setTextViewText(R.id.widget_amount, "—")
                val hint = if (home == null) "앱을 열어 처음 설정을 해 주세요" else "월급을 확인해 주세요"
                v.setTextViewText(R.id.widget_today, hint)
                // 안내는 금액 옆 칸이 아니라 아래 줄에
                v.setViewVisibility(R.id.widget_today_box, View.GONE)
                v.setViewVisibility(R.id.widget_today, View.VISIBLE)
                v.setImageViewBitmap(R.id.widget_bar, WidgetArt.bar(0, lay.barW, 6f, density, st))
                v.setTextViewText(R.id.widget_sub, "")
                return v
            }
            v.setTextViewText(R.id.widget_amount, Won.format(week.available))
            v.setTextColor(R.id.widget_amount, if (week.available >= 0) st.ink else st.expense)
            // 오늘: 오늘 몫 − 그날 쓴 돈 (식비·카페 같은 분류). 큰 지출은 이번 주에서 나뉜다
            val day = home.day
            val todayText = when {
                week.available <= 0 -> "이번 주 예산을 다 썼어요"
                day.over -> "오늘 몫을 ${Won.format(-day.left)} 넘었어요"
                else -> "오늘 남은 돈 ${Won.format(day.left)}"
            }
            val todayOk = week.available > 0 && !day.over
            v.setTextViewText(R.id.widget_today, todayText)
            v.setTextColor(R.id.widget_today, if (todayOk) st.real else st.expense)
            // 금액 옆 칸: 위에 작은 이름, 아래에 금액
            v.setTextViewText(R.id.widget_today_label, if (week.available <= 0) "이번 주" else if (day.over) "오늘 몫 넘음" else "오늘 남은 돈")
            v.setTextViewText(R.id.widget_today_value, if (week.available <= 0) "다 썼어요" else Won.format(if (day.over) -day.left else day.left))
            v.setTextColor(R.id.widget_today_value, if (todayOk) st.real else st.expense)
            val pct = if (week.budget <= 0) 0 else ((week.spent * 100) / week.budget).toInt().coerceIn(0, 100)
            v.setImageViewBitmap(R.id.widget_bar, WidgetArt.bar(pct, lay.barW, 6f, density, st, over = week.available < 0))
            v.setTextViewText(R.id.widget_sub, "쓴 돈 ${Won.format(week.spent)} / 예산 ${Won.format(week.budget)}")
            if (lay.chart) {
                val b = bars(home)
                if (b != null) {
                    v.setViewVisibility(R.id.widget_chart, View.VISIBLE)
                    v.setInt(R.id.widget_content, "setGravity", Gravity.TOP)
                    // 쓴 돈 막대는 그림이 대신한다 (그만큼 그림을 키움)
                    v.setViewVisibility(R.id.widget_bar, View.GONE)
                    v.setImageViewBitmap(R.id.widget_chart, WidgetArt.week(b, lay.chartW, lay.chartH, density, st))
                    v.setContentDescription(R.id.widget_chart, describe(b))
                    val w = week.week
                    v.setViewVisibility(R.id.widget_range, View.VISIBLE)
                    v.setTextViewText(R.id.widget_range, "${w.start.monthValue}/${w.start.dayOfMonth} ~ ${w.end.monthValue}/${w.end.dayOfMonth}")
                    v.setViewVisibility(R.id.widget_sub_right, View.VISIBLE)
                    v.setTextViewText(R.id.widget_sub_right, if (day.daysLeft <= 1) "오늘이 마지막 날" else "${day.daysLeft}일 남음")
                }
            }
            if (lay.recent > 0) recentRows(v, st, recent, home.today)
            return v
        }

        /** 막대 그림을 읽어 주는 글 (톡백): "월 12,000원, 화 안 씀, …" */
        fun describe(b: WeekBars): String = b.days.filter { !it.date.isAfter(b.today) }.joinToString(", ") { d ->
            val name = listOf("월", "화", "수", "목", "금", "토", "일")[d.date.dayOfWeek.value - 1]
            "$name ${if (d.spent > 0) Won.format(d.spent) else "안 씀"}"
        }.ifEmpty { "이번 주 날마다 쓴 돈" }

        private val ROWS = listOf(
            Triple(R.id.widget_r1, R.id.widget_r1_label, R.id.widget_r1_amount),
            Triple(R.id.widget_r2, R.id.widget_r2_label, R.id.widget_r2_amount),
            Triple(R.id.widget_r3, R.id.widget_r3_label, R.id.widget_r3_amount),
        )

        /** 큰 위젯 아래 최근 기록 3줄: "☕ 스타벅스 · 14:20   −4,500원" */
        private fun recentRows(v: RemoteViews, st: WidgetStyle, recent: List<EntryEntity>, today: java.time.LocalDate) {
            if (recent.isEmpty()) return
            v.setViewVisibility(R.id.widget_recent, View.VISIBLE)
            ROWS.forEachIndexed { i, (row, label, amount) ->
                val e = recent.getOrNull(i)
                v.setViewVisibility(row, if (e == null) View.GONE else View.VISIBLE)
                if (e == null) return@forEachIndexed
                val line = RecentWidget.line(e, today)
                v.setTextViewText(label, "${line.icon}  ${line.label} · ${line.meta}")
                v.setTextColor(label, st.inkSoft)
                v.setTextViewText(amount, line.amount)
                v.setTextColor(amount, RecentWidget.amountColor(e, st))
            }
        }
    }
}
