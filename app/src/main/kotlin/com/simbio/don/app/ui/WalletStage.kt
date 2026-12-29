package com.simbio.don.app.ui

import android.content.Context
import android.view.View
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.AnimationVector1D
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.simbio.don.app.data.AccountBalance
import com.simbio.don.app.data.AccountEntity
import com.simbio.don.app.data.AccountType
import com.simbio.don.app.data.EntryEntity
import com.simbio.don.app.data.StageMove
import com.simbio.don.app.data.WalletStage
import com.simbio.don.app.ui.kit.Feedback
import com.simbio.don.app.ui.kit.Motion
import com.simbio.don.app.ui.kit.RollingText
import com.simbio.don.app.ui.kit.SmallButton
import com.simbio.don.app.ui.kit.card
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.time.LocalDate
import kotlin.math.ceil
import kotlin.math.min
import kotlin.math.sin

/** 지갑 화면에서 마지막으로 본 기록 (열 때 새 움직임만 보여 주려고) */
object WalletSeen {
    private fun prefs(c: Context) = c.getSharedPreferences("wallet_stage", Context.MODE_PRIVATE)
    fun get(c: Context): Long? = prefs(c).getLong("seen", -1L).takeIf { it >= 0 }
    fun set(c: Context, id: Long) = prefs(c).edit().putLong("seen", id).apply()
}

private const val FLY_MS = 900
private const val PAUSE_MS = 350L
private const val START_MS = 500L

/** 한 번 보여 주는 움직임 묶음과 어디까지 갔는지 */
private class Show(val list: List<StageMove>) {
    private val still = Motion.reduced
    var departed by mutableIntStateOf(if (still) list.size else 0)
    var arrived by mutableIntStateOf(if (still) list.size else 0)
    var active by mutableIntStateOf(-1)
    var running by mutableStateOf(!still && list.isNotEmpty())

    fun finish() {
        departed = list.size
        arrived = list.size
        active = -1
        running = false
    }
}

private val EDGE = 40.dp
private val CELL = 152.dp
private val ART = 88.dp
/** 칸 위에서 지갑 입구까지 */
private val MOUTH = 34.dp

private val Paper = Color(0xFFE8EFDA)
private val PaperEdge = Color(0xFF6F8B4E)
private val Coin = Color(0xFFE3BE4F)
private val CoinEdge = Color(0xFF9A7418)
private val Slip = Color(0xFFF8E3DF)
private val SlipEdge = Color(0xFFB3362C)

/**
 * 내 지갑: 통장·카드가 지갑으로 모여 있고, 돈이 지갑에서 지갑으로(또는 바깥으로) 날아간다.
 * 돈이 나간 지갑은 지폐가 줄고 살짝 떠오르고, 들어온 지갑은 두둑해져 내려앉는다.
 * 새로 생긴 기록은 열자마자 보여 주고, "이번 달 다시 보기"로 다시 볼 수 있다.
 */
