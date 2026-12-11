package com.simbio.don.notify

/** 사용자 분류 규칙이 보는 돈 방향 */
enum class MoneyFlow(val label: String) {
    ANY("나감·들어옴 모두"),
    OUT("나간 돈만"),
    IN("들어온 돈만"),
}

/** 규칙에 맞으면 할 일 (앱의 AskKind와 이름이 같다 — 앱이 그대로 바꿔 적는다) */
enum class ClassifyAction(val label: String) {
    IGNORE("무시 (적지 않기)"),
    SPEND("지출"),
    FIXED("고정 지출"),
    INCOME("수입"),
    SALARY("월급"),
    TRANSFER("내 통장끼리 이체"),
    SAVINGS("저축으로 옮김"),
    CARD_BILL("카드값"),
    CASH("현금 뽑기"),
    CHARGE("페이 충전"),
    REFUND("환불"),
}

/**
 * 사용자가 정한 알림 분류 규칙 (0.46): "이 글자가 보이면 → 무시", "편의점이면 → 생활비 지출(분류: 생활·마트)".
 * 알림이 오면 묻기 전에 위에서부터 보고, 처음 맞는 규칙대로 적는다. 앱의 다른 규칙(기억한 답·짐작)보다 먼저.
 *
 * - [words]: 이 중 하나라도 알림 글(제목·본문·가게 이름)에 있으면 ([allWords]면 모두 있어야). 띄어쓰기·대소문자는 안 가린다.
 * - [notWords]: 이 중 하나라도 있으면 안 맞음.
 * - [app]: 이 앱(패키지) 알림만. null이면 모든 앱.
 * - [flow]·[minAmount]·[maxAmount]: 방향·금액 범위.
 * - [category]: 지출·수입 분류 이름 (Category.name), [fromAccount]·[toAccount]: 자산 id, [label]: 기록 이름을 이걸로.
 */
data class ClassifyRule(
    val id: Long,
    val words: List<String>,
    val action: ClassifyAction,
    val notWords: List<String> = emptyList(),
    val allWords: Boolean = false,
    val app: String? = null,
    val flow: MoneyFlow = MoneyFlow.ANY,
    val minAmount: Long? = null,
    val maxAmount: Long? = null,
    val category: String? = null,
    val fromAccount: Long? = null,
    val toAccount: Long? = null,
    val label: String? = null,
    val enabled: Boolean = true,
    val hits: Int = 0,
    val note: String = "",
) {
    /** 규칙이 볼 알림 한 건 */
    data class Input(val packageName: String, val text: String, val amount: Long, val income: Boolean)

    fun matches(i: Input): Boolean {
        if (!enabled) return false
        if (app != null && app != i.packageName) return false
        if (flow == MoneyFlow.OUT && i.income) return false
        if (flow == MoneyFlow.IN && !i.income) return false
        if (minAmount != null && i.amount < minAmount) return false
        if (maxAmount != null && i.amount > maxAmount) return false
        val t = ClassifyRules.squeeze(i.text)
        val ws = words.map(ClassifyRules::squeeze).filter { it.isNotEmpty() }
        if (ws.isEmpty()) return false
        val hit = if (allWords) ws.all { it in t } else ws.any { it in t }
        if (!hit) return false
        return notWords.map(ClassifyRules::squeeze).filter { it.isNotEmpty() }.none { it in t }
    }

    /** 사람이 읽는 한 줄 ("'편의점' 보이면 → 지출 · LIVING") */
    fun describe(appName: (String) -> String = { it }, accountName: (Long) -> String? = { null }): String {
        val cond = buildList {
            add(words.joinToString(if (allWords) " 그리고 " else " 또는 ") { "'$it'" } + " 보이면")
            if (notWords.isNotEmpty()) add(notWords.joinToString(", ") { "'$it'" } + " 없을 때")
            app?.let { add("${appName(it)} 알림") }
            if (flow != MoneyFlow.ANY) add(flow.label)
            if (minAmount != null || maxAmount != null) add("${minAmount?.let { "%,d원".format(it) } ?: ""}~${maxAmount?.let { "%,d원".format(it) } ?: ""}")
        }.joinToString(", ")
        val then = buildList {
            add(action.label)
            category?.let { add(it) }
            fromAccount?.let(accountName)?.let { add("$it 에서") }
            toAccount?.let(accountName)?.let { add("$it 으로") }
            label?.let { add("이름 '$it'") }
        }.joinToString(" · ")
        return "$cond → $then" + if (!enabled) " (꺼짐)" else ""
    }
}

