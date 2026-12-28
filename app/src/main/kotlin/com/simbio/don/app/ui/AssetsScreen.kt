package com.simbio.don.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.simbio.don.app.data.AccountBalance
import com.simbio.don.app.data.AccountBalances
import com.simbio.don.app.data.AccountEntity
import com.simbio.don.app.data.AccountType
import com.simbio.don.app.data.AccountWords
import com.simbio.don.app.data.WalletFlow
import com.simbio.don.app.data.Wallets
import com.simbio.don.app.data.AppRuleEntity
import com.simbio.don.app.data.EntryEntity
import com.simbio.don.app.data.enumOr
import com.simbio.don.app.ui.kit.BackBar
import com.simbio.don.app.ui.kit.Button
import com.simbio.don.app.ui.kit.FilterChip
import com.simbio.don.app.ui.kit.IconBubble
import com.simbio.don.app.ui.kit.SmallButton
import com.simbio.don.app.ui.kit.SubButton
import com.simbio.don.app.ui.kit.TextButton
import com.simbio.don.app.ui.kit.UiIcon
import com.simbio.don.app.ui.kit.card
import com.simbio.don.budget.EntryType
import com.simbio.don.notify.AccountHints
import java.time.LocalDate
import java.time.YearMonth

fun AccountType.icon(): UiIcon = when (this) {
    AccountType.CASH -> UiIcon.CASH
    AccountType.BANK -> UiIcon.BANK
    AccountType.CARD -> UiIcon.CARD_LINE
    AccountType.ETC -> UiIcon.WALLET_LINE
    AccountType.SAVINGS -> UiIcon.SAVINGS
    AccountType.INVEST -> UiIcon.TREND_UP
}

fun AccountType.tint() = when (this) {
    AccountType.CASH -> DonColors.Good
    AccountType.BANK -> DonColors.Real
    AccountType.CARD -> DonColors.Game
    AccountType.ETC -> DonColors.InkSoft
    AccountType.SAVINGS -> DonColors.Good
    AccountType.INVEST -> androidx.compose.ui.graphics.Color(0xFFFF7A1A)
}

/** 잔액 글자: 카드 빚은 "갚을 돈" */
fun balanceText(b: AccountBalance): String =
    if (b.type == AccountType.CARD && b.balance < 0) "갚을 돈 ${won(-b.balance)}" else (if (b.balance < 0) "−" else "") + won(kotlin.math.abs(b.balance))

