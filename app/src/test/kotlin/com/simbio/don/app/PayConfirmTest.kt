package com.simbio.don.app

import android.Manifest
import android.app.Application
import android.app.Notification
import android.app.NotificationManager
import androidx.compose.foundation.layout.Column
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.test.core.app.ApplicationProvider
import com.simbio.don.app.data.AccountEntity
import com.simbio.don.app.data.AccountType
import com.simbio.don.app.data.AskGuess
import com.simbio.don.app.data.AskKind
import com.simbio.don.app.data.DonDatabase
import com.simbio.don.app.data.DonRepository
import com.simbio.don.app.data.EntryEntity
import com.simbio.don.app.notify.PayConfirm
import com.simbio.don.app.notify.PayOverlay
import com.simbio.don.app.data.ReviewItemEntity
import com.simbio.don.app.ui.DonTheme
import com.simbio.don.app.ui.PayAskCard
import com.simbio.don.app.ui.PayConfirmCard
import com.simbio.don.app.ui.PayConfirmSection
import com.simbio.don.budget.Category
import com.simbio.don.budget.CategoryGuesser
import com.simbio.don.budget.EntrySource
import com.simbio.don.budget.EntryType
import com.simbio.don.budget.FixedExpense
import com.simbio.don.notify.AppRule
import com.simbio.don.notify.RawNotification
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowSettings
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId

