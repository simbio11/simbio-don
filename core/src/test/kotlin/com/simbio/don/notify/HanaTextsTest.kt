package com.simbio.don.notify

import java.time.LocalDateTime
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * 0.40: 사용자가 보내 준 실제 알림 (하나카드 앱 · 하나은행(하나원큐) · 삼성 월렛).
 * 한 결제가 카드 앱·은행 앱·월렛 세 곳에서 오고, 은행은 가게 이름을 줄이거나 결제대행사(토스페이)·VAN만 적는다.
 */
class HanaTextsTest {
    private val toss = AppRule("viva.republica.toss", "토스")
    private val card = AppRule("com.hanaskcard.paycla", "하나Pay")
    private val bank = AppRule("com.kebhana.hanapush", "하나원큐")
    private val wallet = AppRule("com.samsung.android.spay", "삼성페이(삼성 월렛)")
    private val rules = listOf(card, bank, wallet, toss)
    private val t = LocalDateTime.of(2026, 11, 30, 5, 35)

    private fun parse(pkg: String, title: String, text: String): ParsedPayment =
        assertIs<ParseResult.Payment>(NotificationParser.parse(RawNotification(pkg, title, text, t), rules), "$title $text").payment

    @Test
    fun `하나카드 체크 결제 — 가게(주식회사 뺌)·카드 끝자리·체크카드`() {
        val p = parse(card.packageName, "(결제) 1,800원", "코레일유통주식회사 / 체크(일시불,1*2*) / 11.30 05:35")
        assertEquals(RuleAction.SPEND, p.action)
        assertEquals(1_800L, p.amount)
        assertEquals("코레일유통", p.label)
        assertFalse(p.nameUnknown)
        assertEquals("c1*2*", AccountHints.tail(p.rawText))
        // 체크카드는 통장에서 바로 나간다 (신용카드가 아니다)
        assertNull(CreditCards.company(card.packageName, p.rawText))
        assertFalse(SelfTransfer.isSendOut(p))
    }

    @Test
    fun `하나카드 광고는 버린다 (5만3천 같은 숫자가 있어도)`() {
        val r = NotificationParser.parse(
            RawNotification(card.packageName, "(광고)[하나카드](1800-1111)", "자동차보험 만기일이 다가왔어요!\n최대 5만3천 하나머니 혜택 받고 가입할 수 있어요\n(수신거부:설정→알림설정)", t),
            rules,
        )
        assertTrue(r is ParseResult.Ignored, r.toString())
    }

    @Test
    fun `하나은행 출금 — 체크카드 결제로 (송금 아님), 가게·잔액·계좌 끝자리`() {
        val p = parse(bank.packageName, "", "출금 1,800원 코레일유통주식 잔액 764,002원\n11/30 05:35 240-******-88507")
        assertEquals(1_800L, p.amount)
        assertEquals("코레일유통", p.label)
        assertEquals(764_002L, p.balanceAfter)
        assertEquals("a88507", AccountHints.tail(p.rawText))
        assertFalse(SelfTransfer.isSendOut(p), "가게에 낸 출금은 송금이 아니다")
    }

    @Test
    fun `은행이 결제대행사·VAN만 적으면 가게를 모르는 결제`() {
        val toss = parse(bank.packageName, "", "출금 36,696원 토스페이  잔액 867,102원\n11/28 11:48 240-******-88507")
        assertEquals(36_696L, toss.amount)
        assertTrue(toss.nameUnknown, toss.label)
        assertFalse(SelfTransfer.isSendOut(toss))
        val van = parse(bank.packageName, "", "출금 101,300원 VAN출금  잔액 765,802원\n11/29 14:06 240-******-88507")
        assertEquals(101_300L, van.amount)
        assertEquals(765_802L, van.balanceAfter)
        assertTrue(van.nameUnknown, van.label)
        assertEquals("체크카드 결제", van.label)
        assertEquals("토스페이 결제", toss.label)
        assertFalse(SelfTransfer.isSendOut(van))
        // 가게 이름 "VANS"는 VAN이 아니다
        assertFalse(Merchants.isGateway("VANS"))
    }