object ClassifyRules {
    /** 비교용: 띄어쓰기 없애고 소문자 ("토뱅    심비오" = "토뱅 심비오") */
    fun squeeze(s: String): String = s.replace(Regex("\\s+"), "").lowercase()

    /** 위에서부터 처음 맞는 규칙 */
    fun first(rules: List<ClassifyRule>, input: ClassifyRule.Input): ClassifyRule? = rules.firstOrNull { it.matches(input) }

    /** 글자를 다듬는다: 앞뒤 공백, 줄바꿈·탭·구분 글자 빼기, 빈 것·같은 것 빼기 */
    fun cleanWords(words: List<String>): List<String> =
        words.map { it.replace(Regex("[\\t\\n\\r\\u001F\\u001E]"), " ").trim() }.filter { it.isNotEmpty() }.distinctBy(::squeeze).take(20)

    // ── 저장 글 (설정 한 칸에 담는다) ──
    // 규칙 하나가 한 줄(\u001E로 나눔), 칸은 탭, 목록 안은 \u001F. 맨 앞 "v1".
    private const val REC = '\u001E'
    private const val LIST = '\u001F'

    fun encode(rules: List<ClassifyRule>): String {
        if (rules.isEmpty()) return ""
        fun s(v: String?) = v.orEmpty().replace(Regex("[\\t\\n\\r\\u001F\\u001E]"), " ")
        return "v1" + REC + rules.joinToString(REC.toString()) { r ->
            listOf(
                r.id.toString(), if (r.enabled) "1" else "0", r.action.name, r.flow.name, s(r.app),
                cleanWords(r.words).joinToString(LIST.toString()), cleanWords(r.notWords).joinToString(LIST.toString()),
                if (r.allWords) "1" else "0", r.minAmount?.toString().orEmpty(), r.maxAmount?.toString().orEmpty(),
                s(r.category), r.fromAccount?.toString().orEmpty(), r.toAccount?.toString().orEmpty(), s(r.label),
                r.hits.toString(), s(r.note),
            ).joinToString("\t")
        }
    }

    fun decode(stored: String?): List<ClassifyRule> {
        if (stored.isNullOrBlank()) return emptyList()
        val recs = stored.split(REC)
        if (recs.firstOrNull() != "v1") return emptyList()
        return recs.drop(1).mapNotNull { line ->
            val f = line.split('\t')
            fun at(i: Int) = f.getOrNull(i).orEmpty()
            fun list(i: Int) = at(i).split(LIST).map { it.trim() }.filter { it.isNotEmpty() }
            val action = ClassifyAction.entries.firstOrNull { it.name == at(2) } ?: return@mapNotNull null
            val words = list(5).ifEmpty { return@mapNotNull null }
            ClassifyRule(
                id = at(0).toLongOrNull() ?: return@mapNotNull null,
                enabled = at(1) != "0",
                action = action,
                flow = MoneyFlow.entries.firstOrNull { it.name == at(3) } ?: MoneyFlow.ANY,
                app = at(4).ifBlank { null },
                words = words,
                notWords = list(6),
                allWords = at(7) == "1",
                minAmount = at(8).toLongOrNull(),
                maxAmount = at(9).toLongOrNull(),
                category = at(10).ifBlank { null },
                fromAccount = at(11).toLongOrNull(),
                toAccount = at(12).toLongOrNull(),
                label = at(13).ifBlank { null },
                hits = at(14).toIntOrNull() ?: 0,
                note = at(15),
            )
        }
    }
}
