package com.simbio.don.notify

import java.time.LocalDateTime

data class ParsedPayment(
    val packageName: String,
    val action: RuleAction,
    val amount: Long,
    val label: String,
    val postedAt: LocalDateTime,
    /** 알림 제목과 본문 (줄바꿈으로 이음) */
    val rawText: String,
    /** 알림에서 가게(보낸 사람) 이름을 못 찾아 [label]이 "○○카드 결제"처럼 앱 이름인 것 */
    val nameUnknown: Boolean = false,
    /** 외화 결제·환전이면 외화 금액 ([amount]는 원화: 알림의 원화 금액, 없으면 환율로 바꾼 것) */
    val foreign: Foreign? = null,
    /** 알림에 원화 금액이 없어 어림 환율로 바꿨음 (나중에 환율을 받으면 다시 바꾼다) */
    val rateGuess: Boolean = false,
    /** 알림에 적힌 거래 뒤 잔액 ("잔액 1,234,000원") — 앱 잔액과 견준다 */
    val balanceAfter: Long? = null,
)

sealed interface ParseResult {
    /** 고르지 않은 앱이거나 꺼진 앱 — 본문을 보지 않는다 */
    data object NotWatched : ParseResult

    /** 무시 키워드에 걸렸거나 금액이 없음 */
    data object Ignored : ParseResult

    data class Payment(val payment: ParsedPayment) : ParseResult

    /** 금액은 있는데 어떤 키워드에도 안 걸림 → 확인함으로 */
    data class Unclassified(val payment: ParsedPayment) : ParseResult
}

object NotificationParser {
    private val AMOUNT = Regex("""(\d{1,3}(?:,\d{3})+|\d+)\s*원""")

    /** "₩1,800 결제 완료" (삼성 월렛)처럼 "원" 없이 ₩만 붙은 금액 */
    private val WON_SIGN = Regex("""[₩￦]\s*(\d{1,3}(?:,\d{3})+|\d+)""")

    private val TRADE = Regex("""체결|매수|매도|주문\s*(?:접수|완료|정정|취소)|예약주문""")
    private val TRADE_MONEY_OUT = listOf("출금", "이체", "송금", "결제", "승인")

    /** 이 단어가 금액 바로 앞에 있으면 결제 금액이 아니다 */
    private val NON_PAYMENT_PREFIXES = listOf("잔액", "잔고", "예수금", "누적", "한도", "포인트", "적립", "잔여", "가능금액", "가능 금액", "출금가능", "남은")

    /**
     * [rates]: 받아 둔 환율 (통화 → 1단위에 원). 외화만 적힌 알림은 이걸로 원화로 바꾸고, 없으면 [Currencies.FALLBACK] 어림.
     */
    fun parse(n: RawNotification, rules: List<AppRule>, rates: Map<String, Double> = emptyMap()): ParseResult {
        val rule = rules.firstOrNull { it.packageName == n.packageName && it.enabled } ?: return ParseResult.NotWatched
        val body = "${n.title} ${n.text}"
        // 환전 규칙이 생기기 전에 저장한 앱 규칙에도 기본 환전 낱말을
        val keywordRules = if (rule.keywordRules.any { it.action == RuleAction.EXCHANGE }) rule.keywordRules
        else rule.keywordRules + KeywordRule(AppRule.EXCHANGE_KEYWORDS, RuleAction.EXCHANGE)

        // 주식 매수·매도 체결·주문 알림은 증권 계좌 안에서 돈이 주식으로 바뀐 것 — 지출·수입이 아니다 (배당금 입금은 그대로 수입)
        if (TRADE.containsMatchIn(body) && TRADE_MONEY_OUT.none { it in body }) return ParseResult.Ignored

        val action = RuleAction.entries.firstOrNull { action ->
            keywordRules.any { r -> r.action == action && r.keywords.any { it.isNotBlank() && it in body } }
        } ?: personToPerson(body)
        if (action == RuleAction.IGNORE) return ParseResult.Ignored

        val won = extractAmount(body)
        val foreign = Currencies.find(body)
        val rate = foreign?.let { rates[it.currency] }
        val amount = won ?: foreign?.let { f -> (rate ?: Currencies.FALLBACK[f.currency])?.let { f.toWon(it) } }?.takeIf { it > 0 }
            ?: return ParseResult.Ignored
        val act = action ?: RuleAction.SPEND
        val merchant = MerchantExtractor.extract(n.title, n.text, rule.displayName, rule.merchantSpot)
        val raw = listOf(n.title, n.text).filter { it.isNotBlank() }.joinToString("\n")
        val exchange = act == RuleAction.EXCHANGE
        // 가게 대신 결제대행사(토스페이)·VAN만 적혀 있으면 그 이름으로 (가게는 모름 — 다른 앱 알림이 오면 그 가게로)
        val gateway = if (merchant.isBlank() && !exchange) Merchants.findGateway(body) else null
        val label = when {
            exchange -> fallbackLabel(rule.displayName, act, foreign)
            merchant.isNotBlank() -> merchant
            gateway == "VAN" -> "체크카드 결제"
            gateway != null && act == RuleAction.SPEND -> "$gateway 결제"
            else -> fallbackLabel(rule.displayName, act, foreign)
        }
        val payment = ParsedPayment(
            n.packageName, act, amount, label.take(40), n.postedAt, raw, merchant.isBlank() && !exchange,
            foreign = foreign,
            rateGuess = won == null && foreign != null && rate == null,
            balanceAfter = extractBalance(body),
        )
        return if (action == null) ParseResult.Unclassified(payment) else ParseResult.Payment(payment)
    }