/** 자산 탭: 순자산 · 종류별 잔액 */
@Composable
fun AssetsScreen(
    balances: List<AccountBalance>,
    onOpen: (AccountEntity) -> Unit,
    onAdd: () -> Unit,
    onTransfer: () -> Unit,
    wealth: com.simbio.don.app.data.Wealth = com.simbio.don.app.data.Wealth(emptyList(), emptyList()),
    checkDue: Boolean = false,
    onCheck: () -> Unit = {},
    onAddPot: () -> Unit = {},
    /** 실제 잔액 맞추기 (결제 알림을 놓쳐 안 맞을 때) */
    onBalanceFix: () -> Unit = {},
    /** 어느 통장·카드인지 골라 줄 기록 (자산 없이 적힌 것 + 앱이 짐작해 넣은 것) */
    questions: List<com.simbio.don.app.data.EntryEntity> = emptyList(),
    onChooseAccount: (com.simbio.don.app.data.EntryEntity, Long, Boolean) -> Unit = { _, _, _ -> },
    onNewAccount: ((com.simbio.don.app.data.EntryEntity) -> Unit)? = null,
    /** 이번 달 기록 (통장마다 들어온·나간 돈과 통장끼리 옮긴 돈) */
    month: List<EntryEntity> = emptyList(),
    /** 알림 앱 패키지 → 이름 */
    appNames: Map<String, String> = emptyMap(),
    /** 지갑 무대에서 돈이 오가는 것을 보여 줄 최근 기록. 아직 못 읽었으면 null */
    recent: List<EntryEntity>? = null,
    today: LocalDate = LocalDate.now(),
) {
    val shown = balances.filter { !it.account.hidden }
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        ScreenTitle("자산", trailing = { SmallButton(onClick = onAdd) { Text("+ 자산 추가") } })
        if (recent != null) WalletStageCard(shown, recent, today, onOpen = onOpen)
        NetWorthCard(balances, shown.size >= 2, onTransfer)
        AccountQuestionCard(questions, balances.map { it.account }, onChoose = onChooseAccount, limit = 50, onNewAccount = onNewAccount)
        if (shown.any(::fixable)) {
            com.simbio.don.app.ui.kit.TextButton(onClick = onBalanceFix, modifier = Modifier.align(Alignment.CenterHorizontally), color = DonColors.InkMuted) {
                Text("실제 잔액과 다르면 · 잔액 맞추기", fontSize = 12.sp)
            }
        }
        WealthCard(wealth, checkDue, onCheck, onAddPot)
        if (shown.isEmpty()) {
            SectionCard("자산이 없어요") {
                Text(
                    "현금·통장·카드를 추가하면 수입·지출을 적을 때 어디서 나갔는지 고를 수 있고, 잔액이 저절로 맞춰져요. " +
                        "카드 앱을 연결하면 그 앱의 결제 알림은 그 카드로 적어요.",
                    fontSize = 13.sp,
                    color = DonColors.InkSoft,
                )
                Spacer(Modifier.height(8.dp))
                Button(onClick = onAdd, modifier = Modifier.fillMaxWidth()) { Text("자산 추가하기") }
            }
        }
        WalletMoves(month, balances.associate { it.account.id to it.account.name })
        AccountType.entries.forEach { t ->
            val group = shown.filter { it.type == t }
            if (group.isEmpty()) return@forEach
            Column(Modifier.fillMaxWidth().card().padding(horizontal = 16.dp, vertical = 10.dp)) {
                Row(Modifier.fillMaxWidth().padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(t.label, fontSize = 14.sp, fontWeight = FontWeight.Bold, color = DonColors.InkSoft, modifier = Modifier.weight(1f))
                    val sum = group.sumOf { it.balance }
                    Text((if (sum < 0) "−" else "") + won(kotlin.math.abs(sum)), fontSize = 13.sp, color = DonColors.InkMuted)
                }
                group.forEach { b -> AccountRow(b, Wallets.flow(month, b.account.id), Wallets.source(b.account, appNames)) { onOpen(b.account) } }
            }
        }
        val hidden = balances.filter { it.account.hidden }
        if (hidden.isNotEmpty()) {
            Column(Modifier.fillMaxWidth().card().padding(horizontal = 16.dp, vertical = 10.dp)) {
                Text("숨긴 자산 (합계에서 빠짐)", fontSize = 13.sp, color = DonColors.InkMuted, modifier = Modifier.padding(vertical = 6.dp))
                hidden.forEach { b -> AccountRow(b, WalletFlow(), null) { onOpen(b.account) } }
            }
        }
        Spacer(Modifier.height(80.dp))
    }
}

