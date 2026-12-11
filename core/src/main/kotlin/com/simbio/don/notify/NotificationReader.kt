package com.simbio.don.notify

import com.simbio.don.budget.Category
import com.simbio.don.budget.Installments

/** 알림 한 건이 무엇인지 (돈 알림이면 어떤 돈인지) */
enum class ReadKind(val label: String) {
    CARD_PAYMENT("신용카드 결제"),
    CHECK_PAYMENT("체크카드·통장 결제"),
    PAY_PAYMENT("페이 결제"),
    PAYMENT("결제"),
    TRANSFER_OUT("남에게 보낸 돈"),
    SELF_TRANSFER_OUT("내 다른 통장으로 보낸 돈"),
    TRANSFER_IN("남이 보낸 돈"),
    SELF_TRANSFER_IN("내 다른 통장에서 온 돈"),
    SALARY("월급"),
    CASHBACK_INTEREST("이자·캐시백·환급"),
    INCOME("수입"),
    REFUND("취소·환불"),
    CARD_BILL("카드값 내기"),
    CASH("현금 뽑기"),
    CHARGE("페이 충전"),
    SAVINGS_IN("적금·예금 넣기"),
    SAVINGS_OUT("적금·예금 찾기"),
    EXCHANGE("환전"),
    AD("광고·안내 (무시)"),
    AUTH("인증번호 (무시)"),
    STOCK_TRADE("주식 주문·체결 (무시)"),
    NOT_MONEY("예정·실패 안내 (돈이 안 움직임)"),
    NO_AMOUNT("금액 없음 (무시)"),
}

/**
 * 알림을 사람이 읽듯 풀어 놓은 것 (0.46). 파서·내 통장끼리·카드값 같은 낱낱의 판단을 한곳에 모아
 * "어느 은행 알림인지, 나간 돈인지 들어온 돈인지, 얼마, 잔액, 어디서 어디로, 어디에 썼는지"를 한 번에 돌려준다.
 * 앱의 AI 도구(test_notification)와 사용자 분류 규칙이 이걸 본다.
 *
 * [source]: 알림을 보낸 곳 (하나은행·하나카드·삼성페이…), [paidWith]: 글에 보인 결제 수단 은행·카드 ("하나은행 · 우아한형제들"),
 * [counterBank]: 송금 상대 은행 ("토뱅" → 토스뱅크), [from]·[to]: 돈이 어디서 어디로 (사람이 읽는 말).
 * [tail]은 카드·계좌 끝자리 — 폰 밖(AI)으로 보내지 않는다.
 */
data class NotificationReading(
    val kind: ReadKind,
    /** true 들어온 돈, false 나간 돈, null 돈이 안 움직였거나 환전 */
    val income: Boolean?,
    val amount: Long?,
    val balanceAfter: Long?,
    val source: String?,
    val sourceKind: InstitutionKind?,
    /** 가게(쓴 곳). 모르면 null */
    val merchant: String?,
    /** 송금 상대 (사람·회사 이름) */
    val counterparty: String?,
    val counterBank: String?,
    /** 결제대행사 (토스페이·VAN…) — 은행 알림이 가게 대신 이걸 적을 때 */
    val gateway: String?,
    val paidWith: List<String>,
    /** 신용카드면 카드사 */
    val creditCard: String?,
    val installmentMonths: Int?,
    val foreign: String?,
    val from: String?,
    val to: String?,
    /** 앱이 기록 이름으로 쓸 것 */
    val label: String,
    val tail: String?,
    val reasons: List<String>,
) {
    val isMoney: Boolean get() = kind !in IGNORED
    val flow: MoneyFlow? get() = income?.let { if (it) MoneyFlow.IN else MoneyFlow.OUT }

    /** 사람이 읽는 몇 줄 (끝자리는 빼고) */
    fun explain(): String = buildList {
        add(kind.label + (amount?.let { " " + "%,d원".format(it) } ?: ""))
        source?.let { add("알림 보낸 곳: $it") }
        if (from != null || to != null) add("어디서 → 어디로: ${from ?: "?"} → ${to ?: "?"}")
        merchant?.let { add("쓴 곳: $it") }
        gateway?.let { add("결제대행: $it (가게 이름 없음)") }
        if (paidWith.isNotEmpty()) add("결제 수단: " + paidWith.joinToString())
        creditCard?.let { add("신용카드: $it" + (installmentMonths?.let { m -> " ${m}개월 할부" } ?: "")) }
        balanceAfter?.let { add("거래 뒤 잔액: " + "%,d원".format(it)) }
        foreign?.let { add("외화: $it") }
        if (reasons.isNotEmpty()) add("판단 근거: " + reasons.joinToString(" / "))
    }.joinToString("\n")

    companion object {
        val IGNORED = setOf(ReadKind.AD, ReadKind.AUTH, ReadKind.STOCK_TRADE, ReadKind.NOT_MONEY, ReadKind.NO_AMOUNT)
    }
}

