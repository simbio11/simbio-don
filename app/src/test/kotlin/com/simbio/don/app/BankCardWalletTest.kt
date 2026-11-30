package com.simbio.don.app

import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.simbio.don.app.data.AccountEntity
import com.simbio.don.app.data.AccountType
import com.simbio.don.app.data.DonDatabase
import com.simbio.don.app.data.DonRepository
import com.simbio.don.app.data.EntryEntity
import com.simbio.don.budget.Category
import com.simbio.don.budget.EntryType
import com.simbio.don.notify.AccountHints
import com.simbio.don.notify.AppRule
import com.simbio.don.notify.RawNotification
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalDateTime

/**
 * 0.40: 한 결제를 카드 앱(하나Pay)·은행 앱(하나원큐)·삼성 월렛이 따로 알릴 때 (사용자가 보내 준 실제 알림).
 * 어떤 순서로 와도 한 건, 가게는 가장 정확한 이름으로, 통장은 은행 알림의 계좌로, 잔액은 은행 알림과 맞게.
 * "물어보고 적기"를 켜도 꺼도 똑같아야 한다 (가게에 낸 출금을 송금으로 묻지 않는다).
 */
@RunWith(RobolectricTestRunner::class)
class BankCardWalletTest {
    private val card = "com.hanaskcard.paycla"
    private val bank = "com.kebhana.hanapush"
    private val wallet = "com.samsung.android.spay"
    private var db: DonDatabase? = null

    @After
    fun tearDown() { db?.close() }

