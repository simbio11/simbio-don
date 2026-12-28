package com.simbio.don.notify

/**
 * 알림 글에서 "어느 카드·계좌인지" 알려 주는 끝자리를 찾는다. 한 번 어느 자산인지 알려 주면 그 끝자리를 기억해,
 * 같은 앱에서 카드가 여러 장이어도 다음부터는 끝자리로 저절로 자산을 정한다.
 *
 * 돌려주는 값은 종류 글자 + 숫자: 카드 `c1234`, 계좌 `a88507`.
 * 사용자가 통장에 직접 적어 둔 끝 번호는 `u1234` — 알림의 끝자리가 그 숫자로 끝나거나, 알림에 그 번호가 따로 보이면 맞는 것으로.
 */
object AccountHints {
    // "신한카드(1234)승인", "KB국민카드[1234]"
    private val CARD_BRACKET = Regex("카드\\s*[(\\[]\\s*(\\d{4})\\s*[)\\]]")

    // "KB국민카드 1234 승인", "삼성카드 1234 결제", 문자에서 붙여 쓴 "KB국민카드1234승인"
    private val CARD_SPACED = Regex("카드\\s*(\\d{4})\\s*(?:승인|결제|사용|취소|출금)")

    // 가운데를 가린 끝자리: "롯데카드 2*1*승인", "하나(1*2*)승인" — 같은 카드는 늘 같은 모양이라 그대로 기억한다
    private val CARD_MASKED = Regex("(?:카드|하나|우리|NH|농협|BC|비씨|씨티)\\s*[(\\[]?\\s*([\\d*]{4})\\s*[)\\]]?\\s*(?:승인|결제|사용|취소)")

    // "[1234] 승인"처럼 카드사 이름 없이 끝자리만
    private val TAIL_APPROVAL = Regex("[(\\[]\\s*(\\d{4})\\s*[)\\]]\\s*(?:승인|결제|사용)|(?:승인|결제)\\s*[(\\[]\\s*(\\d{4})\\s*[)\\]]")

    // 하나카드 앱: "체크(일시불,1*2*)", "신용(3개월,1234)" — 괄호 안 결제 방식 뒤 카드 끝자리
    private val CARD_PLAN = Regex("[(\\[]\\s*(?:일시불|\\d{1,2}\\s*개월|할부)\\s*[,/]\\s*([\\d*]{4})\\s*[)\\]]")

    // "110-***-123456", "240-******-88507": 가린 계좌번호의 끝 (3~6자리)
    private val MASKED = Regex("\\*{2,}[-*]*(\\d{3,6})(?!\\d)")

    /** 카드 끝자리가 있으면 `c…`, 가린 계좌번호가 있으면 `a…`, 없으면 null */
    fun tail(text: String): String? {
        CARD_BRACKET.find(text)?.let { return "c" + it.groupValues[1] }
        CARD_SPACED.find(text)?.let { return "c" + it.groupValues[1] }
        TAIL_APPROVAL.find(text)?.let { m -> return "c" + m.groupValues.drop(1).first { it.isNotEmpty() } }
        CARD_MASKED.findAll(text).firstOrNull { m -> m.groupValues[1].count { it.isDigit() } >= 2 }?.let { return "c" + it.groupValues[1] }
        CARD_PLAN.find(text)?.let { m -> if (m.groupValues[1].count { it.isDigit() } >= 2) return "c" + m.groupValues[1] }
        MASKED.find(text)?.let { return "a" + it.groupValues[1] }
        return null
    }

    /** 자산에 저장한 끝자리 글 ("c1234,a88507") → 목록 */
    fun parse(stored: String): List<String> = stored.split(',').map { it.trim() }.filter { it.isNotEmpty() }

    fun encode(tails: Collection<String>): String = tails.distinct().joinToString(",")

    /** 사람이 읽는 말: `c1234` → "카드 끝 1234", `a88507` → "계좌 끝 88507", `u1234` → "끝 1234" */
    fun label(tail: String): String = (if (tail.startsWith("c")) "카드 끝 " else if (tail.startsWith("u")) "끝 " else "계좌 끝 ") + tail.drop(1)

    /** 직접 적는 끝 번호를 저장 모양으로: 숫자만 3~6자리, 아니면 null */
    fun typed(input: String): String? = input.filter { it.isDigit() }.takeIf { it.length in 3..6 }?.let { "u$it" }

    /**
     * 자산에 저장한 끝자리 [saved]가 이 알림([text], 거기서 읽은 끝자리 [found])의 것인지.
     * 앱이 배운 것(`c…`·`a…`)은 똑같아야 하고, 직접 적은 것(`u…`)은 끝자리가 그 숫자로 끝나거나
     * 알림에 그 번호가 금액·날짜가 아닌 자리에 따로 보이면.
     */
    fun matches(saved: String, found: String?, text: String): Boolean {
        if (!saved.startsWith("u")) return saved == found
        val digits = saved.drop(1)
        if (digits.length < 3) return false
        val seen = found?.drop(1)?.filter { it.isDigit() }.orEmpty()
        if (seen.length >= 3 && (seen.endsWith(digits) || (seen.length >= 4 && digits.endsWith(seen)))) return true
        return Regex("(?<![\\d,.:/])$digits(?![\\d,.:/원-])").containsMatchIn(text)
    }
}
