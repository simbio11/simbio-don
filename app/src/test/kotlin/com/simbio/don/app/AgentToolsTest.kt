package com.simbio.don.app

import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.simbio.don.app.ai.ToolCall
import com.simbio.don.app.data.AccountEntity
import com.simbio.don.app.data.AccountType
import com.simbio.don.app.data.AccountWords
import com.simbio.don.app.data.AgentAction
import com.simbio.don.app.data.DonDatabase
import com.simbio.don.app.data.DonRepository
import com.simbio.don.app.data.LedgerHarness
import com.simbio.don.budget.Category
import com.simbio.don.budget.EntryType
import com.simbio.don.budget.FixedExpense
import com.simbio.don.notify.AppRule
import com.simbio.don.notify.RawNotification
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalDateTime

/**
 * 0.42: AI 도구를 앱 전체로 — 읽기 도구가 늘고, 바꾸기는 모두 [적용]을 눌러야.
 * 사용자 예: "토스 알림이더라도 하나은행이라고 적혀 있으면 하나은행 생활비에서 빠져나가는 거야, 학습해"
 */
@RunWith(RobolectricTestRunner::class)
class AgentToolsTest {
    private lateinit var db: DonDatabase
    private lateinit var repo: DonRepository
    private lateinit var harness: LedgerHarness
    private val now = LocalDateTime.of(2026, 11, 30, 16, 0)
    private val toss = "viva.republica.toss"
    private var hana = 0L
    private var tossBank = 0L

