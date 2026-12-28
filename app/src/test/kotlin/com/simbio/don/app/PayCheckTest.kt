package com.simbio.don.app

import android.Manifest
import android.app.Application
import android.app.KeyguardManager
import android.app.NotificationManager
import android.content.Intent
import android.os.Looper
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.core.app.ApplicationProvider
import com.simbio.don.app.data.AccountEntity
import com.simbio.don.app.data.AccountType
import com.simbio.don.app.data.DonDatabase
import com.simbio.don.app.data.DonRepository
import com.simbio.don.app.data.EntryEntity
import com.simbio.don.app.notify.PayConfirm
import com.simbio.don.app.notify.PayLog
import com.simbio.don.app.notify.PayOverlay
import com.simbio.don.app.ui.DonTheme
import com.simbio.don.app.ui.PayCheckScreen
import com.simbio.don.app.ui.PayStatus
import com.simbio.don.budget.Category
import com.simbio.don.budget.EntrySource
import com.simbio.don.budget.EntryType
import com.simbio.don.budget.FixedExpense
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
 * 결제하면 창이 뜨는 길 (0.56): 화면 위 창이 실제로 그려지는지, 잠겨 있으면 풀 때 뜨는지, 시험 창·점검 화면·점검 기록.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "ko-rKR-w400dp-h880dp-xhdpi")
class PayCheckTest {
    @get:Rule val compose = createComposeRule()

    private val app: Application get() = ApplicationProvider.getApplicationContext()
    private lateinit var repo: DonRepository
    private val today = LocalDate.of(2026, 10, 27)
    private var card = 0L

    @Before
    fun setUp() = runBlocking {
        DonDatabase.inMemoryForTests = true
        DonRepository.resetForTests()
        app.getSharedPreferences("pay_confirm", 0).edit().clear().commit()
        app.getSharedPreferences("ai_judge", 0).edit().clear().commit()
        PayLog.clear(app)
        shadowOf(app).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
        ShadowSettings.setCanDrawOverlays(false)
        PayOverlay.closeAll(app)
        PayConfirm.resetDeferred(app)
        repo = DonRepository.get(app)
        repo.completeOnboarding(3_300_000, 25, listOf(FixedExpense("월세", 1_000_000)), 300_000, DayOfWeek.MONDAY, LocalDate.of(2026, 10, 23))
        card = repo.saveAccount(AccountEntity(name = "신한카드", type = AccountType.CARD.name, opening = 0, sortOrder = 0))
    }

    @After
    fun tearDown() {
        PayOverlay.closeAll(app)
        PayConfirm.resetDeferred(app)
        ShadowSettings.setCanDrawOverlays(false)
        DonRepository.resetForTests()
    }

    private fun note(k: PayConfirm.Key) = shadowOf(app.getSystemService(NotificationManager::class.java)).getNotification(PayConfirm.notificationId(k))

    private suspend fun spend(label: String): Long = DonDatabase.get(app).dao().insertEntry(
        EntryEntity(
            epochDay = today.toEpochDay(), amount = 6_000, label = label, type = EntryType.SPEND.name,
            source = EntrySource.NOTIFICATION.name, category = Category.CAFE.name, accountId = card, acctGuess = true,
        ),
    )

    @Test
    fun `화면 위 창이 실제로 그려지고 닫힌다`() {
        ShadowSettings.setCanDrawOverlays(true)
        compose.setContent {}
        val id = runBlocking { spend("블루보틀") }
        compose.runOnUiThread { assertTrue(PayOverlay.show(app, PayConfirm.Key(false, id))) }
        compose.waitUntil(10_000) { compose.onAllNodesWithText("블루보틀").fetchSemanticsNodes(atLeastOneRootRequired = false).isNotEmpty() }
        compose.onNodeWithText("−6,000원").assertExists()
        compose.onNodeWithContentDescription("확인 창 닫기").performClick()
        compose.waitUntil(5_000) { PayOverlay.showing.isEmpty() }
    }

    @Test
    fun `시험 창은 예시를 보여 주고 아무것도 적지 않는다`() {
        ShadowSettings.setCanDrawOverlays(true)
        compose.setContent {}
        compose.runOnUiThread { assertEquals(PayConfirm.Shown.WINDOW, runBlocking { PayConfirm.test(app, repo) }) }
        compose.waitUntil(10_000) {
            compose.onAllNodesWithText("창 시험 (적지 않아요)").fetchSemanticsNodes(atLeastOneRootRequired = false).isNotEmpty()
        }
        compose.onNodeWithText("맞아요").performClick()
        compose.waitUntil(5_000) { PayOverlay.showing.isEmpty() }
        runBlocking { assertTrue(repo.allEntriesNow().isEmpty()) }
    }

