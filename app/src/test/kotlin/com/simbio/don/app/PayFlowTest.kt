package com.simbio.don.app

import androidx.activity.ComponentActivity
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.simbio.don.app.data.AccountBalance
import com.simbio.don.app.data.AccountEntity
import com.simbio.don.app.data.AccountType
import com.simbio.don.app.data.EntryEntity
import com.simbio.don.app.data.WalletStage
import com.simbio.don.app.ui.DonTheme
import com.simbio.don.app.ui.PayConfirmCard
import com.simbio.don.app.ui.kit.Motion
import com.simbio.don.budget.Category
import com.simbio.don.budget.EntrySource
import com.simbio.don.budget.EntryType
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.LocalDate

/** 확인 창의 지갑 (0.59): 방금 돈이 어느 지갑에서 빠져 잔액이 어떻게 바뀌는지 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "ko-rKR-w400dp-h880dp-xhdpi")
class PayFlowTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    private val bank = AccountEntity(id = 1, name = "생활비 통장", type = AccountType.BANK.name, opening = 0, sortOrder = 0)
    private val shinhan = AccountEntity(id = 2, name = "신한카드", type = AccountType.CARD.name, opening = 0, sortOrder = 1)
    private val hyundai = AccountEntity(id = 3, name = "현대카드", type = AccountType.CARD.name, opening = 0, sortOrder = 2)
    private val accounts = listOf(bank, shinhan, hyundai)

    /** 방금 신한카드로 6,000원 쓴 것까지 든 잔액 */
    private val balances = listOf(AccountBalance(bank, 500_000), AccountBalance(shinhan, -24_500), AccountBalance(hyundai, -10_000))
    private val spend = EntryEntity(
        id = 7, epochDay = LocalDate.now().toEpochDay(), amount = 6_000, label = "블루보틀", type = EntryType.SPEND.name,
        source = EntrySource.NOTIFICATION.name, category = Category.CAFE.name, accountId = 2,
    )

    @Before
    fun setUp() {
        Motion.reduced = false
    }

    @After
    fun tearDown() {
        Motion.reduced = false
    }

    private fun show(entry: EntryEntity = spend, hide: Boolean = false) = compose.setContent {
        DonTheme {
            PayConfirmCard(entry, "신한카드", accounts, emptyList(), 0, { _, _, _ -> }, {}, {}, balances = balances, hideBalance = hide)
        }
    }

    private fun wallet(text: String) = compose.onNodeWithContentDescription("지갑 $text")

    @Test
    fun `돈이 빠지기 전 잔액에서 시작해 빠진 뒤 잔액으로, 통장을 바꾸면 그 지갑에서`() {
        compose.mainClock.autoAdvance = false
        show()
        compose.mainClock.advanceTimeByFrame()
        wallet("신한카드 갚을 돈 18,500원").assertExists()
        compose.mainClock.advanceTimeBy(3_000)
        wallet("신한카드 갚을 돈 24,500원").assertExists()
        compose.onNodeWithText("현대카드").performClick()
        compose.mainClock.advanceTimeByFrame()
        compose.mainClock.advanceTimeByFrame()
        wallet("현대카드 갚을 돈 10,000원").assertExists()
        compose.mainClock.advanceTimeBy(3_000)
        wallet("현대카드 갚을 돈 16,000원").assertExists()
        wallet("신한카드 갚을 돈 24,500원").assertDoesNotExist()
    }

    @Test
    fun `앱 잠금을 켰으면 잔액은 안 보인다`() {
        Motion.reduced = true
        show(hide = true)
        wallet("신한카드").assertExists()
        compose.onNode(hasContentDescription("갚을 돈", substring = true)).assertDoesNotExist()
        compose.onNodeWithText("24,500", substring = true).assertDoesNotExist()
    }

    @Test
    fun `어디서 나갔는지 모르면 빈 지갑 자리를 보인다`() {
        Motion.reduced = true
        show(spend.copy(accountId = null))
        wallet("골라 주세요").assertExists()
    }

    @Test
    fun `바꾸기 전과 뒤의 잔액 계산`() {
        fun of(b: AccountBalance, chosen: EntryEntity, counted: Boolean = true) = WalletStage.beforeAfter(b, spend, chosen, counted)
        // 적힌 그대로
        assertEquals(-18_500L to -24_500L, of(balances[1], spend))
        // 다른 카드로 바꾸면 그 카드가 늘고, 원래 카드는 안 빠진 모습
        assertEquals(-10_000L to -16_000L, of(balances[2], spend.copy(accountId = 3)))
        assertEquals(-18_500L to -18_500L, of(balances[1], spend.copy(accountId = 3)))
        // 시험 창의 예시는 잔액에 안 들어 있다
        assertEquals(-24_500L to -30_500L, of(balances[1], spend, counted = false))
        // 자산 점검 날까지의 기록은 점검 금액에 이미 들어 있다
        val checked = balances[1].copy(checkedAt = LocalDate.now())
        assertEquals(-24_500L to -24_500L, of(checked, spend))
    }
}
