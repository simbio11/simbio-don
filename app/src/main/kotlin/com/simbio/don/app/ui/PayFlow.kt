package com.simbio.don.app.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.MotionDurationScale
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.simbio.don.app.data.AccountBalance
import com.simbio.don.app.data.AccountType
import com.simbio.don.app.data.EntryEntity
import com.simbio.don.app.data.WalletStage
import com.simbio.don.app.data.enumOr
import com.simbio.don.app.notify.PayConfirm
import com.simbio.don.app.ui.kit.CategoryIcon
import com.simbio.don.app.ui.kit.Feedback
import com.simbio.don.app.ui.kit.Icon
import com.simbio.don.app.ui.kit.Motion
import com.simbio.don.app.ui.kit.RollingText
import com.simbio.don.app.ui.kit.UiIcon
import com.simbio.don.budget.Category
import com.simbio.don.budget.EntryType
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.LocalDate
import kotlin.math.abs

/** 양 끝 칸 너비 · 띠 높이 · 지갑 그림 높이 */
private val SIDE = 116.dp
private val STRIP = 92.dp
private val ART = 52.dp

/** 88dp에 맞춘 지갑 그림을 [ART]에 */
private const val ZOOM = 0.6f
private const val WAIT_MS = 450L
private const val FLY_MS = 850

/** 지갑이 달라진 게 눈에 보일 만큼 */
private const val STEP = 0.2f

private object FullScale : MotionDurationScale {
    override val scaleFactor: Float get() = 1f
}

/**
 * 확인 창의 돈 흐름: 지갑에서 돈이 빠져나가(들어와) 가벼워지는 모습. 통장 칩을 바꾸면 그 지갑에서 다시.
 * [stored]는 적힌 기록, [chosen]은 창에서 지금 고른 모습. [hideBalance]면 숫자 없이 모양만 (앱 잠금).
 */
@Composable
internal fun PayFlow(stored: EntryEntity, chosen: EntryEntity, balances: List<AccountBalance>, hideBalance: Boolean) {
    val view = LocalView.current
    val type = enumOr(chosen.type, EntryType.SPEND)
    val income = type == EntryType.INCOME || type == EntryType.REFUND
    val move = type == EntryType.TRANSFER
    val byId = balances.associateBy { it.account.id }
    val from = if (income) null else byId[chosen.accountId]
    val to = when {
        income -> byId[chosen.accountId]
        move -> byId[chosen.toAccountId]
        else -> null
    }
    val counted = stored.id != PayConfirm.TEST_ID && stored.epochDay <= LocalDate.now().toEpochDay()
    val scale = balances.maxOfOrNull { abs(it.balance) } ?: 0L

    val motion = listOf(stored.id, chosen.accountId, chosen.toAccountId)
    val still = Motion.reduced || (from == null && to == null)
    // 0 떠나기 전 · 1 날아가는 중 · 2 닿음
    var phase by remember(motion) { mutableIntStateOf(if (still) 2 else 0) }
    val flight = remember { Animatable(0f) }
    val kickFrom = remember { Animatable(0f) }
    val kickTo = remember { Animatable(0f) }
    LaunchedEffect(motion) {
        if (still) return@LaunchedEffect
        // 창은 앱 화면 밖에서 뜬다: 폰 애니메이션을 꺼도 '이 앱에서는 화면 효과 보이기'면 날아가게
        withContext(FullScale) {
            flight.snapTo(0f)
            delay(WAIT_MS)
            phase = 1
            if (from != null) launch { bump(kickFrom, -10f) }
            flight.animateTo(1f, tween(FLY_MS, easing = LinearEasing))
            phase = 2
            if (to != null) launch { bump(kickTo, 8f) }
            Feedback.tap(view)
        }
    }

    @Composable
    fun Wallet(b: AccountBalance, gone: Boolean, kick: Float) = key(b.account.id) {
        val (before, after) = WalletStage.beforeAfter(b, stored, chosen, counted)
        val (full, light) = fills(b, before, after, scale, hideBalance)
        WalletNode(b, if (gone) after else before, if (gone) light else full, kick, hideBalance)
    }

    val guide = DonColors.InkMuted.copy(alpha = 0.45f)
    Box(Modifier.fillMaxWidth().height(STRIP)) {
        if (from != null || to != null) {
            // 어느 쪽에서 어느 쪽으로 가는지 (움직임이 끝나도 남는다)
            Canvas(Modifier.matchParentSize()) {
                val a = Offset((SIDE - 16.dp).toPx(), 28.dp.toPx())
                val b = Offset(size.width - (SIDE - 16.dp).toPx(), 28.dp.toPx())
                val path = Path().apply {
                    moveTo(a.x, a.y)
                    quadraticTo(size.width / 2, 6.dp.toPx(), b.x, b.y)
                }
                drawPath(path, guide, style = Stroke(1.5f.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(4.dp.toPx(), 4.dp.toPx()))))
                drawLine(guide, b, b + Offset(-7.dp.toPx(), -1.dp.toPx()), 1.5f.dp.toPx())
                drawLine(guide, b, b + Offset(-3.dp.toPx(), -7.dp.toPx()), 1.5f.dp.toPx())
            }
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            when {
                income -> OutsideNode(if (type == EntryType.REFUND) "환불" else "들어온 돈") {
                    Box(Modifier.size(40.dp).clip(CircleShape).background(DonColors.SurfaceAlt), contentAlignment = Alignment.Center) {
                        Icon(UiIcon.CASH, 22.dp, DonColors.Income)
                    }
                }
                from != null -> Wallet(from, phase >= 1, kickFrom.value)
                else -> UnknownNode(if (move) "앱에 없음" else "골라 주세요")
            }
            when {
                to != null -> Wallet(to, phase >= 2, kickTo.value)
                income -> UnknownNode("골라 주세요")
                move -> UnknownNode("앱에 없음")
                else -> OutsideNode("쓴 곳") { CategoryIcon(Category.of(chosen.category), 40.dp) }
            }
        }
        if (phase == 1) {
            Canvas(Modifier.matchParentSize()) {
                val src = Offset((SIDE / 2).toPx(), (if (from != null) 18.dp else 26.dp).toPx())
                val dst = Offset(size.width - (SIDE / 2).toPx(), (if (to != null) 18.dp else 26.dp).toPx())
                flying(chosen.amount, flight.value, src, Offset(size.width / 2, -14.dp.toPx()), dst, debt = from?.type == AccountType.CARD)
            }
        }
    }
}

