package com.simbio.don.app

import android.app.Application
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ApplicationProvider
import com.simbio.don.app.data.AccountBalance
import com.simbio.don.app.data.AccountEntity
import com.simbio.don.app.data.AccountType
import com.simbio.don.app.data.EntryEntity
import com.simbio.don.app.data.WalletStage
import com.simbio.don.app.ui.DonTheme
import com.simbio.don.app.ui.WalletSeen
import com.simbio.don.app.ui.WalletStageCard
import com.simbio.don.app.ui.kit.Motion
import com.simbio.don.budget.EntrySource
import com.simbio.don.budget.EntryType
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.LocalDate

/** 지갑 무대 (0.58): 움직임 계산과 화면 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "ko-rKR-w400dp-h880dp-xhdpi")
class WalletStageTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    private val app get() = ApplicationProvider.getApplicationContext<Application>()
    private val today = LocalDate.of(2026, 10, 27)

    private val salary = AccountEntity(id = 1, name = "월급 통장", type = AccountType.BANK.name, opening = 0, sortOrder = 0)
    private val living = AccountEntity(id = 2, name = "생활비 통장", type = AccountType.BANK.name, opening = 0, sortOrder = 1)
    private val balances = listOf(AccountBalance(salary, 2_100_000), AccountBalance(living, 431_500))
    private val ids = setOf(1L, 2L)

    private fun entry(id: Long, type: EntryType, amount: Long, account: Long?, to: Long? = null, day: LocalDate = today, owe: Boolean = false) =
        EntryEntity(
            id = id, epochDay = day.toEpochDay(), amount = amount, label = "기록$id", type = type.name,
            source = EntrySource.NOTIFICATION.name, accountId = account, toAccountId = to, owe = owe,
        )

    private val moveMoney = entry(1, EntryType.TRANSFER, 100_000, 1, to = 2)
    private val coffee = entry(2, EntryType.SPEND, 6_500, 2)

    @Before
    fun setUp() {
        Motion.reduced = false
        app.getSharedPreferences("wallet_stage", 0).edit().clear().commit()
    }

    @After
    fun tearDown() {
        Motion.reduced = false
    }

    @Test
    fun `기록을 지갑에서 지갑으로, 바깥으로 움직임으로 읽는다`() {
        fun ends(e: EntryEntity) = WalletStage.move(e, ids)?.let { it.from to it.to }
        assertEquals(null to 1L, ends(entry(1, EntryType.INCOME, 1_000, 1)))
        assertEquals(2L to null, ends(entry(1, EntryType.SPEND, 1_000, 2)))
        assertEquals(1L to 2L, ends(moveMoney))
        // 지갑에 없는 곳으로 보낸 돈은 바깥으로
        assertEquals(2L to null, ends(entry(1, EntryType.TRANSFER, 1_000, 2, to = 99)))
        assertNull(ends(entry(1, EntryType.SPEND, 1_000, null)))
        assertNull(ends(entry(1, EntryType.SPEND, 1_000, 99)))
        assertNull(ends(entry(1, EntryType.SPEND, 1_000, 2, owe = true)))
        assertNull(ends(entry(1, EntryType.TRANSFER, 1_000, 2, to = 2)))
    }

    @Test
    fun `도중의 잔액은 아직 안 떠난 돈과 안 닿은 돈을 뺀 것`() {
        val now = mapOf(1L to 2_100_000L, 2L to 431_500L)
        val list = WalletStage.moves(listOf(coffee, moveMoney), ids, today)
        assertEquals(listOf(1L, 2L), list.map { it.id })
        fun at(departed: Int, arrived: Int) = WalletStage.during(now, list, departed, arrived, emptyMap())
        assertEquals(mapOf(1L to 2_200_000L, 2L to 338_000L), at(0, 0))
        assertEquals(mapOf(1L to 2_100_000L, 2L to 338_000L), at(1, 0))
        assertEquals(mapOf(1L to 2_100_000L, 2L to 438_000L), at(1, 1))
        assertEquals(now, at(2, 2))
        assertEquals(2_200_000L, WalletStage.peak(now, list, emptyMap()))
        // 자산 점검 날까지의 기록은 점검 금액에 이미 들어 있다
        assertEquals(now, WalletStage.during(now, list, 0, 0, mapOf(1L to today.toEpochDay(), 2L to today.toEpochDay())))
    }

    @Test
    fun `처음엔 최근 다섯, 그다음엔 본 뒤에 생긴 것만`() {
        val list = WalletStage.moves((1L..7L).map { entry(it, EntryType.SPEND, 1_000, 2) }, ids, today)
        assertEquals(listOf(3L, 4L, 5L, 6L, 7L), WalletStage.fresh(list, null, today).map { it.id })
        assertEquals(listOf(7L), WalletStage.fresh(list, 6, today).map { it.id })
        val old = WalletStage.moves(listOf(entry(8, EntryType.SPEND, 1_000, 2, day = today.minusDays(10))), ids, today)
        assertEquals(emptyList<Long>(), WalletStage.fresh(old, 6, today).map { it.id })
    }

    private fun show(onOpen: (AccountEntity) -> Unit = {}) = compose.setContent {
        DonTheme { WalletStageCard(balances, listOf(moveMoney, coffee), today, onOpen = onOpen) }
    }

    private fun wallet(text: String) = compose.onNodeWithContentDescription("지갑 $text")

    @Test
    fun `새 기록은 움직이기 전 잔액에서 시작해 지금 잔액으로 끝나고, 본 것은 적어 둔다`() {
        WalletSeen.set(app, 0)
        compose.mainClock.autoAdvance = false
        show()
        compose.mainClock.advanceTimeByFrame()
        wallet("생활비 통장 338,000원").assertExists()
        compose.onNodeWithText("건너뛰기").assertExists()
        compose.mainClock.advanceTimeBy(10_000)
        wallet("생활비 통장 431,500원").assertExists()
        wallet("월급 통장 2,100,000원").assertExists()
        compose.onNodeWithText("이번 달 다시 보기").assertExists()
        assertEquals(2L, WalletSeen.get(app))
    }

    @Test
    fun `건너뛰면 바로 지금 잔액`() {
        WalletSeen.set(app, 0)
        compose.mainClock.autoAdvance = false
        show()
        compose.mainClock.advanceTimeByFrame()
        compose.onNodeWithText("건너뛰기").performClick()
        compose.mainClock.advanceTimeByFrame()
        wallet("생활비 통장 431,500원").assertExists()
        compose.onNodeWithText("이번 달 다시 보기").assertExists()
    }

    @Test
    fun `폰 애니메이션이 꺼져 있으면 움직임 없이 지금 잔액, 지갑을 누르면 그 통장`() {
        Motion.reduced = true
        var opened: AccountEntity? = null
        show { opened = it }
        compose.onNodeWithText("건너뛰기").assertDoesNotExist()
        compose.onNodeWithText("이번 달 다시 보기").assertDoesNotExist()
        compose.onNodeWithText("폰 애니메이션이 꺼져", substring = true).assertExists()
        wallet("생활비 통장 431,500원").performClick()
        assertEquals(2L, opened?.id)
    }
}
