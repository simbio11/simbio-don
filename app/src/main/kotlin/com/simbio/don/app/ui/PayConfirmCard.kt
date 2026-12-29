package com.simbio.don.app.ui

import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Checkbox
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.simbio.don.app.data.AccountBalance
import com.simbio.don.app.data.AccountEntity
import com.simbio.don.app.data.AccountType
import com.simbio.don.app.data.AskGuess
import com.simbio.don.app.data.AskKind
import com.simbio.don.app.data.DonRepository
import com.simbio.don.app.data.EntryEntity
import com.simbio.don.app.data.ReviewItemEntity
import com.simbio.don.app.data.ReviewResolution
import com.simbio.don.app.data.enumOr
import com.simbio.don.app.lock.AppLock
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
import com.simbio.don.budget.EntryType
import com.simbio.don.notify.ReviewReason
import com.simbio.don.notify.RuleAction
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId

/** 결제 수단으로 고를 자산 순서: 카드 → 통장 → 현금 → 기타 (모으는 돈은 맨 뒤) */
private val PAY_ORDER = listOf(AccountType.CARD, AccountType.BANK, AccountType.CASH, AccountType.ETC, AccountType.SAVINGS, AccountType.INVEST)

/** 옮긴 돈은 통장이 앞, 카드는 맨 뒤 */
private val MOVE_ORDER = listOf(AccountType.BANK, AccountType.SAVINGS, AccountType.INVEST, AccountType.CASH, AccountType.ETC, AccountType.CARD)

private fun ordered(accounts: List<AccountEntity>, keep: List<Long?>, order: List<AccountType>) = accounts.filter { !it.hidden || it.id in keep }
    .sortedWith(compareBy({ a -> order.indexOfFirst { it.name == a.type }.let { i -> if (i < 0) order.size else i } }, { it.sortOrder }))

/** 창의 바탕 카드 (길면 안에서 스크롤) */
@Composable
private fun PopupCard(modifier: Modifier, content: @Composable ColumnScope.() -> Unit) {
    Column(
        modifier.fillMaxWidth().shadow(10.dp, RoundedCornerShape(20.dp)).card().verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
        content = content,
    )
}

@Composable
private fun PopupHeader(title: String, sub: String, waiting: Int, onClose: () -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(title, fontSize = 13.sp, fontWeight = FontWeight.Bold, color = DonColors.RealDeep)
        Text(" · $sub", fontSize = 12.sp, color = DonColors.InkMuted, maxLines = 1, modifier = Modifier.weight(1f))
        if (waiting > 0) Text("${waiting}건 더", fontSize = 12.sp, fontWeight = FontWeight.Bold, color = DonColors.Warn, modifier = Modifier.padding(end = 6.dp))
        Box(
            Modifier.size(32.dp).clip(CircleShape).clickable(role = Role.Button, onClick = onClose).semantics { contentDescription = "확인 창 닫기" },
            contentAlignment = Alignment.Center,
        ) { Icon(UiIcon.CLOSE, 18.dp, DonColors.InkMuted) }
    }
}

@Composable
private fun SectionLabel(text: String) = Text(text, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = DonColors.InkSoft)

/** 자산 칩 (많으면 다음 줄로 — 고른 것이 화면 밖에 숨지 않게). [noneLabel]이 있으면 '앱에 없음'도 고를 수 있다 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun AccountChipsRow(choices: List<AccountEntity>, selected: Long?, noneLabel: String?, onPick: (Long?) -> Unit) {
    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        choices.forEach { a -> FilterChip(selected = a.id == selected, onClick = { onPick(a.id) }, label = { Text(a.name) }) }
        if (noneLabel != null) FilterChip(selected = selected == null, onClick = { onPick(null) }, label = { Text(noneLabel) })
    }
}

/**
 * 돈 확인 카드 (0.54 지출 → 0.55 수입·이체·환불·고정 지출): 알림이 오면 바로 보이는 창. 앱이 적은 금액·이름·
 * **어디서 나갔는지·어디로 들어왔는지**·분류를 보이고 그 자리에서 바꿀 수 있다. "맞아요"를 누르면 짐작이 맞다고 확인,
 * 바꿨으면 "이대로 저장" — 고친 것은 기록 고치기와 같은 길로 배운다.
 */