/** 통장끼리 옮긴 돈 (이번 달): 어디서 어디로 */
@Composable
private fun WalletMoves(month: List<EntryEntity>, names: Map<Long, String>) {
    val moves = Wallets.moves(month).filter { it.from in names && it.to in names }
    if (moves.isEmpty()) return
    Column(Modifier.fillMaxWidth().card().padding(horizontal = 16.dp, vertical = 10.dp)) {
        Text("이번 달 통장끼리 옮긴 돈", fontSize = 14.sp, fontWeight = FontWeight.Bold, color = DonColors.InkSoft, modifier = Modifier.padding(vertical = 6.dp))
        moves.take(6).forEach { m ->
            Row(Modifier.fillMaxWidth().padding(vertical = 5.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(
                    "${names[m.from]} → ${names[m.to]}" + (if (m.count > 1) " (${m.count}번)" else ""),
                    fontSize = 13.sp,
                    color = DonColors.Ink,
                    modifier = Modifier.weight(1f),
                )
                Spacer(Modifier.width(8.dp))
                Text(won(m.amount), fontSize = 14.sp, fontWeight = FontWeight.Bold, color = DonColors.Transfer)
            }
        }
    }
}

@Composable
private fun AccountRow(b: AccountBalance, flow: WalletFlow, source: String?, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).clickable(onClick = onClick).padding(vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        IconBubble(b.type.icon(), b.type.tint(), 38.dp)
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(b.account.name, fontSize = 15.sp, fontWeight = FontWeight.Medium, color = DonColors.Ink)
            val moved = listOfNotNull(
                flow.income.takeIf { it != 0L }?.let { "들어옴 ${won(it)}" },
                flow.spent.takeIf { it > 0L }?.let { "씀 ${won(it)}" },
                flow.sent.takeIf { it != 0L }?.let { "보냄 ${won(it)}" },
                flow.received.takeIf { it != 0L }?.let { "받음 ${won(it)}" },
            )
            if (moved.isNotEmpty()) Text(moved.joinToString(" · "), fontSize = 11.sp, color = DonColors.InkSoft)
            if (source != null) Text("알림: $source", fontSize = 11.sp, color = DonColors.InkMuted, maxLines = 1)
            else if (b.type != AccountType.CASH && !b.account.hidden) Text("알림 등록 안 됨", fontSize = 11.sp, color = DonColors.Warn)
        }
        Text(
            balanceText(b),
            fontSize = 15.sp,
            fontWeight = FontWeight.Bold,
            color = if (b.balance < 0) DonColors.Expense else DonColors.Ink,
        )
    }
}

