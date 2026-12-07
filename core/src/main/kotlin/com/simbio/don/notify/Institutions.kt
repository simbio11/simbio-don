package com.simbio.don.notify

/** 은행·카드사·페이·증권사 종류 */
enum class InstitutionKind { BANK, CARD, PAY, INVEST }

/**
 * 통장·카드를 계좌번호 대신 이름으로 고르는 목록. 고르면 그 앱(설치돼 있으면)의 알림을 이 자산과 잇는다.
 * [packages]는 알려진 앱 패키지, [labelWords]는 폰에 깔린 앱 이름에서 찾을 말 (패키지가 바뀌어도 찾게).
 */
data class Institution(val name: String, val kind: InstitutionKind, val packages: List<String>, val labelWords: List<String>)

object Institutions {
    val all = listOf(
        Institution("카카오뱅크", InstitutionKind.BANK, listOf("com.kakao.bank"), listOf("카카오뱅크")),
        Institution("토스뱅크", InstitutionKind.BANK, listOf("viva.republica.toss"), listOf("토스")),
        Institution("신한은행", InstitutionKind.BANK, listOf("com.shinhan.sbanking"), listOf("신한 SOL", "신한SOL", "SOL뱅크")),
        Institution("KB국민은행", InstitutionKind.BANK, listOf("com.kbstar.kbbank"), listOf("KB스타뱅킹", "스타뱅킹")),
        Institution("우리은행", InstitutionKind.BANK, listOf("com.wooribank.smart.npib"), listOf("우리WON", "우리은행")),
        Institution("하나은행", InstitutionKind.BANK, listOf("com.kebhana.hanapush"), listOf("하나원큐", "하나은행")),
        Institution("NH농협", InstitutionKind.BANK, listOf("nh.smart.banking", "com.nonghyup.nhallonebank"), listOf("NH스마트뱅킹", "올원뱅크", "농협")),
        Institution("IBK기업은행", InstitutionKind.BANK, listOf("com.ibk.android.ionebank"), listOf("i-ONE", "기업은행")),
        Institution("케이뱅크", InstitutionKind.BANK, listOf("com.kbankwith.smartbank"), listOf("케이뱅크")),
        Institution("새마을금고", InstitutionKind.BANK, listOf("com.smg.spbs"), listOf("새마을", "MG더뱅킹")),
        Institution("우체국", InstitutionKind.BANK, listOf("com.epost.psf.sdsi"), listOf("우체국")),
        Institution("SC제일은행", InstitutionKind.BANK, listOf("com.scbank.ma30"), listOf("SC제일", "제일은행")),
        Institution("신한카드", InstitutionKind.CARD, listOf("com.shcard.smartpay"), listOf("신한 SOL페이", "SOL페이", "신한카드")),
        Institution("KB국민카드", InstitutionKind.CARD, listOf("com.kbcard.cxh.appcard"), listOf("KB Pay", "KB국민카드")),
        Institution("삼성카드", InstitutionKind.CARD, listOf("kr.co.samsungcard.mpocket"), listOf("삼성카드")),
        Institution("현대카드", InstitutionKind.CARD, listOf("com.hyundaicard.appcard"), listOf("현대카드")),
        Institution("롯데카드", InstitutionKind.CARD, listOf("com.lcacApp"), listOf("롯데카드", "디지로카")),
        Institution("하나카드", InstitutionKind.CARD, listOf("com.hanaskcard.paycla"), listOf("하나Pay", "하나카드")),
        Institution("우리카드", InstitutionKind.CARD, listOf("com.wooricard.smartapp"), listOf("우리카드")),
        Institution("BC카드", InstitutionKind.CARD, listOf("com.bccard.bcpaybooc"), listOf("페이북", "BC카드")),
        Institution("NH농협카드", InstitutionKind.CARD, listOf("nh.smart.nhallonepay"), listOf("NH pay", "NH페이", "농협카드")),
        Institution("토스", InstitutionKind.PAY, listOf("viva.republica.toss"), listOf("토스")),
        Institution("카카오페이", InstitutionKind.PAY, listOf("com.kakaopay.app"), listOf("카카오페이")),
        Institution("네이버페이", InstitutionKind.PAY, listOf("com.naverfin.payapp"), listOf("네이버페이", "N pay")),
        Institution("삼성페이", InstitutionKind.PAY, listOf("com.samsung.android.spay"), listOf("삼성 월렛", "삼성페이", "Samsung Wallet")),
        // 증권사 (0.43): 은행 ↔ 증권 계좌로 옮긴 돈은 지출이 아니라 내 돈끼리 이동. 앱 패키지는 확실한 것만, 나머지는 앱 이름으로 찾는다
        Institution("삼성증권", InstitutionKind.INVEST, listOf("com.samsungpop.android.mpop"), listOf("삼성증권", "mPOP", "엠팝")),
        Institution("키움증권", InstitutionKind.INVEST, listOf("com.kiwoom.heromts"), listOf("키움", "영웅문")),
        Institution("미래에셋증권", InstitutionKind.INVEST, emptyList(), listOf("미래에셋", "M-STOCK", "엠스톡")),
        Institution("한국투자증권", InstitutionKind.INVEST, emptyList(), listOf("한국투자", "한투")),
        Institution("NH투자증권", InstitutionKind.INVEST, emptyList(), listOf("NH투자", "나무증권")),
        Institution("KB증권", InstitutionKind.INVEST, emptyList(), listOf("KB증권", "M-able")),
        Institution("신한투자증권", InstitutionKind.INVEST, emptyList(), listOf("신한투자", "신한알파")),
        Institution("하나증권", InstitutionKind.INVEST, emptyList(), listOf("하나증권")),
        Institution("토스증권", InstitutionKind.INVEST, emptyList(), listOf("토스증권")),
        Institution("대신증권", InstitutionKind.INVEST, emptyList(), listOf("대신증권", "크레온")),
        Institution("카카오페이증권", InstitutionKind.INVEST, emptyList(), listOf("카카오페이증권")),
    )