@Composable
fun PayConfirmCard(
    entry: EntryEntity,
    app: String?,
    accounts: List<AccountEntity>,
    /** 자주 쓴 지출 분류 (앞에 보인다) */
    frequent: List<Category>,
    /** 뒤에 기다리는 수 */
    waiting: Int,
    onSave: (accountId: Long?, toAccountId: Long?, category: Category) -> Unit,
    onDetail: () -> Unit,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
    /** 지금 잔액. 있으면 지갑에서 돈이 오가는 모습으로 보인다 */
    balances: List<AccountBalance> = emptyList(),
    /** 앱 잠금을 켰으면 창에 잔액을 안 보인다 */
    hideBalance: Boolean = false,
) {
    var accountId by remember(entry.id) { mutableStateOf(entry.accountId) }
    var toAccountId by remember(entry.id) { mutableStateOf(entry.toAccountId) }
    var category by remember(entry.id) { mutableStateOf(Category.of(entry.category)) }
    var allCats by remember(entry.id) { mutableStateOf(false) }
    val changed = accountId != entry.accountId || toAccountId != entry.toAccountId || category.name != entry.category
    val income = entry.type == EntryType.INCOME.name
    val refund = entry.type == EntryType.REFUND.name
    val move = entry.type == EntryType.TRANSFER.name
    val settle = move && entry.settleFor != null
    val title = when {
        settle -> "방금 정산"
        move -> "방금 옮긴 돈"
        income -> "방금 들어온 돈"
        refund -> "방금 취소·환불"
        entry.type == EntryType.FIXED.name -> "방금 고정 지출"
        else -> "방금 결제"
    }
    val sign = when {
        move -> ""
        income || refund -> "+"
        else -> "−"
    }
    val choices = ordered(accounts, listOf(entry.accountId, entry.toAccountId), if (move) MOVE_ORDER else PAY_ORDER)
    val time = entry.minuteOfDay?.let { " %02d:%02d".format(it / 60, it % 60) }.orEmpty()
    PopupCard(modifier) {
        PopupHeader(title, "${app ?: "알림"}$time", waiting, onClose)
        // 잔액을 알면 지갑에서 돈이 오가는 띠를 아래에 (분류 그림은 띠의 '쓴 곳'에)
        val flow = balances.isNotEmpty() && choices.isNotEmpty()
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            if (flow) {
                Unit
            } else if (move) {
                Box(Modifier.size(40.dp).clip(CircleShape).background(DonColors.SurfaceAlt), contentAlignment = Alignment.Center) {
                    Icon(UiIcon.WALLET, 22.dp, DonColors.InkSoft)
                }
            } else {
                CategoryIcon(category, 40.dp)
            }
            Column(Modifier.weight(1f)) {
                Text(
                    if (entry.nameUnknown || entry.label.isBlank()) "가게 이름을 몰라요" else entry.label,
                    fontSize = 16.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = if (entry.nameUnknown) DonColors.InkMuted else DonColors.Ink,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                // 이체는 알림에 온 상대(메모)를 작게
                if (move && entry.memo.isNotBlank()) Text(entry.memo, fontSize = 12.sp, color = DonColors.InkMuted, maxLines = 1, overflow = TextOverflow.Ellipsis)
                entry.fxText?.let { Text(it, fontSize = 12.sp, color = DonColors.InkMuted) }
            }
            Text("$sign${won(entry.amount)}", fontSize = 20.sp, fontWeight = FontWeight.Bold, color = if (income || refund) DonColors.Good else DonColors.Ink)
        }
        if (flow) PayFlow(entry, entry.copy(accountId = accountId, toAccountId = toAccountId, category = category.name), balances, hideBalance)

        if (choices.isEmpty()) {
            Text("자산 탭에서 통장·카드를 등록하면 여기서 고를 수 있어요", fontSize = 12.sp, color = DonColors.InkMuted)
        } else if (move) {
            // 정산은 내 쪽만, 그 밖의 이체는 보낸 곳·받은 곳
            if (!settle || entry.accountId != null) {
                SectionLabel("보낸 곳")
                AccountChipsRow(choices.filter { it.id != toAccountId }, accountId, "앱에 없음") { accountId = it }
            }
            if (!settle || entry.accountId == null) {
                SectionLabel("받은 곳")
                AccountChipsRow(choices.filter { it.id != accountId }, toAccountId, "앱에 없음") { toAccountId = it }
            }
        } else {
            SectionLabel(if (income || refund) "어디로 들어왔나요" else "어디서 나갔나요")
            AccountChipsRow(choices, accountId, null) { accountId = it }
            when {
                accountId == null -> WarnLine(
                    if (income || refund) "어느 통장에 들어왔는지 몰라요 — 골라 주세요" else "어느 통장·카드에서 나갔는지 몰라요 — 골라 주세요",
                    fontSize = 12,
                )
                entry.acctGuess && accountId == entry.accountId -> Text("짐작한 거예요. 맞으면 그대로 두세요", fontSize = 12.sp, color = DonColors.InkMuted)
                else -> Unit
            }
        }

        // 분류: 수입은 수입 분류, 지출·고정은 지출 분류 (이체·환불은 없음)
        val options = if (income) Category.incomes else if (move || refund) emptyList() else Category.spending
        if (options.isNotEmpty()) {
            SectionLabel("분류")
            // 자주 쓴 분류를 앞에, 처음엔 두 줄만 (지금 고른 건 꼭 보이게)
            val sorted = frequent.filter { it in options } + options.filter { it !in frequent }
            val few = sorted.take(7).let { if (category in it || category !in sorted) it else it.take(6) + category }
            val shown = if (allCats || sorted.size <= 8) sorted else few
            CategoryGrid(category, shown, onMore = if (shown.size < sorted.size) ({ allCats = true }) else null) { category = it }
        }

        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            SubButton(onClick = onDetail, modifier = Modifier.weight(1f)) { Text("자세히 고치기") }
            Button(onClick = { onSave(accountId, toAccountId, category) }, modifier = Modifier.weight(1f)) { Text(if (changed) "이대로 저장" else "맞아요") }
        }
    }
}

