package com.simbio.don.app.ai

import android.content.Context
import com.simbio.don.app.data.AccountEntity
import com.simbio.don.app.data.AskGuess
import com.simbio.don.app.data.AskKind
import com.simbio.don.app.data.DonRepository
import com.simbio.don.app.data.ReviewItemEntity
import com.simbio.don.app.data.toParsed
import com.simbio.don.budget.Category
import com.simbio.don.budget.EntryType
import com.simbio.don.notify.InstitutionKind
import com.simbio.don.notify.Institutions
import com.simbio.don.notify.ParsedPayment
import com.simbio.don.notify.RuleAction
import com.simbio.don.notify.SelfTransfer
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.json.JSONArray
import org.json.JSONObject
import java.time.LocalDateTime

/**
 * 돈 알림을 앱 안 AI가 한 번 더 본다 (0.43 애매한 알림 → 0.49 **모든 돈 알림**, 내 AI 키로 · 끌 수 있음).
 *
 * 1. 비서가 물어보는 알림: AI가 확실하면 그대로 적고 기억, 아니면 짐작만 바꿔 두고 사용자가 누르게.
 * 2. 앱이 바로 적은 알림 기록 (지출·수입·이체, 0.49): 앱이 적은 것과 폰 안에서 읽은 칸을 보이고
 *    "이체인지 지출인지, 어느 내 계좌에서 나가 어디로 갔는지, 알림의 잔액이 어느 계좌 것인지, 분류"를 다시 정하게 한다.
 *    AI가 확실하다고 하고 앱과 다르면 고치고(다른 쪽 알림이 따로 적혔으면 한 건으로), 잔액은 그 계좌와 견준다.
 *    고친 것은 사용자가 고친 것과 같은 길로 **기억** — 같은 앱의 같은 모양 알림은 다음부터 AI 없이 그대로 적힌다.
 *    내 분류 규칙·기억한 답으로 적힌 알림은 다시 묻지 않는다.
 *
 * 보내는 것: 앱 이름·종류, 들어옴·나감, 금액, 시각, 앱이 읽은 종류, 상대(가게 이름 · 사람이면 이름 대신 "나"/"다른 사람" · 은행·증권사 이름),
 *           받는 은행·결제대행·결제 수단 은행·카드사·할부, 알림에 보인 '돈 말'(정해 둔 낱말 목록 중 보인 것만), 잔액이 있었는지(숫자는 안 보냄),
 *           앱이 적은 것, 내 자산 이름·종류.
 * 보내지 않는 것: 알림 원문, 사람 이름, 계좌·카드 끝자리, 메모, 잔액 숫자.
 */
object NotifJudge {
    private const val PREFS = "ai_judge"
    private const val MAX_PER_RUN = 8
    private const val LOG_MAX = 30

    private fun prefs(c: Context) = c.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    /** 0.49부터 기본으로 켬 (돈 알림마다 AI가 한 번 더 — 비오님 요청). 키가 있어야 돈다 */
    fun on(c: Context): Boolean = prefs(c).getBoolean("on", true)

    fun setOn(c: Context, on: Boolean) = prefs(c).edit().putBoolean("on", on).apply()

    /** 켜져 있고 키가 있을 때만 */
    fun ready(c: Context): Boolean = on(c) && (Ai.backendForTests != null || Ai.key(c) != null)

    /** AI가 정한 것 (새것부터, 사람이 읽을 줄) */
    fun log(c: Context): List<String> = runCatching {
        val a = JSONArray(prefs(c).getString("log", "[]"))
        (0 until a.length()).map { a.getString(it) }
    }.getOrDefault(emptyList())

    private fun addLog(c: Context, line: String) {
        val next = (listOf(line) + log(c)).take(LOG_MAX)
        prefs(c).edit().putString("log", JSONArray(next).toString()).apply()
    }

    private fun judged(c: Context): Set<String> = judgedList(c).toSet()

    /** 본 것 (오래된 것부터 — 1000개 넘으면 오래된 것부터 잊는다). 0.48까지는 순서 없는 묶음("judged") */
    private fun judgedList(c: Context): List<String> {
        val s = prefs(c).getString("judged_list", null) ?: return prefs(c).getStringSet("judged", emptySet()).orEmpty().toList()
        return runCatching { JSONArray(s).let { a -> (0 until a.length()).map { a.getString(it) } } }.getOrDefault(emptyList())
    }