    /**
     * 자산 이름·알림 글에서 이 금융사를 알아볼 말: 정식 이름, 줄인 이름("하나은행" → "하나", "토스뱅크" → "토스"), 앱 이름 말.
     * 줄인 이름이 다른 금융사 것과 겹치면("삼성" = 삼성카드·삼성증권) 자산 종류로 가른다 (호출하는 쪽).
     */
    fun keys(inst: Institution): List<String> {
        val short = inst.name.removePrefix("KB").removePrefix("NH").removePrefix("IBK").removePrefix("SC")
            .removeSuffix("은행").removeSuffix("뱅크").removeSuffix("증권").removeSuffix("투자").removeSuffix("카드")
        return (listOf(inst.name) + inst.labelWords.filter { it.length >= 2 } + listOfNotNull(short.takeIf { it.length >= 2 })).distinct()
    }

    /** 이 알림을 보낸 앱의 금융사 (패키지 → 앱 이름 말). 모르면 null */
    fun ofApp(packageName: String?, displayName: String?): Institution? {
        if (packageName != null) all.firstOrNull { packageName in it.packages }?.let { return it }
        val label = displayName?.takeIf { it.isNotBlank() } ?: return null
        return all.filter { inst -> inst.labelWords.any { it.length >= 2 && it in label } || inst.name in label }
            .maxByOrNull { inst -> (inst.labelWords + inst.name).filter { it in label }.maxOf { it.length } }
    }

    /** 알림 글에 이름이 보이는 금융사 (정식 이름·세 글자 넘는 말, 또는 따로 떨어진 은행 줄임말) — 긴 이름 먼저 */
    fun mentioned(text: String): List<Institution> {
        val words = text.split(Regex("""[\s,|/()\[\]<>:：·]+""")).filter { it.isNotEmpty() }.toSet()
        return all.filter { inst ->
            inst.name in text || inst.labelWords.any { it.length >= 3 && it in text } ||
                words.any { w -> Banks.of(w) == inst.name }
        }.sortedByDescending { it.name.length }.distinctBy { it.name }
    }

