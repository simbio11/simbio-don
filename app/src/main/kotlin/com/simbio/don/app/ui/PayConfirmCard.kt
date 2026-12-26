package com.simbio.don.app.ui

import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.simbio.don.app.data.AccountEntity
import com.simbio.don.app.data.AccountType
import com.simbio.don.app.data.DonRepository
import com.simbio.don.app.data.EntryEntity
import com.simbio.don.app.notify.DailyReminder
import com.simbio.don.app.notify.PayConfirm
import com.simbio.don.app.notify.PayOverlay
import com.simbio.don.app.ui.kit.Button
import com.simbio.don.app.ui.kit.CategoryIcon
import com.simbio.don.app.ui.kit.FilterChip
import com.simbio.don.app.ui.kit.Icon
import com.simbio.don.app.ui.kit.SmallButton
import com.simbio.don.app.ui.kit.SubButton
import com.simbio.don.app.ui.kit.UiIcon
import com.simbio.don.app.ui.kit.WarnLine
import com.simbio.don.app.ui.kit.card
import com.simbio.don.budget.Category

/** 결제 수단으로 고를 자산 순서: 카드 → 통장 → 현금 → 기타 (모으는 돈은 맨 뒤) */
private val PAY_ORDER = listOf(AccountType.CARD, AccountType.BANK, AccountType.CASH, AccountType.ETC, AccountType.SAVINGS, AccountType.INVEST)

/**
 * 결제 확인 카드 (0.54): 결제 알림이 오면 바로 보이는 창. 앱이 짐작한 금액·가게·**어디서 나갔는지(결제 수단)**·분류를 보이고
 * 그 자리에서 바꿀 수 있다. "맞아요"를 누르면 짐작이 맞다고 확인, 바꿨으면 "이대로 저장" — 고친 것은 기록 고치기와 같은 길로 배운다.
 * 다른 앱 위 창([PayOverlay])과 알림을 눌러 연 창([com.simbio.don.app.notify.PayConfirmActivity])이 같이 쓴다.
 */
@Composable
fun PayConfirmCard(
    entry: EntryEntity,
    app: String?,
    accounts: List<AccountEntity>,
    /** 자주 쓴 지출 분류 (앞에 보인다) */
    frequent: List<Category>,
    /** 뒤에 기다리는 결제 수 */
    waiting: Int,
    onSave: (accountId: Long?, category: Category) -> Unit,
    onDetail: () -> Unit,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var accountId by remember(entry.id) { mutableStateOf(entry.accountId) }
    var category by remember(entry.id) { mutableStateOf(Category.of(entry.category)) }
    var allCats by remember(entry.id) { mutableStateOf(false) }
    val changed = accountId != entry.accountId || category.name != entry.category
    val choices = accounts.filter { !it.hidden || it.id == entry.accountId }
        .sortedWith(compareBy({ a -> PAY_ORDER.indexOfFirst { it.name == a.type }.let { i -> if (i < 0) PAY_ORDER.size else i } }, { it.sortOrder }))
    val time = entry.minuteOfDay?.let { " %02d:%02d".format(it / 60, it % 60) }.orEmpty()
    Column(
        modifier.fillMaxWidth().shadow(10.dp, RoundedCornerShape(20.dp)).card().verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("방금 결제", fontSize = 13.sp, fontWeight = FontWeight.Bold, color = DonColors.RealDeep)
            Text(" · ${app ?: "알림"}$time", fontSize = 12.sp, color = DonColors.InkMuted, maxLines = 1, modifier = Modifier.weight(1f))
            if (waiting > 0) Text("${waiting}건 더", fontSize = 12.sp, fontWeight = FontWeight.Bold, color = DonColors.Warn, modifier = Modifier.padding(end = 6.dp))
            Box(
                Modifier.size(32.dp).clip(CircleShape).clickable(role = Role.Button, onClick = onClose).semantics { contentDescription = "결제 확인 닫기" },
                contentAlignment = Alignment.Center,
            ) { Icon(UiIcon.CLOSE, 18.dp, DonColors.InkMuted) }
        }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            CategoryIcon(category, 40.dp)
            Column(Modifier.weight(1f)) {
                Text(
                    if (entry.nameUnknown || entry.label.isBlank()) "가게 이름을 몰라요" else entry.label,
                    fontSize = 16.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = if (entry.nameUnknown) DonColors.InkMuted else DonColors.Ink,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                entry.fxText?.let { Text(it, fontSize = 12.sp, color = DonColors.InkMuted) }
            }
            Text("−${won(entry.amount)}", fontSize = 20.sp, fontWeight = FontWeight.Bold, color = DonColors.Ink)
        }

        Text("어디서 나갔나요", fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = DonColors.InkSoft)
        if (choices.isEmpty()) {
            Text("자산 탭에서 통장·카드를 등록하면 여기서 고를 수 있어요", fontSize = 12.sp, color = DonColors.InkMuted)
        } else {
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.horizontalScroll(rememberScrollState())) {
                choices.forEach { a -> FilterChip(selected = a.id == accountId, onClick = { accountId = a.id }, label = { Text(a.name) }) }
            }
            when {
                accountId == null -> WarnLine("어느 통장·카드에서 나갔는지 몰라요 — 골라 주세요", fontSize = 12)
                entry.acctGuess && accountId == entry.accountId -> Text("짐작한 거예요. 맞으면 그대로 두세요", fontSize = 12.sp, color = DonColors.InkMuted)
                else -> Unit
            }
        }

        Text("분류", fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = DonColors.InkSoft)
        val options = Category.spending
        // 자주 쓴 분류를 앞에, 처음엔 두 줄만 (지금 고른 건 꼭 보이게)
        val ordered = frequent.filter { it in options } + options.filter { it !in frequent }
        val few = ordered.take(7).let { if (category in it || category !in ordered) it else it.take(6) + category }
        val shown = if (allCats || ordered.size <= 8) ordered else few
        CategoryGrid(category, shown, onMore = if (shown.size < ordered.size) ({ allCats = true }) else null) { category = it }

        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            SubButton(onClick = onDetail, modifier = Modifier.weight(1f)) { Text("자세히 고치기") }
            Button(onClick = { onSave(accountId, category) }, modifier = Modifier.weight(1f)) { Text(if (changed) "이대로 저장" else "맞아요") }
        }
    }
}