    private fun markJudged(c: Context, key: String) {
        markAll(c, listOf(key))
    }

    private fun markAll(c: Context, keys: List<String>) {
        if (keys.isEmpty()) return
        synchronized(this) {
            val next = (judgedList(c) - keys.toSet() + keys).takeLast(1000)
            prefs(c).edit().putString("judged_list", JSONArray(next).toString()).apply()
        }
    }

    /** 사용자가 답하거나 고친 기록 — AI가 다시 보지 않는다 */
    fun userDecided(c: Context, entryIds: List<Long>) {
        markAll(c.applicationContext, entryIds.map { "r:$it" })
    }

    // ── 언제 ──

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val lock = Mutex()
    @Volatile private var job: Job? = null

    /** 알림이 적힌 뒤·앱을 열 때 — [wait] 동안 모았다가 한 번 (같은 돈의 다른 쪽 알림이 먼저 짝지어지게) */
    fun trigger(c: Context, wait: Long = 20_000) {
        val app = c.applicationContext
        if (!ready(app)) return
        job?.cancel()
        job = scope.launch {
            delay(wait)
            runCatching { run(app, DonRepository.get(app)) }
        }
    }

    // ── 한 번 돌기 ──

    /** 정한 수 (적었거나 통장을 정한 것). AI에 닿지 않으면 멈추고 다음에 다시 */
    suspend fun run(c: Context, repo: DonRepository, now: LocalDateTime = LocalDateTime.now()): Int = lock.withLock {
        if (!ready(c)) return@withLock 0
        val done = judged(c)
        val accounts = repo.accountsNow().filter { !it.hidden }
        if (accounts.isEmpty()) return@withLock 0
        val apps = repo.appRules.first().associate { it.packageName to it.displayName }
        var decided = 0
        var tried = 0
        for (q in repo.askItemsNow().sortedBy { it.postedAtEpochSecond }) {
            if (tried >= MAX_PER_RUN) break
            val key = "q:${q.id}:${q.amount}"
            // 확인 창에 띄워 사용자가 보고 있는 것은 먼저 정하지 않는다 (닫히면 다시 본다)
            if (key in done || com.simbio.don.app.notify.PayConfirm.holds(true, q.id)) continue
            tried++
            val r = ask(c, question(q, q.toParsed(), repo, accounts, apps)) ?: return@withLock decided
            markJudged(c, key)
            if (applyQuestion(c, repo, q, r, accounts, apps)) decided++
        }
        // 0.49: 앱이 바로 적은 돈 알림 — 하나씩 AI가 다시 보고, 확실하게 다르면 고치고 기억한다
        for (v in repo.aiReviewCandidates(now)) {
            if (tried >= MAX_PER_RUN) break
            val e = v.entry
            val key = "r:${e.id}"
            if (key in done || "e:${e.id}" in done || com.simbio.don.app.notify.PayConfirm.holds(false, e.id)) continue
            // 그 사이 다른 기록에 합쳐졌거나 고쳐졌으면 건너뛴다
            if (repo.entryNow(e.id) != e) continue
            tried++
            val r = ask(c, review(v, repo, accounts, apps)) ?: return@withLock decided
            markJudged(c, key)
            if (!r.optBoolean("sure")) continue
            val kind = AskKind.entries.firstOrNull { it.name == r.optString("kind") && it != AskKind.SETTLE } ?: continue
            val (from, to) = withSource(
                find(accounts, r.optString("from_account"))?.id,
                find(accounts, r.optString("to_account"))?.id,
                repo.registeredSource(accounts, v.p.rawText.ifBlank { v.p.label }, v.p.packageName, appToo = false)?.id,
                incoming = v.reading.income ?: (e.type == EntryType.INCOME.name),
            )
            val fix = DonRepository.AiFix(
                kind,
                from = from,
                to = to,
                balanceAccount = find(accounts, r.optString("balance_account"))?.id,
                category = r.optString("category").takeIf { id -> id.isNotBlank() && Category.entries.any { it.name == id } },
            )
            val res = repo.aiFixEntry(e, fix) ?: continue
            if (kind == AskKind.IGNORE || kind == AskKind.REFUND && repo.kindOf(e) != AskKind.REFUND) {
                addLog(c, line(now, apps[e.packageName], e.amount, shown(v)) + " · AI: ${kind.label} 같아요 — 그대로 뒀어요, 확인해 주세요")
            }
            if (res.changes.isEmpty()) continue
            addLog(c, line(now, apps[e.packageName], e.amount, shown(v)) + " → " + res.changes.joinToString(" · ") + (res.learned?.let { " · ${it.what}" } ?: ""))
            decided++
        }
        decided
    }