/**
 * 아직 안 적은 알림의 확인 카드 (0.55): 이체·애매한 입금처럼 "비서가 물어봐요"로 가는 것과, 중복·환불 확인함 항목.
 * 고르면 그대로 적는다 (비서 답·확인함과 같은 길).
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun PayAskCard(
    item: ReviewItemEntity,
    app: String?,
    accounts: List<AccountEntity>,
    waiting: Int,
    onAnswer: (AskGuess, Boolean) -> Unit,
    onResolve: (ReviewResolution) -> Unit,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val reason = enumOr(item.reason, ReviewReason.UNCLASSIFIED)
    val income = item.action == RuleAction.INCOME.name || item.action == RuleAction.REFUND.name
    val t = LocalDateTime.ofInstant(Instant.ofEpochSecond(item.postedAtEpochSecond), ZoneId.systemDefault())
    var keep by remember(item.id) { mutableStateOf(true) }
    PopupCard(modifier) {
        PopupHeader(
            when (reason) {
                ReviewReason.ASK -> "어떤 돈인가요?"
                ReviewReason.POSSIBLE_DUPLICATE -> "중복일 수 있어요"
                ReviewReason.LOOKS_LIKE_FIXED_EXPENSE -> "고정비와 비슷해요"
                ReviewReason.REFUND -> "취소·환불"
                ReviewReason.UNCLASSIFIED -> "어떤 알림인지 몰라요"
            },
            "${app ?: "알림"} ${"%02d:%02d".format(t.hour, t.minute)}",
            waiting,
            onClose,
        )
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(
                item.label.ifBlank { "알림" },
                fontSize = 16.sp,
                fontWeight = FontWeight.SemiBold,
                color = DonColors.Ink,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            Text((if (income) "+" else "−") + won(item.amount), fontSize = 20.sp, fontWeight = FontWeight.Bold, color = if (income) DonColors.Good else DonColors.Ink)
        }
        if (reason != ReviewReason.ASK) {
            Text(item.rawText.replace('\n', ' ').take(80), fontSize = 12.sp, color = DonColors.InkMuted, maxLines = 2)
            ReviewButtons(item, false) { _, r -> onResolve(r) }
            return@PopupCard
        }
        val names = accounts.associate { it.id to it.name }
        val g = AskGuess.decode(item.guess) ?: AskGuess(if (income) AskKind.INCOME else AskKind.SPEND)
        Text(askSentence(g, names), fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = DonColors.Ink)
        if (g.why.isNotBlank()) Text(g.why, fontSize = 12.sp, color = DonColors.InkSoft)
        Button(onClick = { onAnswer(g, keep) }, modifier = Modifier.fillMaxWidth()) { Text("맞아요") }
        SectionLabel("다른 걸로")
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            askChoices(item, g, accounts).forEach { (label, a) ->
                FilterChip(selected = false, onClick = { onAnswer(a, keep) }, label = { Text(label, fontSize = 12.sp) })
            }
        }
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.clickable { keep = !keep }) {
            Checkbox(checked = keep, onCheckedChange = { keep = it })
            Text("다음에도 이렇게 (같은 알림은 묻지 않기)", fontSize = 12.sp, color = DonColors.InkSoft)
        }
    }
}

/**
 * [k]의 카드를 띄운다: 기록(또는 확인함 항목)·자산·자주 쓴 분류를 읽어 와 보이고, 저장은 앱 전체 범위에서 (창이 닫혀도 끝까지).
 * 그 사이 다른 기록에 합쳐졌거나 이미 답했으면 바로 닫는다. 질문에 답해 새로 적힌 기록은 [onFollow]로 이어 보인다.
 */
