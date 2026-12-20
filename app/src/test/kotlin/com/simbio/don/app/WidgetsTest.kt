package com.simbio.don.app

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.view.View
import android.widget.FrameLayout
import android.widget.RemoteViews
import android.widget.TextView
import androidx.test.core.app.ApplicationProvider
import com.simbio.don.app.data.DonDatabase
import com.simbio.don.app.data.DonRepository
import com.simbio.don.app.data.PlanEntity
import com.simbio.don.app.widget.BuddyWidget
import com.simbio.don.app.widget.CalendarWidget
import com.simbio.don.app.widget.GrassWidget
import com.simbio.don.app.widget.SavedWidget
import com.simbio.don.app.widget.WidgetArt
import com.simbio.don.app.widget.Widgets
import com.simbio.don.budget.Category
import com.simbio.don.budget.EntryType
import com.simbio.don.budget.FixedExpense
import com.simbio.don.budget.GrassLevel
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.time.DayOfWeek
import java.time.LocalDate

/** 0.14: 위젯 더 — 무지출 잔디·이번 달 달력·모은 돈·내 캐릭터 (기기 안 기록만 읽는다) */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "ko-rKR-w400dp-h880dp-xhdpi")
class WidgetsTest {
    private val context: Context get() = ApplicationProvider.getApplicationContext()
    private val today = LocalDate.now()

    @Before
    fun setUp() {
        DonDatabase.inMemoryForTests = true
        DonRepository.resetForTests()
    }

    @After
    fun tearDown() = DonRepository.resetForTests()

    /** 두 달 전부터 쓴 사람: 무지출 날·아껴 쓴 날·넘긴 날이 섞여 있다 */
    private fun seed() = runBlocking {
        val repo = DonRepository.get(context)
        repo.completeOnboarding(3_300_000, 25, listOf(FixedExpense("월세", 1_000_000, 1)), 300_000, DayOfWeek.MONDAY, today.minusDays(70))
        for (i in 1..70) {
            val d = today.minusDays(i.toLong())
            val amount = when {
                i % 5 == 0 -> 0L
                i % 7 == 3 -> 95_000L
                i % 3 == 0 -> 8_000L
                else -> 45_000L
            }
            if (amount > 0) repo.addManual(d, amount, if (amount > 50_000) "백화점" else "점심", EntryType.SPEND, Category.FOOD)
        }
        repo.addManual(today, 12_000, "카페", EntryType.SPEND, Category.CAFE)
        repo.savePlan(PlanEntity(epochDay = today.plusDays(3).toEpochDay(), amount = 50_000, label = "친구 생일", category = Category.EVENT.name))
        repo.addGoal("여행 자금", 2_000_000, "flight", today)
        repo
    }

