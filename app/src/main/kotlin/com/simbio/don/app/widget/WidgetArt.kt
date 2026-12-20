package com.simbio.don.app.widget

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.DashPathEffect
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import com.simbio.don.app.ui.compactWon
import com.simbio.don.budget.Grass
import com.simbio.don.budget.GrassLevel
import java.time.LocalDate
import kotlin.math.floor
import kotlin.math.min
import kotlin.math.roundToInt

/** 위젯 달력 한 달 (월급날부터 다음 월급날 전날까지) */
data class CalendarCells(
    val start: LocalDate,
    val end: LocalDate,
    val today: LocalDate,
    /** 날짜별 생활비 */
    val spent: Map<LocalDate, Long>,
    val noSpend: Set<LocalDate>,
    /** 아직 안 쓴 계획 */
    val planned: Map<LocalDate, Long>,
    val dailyPlan: Long,
    /** 앱 달력처럼: 날짜별 수입(파랑)·지출(빨강, 고정 지출 포함) */
    val income: Map<LocalDate, Long> = emptyMap(),
    val expense: Map<LocalDate, Long> = spent,
    /** 폰 캘린더 일정 색 (연동을 켰을 때만) — 칸 오른쪽 위에 점으로 */
    val events: Map<LocalDate, List<Int>> = emptyMap(),
) {
    /** 지난 날·오늘(쓴 날)의 잔디 단계 — 칸 바탕을 흐리게 칠한다. 앞날·이번 달 밖은 null */
    fun level(day: LocalDate): GrassLevel? {
        if (day !in start..end || day.isAfter(today)) return null
        val s = spent[day] ?: 0
        if (day == today && s <= 0) return null
        return if (day in noSpend) GrassLevel.NO_SPEND else com.simbio.don.budget.Grasses.level(s, dailyPlan)
    }


    /** 일요일부터 토요일까지 꽉 채운 칸들 */
    val days: List<LocalDate>
        get() {
            val first = start.minusDays((start.dayOfWeek.value % 7).toLong())
            val last = end.plusDays((6 - end.dayOfWeek.value % 7).toLong())
            return generateSequence(first) { it.plusDays(1) }.takeWhile { !it.isAfter(last) }.toList()
        }
}

/** 이번 주 막대 하나: 그날 이번 주 예산에서 쓴 돈 (환불은 뺌) */
data class WeekBar(val date: LocalDate, val spent: Long)

/**
 * 이번 주 막대 그림 (0.51). [share]: 이번 주 쓸 수 있는 돈 ÷ 날 수 (점선, 넘으면 빨강),
 * [ahead]: 오늘부터 남은 날마다 쓸 수 있는 돈 (앞날 옅은 막대), [todayOver]: 오늘 몫을 넘었는지.
 */
data class WeekBars(val days: List<WeekBar>, val today: LocalDate, val share: Long, val ahead: Long, val todayOver: Boolean = false)

/** 이번 달 한눈에 그림 (0.51): 쓴 비율·지난 날 비율과 많이 쓴 분류 (이름, 금액) — 많은 것부터 */
data class MonthBars(val spentFrac: Float, val elapsedFrac: Float, val categories: List<Pair<String, Long>>)

/**
 * 위젯 그림 (RemoteViews에는 Compose를 못 쓰므로 Canvas로 그려 ImageView에 넣는다).
 * 크기는 dp로 받고 [density]를 곱해 픽셀로 그린다.
 */
object WidgetArt {
    /** 깃허브 잔디 색: 무지출이 가장 진하다 */
    fun color(level: GrassLevel, st: WidgetStyle = WidgetStyle.Light): Int = st.grass(level)

    /** 잔디는 7줄(요일) × 12주 고정 */
    const val GRASS_WEEKS = 12

