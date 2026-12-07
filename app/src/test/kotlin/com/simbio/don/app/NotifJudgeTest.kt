package com.simbio.don.app

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.simbio.don.app.ai.Ai
import com.simbio.don.app.ai.AiBackend
import com.simbio.don.app.ai.AiReply
import com.simbio.don.app.ai.AiRequest
import com.simbio.don.app.ai.NotifJudge
import com.simbio.don.app.data.AccountEntity
import com.simbio.don.app.data.AccountType
import com.simbio.don.app.data.AskGuess
import com.simbio.don.app.data.DonDatabase
import com.simbio.don.app.data.DonRepository
import com.simbio.don.budget.EntryType
import com.simbio.don.budget.FixedExpense
import com.simbio.don.notify.AppRule
import com.simbio.don.notify.RawNotification
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalDateTime

/** 0.43: 애매한 알림은 앱 안 AI가 정하고 기억한다 (켤 때만, 원문·사람 이름은 안 보냄) */
@RunWith(RobolectricTestRunner::class)
class NotifJudgeTest {
    private lateinit var db: DonDatabase
    private lateinit var repo: DonRepository
    private lateinit var ctx: Context
    private val toss = "viva.republica.toss"
    private val other = "com.example.townbank"
    private var tossAcc = 0L
    private var hanaAcc = 0L
    private val sent = mutableListOf<AiRequest>()
    private var answer: (AiRequest) -> AiReply = { AiReply.Failed("없음") }
    private val now = LocalDateTime.of(2026, 12, 7, 15, 0)

    @Before
    fun setUp() = runTest {
        ctx = ApplicationProvider.getApplicationContext()
        db = Room.inMemoryDatabaseBuilder(ctx, DonDatabase::class.java).allowMainThreadQueries().build()
        repo = DonRepository(db.dao(), db)
        repo.completeOnboarding(3_000_000, 25, listOf(FixedExpense("월세", 600_000, 1)), 400_000, DayOfWeek.MONDAY, LocalDate.of(2026, 11, 25))
        repo.saveRule(AppRule(toss, "토스"))
        repo.saveRule(AppRule(other, "우리동네 금고"))
        hanaAcc = repo.saveAccount(AccountEntity(name = "하나은행 생활비", type = AccountType.BANK.name, opening = 1_000_000, sortOrder = 0), today = LocalDate.of(2026, 11, 25))
        tossAcc = repo.saveAccount(AccountEntity(name = "토스뱅크", type = AccountType.BANK.name, opening = 100_000, sortOrder = 1, packageName = toss), today = LocalDate.of(2026, 11, 25))
        repo.saveOwnerName("심비오")
        repo.setAskFirst(true)
        Ai.backendForTests = AiBackend { _, req -> sent += req; answer(req) }
        NotifJudge.setOn(ctx, true)
    }

    @After
    fun tearDown() {
        Ai.backendForTests = null
        db.close()
    }

    private fun ok(json: String): (AiRequest) -> AiReply = { AiReply.Ok(json) }

    @Test
    fun `확실하면 적고 기억 - 같은 모양 알림은 다음부터 AI 없이, 사람 이름·원문은 안 보냄`() = runTest {
        repo.handleNotification(RawNotification(toss, "입금", "입금 100,000원 홍길동", LocalDateTime.of(2026, 12, 7, 14, 0)))
        assertEquals(1, repo.askItemsNow().size)
        answer = ok("""{"kind":"INCOME","from_account":"","to_account":"토스뱅크","category":"OTHER_INCOME","sure":true,"why":"다른 사람이 보낸 돈"}""")
        assertEquals(1, NotifJudge.run(ctx, repo, now))

        val req = sent.single().user
        assertFalse(req, req.contains("홍길동"))
        assertFalse(req, req.contains("입금 100,000원"))
        assertTrue(req, req.contains("사람: 다른 사람"))
        assertTrue(req, req.contains("토스뱅크"))

        val e = db.dao().allEntriesNow().single()
        assertEquals(EntryType.INCOME.name, e.type)
        assertEquals(tossAcc, e.accountId)
        assertTrue(repo.askItemsNow().isEmpty())
        assertEquals(1, db.dao().notifRulesNow().size)
        assertTrue(NotifJudge.log(ctx).single().contains("수입"))

        // 같은 모양 알림 — 기억한 대로 바로 적고 AI는 안 부름
        repo.handleNotification(RawNotification(toss, "입금", "입금 30,000원 홍길동", LocalDateTime.of(2026, 12, 7, 18, 0)))
        assertEquals(EntryType.INCOME.name, db.dao().allEntriesNow().single { it.amount == 30_000L }.type)
        assertEquals(0, NotifJudge.run(ctx, repo, now))
        assertEquals(1, sent.size)
    }

