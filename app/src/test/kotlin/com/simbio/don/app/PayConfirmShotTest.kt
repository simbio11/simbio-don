package com.simbio.don.app

import android.graphics.Bitmap
import android.graphics.Canvas
import androidx.activity.ComponentActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.test.core.app.ApplicationProvider
import com.simbio.don.app.data.AccountBalance
import com.simbio.don.app.data.AccountEntity
import com.simbio.don.app.data.AccountType
import com.simbio.don.app.data.AskGuess
import com.simbio.don.app.data.AskKind
import com.simbio.don.app.data.EntryEntity
import com.simbio.don.app.data.ReviewItemEntity
import com.simbio.don.app.ui.DonColors
import com.simbio.don.app.ui.DonPalette
import com.simbio.don.app.ui.DonTheme
import com.simbio.don.app.ui.PayAskCard
import com.simbio.don.app.ui.PayConfirmCard
import com.simbio.don.app.ui.PayConfirmSection
import com.simbio.don.app.ui.kit.card
import com.simbio.don.budget.Category
import com.simbio.don.budget.EntrySource
import com.simbio.don.budget.EntryType
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

/**
 * 결제 확인 창이 실제로 어떻게 그려지는지 그림으로 남긴다 (0.54).
 * `-Pscreenshots`로 돌리면 app/build/screenshots/p*.png — CI의 'widget-screenshots'에서 내려받기. 그냥 돌리면 보이는 것만 확인
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "ko-rKR-w400dp-h880dp-xhdpi")
class PayConfirmShotTest {
    @get:Rule val rule = createAndroidComposeRule<ComponentActivity>()

    private val accounts = listOf(
        AccountEntity(id = 1, name = "생활비 통장", type = AccountType.BANK.name, opening = 0, sortOrder = 0),
        AccountEntity(id = 2, name = "신한카드", type = AccountType.CARD.name, opening = 0, sortOrder = 1),
        AccountEntity(id = 3, name = "현대카드", type = AccountType.CARD.name, opening = 0, sortOrder = 2),
        AccountEntity(id = 4, name = "현금", type = AccountType.CASH.name, opening = 0, sortOrder = 3),
    )
    private val balances = listOf(
        AccountBalance(accounts[0], 531_500), AccountBalance(accounts[1], -18_500), AccountBalance(accounts[2], -240_000), AccountBalance(accounts[3], 42_000),
    )
    private val frequent = listOf(Category.CAFE, Category.FOOD, Category.DELIVERY, Category.LIVING)

    private fun entry(id: Long, label: String, amount: Long, account: Long?, guess: Boolean, category: Category, nameUnknown: Boolean = false) =
        EntryEntity(
            id = id, epochDay = 0, amount = amount, label = label, type = EntryType.SPEND.name, source = EntrySource.NOTIFICATION.name,
            packageName = "com.shcard.smartpay", category = category.name, accountId = account, acctGuess = guess, nameUnknown = nameUnknown,
            minuteOfDay = 12 * 60 + 34,
        )

    private val sure = entry(1, "스타벅스 강남점", 6_500, 2, guess = false, Category.CAFE)
    private val guessed = entry(2, "올리브영", 12_000, 2, guess = true, Category.SHOPPING)
    private val unknown = entry(3, "신한카드 결제", 9_000, null, guess = false, Category.ETC, nameUnknown = true)

    private var scene by mutableIntStateOf(0)

    @Before
    fun setUp() {
        val app = ApplicationProvider.getApplicationContext<android.app.Application>()
        app.getSharedPreferences("pay_confirm", 0).edit().clear().commit()
        // 알림 권한은 켜 둔 보통 모습으로
        org.robolectric.Shadows.shadowOf(app).grantPermissions(android.Manifest.permission.POST_NOTIFICATIONS)
        DonColors.palette = DonPalette.Light
    }

    @After
    fun tearDown() {
        DonColors.palette = DonPalette.Light
    }

    private fun shot(name: String) {
        // 돈이 날아가 닿은 뒤의 모습
        rule.mainClock.advanceTimeBy(2_500)
        rule.waitForIdle()
        val dir = System.getProperty("screenshotDir") ?: return
        // captureToImage()는 Robolectric에서 멈추므로 창을 직접 그린다
        val bmp = rule.runOnUiThread {
            val view = rule.activity.window.decorView
            Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888).also { view.draw(Canvas(it)) }
        }
        File(dir).apply { mkdirs() }.resolve("$name.png").outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    /** 결제할 때 쓰던 다른 앱 (아무 앱) — 그 위 아래쪽에 카드가 뜬다 */
    @Composable
    private fun OtherApp(dim: Boolean = false, content: @Composable () -> Unit) {
        Box(Modifier.fillMaxSize().background(Color(0xFFE9EDF2))) {
            Column(Modifier.fillMaxWidth().padding(20.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                Text("다른 앱을 쓰는 중 (예: 지도·메신저)", fontSize = 14.sp, fontWeight = FontWeight.Bold, color = Color(0xFF6B7684))
                repeat(6) { i ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.size(40.dp).clip(CircleShape).background(Color(0xFFC9D1DB)))
                        Spacer(Modifier.width(12.dp))
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Box(Modifier.width((120 + i * 17 % 90).dp).height(12.dp).clip(RoundedCornerShape(6.dp)).background(Color(0xFFC9D1DB)))
                            Box(Modifier.width((200 - i * 23 % 70).dp).height(10.dp).clip(RoundedCornerShape(5.dp)).background(Color(0xFFD8DEE6)))
                        }
                    }
                }
            }
            if (dim) Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.45f)))
            Box(Modifier.align(Alignment.BottomCenter).fillMaxWidth().padding(start = 10.dp, end = 10.dp, top = 6.dp, bottom = 14.dp)) { content() }
        }
    }

    @Composable
    private fun Card(e: EntryEntity, waiting: Int = 0) =
        PayConfirmCard(
            e, "신한카드", accounts, frequent, waiting, onSave = { _, _, _ -> }, onDetail = {}, onClose = {},
            modifier = Modifier.heightIn(max = 620.dp), balances = balances,
        )

    private val income = entry(4, "(주)회사", 2_500_000, 1, guess = false, Category.SALARY).copy(type = EntryType.INCOME.name)
    private val moved = entry(5, "내 통장끼리 이체", 300_000, 1, guess = false, Category.ETC).copy(type = EntryType.TRANSFER.name, memo = "홍길동")
    private val asked = ReviewItemEntity(
        id = 6, packageName = "bank.app", action = "SPEND", amount = 80_000, label = "김철수", postedAtEpochSecond = 1_793_000_000,
        rawText = "", reason = "ASK", guess = AskGuess(AskKind.TRANSFER, 1, null, why = "받는 은행이 '생활비 통장'과 같아요").encode(), pattern = "p",
    )

    @Test
    fun `결제 확인 창 그림`() {
        rule.setContent {
            DonTheme {
                when (scene) {
                    0 -> OtherApp { Card(sure) }
                    1 -> OtherApp { Card(guessed, waiting = 1) }
                    2 -> OtherApp { Card(unknown) }
                    3 -> OtherApp(dim = true) { Card(sure) }
                    5 -> OtherApp { Card(income) }
                    6 -> OtherApp { Card(moved) }
                    7 -> OtherApp { PayAskCard(asked, "신한은행", accounts, 0, onAnswer = { _, _ -> }, onResolve = {}, onClose = {}, modifier = Modifier.heightIn(max = 560.dp)) }
                    else -> Box(Modifier.fillMaxSize().background(DonColors.Bg).padding(16.dp)) {
                        Column(Modifier.fillMaxWidth().card().padding(horizontal = 16.dp, vertical = 14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            Text("알림·위젯", fontWeight = FontWeight.Bold, fontSize = 15.sp, color = DonColors.Ink)
                            PayConfirmSection()
                        }
                    }
                }
            }
        }
        // ① 확실한 결제: 맞아요
        rule.onNodeWithText("스타벅스 강남점").assertExists()
        rule.onNodeWithText("맞아요").assertExists()
        shot("p1_pay_confirm")

        // ② 통장을 짐작한 결제 + 뒤에 한 건 더
        scene = 1
        rule.onNodeWithText("짐작한 거예요. 맞으면 그대로 두세요").assertExists()
        rule.onNodeWithText("1건 더").assertExists()
        shot("p2_pay_confirm_guess")

        // ③ 다른 카드·분류로 바꾸면 '이대로 저장'
        rule.onNodeWithText("현대카드").performClick()
        rule.onNodeWithText("카페·간식").performClick()
        rule.onNodeWithText("이대로 저장").assertExists()
        shot("p3_pay_confirm_changed")

        // ④ 가게 이름·결제 수단을 모르는 결제
        scene = 2
        rule.onNodeWithText("가게 이름을 몰라요").assertExists()
        shot("p4_pay_confirm_unknown")

        // ⑤ 어두운 화면
        scene = 0
        DonColors.palette = DonPalette.of(true)
        shot("p5_pay_confirm_dark")
        DonColors.palette = DonPalette.Light

        // ⑥ 알림을 눌러 연 창 (뒤가 어두워진다)
        scene = 3
        shot("p6_pay_confirm_from_notification")

        // ⑦ 설정 칸
        scene = 4
        rule.onNodeWithText("돈 알림이 오면 바로 확인 창").assertExists()
        rule.onNodeWithText("다른 앱 위에 표시 허용").assertExists()
        shot("p7_pay_confirm_settings")

        // ⑧ 들어온 돈 ⑨ 옮긴 돈 ⑩ 비서 질문
        scene = 5
        rule.onNodeWithText("방금 들어온 돈").assertExists()
        shot("p8_pay_confirm_income")
        scene = 6
        rule.onNodeWithText("방금 옮긴 돈").assertExists()
        shot("p9_pay_confirm_transfer")
        scene = 7
        rule.onNodeWithText("어떤 돈인가요?").assertExists()
        shot("p10_pay_confirm_ask")
    }
}
