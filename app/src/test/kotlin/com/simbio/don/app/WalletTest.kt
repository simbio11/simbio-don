package com.simbio.don.app

import android.app.Application
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.test.core.app.ApplicationProvider
import com.simbio.don.app.data.AccountBalance
import com.simbio.don.app.data.AccountEntity
import com.simbio.don.app.data.AccountType
import com.simbio.don.app.data.DonDatabase
import com.simbio.don.app.data.DonRepository
import com.simbio.don.app.data.EntryEntity
import com.simbio.don.app.data.WalletFlow
import com.simbio.don.app.data.WalletMove
import com.simbio.don.app.data.Wallets
import com.simbio.don.app.ui.AccountDetailScreen
import com.simbio.don.app.ui.AccountEditScreen
import com.simbio.don.app.ui.DonTheme
import com.simbio.don.budget.EntrySource
import com.simbio.don.budget.EntryType
import com.simbio.don.budget.FixedExpense
import com.simbio.don.notify.AppRule
import com.simbio.don.notify.RawNotification
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalDateTime

/**
 * 통장 지갑 (0.57): 통장에 알림(앱·끝 번호·글자)을 등록해 두면 그 알림은 그 통장으로, 통장마다 들어온·쓴·보낸·받은 돈.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "ko-rKR-w400dp-h880dp-xhdpi")
class WalletTest {
    @get:Rule val compose = createComposeRule()

    private val app: Application get() = ApplicationProvider.getApplicationContext()
    private lateinit var repo: DonRepository
    private val today = LocalDate.of(2026, 10, 27)
    private var living = 0L
    private var spare = 0L

    @Before
    fun setUp() = runBlocking {
        DonDatabase.inMemoryForTests = true
        DonRepository.resetForTests()
        repo = DonRepository.get(app)
        repo.completeOnboarding(3_300_000, 25, listOf(FixedExpense("월세", 1_000_000)), 300_000, DayOfWeek.MONDAY, LocalDate.of(2026, 10, 23))
        repo.saveRule(AppRule("bank.app", "신한은행"))
        living = repo.saveAccount(AccountEntity(name = "생활비 통장", type = AccountType.BANK.name, opening = 1_000_000, sortOrder = 0, packageName = "bank.app"))
        spare = repo.saveAccount(AccountEntity(name = "비상금 통장", type = AccountType.BANK.name, opening = 500_000, sortOrder = 1))
    }

    @After
    fun tearDown() = DonRepository.resetForTests()

    private suspend fun account(id: Long) = repo.accountsNow().first { it.id == id }

    private fun entry(type: EntryType, amount: Long, account: Long?, to: Long? = null, owe: Boolean = false) = EntryEntity(
        epochDay = today.toEpochDay(), amount = amount, label = "x", type = type.name, source = EntrySource.MANUAL.name, accountId = account, toAccountId = to, owe = owe,
    )

    @Test
    fun `통장마다 들어온·쓴·보낸·받은 돈과 통장끼리 옮긴 돈`() {
        val l = listOf(
            entry(EntryType.INCOME, 3_000_000, 1),
            entry(EntryType.SPEND, 20_000, 1),
            entry(EntryType.FIXED, 1_000, 1),
            entry(EntryType.REFUND, 5_000, 1),
            entry(EntryType.TRANSFER, 100_000, 1, to = 2),
            entry(EntryType.TRANSFER, 50_000, 1, to = 2),
            entry(EntryType.TRANSFER, 30_000, 2, to = 1),
            entry(EntryType.SPEND, 9_999, 1, owe = true),
        )
        assertEquals(WalletFlow(income = 3_000_000, spent = 16_000, sent = 150_000, received = 30_000), Wallets.flow(l, 1))
        assertEquals(listOf(WalletMove(1, 2, 150_000, 2), WalletMove(2, 1, 30_000, 1)), Wallets.moves(l))
    }

    @Test
    fun `등록한 끝 번호·글자·앱으로 알림이 온 통장을 정한다`() = runBlocking {
        repo.saveAccount(account(spare).copy(tails = "u4321", words = "|비상금"))
        val accounts = repo.accountsNow()
        assertEquals(spare, repo.registeredSource(accounts, "110-***-994321 출금 5,000원", "bank.app")?.id)
        assertEquals(spare, repo.registeredSource(accounts, "비상금 출금 5,000원", "other.app")?.id)
        assertEquals(living, repo.registeredSource(accounts, "출금 5,000원", "bank.app")?.id)
        assertNull(repo.registeredSource(accounts, "출금 5,000원", "other.app"))
    }

    @Test
    fun `끝 번호를 등록한 통장의 알림은 그 통장에 적는다`() = runBlocking {
        repo.saveAccount(account(spare).copy(tails = "u4321"))
        repo.handleNotification(RawNotification("bank.app", "신한은행", "110-***-994321 체크카드 스타벅스 6,500원 승인", LocalDateTime.of(2026, 10, 27, 9, 0)))
        val e = repo.allEntriesNow().single()
        assertEquals(spare, e.accountId)
        assertEquals(false, e.acctGuess)
    }

    @Test
    fun `등록하면 앞서 짐작으로 적은 기록도 그 통장으로`() = runBlocking {
        val dao = DonDatabase.get(app).dao()
        val guessed = dao.insertEntry(entry(EntryType.SPEND, 7_000, living).copy(source = EntrySource.NOTIFICATION.name, packageName = "other.app", rawText = "비상금 7,000원 결제", acctGuess = true))
        val sure = dao.insertEntry(entry(EntryType.SPEND, 8_000, living).copy(source = EntrySource.NOTIFICATION.name, packageName = "other.app", rawText = "비상금 8,000원 결제"))
        repo.saveAccount(account(spare).copy(words = "|비상금"))
        assertEquals(1, repo.applyHints(spare, today = today))
        assertEquals(spare, repo.entryNow(guessed)!!.accountId)
        assertEquals(living, repo.entryNow(sure)!!.accountId)
    }

    @Test
    fun `통장 수정에서 끝 번호와 글자를 등록한다`() {
        val a = runBlocking { account(spare) }
        var saved: AccountEntity? = null
        compose.setContent {
            DonTheme { AccountEditScreen(existing = a, rules = emptyList(), onSave = { x, _ -> saved = x }, onDelete = null, onBack = {}) }
        }
        compose.onNodeWithText("이 통장으로 오는 알림").assertExists()
        compose.onNodeWithText("끝 3~6자리").performScrollTo().performTextInput("4321")
        compose.onNodeWithText("번호 추가").performScrollTo().performClick()
        compose.onNodeWithText("끝 4321  ✕").assertExists()
        compose.onNodeWithText("글자 (두 글자 이상)").performScrollTo().performTextInput("비상금")
        // "글자 추가"를 안 눌러도 저장하면 넣는다
        compose.onNodeWithText("저장").performClick()
        assertEquals("u4321", saved!!.tails)
        assertEquals("|비상금", saved!!.words)
    }

    @Test
    fun `지갑 화면은 이번 달 흐름과 알림 등록 상태를 보인다`() {
        val a = runBlocking { account(living) }
        var spend = false
        compose.setContent {
            DonTheme {
                AccountDetailScreen(
                    balance = AccountBalance(a, 850_000),
                    entries = listOf(entry(EntryType.TRANSFER, 150_000, living, to = spare)),
                    accountNames = mapOf(living to "생활비 통장", spare to "비상금 통장"),
                    onEdit = {}, onTransfer = {}, onOpen = {}, onBack = {},
                    today = today,
                    appNames = mapOf("bank.app" to "신한은행"),
                    onSpend = { spend = true },
                )
            }
        }
        compose.onNodeWithText("알림: 신한은행").assertIsDisplayed()
        compose.onNodeWithText("다른 통장으로").assertExists()
        compose.onNodeWithText("→ 비상금 통장 150,000원").assertExists()
        compose.onNodeWithText("지출 적기").performClick()
        assertEquals(true, spend)
    }
}
