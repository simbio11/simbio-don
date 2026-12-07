package com.simbio.don.notify

import java.time.Duration
import java.time.LocalDateTime

/**
 * 내 계좌끼리 옮긴 돈 알아보기. 지출·수입이 아니라 이체로 적어야 예산·수입이 틀리지 않는다.
 *
 * - 송금·이체로 나간 알림과 같은 금액이 [WINDOW] 안에 들어온 알림 → 한 건의 이체로 합친다.
 * - 알림 글에 "내 계좌로"처럼 내 계좌라는 말이 있거나, 송금·입금 글에 내 이름(예금주)이 보이면 한쪽만 와도 이체.
 * 카드 결제("승인·결제")는 송금이 아니라서 짝을 찾지 않는다.
 */
object SelfTransfer {
    val WINDOW: Duration = Duration.ofMinutes(15)

    /** 이 말이 있으면 송금·이체 */
    private val SEND_WORDS = listOf("이체", "송금", "보냈", "보냄", "보내기")
    private val SELF_WORDS = listOf("내 계좌", "내계좌", "내 통장", "내통장", "본인 계좌", "본인계좌", "본인이체", "본인 이체", "나에게", "내 다른 계좌")

    /**
     * 송금·이체로 나간 알림 (카드 결제가 아니라). 은행의 그냥 "출금"은 받는 쪽이 사람 이름일 때만 송금으로 본다 —
     * 체크카드 결제도 은행 앱에는 "출금 1,800원 코레일유통주식"처럼 와서, 가게·결제대행사(토스페이·VAN)면 결제다.
     */
    fun isSendOut(p: ParsedPayment): Boolean =
        p.action == RuleAction.SPEND && (SEND_WORDS.any { it in p.rawText } || ("출금" in p.rawText && (looksPerson(p) || toFinancial(p) != null)))

    /** 받는·보낸 쪽이 사람이 아니라 은행·증권사 자체 ("출금 1,000,000원 삼성증권", "입금 500,000원 삼성증권") — 내 다른 계좌 (0.43) */
    fun toFinancial(p: ParsedPayment): Institution? {
        if (p.nameUnknown || (p.action != RuleAction.SPEND && p.action != RuleAction.INCOME)) return null
        val inst = Institutions.financialCounterparty(p.label) ?: return null
        // 알림을 보낸 은행 자기 이름(제목 "KB국민", 그 앱)은 상대가 아니다
        if (Institutions.ofApp(p.packageName, null) == inst) return null
        val title = p.rawText.substringBefore('\n', "")
        if (title.isNotBlank() && Institutions.keys(inst).any { it.length >= 2 && it in title }) return null
        return inst
    }

    /** 받는(보낸) 쪽이 사람 이름 같은지 (가게·회사·결제대행사가 아니라) */
    fun looksPerson(p: ParsedPayment): Boolean {
        if (p.nameUnknown) return false
        val who = p.label.trim().removeSuffix("님")
        return PERSON.matches(who) && !Merchants.isGateway(who) &&
            com.simbio.don.budget.CategoryGuesser.guess(who) == com.simbio.don.budget.Category.ETC &&
            BUSINESS_ENDINGS.none { who.endsWith(it) }
    }

    private val BUSINESS_ENDINGS = listOf("마트", "상사", "식당", "약국", "병원", "의원", "점", "몰", "샵", "센터", "스토어", "마켓", "유통", "페이", "카드", "은행")

    /** 사람 이름처럼 보이는 것 (한글 2~4자, 가운데를 가린 "김*수") */
    val PERSON = Regex("""^[가-힣][가-힣*]{1,3}$""")

    /** 저장한 내 이름(쉼표로 여러 개)을 나눈다 */
    fun names(ownerName: String?): List<String> =
        ownerName.orEmpty().split(',', '/', '·').map { it.trim() }.filter { it.length >= 2 }

    /**
     * 내 통장끼리라는 말이 있는지. 토스의 "김철수 → 내 토스뱅크 통장"은 "내 통장으로 들어왔다"는 뜻이라
     * 보낸 사람이 남이어도 이렇게 오므로 내 통장끼리라는 뜻이 아니다 (화살표 앞 이름이 내 이름일 때만 — [looksSelf]).
     */
    fun saysMine(text: String): Boolean = SELF_WORDS.any { it in text } && !ARROW_IN.containsMatchIn(text)

    /** 토스 입금 말투 "○○ → 내 ○○ 통장" */
    private val ARROW_IN = Regex("""(?:→|->|➡|⇒)\s*내\s""")

    /** 한쪽만 봐도 내 계좌끼리인 것 같은지 */
    fun looksSelf(p: ParsedPayment, ownerName: String?): Boolean {
        if (p.action != RuleAction.SPEND && p.action != RuleAction.INCOME) return false
        if (saysMine(p.rawText)) return true
        // 은행·증권사 이름만 보이는 입출금은 내 다른 계좌와 주고받은 돈 (증권 계좌는 본인 이름만 된다)
        if (toFinancial(p) != null && ("출금" in p.rawText || "입금" in p.rawText || SEND_WORDS.any { it in p.rawText } || p.action == RuleAction.INCOME)) return true
        // 이름은 여러 개 (한글·영문 표기: "심비오, SIMBIO")
        val names = names(ownerName)
        if (names.isEmpty()) return false
        val moving = isSendOut(p) || p.action == RuleAction.INCOME
        if (!moving) return false
        // 보낸·받는 사람이 따로 잡혔으면 그 이름이 나여야 한다 ("심비오님, 김민수님이 보냈어요"처럼 내 이름이 받는 사람으로만 있으면 아님)
        val who = p.label.trim().removeSuffix("님")
        if (PERSON.matches(who)) return names.any { who == it || who.startsWith(it) }
        return names.any { it in p.rawText }
    }

    /** 나간 것과 들어온 것이 같은 돈인지 (같은 금액, [WINDOW] 안) */
    fun isPair(outAmount: Long, outAt: LocalDateTime, inAmount: Long, inAt: LocalDateTime): Boolean =
        outAmount == inAmount && Duration.between(outAt, inAt).abs() <= WINDOW
}