    /** 기록에 보일 이름 (사람 이름은 "사람") */
    private fun shown(v: DonRepository.AiView): String =
        v.p.label.takeIf { !SelfTransfer.PERSON.matches(it.removeSuffix("님").trim()) || !SelfTransfer.looksPerson(v.p) } ?: "사람"

    private fun line(now: LocalDateTime, app: String?, amount: Long, label: String) =
        "${now.monthValue}/${now.dayOfMonth} ${"%02d:%02d".format(now.hour, now.minute)} · ${app ?: "알림"} ${"%,d".format(amount)}원 '${label.take(12)}'"

    private suspend fun ask(c: Context, req: AiRequest): JSONObject? =
        when (val r = Ai.send(c, req)) {
            is AiReply.Ok -> runCatching { JSONObject(AiJson.stripFence(r.text)) }.getOrElse { JSONObject() }
            else -> null
        }

    /** 상대를 AI에 보일 모양으로: 사람 이름은 지우고 "나"/"사람", 금융사는 그 이름, 가게는 그대로 */
    suspend fun counterparty(p: ParsedPayment, repo: DonRepository): String {
        if (p.nameUnknown || p.label.isBlank()) return ""
        SelfTransfer.toFinancial(p)?.let { return "금융사: ${it.name}" }
        val who = p.label.trim().removeSuffix("님").substringBefore('(').trim()
        if (SelfTransfer.PERSON.matches(who) && SelfTransfer.looksPerson(p)) return if (repo.looksMine(p)) "사람: 나(예금주)" else "사람: 다른 사람"
        return "가게·회사: ${p.label.take(30)}"
    }

    private fun accountsJson(accounts: List<AccountEntity>, apps: Map<String, String>) = JSONArray().apply {
        accounts.forEach { a -> put(JSONObject().put("name", a.name).put("type", a.type).apply { a.packageName?.let { apps[it] }?.let { put("app", it) } }) }
    }

    private fun base(p: ParsedPayment, cp: String, apps: Map<String, String>) = JSONObject()
        .put("app", apps[p.packageName] ?: "알림 앱")
        .put("direction", if (p.action == RuleAction.INCOME) "들어옴" else "나감")
        .put("amount", p.amount)
        .put("time", "%02d:%02d".format(p.postedAt.hour, p.postedAt.minute))
        .put("counterparty", cp)
        .put("banks_seen_in_notification", JSONArray(Institutions.mentioned(p.rawText).map { it.name }.take(4)))

    private val SYSTEM = """
        너는 가계부 앱 "Midas"가 은행·카드·증권 앱 알림을 정리할 때 돕는 판단기야. 알림 원문은 없고 앱이 읽은 칸만 있어.
        이 돈이 무엇인지 정해. kind:
        SPEND 지출(가게·남에게 쓴 돈), INCOME 수입(남이 보낸 돈·이자), SALARY 월급, TRANSFER 내 계좌끼리 옮긴 돈,
        SAVINGS 적금·저축으로 옮김, CARD_BILL 카드값, CASH 현금 뽑기, CHARGE 페이·머니 충전, REFUND 환불, IGNORE 돈이 안 움직인 알림.
        - 상대가 "금융사: ○○"(은행·증권사 이름만)이거나 "사람: 나(예금주)"면 내 계좌끼리(TRANSFER). 증권사로 옮긴 돈은 TRANSFER.
        - from_account·to_account는 반드시 accounts의 name 중에서 그대로 골라. 모르면 "". 나간 돈이면 from은 이 알림 앱의 계좌, 들어온 돈이면 to가 이 알림 앱의 계좌야.
        - source_account가 있으면 사용자가 등록해 둔 '이 알림이 온 통장'이야. 나간 돈이면 from, 들어온 돈이면 to를 그 통장으로 해.
        - category는 지출·수입일 때 분류 id (FOOD, CAFE, DELIVERY, TRANSPORT, SHOPPING, LIVING, HEALTH, CULTURE, EVENT, EDUCATION, BILLS, ETC / SALARY, SIDE_INCOME, ALLOWANCE, INTEREST, OTHER_INCOME), 아니면 "".
        - sure는 칸들만 보고 분명할 때만 true. 헷갈리면 false (그러면 사용자에게 물어봐).
        - why는 한국어 한 문장.
    """.trimIndent()