    /**
     * 받는·보낸 쪽이 사람이 아니라 은행·증권사 이름 자체인지 ("출금 1,000,000원 삼성증권") — 그러면 내 다른 계좌로 옮긴 돈.
     * 결제대행이 될 수 있는 "토스"·"카카오" 같은 말만으로는 아니다 (정식 이름·토뱅·카뱅·케뱅만).
     */
    fun financialCounterparty(label: String): Institution? {
        val w = label.trim().removeSuffix("님").replace(" ", "")
        if (w.length < 2) return null
        Banks.unambiguous(w)?.let { named(it) }?.let { return it }
        return all.firstOrNull { inst ->
            (inst.kind == InstitutionKind.BANK || inst.kind == InstitutionKind.INVEST) &&
                (w == inst.name || (w.startsWith(inst.name) && w.length <= inst.name.length + 4) || inst.labelWords.any { it.length >= 3 && w == it })
        }
    }

    fun named(name: String?): Institution? = all.firstOrNull { it.name == name }

    fun of(kind: InstitutionKind): List<Institution> = all.filter { it.kind == kind }

    /**
     * 이 은행·카드의 알림이 올 앱. 폰에 깔린 앱([installed]: 패키지 → 앱 이름)에서 패키지나 이름으로 찾고,
     * 폰 앱 목록을 못 읽었으면 알려진 패키지로 둔다.
     */
    fun appFor(inst: Institution, installed: Map<String, String>): String? {
        if (installed.isEmpty()) return inst.packages.firstOrNull()
        inst.packages.firstOrNull { it in installed }?.let { return it }
        // 다른 은행·카드·페이의 알려진 앱은 고르지 않는다 ("신한 SOL"로 찾다가 "신한 SOL페이"(카드 앱)를 은행에 잇지 않게)
        val others = all.filter { it != inst }.flatMap { it.packages }.toSet() - inst.packages.toSet()
        val payWords = listOf("페이", "Pay", "pay", "PAY", "카드")
        return installed.entries.firstOrNull { (pkg, label) ->
            pkg !in others && inst.labelWords.any { it in label } &&
                (inst.kind != InstitutionKind.BANK || payWords.none { it in label })
        }?.key
    }
}

/**
 * 신용카드 결제인지 (돈이 통장에서 바로 안 나가고 카드값으로 나중에 나간다).
 * 카드사 앱 알림이거나 "○○카드 승인"처럼 카드사 이름이 있는 결제 알림이면 신용카드 — "체크"가 있으면 통장에서 바로 나가는 체크카드.
 */
object CreditCards {
    private val COMPANY = Regex("(신한|삼성|현대|KB국민|국민|롯데|하나|우리|BC|비씨|NH농협|NH|농협|씨티|IBK기업|기업)\\s?카드")
    private val USE = listOf("승인", "결제", "사용", "일시불", "할부")

    // 문자에서 "카드" 없이 오는 카드사: "하나(1*2*)승인", "우리(1234)승인"
    private val SHORT = Regex("(하나|우리|NH|농협|BC|비씨|씨티)\\s*[(\\[][\\d*]{4}[)\\]]\\s*승인")

    // 카드사 이름은 없어도 일시불·할부면 신용카드 ("[일시불.승인(1234)]")
    private val CREDIT_ONLY = Regex("일시불|\\d{1,2}\\s*개월|할부")

    /** 카드사를 모르는 신용카드 결제의 자산 이름 */
    const val UNKNOWN = "신용카드"

    /** 신용카드 결제면 카드사 이름 ("신한카드"), 아니면 null */
    fun company(packageName: String?, text: String): String? {
        if ("체크" in text) return null
        if (MoneyMoves.isCardBillFromBank(text)) return null
        Institutions.of(InstitutionKind.CARD).firstOrNull { packageName != null && packageName in it.packages }?.let { return it.name }
        if (USE.none { it in text }) return null
        COMPANY.find(text)?.let { return normalize(it.value) }
        SHORT.find(text)?.let { return normalize(it.groupValues[1] + "카드") }
        // 통장 알림의 "자동이체"·"출금"은 신용카드가 아니다
        if (CREDIT_ONLY.containsMatchIn(text) && "승인" in text && listOf("출금", "입금", "이체").none { it in text }) return UNKNOWN
        return null
    }