/** 통장(지갑) 하나: 잔액 · 이번 달 들어온·쓴·보낸·받은 돈 · 통장끼리 · 기록 (달마다) */
@Composable
fun AccountDetailScreen(
    balance: AccountBalance,
    entries: List<EntryEntity>,
    accountNames: Map<Long, String>,
    onEdit: () -> Unit,
    onTransfer: () -> Unit,
    onOpen: (EntryEntity) -> Unit,
    onBack: () -> Unit,
    today: LocalDate = LocalDate.now(),
    appNames: Map<String, String> = emptyMap(),
    /** 이 통장에서 쓴 돈 적기 */
    onSpend: () -> Unit = {},
) {
    val id = balance.account.id
    var filter by remember { mutableStateOf(WalletFilter.ALL) }
    val month = entries.filter { YearMonth.from(LocalDate.ofEpochDay(it.epochDay)) == YearMonth.from(today) && it.epochDay <= today.toEpochDay() }
    Column(Modifier.fillMaxSize().background(DonColors.Bg)) {
        BackBar(balance.account.name, onBack, trailing = { TextButton(onClick = onEdit) { Text("수정") } })
        LazyColumn(Modifier.weight(1f).padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            item {
                Column(Modifier.fillMaxWidth().card().padding(horizontal = 16.dp, vertical = 14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        IconBubble(balance.type.icon(), balance.type.tint(), 36.dp)
                        Spacer(Modifier.width(10.dp))
                        Text(balance.type.label, fontSize = 13.sp, color = DonColors.InkMuted)
                    }
                    Text(balanceText(balance), fontSize = 28.sp, fontWeight = FontWeight.Bold, color = if (balance.balance < 0) DonColors.Expense else DonColors.Ink)
                    if (balance.type != AccountType.CASH) {
                        val source = Wallets.source(balance.account, appNames)
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                if (source != null) "알림: $source" else "알림을 등록하면 이 통장 알림을 저절로 여기에 적어요.",
                                fontSize = 12.sp,
                                color = if (source != null) DonColors.InkSoft else DonColors.Warn,
                                modifier = Modifier.weight(1f),
                            )
                            Spacer(Modifier.width(8.dp))
                            SmallButton(onClick = onEdit) { Text(if (source != null) "알림 고치기" else "알림 등록") }
                        }
                    }
                    val f = Wallets.flow(month, id)
                    Text("${today.monthValue}월", fontSize = 13.sp, fontWeight = FontWeight.Bold, color = DonColors.InkSoft)
                    Row(Modifier.fillMaxWidth()) {
                        FlowCell("들어옴", f.income, DonColors.Income, Modifier.weight(1f))
                        FlowCell("씀", f.spent, DonColors.Expense, Modifier.weight(1f))
                    }
                    Row(Modifier.fillMaxWidth()) {
                        FlowCell("다른 통장으로", f.sent, DonColors.Transfer, Modifier.weight(1f))
                        FlowCell("다른 통장에서", f.received, DonColors.Transfer, Modifier.weight(1f))
                    }
                    Wallets.moves(month).filter { it.from == id || it.to == id }.take(5).forEach { m ->
                        val out = m.from == id
                        val other = accountNames[if (out) m.to else m.from]
                        if (other != null) {
                            Text(
                                (if (out) "→ $other " else "← $other ") + won(m.amount) + (if (m.count > 1) " (${m.count}번)" else ""),
                                fontSize = 13.sp,
                                color = DonColors.Ink,
                            )
                        }
                    }
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        SubButton(onClick = onSpend, modifier = Modifier.weight(1f)) { Text("지출 적기") }
                        SubButton(onClick = onTransfer, modifier = Modifier.weight(1f)) {
                            Text(if (balance.type == AccountType.CARD) "카드값 내기 (이체)" else "이체 적기")
                        }
                    }
                    Text("처음 잔액 ${won(balance.account.opening)}에서 시작해 아래 기록으로 계산했어요. 실제와 다르면 자산 탭의 \"잔액 맞추기\"를 눌러 주세요.", fontSize = 11.sp, color = DonColors.InkMuted)
                }
            }
            item {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    WalletFilter.entries.forEach { w -> FilterChip(selected = filter == w, onClick = { filter = w }, label = { Text(w.label) }) }
                }
            }
            val shown = entries.filter { filter.keep(it) }
            if (shown.isEmpty()) item {
                Text("이 통장에 적힌 기록이 없어요.", color = DonColors.InkMuted, fontSize = 14.sp, modifier = Modifier.padding(vertical = 16.dp))
            }
            val months = shown.groupBy { YearMonth.from(LocalDate.ofEpochDay(it.epochDay)) }.toSortedMap(compareByDescending { it })
            months.forEach { (ym, list) ->
                item(key = "m$ym") {
                    Column(Modifier.fillMaxWidth().card().padding(horizontal = 16.dp, vertical = 10.dp)) {
                        val change = list.sumOf { com.simbio.don.app.data.AccountBalances.change(it, id) }
                        Row(Modifier.fillMaxWidth().padding(vertical = 6.dp)) {
                            Text("${ym.year}년 ${ym.monthValue}월", fontSize = 14.sp, fontWeight = FontWeight.Bold, color = DonColors.Ink, modifier = Modifier.weight(1f))
                            Text(
                                (if (change >= 0) "+" else "−") + won(kotlin.math.abs(change)),
                                fontSize = 13.sp,
                                color = if (change >= 0) DonColors.Income else DonColors.Expense,
                                fontWeight = FontWeight.SemiBold,
                            )
                        }
                        list.forEach { e -> LedgerRow(e, accountNames, onOpen) }
                    }
                }
            }
            item { Spacer(Modifier.height(40.dp)) }
        }
    }
}

private enum class WalletFilter(val label: String) {
    ALL("전체"), SPEND("쓴 돈"), INCOME("들어온 돈"), MOVE("이체");

    fun keep(e: EntryEntity): Boolean = when (this) {
        ALL -> true
        SPEND -> e.type == EntryType.SPEND.name || e.type == EntryType.EXCEPTION.name || e.type == EntryType.FIXED.name
        INCOME -> e.type == EntryType.INCOME.name || e.type == EntryType.REFUND.name
        MOVE -> e.type == EntryType.TRANSFER.name
    }
}