@Composable
fun WalletStageCard(
    balances: List<AccountBalance>,
    entries: List<EntryEntity>,
    today: LocalDate,
    onOpen: (AccountEntity) -> Unit,
    modifier: Modifier = Modifier,
) {
    if (balances.isEmpty()) return
    val context = LocalContext.current
    val view = LocalView.current
    val ids = balances.map { it.account.id }.toSet()
    val names = balances.associate { it.account.id to it.account.name }
    val now = balances.associate { it.account.id to it.balance }
    val checked = balances.mapNotNull { b -> b.checkedAt?.let { b.account.id to it.toEpochDay() } }.toMap()
    val cards = balances.filter { it.type == AccountType.CARD }.map { it.account.id }.toSet()
    val moves = remember(entries, ids, today) { WalletStage.moves(entries, ids, today) }
    val month = remember(moves) { WalletStage.thisMonth(moves, today) }

    // 그리기 전에 정해야 잔액이 지금 값으로 한 번 번쩍였다가 되돌아가지 않는다
    val newest = moves.maxOfOrNull { it.id }
    val arrivedNew = remember(newest, ids) { Show(WalletStage.fresh(moves, WalletSeen.get(context), today)) }
    var replay by remember(arrivedNew) { mutableStateOf<Show?>(null) }
    val show = replay ?: arrivedNew

    val flight = remember { Animatable(0f) }
    val kicks = remember { HashMap<Long, Animatable<Float, AnimationVector1D>>() }
    fun kick(id: Long) = kicks.getOrPut(id) { Animatable(0f) }

    LaunchedEffect(show) {
        if (show.list.isEmpty()) return@LaunchedEffect
        WalletSeen.set(context, maxOf(show.list.maxOf { it.id }, WalletSeen.get(context) ?: 0L))
        if (!show.running) return@LaunchedEffect
        delay(START_MS)
        for ((i, m) in show.list.withIndex()) {
            if (!show.running) break
            flight.snapTo(0f)
            show.active = i
            show.departed = i + 1
            // 돈이 빠지면 가벼워져 위로 튄다
            m.from?.let { id -> launch { bump(kick(id), -12f) } }
            flight.animateTo(1f, tween(FLY_MS, easing = LinearEasing))
            if (!show.running) break
            show.arrived = i + 1
            // 돈이 닿으면 묵직하게 내려앉는다
            m.to?.let { id -> launch { bump(kick(id), 9f) } }
            land(view)
            delay(PAUSE_MS)
        }
        show.finish()
    }

    // 도중에는 아직 안 떠난·안 닿은 돈을 뺀 잔액
    val shown = WalletStage.during(now, show.list, show.departed, show.arrived, checked)
    val scale = WalletStage.peak(now, show.list, checked)
    val active = show.list.getOrNull(show.active)

    Column(modifier.fillMaxWidth().card().padding(horizontal = 8.dp, vertical = 12.dp)) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("내 지갑", fontSize = 15.sp, fontWeight = FontWeight.Bold, color = DonColors.Ink, modifier = Modifier.weight(1f))
            if (show.running) {
                SmallButton(onClick = { show.finish() }, containerColor = DonColors.SurfaceAlt, contentColor = DonColors.InkSoft) { Text("건너뛰기") }
            } else if (month.isNotEmpty() && !Motion.reduced) {
                SmallButton(onClick = { replay = Show(month.takeLast(12)) }) { Text("이번 달 다시 보기") }
            }
        }
        BoxWithConstraints(Modifier.fillMaxWidth()) {
            val width = maxWidth
            val n = balances.size
            val cols = if (n <= 4) 2 else 3
            val rows = (n + cols - 1) / cols
            val cellW = width / cols
            val height = EDGE + CELL * rows + EDGE
            // 마지막 줄은 가운데로
            fun origin(i: Int): Pair<Dp, Dp> {
                val row = i / cols
                val inRow = if (row == rows - 1) n - row * cols else cols
                return cellW * ((cols - inRow) / 2f) + cellW * (i % cols) to EDGE + CELL * row
            }
            fun mouth(id: Long): Pair<Dp, Dp> {
                val (x, y) = origin(balances.indexOfFirst { it.account.id == id })
                return x + cellW / 2 to y + MOUTH
            }
            val top = width / 2 to EDGE / 2
            val bottom = width / 2 to height - EDGE / 2

            Box(Modifier.width(width).height(height)) {
                OutsideChip("들어온 돈", active != null && active.from == null, DonColors.Income, Modifier.align(Alignment.TopCenter).padding(top = 6.dp))
                balances.forEachIndexed { i, b ->
                    val id = b.account.id
                    val (x, y) = origin(i)
                    val balance = shown.getValue(id)
                    val debt = if (b.type == AccountType.CARD) maxOf(0L, -balance) else 0L
                    val monthChange = month.sumOf { WalletStage.effect(it, id, checked[id]) } -
                        (now.getValue(id) - balance)
                    WalletCell(
                        b = b,
                        balance = balance,
                        fill = WalletStage.fill(if (b.type == AccountType.CARD) debt else balance, scale),
                        monthChange = monthChange,
                        kick = kick(id).value,
                        onOpen = { onOpen(b.account) },
                        modifier = Modifier.offset(x, y).size(cellW, CELL),
                    )
                }
                OutsideChip("쓴 곳", active != null && active.to == null, DonColors.Expense, Modifier.align(Alignment.BottomCenter).padding(bottom = 6.dp))

                if (active != null) {
                    val src = active.from?.let(::mouth) ?: top
                    val dst = active.to?.let(::mouth) ?: bottom
                    Canvas(Modifier.matchParentSize()) {
                        val a = Offset(src.first.toPx(), src.second.toPx())
                        val b = Offset(dst.first.toPx(), dst.second.toPx())
                        val control = when {
                            // 바깥에서 떨어져 들어온다
                            active.from == null -> Offset(b.x, a.y)
                            // 튀어올랐다가 아래로 빠진다
                            active.to == null -> Offset((a.x + b.x) / 2, a.y - 70.dp.toPx())
                            // 지갑에서 지갑으로 크게 넘어간다
                            else -> Offset((a.x + b.x) / 2, min(a.y, b.y) - 64.dp.toPx())
                        }
                        flying(active.amount, flight.value, a, control, b, debt = active.from != null && active.from in cards)
                    }
                    // 지갑 위로 떠오르는 금액
                    val p = flight.value
                    active.from?.let { id ->
                        if (p < 0.6f) Floating("−${won(active.amount)}", DonColors.Expense, src, p / 0.6f)
                    }
                    active.to?.let { id ->
                        if (p > 0.6f) Floating("+${won(active.amount)}", DonColors.Income, dst, (p - 0.6f) / 0.4f)
                    }
                }
            }
        }
        Text(
            when {
                active != null -> describe(active, names, today)
                Motion.reduced && moves.isNotEmpty() -> "폰 애니메이션이 꺼져 있어 움직임은 생략해요. 설정에서 '이 앱에서는 화면 효과 보이기'를 켜면 보여요."
                else -> summary(month)
            },
            fontSize = 12.sp,
            color = if (active != null) DonColors.Ink else DonColors.InkMuted,
            fontWeight = if (active != null) FontWeight.Bold else FontWeight.Normal,
            textAlign = TextAlign.Center,
            maxLines = 2,
            minLines = 2,
            modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp),
        )
    }
}