    @Test
    fun `사람에게 보낸 출금은 송금`() {
        val p = parse(bank.packageName, "", "출금 50,000원 김철수 잔액 714,002원\n11/30 09:00 240-******-88507")
        assertEquals("김철수", p.label)
        assertTrue(SelfTransfer.isSendOut(p))
    }

    @Test
    fun `삼성 월렛 — ₩ 금액, 결제 수단(하나은행) 빼고 가게, 회사 이름은 알려진 이름으로`() {
        val a = parse(wallet.packageName, "₩1,800 결제 완료", "코레일유통주식회사")
        assertEquals(1_800L, a.amount)
        assertEquals("코레일유통", a.label)
        val b = parse(wallet.packageName, "36,696원 결제 완료", "하나은행 · 주식회사 우아한형제들\n보너스 포인트 적립 가능")
        assertEquals(36_696L, b.amount)
        assertEquals("배달의민족", b.label)
        assertFalse(b.nameUnknown)
    }

    @Test
    fun `회사 이름 다듬기`() {
        assertEquals("배달의민족", Merchants.display("주식회사 우아한형제들"))
        assertEquals("코레일유통", Merchants.display("코레일유통주식회사"))
        assertEquals("코레일유통", Merchants.display("코레일유통(주)"))
        assertEquals("쿠팡", Merchants.display("쿠팡(주)"))
        assertEquals("스타벅스", Merchants.display("스타벅스"))
        assertTrue(Merchants.isGateway("토스페이"))
        assertTrue(Merchants.isGateway("VAN출금"))
        assertTrue(Merchants.isGateway("KG이니시스"))
        assertFalse(Merchants.isGateway("코레일유통"))
        // 같은 가게를 한쪽이 줄여 적은 것
        assertTrue(Merchants.same("코레일유통주식", "코레일유통주식회사"))
    }

    @Test
    fun `내 통장끼리 — 받는 은행 줄임말은 가게가 아니고, 이름은 사람, 토스 화살표는 내 이름`() {
        val out = parse(bank.packageName, "맞춤 앱 알림", "출금 10,000원 토뱅    심비오     잔액 754,138원\n11/30 12:39 240-******-88507")
        assertEquals("심비오", out.label)
        assertEquals("토스뱅크", Banks.counter(out.rawText)?.name)
        assertTrue(SelfTransfer.isSendOut(out))
        assertTrue(SelfTransfer.looksSelf(out, "심비오"))
        assertFalse(SelfTransfer.looksSelf(out, "김철수"))
        val inn = parse(bank.packageName, "맞춤 앱 알림", "입금 1,000원 심비오        잔액 764,138원\n11/30 12:39 240-******-88507")
        assertEquals(RuleAction.INCOME, inn.action)
        assertEquals("심비오", inn.label)
        assertNull(Banks.counter(inn.rawText))
        val toss = parse("viva.republica.toss", "500원 입금", "심비오 → 내 토스뱅크 통장")
        assertEquals(RuleAction.INCOME, toss.action)
        assertEquals(500L, toss.amount)
        assertEquals("심비오", toss.label)
        // "○○ → 내 토스뱅크 통장"은 내 통장으로 들어왔다는 뜻 — 보낸 사람이 나인지는 이름으로만
        assertFalse(SelfTransfer.looksSelf(toss, null))
        assertTrue(SelfTransfer.looksSelf(toss, "심비오"))
        val friend = parse("viva.republica.toss", "30,000원 입금", "김철수 → 내 토스뱅크 통장")
        assertEquals("김철수", friend.label)
        assertFalse(SelfTransfer.looksSelf(friend, "심비오"))
        // 체크카드 캐시백은 은행 이름이 들어 있어도 받는 은행이 아니다
        val cash = parse(bank.packageName, "맞춤 앱 알림", "입금 136원 하나체크환급  잔액 764,138원\n11/30 08:29 240-******-88507")
        assertEquals("하나체크환급", cash.label)
        assertNull(Banks.counter(cash.rawText))
        assertEquals(com.simbio.don.budget.Category.INTEREST, com.simbio.don.budget.Category.guessIncome(cash.rawText, cash.amount, 0))
    }
}

