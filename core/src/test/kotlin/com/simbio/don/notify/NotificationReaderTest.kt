package com.simbio.don.notify

import java.time.LocalDateTime
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * 0.46: 알림을 한 번에 풀어 읽기 — 사용자가 보내 준 실제 알림 다섯 장(하나은행 맞춤 앱 알림·토스·하나카드·삼성 월렛)과 흔한 은행·카드 말투.
 * 은행·입출금·금액·잔액·어디서 어디로·쓴 곳을 바르게 읽는지 본다.
 */
class NotificationReaderTest {
    private val hana = "com.kebhana.hanapush"
    private val toss = "viva.republica.toss"
    private val hanaCard = "com.hanaskcard.paycla"
    private val wallet = "com.samsung.android.spay"
    private val t = LocalDateTime.of(2026, 11, 30, 12, 39)
    private val title = "맞춤 앱 알림"

    private fun read(pkg: String, title: String, text: String, owner: String? = "심비오", name: String? = null) =
        NotificationReader.read(RawNotification(pkg, title, text, t), appName = name, ownerName = owner)

    @Test
    fun `하나은행 입금 — 내 이름이면 내 통장끼리, 잔액·은행`() {
        val r = read(hana, title, "입금 10,500원 심비오        잔액 764,138원\n11/30 12:58 240-******-88507")
        assertEquals(ReadKind.SELF_TRANSFER_IN, r.kind)
        assertEquals(true, r.income)
        assertEquals(10_500L, r.amount)
        assertEquals(764_138L, r.balanceAfter)
        assertEquals("하나은행", r.source)
        assertEquals("심비오", r.counterparty)
        assertEquals("a88507", r.tail)
        assertTrue(r.to!!.startsWith("하나은행"), r.to)
        // 내 이름을 모르면 남이 보낸 돈으로 읽는다 (사람 이름)
        assertEquals(ReadKind.TRANSFER_IN, read(hana, title, "입금 10,500원 심비오        잔액 764,138원", owner = null).kind)
    }

    @Test
    fun `하나은행 출금 토뱅 심비오 — 토스뱅크의 나에게`() {
        val r = read(hana, title, "출금 10,000원 토뱅    심비오     잔액 754,138원\n11/30 12:39 240-******-88507")
        assertEquals(ReadKind.SELF_TRANSFER_OUT, r.kind)
        assertEquals(false, r.income)
        assertEquals(10_000L, r.amount)
        assertEquals(754_138L, r.balanceAfter)
        assertEquals("토스뱅크", r.counterBank)
        assertEquals("심비오", r.counterparty)
        assertEquals("토스뱅크 심비오", r.to)
        assertTrue(r.from!!.startsWith("하나은행"))
        val plain = read(hana, title, "출금 500원 심비오  잔액 753,638원\n11/30 12:40 240-******-88507")
        assertEquals(ReadKind.SELF_TRANSFER_OUT, plain.kind)
        assertEquals(753_638L, plain.balanceAfter)
    }

    @Test
    fun `토스 화살표 — 어디서 어디로를 그대로`() {
        val r = read(toss, "500원 입금", "심비오 → 내 토스뱅크 통장")
        assertEquals(ReadKind.SELF_TRANSFER_IN, r.kind)
        assertEquals(500L, r.amount)
        assertEquals("심비오", r.from)
        assertEquals("내 토스뱅크 통장", r.to)
        val friend = read(toss, "30,000원 입금", "김철수 → 내 토스뱅크 통장")
        assertEquals(ReadKind.TRANSFER_IN, friend.kind)
        assertEquals("김철수", friend.counterparty)
    }

    @Test
    fun `체크카드 환급은 이자·캐시백 수입`() {
        val r = read(hana, title, "입금 136원 하나체크환급  잔액 764,138원\n11/30 08:29 240-******-88507")
        assertEquals(ReadKind.CASHBACK_INTEREST, r.kind)
        assertEquals(136L, r.amount)
        assertNull(r.counterBank)
    }

    @Test
    fun `하나은행 출금 코레일 — 통장에서 가게로 나간 체크 결제`() {
        val r = read(hana, title, "출금 1,800원 코레일유통주식 잔액 764,002원\n11/30 05:35 240-******-88507")
        assertEquals(ReadKind.CHECK_PAYMENT, r.kind)
        assertEquals("코레일유통", r.merchant)
        assertEquals(764_002L, r.balanceAfter)
        assertEquals("코레일유통", r.to)
    }

