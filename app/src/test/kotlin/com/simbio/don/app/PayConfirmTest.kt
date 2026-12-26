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
import androidx.test.core.app.ApplicationProvider
import com.simbio.don.app.data.AccountEntity
import com.simbio.don.app.data.AccountType
import com.simbio.don.app.data.DonDatabase
import com.simbio.don.app.data.DonRepository
import com.simbio.don.app.data.EntryEntity
import com.simbio.don.app.notify.PayConfirm
import com.simbio.don.app.notify.PayOverlay
import com.simbio.don.app.ui.DonTheme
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

/**
 * 결제하면 바로 확인 (0.54): 결제 알림으로 지출이 적히면 짐작한 결제 수단·분류를 바로 보이고(다른 앱 위 또는 알림),
 * 고른 것은 바꾼 칸만 얹어 배우고, 짐작한 통장을 맞다고 하면 확실하게 둔다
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
    fun `카드 결제가 적히면 확인 알림 — 다른 앱 위에 표시를 안 했을 때`() = runBlocking {
        val last = repo.lastEntryId()
        repo.handleNotification(RawNotification(cardApp, "신한카드 승인", "스타벅스 6,500원 일시불 승인", at(9)))
        val ids = PayConfirm.onRecorded(app, repo, last, cardApp)
        assertEquals(1, ids.size)
        val e = repo.entryNow(ids[0])!!
        assertEquals(6_500L, e.amount)
        assertTrue(PayOverlay.showing.isEmpty())
        val n = notifications().getNotification(PayConfirm.notificationId(e.id))
        assertNotNull("확인 알림이 떠야 한다", n)
        val title = n.extras.getCharSequence(Notification.EXTRA_TITLE).toString()
        val body = n.extras.getCharSequence(Notification.EXTRA_TEXT).toString()
        assertTrue(title, "6,500원" in title && "스타벅스" in title)
        assertTrue(body, "신한카드" in body && "맞나요" in body)
        assertEquals("맞아요", n.actions.single().title.toString())
        // 잠금 화면에는 금액·가게를 안 보인다
        assertEquals(Notification.VISIBILITY_PRIVATE, n.visibility)
        assertFalse(n.publicVersion.extras.getCharSequence(Notification.EXTRA_TITLE).toString().contains("6,500"))

        // 들어온 돈은 안 띄운다
        val last2 = repo.lastEntryId()
        repo.handleNotification(RawNotification("bank.app", "신한은행 입금", "(주)회사 50,000원 입금", at(11)))
        assertTrue(PayConfirm.onRecorded(app, repo, last2, "bank.app").isEmpty())

        // 끄면 안 띄운다
        PayConfirm.setOn(app, false)
        val last3 = repo.lastEntryId()
        repo.handleNotification(RawNotification(cardApp, "신한카드 승인", "GS25 3,000원 승인", at(12)))
        assertTrue(PayConfirm.onRecorded(app, repo, last3, cardApp).isEmpty())
    }

    @Test
    fun `다른 앱 위에 표시를 허용하면 지금 화면 위에 바로 띄우고 알림은 안 보낸다`() = runBlocking {
        ShadowSettings.setCanDrawOverlays(true)
        val id = spend("블루보틀", 6_000, cardA, guess = false, Category.CAFE)
        val ids = PayConfirm.onRecorded(app, repo, id - 1, cardApp)
        assertEquals(listOf(id), ids)
        assertEquals(listOf(id), PayOverlay.showing)
        assertNull(notifications().getNotification(PayConfirm.notificationId(id)))
        // 같은 기록을 또 띄우지 않는다
        assertTrue(PayOverlay.show(app, id))
        assertEquals(listOf(id), PayOverlay.showing)
    }

    @Test
    fun `짐작이 애매할 때만 고르면 확실한 결제는 조용히`() = runBlocking {
        PayConfirm.setOnlyUnsure(app, true)
        val last = repo.lastEntryId()
        val sure = spend("김밥천국", 5_000, cardA, guess = false, Category.FOOD)
        val guessed = spend("편의점", 2_000, cardA, guess = true, Category.LIVING)
        val noName = spend("신한카드 결제", 9_000, cardA, guess = false, Category.ETC, nameUnknown = true)
        val ids = PayConfirm.onRecorded(app, repo, last, cardApp)
        assertEquals(listOf(guessed, noName), ids)
        assertFalse(sure in ids)
        assertTrue(PayConfirm.unsure(repo.entryNow(guessed)!!))
        assertFalse(PayConfirm.unsure(repo.entryNow(sure)!!))
    }

    @Test
    fun `고른 통장·분류는 바꾼 칸만 얹고 배운다`() = runBlocking {
        val id = spend("블루보틀", 6_000, cardA, guess = true, Category.ETC)
        val shown = repo.entryNow(id)!!
        // 창을 띄운 뒤 다른 쪽 알림이 이름을 고쳤다
        DonDatabase.get(app).dao().updateEntry(shown.copy(label = "블루보틀 성수"))
        val saved = PayConfirm.save(app, repo, shown, cardB, Category.CAFE.name)!!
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
        PayConfirm.notify(app, repo.entryNow(id)!!, "신한카드", "신한카드")
        assertNotNull(notifications().getNotification(PayConfirm.notificationId(id)))
        val e = PayConfirm.confirm(app, repo, id)!!
        assertEquals(cardA, e.accountId)
        assertFalse(e.acctGuess)
        assertEquals(Category.SHOPPING.name, e.category)
        assertNull(notifications().getNotification(PayConfirm.notificationId(id)))
        // 그 사이 다른 기록에 합쳐져 없어졌으면 아무것도 안 한다
        assertNull(PayConfirm.confirm(app, repo, 999_999))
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
                PayConfirmCard(e, "신한카드", accounts, listOf(Category.CAFE), waiting = 1, onSave = { a, c -> saved = a to c }, onDetail = {}, onClose = { closed = true })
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
        compose.onNodeWithContentDescription("결제 확인 닫기").performClick()
        assertTrue(closed)
    }

    @Test
    fun `설정에서 켜고 끄기·애매할 때만·권한 안내`() {
        compose.setContent { DonTheme { Column { PayConfirmSection() } } }
        compose.onNodeWithText("결제하면 바로 확인 창").assertExists()
        compose.onNodeWithText("다른 앱 위에 표시 허용").assertExists()
        compose.onNodeWithText("짐작이 애매할 때만").performClick()
        assertTrue(PayConfirm.onlyUnsure(app))
        compose.onNodeWithContentDescription("결제 확인 창").performClick()
        assertFalse(PayConfirm.on(app))
        compose.onNodeWithText("짐작이 애매할 때만").assertDoesNotExist()
    }
}
