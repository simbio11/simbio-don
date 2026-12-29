package com.simbio.don.app

import android.app.Application
import android.graphics.Bitmap
import android.graphics.Canvas
import androidx.activity.ComponentActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import com.simbio.don.app.data.AccountBalance
import com.simbio.don.app.data.AccountEntity
import com.simbio.don.app.data.AccountType
import com.simbio.don.app.data.AppRuleEntity
import com.simbio.don.app.data.EntryEntity
import com.simbio.don.app.notify.PayLog
import com.simbio.don.app.ui.AccountDetailScreen
import com.simbio.don.app.ui.AccountEditScreen
import com.simbio.don.app.ui.AssetsScreen
import com.simbio.don.app.ui.DonColors
import com.simbio.don.app.ui.DonPalette
import com.simbio.don.app.ui.DonTheme
import com.simbio.don.app.ui.PayConfirmCard
import com.simbio.don.app.ui.PayCheckScreen
import com.simbio.don.app.ui.PayStatus
import com.simbio.don.app.ui.WalletSeen
import com.simbio.don.app.ui.WalletStageCard
import com.simbio.don.app.ui.kit.Motion
import com.simbio.don.budget.Category
import com.simbio.don.budget.EntrySource
import com.simbio.don.budget.EntryType
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Rule
import org.junit.rules.ExternalResource
import org.junit.rules.RuleChain
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.time.LocalDate