internal suspend fun bump(a: Animatable<Float, AnimationVector1D>, by: Float) {
    a.animateTo(by, tween(110, easing = FastOutSlowInEasing))
    a.animateTo(0f, spring(dampingRatio = 0.35f, stiffness = 320f))
}

private fun land(view: View) = Feedback.tap(view)

private fun describe(m: StageMove, names: Map<Long, String>, today: LocalDate): String {
    val day = LocalDate.ofEpochDay(m.entry.epochDay)
    val date = if (day == today) "" else "${day.monthValue}/${day.dayOfMonth} · "
    val label = m.entry.label.ifBlank { "기록" }
    val from = m.from?.let { names[it] }
    val to = m.to?.let { names[it] }
    return date + when {
        from != null && to != null -> "$from → $to ${won(m.amount)}"
        from != null -> "$label · ${from}에서 ${won(m.amount)} 나감"
        else -> "$label · ${to}에 ${won(m.amount)} 들어옴"
    }
}

private fun summary(month: List<StageMove>): String {
    if (month.isEmpty()) return "결제·입금이 생기면 여기서 돈이 오가요. 지갑을 누르면 자세히 볼 수 있어요."
    val income = month.filter { it.from == null }.sumOf { it.amount }
    val out = month.filter { it.to == null }.sumOf { it.amount }
    return "이번 달 들어온 돈 ${won(income)} · 나간 돈 ${won(out)}"
}

@Composable
private fun WalletCell(
    b: AccountBalance,
    balance: Long,
    fill: Float,
    monthChange: Long,
    kick: Float,
    onOpen: () -> Unit,
    modifier: Modifier,
) {
    val card = b.type == AccountType.CARD
    val debt = card && balance < 0
    val amount = if (debt) won(-balance) else (if (balance < 0) "−" else "") + won(kotlin.math.abs(balance))
    val note = when {
        card -> if (debt) "갚을 돈" else "갚을 돈 없음"
        monthChange > 0 -> "이번 달 +${won(monthChange)}"
        monthChange < 0 -> "이번 달 −${won(-monthChange)}"
        else -> "이번 달 그대로"
    }
    val full by animateFloatAsState(fill, spring(dampingRatio = 0.6f, stiffness = 200f), label = "fill")
    Box(
        modifier
            .semantics { contentDescription = "지갑 ${b.account.name} ${balanceText(b.copy(balance = balance))}" }
            .clickable(role = Role.Button, onClick = onOpen),
    ) {
        Column(Modifier.fillMaxSize().clearAndSetSemantics {}, horizontalAlignment = Alignment.CenterHorizontally) {
            WalletArt(b.type, full, kick, Modifier.fillMaxWidth().height(ART))
            Text(b.account.name, fontSize = 13.sp, color = DonColors.InkSoft, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(horizontal = 4.dp))
            RollingText(amount, 15.sp, if (debt || balance < 0) DonColors.Expense else DonColors.Ink)
            Text(
                note,
                fontSize = 11.sp,
                color = when {
                    card || monthChange == 0L -> DonColors.InkMuted
                    monthChange > 0 -> DonColors.Income
                    else -> DonColors.Expense
                },
                maxLines = 1,
            )
        }
    }
}