@Composable
private fun FlowCell(label: String, amount: Long, color: androidx.compose.ui.graphics.Color, modifier: Modifier) {
    Column(modifier) {
        Text(label, fontSize = 11.sp, color = DonColors.InkMuted)
        Text(won(amount), fontSize = 15.sp, fontWeight = FontWeight.Bold, color = if (amount == 0L) DonColors.InkMuted else color)
    }
}

/** 자산 추가·수정 */
@Composable
fun AccountEditScreen(
    existing: AccountEntity?,
    rules: List<AppRuleEntity>,
    /** 저장: 새 자산은 처음 잔액을 담아서, 있던 자산은 [current]와 다르면 맞출 지금 잔액과 함께 */
    onSave: (AccountEntity, balance: Long?) -> Unit,
    onDelete: (() -> Unit)?,
    onBack: () -> Unit,
    initialType: AccountType = AccountType.BANK,
    /** 있던 자산의 지금 잔액 (처음 잔액 + 기록) */
    current: Long? = null,
) {
    var name by remember { mutableStateOf(existing?.name ?: "") }
    var type by remember { mutableStateOf(existing?.let { enumOr(it.type, AccountType.ETC) } ?: initialType) }
    // 고칠 때는 처음 잔액이 아니라 지금 잔액을 보여주고 고친다
    val shownBalance = if (existing != null) current ?: existing.opening else null
    var opening by remember { mutableStateOf(shownBalance?.let { kotlin.math.abs(it).toString() }?.takeIf { it != "0" } ?: "") }
    var debt by remember { mutableStateOf((shownBalance ?: 0) < 0) }
    var pkg by remember { mutableStateOf(existing?.packageName) }
    var hidden by remember { mutableStateOf(existing?.hidden ?: false) }
    // 이 통장의 알림을 알아보는 끝 번호·글자
    var tails by remember { mutableStateOf(AccountHints.parse(existing?.tails.orEmpty())) }
    var digits by remember { mutableStateOf("") }
    var words by remember { mutableStateOf(AccountWords.parse(existing?.words.orEmpty())) }
    var word by remember { mutableStateOf("") }
    var wordApp by remember { mutableStateOf<String?>(null) }
    fun addDigits() {
        AccountHints.typed(digits)?.let { tails = (tails + it).distinct(); digits = "" }
    }
    fun addWord() {
        val w = AccountWords.clean(word)
        if (w.length >= 2) {
            words = words.filterNot { it.packageName == wordApp && it.word.equals(w, ignoreCase = true) } + AccountWords.Rule(w, wordApp)
            word = ""
        }
    }
    var confirmDelete by remember { mutableStateOf(false) }

    Column(Modifier.fillMaxSize().background(DonColors.Bg)) {
        BackBar(if (existing == null) "자산 추가" else "자산 수정", onBack)
        Column(
            Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            FormCard("종류") {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.horizontalScroll(rememberScrollState())) {
                    AccountType.entries.forEach { t -> FilterChip(selected = t == type, onClick = { type = t }, label = { Text(t.label) }) }
                }
            }
            // 계좌번호 대신 은행·카드사 이름으로: 고르면 이름을 채우고 그 앱 알림과 잇는다
            val kind = when (type) {
                AccountType.BANK, AccountType.SAVINGS -> com.simbio.don.notify.InstitutionKind.BANK
                AccountType.CARD -> com.simbio.don.notify.InstitutionKind.CARD
                AccountType.ETC -> com.simbio.don.notify.InstitutionKind.PAY
                AccountType.INVEST -> com.simbio.don.notify.InstitutionKind.INVEST
                else -> null
            }
            if (kind != null) {
                var picked by remember(type) { mutableStateOf(com.simbio.don.notify.Institutions.of(kind).firstOrNull { it.name in name }?.name) }
                FormCard(if (kind == com.simbio.don.notify.InstitutionKind.CARD) "카드사" else if (kind == com.simbio.don.notify.InstitutionKind.PAY) "페이" else if (kind == com.simbio.don.notify.InstitutionKind.INVEST) "증권사" else "은행") {
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.horizontalScroll(rememberScrollState())) {
                        com.simbio.don.notify.Institutions.of(kind).forEach { inst ->
                            FilterChip(selected = picked == inst.name, onClick = {
                                val before = picked
                                picked = inst.name
                                // 이름이 비었거나 앞서 고른 은행 이름이면 바꾼다
                                if (name.isBlank() || (before != null && name.startsWith(before))) {
                                    name = when (type) {
                                        AccountType.CARD -> inst.name
                                        AccountType.SAVINGS -> "${inst.name} 적금"
                                        AccountType.ETC -> "${inst.name} 머니"
                                        else -> "${inst.name} 통장"
                                    }.take(20)
                                }
                                val watched = rules.filter { it.enabled }
                                val match = watched.firstOrNull { it.packageName in inst.packages }
                                    ?: watched.firstOrNull { r -> inst.labelWords.any { w -> w in r.displayName } }
                                match?.let { pkg = it.packageName }
                            }, label = { Text(inst.name) })
                        }
                    }
                    picked?.let { n ->
                        val linked = rules.firstOrNull { it.packageName == pkg }
                        Text(
                            if (linked != null) "'${linked.displayName}' 알림을 이 자산으로 적어요"
                            else "$n 앱이 알림 읽을 앱에 없어요. 설정 › 알림 읽을 앱에서 켜면 이을 수 있어요",
                            fontSize = 12.sp,
                            color = if (linked != null) DonColors.Good else DonColors.InkMuted,
                        )
                    }
                }
            }
            FormCard {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it.take(20) },
                    label = { Text("이름 (예: 생활비 통장, 신한카드)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                MoneyField(
                    when (type) {
                        AccountType.CARD -> "지금 갚을 돈 (없으면 비움)"
                        AccountType.INVEST -> "지금 금액 (평가액)"
                        else -> "지금 잔액"
                    },
                    opening,
                    { opening = it },
                )
                if (type.grows) {
                    Text(
                        "저축·투자예요. 홈 \"모은 돈\"의 저축에 들어가고, 월급날마다 자산 점검으로 넣은 돈과 지금 금액을 적으면 얼마나 불었는지 보여요. 여행처럼 쓰려고 모으는 통장이면 목표에 이어 주세요.",
                        fontSize = 12.sp,
                        color = DonColors.Good,
                    )
                }
                if (type != AccountType.CARD && !type.grows) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("마이너스 통장처럼 빚이에요", fontSize = 13.sp, color = DonColors.InkSoft, modifier = Modifier.weight(1f))
                        Switch(checked = debt, onCheckedChange = { debt = it })
                    }
                }
                Text(
                    if (existing == null) "잔액은 오늘 기준으로 한 번만 넣으면 돼요. 이 자산으로 적는 수입·지출·이체로 저절로 바뀌어요."
                    else "실제 잔액과 다르면 지금 잔액을 고쳐요. 지금까지 적은 기록은 그대로 두고 잔액만 맞춰요.",
                    fontSize = 12.sp,
                    color = DonColors.InkMuted,
                )
            }
            if (type != AccountType.CASH) {
                AlertSourceCard(
                    rules = rules,
                    pkg = pkg,
                    onPkg = { pkg = it },
                    tails = tails,
                    onRemoveTail = { t -> tails = tails - t },
                    digits = digits,
                    onDigits = { digits = it },
                    onAddDigits = ::addDigits,
                    words = words,
                    onRemoveWord = { r -> words = words - r },
                    word = word,
                    onWord = { word = it.take(30) },
                    wordApp = wordApp,
                    onWordApp = { wordApp = it },
                    onAddWord = ::addWord,
                )
            }
            if (existing != null) {
                FormCard {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text("숨기기", fontSize = 15.sp, color = DonColors.Ink)
                            Text("다 쓴 통장·해지한 카드. 기록은 남고 합계에서 빠져요.", fontSize = 12.sp, color = DonColors.InkMuted)
                        }
                        Switch(checked = hidden, onCheckedChange = { hidden = it })
                    }
                }
                if (onDelete != null) TextButton(onClick = { confirmDelete = true }, color = DonColors.Warn) { Text("이 자산 지우기") }
            }
        }
        BottomBar {
            Button(
                onClick = {
                    // "추가"를 안 누르고 저장해도 적어 둔 것은 넣는다
                    addDigits()
                    addWord()
                    val v = opening.toLongOrNull() ?: 0
                    val signed = if (type == AccountType.CARD || (debt && !type.grows)) -v else v
                    onSave(
                        (existing ?: AccountEntity(name = "", type = type.name, opening = 0, sortOrder = 0)).copy(
                            name = name.trim(),
                            type = type.name,
                            opening = if (existing == null) signed else existing.opening,
                            packageName = pkg,
                            hidden = hidden,
                            tails = AccountHints.encode(tails),
                            words = AccountWords.encode(words),
                        ),
                        if (existing == null) null else signed,
                    )
                    onBack()
                },
                enabled = name.isNotBlank(),
                modifier = Modifier.fillMaxWidth(),
            ) { Text("저장") }
        }
    }
    if (confirmDelete && onDelete != null) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text("자산을 지울까요?") },
            text = { Text("이 자산으로 적은 기록은 남고, 자산만 '선택 안 함'으로 바뀌어요. 쓰지 않는 자산은 숨기기를 추천해요.") },
            confirmButton = { TextButton(onClick = { onDelete(); onBack() }, color = DonColors.Warn) { Text("지우기") } },
            dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text("취소") } },
        )
    }
}