/**
 * 돈 알림이 오면 바로 확인 (0.54 지출 → 0.55 수입·이체·환불·비서 질문까지): 적히거나 물어봐야 하는 것이 생기면
 * 바로 보이고(다른 앱 위 또는 알림), 고른 것은 바꾼 칸만 얹어 배우고, 짐작한 통장을 맞다고 하면 확실하게 둔다
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "ko-rKR-w400dp-h880dp-xhdpi")
class PayConfirmTest {
    @get:Rule val compose = createComposeRule()

    private val app: Application get() = ApplicationProvider.getApplicationContext()
    private lateinit var repo: DonRepository
    private val cardApp = "com.shcard.smartpay"
    private val today = LocalDate.of(2026, 10, 27)
    private fun at(h: Int, m: Int = 0) = LocalDateTime.of(2026, 10, 27, h, m)
    private var bank = 0L
    private var cardA = 0L
    private var cardB = 0L

    @Before
    fun setUp() = runBlocking {
        DonDatabase.inMemoryForTests = true
        DonRepository.resetForTests()
        app.getSharedPreferences("pay_confirm", 0).edit().clear().commit()
        app.getSharedPreferences("ai_judge", 0).edit().clear().commit()
        shadowOf(app).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
        ShadowSettings.setCanDrawOverlays(false)
        PayOverlay.closeAll(app)
        repo = DonRepository.get(app)
        repo.completeOnboarding(3_300_000, 25, listOf(FixedExpense("월세", 1_000_000)), 300_000, DayOfWeek.MONDAY, LocalDate.of(2026, 10, 23))
        repo.saveRule(AppRule("bank.app", "신한은행"))
        repo.saveRule(AppRule(cardApp, "신한카드"))
        bank = repo.saveAccount(AccountEntity(name = "생활비 통장", type = AccountType.BANK.name, opening = 1_000_000, sortOrder = 0, packageName = "bank.app"))
        cardA = repo.saveAccount(AccountEntity(name = "신한카드", type = AccountType.CARD.name, opening = 0, sortOrder = 1, packageName = cardApp))
        cardB = repo.saveAccount(AccountEntity(name = "현대카드", type = AccountType.CARD.name, opening = 0, sortOrder = 2))
    }

    @After
    fun tearDown() {
        PayOverlay.closeAll(app)
        ShadowSettings.setCanDrawOverlays(false)
        DonRepository.resetForTests()
    }

    private fun notifications() = shadowOf(app.getSystemService(NotificationManager::class.java))

    /** 알림 서비스가 하는 그대로: 전 모습을 보고 → 적고 → 새로 생긴 것을 띄운다 */
    private suspend fun feed(pkg: String, title: String, text: String, at: LocalDateTime): List<PayConfirm.Key> {
        val was = PayConfirm.before(repo, at.toLocalDate())
        repo.handleNotification(RawNotification(pkg, title, text, at))
        return PayConfirm.onRecorded(app, repo, was, at)
    }

    private fun entryKey(id: Long) = PayConfirm.Key(false, id)

    private fun epoch(t: LocalDateTime) = t.atZone(ZoneId.systemDefault()).toEpochSecond()

    private fun note(k: PayConfirm.Key) = notifications().getNotification(PayConfirm.notificationId(k))

    private fun text(n: Notification, key: String) = n.extras.getCharSequence(key).toString()

    /** 알림으로 적힌 지출 하나를 바로 넣는다 (짐작한 통장·분류) */
    private suspend fun spend(label: String, amount: Long, account: Long?, guess: Boolean, category: Category, nameUnknown: Boolean = false): Long =
        DonDatabase.get(app).dao().insertEntry(
            EntryEntity(
                epochDay = today.toEpochDay(), amount = amount, label = label, type = EntryType.SPEND.name,
                source = EntrySource.NOTIFICATION.name, packageName = cardApp, postedAtEpochSecond = 1_800_000_000,
                category = category.name, accountId = account, acctGuess = guess, nameUnknown = nameUnknown,
                rawText = "신한카드 승인\n$label ${amount}원 승인", minuteOfDay = 9 * 60 + 5,
            ),
        )

    @Test
    fun `지출·수입·카드값이 적히면 확인 알림 — 다른 앱 위에 표시를 안 했을 때`() = runBlocking {
        val spent = feed(cardApp, "신한카드 승인", "스타벅스 6,500원 일시불 승인", at(9))
        assertEquals(1, spent.size)
        val e = repo.entryNow(spent[0].id)!!
        assertEquals(6_500L, e.amount)
        assertTrue(PayOverlay.showing.isEmpty())
        val n = note(spent[0])
        assertNotNull("확인 알림이 떠야 한다", n)
        assertTrue(text(n, Notification.EXTRA_TITLE), "6,500원" in text(n, Notification.EXTRA_TITLE) && "스타벅스" in text(n, Notification.EXTRA_TITLE))
        assertTrue(text(n, Notification.EXTRA_TEXT), "신한카드" in text(n, Notification.EXTRA_TEXT) && "맞나요" in text(n, Notification.EXTRA_TEXT))
        assertEquals("맞아요", n.actions.single().title.toString())
        // 잠금 화면에는 금액·가게를 안 보인다
        assertEquals(Notification.VISIBILITY_PRIVATE, n.visibility)
        assertFalse(n.publicVersion.extras.getCharSequence(Notification.EXTRA_TITLE).toString().contains("6,500"))

        // 들어온 돈도
        val got = feed("bank.app", "신한은행 입금", "(주)회사 50,000원 입금", at(11))
        assertEquals(1, got.size)
        assertEquals(EntryType.INCOME.name, repo.entryNow(got[0].id)!!.type)
        assertTrue(text(note(got[0]), Notification.EXTRA_TITLE).startsWith("+50,000원"))

        // 내 돈끼리 옮긴 것(카드값)도
        val moved = feed("bank.app", "출금", "카드대금 9,500원 출금", at(13))
        assertEquals(1, moved.size)
        assertEquals(EntryType.TRANSFER.name, repo.entryNow(moved[0].id)!!.type)
        assertTrue(text(note(moved[0]), Notification.EXTRA_TEXT), "→" in text(note(moved[0]), Notification.EXTRA_TEXT))

        // 끄면 안 띄운다
        PayConfirm.setOn(app, false)
        assertTrue(feed(cardApp, "신한카드 승인", "GS25 3,000원 승인", at(12)).isEmpty())
    }

    @Test
    fun `물어보고 적기면 이체는 질문으로 뜨고, 지출이라 답하면 이어서 통장·분류를 본다`() = runBlocking {
        repo.setAskFirst(true)
        val lastBefore = repo.lastEntryId()
        val keys = feed("bank.app", "[신한은행]", "10/27 09:00 이체 출금 80,000원 김철수 잔액 1,420,000원", at(9))
        assertEquals(1, keys.size)
        assertTrue("질문이어야 한다", keys[0].ask)
        val q = repo.reviewsNow().single { it.id == keys[0].id }
        // 아직 적지 않았다
        assertEquals(lastBefore, repo.lastEntryId())
        val n = note(keys[0])
        assertNotNull("질문 알림이 떠야 한다", n)
        assertTrue(text(n, Notification.EXTRA_TITLE), "80,000원" in text(n, Notification.EXTRA_TITLE))
        assertTrue(text(n, Notification.EXTRA_TEXT), "눌러서 골라요" in text(n, Notification.EXTRA_TEXT))

        // 지출이라 답하면 적고, 이어 볼 기록 번호
        val next = PayConfirm.answer(app, repo, q, AskGuess(AskKind.SPEND, from = bank, category = Category.FOOD.name), remember = false)
        assertNotNull(next)
        val e = repo.entryNow(next!!)!!
        assertEquals(EntryType.SPEND.name, e.type)
        assertEquals(bank, e.accountId)
        assertTrue(repo.reviewsNow().isEmpty())
        assertNull(note(keys[0]))
        // AI가 다시 안 본다
        assertTrue("r:${e.id}" in app.getSharedPreferences("ai_judge", 0).getString("judged_list", "").orEmpty())
        // 이미 답한 질문에 또 답해도 아무것도 안 한다
        assertNull(PayConfirm.answer(app, repo, q, AskGuess(AskKind.SPEND, from = bank), remember = false))
    }

    @Test
    fun `내 통장 이체라 답하면 이어 묻지 않는다`() = runBlocking {
        repo.setAskFirst(true)
        val keys = feed("bank.app", "[신한은행]", "10/27 09:00 이체 출금 80,000원 김철수 잔액 1,420,000원", at(9))
        val q = repo.reviewsNow().single { it.id == keys.single().id }
        assertNull(PayConfirm.answer(app, repo, q, AskGuess(AskKind.TRANSFER, from = bank, to = cardB), remember = false))
        val e = repo.entryNow(repo.lastEntryId())!!
        assertEquals(EntryType.TRANSFER.name, e.type)
    }

    @Test
    fun `알림으로 뜻이 바뀐 기록은 다시 띄우고, 통장만 바뀐 것은 안 띄운다`() = runBlocking {
        val id = spend("홍길동", 30_000, bank, guess = false, Category.ETC)
        val dao = DonDatabase.get(app).dao()
        dao.updateEntry(repo.entryNow(id)!!.copy(postedAtEpochSecond = epoch(at(9))))
        var was = PayConfirm.before(repo, today)
        dao.updateEntry(repo.entryNow(id)!!.copy(accountId = cardA))
        assertTrue(PayConfirm.onRecorded(app, repo, was, at(9, 1)).isEmpty())
        was = PayConfirm.before(repo, today)
        dao.updateEntry(repo.entryNow(id)!!.copy(type = EntryType.TRANSFER.name, toAccountId = cardB))
        assertEquals(listOf(entryKey(id)), PayConfirm.onRecorded(app, repo, was, at(9, 2)))
    }

    @Test
    fun `다른 앱 위에 표시를 허용하면 지금 화면 위에 바로 띄우고 알림은 안 보낸다`() = runBlocking {
        ShadowSettings.setCanDrawOverlays(true)
        val was = PayConfirm.before(repo, today)
        val id = spend("블루보틀", 6_000, cardA, guess = false, Category.CAFE)
        val keys = PayConfirm.onRecorded(app, repo, was, at(9))
        assertEquals(listOf(entryKey(id)), keys)
        assertEquals(listOf(entryKey(id)), PayOverlay.showing)
        assertNull(note(entryKey(id)))
        // 떠 있는 동안은 AI가 먼저 정하지 않는다
        assertTrue(PayConfirm.holds(false, id))
        // 같은 것을 또 띄우지 않는다
        assertTrue(PayOverlay.show(app, entryKey(id)))
        assertEquals(listOf(entryKey(id)), PayOverlay.showing)
        PayOverlay.closeAll(app)
        assertFalse(PayConfirm.holds(false, id))
    }

    @Test
    fun `짐작이 애매할 때만 고르면 확실한 것은 조용히`() = runBlocking {
        PayConfirm.setOnlyUnsure(app, true)
        val was = PayConfirm.before(repo, today)
        val sure = spend("김밥천국", 5_000, cardA, guess = false, Category.FOOD)
        val guessed = spend("편의점", 2_000, cardA, guess = true, Category.LIVING)
        val noName = spend("신한카드 결제", 9_000, cardA, guess = false, Category.ETC, nameUnknown = true)
        val keys = PayConfirm.onRecorded(app, repo, was, at(9))
        assertEquals(listOf(entryKey(guessed), entryKey(noName)), keys)
        assertFalse(entryKey(sure) in keys)
        val move = repo.entryNow(sure)!!.copy(type = EntryType.TRANSFER.name, toAccountId = cardB)
        assertFalse(PayConfirm.unsure(move))
        assertTrue(PayConfirm.unsure(move.copy(toAccountId = null)))
    }

    @Test
    fun `고른 통장·분류는 바꾼 칸만 얹고 배운다`() = runBlocking {
        val id = spend("블루보틀", 6_000, cardA, guess = true, Category.ETC)
        val shown = repo.entryNow(id)!!
        // 창을 띄운 뒤 다른 쪽 알림이 이름을 고쳤다
        DonDatabase.get(app).dao().updateEntry(shown.copy(label = "블루보틀 성수"))
        val saved = PayConfirm.save(app, repo, shown, cardB, null, Category.CAFE.name)!!
        assertEquals(cardB, saved.accountId)
        assertFalse(saved.acctGuess)
        assertEquals(Category.CAFE.name, saved.category)
        assertEquals("블루보틀 성수", saved.label)
        // 가게 → 분류를 배운다 (다음 같은 가게는 카페)
        assertEquals(Category.CAFE, repo.learned()[CategoryGuesser.key("블루보틀 성수")])
        // 사람이 정한 것이라 AI가 다시 안 고친다
        assertTrue("r:$id" in app.getSharedPreferences("ai_judge", 0).getString("judged_list", "").orEmpty())
    }

    @Test
    fun `맞아요는 짐작한 통장을 확실하게 두고 알림을 지운다`() = runBlocking {
        val id = spend("올리브영", 12_000, cardA, guess = true, Category.SHOPPING)
        PayConfirm.postNotification(app, repo, entryKey(id))
        assertNotNull(note(entryKey(id)))
        PayConfirm.confirm(app, repo, entryKey(id))
        val e = repo.entryNow(id)!!
        assertEquals(cardA, e.accountId)
        assertFalse(e.acctGuess)
        assertEquals(Category.SHOPPING.name, e.category)
        assertNull(note(entryKey(id)))
        // 그 사이 다른 기록에 합쳐져 없어졌으면 아무것도 안 한다
        PayConfirm.confirm(app, repo, entryKey(999_999))
    }

    @Test
    fun `확인 카드에서 결제 수단·분류를 고르고 저장`() {
        val e = EntryEntity(
            id = 7, epochDay = today.toEpochDay(), amount = 6_000, label = "블루보틀", type = EntryType.SPEND.name,
            source = EntrySource.NOTIFICATION.name, packageName = cardApp, category = Category.ETC.name, accountId = cardA, acctGuess = true,
            minuteOfDay = 9 * 60 + 5,
        )
        val accounts = runBlocking { repo.accountsNow() }
        var saved: Pair<Long?, Category>? = null
        var closed = false
        compose.setContent {
            DonTheme {
                PayConfirmCard(e, "신한카드", accounts, listOf(Category.CAFE), waiting = 1, onSave = { a, _, c -> saved = a to c }, onDetail = {}, onClose = { closed = true })
            }
        }
        compose.onNodeWithText("블루보틀").assertExists()
        compose.onNodeWithText("−6,000원").assertExists()
        compose.onNodeWithText("1건 더").assertExists()
        compose.onNodeWithText("짐작한 거예요. 맞으면 그대로 두세요").assertExists()
        compose.onNodeWithText("맞아요").assertExists()
        compose.onNodeWithText("현대카드").performClick()
        compose.onNodeWithText("카페·간식").performClick()
        compose.onNodeWithText("이대로 저장").performClick()
        assertEquals(cardB to Category.CAFE, saved)
        compose.onNodeWithContentDescription("확인 창 닫기").performClick()
        assertTrue(closed)
    }

    @Test
    fun `수입은 들어온 곳과 수입 분류, 이체는 보낸 곳·받은 곳`() {
        val accounts = runBlocking { repo.accountsNow() }
        val income = EntryEntity(
            id = 8, epochDay = today.toEpochDay(), amount = 50_000, label = "(주)회사", type = EntryType.INCOME.name,
            source = EntrySource.NOTIFICATION.name, packageName = "bank.app", category = Category.OTHER_INCOME.name, accountId = bank,
        )
        val move = income.copy(id = 9, label = "내 통장끼리 이체", type = EntryType.TRANSFER.name, category = Category.ETC.name, toAccountId = null)
        var saved: Triple<Long?, Long?, Category>? = null
        var shown by androidx.compose.runtime.mutableStateOf(income)
        compose.setContent {
            DonTheme { PayConfirmCard(shown, "신한은행", accounts, emptyList(), 0, onSave = { a, t, c -> saved = Triple(a, t, c) }, onDetail = {}, onClose = {}) }
        }
        compose.onNodeWithText("방금 들어온 돈").assertExists()
        compose.onNodeWithText("+50,000원").assertExists()
        compose.onNodeWithText("어디로 들어왔나요").assertExists()
        compose.onNodeWithText("월급").assertExists()
        shown = move
        compose.onNodeWithText("방금 옮긴 돈").assertExists()
        compose.onNodeWithText("보낸 곳").assertExists()
        compose.onNodeWithText("받은 곳").assertExists()
        compose.onNodeWithText("분류").assertDoesNotExist()
        // 보낸 곳으로 고른 통장은 받은 곳 목록에서 빠진다 (한 번만 보인다)
        compose.onNodeWithText("생활비 통장").assertExists()
    }

    @Test
    fun `질문 카드는 짐작을 맞아요 하거나 다른 걸로 고른다`() {
        val accounts = runBlocking { repo.accountsNow() }
        val q = ReviewItemEntity(
            id = 3, packageName = "bank.app", action = "SPEND", amount = 80_000, label = "김철수", postedAtEpochSecond = epoch(at(9)),
            rawText = "[신한은행]\n이체 출금 80,000원 김철수", reason = "ASK", guess = AskGuess(AskKind.TRANSFER, bank, null).encode(), pattern = "p",
        )
        val answers = mutableListOf<Pair<AskGuess, Boolean>>()
        compose.setContent { DonTheme { PayAskCard(q, "신한은행", accounts, 0, onAnswer = { g, k -> answers += g to k }, onResolve = {}, onClose = {}) } }
        compose.onNodeWithText("어떤 돈인가요?").assertExists()
        compose.onNodeWithText("김철수").assertExists()
        compose.onNodeWithText("−80,000원").assertExists()
        compose.onNodeWithText("맞아요").performClick()
        compose.onNodeWithText("지출").performClick()
        assertEquals(AskKind.TRANSFER, answers[0].first.kind)
        assertEquals(AskKind.SPEND, answers[1].first.kind)
        assertEquals(bank, answers[1].first.from)
        assertTrue(answers[0].second)
    }

    @Test
    fun `설정에서 켜고 끄기·애매할 때만·권한 안내`() {
        compose.setContent { DonTheme { Column { PayConfirmSection() } } }
        compose.onNodeWithText("돈 알림이 오면 바로 확인 창").assertExists()
        compose.onNodeWithText("다른 앱 위에 표시 허용").assertExists()
        compose.onNodeWithText("짐작이 애매할 때만").performClick()
        assertTrue(PayConfirm.onlyUnsure(app))
        compose.onNodeWithContentDescription("돈 알림 확인 창").performClick()
        assertFalse(PayConfirm.on(app))
        compose.onNodeWithText("짐작이 애매할 때만").assertDoesNotExist()
    }
}