object NotificationReader {
    private val AD_WORDS = listOf("광고", "혜택", "이벤트", "쿠폰")
    private val AUTH_WORDS = listOf("인증번호", "인증 번호", "승인번호 안내", "OTP")
    private val TRADE = Regex("""체결|매수|매도|주문\s*(?:접수|완료|정정|취소)|예약주문""")
    private val ARROW = Regex("""([^\n→]+?)\s*(?:→|->|➡|⇒)\s*([^\n]+)""")

    /**
     * [app]: 이 알림 앱의 규칙 (키워드·가게 자리). 없으면 기본 규칙으로 [appName] 앱처럼 읽는다.
     * [ownerName]: 내 이름 (예금주) — 보이면 내 통장끼리.
     */
    fun read(
        n: RawNotification,
        app: AppRule? = null,
        appName: String? = null,
        ownerName: String? = null,
        rates: Map<String, Double> = emptyMap(),
    ): NotificationReading {
        val rule = (app ?: AppRule(n.packageName, appName ?: Institutions.ofApp(n.packageName, null)?.name ?: n.packageName.substringAfterLast('.'))).copy(enabled = true)
        val body = "${n.title} ${n.text}"
        val inst = Institutions.ofApp(n.packageName, rule.displayName)
        val source = inst?.name ?: rule.displayName
        val reasons = mutableListOf<String>()

        fun ignored(kind: ReadKind, why: String) = NotificationReading(
            kind, null, NotificationParser.extractAmount(body), null, source, inst?.kind, null, null, null, null, emptyList(), null, null, null,
            null, null, kind.label, null, listOf(why),
        )

        val parsed = when (val r = NotificationParser.parse(n, listOf(rule), rates)) {
            is ParseResult.Payment -> r.payment
            is ParseResult.Unclassified -> r.payment.also { reasons += "어떤 낱말에도 안 걸려 결제로 짐작" }
            else -> {
                val ad = AD_WORDS.firstOrNull { it in body }
                val auth = AUTH_WORDS.firstOrNull { it in body }
                return when {
                    auth != null -> ignored(ReadKind.AUTH, "'$auth'")
                    ad != null -> ignored(ReadKind.AD, "'$ad'")
                    TRADE.containsMatchIn(body) -> ignored(ReadKind.STOCK_TRADE, "주식 주문·체결 말")
                    else -> {
                        val custom = rule.keywordRules.firstOrNull { it.action == RuleAction.IGNORE }?.keywords?.firstOrNull { it.isNotBlank() && it in body }
                        if (custom != null) ignored(ReadKind.AD, "무시 낱말 '$custom'") else ignored(ReadKind.NO_AMOUNT, "금액을 못 찾음")
                    }
                }
            }
        }
        if (MoneyMoves.isNotMoney(parsed.rawText)) return ignored(ReadKind.NOT_MONEY, "예정·명세서·실패 안내")

        val raw = parsed.rawText
        val income = parsed.action == RuleAction.INCOME
        val gateway = Merchants.findGateway(body)?.takeIf { parsed.nameUnknown || Merchants.isGateway(parsed.label) }
        val person = !parsed.nameUnknown && SelfTransfer.looksPerson(parsed)
        val financial = SelfTransfer.toFinancial(parsed)
        // 카드·페이 앱 결제 알림에 보인 은행은 받는 쪽이 아니라 결제 수단 ("하나은행 · 우아한형제들")
        val payApp = inst?.kind == InstitutionKind.PAY || inst?.kind == InstitutionKind.CARD
        val counterBank = (Banks.counter(raw) ?: financial)?.name?.takeIf { it != source && !(payApp && !person && financial == null && !income) }
        val paidWith = Institutions.mentioned(raw).map { it.name }
            .filter { it != source && it != counterBank && it != inst?.name && (gateway == null || it !in gateway) }
            .filter { n2 -> Institutions.named(n2)?.kind != InstitutionKind.INVEST || financial?.name == n2 }
        val credit = if (!income) CreditCards.company(n.packageName, raw) else null
        val move = MoneyMoves.kind(raw + " " + parsed.label, parsed.action)
            ?: if (!income && MoneyMoves.isCardBillFromBank(raw) && (inst?.kind == InstitutionKind.BANK || inst == null)) MoveKind.CARD_BILL else null

        val kind = when {
            parsed.action == RuleAction.EXCHANGE -> ReadKind.EXCHANGE.also { reasons += "환전 말" }
            parsed.action == RuleAction.REFUND -> ReadKind.REFUND.also { reasons += "취소·환불 말" }
            move == MoveKind.CARD_BILL -> ReadKind.CARD_BILL.also { reasons += "카드값(결제대금) 말" }
            move == MoveKind.CASH -> ReadKind.CASH.also { reasons += "현금 인출 말" }
            move == MoveKind.CHARGE -> ReadKind.CHARGE.also { reasons += "페이·머니 충전 말" }
            move == MoveKind.SAVINGS -> ReadKind.SAVINGS_IN.also { reasons += "적금·예금 말" }
            move == MoveKind.SAVINGS_OUT -> ReadKind.SAVINGS_OUT.also { reasons += "만기·해지 말" }
            income && SelfTransfer.looksSelf(parsed, ownerName) -> ReadKind.SELF_TRANSFER_IN.also { reasons += if (financial != null) "보낸 쪽이 은행·증권사" else "보낸 사람이 내 이름" }
            income -> when (Category.guessIncome(raw + " " + parsed.label, parsed.amount, 0)) {
                Category.SALARY -> ReadKind.SALARY.also { reasons += "급여·월급 말" }
                Category.INTEREST -> ReadKind.CASHBACK_INTEREST.also { reasons += "이자·환급·캐시백 말" }
                else -> if (person) ReadKind.TRANSFER_IN.also { reasons += "보낸 쪽이 사람 이름" } else ReadKind.INCOME.also { reasons += "입금 말" }
            }
            SelfTransfer.isSendOut(parsed) && SelfTransfer.looksSelf(parsed, ownerName) ->
                ReadKind.SELF_TRANSFER_OUT.also { reasons += if (financial != null) "받는 쪽이 은행·증권사" else "받는 사람이 내 이름" }
            SelfTransfer.isSendOut(parsed) -> ReadKind.TRANSFER_OUT.also { reasons += if (person) "받는 쪽이 사람 이름" else "송금·이체 말" }
            credit != null -> ReadKind.CARD_PAYMENT.also { reasons += "카드사 결제 (체크 아님)" }
            inst?.kind == InstitutionKind.PAY -> ReadKind.PAY_PAYMENT.also { reasons += "페이 앱 결제" }
            "체크" in raw || inst?.kind == InstitutionKind.BANK -> ReadKind.CHECK_PAYMENT.also {
                reasons += if ("체크" in raw) "체크카드 말" else "통장에서 가게·결제대행사로 나감"
            }
            else -> ReadKind.PAYMENT.also { reasons += "결제·승인 말" }
        }
        val pays = kind in setOf(ReadKind.CARD_PAYMENT, ReadKind.CHECK_PAYMENT, ReadKind.PAY_PAYMENT, ReadKind.PAYMENT, ReadKind.REFUND)
        val merchant = if (pays && !parsed.nameUnknown) parsed.label else null
        val who = if (!pays && !parsed.nameUnknown) parsed.label.removeSuffix("님") else null
        val arrow = ARROW.find(raw)?.let { it.groupValues[1].trim() to it.groupValues[2].trim() }
        val here = source + (AccountHints.tail(raw)?.let { " " + if (it.startsWith("a")) "계좌" else "카드" }.orEmpty())
        val other = listOfNotNull(counterBank, who ?: merchant ?: gateway?.let { "$it(가게 모름)" }).joinToString(" ").ifBlank { null }
        val (from, to) = when {
            arrow != null -> arrow
            kind == ReadKind.EXCHANGE -> null to null
            income || kind == ReadKind.REFUND || kind == ReadKind.SAVINGS_OUT -> other to here
            kind == ReadKind.CARD_BILL -> here to (MoneyMoves.isCardCompany(parsed.label).let { if (it) parsed.label else null } ?: "카드값")
            kind == ReadKind.CASH -> here to "현금"
            else -> (paidWith.firstOrNull()?.let { "$here($it)" } ?: here) to other
        }
        return NotificationReading(
            kind = kind,
            income = when (kind) { ReadKind.EXCHANGE -> null; ReadKind.REFUND -> true; else -> income },
            amount = parsed.amount,
            balanceAfter = parsed.balanceAfter,
            source = source,
            sourceKind = inst?.kind,
            merchant = merchant,
            counterparty = who,
            counterBank = counterBank,
            gateway = gateway,
            paidWith = paidWith,
            creditCard = credit,
            installmentMonths = if (credit != null) Installments.monthsIn(raw) else null,
            foreign = parsed.foreign?.text(),
            from = from,
            to = to,
            label = parsed.label,
            tail = AccountHints.tail(raw),
            reasons = reasons,
        )
    }
}