    /**
     * 절약 잔디: 7줄 × 주 수만큼 둥근 네모만 (주 수는 위젯 폭에 맞춰 [GrassWidget.weeksFor]). 글씨·범례 없이 칸이 가운데에 가지런히, 오늘 칸만 테두리.
     * 안 쓴 날일수록 진한 초록, 하루 몫을 넘긴 날은 빨강.
     */
    fun grass(g: Grass, widthDp: Float, heightDp: Float, density: Float, st: WidgetStyle = WidgetStyle.Light): Bitmap {
        val d = density
        val w = (widthDp * d).roundToInt().coerceAtLeast(1)
        val h = (heightDp * d).roundToInt().coerceAtLeast(1)
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        val fill = Paint(Paint.ANTI_ALIAS_FLAG)
        val rect = RectF()
        val weeks = g.weeks.size.coerceAtLeast(1)
        val pitch = min(h / 7f, w.toFloat() / weeks)
        val gap = (pitch * 0.18f).coerceAtLeast(1.5f * d)
        val size = pitch - gap
        val x0 = (w - (weeks * pitch - gap)) / 2
        val y0 = (h - (7 * pitch - gap)) / 2
        val r = (size * 0.28f).coerceAtMost(5f * d)
        val ring = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = 1.6f * d; color = st.ink }
        g.weeks.forEachIndexed { i, week ->
            week.forEachIndexed { row, day ->
                if (day == null) return@forEachIndexed
                rect.set(x0 + i * pitch, y0 + row * pitch, x0 + i * pitch + size, y0 + row * pitch + size)
                fill.color = color(day.level, st)
                c.drawRoundRect(rect, r, r, fill)
                if (day.date == g.today) {
                    rect.inset(-0.7f * d, -0.7f * d)
                    c.drawRoundRect(rect, r, r, ring)
                }
            }
        }
        return bmp
    }

    private const val HEAD = 15f

    /** 달력 한 장 (앱 가계부 달력과 같게) */
    fun calendar(cal: CalendarCells, widthDp: Float, heightDp: Float, density: Float, st: WidgetStyle = WidgetStyle.Light): Bitmap {
        val w = (widthDp * density).roundToInt().coerceAtLeast(1)
        val h = (heightDp * density).roundToInt().coerceAtLeast(1)
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        drawCalendar(Canvas(bmp), cal, RectF(0f, 0f, w.toFloat(), h.toFloat()), density, st)
        return bmp
    }

    /**
     * [area] 안에 달력을 그린다: 위에 요일(일 빨강·토 파랑), 칸마다 날짜와 수입(파랑)·지출(빨강),
     * 지난 날은 잔디 단계 색을 흐리게 깔고, 오늘은 테두리, 앞으로 잡힌 계획은 점선과 "예정".
     * 칸이 낮으면 줄 수를 줄인다 (지출 → 수입 차례로 남긴다).
     */
    private fun drawCalendar(c: Canvas, cal: CalendarCells, area: RectF, d: Float, st: WidgetStyle) {
        val days = cal.days
        val rows = days.size / 7
        val cw = area.width() / 7f
        // 낮은 위젯(4×2)은 요일 줄을 줄이고 칸 모서리에 날짜·금액을 나눠 적는다
        val compact = (area.height() - HEAD * d) / rows < 22 * d
        val headH = (if (compact) 12f else HEAD) * d
        val ch = (area.height() - headH) / rows
        val head = text((if (compact) 8.5f else 10f) * d, st.inkMuted).apply { textAlign = Paint.Align.CENTER }
        listOf("일", "월", "화", "수", "목", "금", "토").forEachIndexed { i, n ->
            head.color = when (i) { 0 -> st.expense; 6 -> st.real; else -> st.inkMuted }
            drawLabel(c, n, area.left + cw * i + cw / 2, area.top + headH - 3f * d, head, st, d)
        }
        val big = ch >= 34 * d
        val num = text((if (big) 11f else if (ch >= 24 * d) 10f else 9f) * d, st.ink).apply { textAlign = Paint.Align.CENTER }
        val small = text((if (big) 8.5f else 7.5f) * d, st.inkMuted).apply { textAlign = Paint.Align.CENTER }
        val fill = Paint(Paint.ANTI_ALIAS_FLAG)
        val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
        val rect = RectF()
        val r = (min(cw, ch) * 0.2f).coerceAtMost(6f * d)
        val inset = 1.2f * d
        days.forEachIndexed { k, day ->
            val col = k % 7
            val row = k / 7
            rect.set(
                area.left + cw * col + inset, area.top + headH + ch * row + inset,
                area.left + cw * (col + 1) - inset, area.top + headH + ch * (row + 1) - inset,
            )
            val inside = day in cal.start..cal.end
            val isToday = day == cal.today
            val plan = cal.planned[day]?.takeIf { inside && day.isAfter(cal.today) }
            val lv = cal.level(day)
            when {
                lv != null -> fill.color = st.grassFaint(lv)
                // 바탕이 비치면 칸마다 반투명 바탕을 깔아 날짜가 배경화면에 묻히지 않게
                st.clear -> fill.color = if (inside) st.scrim else st.scrimFaint
                else -> fill.color = 0
            }
            if (fill.color != 0) c.drawRoundRect(rect, r, r, fill)
            if (isToday) {
                stroke.color = st.real
                stroke.strokeWidth = 1.5f * d
                stroke.pathEffect = null
                c.drawRoundRect(rect, r, r, stroke)
            } else if (plan != null) {
                stroke.color = st.inkFaint
                stroke.strokeWidth = 1f * d
                stroke.pathEffect = DashPathEffect(floatArrayOf(3 * d, 2.5f * d), 0f)
                c.drawRoundRect(rect, r, r, stroke)
            }
            num.color = when {
                !inside -> st.inkFaint
                isToday -> st.real
                day.dayOfWeek == java.time.DayOfWeek.SUNDAY -> st.expense
                day.dayOfWeek == java.time.DayOfWeek.SATURDAY -> st.real
                else -> st.ink
            }
            num.isFakeBoldText = isToday
            // 일정 점: 오른쪽 위에서 왼쪽으로 세 개까지
            cal.events[day]?.take(3)?.forEachIndexed { i, color ->
                fill.color = color or 0xFF000000.toInt()
                c.drawCircle(rect.right - (3f + 4f * i) * d, rect.top + 3.5f * d, 1.6f * d, fill)
            }
            if (compact) {
                // 날짜는 왼쪽 위, 금액(지출, 없으면 수입)은 오른쪽 아래
                num.textSize = 7.5f * d
                num.textAlign = Paint.Align.LEFT
                c.drawText(day.dayOfMonth.toString(), rect.left + 2.5f * d, rect.top + 7.5f * d, num)
                if (!inside) return@forEachIndexed
                val amount = cal.expense[day]?.takeIf { it != 0L }?.let { compactWon(it) to st.expense }
                    ?: cal.income[day]?.takeIf { it > 0 }?.let { compactWon(it) to st.real }
                    ?: plan?.let { compactWon(it) to st.inkFaint }
                amount?.let { (t, col2) ->
                    small.textSize = 7.5f * d
                    small.textAlign = Paint.Align.RIGHT
                    small.color = col2
                    c.drawText(t, rect.right - 2f * d, rect.bottom - 2f * d, small)
                }
                return@forEachIndexed
            }
            // 날짜는 위에, 금액은 그 아래 줄마다
            val numY = rect.top + 2.5f * d + num.textSize * 0.82f
            c.drawText(day.dayOfMonth.toString(), rect.centerX(), numY, num)
            if (!inside) return@forEachIndexed
            val lineH = small.textSize + 1.5f * d
            val room = ((rect.bottom - numY - 1.5f * d) / lineH).toInt()
            if (room <= 0) return@forEachIndexed
            val lines = buildList {
                cal.expense[day]?.takeIf { it != 0L }?.let { add(compactWon(it) to st.expense) }
                cal.income[day]?.takeIf { it > 0 }?.let { add(compactWon(it) to st.real) }
                plan?.let { add("예정 " + compactWon(it) to st.inkFaint) }
            }.take(room)
            lines.forEachIndexed { i, (t, col2) ->
                small.color = col2
                c.drawText(t, rect.centerX(), numY + lineH * (i + 1), small)
            }
        }
    }

    /**
     * 이번 주 막대 (0.51, 이번 주 위젯을 키웠을 때): 날마다 쓴 돈 막대와 요일, 위에 금액.
     * 오늘은 강조색, 하루 몫([WeekBars.share])을 넘긴 날은 빨강, 안 쓴 지난 날은 초록 체크,
     * 앞날은 남은 날마다 쓸 수 있는 돈([WeekBars.ahead]) 높이로 옅게. 점선 = 하루 몫.
     */
    fun week(b: WeekBars, widthDp: Float, heightDp: Float, density: Float, st: WidgetStyle = WidgetStyle.Light): Bitmap {
        val d = density
        val w = (widthDp * d).roundToInt().coerceAtLeast(1)
        val h = (heightDp * d).roundToInt().coerceAtLeast(1)
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        val n = b.days.size.coerceAtLeast(1)
        val cw = w.toFloat() / n
        val labelH = 15f * d
        // 낮으면 막대 위 금액은 빼고 막대를 키운다
        val valueH = if (cw >= 24 * d && h >= 56 * d) 12f * d else 0f
        val top = valueH
        val bottom = h - labelH
        val barsH = (bottom - top).coerceAtLeast(1f)
        // 그림이 낮으면 막대를 가늘게 (굵으면 적게 쓴 날이 모두 같은 동그라미로 보인다)
        val barW = (cw * 0.46f).coerceIn(4f * d, 20f * d).coerceAtMost((barsH * 0.26f).coerceAtLeast(4f * d))
        val r = barW / 2
        // 높이 기준: 가장 많이 쓴 날·하루 몫 (앞날이 있으면 남은 날 몫도). 마지막 날의 "오늘 몫"(이번 주 남은 돈 전부)은 빼야 막대가 납작해지지 않는다
        val hasFuture = b.days.any { it.date.isAfter(b.today) }
        val scale = maxOf(b.days.maxOfOrNull { it.spent } ?: 0L, b.share, if (hasFuture) b.ahead else 0L, 1L) * 1.15f
        fun y(amount: Long) = bottom - (amount.coerceAtLeast(0) / scale) * barsH
        val fill = Paint(Paint.ANTI_ALIAS_FLAG)
        val rect = RectF()
        val day = text(10f * d, st.inkMuted).apply { textAlign = Paint.Align.CENTER }
        val value = text(8.5f * d, st.inkMuted).apply { textAlign = Paint.Align.CENTER }
        val names = listOf("월", "화", "수", "목", "금", "토", "일")
        // ① 막대 바탕과 앞날 옅은 막대
        b.days.forEachIndexed { i, bar ->
            val cx = cw * i + cw / 2
            fill.color = st.track
            rect.set(cx - barW / 2, top, cx + barW / 2, bottom)
            c.drawRoundRect(rect, r, r, fill)
            if (bar.date.isAfter(b.today) && b.ahead > 0) {
                fill.color = withAlphaOf(st.real, 0x4D)
                rect.set(cx - barW / 2, y(b.ahead).coerceAtMost(bottom - barW).coerceAtLeast(top), cx + barW / 2, bottom)
                c.drawRoundRect(rect, r, r, fill)
            }
        }
        // ② 하루 몫 점선 (쓴 막대 뒤에)
        if (b.share > 0) {
            val line = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                style = Paint.Style.STROKE
                strokeWidth = 1f * d
                color = st.inkFaint
                pathEffect = DashPathEffect(floatArrayOf(3 * d, 3 * d), 0f)
            }
            val ly = y(b.share)
            c.drawLine(0f, ly, w.toFloat(), ly, line)
        }
        // ③ 쓴 돈 막대·금액·요일
        b.days.forEachIndexed { i, bar ->
            val cx = cw * i + cw / 2
            val isToday = bar.date == b.today
            val future = bar.date.isAfter(b.today)
            val over = if (isToday) b.todayOver else bar.spent > b.share && b.share > 0
            if (bar.spent > 0 && !future) {
                fill.color = when {
                    over -> st.expense
                    isToday -> st.real
                    else -> withAlphaOf(st.real, 0xA6)
                }
                rect.set(cx - barW / 2, y(bar.spent).coerceAtMost(bottom - barW).coerceAtLeast(top), cx + barW / 2, bottom)
                c.drawRoundRect(rect, r, r, fill)
                if (valueH > 0) {
                    value.color = if (over) st.expense else if (isToday) st.real else st.inkMuted
                    value.isFakeBoldText = isToday
                    drawLabel(c, compactWon(bar.spent), cx, (rect.top - 2.5f * d).coerceAtLeast(value.textSize), value, st, d)
                }
            } else if (!future && !isToday) {
                // 안 쓴 날: 막대 아래에 초록 체크
                check(c, cx, bottom - barW / 2, barW * 0.28f, d, st.good)
            }
            day.color = if (isToday) st.real else if (future) st.inkFaint else st.inkMuted
            day.isFakeBoldText = isToday
            val label = if (n <= 7) names[bar.date.dayOfWeek.value - 1] else bar.date.dayOfMonth.toString()
            drawLabel(c, label, cx, h - 3f * d, day, st, d)
        }
        return bmp
    }

    /** 가로 막대 하나 (이번 주 위젯의 쓴 돈 막대): 고른 강조색, 넘으면 빨강 */
    fun bar(pct: Int, widthDp: Float, heightDp: Float, density: Float, st: WidgetStyle, over: Boolean = false): Bitmap {
        val w = (widthDp * density).roundToInt().coerceAtLeast(1)
        val h = (heightDp * density).roundToInt().coerceAtLeast(1)
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        val r = h / 2f
        p.color = st.track
        c.drawRoundRect(RectF(0f, 0f, w.toFloat(), h.toFloat()), r, r, p)
        val f = pct.coerceIn(0, 100) / 100f
        if (f > 0f) {
            p.color = if (over) st.expense else st.real
            c.drawRoundRect(RectF(0f, 0f, (w * f).coerceAtLeast(h.toFloat()), h.toFloat()), r, r, p)
        }
        return bmp
    }

    /**
     * 이번 달 한눈에 (0.51): 위에 페이스 막대(쓴 생활비 ÷ 한 달 생활비, 세로 눈금 = 지난 날),
     * 아래에 많이 쓴 분류 몇 줄 (이모지·이름 · 막대 · 금액). 줄 수는 높이에 맞춘다.
     */
    fun month(m: MonthBars, widthDp: Float, heightDp: Float, density: Float, st: WidgetStyle = WidgetStyle.Light): Bitmap {
        val d = density
        val w = (widthDp * d).roundToInt().coerceAtLeast(1)
        val h = (heightDp * d).roundToInt().coerceAtLeast(1)
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        // 페이스 막대
        val barH = 8f * d
        val barTop = 4f * d
        p.color = st.track
        c.drawRoundRect(RectF(0f, barTop, w.toFloat(), barTop + barH), barH / 2, barH / 2, p)
        val spent = m.spentFrac.coerceIn(0f, 1f)
        if (spent > 0f) {
            p.color = if (m.spentFrac > m.elapsedFrac) st.expense else st.real
            c.drawRoundRect(RectF(0f, barTop, (w * spent).coerceAtLeast(barH), barTop + barH), barH / 2, barH / 2, p)
        }
        val mx = (w * m.elapsedFrac.coerceIn(0f, 1f)).coerceIn(1.5f * d, w - 1.5f * d)
        p.color = st.ink
        c.drawRoundRect(RectF(mx - 1.2f * d, 0f, mx + 1.2f * d, barTop * 2 + barH), 1.2f * d, 1.2f * d, p)
        val rowsTop = barTop * 2 + barH + 6f * d
        val rowH = 19f * d
        val k = ((h - rowsTop) / rowH).toInt().coerceIn(0, MONTH_ROWS).coerceAtMost(m.categories.size)
        if (m.categories.isEmpty()) {
            val t = text(11f * d, st.inkMuted).apply { textAlign = Paint.Align.CENTER }
            drawLabel(c, "아직 쓴 생활비가 없어요", w / 2f, rowsTop + (h - rowsTop) / 2 + 4f * d, t, st, d)
            return bmp
        }
        if (k == 0) return bmp
        val pitch = ((h - rowsTop) / k).coerceAtMost(26f * d)
        val labelW = (w * 0.30f).coerceIn(64f * d, 110f * d)
        val amountW = 48f * d
        val label = text(10.5f * d, st.inkSoft)
        val amount = text(10.5f * d, st.ink).apply { textAlign = Paint.Align.RIGHT; isFakeBoldText = true }
        val max = m.categories.first().second.coerceAtLeast(1)
        m.categories.take(k).forEachIndexed { i, (name, value) ->
            val cy = rowsTop + pitch * i + pitch / 2
            drawLabel(c, ellipsize(name, label, labelW - 6f * d), 0f, cy + 3.8f * d, label, st, d)
            val x0 = labelW
            val x1 = w - amountW
            val bh = 6f * d
            p.color = st.track
            c.drawRoundRect(RectF(x0, cy - bh / 2, x1, cy + bh / 2), bh / 2, bh / 2, p)
            p.color = if (i == 0) st.real else withAlphaOf(st.real, 0xA6)
            c.drawRoundRect(RectF(x0, cy - bh / 2, (x0 + (x1 - x0) * value / max).coerceAtLeast(x0 + bh), cy + bh / 2), bh / 2, bh / 2, p)
            drawLabel(c, compactWon(value), w.toFloat(), cy + 3.8f * d, amount, st, d)
        }
        return bmp
    }

    /** 이번 달 위젯에 보일 분류는 많아야 5줄 */
    const val MONTH_ROWS = 5

    /** 폭에 넘치면 끝을 … 로 */
    private fun ellipsize(t: String, p: Paint, max: Float): String {
        if (p.measureText(t) <= max) return t
        var s = t
        while (s.isNotEmpty() && p.measureText("$s…") > max) s = s.dropLast(1)
        return "$s…"
    }

    /** [color]의 투명도만 [alpha](0~255)로 (원래 투명도와 곱한다) */
    private fun withAlphaOf(color: Int, alpha: Int): Int {
        val a = (color ushr 24) * alpha / 255
        return (a shl 24) or (color and 0xFFFFFF)
    }

    /** 무지출 도장 (초록 체크) */
    private fun check(c: Canvas, cx: Float, cy: Float, s: Float, d: Float, color: Int) {
        val p = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = 1.8f * d
            strokeCap = Paint.Cap.ROUND
            strokeJoin = Paint.Join.ROUND
            this.color = color
        }
        c.drawPath(Path().apply { moveTo(cx - s, cy); lineTo(cx - s * 0.3f, cy + s * 0.7f); lineTo(cx + s, cy - s * 0.7f) }, p)
    }

    /** 도트 그림을 정수 배로 키운다 (흐려지지 않게) */
    fun pixels(px: IntArray, w: Int, h: Int, scale: Int): Bitmap {
        val src = Bitmap.createBitmap(px, w, h, Bitmap.Config.ARGB_8888)
        return Bitmap.createScaledBitmap(src, w * scale, h * scale, false)
    }

    /** 색 밝기 (0~1) */
    private fun luminance(c: Int): Float {
        val r = (c shr 16 and 0xFF) / 255f
        val g = (c shr 8 and 0xFF) / 255f
        val b = (c and 0xFF) / 255f
        return 0.2126f * r + 0.7152f * g + 0.0722f * b
    }

    /**
     * 글자 쓰기. 바탕이 비치면(배경화면 위) 글자 둘레에 반대 밝기 테두리를 둘러 어떤 그림 위에서도 읽히게 한다.
     */
    private fun drawLabel(c: Canvas, t: String, x: Float, y: Float, p: Paint, st: WidgetStyle, d: Float) {
        // 비치는 바탕: 테두리 대신 옅은 그림자 (위젯 글자와 같게)
        if (st.clear) {
            c.drawText(t, x, y, Paint(p).apply { setShadowLayer(3f * d, 0f, 1f * d, 0x99000000.toInt()) })
            return
        }
        c.drawText(t, x, y, p)
    }

    private fun text(size: Float, color: Int) = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textSize = size
        this.color = color
    }
}