    private val QUESTION_SCHEMA = mapOf(
        "type" to "object",
        "properties" to mapOf(
            "kind" to mapOf("type" to "string", "enum" to AskKind.entries.filter { it != AskKind.SETTLE }.map { it.name }),
            "from_account" to mapOf("type" to "string"),
            "to_account" to mapOf("type" to "string"),
            "category" to mapOf("type" to "string"),
            "sure" to mapOf("type" to "boolean"),
            "why" to mapOf("type" to "string"),
        ),
        "required" to listOf("kind", "from_account", "to_account", "category", "sure", "why"),
        "additionalProperties" to false,
    )


    suspend fun question(q: ReviewItemEntity, p: ParsedPayment, repo: DonRepository, accounts: List<AccountEntity>, apps: Map<String, String>): AiRequest {
        val names = accounts.associate { it.id to it.name }
        val g = AskGuess.decode(q.guess)
        val o = base(p, counterparty(p, repo), apps)
            .put("app_guess", JSONObject().put("kind", g?.kind?.name ?: "").put("from", g?.from?.let(names::get) ?: "").put("to", g?.to?.let(names::get) ?: "").put("why", g?.why.orEmpty()))
            .put("accounts", accountsJson(accounts, apps))
            .putSource(repo, accounts, p)
        return AiRequest(SYSTEM, o.toString(), QUESTION_SCHEMA, maxTokens = 1_500, quick = true)
    }

    // ── 0.49: 앱이 적은 돈 알림 다시 보기 ──

    /** 알림 글에서 찾아 보낼 '돈 말' (이 목록에 있는 낱말만 — 알림 원문·이름은 안 보낸다) */
    val MONEY_WORDS = listOf(
        "출금", "입금", "이체", "송금", "자동이체", "타행", "오픈뱅킹", "펌뱅킹", "결제", "승인", "간편결제", "체크", "신용", "일시불", "할부",
        "취소", "환불", "카드대금", "결제대금", "카드값", "충전", "머니", "포인트", "적금", "예금", "저축", "만기", "해지", "이자", "급여", "월급",
        "상여", "캐시백", "환급", "현금", "ATM", "인출", "CMA", "증권", "주식", "펀드", "대출", "상환", "보험", "관리비", "공과금", "통신",
        "월세", "해외", "외화", "환전", "내계좌", "내 계좌", "모임통장", "정산", "더치페이", "용돈", "회비", "예약", "실패",
    )

    private fun kindName(k: InstitutionKind?): String = when (k) {
        InstitutionKind.BANK -> "은행"
        InstitutionKind.CARD -> "카드사"
        InstitutionKind.PAY -> "페이"
        InstitutionKind.INVEST -> "증권사"
        else -> "문자·기타"
    }