@Composable
fun PayConfirmHost(
    k: PayConfirm.Key,
    waiting: Int,
    onDone: () -> Unit,
    onFollow: (Long?) -> Unit,
    onDetail: (EntryEntity) -> Unit,
    modifier: Modifier = Modifier,
) {
    val ctx = LocalContext.current.applicationContext
    val repo = remember { DonRepository.get(ctx) }
    var view by remember(k) { mutableStateOf<PayConfirm.View?>(null) }
    var busy by remember(k) { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    LaunchedEffect(k) {
        val v = PayConfirm.load(repo, k)
        if (v == null) onDone() else view = v
    }
    // 답하면 적고 나서 다음 카드로 (창 범위에서: 적는 동안 창이 열려 있게)
    fun answer(write: suspend () -> Long?) {
        if (busy) return
        busy = true
        scope.launch { onFollow(runCatching { write() }.getOrNull()) }
    }
    when (val v = view) {
        null -> Unit
        is PayConfirm.View.Entry -> PayConfirmCard(
            v.entry, v.app, v.accounts, v.frequent, waiting,
            onSave = { acc, to, cat ->
                PayConfirm.saveLater(ctx, repo, v.entry, acc, to, cat.name)
                onDone()
            },
            onDetail = { onDetail(v.entry) },
            onClose = onDone,
            modifier = modifier,
            balances = v.balances,
            hideBalance = AppLock.isOn(ctx),
        )
        is PayConfirm.View.Ask -> PayAskCard(
            v.item, v.app, v.accounts, waiting,
            onAnswer = { g, keep -> answer { PayConfirm.answer(ctx, repo, v.item, g, keep) } },
            onResolve = { r -> answer { PayConfirm.resolve(ctx, repo, v.item, r) } },
            onClose = onDone,
            modifier = modifier,
        )
    }
}

/** 설정: 돈 알림이 오면 바로 확인 창 (켜기·언제·다른 앱 위에 표시 권한) */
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
            Text("돈 알림이 오면 바로 확인 창", fontSize = 15.sp, color = DonColors.Ink)
            Text("결제·입금·이체 알림이 오면 앱이 짐작한 통장·분류를 바로 보여 주고, 그 자리에서 고를 수 있어요.", fontSize = 12.sp, color = DonColors.InkMuted)
        }
        Switch(
            checked = on,
            onCheckedChange = { on = it; PayConfirm.setOn(ctx, it) },
            modifier = Modifier.semantics { contentDescription = "돈 알림 확인 창" },
        )
    }
    if (!on) return
    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        FilterChip(selected = !only, onClick = { only = false; PayConfirm.setOnlyUnsure(ctx, false) }, label = { Text("알림마다") })
        FilterChip(selected = only, onClick = { only = true; PayConfirm.setOnlyUnsure(ctx, true) }, label = { Text("짐작이 애매할 때만") })
    }
    if (overlay) {
        Text("다른 앱을 쓰고 있어도 화면에 바로 떠요. 화면이 꺼져 있거나 잠겨 있으면 알림으로 와요.", fontSize = 12.sp, color = DonColors.Good)
    } else {
        Text("지금은 알림으로 와요 (눌러서 고르기). '다른 앱 위에 표시'를 허용하면 알림이 오자마자 화면에 바로 떠요.", fontSize = 12.sp, color = DonColors.InkSoft)
        if (!DailyReminder.canNotify(ctx)) WarnLine("알림 권한도 꺼져 있어 지금은 아무것도 안 떠요", fontSize = 12)
        SmallButton(onClick = {
            val intent = Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:${ctx.packageName}"))
            runCatching { ask.launch(intent) }.onFailure { runCatching { ask.launch(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION)) } }
        }) { Text("다른 앱 위에 표시 허용") }
    }
    Text("창에는 방금 온 알림의 돈과 그 통장 잔액이 보여요. 앱 잠금을 켜면 잔액은 가려요. 고른 통장·분류는 다음 같은 알림에 배워요.", fontSize = 11.sp, color = DonColors.InkMuted)
}