/**
 * 돈 알림 창 점검·통장 지갑 화면 그림 (0.57). `-Pscreenshots`로 돌리면 app/build/screenshots/w*.png.
 * 그림을 남길 때만 돈다: 전체 테스트와 한 번에 돌면 앞 테스트가 남긴 일 때문에 화면이 '멈춤'이 안 돼 실패한다.
 * 화면 동작은 WalletTest·PayCheckTest가 본다.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "ko-rKR-w400dp-h880dp-xhdpi")
class WalletShotTest {
    val rule = createAndroidComposeRule<ComponentActivity>()

    /** 화면을 띄우기 전에 건너뛴다 (Robolectric의 @BeforeClass는 첫 테스트만 건너뛰게 한다) */
    @get:Rule
    val chain: RuleChain = RuleChain.outerRule(object : ExternalResource() {
        override fun before() = assumeTrue(System.getProperty("screenshotDir") != null)
    }).around(rule)

    private val today = LocalDate.of(2026, 10, 27)

    private val salary = AccountEntity(id = 1, name = "월급 통장", type = AccountType.BANK.name, opening = 0, sortOrder = 0, packageName = "com.kebhana.hanapush", tails = "u8507")
    private val living = AccountEntity(id = 2, name = "생활비 통장", type = AccountType.BANK.name, opening = 0, sortOrder = 1, packageName = "com.shinhan.sbanking", words = "viva.republica.toss|생활비")
    private val card = AccountEntity(id = 3, name = "신한카드", type = AccountType.CARD.name, opening = 0, sortOrder = 2, packageName = "com.shcard.smartpay", tails = "c1234")
    private val saving = AccountEntity(id = 4, name = "비상금 통장", type = AccountType.SAVINGS.name, opening = 0, sortOrder = 3)
    private val accounts = listOf(salary, living, card, saving)
    private val names = accounts.associate { it.id to it.name }
    private val apps = mapOf("com.kebhana.hanapush" to "하나은행", "com.shinhan.sbanking" to "신한은행", "com.shcard.smartpay" to "신한 SOL페이", "viva.republica.toss" to "토스")
    private val rules = apps.map { AppRuleEntity(it.key, it.value, true, "") }

    private var next = 1L
    private fun entry(day: Int, type: EntryType, amount: Long, label: String, account: Long?, to: Long? = null, category: Category = Category.ETC) = EntryEntity(
        id = next++, epochDay = today.withDayOfMonth(day).toEpochDay(), amount = amount, label = label, type = type.name,
        source = EntrySource.NOTIFICATION.name, category = category.name, accountId = account, toAccountId = to, minuteOfDay = 9 * 60 + day,
    )

    private val entries = listOf(
        entry(27, EntryType.SPEND, 6_500, "스타벅스", 2, category = Category.CAFE),
        entry(26, EntryType.SPEND, 12_000, "김밥천국", 2, category = Category.FOOD),
        entry(25, EntryType.INCOME, 3_300_000, "(주)회사", 1, category = Category.SALARY),
        entry(25, EntryType.TRANSFER, 900_000, "이체", 1, to = 2),
        entry(25, EntryType.TRANSFER, 300_000, "이체", 1, to = 4),
        entry(20, EntryType.TRANSFER, 450_000, "카드값", 2, to = 3),
    )

    private val app get() = ApplicationProvider.getApplicationContext<Application>()

    @Before
    fun setUp() {
        DonColors.palette = DonPalette.Light
        Motion.reduced = false
        app.getSharedPreferences("wallet_stage", 0).edit().clear().commit()
    }

    private fun shot(name: String) {
        rule.waitForIdle()
        val dir = System.getProperty("screenshotDir") ?: return
        val bmp = rule.runOnUiThread {
            val view = rule.activity.window.decorView
            Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888).also { view.draw(Canvas(it)) }
        }
        File(dir).apply { mkdirs() }.resolve("$name.png").outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    private fun show(content: @Composable () -> Unit) = rule.setContent {
        DonTheme { Box(Modifier.fillMaxSize().background(DonColors.Bg)) { content() } }
    }

    @Test
    fun `점검 화면 그림`() {
        show {
            PayCheckScreen(
                status = PayStatus(listener = true, connected = true, notify = false, overlay = false, battery = false),
                watched = listOf("토스", "신한은행", "신한 SOL페이"),
                unread = listOf("com.samsung.android.spay" to "삼성 월렛"),
                log = listOf(
                    PayLog.Item(1_793_000_000_000, "신한 SOL페이", 6_500, "적었지만 알림 권한이 없어 아무것도 못 띄웠어요", false),
                    PayLog.Item(1_792_990_000_000, "토스", null, "돈 알림이 아니라고 봤어요", false),
                ),
                test = null,
                onBack = {}, onListener = {}, onReconnect = {}, onNotify = {}, onOverlay = {}, onAppInfo = {}, onBattery = {},
                onPopupOn = {}, onTest = {}, onWatch = {},
            )
        }
        rule.onNodeWithText("돈 알림 창 점검").assertExists()
        shot("w1_pay_check")
    }

    @Test
    fun `통장 목록 그림`() {
        WalletSeen.set(app, 1_000)
        show {
            AssetsScreen(
                balances = listOf(AccountBalance(salary, 2_100_000), AccountBalance(living, 431_500), AccountBalance(card, -18_500), AccountBalance(saving, 1_300_000)),
                onOpen = {}, onAdd = {}, onTransfer = {}, month = entries, appNames = apps, recent = entries, today = today,
            )
        }
        rule.onNodeWithText("이번 달 통장끼리 옮긴 돈").assertExists()
        shot("w2_wallets")
    }

    @Test
    fun `통장 화면 그림`() {
        show {
            AccountDetailScreen(
                balance = AccountBalance(living, 431_500),
                entries = entries.filter { it.accountId == 2L || it.toAccountId == 2L },
                accountNames = names,
                onEdit = {}, onTransfer = {}, onOpen = {}, onBack = {}, today = today, appNames = apps,
            )
        }
        rule.onNodeWithText("다른 통장에서").assertExists()
        shot("w3_wallet_detail")
    }

    /** 지갑 사이로 돈이 오가는 모습을 0.064초마다 한 장씩 (이어 붙이면 움직임) */
    @Test
    fun `지갑 움직임 그림`() {
        val moving = listOf(
            entry(25, EntryType.INCOME, 3_300_000, "(주)회사", 1),
            entry(25, EntryType.TRANSFER, 900_000, "이체", 1, to = 2),
            entry(25, EntryType.TRANSFER, 300_000, "이체", 1, to = 4),
            entry(26, EntryType.TRANSFER, 450_000, "카드값", 2, to = 3),
            entry(27, EntryType.SPEND, 18_500, "올리브영", 3),
            entry(27, EntryType.SPEND, 6_500, "스타벅스", 2),
        )
        WalletSeen.set(app, 0)
        rule.mainClock.autoAdvance = false
        show {
            WalletStageCard(
                listOf(AccountBalance(salary, 2_600_000), AccountBalance(living, 531_500), AccountBalance(card, -18_500), AccountBalance(saving, 1_300_000)),
                moving, today, onOpen = {}, modifier = Modifier.padding(16.dp),
            )
        }
        val dir = File(System.getProperty("screenshotDir")!!).apply { mkdirs() }
        repeat(140) { i ->
            rule.mainClock.advanceTimeBy(64)
            val bmp = rule.runOnUiThread {
                val view = rule.activity.window.decorView
                Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888).also { view.draw(Canvas(it)) }
            }
            dir.resolve("wm_%03d.png".format(i)).outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
        }
        rule.onNodeWithText("이번 달 다시 보기").assertExists()
    }

    /** 결제 확인 창: 지갑에서 돈이 빠지고, 통장을 바꾸면 그 지갑에서 다시 */
    @Test
    fun `확인 창 움직임 그림`() {
        val spend = entry(27, EntryType.SPEND, 18_500, "올리브영", 3, category = Category.SHOPPING)
        val balances = listOf(AccountBalance(salary, 2_600_000), AccountBalance(living, 531_500), AccountBalance(card, -42_000), AccountBalance(saving, 1_300_000))
        rule.mainClock.autoAdvance = false
        show {
            Box(Modifier.fillMaxSize().padding(10.dp), contentAlignment = Alignment.BottomCenter) {
                PayConfirmCard(spend, "신한 SOL페이", accounts, listOf(Category.SHOPPING, Category.CAFE), 0, { _, _, _ -> }, {}, {}, balances = balances)
            }
        }
        val dir = File(System.getProperty("screenshotDir")!!).apply { mkdirs() }
        repeat(56) { i ->
            // 중간에 통장 바꾸기
            if (i == 28) rule.onNodeWithText("생활비 통장").performClick()
            rule.mainClock.advanceTimeBy(64)
            val bmp = rule.runOnUiThread {
                val view = rule.activity.window.decorView
                Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888).also { view.draw(Canvas(it)) }
            }
            dir.resolve("pm_%03d.png".format(i)).outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
        }
        rule.onNodeWithText("이대로 저장").assertExists()
    }

    @Test
    fun `통장 알림 등록 칸 그림`() {
        show { AccountEditScreen(existing = living, rules = rules, onSave = { _, _ -> }, onDelete = null, onBack = {}, current = 431_500) }
        rule.onNodeWithText("이 통장으로 오는 알림").performScrollTo().assertExists()
        shot("w4_wallet_alert_source")
    }
}
