package com.simbio.don.app

import android.graphics.Bitmap
import android.graphics.Canvas
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.test.core.app.ApplicationProvider
import com.simbio.don.app.data.AccountType
import com.simbio.don.app.data.DonDatabase
import com.simbio.don.app.data.DonRepository
import com.simbio.don.app.data.EntryEntity
import com.simbio.don.app.ui.HomeHero
import com.simbio.don.app.ui.QuickAmount
import com.simbio.don.budget.Category
import com.simbio.don.budget.DayBudget
import com.simbio.don.budget.EntryType
import com.simbio.don.budget.FixedExpense
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.ExternalResource
import org.junit.rules.RuleChain
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalTime

/** 0.47: 새 홈 인사·게이지 계산과 + 버튼을 길게 눌러 여는 빠른 기록 */
class QuickAmountTest {
    @Test
    fun 숫자판은_자리를_붙이고_지우고_너무_크면_무시한다() {
        var a = 0L
        listOf("4", "5", "00").forEach { a = QuickAmount.press(a, it) }
        assertEquals(4_500L, a)
        assertEquals(450L, QuickAmount.press(a, "⌫"))
        assertEquals(0L, QuickAmount.press(0, "⌫"))
        assertEquals(4_500L, QuickAmount.press(a, "x"))
        assertEquals(QuickAmount.MAX, QuickAmount.press(QuickAmount.MAX, "9"))
        assertEquals(14_500L, QuickAmount.plus(a, 10_000))
        assertEquals(QuickAmount.MAX, QuickAmount.plus(QuickAmount.MAX - 1, 10_000))
    }

    private fun entry(label: String, c: Category, type: EntryType = EntryType.SPEND) =
        EntryEntity(epochDay = 0, amount = 1_000, label = label, type = type.name, source = "MANUAL", category = c.name)

    @Test
    fun 분류는_최근에_쓴_것부터_그리고_기본으로_채운다() {
        val entries = listOf(
            entry("스타벅스", Category.CAFE),
            entry("월급", Category.SALARY, EntryType.INCOME),
            entry("김밥천국", Category.FOOD),
            entry("메가커피", Category.CAFE),
            entry("", Category.CAFE),
        )
        val cats = QuickAmount.categories(entries)
        assertEquals(listOf(Category.CAFE, Category.FOOD, Category.TRANSPORT, Category.SHOPPING, Category.LIVING, Category.ETC), cats)
        assertEquals(listOf("스타벅스", "메가커피"), QuickAmount.labels(entries, Category.CAFE))
        assertEquals(listOf(Category.FOOD, Category.CAFE, Category.TRANSPORT, Category.SHOPPING, Category.LIVING, Category.ETC), QuickAmount.categories(emptyList()))
    }

    @Test
    fun 이름을_안_적으면_분류_이름으로_지금_시각에_남긴다() {
        val d = QuickAmount.draft(LocalDate.of(2026, 12, 11), LocalTime.of(8, 30), 4_500, "  ", Category.CAFE)
        assertEquals("카페·간식", d.label)
        assertEquals(EntryType.SPEND, d.type)
        assertEquals(8 * 60 + 30, d.minuteOfDay)
        assertEquals(4_500L, d.amount)
    }

    @Test
    fun 홈_인사와_게이지() {
        val fresh = DayBudget(allowance = 30_000, spentDaily = 0, spentBig = 0, reserved = 0, daysLeft = 4)
        val half = fresh.copy(spentDaily = 15_000)
        val over = fresh.copy(spentDaily = 40_000)
        assertEquals("좋은 아침이에요", HomeHero.greeting(8, fresh))
        assertEquals("오늘은 아직 무지출이에요", HomeHero.greeting(19, fresh))
        assertEquals("오늘 하루 수고했어요", HomeHero.greeting(19, half))
        assertEquals("오늘은 조금 넘었어요. 내일 다시 맞춰요", HomeHero.greeting(9, over))
        assertEquals(1f, HomeHero.ringFraction(fresh))
        assertEquals(0.5f, HomeHero.ringFraction(half))
        assertEquals(1f, HomeHero.ringFraction(over))
        assertEquals(0f, HomeHero.ringFraction(fresh.copy(allowance = 0)))
        assertEquals(50, HomeHero.percentLeft(half))
    }
}

@OptIn(ExperimentalTestApi::class)
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "ko-rKR-w400dp-h880dp-xhdpi")
class QuickAddFlowTest {
    private val appContext: android.content.Context get() = ApplicationProvider.getApplicationContext()
    val rule = createAndroidComposeRule<MainActivity>()

    @get:Rule
    val chain: RuleChain = RuleChain.outerRule(object : ExternalResource() {
        override fun before() {
            DonDatabase.inMemoryForTests = true
            DonRepository.resetForTests()
            val today = LocalDate.now()
            val start = today.minusDays(6)
            val repo = DonRepository.get(appContext)
            runBlocking {
                repo.completeOnboarding(
                    3_300_000, start.dayOfMonth, listOf(FixedExpense("월세", 700_000)), 500_000, DayOfWeek.MONDAY, start, null,
                    accounts = listOf(DonRepository.AccountDraft("생활비 통장", AccountType.BANK, 1_500_000)),
                )
                repo.addManual(start.plusDays(1), 12_000, "김밥천국", EntryType.SPEND, Category.FOOD)
                repo.addManual(start.plusDays(2), 4_800, "메가커피", EntryType.SPEND, Category.CAFE)
            }
        }

        override fun after() {
            DonRepository.resetForTests()
        }
    }).around(rule)

    private fun shot(name: String) {
        val dir = System.getProperty("screenshotDir") ?: return
        rule.waitForIdle()
        val bmp = rule.runOnUiThread {
            val view = rule.activity.window.decorView
            Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888).also { view.draw(Canvas(it)) }
        }
        File(dir).apply { mkdirs() }.resolve("$name.png").outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    private fun waitText(text: String, substring: Boolean = false) = rule.waitUntilAtLeastOneExists(hasText(text, substring = substring), 5_000)

    private fun <T> db(block: suspend com.simbio.don.app.data.DonDao.() -> T): T {
        val dao = DonDatabase.get(appContext).dao()
        var r: Result<T>? = null
        val t = Thread { r = runCatching { runBlocking { dao.block() } } }
        t.start()
        rule.waitUntil(10_000) {
            org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()
            !t.isAlive
        }
        return r!!.getOrThrow()
    }

    @Test
    fun 길게_눌러_세_번_만에_기록한다() {
        waitText("실제 내 돈 · 오늘과 이번 주")
        shot("qa00_home")
        rule.onNodeWithContentDescription("가계부 쓰기").performTouchInput { longClick() }
        waitText("빠른 기록")
        waitText("얼마 썼어요?")
        listOf("4", "5", "00").forEach { rule.onNodeWithContentDescription("숫자 $it").performClick() }
        shot("qa01_sheet")
        rule.onNodeWithText("기록하기", substring = true).performClick()
        waitText("기록했어요", substring = true)
        shot("qa02_saved")

        rule.waitUntil(5_000) { db { allEntriesNow() }.any { it.amount == 4_500L } }
        val saved = db { allEntriesNow() }.single { it.amount == 4_500L }
        assertEquals("카페·간식", saved.label)
        assertEquals(Category.CAFE.name, saved.category)
        assertEquals(LocalDate.now().toEpochDay(), saved.epochDay)
        assertTrue(saved.minuteOfDay != null)
    }
}