    private val REVIEW_SYSTEM = """
        너는 가계부 앱 "Midas"가 은행·카드·페이·증권 앱 알림을 적은 뒤 한 번 더 확인하는 검토기야.
        알림 원문은 없고, 폰 안에서 읽은 칸과 앱이 적은 것(recorded)만 있어. 이 돈이 무엇인지, 어느 내 계좌(카드)에서 나가 어디로 갔는지,
        알림의 잔액이 어느 내 계좌 것인지 정해.
        kind: SPEND 지출(가게·남에게 쓴 돈), FIXED 고정 지출, INCOME 수입(남이 보낸 돈·이자), SALARY 월급, TRANSFER 내 계좌끼리 옮긴 돈,
        SAVINGS 적금·저축으로 옮김, CARD_BILL 카드값, CASH 현금 뽑기, CHARGE 페이·머니 충전, REFUND 환불, IGNORE 돈이 안 움직인 알림.
        - direction이 나감이면 SPEND·FIXED·TRANSFER·SAVINGS·CARD_BILL·CASH·CHARGE 중에서, 들어옴이면 INCOME·SALARY·TRANSFER·REFUND 중에서 골라.
        - source_account가 있으면 사용자가 등록해 둔 '이 알림이 온 통장'이야. 나감이면 from, 들어옴이면 to를 그 통장으로 해.
        - 상대가 "금융사: ○○"(은행·증권사 이름만)이거나 "사람: 나(예금주)"이면 내 계좌끼리(TRANSFER). 증권사로 옮긴 돈도 TRANSFER.
          "사람: 다른 사람"이면 나감은 SPEND, 들어옴은 INCOME.
        - 가게·결제대행(payment_gateway)·카드사 결제면 SPEND. 카드사로 나간 "카드대금·결제대금"은 CARD_BILL, ATM·현금 인출은 CASH, 페이·머니 충전은 CHARGE.
        - from_account·to_account·balance_account는 반드시 accounts의 name 중에서 그대로 골라. 모르면 "".
          나간 돈이면 from_account가 돈이 빠진 내 계좌(보통 이 알림 앱의 계좌, paid_with에 은행·카드가 보이면 그쪽), 들어온 돈이면 to_account가 돈이 들어온 내 계좌.
          내 계좌끼리면 반대쪽(counter_bank·상대 금융사)의 내 계좌도 골라. 지출이면 to_account는 "".
        - balance_account: balance_in_notification이 true면 그 잔액이 어느 내 은행·현금 계좌 것인지 (보통 돈이 빠지거나 들어온 계좌, 신용카드면 ""). false면 "".
        - category: SPEND·FIXED면 지출 분류 id (FOOD, CAFE, DELIVERY, TRANSPORT, SHOPPING, LIVING, HEALTH, CULTURE, EVENT, EDUCATION, BILLS, ETC),
          INCOME이면 수입 분류 id (SIDE_INCOME, ALLOWANCE, INTEREST, OTHER_INCOME), 아니면 "". 모르면 recorded 값 그대로.
        - recorded가 맞으면 같은 값을 그대로 돌려줘. sure는 칸들만 보고 분명할 때만 true — 헷갈리면 false (그러면 앱이 적은 대로 둔다).
        - why는 한국어 한 문장.
    """.trimIndent()

    private val REVIEW_SCHEMA = mapOf(
        "type" to "object",
        "properties" to mapOf(
            "kind" to mapOf("type" to "string", "enum" to AskKind.entries.filter { it != AskKind.SETTLE }.map { it.name }),
            "from_account" to mapOf("type" to "string"),
            "to_account" to mapOf("type" to "string"),
            "balance_account" to mapOf("type" to "string"),
            "category" to mapOf("type" to "string"),
            "sure" to mapOf("type" to "boolean"),
            "why" to mapOf("type" to "string"),
        ),
        "required" to listOf("kind", "from_account", "to_account", "balance_account", "category", "sure", "why"),
        "additionalProperties" to false,
    )

    /** 앱이 적은 돈 알림 한 건을 AI에 보일 모양 (원문·사람 이름·끝자리·잔액 숫자는 빼고) */
    suspend fun review(v: DonRepository.AiView, repo: DonRepository, accounts: List<AccountEntity>, apps: Map<String, String>): AiRequest {
        val names = accounts.associate { it.id to it.name }
        val r = v.reading
        val e = v.entry
        val kind = repo.kindOf(e)
        val transfer = e.type == EntryType.TRANSFER.name
        val income = r.income ?: (e.type == EntryType.INCOME.name)
        val words = MONEY_WORDS.filter { it in v.p.rawText }.distinct()
        val recorded = JSONObject()
            .put("kind", kind.name)
            .put("from_account", (if (transfer || !income) e.accountId else null)?.let(names::get) ?: "")
            .put("to_account", (if (transfer) e.toAccountId else if (income) e.accountId else null)?.let(names::get) ?: "")
            .put("category", if (transfer) "" else e.category)
        val o = base(v.p, counterparty(v.p, repo), apps)
            .put("direction", if (income) "들어옴" else "나감")
            .put("app_kind", kindName(r.sourceKind))
            .put("app_read_as", r.kind.label)
            .put("money_words", JSONArray(words))
            .put("balance_in_notification", r.balanceAfter != null)
            .apply {
                r.counterBank?.let { put("counter_bank", it) }
                r.gateway?.let { put("payment_gateway", it) }
                if (r.paidWith.isNotEmpty()) put("paid_with", JSONArray(r.paidWith.take(4)))
                r.creditCard?.let { put("credit_card_company", it) }
                r.installmentMonths?.let { put("installment_months", it) }
                r.foreign?.let { put("foreign_currency", it.substringBefore(' ')) }
            }
            .put("recorded", recorded)
            .put("accounts", accountsJson(accounts, apps))
            .putSource(repo, accounts, v.p)
        return AiRequest(REVIEW_SYSTEM, o.toString(), REVIEW_SCHEMA, maxTokens = 1_500, quick = true)
    }