    // 사람끼리 보낸 돈 (토스·카카오뱅크 말투): "김철수님이 50,000원을 보냈어요" = 받음, "김철수님에게 30,000원을 보냈어요" = 보냄
    private val RECEIVED = Regex("""님이\s*(?:\d{1,3}(?:,\d{3})+|\d+)\s*원을?\s*(?:보냈|보내)|(?:받았어요|들어왔어요|받으셨)""")
    private val SENT = Regex("""님(?:에게|께)\s*(?:\d{1,3}(?:,\d{3})+|\d+)\s*원을?\s*(?:보냈|보내)""")

    /** 키워드에 안 걸린 알림 중 사람끼리 주고받은 돈 */
    private fun personToPerson(body: String): RuleAction? = when {
        RECEIVED.containsMatchIn(body) -> RuleAction.INCOME
        SENT.containsMatchIn(body) -> RuleAction.SPEND
        else -> null
    }

    private val BALANCE = Regex("""(?:잔액|잔고|통장잔액|계좌잔액|예수금)(?:\s*\([^)]*\))?\s*[:：]?\s*(-?\d{1,3}(?:,\d{3})+|-?\d+)\s*원?""")

    /** 거래 뒤 잔액 ("잔액 1,234,000원") */
    fun extractBalance(text: String): Long? =
        BALANCE.find(text)?.groupValues?.get(1)?.replace(",", "")?.toLongOrNull()

    /** 입금·출금·결제 같은 말 바로 뒤 금액 ("입금 200,000원", "출금200,000") — 이게 있으면 먼저 */
    private val ACTION_AMOUNT = Regex("""(?:입금|출금|결제|승인|송금|이체|사용|취소|환불|보냈|받았)\s*(?:금액)?\s*[:：]?\s*(\d{1,3}(?:,\d{3})+|\d+(?=\s*원))""")

    /**
     * 결제·입금 금액. 잔액·한도·포인트처럼 앞에 붙은 말로 금액이 아닌 것은 빼고, 거래 뒤 잔액과 같은 숫자도 뺀다
     * (잔액이 금액으로 잡히면 "20만 원 입금"이 "200,995원"처럼 잘못 적힌다).
     */
    fun extractAmount(text: String): Long? {
        val balance = extractBalance(text)
        fun ok(m: MatchResult): Boolean {
            val before = text.substring(maxOf(0, m.range.first - 10), m.range.first).substringAfterLast('\n')
            val v = m.groupValues[1].replace(",", "").toLongOrNull() ?: return false
            return v > 0 && NON_PAYMENT_PREFIXES.none { it in before } && v != balance
        }
        val v = ACTION_AMOUNT.findAll(text).firstOrNull(::ok) ?: AMOUNT.findAll(text).firstOrNull(::ok) ?: WON_SIGN.findAll(text).firstOrNull(::ok)
        return v?.groupValues?.get(1)?.replace(",", "")?.toLongOrNull()
            // 잔액과 같은 숫자밖에 없으면 (잔액 없이 금액만 온 알림을 잘못 본 것) 그래도 그 숫자
            ?: AMOUNT.findAll(text).firstOrNull { m ->
                val before = text.substring(maxOf(0, m.range.first - 6), m.range.first)
                NON_PAYMENT_PREFIXES.none { it in before }
            }?.groupValues?.get(1)?.replace(",", "")?.toLongOrNull()?.takeIf { it > 0 }
    }

    /** 가게 이름을 못 찾았을 때: "결제" 한 마디 대신 어느 앱(카드)인지라도 */
    fun fallbackLabel(appName: String, action: RuleAction, foreign: Foreign? = null): String = when (action) {
        RuleAction.EXCHANGE -> "${foreign?.let { currencyName(it.currency) } ?: "외화"} 환전"
        else -> "${appName.ifBlank { "알림" }} " + when (action) {
            RuleAction.INCOME -> "입금"
            RuleAction.REFUND -> "취소"
            else -> if (foreign != null) "해외 결제" else "결제"
        }
    }

    fun currencyName(code: String): String = when (code) {
        "USD" -> "달러"; "EUR" -> "유로"; "JPY" -> "엔화"; "GBP" -> "파운드"; "CNY" -> "위안"
        else -> code
    }
}
