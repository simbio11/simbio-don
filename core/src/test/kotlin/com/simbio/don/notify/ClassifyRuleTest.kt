package com.simbio.don.notify

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** 0.46: 사용자 분류 규칙 — "이 글자면 무시", "편의점이면 생활비 지출" */
class ClassifyRuleTest {
    private fun input(text: String, amount: Long = 10_000, income: Boolean = false, pkg: String = "com.kebhana.hanapush") =
        ClassifyRule.Input(pkg, text, amount, income)

    @Test
    fun `글자 하나라도 있으면, 띄어쓰기·대소문자 안 가림`() {
        val r = ClassifyRule(1, listOf("토뱅 심비오"), ClassifyAction.TRANSFER)
        assertTrue(r.matches(input("출금 10,000원 토뱅    심비오     잔액 754,138원")))
        val g = ClassifyRule(2, listOf("gs25", "CU"), ClassifyAction.SPEND, category = "LIVING")
        assertTrue(g.matches(input("GS25 강남점 4,500원 승인")))
        assertTrue(g.matches(input("cu 역삼점")))
        assertFalse(g.matches(input("스타벅스")))
    }

    @Test
    fun `빼는 글자·앱·방향·금액`() {
        val r = ClassifyRule(
            1, listOf("심비오"), ClassifyAction.IGNORE, notWords = listOf("토뱅"), app = "com.kebhana.hanapush",
            flow = MoneyFlow.OUT, minAmount = 100, maxAmount = 1_000,
        )
        assertTrue(r.matches(input("출금 500원 심비오", 500)))
        assertFalse(r.matches(input("출금 500원 토뱅 심비오", 500)), "빼는 글자")
        assertFalse(r.matches(input("출금 500원 심비오", 500, pkg = "viva.republica.toss")), "다른 앱")
        assertFalse(r.matches(input("입금 500원 심비오", 500, income = true)), "들어온 돈")
        assertFalse(r.matches(input("출금 5,000원 심비오", 5_000)), "금액 넘음")
        assertFalse(r.matches(input("출금 50원 심비오", 50)), "금액 모자람")
        assertFalse(r.copy(enabled = false).matches(input("출금 500원 심비오", 500)), "꺼짐")
    }

    @Test
    fun `모두 있어야 하는 규칙`() {
        val r = ClassifyRule(1, listOf("관리비", "아파트"), ClassifyAction.FIXED, allWords = true)
        assertTrue(r.matches(input("아파트 관리비 자동이체")))
        assertFalse(r.matches(input("관리비 납부")))
    }

    @Test
    fun `위에서부터 처음 맞는 규칙`() {
        val rules = listOf(
            ClassifyRule(1, listOf("하나체크환급"), ClassifyAction.IGNORE),
            ClassifyRule(2, listOf("하나"), ClassifyAction.INCOME),
        )
        assertEquals(1L, ClassifyRules.first(rules, input("입금 136원 하나체크환급", income = true))?.id)
        assertEquals(2L, ClassifyRules.first(rules, input("입금 1,000원 하나", income = true))?.id)
        assertNull(ClassifyRules.first(rules, input("출금 1,800원 코레일")))
    }

    @Test
    fun `저장 글로 바꿨다 되돌리기 (탭·줄바꿈이 든 글자도)`() {
        val rules = listOf(
            ClassifyRule(
                7, listOf("편의점", "GS25"), ClassifyAction.SPEND, notWords = listOf("택배"), allWords = false, app = "com.samsung.android.spay",
                flow = MoneyFlow.OUT, minAmount = 1, maxAmount = 50_000, category = "LIVING", fromAccount = 3, toAccount = null,
                label = "편의점", enabled = false, hits = 4, note = "생활비\t메모",
            ),
            ClassifyRule(8, listOf("광고\n문자"), ClassifyAction.IGNORE),
        )
        val back = ClassifyRules.decode(ClassifyRules.encode(rules))
        assertEquals(2, back.size)
        assertEquals(rules[0].copy(note = "생활비 메모"), back[0])
        assertEquals(listOf("광고 문자"), back[1].words)
        assertEquals("", ClassifyRules.encode(emptyList()))
        assertEquals(emptyList(), ClassifyRules.decode(""))
        assertEquals(emptyList(), ClassifyRules.decode("이상한 글"))
    }

    @Test
    fun `읽는 말`() {
        val r = ClassifyRule(1, listOf("편의점"), ClassifyAction.SPEND, category = "생활·마트", flow = MoneyFlow.OUT)
        assertEquals("'편의점' 보이면, 나간 돈만 → 지출 · 생활·마트", r.describe())
    }
}