    /**
     * 사용자가 통장에 등록해 둔 끝 번호·글자로 '이 알림이 온 통장'이 정해지면 그 이름만 알려 준다
     * (끝 번호와 알림 글은 보내지 않는다 — 맞춰 보는 것은 폰 안에서).
     */
    private fun JSONObject.putSource(repo: DonRepository, accounts: List<AccountEntity>, p: ParsedPayment): JSONObject = apply {
        repo.registeredSource(accounts, p.rawText.ifBlank { p.label }, p.packageName, appToo = false)?.let { put("source_account", it.name) }
    }

    /** AI가 고른 보낸·받은 곳에 등록해 둔 '알림이 온 통장'을 얹는다 (등록한 것이 AI 짐작보다 확실하다) */
    private fun withSource(from: Long?, to: Long?, source: Long?, incoming: Boolean): Pair<Long?, Long?> = when {
        source == null -> from to to
        incoming -> from.takeIf { it != source } to source
        else -> source to to.takeIf { it != source }
    }

    private fun find(accounts: List<AccountEntity>, name: String?): AccountEntity? {
        val n = name?.trim().orEmpty()
        if (n.isBlank()) return null
        return accounts.firstOrNull { it.name == n } ?: accounts.filter { it.name.contains(n) || n.contains(it.name) }.singleOrNull()
    }

    private suspend fun applyQuestion(c: Context, repo: DonRepository, q: ReviewItemEntity, r: JSONObject, accounts: List<AccountEntity>, apps: Map<String, String>): Boolean {
        val kind = AskKind.entries.firstOrNull { it.name == r.optString("kind") && it != AskKind.SETTLE } ?: return false
        val (from, to) = withSource(
            find(accounts, r.optString("from_account"))?.id,
            find(accounts, r.optString("to_account"))?.id,
            repo.registeredSource(accounts, q.rawText, q.packageName, appToo = false)?.id,
            incoming = q.action == RuleAction.INCOME.name || q.action == RuleAction.REFUND.name,
        )
        val cat = r.optString("category").takeIf { id -> id.isNotBlank() && Category.entries.any { it.name == id } }
        val why = r.optString("why").take(80)
        val old = AskGuess.decode(q.guess)
        // AI가 비운 쪽은 앱이 아는 쪽으로 (이 알림 앱의 계좌)
        val g = AskGuess(kind, from ?: old?.from, to ?: old?.to, cat ?: old?.category?.takeIf { old.kind == kind }, why = "AI: $why")
        if (!r.optBoolean("sure")) {
            repo.updateAskGuess(q.id, g.copy(why = "AI 짐작: $why"))
            return false
        }
        repo.answerAsk(q.id, g, remember = true)
        com.simbio.don.app.notify.PayConfirm.cancel(c, com.simbio.don.app.notify.PayConfirm.Key(true, q.id))
        val names = accounts.associate { it.id to it.name }
        val ends = listOfNotNull(g.from?.let(names::get), g.to?.let(names::get)).joinToString(" → ")
        val now = LocalDateTime.now()
        addLog(c, line(now, apps[q.packageName], q.amount, q.label.let { if (SelfTransfer.PERSON.matches(it.removeSuffix("님"))) "사람" else it }) +
            " → ${kind.label}" + (if (ends.isNotBlank()) " ($ends)" else "") + " · 기억함")
        return true
    }
}