/** 이 통장으로 오는 알림: 앱 · 카드/계좌 끝 번호 · 알림 속 글자. 등록한 알림은 묻지 않고 이 통장에 적는다 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun AlertSourceCard(
    rules: List<AppRuleEntity>,
    pkg: String?,
    onPkg: (String?) -> Unit,
    tails: List<String>,
    onRemoveTail: (String) -> Unit,
    digits: String,
    onDigits: (String) -> Unit,
    onAddDigits: () -> Unit,
    words: List<AccountWords.Rule>,
    onRemoveWord: (AccountWords.Rule) -> Unit,
    word: String,
    onWord: (String) -> Unit,
    wordApp: String?,
    onWordApp: (String?) -> Unit,
    onAddWord: () -> Unit,
) {
    val apps = rules.filter { it.enabled }
    fun appName(p: String) = rules.firstOrNull { it.packageName == p }?.displayName ?: p
    FormCard("이 통장으로 오는 알림") {
        Text("등록해 두면 그 알림은 묻지 않고 이 통장에 적고, AI도 어디서 온 알림인지 알고 판단해요.", fontSize = 12.sp, color = DonColors.InkMuted)
        if (apps.isNotEmpty()) {
            Text("이 앱 알림은 이 통장", fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = DonColors.InkSoft)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                FilterChip(selected = pkg == null, onClick = { onPkg(null) }, label = { Text("연결 안 함") })
                apps.forEach { r -> FilterChip(selected = pkg == r.packageName, onClick = { onPkg(r.packageName) }, label = { Text(r.displayName) }) }
            }
        }
        Text("카드·계좌 끝 번호 (알림에 찍히는 숫자)", fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = DonColors.InkSoft)
        if (tails.isNotEmpty()) {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                tails.forEach { t -> FilterChip(selected = true, onClick = { onRemoveTail(t) }, label = { Text("${AccountHints.label(t)}  ✕") }) }
            }
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            OutlinedTextField(
                value = digits,
                onValueChange = { onDigits(it.filter { c -> c.isDigit() }.take(6)) },
                label = { Text("끝 3~6자리") },
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                modifier = Modifier.weight(1f),
            )
            Spacer(Modifier.width(8.dp))
            SmallButton(onClick = onAddDigits, enabled = digits.length >= 3) { Text("번호 추가") }
        }
        Text("알림에 이 글자가 있으면 (예: 다른 앱 알림의 은행 이름·통장 별명)", fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = DonColors.InkSoft)
        if (words.isNotEmpty()) {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                words.forEach { r ->
                    FilterChip(selected = true, onClick = { onRemoveWord(r) }, label = { Text("${r.packageName?.let(::appName) ?: "어느 앱이든"} · ${r.word}  ✕") })
                }
            }
        }
        if (apps.isNotEmpty()) {
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.horizontalScroll(rememberScrollState())) {
                FilterChip(selected = wordApp == null, onClick = { onWordApp(null) }, label = { Text("어느 앱이든") })
                apps.forEach { r -> FilterChip(selected = wordApp == r.packageName, onClick = { onWordApp(r.packageName) }, label = { Text("${r.displayName}만") }) }
            }
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            OutlinedTextField(value = word, onValueChange = onWord, label = { Text("글자 (두 글자 이상)") }, singleLine = true, modifier = Modifier.weight(1f))
            Spacer(Modifier.width(8.dp))
            SmallButton(onClick = onAddWord, enabled = word.trim().length >= 2) { Text("글자 추가") }
        }
    }
}

/**
 * 순자산 = 쓰는 돈(현금·통장) + 저축·투자 − 부채(카드값 등).
 * 생활비 통장만 넣으면 이번 달 쓸 돈과 다를 게 없으니, 저축·투자가 없을 때는 넣어 보라고 권한다.
 */