    @Before
    fun setUp() = runTest {
        db = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext(), DonDatabase::class.java).allowMainThreadQueries().build()
        repo = DonRepository(db.dao(), db)
        repo.completeOnboarding(3_000_000, 25, listOf(FixedExpense("월세", 600_000, 1)), 400_000, DayOfWeek.MONDAY, LocalDate.of(2026, 11, 25))
        repo.saveRule(AppRule(toss, "토스"))
        hana = repo.saveAccount(AccountEntity(name = "하나은행 생활비", type = AccountType.BANK.name, opening = 800_000, sortOrder = 0), today = LocalDate.of(2026, 11, 25))
        tossBank = repo.saveAccount(AccountEntity(name = "토스뱅크", type = AccountType.BANK.name, opening = 100_000, sortOrder = 1, packageName = toss), today = LocalDate.of(2026, 11, 25))
        harness = LedgerHarness(repo) { now }
    }

    @After
    fun tearDown() = db.close()

    private suspend fun tool(name: String, args: String = "{}") = harness.run(ToolCall("t", name, JSONObject(args)))

    private fun pay(amount: String, place: String, extra: String, at: LocalDateTime) =
        RawNotification(toss, "결제 완료", "$place 에서 ${amount}원 결제했어요 $extra".trim(), at)

    @Test
    fun `토스 알림에 하나은행이 보이면 하나은행 생활비 - 미리 보기, 제안, 적용, 지난 기록과 다음 알림까지`() = runTest {
        repo.handleNotification(pay("16,000", "김밥나라", "· 하나은행 출금", LocalDateTime.of(2026, 11, 30, 15, 41)))
        val first = db.dao().allEntriesNow().single()
        assertEquals(16_000L, first.amount)
        // 지금은 토스와 이은 통장으로 적힌다
        assertEquals(tossBank, first.accountId)

        // 미리 보기: 폰 안에서 알림 글로 찾고, 원문은 안 보낸다
        val pv = tool("word_rule_preview", """{"word":"하나은행","app":"토스"}""")
        assertFalse(pv.content, pv.isError)
        assertEquals(1, JSONObject(pv.content).getInt("count"))
        assertFalse(pv.content, pv.content.contains("출금"))
        assertFalse(pv.content, pv.content.contains("결제했어요"))

        // 기록 자세히: 알림에 보인 은행 이름만
        val d = JSONObject(tool("entry_detail", """{"id":${first.id}}""").content)
        assertEquals("토스", d.getString("app"))
        assertTrue(d.toString(), (0 until d.getJSONArray("mentions").length()).any { d.getJSONArray("mentions").getString(it) == "하나은행" })
        assertFalse(d.toString().contains("결제했어요"))

        // 제안만 — 적용 전엔 그대로
        val r = tool("propose_account_rule", """{"word":"하나은행","app":"토스","account":"하나은행 생활비"}""")
        assertFalse(r.content, r.isError)
        assertEquals(1, JSONObject(r.content).getInt("matching_entries_to_fix"))
        val p = harness.proposals.single()
        assertEquals(AgentAction.Kind.CHANGE, p.kind)
        assertTrue(p.summary, p.summary.contains("토스 알림") && p.summary.contains("하나은행 생활비") && p.summary.contains("1건"))
        assertEquals(tossBank, db.dao().entryNow(first.id)!!.accountId)
        assertTrue(db.dao().accountsNow().first { it.id == hana }.words.isBlank())

        // [적용]
        val note = p.run!!.invoke()
        assertTrue(note, note.contains("1건"))
        assertEquals(hana, db.dao().entryNow(first.id)!!.accountId)
        assertEquals(listOf(AccountWords.Rule("하나은행", toss)), AccountWords.parse(db.dao().accountsNow().first { it.id == hana }.words))

        // 다음 알림: 하나은행이 보이면 하나은행 생활비, 안 보이면 토스뱅크 그대로
        repo.handleNotification(pay("8,900", "편의점", "· 하나은행 출금", LocalDateTime.of(2026, 11, 30, 17, 2)))
        repo.handleNotification(pay("5,000", "빵집", "", LocalDateTime.of(2026, 11, 30, 18, 10)))
        assertEquals(hana, db.dao().allEntriesNow().single { it.amount == 8_900L }.accountId)
        assertEquals(tossBank, db.dao().allEntriesNow().single { it.amount == 5_000L }.accountId)

        // 규칙 보기·지우기
        val rules = JSONObject(tool("rules").content).getJSONArray("account_word_rules")
        assertEquals("하나은행", rules.getJSONObject(0).getString("key"))
        assertEquals("하나은행 생활비", rules.getJSONObject(0).getString("account"))
        assertEquals("토스", rules.getJSONObject(0).getString("app"))
        assertFalse(tool("propose_forget_rule", """{"kind":"account_word","key":"하나은행"}""").isError)
        harness.proposals.last().run!!.invoke()
        assertTrue(db.dao().accountsNow().first { it.id == hana }.words.isBlank())
    }

    @Test
    fun `앱 이름을 안 주면 모든 앱, 없는 통장·앱은 오류 글로`() = runTest {
        assertTrue(tool("propose_account_rule", """{"word":"하나은행","account":"없는 통장"}""").isError)
        assertTrue(tool("propose_account_rule", """{"word":"하나은행","app":"없는앱","account":"하나은행 생활비"}""").isError)
        assertTrue(tool("propose_account_rule", """{"word":"하","account":"하나은행 생활비"}""").isError)
        assertFalse(tool("propose_account_rule", """{"word":"하나은행","account":"하나은행 생활비","fix_days":0}""").isError)
        harness.proposals.single().run!!.invoke()
        assertEquals(listOf(AccountWords.Rule("하나은행", null)), AccountWords.parse(db.dao().accountsNow().first { it.id == hana }.words))
    }

    @Test
    fun `설정·예산·고정 지출·자산·계획·목표·사고 싶은 것 - 제안을 적용하면 앱에 들어간다`() = runTest {
        val s = JSONObject(tool("settings").content)
        assertEquals(25, s.getInt("pay_day"))
        assertEquals(400_000L, s.getLong("savings"))

        assertFalse(tool("propose_settings", """{"savings":500000,"owner_name":"심비오","monthly_places":["주유소","충전소"],"daily_categories":["FOOD","CAFE"]}""").isError)
        assertFalse(tool("propose_category_budget", """{"category":"CAFE","amount":80000}""").isError)
        assertFalse(tool("propose_fixed_expense", """{"action":"add","name":"통신비","amount":55000,"day":15,"account":"하나은행"}""").isError)
        assertFalse(tool("propose_account", """{"action":"add","name":"비상금","type":"SAVINGS","balance":1000000}""").isError)
        assertFalse(tool("propose_plan", """{"date":"2026-12-05","amount":50000,"label":"친구 생일 선물","category":"EVENT"}""").isError || false)
        assertFalse(tool("propose_goal", """{"name":"여행","target":1500000}""").isError)
        assertFalse(tool("propose_wish", """{"name":"헤드폰","price":350000}""").isError)
        assertEquals(400_000L, db.dao().settingsNow()!!.savings)
        assertTrue(harness.proposals.all { it.kind == AgentAction.Kind.CHANGE })

        harness.proposals.toList().forEach { it.run!!.invoke() }
        val st = db.dao().settingsNow()!!
        assertEquals(500_000L, st.savings)
        assertEquals("심비오", st.ownerName)
        assertEquals("CAFE,FOOD", st.dailyCategories)
        assertTrue(st.monthlyPlaces, st.monthlyPlaces.contains("충전소"))
        assertEquals(80_000L, repo.categoryBudgets.first()[Category.CAFE])
        val fixed = repo.fixedExpenses.first().single { it.name == "통신비" }
        assertEquals(15, fixed.day)
        assertEquals(hana, fixed.accountId)
        assertTrue(db.dao().accountsNow().any { it.name == "비상금" && it.type == AccountType.SAVINGS.name })
        assertTrue(repo.plans.first().any { it.label == "친구 생일 선물" && it.amount == 50_000L })
        assertTrue(repo.goals.first().any { it.name == "여행" })
        assertTrue(repo.wishesNow().any { it.name == "헤드폰" })

        // 고정 지출 고치기·지우기는 id로
        val sch = JSONObject(tool("schedules").content).getJSONArray("fixed_expenses")
        val id = (0 until sch.length()).map { sch.getJSONObject(it) }.first { it.getString("name") == "통신비" }.getLong("id")
        assertFalse(tool("propose_fixed_expense", """{"action":"edit","id":$id,"amount":60000}""").isError)
        harness.proposals.last().run!!.invoke()
        assertEquals(60_000L, repo.fixedExpenses.first().single { it.name == "통신비" }.amount)
        assertFalse(tool("propose_fixed_expense", """{"action":"delete","id":$id}""").isError)
        harness.proposals.last().run!!.invoke()
        assertTrue(repo.fixedExpenses.first().none { it.name == "통신비" })

        // 잘못된 인자
        assertTrue(tool("propose_settings", "{}").isError)
        assertTrue(tool("propose_settings", """{"pay_day":40}""").isError)
        assertTrue(tool("propose_category_budget", """{"category":"SALARY","amount":1}""").isError)
        assertTrue(tool("propose_fixed_expense", """{"action":"edit","id":99999,"amount":1}""").isError)
    }

    @Test
    fun `가게 분류 규칙·질문에 답하기·읽기 도구들`() = runTest {
        repo.addManual(LocalDate.of(2026, 11, 28), 12_000, "동네 꽃집", EntryType.SPEND, Category.ETC, "", hana, null, null, now, null)
        repo.addManual(LocalDate.of(2026, 11, 29), 15_000, "동네 꽃집", EntryType.SPEND, Category.ETC, "", hana, null, null, now, null)
        assertFalse(tool("propose_category_rule", """{"label":"동네 꽃집","category":"EVENT"}""").isError)
        assertTrue(harness.proposals.last().run!!.invoke().contains("2건"))
        assertTrue(db.dao().allEntriesNow().filter { it.label == "동네 꽃집" }.all { it.category == Category.EVENT.name })

        // 애매한 입금은 묻는다 → AI가 답을 제안 → 적용하면 적힌다
        repo.setAskFirst(true)
        repo.handleNotification(RawNotification(toss, "입금", "입금 100,000원 홍길동", LocalDateTime.of(2026, 11, 30, 14, 0)))
        val qs = JSONObject(tool("checkup").content).getJSONArray("questions")
        assertEquals(1, qs.length())
        val qid = qs.getJSONObject(0).getLong("id")
        assertFalse(qs.toString().contains("입금 100,000원 홍길동"))
        assertFalse(tool("propose_answer_question", """{"id":$qid,"kind":"INCOME","to_account":"하나은행 생활비","category":"OTHER_INCOME","remember":false}""").isError)
        harness.proposals.last().run!!.invoke()
        val income = db.dao().allEntriesNow().single { it.amount == 100_000L }
        assertEquals(EntryType.INCOME.name, income.type)
        assertEquals(hana, income.accountId)
        assertTrue(repo.askItemsNow().isEmpty())

        // 읽기 도구는 모두 오류 없이
        listOf("overview", "months", "accounts", "categories", "settings", "schedules", "goals_and_plans", "rules", "checkup").forEach {
            val o = tool(it)
            assertFalse("$it: ${o.content}", o.isError)
        }
        val acc = tool("accounts").content
        assertTrue(acc.contains("\"linked_app\":\"토스\""))
        val byApp = JSONObject(tool("totals", """{"by":"app","type":"INCOME"}""").content)
        assertEquals("토스", byApp.getJSONArray("groups").getJSONObject(0).getString("key"))
        assertNull(harness.tools.firstOrNull { it.name == "nope" })
        // 같은 이름의 도구가 두 번 있으면 안 된다
        assertEquals(harness.tools.size, harness.tools.map { it.name }.toSet().size)
    }
}
