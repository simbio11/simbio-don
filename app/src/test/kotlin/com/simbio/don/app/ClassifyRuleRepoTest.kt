package com.simbio.don.app

import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.simbio.don.app.ai.AgentChat
import com.simbio.don.app.ai.ToolCall
import com.simbio.don.app.data.AccountEntity
import com.simbio.don.app.data.AccountType
import com.simbio.don.app.data.DonDatabase
import com.simbio.don.app.data.DonRepository
import com.simbio.don.app.data.LedgerHarness
import com.simbio.don.budget.Category
import com.simbio.don.budget.EntryType
import com.simbio.don.notify.AppRule
import com.simbio.don.notify.ClassifyAction
import com.simbio.don.notify.ClassifyRule
import com.simbio.don.notify.MoneyFlow
import com.simbio.don.notify.RawNotification
import kotlinx.coroutines.test.runTest
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalDateTime

/**
 * 0.46: 내 분류 규칙 — "이 글자가 보이면 무시", "편의점이면 생활비 지출"처럼 정해 두면 묻지 않고 그대로 적는다.
 * 알림은 사용자가 보내 준 하나은행·하나카드·삼성 월렛·토스 실제 알림. AI 도구로 규칙을 만들고 고치고 지우는 것까지.
 */
@RunWith(RobolectricTestRunner::class)
class ClassifyRuleRepoTest {
    private val card = "com.hanaskcard.paycla"
    private val bank = "com.kebhana.hanapush"
    private val wallet = "com.samsung.android.spay"
    private val toss = "viva.republica.toss"
    private val kb = "com.kbstar.kbbank"
    private val title = "맞춤 앱 알림"
    private var db: DonDatabase? = null
    private var hana = 0L
    private var tossAcc = 0L
    private val now = LocalDateTime.of(2026, 11, 30, 20, 0)

    @After
    fun tearDown() { db?.close() }