/**
 * 지갑(또는 카드) 그림. [fill]만큼 지폐가 차고 지갑이 불룩해지며, 가벼울수록 홀쭉하고 바닥에서 떠 있다.
 * 높이 88dp에 맞춘 그림이라 작게 쓸 때는 [zoom]을 높이에 맞춘다
 */
@Composable
internal fun WalletArt(type: AccountType, fill: Float, kick: Float, modifier: Modifier, zoom: Float = 1f) {
    val leather = type.tint()
    val shade = DonColors.Ink
    Canvas(modifier) {
        val room = size.width / zoom
        scale(zoom, zoom, pivot = Offset(size.width / 2, 0f)) {
            wallet(type, fill, kick, leather, shade, room)
        }
    }
}

private fun DrawScope.wallet(type: AccountType, fill: Float, kick: Float, leather: Color, shade: Color, room: Float) {
    val cx = size.width / 2
    val f = fill.coerceIn(0f, 1f)
    val isCard = type == AccountType.CARD
    // 지갑은 두둑할수록 크고 불룩하다 (카드는 크기가 그대로)
    val grow = if (isCard) 0.5f else f
    val w = min(room - 14.dp.toPx(), (74f + 34f * grow).dp.toPx())
    val h = (32f + 26f * grow).dp.toPx()
    val floor = 82.dp.toPx()
    val y = floor - h - (1f - f) * 13.dp.toPx() + kick.dp.toPx()
    val x = cx - w / 2
    // 바닥 그림자: 두둑할수록 넓고 진하다
    val sw = w * (0.5f + 0.45f * f)
    drawOval(shade.copy(alpha = 0.06f + 0.14f * f), Offset(cx - sw / 2, floor - 1.dp.toPx()), Size(sw, 6.dp.toPx()))

    val sheets = if (f <= 0f) 0 else ceil(f * 5).toInt()
    for (i in 0 until sheets) {
        val off = i - (sheets - 1) / 2f
        val bw = w * 0.66f
        val bh = 26.dp.toPx()
        val bx = cx - bw / 2 + off * 6.dp.toPx()
        val by = y - 9.dp.toPx() - (i % 3) * 3.dp.toPx() - f * 7.dp.toPx()
        rotate(off * 5f, pivot = Offset(bx + bw / 2, by + bh)) {
            // 카드는 갚을 돈 청구서, 지갑은 지폐
            bill(Offset(bx, by), Size(bw, bh), if (isCard) Slip else Paper, if (isCard) SlipEdge else PaperEdge)
        }
    }

    val dark = lerp(leather, Color.Black, 0.3f)
    val radius = CornerRadius(10.dp.toPx())
    // 두께: 두둑할수록 겹이 늘어난다
    val layers = if (isCard) 0 else (f * 3.4f).toInt()
    for (k in layers downTo 1) {
        drawRoundRect(dark, Offset(x + k * 2.dp.toPx(), y + k * 1.5f.dp.toPx()), Size(w, h), radius)
    }
    val empty = !isCard && f <= 0f
    drawRoundRect(leather, Offset(x, y), Size(w, h), radius, alpha = if (empty) 0.45f else 1f)
    if (isCard) {
        drawRoundRect(Coin, Offset(x + 12.dp.toPx(), y + 13.dp.toPx()), Size(17.dp.toPx(), 12.dp.toPx()), CornerRadius(3.dp.toPx()))
        drawRect(Color.White.copy(alpha = 0.28f), Offset(x + 12.dp.toPx(), y + h - 13.dp.toPx()), Size(w * 0.5f, 4.dp.toPx()))
    } else {
        drawRoundRect(dark.copy(alpha = 0.35f), Offset(x, y), Size(w, h * 0.34f), radius)
        drawRoundRect(
            Color.White.copy(alpha = 0.32f),
            Offset(x + 4.dp.toPx(), y + 4.dp.toPx()),
            Size(w - 8.dp.toPx(), h - 8.dp.toPx()),
            CornerRadius(7.dp.toPx()),
            style = Stroke(1.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(4.dp.toPx(), 4.dp.toPx()))),
        )
        coin(Offset(x + w - 14.dp.toPx(), y + h * 0.36f), 6.dp.toPx())
    }
}

