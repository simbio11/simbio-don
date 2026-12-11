package com.simbio.don.app.ui

import android.view.HapticFeedbackConstants
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.simbio.don.app.data.EntryEntity
import com.simbio.don.app.ui.kit.CategoryIcon
import com.simbio.don.app.ui.kit.Motion
import com.simbio.don.budget.Category
import com.simbio.don.budget.EntryType
import java.time.LocalDate
import java.time.LocalTime

/**
 * 빠른 기록: + 버튼을 길게 누르면 아래에서 숫자판이 올라와 금액·분류만 골라 바로 남긴다.
 * 화면을 옮기지 않으니 커피 한 잔은 세 번 누르면 끝난다. 더 적을 게 있으면 "자세히"로 원래 쓰기 화면을 연다.
 */
object QuickAmount {
    /** 10억 원 미만까지 */
    const val MAX = 999_999_999L

    /** 숫자판 한 칸을 눌렀을 때 새 금액. "⌫"는 한 자리 지우기, "00"은 두 자리 붙이기 */
    fun press(amount: Long, key: String): Long {
        val next = when (key) {
            "⌫" -> amount / 10
            "00" -> amount * 100
            else -> {
                val d = key.toIntOrNull()?.takeIf { key.length == 1 } ?: return amount
                amount * 10 + d
            }
        }
        return if (next > MAX) amount else next
    }

    /** "+1만" 같은 더하기 칩 */
    fun plus(amount: Long, add: Long): Long = (amount + add).coerceAtMost(MAX)

    /** 고를 분류: 최근 지출에 쓴 분류부터, 모자라면 자주 쓰는 기본 분류로 채운다 */
    fun categories(entries: List<EntryEntity>, n: Int = 6): List<Category> {
        val recent = entries.asSequence()
            .filter { it.type == EntryType.SPEND.name }
            .map { Category.of(it.category) }
            .filter { !it.income }
            .distinct()
            .take(n)
            .toList()
        val fallback = listOf(Category.FOOD, Category.CAFE, Category.TRANSPORT, Category.SHOPPING, Category.LIVING, Category.ETC)
        return (recent + fallback).distinct().take(n)
    }

    /** 그 분류로 최근에 쓴 이름 (가게 이름) */
    fun labels(entries: List<EntryEntity>, category: Category, n: Int = 4): List<String> =
        entries.asSequence()
            .filter { it.type == EntryType.SPEND.name && it.category == category.name }
            .map { it.label.trim() }
            .filter { it.isNotEmpty() }
            .distinct()
            .take(n)
            .toList()

    /** 저장할 기록 */
    fun draft(today: LocalDate, now: LocalTime, amount: Long, label: String, category: Category): EntryDraft =
        EntryDraft(
            today, amount, label.trim().ifBlank { category.label }, EntryType.SPEND, category, "", false,
            minuteOfDay = now.hour * 60 + now.minute,
        )
}

private val Keys = listOf("1", "2", "3", "4", "5", "6", "7", "8", "9", "00", "0", "⌫")

/**
 * 빠른 기록 판. [open]이 참이면 아래에서 올라온다.
 * [onSave]는 저장할 기록을, [onDetail]은 지금까지 적은 걸 담아 자세히 쓰기 화면을 연다.
 */
@Composable
fun QuickAddLayer(
    open: Boolean,
    entries: List<EntryEntity>,
    today: LocalDate,
    onClose: () -> Unit,
    onSave: (EntryDraft) -> Unit,
    onDetail: (EntryDraft) -> Unit,
) {
    BackHandler(enabled = open) { onClose() }
    Box(Modifier.fillMaxSize()) {
        AnimatedVisibility(open, enter = fadeIn(tween(200)), exit = fadeOut(tween(180))) {
            Box(
                Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.38f))
                    .clickable(remember { MutableInteractionSource() }, indication = null) { onClose() },
            )
        }
        AnimatedVisibility(
            open,
            modifier = Modifier.align(Alignment.BottomCenter),
            enter = slideInVertically(tween(if (Motion.reduced) 0 else 340, easing = Motion.EaseOut)) { it } + fadeIn(tween(160)),
            exit = slideOutVertically(tween(if (Motion.reduced) 0 else 220, easing = Motion.EaseIn)) { it } + fadeOut(tween(200)),
        ) {
            QuickAddSheet(entries, today, onClose, onSave, onDetail)
        }
    }
}

