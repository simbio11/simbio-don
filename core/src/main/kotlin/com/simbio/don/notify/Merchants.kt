package com.simbio.don.notify

/**
 * 가게 이름 다듬기: 알림마다 "주식회사 우아한형제들", "코레일유통주식"(은행이 줄인 것), "토스페이"(결제대행사)처럼 다르게 온다.
 * - [clean]: 주식회사·(주)·㈜ 같은 회사 꼬리표를 뗀다.
 * - [display]: 법인 이름을 사람이 아는 이름으로 (우아한형제들 → 배달의민족).
 * - [isGateway]: 가게가 아니라 결제를 넘겨주는 곳 (토스페이·KG이니시스·VAN) — 이것만 있으면 "가게 모름".
 * - [same]: 같은 가게를 한쪽이 줄여 적은 것인지.
 */
object Merchants {
    private val CORP_WORDS = Regex("""\s*(주식회사|유한회사|\(주\)|\(유\)|㈜|（주）)\s*""")

    /** 법인 이름 → 알려진 이름 (분류도 이 이름으로 맞는다) */
    private val ALIAS = mapOf(
        "우아한형제들" to "배달의민족",
        "우아한청년들" to "배달의민족",
        "딜리버리히어로코리아" to "요기요",
        "위대한상상" to "요기요",
        "쿠팡이츠서비스" to "쿠팡이츠",
        "비바리퍼블리카" to "토스",
        "카카오모빌리티" to "카카오T",
        "한국철도공사" to "코레일",
        "에스알" to "SRT",
        "우아한형제" to "배달의민족",
        "씨제이올리브영" to "올리브영",
        "비지에프리테일" to "CU",
        "지에스리테일" to "GS25",
        "코리아세븐" to "세븐일레븐",
        "이마트24" to "이마트24",
        "스타벅스코리아" to "스타벅스",
        "에스씨케이컴퍼니" to "스타벅스",
        "넷플릭스서비시스코리아" to "넷플릭스",
    )

    /** 결제대행사·카드 결제망 (가게가 아니다) */
    private val GATEWAYS = listOf(
        "토스페이", "토스페이먼츠", "카카오페이", "네이버페이", "페이코", "PAYCO", "엔에이치엔페이코", "삼성페이", "애플페이", "제로페이",
        "KG이니시스", "케이지이니시스", "이니시스", "NICE", "나이스페이", "나이스정보통신", "나이스페이먼츠", "KCP", "NHNKCP", "엔에이치엔케이씨피",
        "다날", "KSNET", "케이에스넷", "스마트로", "KICC", "한국정보통신", "KIS정보통신", "페이레터", "헥토파이낸셜", "세틀뱅크", "PG", "VAN",
        "체크카드", "직불", "체크결제", "카드결제", "전자결제",
    ).map { it.lowercase() }

    /** 주식회사·(주) 떼기, "○○주식"(은행이 "주식회사"를 줄여 적은 것)도 */
    fun clean(name: String): String {
        var t = CORP_WORDS.replace(name, " ").trim().replace(Regex("""\s{2,}"""), " ")
        if (t.endsWith("주식") && t.length > 4) t = t.removeSuffix("주식").trim()
        if (t.endsWith("주식회") && t.length > 5) t = t.removeSuffix("주식회").trim()
        return t
    }

    fun display(name: String): String {
        val c = clean(name)
        return ALIAS[c] ?: ALIAS[c.replace(" ", "")] ?: c
    }

    fun isGateway(name: String): Boolean {
        val n = clean(name).replace(" ", "").lowercase()
        if (n.isEmpty()) return false
        return n in GATEWAYS || n.startsWith("van출금") || n.endsWith("출금") && n.length <= 6 ||
            GATEWAYS.any { g -> g.length >= 4 && n.startsWith(g) }
    }

    private val PLAIN = setOf("체크카드", "직불", "체크결제", "카드결제", "전자결제")

    /** 알림 글에 적힌 결제대행사 이름 (없으면 null). VAN 출금은 "VAN" */
    fun findGateway(text: String): String? {
        // \b는 JDK마다 한글을 글자로 보는지가 달라 쓰지 않는다 ("VAN출금"에서 VAN 뒤 한글은 낱말 끝)
        if (Regex("""(?<![A-Za-z])VAN(?![A-Za-z])""").containsMatchIn(text)) return "VAN"
        val words = text.split(Regex("""[\s,|/()\[\]<>:：·]+""")).map { it.trim() }.filter { it.isNotEmpty() }
        // "체크카드·카드결제" 같은 일반 말은 이름으로 쓰지 않는다 (가게 모름이면 앱 이름으로)
        return words.firstOrNull { w -> clean(w).replace(" ", "").lowercase().let { it in GATEWAYS && it.length >= 3 && it !in PLAIN } }?.let { clean(it) }
    }

    private fun key(s: String) = display(s).replace(Regex("""[\s()\[\]·.,_-]"""), "").lowercase()

    /** 같은 가게 (한쪽이 줄여 적은 것 포함) */
    fun same(a: String, b: String): Boolean {
        val x = key(a)
        val y = key(b)
        if (x.isEmpty() || y.isEmpty()) return false
        if (x == y) return true
        val (short, long) = if (x.length <= y.length) x to y else y to x
        return short.length >= 3 && long.startsWith(short)
    }
}