    @Test
    fun `시험 창을 못 띄우면 알림, 알림도 못 보내면 막혔다고 한다`() = runBlocking {
        assertEquals(PayConfirm.Shown.NOTICE, PayConfirm.test(app, repo))
        assertNotNull(note(PayConfirm.TEST))
        PayConfirm.confirm(app, repo, PayConfirm.TEST)
        assertNull(note(PayConfirm.TEST))
        assertTrue(repo.allEntriesNow().isEmpty())
        shadowOf(app).denyPermissions(Manifest.permission.POST_NOTIFICATIONS)
        assertEquals(PayConfirm.Shown.BLOCKED, PayConfirm.test(app, repo))
    }

    @Test
    fun `잠겨 있으면 알림으로 알리고, 잠금을 풀면 창을 띄운다`() = runBlocking {
        ShadowSettings.setCanDrawOverlays(true)
        val keyguard = shadowOf(app.getSystemService(KeyguardManager::class.java))
        keyguard.setKeyguardLocked(true)
        val was = PayConfirm.before(repo, today)
        val id = spend("블루보틀")
        val key = PayConfirm.Key(false, id)
        val shown = mutableListOf<PayConfirm.Shown>()
        PayConfirm.onRecorded(app, repo, was, LocalDateTime.of(2026, 10, 27, 9, 0), shown)
        assertEquals(listOf(PayConfirm.Shown.LATER), shown)
        assertTrue(PayOverlay.showing.isEmpty())
        assertNotNull(note(key))
        // 아직 잠겨 있으면 그대로
        PayConfirm.showDeferred(app)
        assertTrue(PayOverlay.showing.isEmpty())
        keyguard.setKeyguardLocked(false)
        app.sendBroadcast(Intent(Intent.ACTION_USER_PRESENT))
        shadowOf(Looper.getMainLooper()).idle()
        assertEquals(listOf(key), PayOverlay.showing)
        assertNull(note(key))
    }

    @Test
    fun `점검 기록은 새 것부터 20개, 한 일을 알기 쉽게`() {
        (1..25).forEach { PayLog.add(app, PayLog.Item(it.toLong(), "토스", it * 100L, "적었어요", true)) }
        val list = PayLog.list(app)
        assertEquals(20, list.size)
        assertEquals(25L, list.first().at)
        assertEquals(2_500L, list.first().amount)
        val window = PayConfirm.Recorded(listOf(PayConfirm.Shown.WINDOW), added = true)
        assertEquals("화면에 창을 띄웠어요" to true, PayLog.result(window, money = true, on = true))
        assertFalse(PayLog.result(PayConfirm.Recorded(listOf(PayConfirm.Shown.NOTICE), true), true, true).second)
        assertFalse(PayLog.result(PayConfirm.Recorded(listOf(PayConfirm.Shown.BLOCKED), true), true, true).second)
        assertEquals("적었어요 (확인 창 꺼 둠)", PayLog.result(PayConfirm.Recorded(emptyList(), true), true, on = false).first)
        assertEquals("돈 알림이 아니라고 봤어요", PayLog.result(PayConfirm.Recorded(emptyList(), false), money = false, on = true).first)
    }

    @Test
    fun `점검 화면은 막힌 곳과 켜는 법을 보인다`() {
        var overlay = false
        var tried = false
        var watch: String? = null
        compose.setContent {
            DonTheme {
                PayCheckScreen(
                    status = PayStatus(listener = true, connected = true, notify = true, overlay = false, battery = true),
                    watched = listOf("토스"),
                    unread = listOf("com.example.card" to "삼성카드"),
                    log = listOf(PayLog.Item(0, "토스", 4_500, "알림으로만 알렸어요", false)),
                    test = null,
                    onBack = {}, onListener = {}, onReconnect = {}, onNotify = {},
                    onOverlay = { overlay = true }, onAppInfo = {}, onBattery = {}, onPopupOn = {},
                    onTest = { tried = true }, onWatch = { watch = it },
                )
            }
        }
        compose.onNodeWithText("앱 정보 열기").assertExists()
        compose.onNodeWithText("켜기").performScrollTo().performClick()
        compose.onNodeWithText("창 띄워 보기").performScrollTo().performClick()
        compose.onNodeWithText("읽기").performScrollTo().performClick()
        compose.onNodeWithText("알림으로만 알렸어요").assertExists()
        assertTrue(overlay)
        assertTrue(tried)
        assertEquals("com.example.card", watch)
        assertTrue(PayStatus(listener = true, overlay = false).popupBlocked)
        assertFalse(PayStatus(listener = true).popupBlocked)
    }
}