    @Test
    fun `내 이름은 '나'로만, 헷갈린다고 하면 짐작만 바꾸고 물어봄`() = runTest {
        repo.handleNotification(RawNotification(other, "우리동네 금고", "출금 200,000원 심비오", LocalDateTime.of(2026, 12, 7, 14, 0)))
        // 내 이름이 보여도 받는 통장을 모르면 묻는다
        repo.askItemsNow().single()
        answer = ok("""{"kind":"TRANSFER","from_account":"","to_account":"","category":"","sure":false,"why":"받는 통장을 모르겠어요"}""")
        assertEquals(0, NotifJudge.run(ctx, repo, now))
        assertFalse(sent.single().user.contains("심비오"))
        assertTrue(sent.single().user, sent.single().user.contains("사람: 나(예금주)"))
        val g = AskGuess.decode(repo.askItemsNow().single().guess)!!
        assertTrue(g.why, g.why.startsWith("AI 짐작"))
        assertTrue(db.dao().allEntriesNow().isEmpty())
    }

    @Test
    fun `통장을 짐작해 적은 기록은 AI가 골라 정하고 앱을 그 통장에 이어 다음부터 그쪽`() = runTest {
        repo.setAskFirst(false)
        repo.handleNotification(RawNotification(other, "우리동네 금고", "체크카드 결제 8,000원 김밥천국", LocalDateTime.of(2026, 12, 7, 12, 0)))
        val e = db.dao().allEntriesNow().single()
        assertTrue(e.acctGuess)
        val mine = repo.saveAccount(AccountEntity(name = "동네금고 통장", type = AccountType.BANK.name, opening = 0, sortOrder = 2), today = LocalDate.of(2026, 11, 25))
        answer = ok("""{"account":"동네금고 통장","sure":true,"why":"알림 앱이 동네 금고예요"}""")
        assertEquals(1, NotifJudge.run(ctx, repo, now))
        val fixed = db.dao().entryNow(e.id)!!
        assertEquals(mine, fixed.accountId)
        assertFalse(fixed.acctGuess)
        assertEquals(other, db.dao().accountsNow().single { it.id == mine }.packageName)
        repo.handleNotification(RawNotification(other, "우리동네 금고", "체크카드 결제 3,000원 문구점", LocalDateTime.of(2026, 12, 7, 13, 0)))
        assertEquals(mine, db.dao().allEntriesNow().single { it.amount == 3_000L }.accountId)
    }

    @Test
    fun `꺼져 있거나 AI에 닿지 않으면 아무것도 안 바꾸고, 닿지 않은 건 다음에 다시`() = runTest {
        repo.handleNotification(RawNotification(toss, "입금", "입금 100,000원 홍길동", LocalDateTime.of(2026, 12, 7, 14, 0)))
        NotifJudge.setOn(ctx, false)
        assertEquals(0, NotifJudge.run(ctx, repo, now))
        assertTrue(sent.isEmpty())
        NotifJudge.setOn(ctx, true)
        answer = { AiReply.Failed("인터넷 연결을 확인해 주세요") }
        assertEquals(0, NotifJudge.run(ctx, repo, now))
        assertEquals(1, repo.askItemsNow().size)
        answer = ok("""{"kind":"INCOME","from_account":"","to_account":"토스뱅크","category":"OTHER_INCOME","sure":true,"why":"남이 보낸 돈"}""")
        assertEquals(1, NotifJudge.run(ctx, repo, now))
        assertEquals(2, sent.size)
    }
}