    private suspend fun setUp(ask: Boolean): DonRepository {
        db?.close()
        val d = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext(), DonDatabase::class.java).allowMainThreadQueries().build()
        db = d
        val repo = DonRepository(d.dao(), d)
        repo.completeOnboarding(3_000_000, 25, emptyList(), 0, DayOfWeek.MONDAY, LocalDate.of(2026, 11, 25), askFirst = ask)
        repo.saveRule(AppRule(card, "하나Pay"))
        repo.saveRule(AppRule(bank, "하나원큐"))
        repo.saveRule(AppRule(wallet, "삼성페이(삼성 월렛)"))
        repo.saveRule(AppRule(toss, "토스"))
        repo.saveRule(AppRule(kb, "KB스타뱅킹"))
        hana = repo.saveAccount(AccountEntity(name = "하나 통장", type = AccountType.BANK.name, opening = 903_798, sortOrder = 0, packageName = bank), today = LocalDate.of(2026, 11, 25))
        tossAcc = repo.saveAccount(AccountEntity(name = "토스뱅크 통장", type = AccountType.BANK.name, opening = 100_000, sortOrder = 1, packageName = toss), today = LocalDate.of(2026, 11, 25))
        return repo
    }

    private fun at(d: Int, h: Int, m: Int, s: Int = 0) = LocalDateTime.of(2026, 11, d, h, m, s)
    private suspend fun DonRepository.n(p: String, t: String, x: String, time: LocalDateTime) = handleNotification(RawNotification(p, t, x, time))
    private suspend fun entries() = db!!.dao().allEntriesNow()
    private suspend fun reviews() = db!!.dao().reviewItemsNow()

    @Test
    fun `무시 규칙 - 글자가 보이면 적지도 묻지도 않고, 몇 번 맞았는지 센다`() = runTest {
        for (ask in listOf(false, true)) {
            val repo = setUp(ask)
            repo.saveClassifyRule(ClassifyRule(0, listOf("하나체크환급"), ClassifyAction.IGNORE))
            repo.n(bank, title, "입금 136원 하나체크환급  잔액 764,138원\n11/30 08:29 240-******-88507", at(30, 8, 29))
            assertTrue("ask=$ask " + entries().map { it.label }, entries().isEmpty())
            assertTrue("ask=$ask", reviews().isEmpty())
            assertEquals(1, repo.classifyRulesNow().single().hits)
            // 꺼 둔 규칙은 보지 않는다
            repo.saveClassifyRule(repo.classifyRulesNow().single().copy(enabled = false))
            repo.n(bank, title, "입금 136원 하나체크환급  잔액 764,274원\n11/30 08:30 240-******-88507", at(30, 8, 30))
            assertEquals("ask=$ask", 1, entries().count { it.amount == 136L })
        }
    }

    @Test
    fun `지출 규칙 - 세 앱이 같은 결제를 알려도 한 건, 분류는 규칙대로`() = runTest {
        for (ask in listOf(false, true)) {
            val repo = setUp(ask)
            repo.saveClassifyRule(ClassifyRule(0, listOf("코레일"), ClassifyAction.SPEND, category = Category.LIVING.name, flow = MoneyFlow.OUT))
            repo.n(bank, "", "출금 1,800원 코레일유통주식 잔액 764,002원\n11/30 05:35 240-******-88507", at(30, 5, 35, 2))
            repo.n(card, "(결제) 1,800원", "코레일유통주식회사 / 체크(일시불,1*2*) / 11.30 05:35", at(30, 5, 35, 22))
            repo.n(wallet, "₩1,800 결제 완료", "코레일유통주식회사", at(30, 5, 35, 42))
            val e = entries().single()
            assertEquals("ask=$ask", EntryType.SPEND.name, e.type)
            assertEquals("ask=$ask", Category.LIVING.name, e.category)
            assertEquals("ask=$ask", hana, e.accountId)
            assertTrue("ask=$ask", reviews().isEmpty())
            // 규칙에 안 맞는 결제는 원래대로 (배달의민족은 배달)
            repo.n(bank, "", "출금 36,696원 토스페이  잔액 762,202원\n11/30 11:48 240-******-88507", at(30, 11, 48, 10))
            repo.n(wallet, "36,696원 결제 완료", "하나은행 · 주식회사 우아한형제들\n보너스 포인트 적립 가능", at(30, 11, 48, 20))
            assertEquals("ask=$ask", Category.DELIVERY.name, entries().single { it.amount == 36_696L }.category)
        }
    }

    @Test
    fun `이체 규칙 - 정한 통장으로 바로 옮긴 돈, 다른 쪽 알림은 합친다`() = runTest {
        for (ask in listOf(false, true)) {
            val repo = setUp(ask)
            repo.saveClassifyRule(ClassifyRule(0, listOf("토뱅"), ClassifyAction.TRANSFER, toAccount = tossAcc, flow = MoneyFlow.OUT))
            repo.n(bank, title, "출금 10,000원 토뱅    심비오     잔액 893,798원\n11/30 12:39 240-******-88507", at(30, 12, 39, 50))
            val e = entries().single()
            assertEquals("ask=$ask", EntryType.TRANSFER.name, e.type)
            assertEquals("ask=$ask", hana, e.accountId)
            assertEquals("ask=$ask", tossAcc, e.toAccountId)
            assertTrue("ask=$ask", reviews().isEmpty())
            repo.n(toss, "10,000원 입금", "심비오 → 내 토스뱅크 통장", at(30, 12, 40, 5))
            assertEquals("ask=$ask " + entries().map { "${it.type}:${it.amount}:${it.accountId}->${it.toAccountId}" }, 1, entries().count { it.amount == 10_000L })
        }
    }

    @Test
    fun `규칙을 새로 만들면 답 안 한 질문에도 답한다 - 무시는 지우고 지출은 적는다`() = runTest {
        val repo = setUp(ask = true)
        repo.n(kb, "[KB]", "청구할인 1,200원 적용 안내", at(26, 10, 0))
        repo.n(kb, "[KB]", "이체 출금 50,000원 김철수 잔액 50,000원", at(27, 9, 0))
        assertEquals(2, repo.askItemsNow().size)
        val ignore = repo.saveClassifyRule(ClassifyRule(0, listOf("청구할인"), ClassifyAction.IGNORE))
        assertEquals(1, repo.applyClassifyToAsks(ignore.id))
        assertTrue(entries().isEmpty())
        val rent = repo.saveClassifyRule(ClassifyRule(0, listOf("김철수"), ClassifyAction.SPEND, category = Category.LIVING.name, label = "관리비 나눠 내기"))
        assertEquals(1, repo.applyClassifyToAsks(rent.id))
        assertTrue(repo.askItemsNow().isEmpty())
        val e = entries().single()
        assertEquals(EntryType.SPEND.name, e.type)
        assertEquals(Category.LIVING.name, e.category)
        assertEquals("관리비 나눠 내기", e.label)
        // 위에서부터 처음 맞는 규칙, 맨 위로 올리기
        assertEquals(listOf(ignore.id, rent.id), repo.classifyRulesNow().map { it.id })
        repo.moveClassifyRule(rent.id, 0)
        assertEquals(listOf(rent.id, ignore.id), repo.classifyRulesNow().map { it.id })
        repo.deleteClassifyRule(ignore.id)
        assertEquals(listOf(rent.id), repo.classifyRulesNow().map { it.id })
    }

    @Test
    fun `백업하고 되살려도 규칙이 남는다`() = runTest {
        val repo = setUp(ask = false)
        repo.saveClassifyRule(ClassifyRule(0, listOf("편의점", "GS25"), ClassifyAction.SPEND, category = Category.LIVING.name, notWords = listOf("취소")))
        val json = repo.exportBackup(now)
        val repo2 = setUp(ask = false)
        assertTrue(repo2.classifyRulesNow().isEmpty())
        repo2.restoreBackup(json)
        val r = repo2.classifyRulesNow().single()
        assertEquals(listOf("편의점", "GS25"), r.words)
        assertEquals(listOf("취소"), r.notWords)
        assertEquals(Category.LIVING.name, r.category)
    }

    // ── AI 도구 ─────────────────────────────────────────────

    private suspend fun LedgerHarness.tool(name: String, args: String = "{}") = run(ToolCall("t", name, JSONObject(args)))

    @Test
    fun `AI 도구 - 규칙 만들고 지난 기록까지 고치고, 보고, 지운다`() = runTest {
        val repo = setUp(ask = false)
        repo.n(bank, "", "출금 101,300원 VAN출금  잔액 802,498원\n11/29 14:06 240-******-88507", at(29, 14, 6, 5))
        val h = LedgerHarness(repo) { now }

        // 미리 보기: 지난 기록 중 맞는 것
        val pre = JSONObject(h.tool("classify_rule_preview", """{"words":["VAN출금"]}""").content)
        assertEquals(1, pre.getInt("count"))

        // 틀린 요청은 오류
        assertTrue(h.tool("propose_classify_rule", """{"action":"add","words":["가"],"kind":"IGNORE"}""").isError)
        assertTrue(h.tool("propose_classify_rule", """{"action":"add","words":["VAN출금"],"kind":"XYZ"}""").isError)
        assertTrue(h.tool("propose_classify_rule", """{"action":"add","words":["VAN출금"],"kind":"SPEND","category":"INTEREST"}""").isError)
        assertTrue(h.tool("propose_classify_rule", """{"action":"add","words":["VAN출금"],"kind":"SPEND","from_account":"없는 통장"}""").isError)
        assertTrue(h.proposals.isEmpty())

        val r = h.tool("propose_classify_rule", """{"action":"add","words":["VAN출금"],"kind":"SPEND","category":"LIVING","label":"생활비 카드","fix_days":30}""")
        assertFalse(r.content, r.isError)
        // 제안만 하고 아직 바꾸지 않는다
        assertTrue(repo.classifyRulesNow().isEmpty())
        val p = h.proposals.single()
        assertTrue(p.summary, p.summary.contains("VAN출금") && p.summary.contains("생활·마트"))
        val note = p.run!!.invoke()
        assertTrue(note, note.contains("1건"))
        val e = entries().single()
        assertEquals(Category.LIVING.name, e.category)
        assertEquals("생활비 카드", e.label)
        // 앞으로 오는 알림도
        repo.n(bank, "", "출금 52,000원 VAN출금  잔액 750,498원\n11/30 18:00 240-******-88507", at(30, 18, 0))
        assertEquals(Category.LIVING.name, entries().single { it.amount == 52_000L }.category)

        val list = h.tool("classify_rules").content
        assertEquals(1, JSONObject(list).getInt("count"))
        assertTrue(list.contains("VAN출금"))
        listOf("com.kebhana", "88507", "240-").forEach { assertFalse("'$it'이 나갔어요: $list", list.contains(it)) }
        assertEquals("내 분류 규칙 봄 · 1개", AgentChat.title("classify_rules", list, false))

        // 고치기: 이름만 바꾼다
        val id = repo.classifyRulesNow().single().id
        assertFalse(h.tool("propose_classify_rule", """{"action":"edit","id":$id,"label":"생활비"}""").isError)
        h.proposals.last().run!!.invoke()
        assertEquals("생활비", repo.classifyRulesNow().single().label)
        assertEquals(Category.LIVING.name, repo.classifyRulesNow().single().category)

        // 지우기
        assertFalse(h.tool("propose_forget_rule", """{"kind":"classify","id":$id}""").isError)
        h.proposals.last().run!!.invoke()
        assertTrue(repo.classifyRulesNow().isEmpty())
    }

    @Test
    fun `AI 도구 - 알림 글을 풀어 읽되 끝자리·앱 이름은 보내지 않는다`() = runTest {
        val repo = setUp(ask = false)
        val h = LedgerHarness(repo) { now }
        val out = h.tool("read_notification", """{"app":"하나원큐","title":"맞춤 앱 알림","text":"출금 10,000원 토뱅    심비오     잔액 754,138원\n11/30 12:39 240-******-88507"}""")
        assertFalse(out.content, out.isError)
        val o = JSONObject(out.content)
        assertTrue(o.getBoolean("is_money"))
        assertEquals(10_000L, o.getLong("amount"))
        assertEquals(754_138L, o.getLong("balance_after"))
        assertEquals("나감", o.getString("direction"))
        assertEquals("하나은행", o.getString("source"))
        listOf("88507", "240-", "com.kebhana").forEach { assertFalse("'$it'이 나갔어요: ${out.content}", out.content.contains(it)) }

        val pay = JSONObject(h.tool("read_notification", """{"app":"하나Pay","title":"(결제) 1,800원","text":"코레일유통주식회사 / 체크(일시불,1*2*) / 11.30 05:35"}""").content)
        assertEquals("CHECK_PAYMENT", pay.getString("kind"))
        assertEquals(1_800L, pay.getLong("amount"))
        assertFalse(pay.toString().contains("1*2*"))

        val ad = JSONObject(h.tool("read_notification", """{"app":"하나Pay","title":"(광고)[하나카드](1800-1111)","text":"자동차보험 만기일이 다가왔어요!\n최대 5만3천 하나머니 혜택 받고 가입할 수 있어요"}""").content)
        assertFalse(ad.getBoolean("is_money"))

        // 규칙이 있으면 어느 규칙에 맞는지도
        repo.saveClassifyRule(ClassifyRule(0, listOf("코레일"), ClassifyAction.SPEND, category = Category.TRANSPORT.name))
        val ruled = JSONObject(h.tool("read_notification", """{"app":"삼성","title":"₩1,800 결제 완료","text":"코레일유통주식회사"}""").content)
        assertTrue(ruled.toString(), ruled.has("matched_rule"))
        assertTrue(ruled.getString("app_will"), ruled.getString("app_will").contains("교통"))
    }

    @Test
    fun `AI 도구 - 예산, 중복 찾기, 여러 건 고치기·지우기`() = runTest {
        val repo = setUp(ask = false)
        val h = LedgerHarness(repo) { now }
        repo.saveCategoryBudgets(mapOf(Category.CAFE to 50_000L))
        repo.addManual(LocalDate.of(2026, 11, 28), 6_500, "스타벅스", EntryType.SPEND, Category.CAFE, "", hana, null, 9 * 60, now, null)
        repo.addManual(LocalDate.of(2026, 11, 28), 6_500, "스타벅스", EntryType.SPEND, Category.CAFE, "", hana, null, 9 * 60 + 2, now, null)
        repo.addManual(LocalDate.of(2026, 11, 29), 48_000, "카페 모임", EntryType.SPEND, Category.CAFE, "", hana, null, 15 * 60, now, null)

        val b = JSONObject(h.tool("budget_status").content)
        val cafe = (0 until b.getJSONArray("categories").length()).map { b.getJSONArray("categories").getJSONObject(it) }.single { it.getString("category") == "CAFE" }
        assertEquals(61_000L, cafe.getLong("spent"))
        assertEquals(50_000L, cafe.getLong("budget"))
        assertEquals(11_000L, cafe.getLong("over"))
        assertEquals(1, b.getInt("over_count"))

        val dup = JSONObject(h.tool("find_duplicates").content)
        assertEquals(1, dup.getInt("count"))
        val ids = entries().filter { it.label == "스타벅스" }.map { it.id }

        assertTrue(h.tool("propose_bulk_edit", """{"ids":[]}""").isError)
        assertTrue(h.tool("propose_bulk_edit", """{"ids":[${ids.joinToString()}]}""").isError)
        assertFalse(h.tool("propose_bulk_edit", """{"ids":[${ids.joinToString()}],"category":"FOOD","label":"아침 커피"}""").isError)
        h.proposals.last().run!!.invoke()
        assertTrue(entries().filter { it.id in ids }.all { it.category == Category.FOOD.name && it.label == "아침 커피" })

        assertFalse(h.tool("propose_bulk_delete", """{"ids":[${ids.last()}],"reason":"같은 결제가 두 번"}""").isError)
        assertTrue(h.proposals.last().summary, h.proposals.last().summary.contains("1건"))
        h.proposals.last().run!!.invoke()
        assertEquals(2, entries().size)
        assertEquals(0, JSONObject(h.tool("find_duplicates").content).getInt("count"))
    }
}