    @Test
    fun `은행이 토스페이·VAN만 적으면 결제대행, 가게 모름`() {
        val p = read(hana, title, "출금 36,696원 토스페이  잔액 867,102원\n11/28 11:48 240-******-88507")
        assertEquals(ReadKind.CHECK_PAYMENT, p.kind)
        assertNull(p.merchant)
        assertEquals("토스페이", p.gateway)
        assertEquals(867_102L, p.balanceAfter)
        val v = read(hana, title, "출금 101,300원 VAN출금  잔액 765,802원\n11/29 14:06 240-******-88507")
        assertEquals(ReadKind.CHECK_PAYMENT, v.kind)
        assertEquals("VAN", v.gateway)
        assertEquals(101_300L, v.amount)
    }

    @Test
    fun `하나카드 체크 결제와 광고`() {
        val r = read(hanaCard, "(결제) 1,800원", "코레일유통주식회사 / 체크(일시불,1*2*) / 11.30 05:35")
        assertEquals(ReadKind.CHECK_PAYMENT, r.kind)
        assertEquals("하나카드", r.source)
        assertEquals("코레일유통", r.merchant)
        assertNull(r.creditCard)
        val ad = read(hanaCard, "(광고)[하나카드](1800-1111)", "자동차보험 만기일이 다가왔어요!\n최대 5만3천 하나머니 혜택 받고 가입할 수 있어요\n(수신거부:설정→알림설정)")
        assertEquals(ReadKind.AD, ad.kind)
        assertFalse(ad.isMoney)
    }

    @Test
    fun `삼성 월렛 — 페이 결제, 결제 수단 은행은 따로`() {
        val a = read(wallet, "₩1,800 결제 완료", "코레일유통주식회사")
        assertEquals(ReadKind.PAY_PAYMENT, a.kind)
        assertEquals(1_800L, a.amount)
        assertEquals("코레일유통", a.merchant)
        val b = read(wallet, "36,696원 결제 완료", "하나은행 · 주식회사 우아한형제들\n보너스 포인트 적립 가능")
        assertEquals(ReadKind.PAY_PAYMENT, b.kind)
        assertEquals("배달의민족", b.merchant, b.explain())
        assertEquals(listOf("하나은행"), b.paidWith, b.explain() + " / counter=" + b.counterBank)
        assertEquals(false, b.income)
    }

    @Test
    fun `흔한 카드·은행 말투`() {
        val shinhan = read("com.shcard.smartpay", "신한카드 승인", "신한카드(1234)승인 홍*동 45,000원(일시불)12/01 13:20 스타벅스강남점 누적1,234,000원")
        assertEquals(ReadKind.CARD_PAYMENT, shinhan.kind)
        assertEquals(45_000L, shinhan.amount)
        assertEquals("신한카드", shinhan.creditCard)
        val halbu = read("com.kbcard.cxh.appcard", "KB국민카드", "KB국민카드1234승인 홍*동 360,000원 3개월 12/01 13:20 삼성전자")
        assertEquals(ReadKind.CARD_PAYMENT, halbu.kind)
        assertEquals(3, halbu.installmentMonths)
        val bill = read(hana, title, "출금 523,000원 신한카드  잔액 241,138원")
        assertEquals(ReadKind.CARD_BILL, bill.kind)
        val atm = read(hana, title, "출금 50,000원 ATM현금인출  잔액 191,138원")
        assertEquals(ReadKind.CASH, atm.kind)
        val salary = read(hana, title, "입금 3,000,000원 (주)미다스급여  잔액 3,191,138원")
        assertEquals(ReadKind.SALARY, salary.kind)
        val savings = read(hana, title, "출금 300,000원 하나적금  잔액 2,891,138원")
        assertEquals(ReadKind.SAVINGS_IN, savings.kind)
        val cancel = read("com.shcard.smartpay", "신한카드 승인취소", "신한카드(1234)승인취소 홍*동 45,000원 스타벅스강남점")
        assertEquals(ReadKind.REFUND, cancel.kind)
        assertEquals(true, cancel.income)
        val plan = read("com.shcard.smartpay", "신한카드", "12월 결제예정금액 523,000원")
        assertEquals(ReadKind.NOT_MONEY, plan.kind)
        val otp = read(hana, "하나은행", "[하나은행] 인증번호 123456 을 입력하세요")
        assertEquals(ReadKind.AUTH, otp.kind)
        val friend = read("com.kakao.bank", "카카오뱅크", "김철수님에게 30,000원을 보냈어요")
        assertEquals(ReadKind.TRANSFER_OUT, friend.kind)
        assertEquals(false, friend.income)
    }

    @Test
    fun `설명 글에 끝자리는 없다`() {
        val r = read(hana, title, "출금 1,800원 코레일유통주식 잔액 764,002원\n11/30 05:35 240-******-88507")
        val e = r.explain()
        assertTrue("체크카드·통장 결제 1,800원" in e, e)
        assertTrue("764,002원" in e, e)
        assertFalse("88507" in e, e)
    }
}