@Composable
private fun NetWorthCard(balances: List<AccountBalance>, canTransfer: Boolean, onTransfer: () -> Unit) {
    val net = AccountBalances.net(balances)
    val spend = AccountBalances.spending(balances)
    val grow = AccountBalances.growing(balances)
    val debt = AccountBalances.debts(balances)
    RealCard("순자산") {
        Text((if (net < 0) "−" else "") + won(kotlin.math.abs(net)), fontSize = 30.sp, fontWeight = FontWeight.Bold, color = DonColors.Ink)
        // 쓰는 돈과 저축·투자의 몫
        if (spend + grow > 0) {
            Row(Modifier.fillMaxWidth().height(8.dp).clip(RoundedCornerShape(4.dp)).background(DonColors.Line)) {
                if (spend > 0) Box(Modifier.weight(spend.toFloat()).fillMaxSize().background(DonColors.Real))
                if (grow > 0) Box(Modifier.weight(grow.toFloat()).fillMaxSize().background(DonColors.Good))
            }
        }
        Row(Modifier.fillMaxWidth().card(DonColors.SurfaceAlt, 12.dp).padding(vertical = 12.dp)) {
            NetPart("쓰는 돈", "현금·통장", "+" + won(spend), DonColors.Real)
            NetPart("저축·투자", "예금·적금·주식", "+" + won(grow), DonColors.Good)
            NetPart("부채", "카드값 등", "−" + won(debt), DonColors.Expense)
        }
        // 순자산으로 뭘 할 수 있는지
        if (net > 0) WorthLine(net)
        if (grow == 0L) {
            Text(
                "지금은 쓰는 돈만 들어 있어요. 적금·주식·보증금처럼 모아 둔 돈도 아래 \"저축·투자\"에 넣어야 진짜 순자산이에요.",
                fontSize = 12.sp,
                color = DonColors.Good,
                fontWeight = FontWeight.SemiBold,
            )
        }
        if (canTransfer) SubButton(onClick = onTransfer, modifier = Modifier.fillMaxWidth()) { Text("이체 적기 (통장 → 현금, 카드값 내기)") }
    }
}

@Composable
private fun androidx.compose.foundation.layout.RowScope.NetPart(label: String, sub: String, amount: String, color: androidx.compose.ui.graphics.Color) {
    Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
        Text(label, fontSize = 12.sp, color = DonColors.InkSoft, fontWeight = FontWeight.SemiBold)
        Text(sub, fontSize = 10.sp, color = DonColors.InkMuted)
        Text(amount, fontSize = 13.sp, fontWeight = FontWeight.Bold, color = color, maxLines = 1)
    }
}