    /** "국민카드" → "KB국민카드", "비씨 카드" → "BC카드" */
    fun normalize(name: String): String {
        val n = name.replace(" ", "")
        val alias = mapOf("국민카드" to "KB국민카드", "비씨카드" to "BC카드", "농협카드" to "NH농협카드", "NH카드" to "NH농협카드", "기업카드" to "IBK기업카드")
        return alias[n] ?: Institutions.of(InstitutionKind.CARD).firstOrNull { it.name == n }?.name ?: n
    }

    /** 카드사 이름에서 자산 이름과 견줄 말 ("KB국민카드" → "국민") */
    fun key(company: String): String = company.removeSuffix("카드").removePrefix("KB").removePrefix("NH").removePrefix("IBK").ifBlank { company }
}

/**
 * 송금 알림의 받는(보낸) 쪽 은행 줄임말: "출금 10,000원 토뱅 심비오" = 토스뱅크의 심비오에게.
 * 낱말 하나가 줄임말과 똑같을 때만 (가게 이름 "하나체크환급"의 "하나"는 아니다).
 */
object Banks {
    private val SHORT = mapOf(
        "토뱅" to "토스뱅크", "토스뱅크" to "토스뱅크", "토스" to "토스뱅크",
        "카뱅" to "카카오뱅크", "카카오뱅크" to "카카오뱅크", "카카오" to "카카오뱅크",
        "케뱅" to "케이뱅크", "케이뱅크" to "케이뱅크", "K뱅크" to "케이뱅크",
        "국민" to "KB국민은행", "KB" to "KB국민은행", "국민은행" to "KB국민은행", "KB국민" to "KB국민은행",
        "신한" to "신한은행", "신한은행" to "신한은행",
        "우리" to "우리은행", "우리은행" to "우리은행",
        "하나" to "하나은행", "하나은행" to "하나은행",
        "농협" to "NH농협", "NH" to "NH농협", "농협은행" to "NH농협", "NH농협" to "NH농협",
        "기업" to "IBK기업은행", "IBK" to "IBK기업은행", "기업은행" to "IBK기업은행",
        "새마을" to "새마을금고", "MG" to "새마을금고", "새마을금고" to "새마을금고",
        "우체국" to "우체국", "SC" to "SC제일은행", "제일" to "SC제일은행", "SC제일" to "SC제일은행",
        // 증권사 (0.43) — "삼성"만으로는 아니다 (삼성카드·삼성페이)
        "삼성증권" to "삼성증권", "키움" to "키움증권", "키움증권" to "키움증권", "미래에셋" to "미래에셋증권", "미래에셋증권" to "미래에셋증권",
        "한국투자" to "한국투자증권", "한투" to "한국투자증권", "한국투자증권" to "한국투자증권", "NH투자" to "NH투자증권", "NH투자증권" to "NH투자증권",
        "KB증권" to "KB증권", "신한투자" to "신한투자증권", "신한투자증권" to "신한투자증권", "하나증권" to "하나증권", "토스증권" to "토스증권",
        "대신증권" to "대신증권", "카카오페이증권" to "카카오페이증권",
    )

    /** 결제대행·다른 뜻과 헷갈리지 않는 줄임말만 ("토스"·"카카오"·"하나"·"신한"처럼 다른 뜻이 있는 말은 빼고) */
    private val AMBIGUOUS = setOf("토스", "카카오", "국민", "KB", "신한", "우리", "하나", "농협", "NH", "기업", "IBK", "새마을", "MG", "SC", "제일", "우체국")

    fun unambiguous(word: String): String? = SHORT[word.trim()]?.takeIf { word.trim() !in AMBIGUOUS }

    /** 낱말이 은행 줄임말이면 그 은행 이름 */
    fun of(word: String): String? = SHORT[word.trim()]

    /** 알림 글에서 받는(보낸) 쪽 은행 */
    fun counter(text: String): Institution? {
        val words = text.split(Regex("""[\s,|/()\[\]<>:：·]+""")).map { it.trim() }.filter { it.isNotEmpty() }
        val name = words.firstNotNullOfOrNull { of(it) } ?: return null
        return Institutions.named(name)
    }

    val shortWords: Set<String> get() = SHORT.keys
}