    /** 복잡한 배경화면 흉내: 하늘 그라데이션 + 어두운 전선·건물 + 흰 구름 (투명 바탕 위젯이 읽히는지 보려고) */
    private fun busyWallpaper(c: Canvas, w: Int, h: Int) {
        val p = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG)
        p.shader = android.graphics.LinearGradient(0f, 0f, 0f, h.toFloat(), 0xFF2E5E86.toInt(), 0xFF46A3B0.toInt(), android.graphics.Shader.TileMode.CLAMP)
        c.drawRect(0f, 0f, w.toFloat(), h.toFloat(), p)
        p.shader = null
        p.color = 0xFFE9F2F5.toInt()
        listOf(0.2f to 0.35f, 0.55f to 0.6f, 0.8f to 0.25f, 0.4f to 0.85f).forEach { (x, y) ->
            c.drawOval(w * x - 60f, h * y - 22f, w * x + 70f, h * y + 26f, p)
        }
        p.color = 0xFF2A1E1A.toInt()
        c.drawRect(0f, h * 0.55f, w * 0.38f, h.toFloat(), p)
        p.strokeWidth = 3f
        repeat(4) { i -> c.drawLine(w * (0.25f + i * 0.08f), 0f, w * (0.5f + i * 0.1f), h.toFloat(), p) }
    }

    private fun render(rv: RemoteViews, wDp: Int, hDp: Int, name: String, busy: Boolean = false): View {
        val d = context.resources.displayMetrics.density
        val parent = FrameLayout(context)
        val view = rv.apply(context, parent)
        val w = (wDp * d).toInt()
        val h = (hDp * d).toInt()
        view.measure(View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(h, View.MeasureSpec.EXACTLY))
        view.layout(0, 0, w, h)
        System.getProperty("screenshotDir")?.let { dir ->
            val bmp = Bitmap.createBitmap(w + 32, h + 32, Bitmap.Config.ARGB_8888)
            val c = Canvas(bmp)
            if (busy) busyWallpaper(c, w + 32, h + 32) else c.drawColor(0xFF8FA3B8.toInt()) // 홈 화면 배경처럼
            c.translate(16f, 16f)
            view.draw(c)
            File(dir).apply { mkdirs() }.resolve("$name.png").outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
        }
        return view
    }

    private fun View.text(id: Int) = (findViewById<TextView>(id)).text.toString()

    /** 위젯 고르기 화면에 보일 미리보기 그림을 res에 다시 만든다 (./gradlew ... -PwidgetSamples) — 꽉 찬 예시 기록으로 */
    @Test
    fun 미리보기_그림() {
        val dir = System.getProperty("widgetSamples") ?: return
        fun save(name: String, bmp: Bitmap) = File(dir).resolve("widget_${name}_sample.png").outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
        val day = LocalDate.of(2026, 10, 24)
        val rnd = kotlin.random.Random(7)
        val entries = (1..200).mapNotNull { i ->
            val amount = listOf(0L, 0L, 8_000L, 15_000L, 22_000L, 28_000L, 45_000L)[rnd.nextInt(7)]
            if (amount == 0L) null else com.simbio.don.budget.Entry(day.minusDays(i.toLong()), amount, "가게", EntryType.SPEND)
        } + com.simbio.don.budget.Entry(day, 9_000, "카페", EntryType.SPEND)
        val start = LocalDate.of(2026, 10, 1)
        val inMonth = entries.filter { it.date >= start } + com.simbio.don.budget.Entry(LocalDate.of(2026, 10, 10), 3_300_000, "월급", EntryType.INCOME)
        val cal = com.simbio.don.app.widget.CalendarCells(
            start, LocalDate.of(2026, 10, 31), day,
            spent = com.simbio.don.budget.Stats.daily(inMonth, livingOnly = true),
            noSpend = (1..23).map { start.plusDays(it - 1L) }.filter { d -> entries.none { it.date == d } }.toSet(),
            planned = mapOf(LocalDate.of(2026, 10, 28) to 50_000L),
            dailyPlan = 30_000,
            income = com.simbio.don.budget.Stats.dailyIncome(inMonth),
            expense = com.simbio.don.budget.Stats.daily(inMonth),
        )
        val (gw, gh) = GrassWidget.imageSize(250f, 110f)
        val grass = com.simbio.don.budget.Grasses.of(entries, day, GrassWidget.weeksFor(gw, gh), 30_000, since = day.minusDays(400))
        save("grass", WidgetArt.grass(grass, gw, gh, 2f))
        save("calendar", WidgetArt.calendar(cal, 306f, 256f, 2f))
        val px = com.simbio.don.app.ui.kit.CharacterRenderer.pixels(context, com.simbio.don.game.CharacterLook.MALE, com.simbio.don.game.Mood.HAPPY)
        save("buddy", WidgetArt.pixels(px, com.simbio.don.app.ui.kit.CharacterRenderer.W, com.simbio.don.app.ui.kit.CharacterRenderer.H, 6))
    }

    @Test
    fun 위젯_넷을_그린다() {
        val repo = seed()
        render(runBlocking { GrassWidget().views(context, 1, 250f, 110f) }, 250, 110, "w1_grass")

        // 위젯에 그린 잔디는 기록 그대로
        val home = runBlocking { Widgets.home(context) }!!
        val g = runBlocking { repo.grass(home.today, 10, Widgets.dailyPlan(home)) }
        val byDate = g.days.associateBy { it.date }
        assertEquals(GrassLevel.NO_SPEND, byDate.getValue(today.minusDays(5)).level)
        assertEquals(GrassLevel.OVER, byDate.getValue(today.minusDays(3)).level)
        assertEquals(GrassLevel.LOW, byDate.getValue(today.minusDays(6)).level)
        assertEquals(GrassLevel.LOW, byDate.getValue(today).level)

        val calView = render(runBlocking { CalendarWidget().views(context, 2, 330f, 320f) }, 330, 320, "w2_calendar")
        assertTrue(calView.text(R.id.widget_sub).startsWith("생활비 "))
        assertEquals(LocalDate.ofEpochDay(today.plusDays(3).toEpochDay()), CalendarWidget.cells(home).planned.keys.single())

        val savedView = render(runBlocking { SavedWidget().views(context, 3, 250f, 160f) }, 250, 160, "w3_saved")
        assertEquals("여행 자금 · 200만원", savedView.text(R.id.widget_goal))

        val buddyView = render(runBlocking { BuddyWidget().views(context, 4, 170f, 170f) }, 170, 170, "w4_buddy")
        assertTrue(buddyView.text(R.id.widget_sub).isNotBlank())
    }

    @Test
    fun 잔디_위젯은_가로가_넓으면_주를_늘려_양옆을_채운다() {
        // 헬리오스 4×2 위젯과 같은 크기(250×110dp)면 7줄 높이에 맞춘 칸으로 18주가 들어간다
        val (gw, gh) = GrassWidget.imageSize(250f, 110f)
        val weeks = GrassWidget.weeksFor(gw, gh)
        assertEquals(18, weeks)
        // 7줄 높이에 맞춘 칸 간격으로 그린 칸들이 가로 폭을 넘지 않는다
        val pitch = gh / 7f
        assertTrue(weeks * pitch - pitch * 0.18f <= gw + 0.01f)
        // 더 넓으면 더 많이, 그래도 1년(53주)까지
        assertTrue(GrassWidget.weeksFor(GrassWidget.imageSize(330f, 110f).first, gh) > weeks)
        assertEquals(GrassWidget.MAX_WEEKS, GrassWidget.weeksFor(2000f, gh))
        // 세로로 길쭉해도 12주보다 줄지 않는다
        assertEquals(WidgetArt.GRASS_WEEKS, GrassWidget.weeksFor(100f, 300f))
    }

    @Test
    fun 잔디_위젯은_7줄_12주_칸만_글씨_없이() {
        seed()
        val wide = render(runBlocking { GrassWidget().views(context, 1, 250f, 110f) }, 250, 110, "w1_grass")
        // 글씨는 하나도 없다 (제목·칩 없음)
        assertTrue(wide.findViewById<TextView>(R.id.widget_title) == null && wide.findViewById<TextView>(R.id.widget_sub) == null)
        render(runBlocking { GrassWidget().views(context, 1, 180f, 70f) }, 180, 70, "w1_grass_small")
        render(runBlocking { GrassWidget().views(context, 1, 330f, 170f) }, 330, 170, "w1_grass_big")
        // 12주 × 7일 = 84칸
        val home = runBlocking { Widgets.home(context) }!!
        val g = runBlocking { com.simbio.don.app.data.DonRepository.get(context).grass(home.today, WidgetArt.GRASS_WEEKS, Widgets.dailyPlan(home)) }
        assertEquals(12, g.weeks.size)
        assertTrue(g.weeks.all { it.size == 7 })
        // 어둡게 · 투명
        com.simbio.don.app.UiPrefs.setWidgetTheme(context, com.simbio.don.app.ui.ThemeMode.DARK)
        com.simbio.don.app.UiPrefs.setWidgetOpacity(context, 0)
        render(runBlocking { GrassWidget().views(context, 1, 250f, 110f) }, 250, 110, "w1_grass_clear", busy = true)
    }

    @Test
    fun 캘린더를_이으면_위젯_달력에_일정_점() {
        seed()
        val home = runBlocking { Widgets.home(context) }!!
        assertTrue(CalendarWidget.cells(home, runBlocking { CalendarWidget.eventColors(context, home) }).events.isEmpty())
        val fake = com.simbio.don.app.calendar.FakeCalendarSource()
        fake.list += com.simbio.don.app.calendar.CalEvent(1, 1, "민지 결혼식", today.plusDays(2), null, 0xFFE67C73.toInt())
        fake.list += com.simbio.don.app.calendar.CalEvent(2, 1, "팀 회식", today, 19 * 60, 0xFF4285F4.toInt())
        com.simbio.don.app.calendar.PhoneCalendar.sourceForTests = fake
        try {
            com.simbio.don.app.calendar.PhoneCalendar.setOn(context, true)
            val cells = CalendarWidget.cells(home, runBlocking { CalendarWidget.eventColors(context, home) })
            assertEquals(listOf(0xFFE67C73.toInt()), cells.events[today.plusDays(2)])
            assertEquals(listOf(0xFF4285F4.toInt()), cells.events[today])
            render(runBlocking { CalendarWidget().views(context, 2, 330f, 320f) }, 330, 320, "w2_calendar_events")
        } finally {
            com.simbio.don.app.calendar.PhoneCalendar.sourceForTests = null
        }
    }

    @Test
    fun 처음_설정_전이면_안내만() {
        // 잔디는 글씨 없이 빈 칸만
        render(runBlocking { GrassWidget().views(context, 1, 250f, 110f) }, 250, 110, "w0_grass_empty")
        assertEquals("앱을 열어 처음 설정을 해 주세요", render(runBlocking { SavedWidget().views(context, 3, 250f, 160f) }, 250, 160, "w0_saved_empty").text(R.id.widget_sub))
    }

    /** 0.51: 이번 주 위젯은 크기에 맞춰 채운다 — 사용자 홈 화면의 4×2(약 378×211dp)에서 날마다 막대 그림이 들어간다 */
    @Test
    fun 이번_주_위젯은_크기에_맞춰_칸을_늘린다() {
        // 작으면 예전처럼 (그림 없이)
        val small = com.simbio.don.app.widget.WeekWidget.plan(250f, 130f)
        assertTrue(!small.chart && !small.sideToday && small.recent == 0)
        // 사용자 화면의 4×2: 막대 그림 + 오늘 남은 돈은 금액 옆
        val wide = com.simbio.don.app.widget.WeekWidget.plan(378f, 211f)
        assertTrue(wide.chart && wide.sideToday && wide.recent == 0)
        assertTrue("그림 높이 ${wide.chartH}", wide.chartH >= 60f)
        // 더 크면 최근 기록 3줄
        val tall = com.simbio.don.app.widget.WeekWidget.plan(378f, 360f)
        assertTrue(tall.chart && tall.recent == 3)
        // 런처가 조금 낮게 알려 줘도(약 190dp) 그림은 들어간다
        assertTrue(com.simbio.don.app.widget.WeekWidget.plan(378f, 190f).chart)
        // 폰 글자를 크게 하면 그림 자리가 줄어든다
        assertTrue(com.simbio.don.app.widget.WeekWidget.plan(378f, 211f, 1.3f).chartH < wide.chartH)
        // 작은 위젯이 넘치면 아래 줄을 빼고 위부터 (+ 버튼이 잘리지 않게), 자리가 남으면 가운데
        assertTrue(!small.showSub && !small.center && small.tight && small.showBar)
        assertTrue(!com.simbio.don.app.widget.WeekWidget.plan(250f, 100f).showBar)
        assertTrue(com.simbio.don.app.widget.WeekWidget.plan(250f, 180f).let { !it.chart && it.showSub && it.center })

        seed()
        val home = runBlocking { Widgets.home(context) }!!
        // 막대를 더하면 이번 주 쓴 돈
        val bars = com.simbio.don.app.widget.WeekWidget.bars(home)!!
        assertEquals(home.currentWeek!!.spent, bars.days.sumOf { it.spent })
        assertEquals(home.currentWeek!!.week.days, bars.days.size)
        assertEquals(12_000L, bars.days.single { it.date == today }.spent)

        val m = render(runBlocking { com.simbio.don.app.widget.WeekWidget().views(context, 1, 378f, 211f) }, 378, 211, "w11_week_4x2")
        assertEquals(View.VISIBLE, m.findViewById<View>(R.id.widget_chart).visibility)
        assertEquals(View.VISIBLE, m.findViewById<View>(R.id.widget_today_box).visibility)
        assertEquals(View.GONE, m.findViewById<View>(R.id.widget_today).visibility)
        assertTrue(m.text(R.id.widget_today_label).isNotBlank() && m.text(R.id.widget_today_value).endsWith("원"))
        assertTrue(m.text(R.id.widget_sub_right).endsWith("남음") || m.text(R.id.widget_sub_right) == "오늘이 마지막 날")
        // 그림은 위젯 안에 들어간다
        val chart = m.findViewById<View>(R.id.widget_chart)
        assertTrue("그림 높이 ${chart.height}", chart.height > 0 && chart.bottom <= (211 * context.resources.displayMetrics.density).toInt())
        assertTrue(m.findViewById<View>(R.id.widget_chart).contentDescription.toString().contains("12,000원"))

        val l = render(runBlocking { com.simbio.don.app.widget.WeekWidget().views(context, 1, 378f, 360f) }, 378, 360, "w12_week_tall")
        assertEquals(View.VISIBLE, l.findViewById<View>(R.id.widget_recent).visibility)
        assertTrue(l.text(R.id.widget_r1_label).contains("카페"))
        assertEquals("−12,000원", l.text(R.id.widget_r1_amount))

        // 작은 위젯은 예전 그대로 (오늘 남은 돈 한 줄)
        val s = render(runBlocking { com.simbio.don.app.widget.WeekWidget().views(context, 1, 250f, 130f) }, 250, 130, "w13_week_small")
        assertEquals(View.GONE, s.findViewById<View>(R.id.widget_chart).visibility)
        assertTrue(s.text(R.id.widget_today).startsWith("오늘"))
        // 쓴 돈 막대까지 위젯 안쪽에 다 들어간다
        val bar = s.findViewById<View>(R.id.widget_bar)
        val content = s.findViewById<View>(R.id.widget_content)
        assertTrue("막대 아래 ${bar.bottom} / ${content.height - content.paddingBottom}", bar.bottom <= content.height - content.paddingBottom)

        // 어둡게 · 투명 (사용자 화면처럼)
        UiPrefs.setWidgetTheme(context, com.simbio.don.app.ui.ThemeMode.DARK)
        UiPrefs.setWidgetOpacity(context, 0)
        render(runBlocking { com.simbio.don.app.widget.WeekWidget().views(context, 1, 378f, 211f) }, 378, 211, "w14_week_4x2_clear", busy = true)
        UiPrefs.setWidgetOpacity(context, 100)
        render(runBlocking { com.simbio.don.app.widget.WeekWidget().views(context, 1, 378f, 211f) }, 378, 211, "w15_week_4x2_dark")
    }

    /** 0.51: 최근 기록 위젯 — 높이만큼 줄이 늘고, 앱 가계부처럼 금액 색·부호 */
    @Test
    fun 최근_기록_위젯() {
        seed()
        assertEquals(4, com.simbio.don.app.widget.RecentWidget.rows(211f))
        assertEquals(1, com.simbio.don.app.widget.RecentWidget.rows(80f))
        assertEquals(6, com.simbio.don.app.widget.RecentWidget.rows(600f))
        val v = render(runBlocking { com.simbio.don.app.widget.RecentWidget().views(context, 5, 378f, 211f) }, 378, 211, "w16_recent_4x2")
        assertEquals("카페", v.text(R.id.widget_row1_label))
        assertEquals("−12,000원", v.text(R.id.widget_row1_amount))
        assertTrue(v.text(R.id.widget_row1_meta) == "오늘" || Regex("\\d\\d:\\d\\d").matches(v.text(R.id.widget_row1_meta)))
        // 어제 점심 45,000원
        assertEquals("어제", v.text(R.id.widget_row2_meta))
        assertEquals("점심", v.text(R.id.widget_row2_label))
        assertEquals(View.VISIBLE, v.findViewById<View>(R.id.widget_row4).visibility)
        assertEquals(View.GONE, v.findViewById<View>(R.id.widget_row5).visibility)
        assertTrue(v.text(R.id.widget_sub).startsWith("오늘 쓴 돈 12,000원 · 이번 주 "))
        // 줄이 위젯 안에 다 들어간다
        val d = context.resources.displayMetrics.density
        assertTrue(v.findViewById<View>(R.id.widget_row4).bottom <= (211 * d).toInt())
        UiPrefs.setWidgetTheme(context, com.simbio.don.app.ui.ThemeMode.DARK)
        UiPrefs.setWidgetOpacity(context, 0)
        render(runBlocking { com.simbio.don.app.widget.RecentWidget().views(context, 5, 378f, 211f) }, 378, 211, "w17_recent_4x2_clear", busy = true)
        UiPrefs.setWidgetOpacity(context, 100)
        render(runBlocking { com.simbio.don.app.widget.RecentWidget().views(context, 5, 378f, 330f) }, 378, 330, "w18_recent_tall_dark")
    }

    /** 0.51: 이번 달 한눈에 위젯 — 남은·쓴 생활비, 수입, 페이스, 많이 쓴 분류 */
    @Test
    fun 이번_달_위젯() {
        seed()
        val home = runBlocking { Widgets.home(context) }!!
        val s = com.simbio.don.app.widget.MonthWidget.summary(home)
        assertEquals(home.plan.disposable - home.monthLiving, s.left)
        assertEquals("🍚 식비", s.bars.categories.first().first)
        assertTrue(s.pace.startsWith("지난 날 "))
        val v = render(runBlocking { com.simbio.don.app.widget.MonthWidget().views(context, 6, 378f, 211f) }, 378, 211, "w19_month_4x2")
        assertEquals(com.simbio.don.budget.Won.format(home.monthLiving), v.text(R.id.widget_s2_value))
        assertEquals(View.VISIBLE, v.findViewById<View>(R.id.widget_chart).visibility)
        assertTrue(v.text(R.id.widget_badge).startsWith("월급까지 ") || v.text(R.id.widget_badge) == "오늘 월급날")
        // 좁으면 줄여 적는다 ("123.5만원")
        val narrow = render(runBlocking { com.simbio.don.app.widget.MonthWidget().views(context, 6, 250f, 120f) }, 250, 120, "w20_month_small")
        assertTrue(narrow.text(R.id.widget_s2_value).let { it.endsWith("만원") || it.length <= 7 })
        assertEquals(View.GONE, narrow.findViewById<View>(R.id.widget_chart).visibility)
        UiPrefs.setWidgetTheme(context, com.simbio.don.app.ui.ThemeMode.DARK)
        UiPrefs.setWidgetOpacity(context, 0)
        render(runBlocking { com.simbio.don.app.widget.MonthWidget().views(context, 6, 378f, 211f) }, 378, 211, "w21_month_4x2_clear", busy = true)
    }

    @Test
    fun 새_위젯도_처음_설정_전이면_안내만() {
        val r = render(runBlocking { com.simbio.don.app.widget.RecentWidget().views(context, 5, 378f, 211f) }, 378, 211, "w0_recent_empty")
        assertEquals("앱을 열어 처음 설정을 해 주세요", r.text(R.id.widget_sub))
        assertEquals(View.GONE, r.findViewById<View>(R.id.widget_row1).visibility)
        val m = render(runBlocking { com.simbio.don.app.widget.MonthWidget().views(context, 6, 378f, 211f) }, 378, 211, "w0_month_empty")
        assertEquals("앱을 열어 처음 설정을 해 주세요", m.text(R.id.widget_pace))
        val w = render(runBlocking { com.simbio.don.app.widget.WeekWidget().views(context, 1, 378f, 211f) }, 378, 211, "w0_week_empty")
        assertEquals("앱을 열어 처음 설정을 해 주세요", w.text(R.id.widget_today))
        // 설정에서 고를 위젯이 일곱 가지
        assertEquals(7, com.simbio.don.app.widget.WidgetKind.entries.size)
    }

    /** 0.15: 위젯 색(어둡게)·바탕 투명 — 배경화면 위에 놓인 모습 */
    @Test
    fun 위젯_색과_투명() {
        seed()
        UiPrefs.setWidgetTheme(context, com.simbio.don.app.ui.ThemeMode.DARK)
        UiPrefs.setWidgetOpacity(context, 0)
        val st = com.simbio.don.app.widget.WidgetStyle.of(context)
        assertTrue(st.dark)
        assertEquals(0, st.bgAlpha)
        render(runBlocking { GrassWidget().views(context, 1, 250f, 110f) }, 250, 110, "w5_grass_dark_clear", busy = true)
        render(runBlocking { CalendarWidget().views(context, 2, 330f, 320f) }, 330, 320, "w6_calendar_dark_clear", busy = true)
        // 밝게 + 투명 (글자가 어두워 배경화면에 묻히기 쉬운 경우)
        UiPrefs.setWidgetTheme(context, com.simbio.don.app.ui.ThemeMode.LIGHT)
        render(runBlocking { GrassWidget().views(context, 1, 250f, 110f) }, 250, 110, "w5b_grass_light_clear", busy = true)
        render(runBlocking { com.simbio.don.app.widget.WeekWidget.render(context, runBlocking { Widgets.home(context) }) }, 250, 130, "w5d_week_light_clear", busy = true)
        render(runBlocking { SavedWidget().views(context, 3, 250f, 160f) }, 250, 160, "w5e_saved_light_clear", busy = true)
        UiPrefs.setWidgetTheme(context, com.simbio.don.app.ui.ThemeMode.DARK)
        UiPrefs.setWidgetOpacity(context, 50)
        val saved = render(runBlocking { SavedWidget().views(context, 3, 250f, 160f) }, 250, 160, "w7_saved_dark_half")
        // 어둡게는 어두운 막대만 보인다
        assertEquals(View.GONE, saved.findViewById<View>(R.id.widget_progress).visibility)
        assertEquals(View.VISIBLE, saved.findViewById<View>(R.id.widget_progress_dark).visibility)
        render(runBlocking { BuddyWidget().views(context, 4, 170f, 170f) }, 170, 170, "w8_buddy_dark_half")
        val home = runBlocking { Widgets.home(context) }
        render(com.simbio.don.app.widget.WeekWidget.render(context, home), 250, 130, "w9_week_dark_half")
        UiPrefs.setWidgetTheme(context, com.simbio.don.app.ui.ThemeMode.LIGHT)
        UiPrefs.setWidgetOpacity(context, 25)
        render(com.simbio.don.app.widget.WeekWidget.render(context, home), 250, 130, "w10_week_light_quarter")
    }
}
