package com.simbio.don.app.ai

import android.content.Context
import com.simbio.don.app.data.AccountEntity
import com.simbio.don.app.data.AskGuess
import com.simbio.don.app.data.AskKind
import com.simbio.don.app.data.DonRepository
import com.simbio.don.app.data.EntryEntity
import com.simbio.don.app.data.ReviewItemEntity
import com.simbio.don.app.data.toParsed
import com.simbio.don.budget.Category
import com.simbio.don.budget.EntryType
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
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId

/**
 * 애매한 알림을 앱 안 AI가 정한다 (0.43, 켤 때만 · 내 AI 키로).
 *
 * 앱 규칙으로 못 정한 것만: 비서가 물어보는 알림, 통장을 짐작해 적은 알림 기록.
 * AI가 확실하다고 하면 그대로 적고 **기억한다** (같은 앱의 같은 모양 알림은 다음부터 AI 없이 같은 답 — 비서 답·고친 것과 같은 곳).
 * 확실하지 않으면 짐작만 바꿔 두고 사용자가 누르게 한다.
 *
 * 보내는 것: 앱 이름, 들어옴·나감, 금액, 시각, 상대(가게 이름 · 사람이면 이름 대신 "사람"/"나" · 은행·증권사 이름),
 *           알림에 보인 금융사 이름, 앱의 짐작, 내 자산 이름·종류.
 * 보내지 않는 것: 알림 원문, 사람 이름, 계좌·카드 끝자리, 메모, 잔액.
 */
object NotifJudge {
    private const val PREFS = "ai_judge"
    private const val MAX_PER_RUN = 6
    private const val LOG_MAX = 30

    private fun prefs(c: Context) = c.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun on(c: Context): Boolean = prefs(c).getBoolean("on", false)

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

    private fun judged(c: Context): Set<String> = prefs(c).getStringSet("judged", emptySet()).orEmpty()

    private fun markJudged(c: Context, key: String) {
        val next = (judged(c) + key).toList().takeLast(400).toSet()
        prefs(c).edit().putStringSet("judged", next).apply()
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
            if (key in done) continue
            tried++
            val r = ask(c, question(q, q.toParsed(), repo, accounts, apps)) ?: return@withLock decided
            markJudged(c, key)
            if (applyQuestion(c, repo, q, r, accounts, apps)) decided++
        }
        for (e in repo.guessedAccountEntries(now.toLocalDate())) {
            if (tried >= MAX_PER_RUN) break
            val key = "e:${e.id}"
            if (key in done) continue
            tried++
            val p = e.toPayment()
            val r = ask(c, accountQuestion(e, p, repo, accounts, apps)) ?: return@withLock decided
            markJudged(c, key)
            val acc = r.optString("account").let { n -> find(accounts, n) }
            if (r.optBoolean("sure") && acc != null) {
                val learned = repo.settleAccount(e.id, acc.id)
                addLog(c, line(now, apps[e.packageName], e.amount, e.label) + " → ${acc.name}" + (learned?.let { " · ${it.what}" } ?: ""))
                decided++
            }
        }
        decided
    }

    private fun EntryEntity.toPayment() = ParsedPayment(
        packageName.orEmpty(), if (type == EntryType.INCOME.name) RuleAction.INCOME else RuleAction.SPEND, amount, label,
        Instant.ofEpochSecond(postedAtEpochSecond ?: 0).atZone(ZoneId.systemDefault()).toLocalDateTime(), rawText.orEmpty(), nameUnknown,
    )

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

    private val ACCOUNT_SCHEMA = mapOf(
        "type" to "object",
        "properties" to mapOf("account" to mapOf("type" to "string"), "sure" to mapOf("type" to "boolean"), "why" to mapOf("type" to "string")),
        "required" to listOf("account", "sure", "why"),
        "additionalProperties" to false,
    )

    suspend fun question(q: ReviewItemEntity, p: ParsedPayment, repo: DonRepository, accounts: List<AccountEntity>, apps: Map<String, String>): AiRequest {
        val names = accounts.associate { it.id to it.name }
        val g = AskGuess.decode(q.guess)
        val o = base(p, counterparty(p, repo), apps)
            .put("app_guess", JSONObject().put("kind", g?.kind?.name ?: "").put("from", g?.from?.let(names::get) ?: "").put("to", g?.to?.let(names::get) ?: "").put("why", g?.why.orEmpty()))
            .put("accounts", accountsJson(accounts, apps))
        return AiRequest(SYSTEM, o.toString(), QUESTION_SCHEMA, maxTokens = 1_500, quick = true)
    }

    suspend fun accountQuestion(e: EntryEntity, p: ParsedPayment, repo: DonRepository, accounts: List<AccountEntity>, apps: Map<String, String>): AiRequest {
        val names = accounts.associate { it.id to it.name }
        val o = base(p, counterparty(p, repo), apps)
            .put("kind", e.type)
            .put("app_guessed_account", e.accountId?.let(names::get) ?: "")
            .put("accounts", accountsJson(accounts, apps))
        val system = SYSTEM.lines().first() + "\n이 돈이 어느 내 계좌(카드)에서 나갔거나 들어왔는지만 골라. account는 accounts의 name 그대로, 모르면 \"\". " +
            "알림 앱의 계좌·알림에 보인 금융사 이름을 먼저 봐. sure는 분명할 때만 true. why는 한국어 한 문장."
        return AiRequest(system, o.toString(), ACCOUNT_SCHEMA, maxTokens = 800, quick = true)
    }

    private fun find(accounts: List<AccountEntity>, name: String?): AccountEntity? {
        val n = name?.trim().orEmpty()
        if (n.isBlank()) return null
        return accounts.firstOrNull { it.name == n } ?: accounts.filter { it.name.contains(n) || n.contains(it.name) }.singleOrNull()
    }

    private suspend fun applyQuestion(c: Context, repo: DonRepository, q: ReviewItemEntity, r: JSONObject, accounts: List<AccountEntity>, apps: Map<String, String>): Boolean {
        val kind = AskKind.entries.firstOrNull { it.name == r.optString("kind") && it != AskKind.SETTLE } ?: return false
        val from = find(accounts, r.optString("from_account"))?.id
        val to = find(accounts, r.optString("to_account"))?.id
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
        val names = accounts.associate { it.id to it.name }
        val ends = listOfNotNull(g.from?.let(names::get), g.to?.let(names::get)).joinToString(" → ")
        val now = LocalDateTime.now()
        addLog(c, line(now, apps[q.packageName], q.amount, q.label.let { if (SelfTransfer.PERSON.matches(it.removeSuffix("님"))) "사람" else it }) +
            " → ${kind.label}" + (if (ends.isNotBlank()) " ($ends)" else "") + " · 기억함")
        return true
    }
}