private fun DrawScope.bill(at: Offset, size: Size, paper: Color, edge: Color) {
    drawRoundRect(paper, at, size, CornerRadius(3.dp.toPx()))
    drawRoundRect(edge, at, size, CornerRadius(3.dp.toPx()), style = Stroke(1.dp.toPx()))
    drawCircle(edge.copy(alpha = 0.55f), size.height * 0.16f, Offset(at.x + size.width / 2, at.y + size.height * 0.3f), style = Stroke(1.dp.toPx()))
}

private fun DrawScope.coin(center: Offset, r: Float) {
    drawCircle(Coin, r, center)
    drawCircle(CoinEdge, r, center, style = Stroke(1.2f.dp.toPx()))
    drawCircle(CoinEdge.copy(alpha = 0.55f), r * 0.45f, center, style = Stroke(1.dp.toPx()))
}

/** 날아가는 동전·지폐 ([control]로 휜다). [p]는 0(떠남) → 1(닿음). [debt]면 카드 청구서 */
internal fun DrawScope.flying(amount: Long, p: Float, src: Offset, control: Offset, dst: Offset, debt: Boolean) {
    val n = WalletStage.coins(amount)
    for (i in 0 until n) {
        val t = (p - 0.45f * i / n) / 0.55f
        if (t <= 0f || t >= 1f) continue
        val e = FastOutSlowInEasing.transform(t)
        val spread = sin(t * Math.PI.toFloat()) * sin(i * 2.4f) * 10.dp.toPx()
        val at = Offset(
            (1 - e) * (1 - e) * src.x + 2 * (1 - e) * e * control.x + e * e * dst.x + spread,
            (1 - e) * (1 - e) * src.y + 2 * (1 - e) * e * control.y + e * e * dst.y,
        )
        val isBill = debt || (amount >= 50_000 && i % 2 == 0)
        if (isBill) {
            val s = Size(20.dp.toPx(), 11.dp.toPx())
            rotate(sin(i * 1.7f + t * 6f) * 35f, pivot = at) {
                bill(Offset(at.x - s.width / 2, at.y - s.height / 2), s, if (debt) Slip else Paper, if (debt) SlipEdge else PaperEdge)
            }
        } else {
            coin(at, 6.5f.dp.toPx())
        }
    }
}

@Composable
private fun Floating(text: String, color: Color, at: Pair<Dp, Dp>, t: Float) {
    val rise = 18.dp * t.coerceIn(0f, 1f)
    Text(
        text,
        fontSize = 13.sp,
        fontWeight = FontWeight.ExtraBold,
        color = color,
        textAlign = TextAlign.Center,
        maxLines = 1,
        modifier = Modifier.offset(at.first - 60.dp, at.second - 30.dp - rise).width(120.dp).clearAndSetSemantics {},
    )
}

/** 지갑 바깥: 돈이 들어오는 곳과 나가는 곳 */
@Composable
private fun OutsideChip(text: String, on: Boolean, color: Color, modifier: Modifier) {
    val s by animateFloatAsState(if (on) 1.18f else 1f, spring(dampingRatio = 0.5f, stiffness = 500f), label = "chip")
    Text(
        text,
        fontSize = 12.sp,
        fontWeight = FontWeight.Bold,
        color = if (on) Color.White else DonColors.InkMuted,
        modifier = modifier
            .graphicsLayer { scaleX = s; scaleY = s }
            .clip(RoundedCornerShape(50))
            .background(if (on) color else DonColors.SurfaceAlt)
            .padding(horizontal = 12.dp, vertical = 4.dp)
            .clearAndSetSemantics {},
    )
}