/**
 * 기록 번호로 결제 확인 카드를 띄운다: 기록·자산·자주 쓴 분류를 읽어 와 보이고, 저장은 앱 전체 범위에서 (창이 닫혀도 끝까지).
 * 그 사이 기록이 다른 기록에 합쳐졌거나 지출이 아니게 됐으면 바로 닫는다.
 */
@Composable
fun PayConfirmHost(
    entryId: Long,
    waiting: Int,
    onDone: () -> Unit,
    onDetail: (EntryEntity) -> Unit,
    modifier: Modifier = Modifier,
) {
    val ctx = LocalContext.current.applicationContext
    val repo = remember { DonRepository.get(ctx) }
    var view by remember(entryId) { mutableStateOf<PayConfirm.View?>(null) }
    LaunchedEffect(entryId) {
        val v = PayConfirm.load(repo, entryId)
        if (v == null) onDone() else view = v
    }
    val v = view ?: return
    PayConfirmCard(
        v.entry, v.app, v.accounts, v.frequent, waiting,
        onSave = { acc, cat ->
            PayConfirm.saveLater(ctx, repo, v.entry, acc, cat.name)
            onDone()
        },
        onDetail = { onDetail(v.entry) },
        onClose = onDone,
        modifier = modifier,
    )
}

/** 설정: 결제하면 바로 확인 창 (켜기·언제·다른 앱 위에 표시 권한) */
@Composable
fun PayConfirmSection() {
    val ctx = LocalContext.current
    var on by remember { mutableStateOf(PayConfirm.on(ctx)) }
    var only by remember { mutableStateOf(PayConfirm.onlyUnsure(ctx)) }
    var overlay by remember { mutableStateOf(PayOverlay.allowed(ctx)) }
    // 권한 화면에서 돌아오면 다시 본다
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { overlay = PayOverlay.allowed(ctx) }
    Row(verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text("결제하면 바로 확인 창", fontSize = 15.sp, color = DonColors.Ink)
            Text("결제 알림이 오면 앱이 짐작한 결제 수단·분류를 바로 보여 주고, 그 자리에서 고를 수 있어요.", fontSize = 12.sp, color = DonColors.InkMuted)
        }
        Switch(
            checked = on,
            onCheckedChange = { on = it; PayConfirm.setOn(ctx, it) },
            modifier = Modifier.semantics { contentDescription = "결제 확인 창" },
        )
    }
    if (!on) return
    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        FilterChip(selected = !only, onClick = { only = false; PayConfirm.setOnlyUnsure(ctx, false) }, label = { Text("결제마다") })
        FilterChip(selected = only, onClick = { only = true; PayConfirm.setOnlyUnsure(ctx, true) }, label = { Text("짐작이 애매할 때만") })
    }
    if (overlay) {
        Text("다른 앱을 쓰고 있어도 화면에 바로 떠요. 화면이 꺼져 있거나 잠겨 있으면 알림으로 와요.", fontSize = 12.sp, color = DonColors.Good)
    } else {
        Text("지금은 알림으로 와요 (눌러서 고르기). '다른 앱 위에 표시'를 허용하면 결제하자마자 화면에 바로 떠요.", fontSize = 12.sp, color = DonColors.InkSoft)
        if (!DailyReminder.canNotify(ctx)) WarnLine("알림 권한도 꺼져 있어 지금은 아무것도 안 떠요", fontSize = 12)
        SmallButton(onClick = {
            val intent = Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:${ctx.packageName}"))
            runCatching { ask.launch(intent) }.onFailure { runCatching { ask.launch(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION)) } }
        }) { Text("다른 앱 위에 표시 허용") }
    }
    Text("창에는 방금 결제만 보여요 (앱 잠금을 켜 둬도). 고른 통장·분류는 다음 같은 결제에 배워요.", fontSize = 11.sp, color = DonColors.InkMuted)
}