    private suspend fun setUp(ask: Boolean, opening: Long = 903_798): DonRepository {
        db?.close()
        val d = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext(), DonDatabase::class.java).allowMainThreadQueries().build()
        db = d
        val repo = DonRepository(d.dao(), d)
        repo.completeOnboarding(3_000_000, 25, emptyList(), 0, DayOfWeek.MONDAY, LocalDate.of(2026, 11, 25), askFirst = ask)
        repo.saveRule(AppRule(card, "하나Pay"))
        repo.saveRule(AppRule(bank, "하나원큐"))
        repo.saveRule(AppRule(wallet, "삼성페이(삼성 월렛)"))
        repo.saveAccount(AccountEntity(name = "하나 통장", type = AccountType.BANK.name, opening = opening, sortOrder = 0, packageName = bank), today = LocalDate.of(2026, 11, 25))
        return repo
    }

    private fun at(d: Int, h: Int, m: Int, s: Int = 0) = LocalDateTime.of(2026, 11, d, h, m, s)
    private suspend fun DonRepository.n(p: String, t: String, x: String, time: LocalDateTime) = handleNotification(RawNotification(p, t, x, time))
    private suspend fun entries(): List<EntryEntity> = db!!.dao().allEntriesNow()
    private suspend fun reviews() = db!!.dao().reviewItemsNow()

    private val korailCard = Triple(card, "(결제) 1,800원", "코레일유통주식회사 / 체크(일시불,1*2*) / 11.30 05:35")
    private val korailBank = Triple(bank, "", "출금 1,800원 코레일유통주식 잔액 764,002원\n11/30 05:35 240-******-88507")
    private val korailWallet = Triple(wallet, "₩1,800 결제 완료", "코레일유통주식회사")

    @Test
    fun `보내 준 알림 그대로 — 묻기 켜도 꺼도 세 결제, 이름·분류·통장·잔액이 맞다`() = runTest {
        for (ask in listOf(false, true)) {
            val repo = setUp(ask)
            repo.n(bank, "", "출금 36,696원 토스페이  잔액 867,102원\n11/28 11:48 240-******-88507", at(28, 11, 48, 10))
            repo.n(wallet, "36,696원 결제 완료", "하나은행 · 주식회사 우아한형제들\n보너스 포인트 적립 가능", at(28, 11, 48, 20))
            repo.n(bank, "", "출금 101,300원 VAN출금  잔액 765,802원\n11/29 14:06 240-******-88507", at(29, 14, 6, 5))
            repo.n(card, "(광고)[하나카드](1800-1111)", "자동차보험 만기일이 다가왔어요!\n최대 5만3천 하나머니 혜택 받고 가입할 수 있어요\n(수신거부:설정→알림설정)", at(29, 18, 0))
            for ((p, t, x) in listOf(korailCard, korailBank, korailWallet)) repo.n(p, t, x, at(30, 5, 35, 2))

            val es = entries().sortedBy { it.epochDay }
            assertEquals("ask=$ask " + es.joinToString { "${it.label}:${it.amount}" }, listOf(36_696L, 101_300L, 1_800L), es.map { it.amount })
            assertTrue("ask=$ask 물을 것 없음: ${reviews().map { it.label }}", reviews().isEmpty())
            val (baemin, van, korail) = es
            assertEquals("배달의민족", baemin.label)
            assertEquals(Category.DELIVERY.name, baemin.category)
            assertEquals("체크카드 결제", van.label)
            assertTrue(van.nameUnknown) // 가게를 모르니 "어디서 썼어요?"로 물어본다
            assertEquals("코레일유통", korail.label)
            val account = db!!.dao().accountsNow().single()
            assertTrue(es.all { it.accountId == account.id && it.type == EntryType.SPEND.name })
            // 체크카드 끝자리를 그 통장 것으로 배운다
            assertTrue(account.tails, "c1*2*" in AccountHints.parse(account.tails))
            assertTrue(account.tails, "a88507" in AccountHints.parse(account.tails))
            // 은행 알림의 잔액과 앱 잔액이 같다 (차이 알림 없음)
            assertTrue(db!!.dao().balanceGaps().first().isEmpty())
        }
    }

    @Test
    fun `세 알림이 어떤 순서로 와도 한 건, 이름은 카드·월렛 쪽`() = runTest {
        val orders = listOf(
            listOf(korailBank, korailCard, korailWallet),
            listOf(korailWallet, korailBank, korailCard),
            listOf(korailWallet, korailCard, korailBank),
            listOf(korailBank, korailWallet),
        )
        for (order in orders) {
            setUp(ask = true).let { repo -> order.forEachIndexed { i, (p, t, x) -> repo.n(p, t, x, at(30, 5, 35, i * 20)) } }
            val e = entries().single()
            assertEquals(order.joinToString { it.first }, "코레일유통", e.label)
            assertEquals(db!!.dao().accountsNow().single().id, e.accountId)
        }
    }

    @Test
    fun `같은 가게에서 같은 금액을 두 번 사면 두 건 (같은 앱 알림은 합치지 않는다)`() = runTest {
        val repo = setUp(ask = true, opening = 765_802)
        repo.n(korailCard.first, korailCard.second, korailCard.third, at(30, 5, 35, 1))
        repo.n(korailBank.first, korailBank.second, korailBank.third, at(30, 5, 35, 3))
        repo.n(card, "(결제) 1,800원", "코레일유통주식회사 / 체크(일시불,1*2*) / 11.30 05:36", at(30, 5, 36, 1))
        repo.n(bank, "", "출금 1,800원 코레일유통주식 잔액 762,202원\n11/30 05:36 240-******-88507", at(30, 5, 36, 4))
        assertEquals(listOf(1_800L, 1_800L), entries().map { it.amount })
        assertTrue(db!!.dao().balanceGaps().first().isEmpty())
    }

    @Test
    fun `배운 뒤에는 카드 알림만 와도 그 통장으로`() = runTest {
        val repo = setUp(ask = true)
        repo.n(korailCard.first, korailCard.second, korailCard.third, at(30, 5, 35, 1))
        repo.n(korailBank.first, korailBank.second, korailBank.third, at(30, 5, 35, 3))
        repo.n(card, "(결제) 4,500원", "스타벅스 / 체크(일시불,1*2*) / 11.30 09:10", at(30, 9, 10))
        val sb = entries().single { it.amount == 4_500L }
        assertEquals("스타벅스", sb.label)
        assertEquals(db!!.dao().accountsNow().single().id, sb.accountId)
        assertTrue(!sb.acctGuess)
    }

    @Test
    fun `취소는 카드 앱 취소와 은행 입금을 한 건의 환불로`() = runTest {
        val repo = setUp(ask = false, opening = 765_802)
        repo.n(korailCard.first, korailCard.second, korailCard.third, at(30, 5, 35, 1))
        repo.n(korailBank.first, korailBank.second, korailBank.third, at(30, 5, 35, 3))
        repo.n(bank, "", "입금 1,800원 코레일유통주식 잔액 765,802원\n11/30 07:10 240-******-88507", at(30, 7, 10, 1))
        repo.n(card, "(취소) 1,800원", "코레일유통주식회사 / 체크(일시불,1*2*) / 11.30 07:10", at(30, 7, 10, 3))
        val es = entries()
        assertEquals(es.joinToString { "${it.type}:${it.label}" }, 2, es.size)
        assertEquals(EntryType.REFUND.name, es.single { it.type != EntryType.SPEND.name }.type)
        assertTrue(db!!.dao().balanceGaps().first().isEmpty())
    }

    @Test
    fun `사람에게 보낸 출금은 송금으로 물어본다 (가게 출금은 안 묻고)`() = runTest {
        val repo = setUp(ask = true)
        repo.n(bank, "", "출금 50,000원 김철수 잔액 853,798원\n11/30 09:00 240-******-88507", at(30, 9, 0))
        assertEquals(1, reviews().size)
        assertTrue(entries().isEmpty())
    }
}