@Composable
private fun QuickAddSheet(
    entries: List<EntryEntity>,
    today: LocalDate,
    onClose: () -> Unit,
    onSave: (EntryDraft) -> Unit,
    onDetail: (EntryDraft) -> Unit,
) {
    val view = LocalView.current
    var amount by remember { mutableLongStateOf(0L) }
    val cats = remember(entries) { QuickAmount.categories(entries) }
    var cat by remember { mutableStateOf(cats.first()) }
    var label by remember { mutableStateOf("") }
    val labels = remember(entries, cat) { QuickAmount.labels(entries, cat) }
    fun tap() = view.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
    fun current() = QuickAmount.draft(today, LocalTime.now(), amount, label, cat)

    Column(
        Modifier.fillMaxWidth()
            .clip(RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp))
            .background(DonColors.Surface)
            // 판 안을 눌러도 닫히지 않게
            .clickable(remember { MutableInteractionSource() }, indication = null) {}
            .navigationBarsPadding()
            .padding(horizontal = 20.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Box(Modifier.align(Alignment.CenterHorizontally).size(36.dp, 4.dp).clip(RoundedCornerShape(2.dp)).background(DonColors.Line))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("빠른 기록", color = DonColors.Ink, fontSize = 17.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
            Text(
                "자세히",
                color = DonColors.Real,
                fontSize = 14.sp,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.clip(RoundedCornerShape(10.dp)).clickable { onDetail(current().copy(label = label.trim())) }.padding(horizontal = 10.dp, vertical = 6.dp),
            )
        }
        // 금액
        Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
            Text(
                if (amount == 0L) "얼마 썼어요?" else won(amount),
                color = if (amount == 0L) DonColors.InkFaint else DonColors.Ink,
                fontSize = if (amount == 0L) 24.sp else 34.sp,
                fontWeight = FontWeight.ExtraBold,
                textAlign = TextAlign.Center,
                modifier = Modifier.semantics { contentDescription = "빠른 기록 금액" },
            )
            Spacer(Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                listOf("+1천" to 1_000L, "+5천" to 5_000L, "+1만" to 10_000L, "+5만" to 50_000L).forEach { (t, v) ->
                    Pill(t, false) { tap(); amount = QuickAmount.plus(amount, v) }
                }
            }
        }
        // 분류
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            cats.forEach { c ->
                val on = c == cat
                Column(
                    Modifier.clip(RoundedCornerShape(14.dp))
                        .background(if (on) DonColors.RealSurface else Color.Transparent)
                        .clickable { tap(); cat = c; label = "" }
                        .padding(horizontal = 8.dp, vertical = 6.dp)
                        .width(52.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    CategoryIcon(c, 34.dp)
                    Spacer(Modifier.height(4.dp))
                    Text(c.label, color = if (on) DonColors.Ink else DonColors.InkMuted, fontSize = 11.sp, maxLines = 1, fontWeight = if (on) FontWeight.Bold else FontWeight.Normal)
                }
            }
        }
        // 최근 쓴 곳
        if (labels.isNotEmpty()) {
            Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                labels.forEach { l -> Pill(l, l == label) { tap(); label = if (label == l) "" else l } }
            }
        }
        // 숫자판
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Keys.chunked(3).forEach { row ->
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    row.forEach { k ->
                        Box(
                            Modifier.weight(1f).height(52.dp).clip(RoundedCornerShape(14.dp))
                                .clickable { tap(); amount = QuickAmount.press(amount, k) }
                                .semantics { contentDescription = if (k == "⌫") "한 자리 지우기" else "숫자 $k" },
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(k, color = DonColors.Ink, fontSize = 22.sp, fontWeight = FontWeight.SemiBold)
                        }
                    }
                }
            }
        }
        val ready = amount > 0
        Box(
            Modifier.fillMaxWidth().height(54.dp).clip(RoundedCornerShape(16.dp))
                .background(if (ready) DonColors.RealFill else DonColors.Track)
                .clickable(enabled = ready) {
                    view.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY)
                    onSave(current())
                    onClose()
                },
            contentAlignment = Alignment.Center,
        ) {
            Text(
                if (ready) "${won(amount)} 기록하기" else "금액을 눌러 주세요",
                color = if (ready) Color.White else DonColors.InkMuted,
                fontSize = 16.sp,
                fontWeight = FontWeight.Bold,
            )
        }
    }
}

@Composable
private fun Pill(text: String, on: Boolean, onClick: () -> Unit) {
    Text(
        text,
        color = if (on) DonColors.RealDeep else DonColors.InkSoft,
        fontSize = 13.sp,
        fontWeight = FontWeight.SemiBold,
        maxLines = 1,
        modifier = Modifier.clip(RoundedCornerShape(50))
            .background(if (on) DonColors.RealSurface else DonColors.SurfaceAlt)
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 7.dp),
    )
}
