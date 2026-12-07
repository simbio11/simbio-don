package com.simbio.don.app

import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.simbio.don.app.data.AccountEntity
import com.simbio.don.app.data.AccountType
import com.simbio.don.app.data.AccountWords
import com.simbio.don.app.data.DonDatabase
import com.simbio.don.app.data.DonRepository
import com.simbio.don.app.data.EntryEntity
import com.simbio.don.budget.EntryType
import com.simbio.don.budget.FixedExpense
import com.simbio.don.notify.AppRule
import com.simbio.don.notify.RawNotification
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalDateTime

/**
 * 0.43: "어디에서 어디로 옮겼는지 헷갈림(삼성증권 ↔ 하나은행)" · "한 번 고쳐도 다음 알림에 반영이 안 됨"
 */
@RunWith(RobolectricTestRunner::class)
class LearnFixTest {
    private lateinit var db: DonDatabase
    private lateinit var repo: DonRepository
    private val hana = "com.kebhana.hanapush"
    private val toss = "viva.republica.toss"
    private val mpop = "com.samsungpop.android.mpop"
    private val kakao = "com.kakao.bank"
    private var hanaAcc = 0L
    private var tossAcc = 0L
    private fun at(d: Int, h: Int, m: Int = 0) = LocalDateTime.of(2026, 12, d, h, m)

