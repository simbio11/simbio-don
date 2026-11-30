package com.simbio.don.app

import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.simbio.don.app.data.AccountBalances
import com.simbio.don.app.data.AccountEntity
import com.simbio.don.app.data.AccountType
import com.simbio.don.app.data.DonDatabase
import com.simbio.don.app.data.DonRepository
import com.simbio.don.budget.Category
import com.simbio.don.budget.EntryType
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
 * 0.41: 하나은행 ↔ 토스뱅크 내 통장끼리 (사용자가 보내 준 실제 알림, 예금주 이름 "심비오").
 * 하나은행 "출금 10,000원 토뱅 심비오" = 토스뱅크의 나에게, 토스 "심비오 → 내 토스뱅크 통장" = 내 토스 통장으로 들어옴.
 * 내 이름을 몰라도 같은 이름이 양쪽 알림에 보이면 배우고, 그 전에 적힌 것도 이체로 고친다. 묻기 켬·끔 모두 같아야 한다.
 */
@RunWith(RobolectricTestRunner::class)
class HanaTossSelfTest {
    private val bank = "com.kebhana.hanapush"
    private val toss = "viva.republica.toss"
    private val title = "맞춤 앱 알림"
    private var db: DonDatabase? = null
    private var hana = 0L
    private var tossAcc = 0L

    @After
    fun tearDown() { db?.close() }

    private suspend fun setUp(ask: Boolean, owner: String?): DonRepository {
        db?.close()
        val d = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext(), DonDatabase::class.java).allowMainThreadQueries().build()
        db = d
        val repo = DonRepository(d.dao(), d)
        repo.completeOnboarding(3_000_000, 25, emptyList(), 0, DayOfWeek.MONDAY, LocalDate.of(2026, 11, 25), ownerName = owner, askFirst = ask)
        repo.saveRule(AppRule(bank, "하나원큐"))
        repo.saveRule(AppRule(toss, "토스"))
        hana = repo.saveAccount(AccountEntity(name = "하나 통장", type = AccountType.BANK.name, opening = 764_002, sortOrder = 0, packageName = bank), today = LocalDate.of(2026, 11, 25))
        tossAcc = repo.saveAccount(AccountEntity(name = "토스뱅크 통장", type = AccountType.BANK.name, opening = 100_000, sortOrder = 1, packageName = toss), today = LocalDate.of(2026, 11, 25))
        return repo
    }

    private suspend fun DonRepository.n(p: String, t: String, x: String, h: Int, m: Int, s: Int = 0) =
        handleNotification(RawNotification(p, t, x, LocalDateTime.of(2026, 11, 30, h, m, s)))

    private suspend fun DonRepository.day() {
        n(bank, title, "입금 136원 하나체크환급  잔액 764,138원\n11/30 08:29 240-******-88507", 8, 29)
        n(bank, title, "출금 1,000원 토뱅   심비오     잔액 763,138원\n11/30 12:39 240-******-88507", 12, 39, 5)
        n(bank, title, "입금 1,000원 심비오        잔액 764,138원\n11/30 12:39 240-******-88507", 12, 39, 30)
        n(bank, title, "출금 10,000원 토뱅    심비오     잔액 754,138원\n11/30 12:39 240-******-88507", 12, 39, 50)
        n(bank, title, "출금 500원 심비오  잔액 753,638원\n11/30 12:40 240-******-88507", 12, 40, 10)
        n(toss, "500원 입금", "심비오 → 내 토스뱅크 통장", 12, 40, 15)
        n(bank, title, "입금 10,500원 심비오        잔액 764,138원\n11/30 12:58 240-******-88507", 12, 59, 0)
    }

    @Test
    fun `내 이름을 알든 모르든, 묻기 켜든 끄든 — 다섯 건 모두 내 통장끼리 이체, 캐시백은 수입, 하나 잔액이 알림과 같다`() = runTest {
        for (ask in listOf(false, true)) for (owner in listOf(null, "심비오")) {
            val repo = setUp(ask, owner)
            repo.day()
            val tag = "ask=$ask owner=$owner"
            val es = db!!.dao().allEntriesNow()
            assertTrue("$tag 물을 것 없음 " + db!!.dao().reviewItemsNow().map { "${it.amount}:${it.label}:${it.guess}:${it.rawText.replace('\n', ' ')}" } + es.map { "${it.type}:${it.amount}:${it.accountId}->${it.toAccountId}/${it.moveState}" }, db!!.dao().reviewItemsNow().isEmpty())
            assertEquals(tag, "심비오", db!!.dao().settingsNow()?.ownerName)
            val cash = es.single { it.amount == 136L }
            assertEquals(tag, EntryType.INCOME.name, cash.type)
            assertEquals(tag, Category.INTEREST.name, cash.category)
            val moves = es.filter { it.amount != 136L }
            assertEquals(tag + moves.map { "${it.type}:${it.amount}" }, 5, moves.size)
            assertTrue(tag, moves.all { it.type == EntryType.TRANSFER.name })
            // 하나에서 나간 것은 토스뱅크 통장으로 (받는 은행 "토뱅", 토스 알림)
            moves.filter { it.accountId == hana }.forEach { assertEquals("$tag ${it.amount} " + moves.joinToString { m -> "${m.amount}:${m.accountId}->${m.toAccountId}/${m.moveState}" }, tossAcc, it.toAccountId) }
            assertEquals(tag, listOf(500L, 1_000L, 10_000L), moves.filter { it.accountId == hana }.map { it.amount }.sorted())
            // 하나로 들어온 것은 하나 통장으로 (보낸 통장은 토스 쪽 알림이 오면 채운다)
            assertEquals(tag, listOf(1_000L, 10_500L), moves.filter { it.toAccountId == hana }.map { it.amount }.sorted())
            val b = AccountBalances.compute(db!!.dao().accountsNow(), es, db!!.dao().assetChecksNow(), LocalDate.of(2026, 11, 30))
            assertEquals(tag, 764_138L, b.single { it.account.id == hana }.balance)
            assertTrue(tag, db!!.dao().balanceGaps().first().isEmpty())
        }
    }

    @Test
    fun `다른 사람이면 이름이 다르다 — 이체로 보지 않고, 내 이름으로 배우지도 않는다`() = runTest {
        val repo = setUp(ask = false, owner = "심비오")
        repo.n(bank, title, "입금 30,000원 김철수        잔액 794,002원\n11/30 13:00 240-******-88507", 13, 0)
        repo.n(toss, "20,000원 입금", "이영희 → 내 토스뱅크 통장", 13, 5)
        repo.n(bank, title, "출금 10,000원 토뱅    김철수     잔액 784,002원\n11/30 13:10 240-******-88507", 13, 10)
        val es = db!!.dao().allEntriesNow()
        assertEquals(EntryType.INCOME.name, es.single { it.amount == 30_000L }.type)
        assertEquals(EntryType.INCOME.name, es.single { it.amount == 20_000L }.type)
        assertEquals(EntryType.SPEND.name, es.single { it.amount == 10_000L }.type)
        assertEquals("심비오", db!!.dao().settingsNow()?.ownerName)
    }

    @Test
    fun `내 이름을 모를 때 토스 화살표만으로는 배우지 않는다 (남이 보낸 돈일 수 있다)`() = runTest {
        val repo = setUp(ask = true, owner = null)
        repo.n(toss, "20,000원 입금", "이영희 → 내 토스뱅크 통장", 13, 5)
        assertEquals(null, db!!.dao().settingsNow()?.ownerName)
        assertEquals(1, db!!.dao().reviewItemsNow().size)
    }
}