/**
 * 지갑이 (앞 → 뒤) 얼마나 찬 모습인지. 카드는 갚을 돈(청구서)만큼 찬다. 적은 돈도 달라진 게 보이게 [STEP]만큼은 벌린다.
 * 숫자를 가릴 땐 크기로도 짐작 못 하게 늘 같은 두 모양
 */
private fun fills(b: AccountBalance, before: Long, after: Long, scale: Long, hidden: Boolean): Pair<Float, Float> {
    fun weight(v: Long) = if (b.type == AccountType.CARD) maxOf(0L, -v) else v
    val down = weight(after) < weight(before)
    if (weight(after) == weight(before)) {
        val f = if (hidden) 0.6f else WalletStage.fill(weight(before), scale)
        return f to f
    }
    if (hidden) return if (down) 0.75f to 0.45f else 0.45f to 0.75f
    var x = WalletStage.fill(weight(before), scale)
    var y = WalletStage.fill(weight(after), maxOf(scale, abs(after)))
    if (down && x - y < STEP) {
        x = maxOf(x, y + STEP).coerceAtMost(1f)
        y = (x - STEP).coerceAtLeast(0f)
    }
    if (!down && y - x < STEP) {
        y = maxOf(y, x + STEP).coerceAtMost(1f)
        x = (y - STEP).coerceAtLeast(0f)
    }
    return x to y
}

@Composable
private fun WalletNode(b: AccountBalance, balance: Long, fill: Float, kick: Float, hideBalance: Boolean) {
    val debt = b.type == AccountType.CARD && balance < 0
    val full by animateFloatAsState(fill, spring(dampingRatio = 0.6f, stiffness = 200f), label = "payFill")
    val said = "지갑 ${b.account.name}" + if (hideBalance) "" else " ${balanceText(b.copy(balance = balance))}"
    Column(Modifier.width(SIDE).clearAndSetSemantics { contentDescription = said }, horizontalAlignment = Alignment.CenterHorizontally) {
        WalletArt(b.type, full, kick, Modifier.fillMaxWidth().height(ART), zoom = ZOOM)
        Text(b.account.name, fontSize = 12.sp, color = DonColors.InkSoft, maxLines = 1, overflow = TextOverflow.Ellipsis)
        if (!hideBalance) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (debt) Text("갚을 돈 ", fontSize = 10.sp, color = DonColors.InkMuted)
                RollingText(
                    if (debt) won(-balance) else (if (balance < 0) "−" else "") + won(abs(balance)),
                    14.sp,
                    if (balance < 0) DonColors.Expense else DonColors.Ink,
                )
            }
        }
    }
}

@Composable
private fun OutsideNode(label: String, icon: @Composable () -> Unit) {
    Column(Modifier.width(SIDE).clearAndSetSemantics { contentDescription = label }, horizontalAlignment = Alignment.CenterHorizontally) {
        Box(Modifier.height(ART), contentAlignment = Alignment.Center) { icon() }
        Text(label, fontSize = 12.sp, color = DonColors.InkMuted, maxLines = 1)
    }
}

/** 아직 어느 지갑인지 모르는 자리: 점선 지갑 */
@Composable
private fun UnknownNode(label: String) {
    val line = DonColors.InkMuted
    Column(Modifier.width(SIDE).clearAndSetSemantics { contentDescription = "지갑 $label" }, horizontalAlignment = Alignment.CenterHorizontally) {
        Box(Modifier.width(58.dp).height(ART), contentAlignment = Alignment.Center) {
            Canvas(Modifier.width(58.dp).height(34.dp)) {
                drawRoundRect(
                    line,
                    size = Size(size.width, size.height),
                    cornerRadius = CornerRadius(8.dp.toPx()),
                    style = Stroke(1.2f.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(4.dp.toPx(), 4.dp.toPx()))),
                )
            }
            Text("?", fontSize = 16.sp, fontWeight = FontWeight.Bold, color = DonColors.InkMuted)
        }
        Text(label, fontSize = 12.sp, color = DonColors.InkMuted, maxLines = 1)
    }
}