    @Before
    fun setUp() = runTest {
        db = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext(), DonDatabase::class.java).allowMainThreadQueries().build()
        repo = DonRepository(db.dao(), db)
        repo.completeOnboarding(3_000_000, 25, listOf(FixedExpense("월세", 600_000, 1)), 400_000, DayOfWeek.MONDAY, LocalDate.of(2026, 11, 25))
        repo.saveRule(AppRule(hana, "하나원큐"))
        repo.saveRule(AppRule(toss, "토스"))
        repo.saveRule(AppRule(mpop, "삼성증권 mPOP"))
        repo.saveRule(AppRule(kakao, "카카오뱅크"))
        hanaAcc = repo.saveAccount(AccountEntity(name = "하나은행 생활비", type = AccountType.BANK.name, opening = 2_000_000, sortOrder = 0, packageName = hana), today = LocalDate.of(2026, 11, 25))
        tossAcc = repo.saveAccount(AccountEntity(name = "토스뱅크", type = AccountType.BANK.name, opening = 300_000, sortOrder = 1, packageName = toss), today = LocalDate.of(2026, 11, 25))
        repo.saveAccount(AccountEntity(name = "카카오뱅크", type = AccountType.BANK.name, opening = 100_000, sortOrder = 2), today = LocalDate.of(2026, 11, 25))
    }

    @After
    fun tearDown() = db.close()

    private suspend fun entries() = db.dao().allEntriesNow()
    private suspend fun acc(name: String) = db.dao().accountsNow().single { it.name == name }
    private suspend fun edit(e: EntryEntity, f: (EntryEntity) -> EntryEntity) = repo.updateEntry(f(e), e, false)

    @Test
    fun `하나은행 → 삼성증권 → 하나은행 - 지출·수입이 아니라 내 돈끼리 이동, 증권 앱 알림은 기본 통장(하나)으로 안 감`() = runTest {
        repo.handleNotification(RawNotification(hana, "하나은행", "출금 1,000,000원 삼성증권 잔액 1,000,000원", at(1, 10)))
        repo.handleNotification(RawNotification(mpop, "삼성증권", "입금 1,000,000원 하나은행 예수금 1,000,000원", at(1, 10, 1)))
        val sam = acc("삼성증권")
        assertEquals(AccountType.INVEST.name, sam.type)
        val move = entries().single { it.amount == 1_000_000L }
        assertEquals(EntryType.TRANSFER.name, move.type)
        assertEquals(hanaAcc, move.accountId)
        assertEquals(sam.id, move.toAccountId)

        // 주식 사고판 알림은 적지 않는다
        repo.handleNotification(RawNotification(mpop, "삼성증권", "삼성전자 10주 매수체결 단가 70,000원", at(2, 9, 30)))
        repo.handleNotification(RawNotification(mpop, "삼성증권", "[매도체결] 카카오 5주 45,000원", at(2, 14)))
        assertEquals(1, entries().size)

        // 배당금은 삼성증권에 들어온 수입 (하나은행이 아니라)
        repo.handleNotification(RawNotification(mpop, "삼성증권", "배당금 입금 12,000원", at(3, 9)))
        val div = entries().single { it.amount == 12_000L }
        assertEquals(EntryType.INCOME.name, div.type)
        assertEquals(sam.id, div.accountId)

        // 삼성증권 → 하나은행 (증권 앱이 먼저 알려도)
        repo.handleNotification(RawNotification(mpop, "삼성증권", "출금 300,000원 하나은행", at(4, 11)))
        repo.handleNotification(RawNotification(hana, "하나은행", "입금 300,000원 삼성증권 잔액 1,300,000원", at(4, 11, 1)))
        val back = entries().single { it.amount == 300_000L }
        assertEquals(EntryType.TRANSFER.name, back.type)
        assertEquals(sam.id, back.accountId)
        assertEquals(hanaAcc, back.toAccountId)
        assertEquals(3, entries().size)
    }

    @Test
    fun `증권 자산을 이미 만들어 뒀으면 그 자산으로 (이름에 삼성증권), 삼성카드와 헷갈리지 않음`() = runTest {
        val cma = repo.saveAccount(AccountEntity(name = "삼성증권 CMA", type = AccountType.BANK.name, opening = 0, sortOrder = 3), today = LocalDate.of(2026, 11, 25))
        repo.saveAccount(AccountEntity(name = "삼성카드", type = AccountType.CARD.name, opening = 0, sortOrder = 4), today = LocalDate.of(2026, 11, 25))
        repo.handleNotification(RawNotification(hana, "하나은행", "출금 500,000원 삼성증권", at(1, 10)))
        val e = entries().single()
        assertEquals(EntryType.TRANSFER.name, e.type)
        assertEquals(cma, e.toAccountId)
        assertTrue(db.dao().accountsNow().none { it.name == "삼성증권" })
    }

    @Test
    fun `지출로 적힌 걸 이체로 고치면 다음 달 같은 알림은 처음부터 이체`() = runTest {
        repo.handleNotification(RawNotification(hana, "하나은행", "자동이체 출금 300,000원 모임통장", at(1, 9)))
        val first = entries().single()
        assertEquals(EntryType.SPEND.name, first.type)
        edit(first) { it.copy(type = EntryType.TRANSFER.name, toAccountId = tossAcc) }
        assertEquals(1, db.dao().notifRulesNow().size)

        repo.handleNotification(RawNotification(hana, "하나은행", "자동이체 출금 300,000원 모임통장", LocalDateTime.of(2027, 1, 1, 9, 0)))
        val next = entries().single { it.id != first.id }
        assertEquals(EntryType.TRANSFER.name, next.type)
        assertEquals(hanaAcc, next.accountId)
        assertEquals(tossAcc, next.toAccountId)
    }

    @Test
    fun `토스 결제의 통장을 고치면 - 알림에 하나은행이 보이면 그 이름을, 아니면 그 가게를 기억`() = runTest {
        // 하나은행이 보이는 토스 결제 → 하나은행 생활비로 고침 → '하나은행' 글자 규칙
        repo.handleNotification(RawNotification(toss, "결제 완료", "김밥나라 에서 16,000원 결제했어요 · 하나은행 출금", at(1, 12)))
        val a = entries().single()
        assertEquals(tossAcc, a.accountId)
        edit(a) { it.copy(accountId = hanaAcc) }
        assertEquals(listOf(AccountWords.Rule("하나은행", toss)), AccountWords.parse(acc("하나은행 생활비").words))
        repo.handleNotification(RawNotification(toss, "결제 완료", "편의점 에서 3,000원 결제했어요 · 하나은행 출금", at(2, 8)))
        assertEquals(hanaAcc, entries().single { it.amount == 3_000L }.accountId)

        // 금융사 이름이 없으면 그 가게 → 같은 곳 결제는 같은 통장, 다른 곳은 그대로
        repo.handleNotification(RawNotification(toss, "결제 완료", "동네빵집 에서 5,000원 결제했어요", at(3, 8)))
        val bread = entries().single { it.amount == 5_000L }
        edit(bread) { it.copy(accountId = hanaAcc) }
        repo.handleNotification(RawNotification(toss, "결제 완료", "동네빵집 에서 6,500원 결제했어요", at(4, 8)))
        repo.handleNotification(RawNotification(toss, "결제 완료", "꽃가게 에서 7,000원 결제했어요", at(4, 9)))
        assertEquals(hanaAcc, entries().single { it.amount == 6_500L }.accountId)
        assertEquals(tossAcc, entries().single { it.amount == 7_000L }.accountId)
    }

    @Test
    fun `안 이어진 은행 앱 기록의 통장을 고치면 그 앱을 그 통장에 이어 다음부터 그쪽`() = runTest {
        repo.handleNotification(RawNotification(kakao, "카카오뱅크", "체크카드 결제 8,000원 김밥천국", at(1, 12)))
        val e = entries().single()
        val kb = acc("카카오뱅크")
        // 안 이었어도 금융사 이름이 같은 자산이 하나면 처음부터 그쪽
        assertEquals(kb.id, e.accountId)
        repo.handleNotification(RawNotification(kakao, "카카오뱅크", "체크카드 결제 9,000원 분식집", at(1, 13)))
        assertEquals(kb.id, entries().single { it.amount == 9_000L }.accountId)

        // 이름으로 못 찾는 은행 앱(기본 통장 하나은행으로 적힘) → 고쳐 주면 앱을 그 통장에 잇는다
        val kbank = "com.kbankwith.smartbank"
        repo.saveRule(AppRule(kbank, "케이뱅크"))
        val other = repo.saveAccount(AccountEntity(name = "비상금 통장", type = AccountType.BANK.name, opening = 0, sortOrder = 5), today = LocalDate.of(2026, 11, 25))
        repo.handleNotification(RawNotification(kbank, "케이뱅크", "체크카드 결제 9,500원 분식집", at(2, 12)))
        val x = entries().single { it.amount == 9_500L }
        assertEquals(hanaAcc, x.accountId)
        edit(x) { it.copy(accountId = other) }
        assertEquals(kbank, db.dao().accountsNow().single { it.id == other }.packageName)
        repo.handleNotification(RawNotification(kbank, "케이뱅크", "체크카드 결제 4,000원 떡볶이", at(2, 13)))
        assertEquals(other, entries().single { it.amount == 4_000L }.accountId)

        // 같은 은행 이름 자산이 있는데 다른 통장을 고르면 앱 전체는 안 잇고 그 가게만 기억 (같은 은행 통장이 둘일 수 있어서)
        val y = entries().single { it.amount == 9_000L }
        edit(y) { it.copy(accountId = other) }
        assertTrue(db.dao().accountsNow().none { it.packageName == kakao })
        repo.handleNotification(RawNotification(kakao, "카카오뱅크", "체크카드 결제 9,900원 분식집", at(3, 13)))
        repo.handleNotification(RawNotification(kakao, "카카오뱅크", "체크카드 결제 2,000원 문구점", at(3, 14)))
        assertEquals(other, entries().single { it.amount == 9_900L }.accountId)
        assertEquals(kb.id, entries().single { it.amount == 2_000L }.accountId)
    }
}
