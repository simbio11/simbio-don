package com.simbio.don.app.data

import com.simbio.don.app.ai.ToolCall
import com.simbio.don.app.ai.ToolOutcome
import com.simbio.don.app.ai.ToolSpec
import com.simbio.don.budget.Category
import com.simbio.don.budget.EntryType
import com.simbio.don.notify.Institutions
import com.simbio.don.notify.RuleAction
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import org.json.JSONArray
import org.json.JSONObject
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.temporal.TemporalAdjusters

/** AI가 제안한 고치기 — 사용자가 [적용]을 눌러야 들어간다 */
data class AgentAction(
    val id: Int,
    val kind: Kind,
    /** 고치기·지우기면 그 기록 */
    val entryId: Long? = null,
    val date: LocalDate? = null,
    val amount: Long? = null,
    val label: String? = null,
    val type: EntryType? = null,
    val category: Category? = null,
    val accountId: Long? = null,
    val toAccountId: Long? = null,
    /** 어느 예산에서: 0 오늘 몫, 1 이번 주, 2 한 달, -1 앱이 판단으로 되돌리기 */
    val bucket: Int? = null,
    /** 0 필요, 1 욕구, -1 분류대로 */
    val want: Int? = null,
    /** 사람이 읽을 한 줄 ("11/20 점심 김밥 4,500원 적기") */
    val summary: String,
    /** 카드 머리글 ("규칙 배우기") — 비면 종류로 */
    val title: String = "",
    /** [Kind.CHANGE]: 적용하면 돌릴 일 (끝나고 사람이 읽을 한 줄을 돌려준다) */
    val run: (suspend () -> String)? = null,
) {
    enum class Kind { ADD, EDIT, DELETE, CHANGE }
}

/**
 * 가계부 하네스: AI 대화에서 에이전트가 앱의 거의 모든 것(기록·자산·예산·고정 지출·계획·목표·배운 규칙·설정)을 찾아보고,
 * 고칠 것을 "제안"하는 도구들. 바꾸는 것은 모두 제안 — 사용자가 [적용]을 눌러야 반영된다.
 *
 * 보내는 것: 기록의 날짜·시각·종류·금액·이름(가게)·분류·통장 이름·알림 보낸 앱 이름, 알림에 보인 은행·카드사 이름,
 *           합계, 자산 잔액, 예산·고정 지출·계획·목표, 배운 규칙(가게→분류, 글자→통장), 설정.
 * 보내지 않는 것: 알림 원문, 메모, 카드·계좌 끝자리, 캘린더 일정, AI 키.
 * 글자 규칙이 몇 건에 맞는지는 폰 안에서 알림 글로 세고 결과(기록 id·이름)만 보낸다.
 */
class LedgerHarness(
    private val repo: DonRepository,
    private val now: () -> LocalDateTime = LocalDateTime::now,
) {
    /** 이번 대화에서 나온 제안 (화면이 보여 주고 [적용]하면 지운다) */
    val proposals = mutableListOf<AgentAction>()
    private var nextId = 1

    private companion object {
        val STR = mapOf("type" to "string")
        val INT = mapOf("type" to "integer")
        val BOOL = mapOf("type" to "boolean")
        fun str(d: String) = mapOf("type" to "string", "description" to d)
        fun int(d: String) = mapOf("type" to "integer", "description" to d)
        fun bool(d: String) = mapOf("type" to "boolean", "description" to d)
        fun strs(d: String) = mapOf("type" to "array", "items" to STR, "description" to d)
        fun pick(d: String, vararg v: String) = mapOf("type" to "string", "enum" to v.toList(), "description" to d)
        val TYPES = EntryType.entries.map { it.name }
        const val BUCKET = "어느 예산에서: today 오늘 몫, week 이번 주에 나눠서, month 한 달 예산에서, auto 앱이 판단"

        /** 분류 규칙 칸 (미리 보기·제안이 같이 쓴다) */
        val RULE_FIELDS: Map<String, Map<String, Any>> = mapOf(
            "words" to strs("알림에서 찾을 글자들 (하나라도 있으면 맞음, 띄어쓰기 무시)"),
            "all_words" to bool("글자가 모두 있어야 맞음 (기본 false)"),
            "not_words" to strs("이 글자가 하나라도 있으면 안 맞음"),
            "app" to str("이 앱 알림만 (앱 이름 일부). 없으면 모든 앱"),
            "flow" to pick("방향", "ANY", "OUT", "IN"),
            "min_amount" to int("이 금액 이상만"),
            "max_amount" to int("이 금액 이하만"),
            "kind" to pick(
                "할 일: IGNORE 무시(적지 않기), SPEND 지출, FIXED 고정 지출, INCOME 수입, SALARY 월급, TRANSFER 내 통장끼리, SAVINGS 저축으로, CARD_BILL 카드값, CASH 현금 뽑기, CHARGE 페이 충전, REFUND 환불",
                *com.simbio.don.notify.ClassifyAction.entries.map { it.name }.toTypedArray(),
            ),
            "category" to str("분류 id (지출·수입일 때)"),
            "from_account" to str("나간 통장·카드 이름"),
            "to_account" to str("들어간 통장 이름"),
            "label" to str("기록 이름을 이걸로 (예: 편의점)"),
        )
    }

    val tools: List<ToolSpec> = listOf(
        // ── 읽기 ──
        ToolSpec(
            "overview",
            "이번 달(월급날 기준) 한눈에: 오늘 날짜, 이번 달 기간, 월급, 고정 지출 합, 저축 목표, 쓸 수 있는 생활비, 생활비로 쓴 돈, 남은 생활비, 이번 주 예산·남은 돈, 오늘 몫, 수입 합. 먼저 이것부터 보면 좋다.",
        ),
        ToolSpec(
            "search_entries",
            "가계부 기록 찾기 (최근 것부터). 날짜는 YYYY-MM-DD. 아무것도 안 주면 이번 달 기록. 결과의 id로 entry_detail·고치기 제안을 한다. app은 알림을 보낸 앱 이름.",
            mapOf(
                "from" to str("시작 날짜 (포함)"),
                "to" to str("끝 날짜 (포함)"),
                "text" to str("이름(가게)에 들어간 글자"),
                "type" to mapOf("type" to "string", "enum" to TYPES, "description" to "SPEND 지출, INCOME 수입, TRANSFER 이체, FIXED 고정 지출, REFUND 환불, EXCEPTION 예외 지출"),
                "category" to str("분류 id (categories 도구 참고)"),
                "account" to str("통장·카드 이름 일부"),
                "app" to str("알림 보낸 앱 이름 일부 (예: 토스, 하나)"),
                "min_amount" to INT,
                "max_amount" to INT,
                "limit" to int("최대 몇 건 (기본 30, 최대 100)"),
            ),
        ),
        ToolSpec(
            "entry_detail",
            "기록 하나 자세히: 모든 칸 + 알림 보낸 앱, 알림에 보인 은행·카드사 이름(원문은 안 줌), 통장을 앱이 짐작했는지, 합친 다른 앱 알림, 이은 계획, 할부, 나눠 내기.",
            mapOf("id" to INT),
            listOf("id"),
        ),
        ToolSpec(
            "totals",
            "기간 합계를 묶어서: 분류별·날짜별·주별·월별·통장별·이름별·앱별. 지출 합은 고정 지출과 이체를 뺀 생활비 기준.",
            mapOf(
                "from" to STR,
                "to" to STR,
                "by" to pick("묶는 기준", "category", "day", "week", "month", "account", "label", "app"),
                "type" to mapOf("type" to "string", "enum" to TYPES, "description" to "없으면 지출(SPEND·EXCEPTION − 환불)"),
            ),
            listOf("by"),
        ),
        ToolSpec("months", "지난 달들(월급날 기준) 요약: 생활비 예산, 쓴 돈, 수입, 저축, 모은 돈. 최근 12달."),
        ToolSpec("accounts", "내 통장·카드·현금·저축·투자 목록: id, 이름, 종류, 앱이 계산한 잔액, 이어진 알림 앱, 알림 글자 규칙, 숨김 여부."),
        ToolSpec("categories", "분류 id와 이름(지출·수입, 직접 만든 것 포함), 소분류, 분류별 한 달 예산, '그날 쓰는 돈'으로 보는 분류."),
        ToolSpec("settings", "앱 설정: 월급날, 결산 요일, 저축 목표, 내 이름(예금주), 그날 쓰는 돈 분류, 한 달 예산에서 쓰는 곳, 애매한 알림 먼저 묻기, 읽는 알림 앱."),
        ToolSpec("schedules", "정해진 돈: 고정 지출(이름·금액·날·통장·분류), 반복 수입, 할부(남은 개월)."),
        ToolSpec("goals_and_plans", "저축 목표(모은 돈·목표), 돈 나갈 계획(날짜·금액·썼는지), 사고 싶은 것(7일 참기) 목록."),
        ToolSpec(
            "rules",
            "앱이 배운 규칙: 가게→분류, 알림 글자→통장, 기억한 알림 답(앱·답·자동 여부), 배운 내 통장끼리 이체. 지우기 제안에 id·key를 쓴다.",
        ),
        ToolSpec("checkup", "비서가 찾은 꼬인 곳(잔액 차이·한쪽만 온 이체·중복 의심 등)과 아직 답하지 않은 질문(id·금액·앱·짐작)."),
        ToolSpec(
            "word_rule_preview",
            "알림 글자 규칙을 만들기 전에: 최근 60일 기록 중 알림 글에 이 글자가 든 것(앱을 주면 그 앱만)을 폰 안에서 찾아 id·날짜·이름·금액·지금 통장을 돌려준다. 원문은 안 준다.",
            mapOf("word" to str("알림에서 찾을 글자 (예: 하나은행)"), "app" to str("알림 앱 이름 일부 (예: 토스). 없으면 모든 앱")),
            listOf("word"),
        ),
        ToolSpec(
            "classify_rules",
            "내 분류 규칙 목록 (위에서부터 먼저 본다): id, 순서, 찾을 글자·뺄 글자, 앱, 방향, 금액 범위, 할 일(무시·지출·수입·이체…), 분류, 통장, 맞은 횟수, 켜짐. 알림이 오면 이 규칙이 가장 먼저라서 맞으면 묻지 않고 그대로 적는다.",
        ),
        ToolSpec(
            "read_notification",
            "사용자가 보여 준(붙여 넣은) 알림 글을 앱이 어떻게 읽는지 시험: 어떤 알림인지(카드 결제·체크 결제·송금·내 통장끼리·월급·캐시백·카드값·광고…), 나간 돈/들어온 돈, 금액, 거래 뒤 잔액, 알림 보낸 은행·카드, 어디서 어디로, 쓴 곳, 판단 근거, 맞는 내 분류 규칙. 저장하지 않는다.",
            mapOf(
                "title" to str("알림 제목 (없으면 비움)"),
                "text" to str("알림 본문"),
                "app" to str("알림 앱 이름 일부 (예: 하나원큐, 토스, 삼성 월렛). 없으면 은행 이름으로 짐작"),
            ),
            listOf("text"),
        ),
        ToolSpec(
            "classify_rule_preview",
            "분류 규칙을 만들기·고치기 전에: 최근 기록과 답 안 한 질문 중 이 조건에 맞는 것을 폰 안에서 알림 글로 찾아 건수와 목록(id·날짜·이름·금액·종류·분류)을 돌려준다. id를 주면 그 규칙 그대로.",
            RULE_FIELDS + mapOf("id" to int("이미 있는 규칙 id"), "days" to int("며칠 전까지 (기본 60)")),
        ),
        ToolSpec(
            "budget_status",
            "분류별 한 달 예산과 이번 달(월급날 기준) 쓴 돈·남은 돈·넘은 돈. 예산이 없는 분류도 쓴 돈은 보여 준다.",
        ),
        ToolSpec(
            "find_duplicates",
            "같은 돈이 두 번 적혔을 수 있는 기록 쌍: 같은 금액·같은 날, 시각이 가깝거나 이름이 같은 지출·수입. 지우기 제안 전에 본다.",
            mapOf("from" to STR, "to" to STR),
        ),

        // ── 기록 제안 ──
        ToolSpec(
            "propose_add",
            "새 기록 적기를 제안한다 (사용자가 눌러야 적힌다). 금액은 원 단위 정수.",
            mapOf(
                "date" to str("YYYY-MM-DD"),
                "amount" to INT,
                "label" to STR,
                "type" to pick("종류", "SPEND", "INCOME", "TRANSFER", "REFUND"),
                "category" to STR,
                "account" to str("통장·카드 이름 (없으면 비움). 이체면 보낸 통장"),
                "to_account" to str("이체면 받은 통장"),
            ),
            listOf("date", "amount", "label", "type"),
        ),
        ToolSpec(
            "propose_edit",
            "기록 고치기를 제안한다 (사용자가 눌러야 바뀐다). 바꿀 칸만 넣는다. 통장을 바꾸면 그 알림의 끝자리도 그 통장으로 배운다.",
            mapOf(
                "id" to INT,
                "date" to STR,
                "amount" to INT,
                "label" to STR,
                "type" to pick("종류", "SPEND", "INCOME", "TRANSFER", "REFUND", "EXCEPTION"),
                "category" to STR,
                "account" to str("나간(들어온) 통장 이름"),
                "to_account" to str("이체면 받은 통장 이름"),
                "bucket" to pick(BUCKET, "today", "week", "month", "auto"),
                "need" to pick("필요·욕구", "need", "want", "auto"),
            ),
            listOf("id"),
        ),
        ToolSpec(
            "propose_delete",
            "기록 지우기를 제안한다 (중복 등, 사용자가 눌러야 지워진다).",
            mapOf("id" to INT, "reason" to STR),
            listOf("id"),
        ),
        ToolSpec(
            "propose_answer_question",
            "비서가 물어본 애매한 알림(checkup의 questions)에 답하기를 제안한다. kind: SPEND 지출, FIXED 고정 지출, INCOME 수입, SALARY 월급, TRANSFER 내 통장끼리, SAVINGS 저축으로, CARD_BILL 카드값, CASH 현금 뽑기, CHARGE 페이 충전, REFUND 환불, IGNORE 적지 않기.",
            mapOf(
                "id" to int("질문 id"),
                "kind" to pick("답", *AskKind.entries.filter { it != AskKind.SETTLE }.map { it.name }.toTypedArray()),
                "from_account" to str("나간 통장 이름"),
                "to_account" to str("들어간 통장 이름"),
                "category" to STR,
                "remember" to bool("같은 모양 알림은 다음부터 이 답으로 (기본 true)"),
            ),
            listOf("id", "kind"),
        ),

        // ── 규칙 배우기 ──
        ToolSpec(
            "propose_account_rule",
            "알림 글자 → 통장 규칙을 제안한다: 앞으로 알림 글에 이 글자가 있으면(앱을 주면 그 앱 알림만) 이 통장·카드로 적는다. 최근 기록과 답 안 한 질문도 같이 고친다. 예: 토스 알림에 '하나은행'이 있으면 하나은행 생활비. 먼저 word_rule_preview로 몇 건이 맞는지 보면 좋다.",
            mapOf(
                "word" to str("알림에서 찾을 글자 (두 글자 이상)"),
                "account" to str("그때 적을 통장·카드 이름"),
                "app" to str("이 앱 알림에서만 (앱 이름 일부, 예: 토스). 없으면 모든 앱"),
                "fix_days" to int("며칠 전 기록까지 같이 고칠지 (기본 60, 0이면 앞으로만)"),
            ),
            listOf("word", "account"),
        ),
        ToolSpec(
            "propose_category_rule",
            "가게 → 분류 규칙을 제안한다: 이 이름의 가게는 앞으로 이 분류로, 이미 적힌 같은 가게 기록도 고친다.",
            mapOf("label" to str("가게 이름"), "category" to str("분류 id")),
            listOf("label", "category"),
        ),
        ToolSpec(
            "propose_forget_rule",
            "배운 규칙 지우기를 제안한다. kind: category(가게→분류, key) · account_word(글자→통장, key=글자, account, app) · notification(기억한 알림 답, id) · move(내 통장끼리 이체, id) · classify(내 분류 규칙, id).",
            mapOf(
                "kind" to pick("규칙 종류", "category", "account_word", "notification", "move", "classify"),
                "id" to INT,
                "key" to STR,
                "account" to STR,
                "app" to STR,
            ),
            listOf("kind"),
        ),
        ToolSpec(
            "propose_classify_rule",
            "내 분류 규칙 더하기·고치기를 제안한다. 알림 글(제목·본문·가게 이름)에 글자가 보이면 묻지 않고 kind대로 적는다. " +
                "예: '광고·적립 안내 같은 글자면 무시' → kind=IGNORE, '편의점·GS25·CU면 생활 지출' → kind=SPEND, category=LIVING, '토뱅 심비오면 내 통장끼리' → kind=TRANSFER, to_account=토스뱅크 통장, " +
                "'관리비면 고정 지출' → kind=FIXED. 먼저 classify_rule_preview로 몇 건이 맞는지 보면 좋다. 고치기는 id와 바꿀 칸만.",
            RULE_FIELDS + mapOf(
                "action" to pick("할 일", "add", "edit"),
                "id" to int("고칠 규칙 id (classify_rules)"),
                "enabled" to bool("켜기·끄기"),
                "top" to bool("맨 위로 (다른 규칙보다 먼저). 기본: 새 규칙은 맨 아래"),
                "apply_pending" to bool("답 안 한 질문 중 맞는 것도 이 규칙대로 답하기 (기본 true)"),
                "fix_days" to int("지출·수입 규칙이면 며칠 전 기록까지 분류·이름을 같이 고칠지 (기본 0)"),
            ),
            listOf("action"),
        ),
        ToolSpec(
            "propose_bulk_edit",
            "기록 여러 건을 한 번에 고치기를 제안한다 (최대 100건): 분류·종류·통장·이름. ids는 search_entries 결과의 id들.",
            mapOf(
                "ids" to mapOf("type" to "array", "items" to INT, "description" to "고칠 기록 id들"),
                "category" to STR,
                "type" to pick("종류", "SPEND", "INCOME", "TRANSFER", "REFUND", "EXCEPTION"),
                "account" to str("통장·카드 이름"),
                "label" to str("새 이름"),
            ),
            listOf("ids"),
        ),
        ToolSpec(
            "propose_bulk_delete",
            "기록 여러 건 지우기를 제안한다 (최대 50건, 중복 정리 등). 왜 지우는지 reason에.",
            mapOf("ids" to mapOf("type" to "array", "items" to INT, "description" to "지울 기록 id들"), "reason" to STR),
            listOf("ids"),
        ),

        // ── 앱 설정·예산 ──
        ToolSpec(
            "propose_settings",
            "설정 바꾸기를 제안한다. 바꿀 것만 넣는다.",
            mapOf(
                "pay_day" to int("월급날 (1~31)"),
                "settlement_day" to int("결산 요일 1 월요일 ~ 7 일요일 (다음 달부터)"),
                "savings" to int("한 달 저축 목표 (원)"),
                "owner_name" to str("내 이름 (예금주) — 이 이름이 보이는 송금은 내 통장끼리"),
                "daily_categories" to strs("그날 쓰는 돈으로 볼 분류 id들 (오늘 몫에서 뺀다)"),
                "monthly_places" to strs("한 달 예산에서 쓰는 곳 (가게 이름에 들어 있으면, 예: 주유소)"),
                "ask_first" to bool("애매한 알림은 바로 적지 않고 먼저 묻기"),
            ),
        ),
        ToolSpec(
            "propose_category_budget",
            "분류별 한 달 예산 정하기를 제안한다 (0이면 예산 없애기).",
            mapOf("category" to STR, "amount" to INT),
            listOf("category", "amount"),
        ),
        ToolSpec(
            "propose_fixed_expense",
            "고정 지출 더하기·고치기·지우기를 제안한다. 고치기·지우기는 id(schedules 참고).",
            mapOf(
                "action" to pick("할 일", "add", "edit", "delete"),
                "id" to INT,
                "name" to STR,
                "amount" to INT,
                "day" to int("매달 나가는 날 (1~31)"),
                "account" to str("빠져나가는 통장 이름"),
                "category" to STR,
            ),
            listOf("action"),
        ),
        ToolSpec(
            "propose_account",
            "자산(통장·카드·현금·저축·투자) 더하기·고치기·숨기기를 제안한다. 잔액을 주면 지금 잔액을 그 금액으로 맞춘다.",
            mapOf(
                "action" to pick("할 일", "add", "edit", "hide"),
                "account" to str("고칠·숨길 자산 이름"),
                "name" to str("새 이름 (더하기면 이름)"),
                "type" to pick("종류", *AccountType.entries.map { it.name }.toTypedArray()),
                "balance" to int("지금 잔액 (원)"),
            ),
            listOf("action"),
        ),
        ToolSpec(
            "propose_plan",
            "돈 나갈 계획 더하기를 제안한다 (아직 안 쓴, 쓸 예정인 돈).",
            mapOf(
                "date" to str("YYYY-MM-DD"), "amount" to INT, "label" to STR, "category" to STR,
                "monthly" to bool("한 달에 나눠서 (경조사처럼 큰돈)"),
            ),
            listOf("date", "amount", "label"),
        ),
        ToolSpec(
            "propose_goal",
            "저축 목표 더하기를 제안한다.",
            mapOf("name" to STR, "target" to int("목표 금액")),
            listOf("name", "target"),
        ),
        ToolSpec(
            "propose_wish",
            "사고 싶은 것 7일 참기 목록에 더하기를 제안한다.",
            mapOf("name" to STR, "price" to INT, "note" to STR),
            listOf("name", "price"),
        ),
    )

    fun system(today: LocalDate): String = """
        너는 가계부 앱 "Midas" 안의 비서야. 사용자와 한국어 '~해요'체로 대화해. 오늘은 $today (${today.dayOfWeek.korean()}).
        - 앱의 거의 모든 것을 도구로 볼 수 있어: 기록, 자산, 예산, 고정 지출, 계획, 목표, 배운 규칙, 설정, 비서 질문. 숫자는 도구 결과만 쓰고 지어내지 마.
        - 바꾸는 것도 대부분 할 수 있어: 기록 적기·고치기·지우기, 질문에 답하기, 규칙 배우기(알림 글자→통장, 가게→분류), 규칙 지우기, 설정·예산·고정 지출·자산·계획·목표·사고 싶은 것. 모두 propose_ 도구로 제안만 하고, 사용자가 [적용]을 눌러야 반영돼.
        - 알림 분류는 "내 분류 규칙"으로 정할 수 있어 (가장 먼저 보는 규칙): "이 글자 들어가면 다 무시해" → propose_classify_rule(kind=IGNORE), "편의점은 생활비 지출로 알아서" → kind=SPEND, category=LIVING. 만들기 전에 classify_rule_preview로 맞는 기록 수를 보여 줘.
        - 사용자가 알림 글을 붙여 넣거나 "이 알림 어떻게 읽어?"라고 하면 read_notification으로 시험해 보고, 틀리게 읽으면 맞는 규칙을 제안해.
        - "못 한다"고 하기 전에 도구 목록을 꼭 봐. 사용자가 "앞으로 ~면 ~로 해", "이걸 학습해" 같은 말을 하면 맞는 규칙 도구를 써.
          예: "토스 알림이라도 하나은행이라고 적혀 있으면 하나은행 생활비" → word_rule_preview(word=하나은행, app=토스)로 맞는 기록을 보고 → propose_account_rule(word=하나은행, app=토스, account=하나은행 생활비).
        - 기록의 알림 원문은 볼 수 없어. 알림에 어느 은행·카드가 보였는지는 entry_detail의 mentions로 봐.
        - "이번 달"은 월급날 기준 기간이야 (overview의 기간).
        - 제안했으면 무엇을 제안했는지 짧게 말해. 짧고 구체적으로: 다섯 문장 안팎, 금액을 넣어서. 표가 필요하면 짧은 목록으로.
        - 투자 종목 추천이나 대출 권유는 하지 마.
    """.trimIndent()

    private fun DayOfWeek.korean() = listOf("월", "화", "수", "목", "금", "토", "일")[ordinal] + "요일"

    /** 도구 하나 돌리기. 잘못된 인자는 오류 글로 돌려준다 (AI가 고쳐서 다시 부르게) */
    suspend fun run(call: ToolCall): ToolOutcome = try {
        val a = call.args
        val out: Any = when (call.name) {
            "overview" -> overview()
            "search_entries" -> search(a)
            "entry_detail" -> detail(a)
            "totals" -> totals(a)
            "months" -> months()
            "accounts" -> accounts()
            "categories" -> categories()
            "settings" -> settings()
            "schedules" -> schedules()
            "goals_and_plans" -> goalsAndPlans()
            "rules" -> rules()
            "checkup" -> checkup()
            "word_rule_preview" -> wordPreview(a)
            "classify_rules" -> classifyRules()
            "read_notification" -> readNotification(a)
            "classify_rule_preview" -> classifyPreview(a)
            "budget_status" -> budgetStatus()
            "find_duplicates" -> findDuplicates(a)
            "propose_classify_rule" -> proposeClassifyRule(a)
            "propose_bulk_edit" -> proposeBulkEdit(a)
            "propose_bulk_delete" -> proposeBulkDelete(a)
            "propose_add" -> proposeAdd(a)
            "propose_edit" -> proposeEdit(a)
            "propose_delete" -> proposeDelete(a)
            "propose_answer_question" -> proposeAnswer(a)
            "propose_account_rule" -> proposeAccountRule(a)
            "propose_category_rule" -> proposeCategoryRule(a)
            "propose_forget_rule" -> proposeForget(a)
            "propose_settings" -> proposeSettings(a)
            "propose_category_budget" -> proposeCategoryBudget(a)
            "propose_fixed_expense" -> proposeFixed(a)
            "propose_account" -> proposeAccount(a)
            "propose_plan" -> proposePlan(a)
            "propose_goal" -> proposeGoal(a)
            "propose_wish" -> proposeWish(a)
            else -> throw IllegalArgumentException("없는 도구: ${call.name}")
        }
        ToolOutcome(call.id, call.name, out.toString())
    } catch (e: Exception) {
        ToolOutcome(call.id, call.name, e.message ?: "도구 오류", isError = true)
    }

    // ── 인자 ──

    private fun JSONObject.str(k: String): String? = if (!has(k) || isNull(k)) null else optString(k).trim().ifBlank { null }
    private fun JSONObject.long(k: String): Long? = if (!has(k) || isNull(k)) null else (opt(k) as? Number)?.toLong() ?: optString(k).replace(",", "").trim().toLongOrNull()
    private fun JSONObject.bool(k: String): Boolean? = if (!has(k) || isNull(k)) null else when (val v = opt(k)) {
        is Boolean -> v
        else -> v.toString().lowercase().let { if (it == "true") true else if (it == "false") false else null }
    }
    private fun JSONObject.strs(k: String): List<String>? = if (!has(k) || isNull(k)) null else when (val v = opt(k)) {
        is JSONArray -> (0 until v.length()).mapNotNull { v.optString(it).trim().ifBlank { null } }
        else -> v.toString().split(",").map { it.trim() }.filter { it.isNotBlank() }
    }

    private fun date(a: JSONObject, k: String): LocalDate? = a.str(k)?.let {
        runCatching { LocalDate.parse(it.take(10)) }.getOrElse { throw IllegalArgumentException("$k 날짜는 YYYY-MM-DD로 주세요") }
    }

    private fun need(a: JSONObject, k: String): Long = a.long(k) ?: throw IllegalArgumentException("$k 가 필요해요")

    // ── 읽기 ──

    private suspend fun home(): HomeState? = repo.home(flowOf(now())).first()

    private suspend fun names(): Map<Long, String> = repo.accountsNow().associate { it.id to it.name }

    /** 알림 앱 패키지 → 보이는 이름 */
    private suspend fun apps(): Map<String, String> = repo.appRules.first().associate { it.packageName to it.displayName }

    private fun appName(pkg: String?, apps: Map<String, String>): String? = pkg?.let { apps[it] ?: it.substringAfterLast('.') }

    private suspend fun overview(): JSONObject {
        val h = home() ?: return JSONObject().put("error", "아직 시작 설정을 안 했어요")
        val w = h.currentWeek
        return JSONObject()
            .put("today", h.today.toString())
            .put("month_from", h.cycle.start.toString())
            .put("month_to", h.cycle.end.toString())
            .put("salary", h.salary)
            .put("fixed_total", h.plan.fixedTotal)
            .put("savings_goal", h.plan.savings)
            .put("living_budget", h.plan.disposable)
            .put("living_spent", h.monthLiving)
            .put("living_left", h.plan.disposable - h.monthLiving)
            .put("income_total", h.monthIncome)
            .put("today_allowance", h.todayAllowance)
            .put("next_payday", h.nextExpectedPayday.toString())
            .apply {
                if (w != null) put("this_week", JSONObject().put("from", w.week.start.toString()).put("to", w.week.end.toString()).put("budget", w.budget).put("spent", w.spent).put("left", w.available))
            }
    }

    private suspend fun range(a: JSONObject): Pair<LocalDate, LocalDate> {
        val h = home()
        val from = date(a, "from") ?: h?.cycle?.start ?: now().toLocalDate().withDayOfMonth(1)
        val to = date(a, "to") ?: h?.cycle?.end ?: now().toLocalDate()
        return from to to
    }

    private fun bucketName(b: Int?): String? = when (b) { 0 -> "today"; 1 -> "week"; 2 -> "month"; else -> null }

    private fun entryJson(e: EntryEntity, names: Map<Long, String>, apps: Map<String, String>) = JSONObject()
        .put("id", e.id)
        .put("date", LocalDate.ofEpochDay(e.epochDay).toString())
        .apply { e.minuteOfDay?.let { put("time", "%02d:%02d".format(it / 60, it % 60)) } }
        .put("type", e.type)
        .put("amount", e.amount)
        .put("label", e.label)
        .put("category", e.category)
        .apply {
            e.accountId?.let(names::get)?.let { put("account", it) }
            e.toAccountId?.let(names::get)?.let { put("to_account", it) }
            appName(e.packageName, apps)?.let { put("app", it) }
            if (e.acctGuess) put("account_guessed", true)
            e.share?.let { put("my_share", it) }
            if (e.owe) put("owe", true)
            bucketName(e.bucket)?.let { put("bucket", it) }
            e.want?.let { put("need", if (it == 1) "want" else "need") }
            e.sub?.let { put("sub", it) }
        }

    private suspend fun filtered(a: JSONObject): List<EntryEntity> {
        val (from, to) = range(a)
        val names = names()
        val apps = apps()
        val text = a.str("text")
        val type = a.str("type")
        val cat = a.str("category")
        val acc = a.str("account")
        val app = a.str("app")
        val min = a.long("min_amount")
        val max = a.long("max_amount")
        return repo.allEntriesNow().filter { e ->
            val d = LocalDate.ofEpochDay(e.epochDay)
            !d.isBefore(from) && !d.isAfter(to) &&
                (text == null || e.label.contains(text, ignoreCase = true)) &&
                (type == null || e.type == type) &&
                (cat == null || e.category == cat) &&
                (acc == null || listOfNotNull(e.accountId, e.toAccountId).any { id -> names[id]?.contains(acc, ignoreCase = true) == true }) &&
                (app == null || appName(e.packageName, apps)?.contains(app, ignoreCase = true) == true) &&
                (min == null || e.amount >= min) && (max == null || e.amount <= max)
        }.sortedWith(compareByDescending<EntryEntity> { it.epochDay }.thenByDescending { it.minuteOfDay ?: 0 })
    }

    private suspend fun search(a: JSONObject): JSONObject {
        val list = filtered(a)
        val limit = (a.long("limit")?.toInt() ?: 30).coerceIn(1, 100)
        val names = names()
        val apps = apps()
        val (from, to) = range(a)
        return JSONObject()
            .put("from", from.toString()).put("to", to.toString())
            .put("count", list.size)
            .put("shown", minOf(limit, list.size))
            .put("items", JSONArray().apply { list.take(limit).forEach { put(entryJson(it, names, apps)) } })
    }

    /** 알림 글에 보인 은행·카드사·페이 이름 (원문 대신) */
    private fun mentions(raw: String?): List<String> {
        if (raw.isNullOrBlank()) return emptyList()
        val found = Institutions.all.filter { inst -> inst.name in raw || inst.labelWords.any { w -> w.length >= 2 && w in raw } }.map { it.name }
        val shorts = raw.split(Regex("""[\s,|/()\[\]<>:：·]+""")).mapNotNull { com.simbio.don.notify.Banks.of(it) }
        val card = com.simbio.don.notify.CreditCards.company(null, raw)?.takeIf { it != com.simbio.don.notify.CreditCards.UNKNOWN }
        return (found + shorts + listOfNotNull(card)).distinct().take(8)
    }

    private suspend fun detail(a: JSONObject): JSONObject {
        val id = need(a, "id")
        val e = repo.entryNow(id) ?: throw IllegalArgumentException("기록 $id 를 찾지 못했어요")
        val names = names()
        val apps = apps()
        val o = entryJson(e, names, apps)
        o.put("source", e.source)
        if (e.packageName != null) {
            o.put("from_notification", true)
            o.put("mentions", JSONArray(mentions(e.rawText)))
            if (e.nameUnknown) o.put("name_unknown", true)
        }
        e.mergedFrom.split(",").filter { it.isNotBlank() }.mapNotNull { appName(it, apps) }.takeIf { it.isNotEmpty() }?.let { o.put("merged_apps", JSONArray(it)) }
        e.fxText?.let { o.put("foreign", it) }
        e.installmentNo?.let { o.put("installment", it) }
        e.people?.let { o.put("people", it) }
        e.settleFor?.let { o.put("settle_for", it) }
        if (e.fixedId != null) o.put("from_fixed_expense", true)
        repo.plans.first().firstOrNull { id in it.entryIds }?.let { o.put("plan", it.label) }
        return o
    }

    /** 지출 쪽 부호: 환불은 빼고 */
    private fun spendValue(e: EntryEntity): Long = when (e.type) {
        EntryType.SPEND.name, EntryType.EXCEPTION.name -> e.share ?: e.amount
        EntryType.REFUND.name -> -e.amount
        else -> 0
    }

    private suspend fun totals(a: JSONObject): JSONObject {
        val by = a.str("by") ?: "category"
        val type = a.str("type")
        val base = JSONObject(a.toString()).apply { remove("type") }
        val list = filtered(base)
        val names = names()
        val apps = apps()
        val value: (EntryEntity) -> Long = if (type == null) ::spendValue else { e -> if (e.type == type) e.amount else 0L }
        val key: (EntryEntity) -> String = when (by) {
            "day" -> { e -> LocalDate.ofEpochDay(e.epochDay).toString() }
            "week" -> { e -> LocalDate.ofEpochDay(e.epochDay).with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY)).toString() + " 주" }
            "month" -> { e -> LocalDate.ofEpochDay(e.epochDay).toString().take(7) }
            "account" -> { e -> e.accountId?.let(names::get) ?: "통장 모름" }
            "label" -> { e -> e.label.ifBlank { "(이름 없음)" } }
            "app" -> { e -> appName(e.packageName, apps) ?: "직접 적음" }
            else -> { e -> e.category }
        }
        val sums = list.filter { value(it) != 0L }.groupBy(key).mapValues { (_, l) -> l.sumOf(value) to l.size }
            .entries.sortedByDescending { it.value.first }
        val (from, to) = range(a)
        return JSONObject()
            .put("from", from.toString()).put("to", to.toString())
            .put("by", by).put("what", type ?: "지출(생활비)")
            .put("total", sums.sumOf { it.value.first })
            .put("groups", JSONArray().apply { sums.take(40).forEach { (k, v) -> put(JSONObject().put("key", k).put("sum", v.first).put("count", v.second)) } })
    }

    private suspend fun months(): JSONArray = JSONArray().apply {
        repo.summaries(flowOf(now())).first().take(12).forEach { m ->
            put(
                JSONObject().put("month", m.nominal).put("from", m.cycle.start.toString()).put("to", m.cycle.end.toString())
                    .put("living_budget", m.disposable).put("living_spent", m.spent).put("expense_with_fixed", m.expense)
                    .put("income", m.income).put("savings", m.savings).put("saved", m.saved).put("current", m.isCurrent),
            )
        }
    }

    private suspend fun accounts(): JSONArray {
        val h = home()
        val apps = apps()
        val all = repo.accountsNow()
        val bal = (h?.accounts ?: all.map { AccountBalance(it, it.opening) }).associate { it.account.id to it.balance }
        return JSONArray().apply {
            all.forEach { a ->
                put(
                    JSONObject().put("id", a.id).put("name", a.name).put("type", a.type).put("balance", bal[a.id] ?: a.opening)
                        .apply {
                            if (a.hidden) put("hidden", true)
                            appName(a.packageName, apps)?.let { put("linked_app", it) }
                            AccountWords.parse(a.words).takeIf { it.isNotEmpty() }?.let { rs ->
                                put("word_rules", JSONArray().apply { rs.forEach { r -> put(JSONObject().put("word", r.word).apply { appName(r.packageName, apps)?.let { put("app", it) } }) } })
                            }
                        },
                )
            }
        }
    }

    private suspend fun categories(): JSONObject {
        val subs = repo.subcategories.first()
        val budgets = repo.categoryBudgets.first()
        val daily = repo.settings.first()?.dailyCategories?.split(",")?.map { it.trim() }?.toSet().orEmpty()
        fun one(c: Category) = JSONObject().put("id", c.name).put("name", c.label).apply {
            subs[c.name]?.takeIf { it.isNotEmpty() }?.let { l -> put("subs", JSONArray(l.map { it.name })) }
            budgets[c]?.let { put("month_budget", it) }
            if (c.name in daily) put("daily", true)
            if (c.custom) put("custom", true)
        }
        return JSONObject()
            .put("spending", JSONArray().apply { Category.spending.forEach { put(one(it)) } })
            .put("income", JSONArray().apply { Category.incomes.forEach { put(one(it)) } })
    }

    private suspend fun settings(): JSONObject {
        val s = repo.settings.first() ?: return JSONObject().put("error", "아직 시작 설정을 안 했어요")
        val watched = repo.appRules.first().filter { it.enabled }.map { it.displayName }
        return JSONObject()
            .put("pay_day", s.payDay)
            .put("settlement_day", s.settlementDay)
            .apply { s.pendingSettlementDay?.let { put("settlement_day_next_month", it) } }
            .put("savings", s.savings)
            .put("owner_name", s.ownerName ?: JSONObject.NULL)
            .put("daily_categories", JSONArray(s.dailyCategories.split(",").map { it.trim() }.filter { it.isNotBlank() }))
            .put("monthly_places", JSONArray(MonthlySpend.places(s.monthlyPlaces)))
            .put("ask_first", s.askFirst)
            .put("watched_apps", JSONArray(watched))
    }

    private suspend fun schedules(): JSONObject {
        val names = names()
        val today = now().toLocalDate()
        return JSONObject()
            .put(
                "fixed_expenses",
                JSONArray().apply {
                    repo.fixedExpenses.first().forEach { f ->
                        put(JSONObject().put("id", f.id).put("name", f.name).put("amount", f.amount).put("day", f.day ?: JSONObject.NULL).put("category", f.category).apply { f.accountId?.let(names::get)?.let { put("account", it) } })
                    }
                },
            )
            .put(
                "recurring_incomes",
                JSONArray().apply {
                    repo.recurringIncomes.first().forEach { r ->
                        put(JSONObject().put("id", r.id).put("name", r.name).put("amount", r.amount).put("day", r.day).put("category", r.category).apply { r.accountId?.let(names::get)?.let { put("account", it) } })
                    }
                },
            )
            .put(
                "installments",
                JSONArray().apply {
                    repo.installmentsNow().forEach { i ->
                        val first = LocalDate.ofEpochDay(i.firstEpochDay)
                        val passed = (java.time.temporal.ChronoUnit.MONTHS.between(first.withDayOfMonth(1), today.withDayOfMonth(1)) + 1).coerceIn(0, i.months.toLong())
                        put(JSONObject().put("id", i.id).put("label", i.label).put("total", i.total).put("months", i.months).put("first", first.toString()).put("paid_months", passed))
                    }
                },
            )
    }

    private suspend fun goalsAndPlans(): JSONObject {
        val today = now().toLocalDate()
        val moves = repo.goalMoves.first().groupBy { it.goalId }
        return JSONObject()
            .put(
                "goals",
                JSONArray().apply {
                    repo.goals.first().forEach { g ->
                        put(JSONObject().put("id", g.id).put("name", g.name).put("target", g.target).put("saved", moves[g.id].orEmpty().sumOf { it.amount }).put("achieved", g.achievedAtEpochDay != null))
                    }
                },
            )
            .put(
                "plans",
                JSONArray().apply {
                    repo.plans.first().filter { it.open || LocalDate.ofEpochDay(it.epochDay) >= today.minusDays(40) }.sortedBy { it.epochDay }.take(40).forEach { p ->
                        put(
                            JSONObject().put("id", p.id).put("date", LocalDate.ofEpochDay(p.epochDay).toString()).put("label", p.label).put("amount", p.amount)
                                .put("category", p.category).put("state", if (p.canceled) "canceled" else if (p.done) "done" else "open")
                                .apply { p.doneAmount?.let { put("spent", it) }; if (p.monthly) put("monthly", true) },
                        )
                    }
                },
            )
            .put(
                "wishes",
                JSONArray().apply {
                    repo.wishesNow().take(30).forEach { w ->
                        put(JSONObject().put("id", w.id).put("name", w.name).put("price", w.price).put("status", w.status).put("remind", LocalDate.ofEpochDay(w.remindEpochDay).toString()))
                    }
                },
            )
    }

    private suspend fun rules(): JSONObject {
        val names = names()
        val apps = apps()
        return JSONObject()
            .put("category_rules", JSONArray().apply { repo.learnedRules.first().take(80).forEach { put(JSONObject().put("key", it.labelKey).put("category", it.category)) } })
            .put(
                "account_word_rules",
                JSONArray().apply {
                    repo.accountWords.first().forEach { (acc, r) -> put(JSONObject().put("key", r.word).put("account", acc.name).apply { appName(r.packageName, apps)?.let { put("app", it) } }) }
                },
            )
            .put(
                "notification_rules",
                JSONArray().apply {
                    repo.notifRules.first().forEach { r ->
                        val g = AskGuess.decode(r.decision)
                        put(
                            JSONObject().put("id", r.id).put("app", appName(r.packageName, apps)).put("answer", g?.kind?.label ?: "?")
                                .put("auto", r.auto).put("times", r.count)
                                .apply {
                                    g?.from?.let(names::get)?.let { put("from", it) }
                                    g?.to?.let(names::get)?.let { put("to", it) }
                                    if (r.byAmount) put("only_near_amount", r.amount)
                                },
                        )
                    }
                },
            )
            .put(
                "move_rules",
                JSONArray().apply {
                    repo.moveRules.first().forEach { m ->
                        put(JSONObject().put("id", m.id).put("who", m.key).put("side", m.side).apply { m.fromAccountId?.let(names::get)?.let { put("from", it) }; m.toAccountId?.let(names::get)?.let { put("to", it) } })
                    }
                },
            )
    }

    private suspend fun checkup(): JSONObject {
        val f = repo.findings(now().toLocalDate()).first()
        val asks = repo.askItemsNow()
        val names = names()
        val apps = apps()
        return JSONObject()
            .put("problems", JSONArray().apply { f.forEach { put(JSONObject().put("kind", it.kind.label).put("count", it.count).put("amount", it.amount).put("hint", it.detail).put("entry_ids", JSONArray(it.entries.take(10).map { e -> e.id }))) } })
            .put(
                "questions",
                JSONArray().apply {
                    asks.forEach { q ->
                        val g = AskGuess.decode(q.guess)
                        put(
                            JSONObject().put("id", q.id)
                                .put("date", Instant.ofEpochSecond(q.postedAtEpochSecond).atZone(ZoneId.systemDefault()).toLocalDate().toString())
                                .put("direction", if (q.action == RuleAction.INCOME.name) "들어옴" else "나감").put("amount", q.amount)
                                .put("label", q.label).put("app", appName(q.packageName, apps))
                                .put("mentions", JSONArray(mentions(q.rawText)))
                                .put("guess", g?.kind?.name ?: "-").put("why", g?.why.orEmpty())
                                .apply { g?.from?.let(names::get)?.let { put("from", it) }; g?.to?.let(names::get)?.let { put("to", it) } },
                        )
                    }
                },
            )
    }

    /** 앱 이름 일부 → 패키지 (읽는 알림 앱 중에서, 하나로 정해질 때) */
    private suspend fun packageOf(app: String?): String? {
        if (app.isNullOrBlank()) return null
        val rules = repo.appRules.first()
        rules.firstOrNull { it.packageName == app }?.let { return it.packageName }
        val hits = rules.filter { it.displayName.contains(app, true) || app.contains(it.displayName, true) }
        return when {
            hits.size == 1 -> hits.single().packageName
            hits.isEmpty() -> throw IllegalArgumentException("'$app' 알림 앱을 못 찾았어요 (settings의 watched_apps 참고)")
            else -> hits.firstOrNull { it.displayName.equals(app, true) }?.packageName
                ?: throw IllegalArgumentException("'$app'에 맞는 앱이 여럿이에요: ${hits.joinToString { it.displayName }}")
        }
    }

    private suspend fun wordPreview(a: JSONObject): JSONObject {
        val word = a.str("word") ?: throw IllegalArgumentException("word가 필요해요")
        val pkg = packageOf(a.str("app"))
        val names = names()
        val apps = apps()
        val list = repo.wordMatches(word, pkg, today = now().toLocalDate())
        return JSONObject().put("word", word).put("app", appName(pkg, apps) ?: "모든 앱").put("count", list.size)
            .put("items", JSONArray().apply { list.sortedByDescending { it.epochDay }.take(30).forEach { put(entryJson(it, names, apps)) } })
    }

    // ── 내 분류 규칙·알림 읽기 (0.46) ──

    private fun describe(r: com.simbio.don.notify.ClassifyRule, names: Map<Long, String>, apps: Map<String, String>): String =
        r.describe({ appName(it, apps) ?: it }, { names[it] }).let { d -> r.category?.let { c -> d.replace(" · $c", " · ${Category.of(c).label}") } ?: d }

    private fun ruleJson(r: com.simbio.don.notify.ClassifyRule, order: Int, names: Map<Long, String>, apps: Map<String, String>) = JSONObject()
        .put("id", r.id).put("order", order).put("enabled", r.enabled)
        .put("words", JSONArray(r.words)).put("all_words", r.allWords)
        .apply {
            if (r.notWords.isNotEmpty()) put("not_words", JSONArray(r.notWords))
            r.app?.let { put("app", appName(it, apps)) }
            if (r.flow != com.simbio.don.notify.MoneyFlow.ANY) put("flow", r.flow.name)
            r.minAmount?.let { put("min_amount", it) }
            r.maxAmount?.let { put("max_amount", it) }
            put("kind", r.action.name)
            r.category?.let { put("category", it) }
            r.fromAccount?.let(names::get)?.let { put("from_account", it) }
            r.toAccount?.let(names::get)?.let { put("to_account", it) }
            r.label?.let { put("label", it) }
        }
        .put("times", r.hits)
        .put("reads", describe(r, names, apps))

    private suspend fun classifyRules(): JSONObject {
        val names = names()
        val apps = apps()
        val rules = repo.classifyRulesNow()
        return JSONObject().put("count", rules.size)
            .put("rules", JSONArray().apply { rules.forEachIndexed { i, r -> put(ruleJson(r, i + 1, names, apps)) } })
    }

    /** 인자 → 규칙 ([base]가 있으면 준 칸만 바꾼다) */
    private suspend fun ruleArgs(a: JSONObject, base: com.simbio.don.notify.ClassifyRule?): com.simbio.don.notify.ClassifyRule {
        val words = a.strs("words") ?: base?.words ?: throw IllegalArgumentException("words(찾을 글자)가 필요해요")
        val kind = a.str("kind")?.let { k -> com.simbio.don.notify.ClassifyAction.entries.firstOrNull { it.name.equals(k, true) } ?: throw IllegalArgumentException("없는 kind: $k") }
            ?: base?.action ?: throw IllegalArgumentException("kind(할 일)가 필요해요")
        val flow = a.str("flow")?.let { f -> com.simbio.don.notify.MoneyFlow.entries.firstOrNull { it.name.equals(f, true) } ?: throw IllegalArgumentException("flow는 ANY·OUT·IN") }
            ?: base?.flow ?: com.simbio.don.notify.MoneyFlow.ANY
        val cat = category(a.str("category"))
        if (cat != null && kind in setOf(com.simbio.don.notify.ClassifyAction.SPEND, com.simbio.don.notify.ClassifyAction.FIXED) && cat.income) throw IllegalArgumentException("지출 규칙에는 지출 분류를")
        if (cat != null && kind in setOf(com.simbio.don.notify.ClassifyAction.INCOME, com.simbio.don.notify.ClassifyAction.SALARY) && !cat.income) throw IllegalArgumentException("수입 규칙에는 수입 분류를")
        val r = com.simbio.don.notify.ClassifyRule(
            id = base?.id ?: 0,
            words = words,
            action = kind,
            notWords = a.strs("not_words") ?: base?.notWords.orEmpty(),
            allWords = a.bool("all_words") ?: base?.allWords ?: false,
            app = if (a.has("app")) packageOf(a.str("app")) else base?.app,
            flow = flow,
            minAmount = if (a.has("min_amount")) a.long("min_amount") else base?.minAmount,
            maxAmount = if (a.has("max_amount")) a.long("max_amount") else base?.maxAmount,
            category = cat?.name ?: base?.category?.takeIf { a.str("kind") == null || base.action == kind },
            fromAccount = if (a.has("from_account")) accountByName(a.str("from_account"), required = a.str("from_account") != null) else base?.fromAccount,
            toAccount = if (a.has("to_account")) accountByName(a.str("to_account"), required = a.str("to_account") != null) else base?.toAccount,
            label = if (a.has("label")) a.str("label") else base?.label,
            enabled = a.bool("enabled") ?: base?.enabled ?: true,
            hits = base?.hits ?: 0,
            note = base?.note.orEmpty(),
        )
        if (com.simbio.don.notify.ClassifyRules.cleanWords(r.words).none { com.simbio.don.notify.ClassifyRules.squeeze(it).length >= 2 }) throw IllegalArgumentException("찾을 글자는 두 글자 이상")
        return r
    }

    private suspend fun readNotification(a: JSONObject): JSONObject {
        val text = a.str("text") ?: throw IllegalArgumentException("text(알림 본문)가 필요해요")
        val title = a.str("title").orEmpty()
        val rules = repo.appRules.first()
        val want = a.str("app")
        val app = want?.let { w -> rules.firstOrNull { it.displayName.contains(w, true) || w.contains(it.displayName, true) } }
        // 앱을 못 정하면 알림 글에 보인 은행·카드 앱으로 읽는다
        val inst = if (app == null) (want?.let { w -> Institutions.all.firstOrNull { it.name.contains(w) || w.contains(it.name) || it.labelWords.any { l -> l.length >= 2 && (l in w || w in l) } } }
            ?: Institutions.mentioned("$title $text").firstOrNull()) else null
        val pkg = app?.packageName ?: inst?.packages?.firstOrNull() ?: "unknown.app"
        val n = com.simbio.don.notify.RawNotification(pkg, title, text, now())
        val owner = repo.settings.first()?.ownerName
        val r = com.simbio.don.notify.NotificationReader.read(n, app = app?.toRule(), appName = app?.displayName ?: inst?.name ?: want, ownerName = owner)
        val names = names()
        val apps = apps()
        val hit = if (r.isMoney && r.amount != null) {
            val all = repo.classifyRulesNow()
            com.simbio.don.notify.ClassifyRules.first(all, com.simbio.don.notify.ClassifyRule.Input(pkg, "$title\n$text\n${r.label}", r.amount!!, r.income == true))
        } else null
        val outcome = when {
            !r.isMoney -> "적지 않아요 (${r.kind.label})"
            hit != null -> "내 분류 규칙 #${hit.id}에 맞아요 → ${hit.action.label}" + (hit.category?.let { " · ${Category.of(it).label}" } ?: "")
            r.kind in setOf(com.simbio.don.notify.ReadKind.CARD_PAYMENT, com.simbio.don.notify.ReadKind.CHECK_PAYMENT, com.simbio.don.notify.ReadKind.PAY_PAYMENT, com.simbio.don.notify.ReadKind.PAYMENT) ->
                "지출로 바로 적어요" + (r.merchant?.let { " · 분류 ${com.simbio.don.budget.CategoryGuesser.guess(it).label}" } ?: " (가게 이름은 다른 앱 알림이 오면 채워요)")
            r.kind == com.simbio.don.notify.ReadKind.SELF_TRANSFER_IN || r.kind == com.simbio.don.notify.ReadKind.SELF_TRANSFER_OUT -> "내 통장끼리 이체로 적어요 (지출·수입 아님)"
            r.kind == com.simbio.don.notify.ReadKind.CASHBACK_INTEREST -> "수입(이자·캐시백)으로 바로 적어요"
            else -> "앱이 짐작해서 적거나, '물어보고 적기'가 켜져 있으면 먼저 물어봐요"
        }
        return JSONObject()
            .put("kind", r.kind.name).put("kind_label", r.kind.label)
            .put("is_money", r.isMoney)
            .apply {
                r.income?.let { put("direction", if (it) "들어옴" else "나감") }
                r.amount?.let { put("amount", it) }
                r.balanceAfter?.let { put("balance_after", it) }
                r.source?.let { put("source", it) }
                r.merchant?.let { put("merchant", it) }
                r.counterparty?.let { put("counterparty", it) }
                r.counterBank?.let { put("counter_bank", it) }
                r.gateway?.let { put("gateway", it) }
                if (r.paidWith.isNotEmpty()) put("paid_with", JSONArray(r.paidWith))
                r.creditCard?.let { put("credit_card", it) }
                r.installmentMonths?.let { put("installment_months", it) }
                r.foreign?.let { put("foreign", it) }
                r.from?.let { put("from", it) }
                r.to?.let { put("to", it) }
                if (r.tail != null) put("has_card_or_account_tail", true)
                hit?.let { put("matched_rule", ruleJson(it, repo.classifyRulesNow().indexOfFirst { x -> x.id == it.id } + 1, names, apps)) }
            }
            .put("label", r.label)
            .put("reasons", JSONArray(r.reasons))
            .put("app_will", outcome)
            .put("owner_name_known", owner != null)
    }

    private suspend fun classifyPreview(a: JSONObject): JSONObject {
        val base = a.long("id")?.let { id -> repo.classifyRulesNow().firstOrNull { it.id == id } ?: throw IllegalArgumentException("분류 규칙 $id 가 없어요") }
        val r = if (base != null && a.length() <= 2) base else ruleArgs(a.apply { if (!has("kind") && base == null) put("kind", "SPEND") }, base)
        val days = (a.long("days") ?: 60).coerceIn(1, 400)
        val m = repo.classifyMatches(r, days, now().toLocalDate())
        val names = names()
        val apps = apps()
        return JSONObject().put("rule", describe(r, names, apps)).put("days", days)
            .put("count", m.entries.size)
            .put("items", JSONArray().apply { m.entries.sortedByDescending { it.epochDay }.take(30).forEach { put(entryJson(it, names, apps)) } })
            .put("pending_questions", m.asks.size)
            .put("questions", JSONArray().apply { m.asks.take(10).forEach { q -> put(JSONObject().put("id", q.id).put("label", q.label).put("amount", q.amount).put("app", appName(q.packageName, apps))) } })
    }

    private suspend fun budgetStatus(): JSONObject {
        val budgets = repo.categoryBudgets.first()
        val list = filtered(JSONObject())
        val (from, to) = range(JSONObject())
        val spent = list.groupBy { Category.of(it.category) }.mapValues { (_, l) -> l.sumOf(::spendValue) }.filterValues { it != 0L }
        val cats = (budgets.keys + spent.keys).distinct().filter { !it.income }
        val rows = cats.map { c ->
            val b = budgets[c]
            val u = spent[c] ?: 0L
            JSONObject().put("category", c.name).put("label", c.label).put("spent", u)
                .apply { if (b != null) { put("budget", b).put("left", b - u); if (u > b) put("over", u - b) } }
        }.sortedByDescending { it.optLong("spent") }
        return JSONObject().put("from", from.toString()).put("to", to.toString())
            .put("budget_total", budgets.values.sum())
            .put("spent_total", spent.filterKeys { !it.income }.values.sum())
            .put("over_count", rows.count { it.has("over") })
            .put("categories", JSONArray(rows))
    }

    private suspend fun findDuplicates(a: JSONObject): JSONObject {
        val list = filtered(JSONObject().apply { a.str("from")?.let { put("from", it) }; a.str("to")?.let { put("to", it) } })
            .filter { it.type == EntryType.SPEND.name || it.type == EntryType.INCOME.name || it.type == EntryType.EXCEPTION.name }
        val names = names()
        val apps = apps()
        val pairs = mutableListOf<Pair<EntryEntity, EntryEntity>>()
        list.groupBy { Triple(it.epochDay, it.amount, it.type) }.values.filter { it.size > 1 }.forEach { g ->
            val sorted = g.sortedBy { it.minuteOfDay ?: 0 }
            for (i in sorted.indices) for (j in i + 1 until sorted.size) {
                val x = sorted[i]
                val y = sorted[j]
                val near = x.minuteOfDay != null && y.minuteOfDay != null && kotlin.math.abs(x.minuteOfDay - y.minuteOfDay) <= 15
                val same = com.simbio.don.notify.Merchants.same(x.label, y.label)
                if (near || same) pairs += x to y
            }
        }
        return JSONObject().put("count", pairs.size)
            .put("pairs", JSONArray().apply {
                pairs.take(30).forEach { (x, y) ->
                    put(JSONObject().put("a", entryJson(x, names, apps)).put("b", entryJson(y, names, apps))
                        .put("why", if (com.simbio.don.notify.Merchants.same(x.label, y.label)) "같은 날 같은 금액·같은 이름" else "같은 날 같은 금액, 15분 안"))
                }
            })
    }

    private suspend fun proposeClassifyRule(a: JSONObject): JSONObject {
        val action = a.str("action") ?: "add"
        val base = when (action) {
            "add" -> null
            "edit" -> need(a, "id").let { id -> repo.classifyRulesNow().firstOrNull { it.id == id } ?: throw IllegalArgumentException("분류 규칙 $id 가 없어요 (classify_rules 참고)") }
            else -> throw IllegalArgumentException("action은 add·edit")
        }
        val r = ruleArgs(a, base)
        if (base != null && r == base && a.bool("top") != true) throw IllegalArgumentException("바꿀 칸이 없어요")
        val top = a.bool("top") ?: false
        val pending = a.bool("apply_pending") ?: true
        val days = (a.long("fix_days") ?: 0).coerceIn(0, 400)
        val names = names()
        val apps = apps()
        val m = repo.classifyMatches(r, maxOf(days, 1), now().toLocalDate())
        val asks = if (pending) m.asks.size else 0
        val fixable = r.action in setOf(com.simbio.don.notify.ClassifyAction.SPEND, com.simbio.don.notify.ClassifyAction.INCOME, com.simbio.don.notify.ClassifyAction.FIXED, com.simbio.don.notify.ClassifyAction.SALARY) &&
            (r.category != null || r.label != null)
        val fix = if (days > 0 && fixable) m.entries.size else 0
        val tail = listOfNotNull(
            asks.takeIf { it > 0 }?.let { "답 안 한 질문 ${it}건도" },
            fix.takeIf { it > 0 }?.let { "지난 ${days}일 기록 최대 ${it}건 분류도 고치기" },
            "맨 위로".takeIf { top },
        )
        return change(
            "규칙 배우기",
            (if (base == null) "분류 규칙 더하기: " else "분류 규칙 #${base.id} 고치기: ") + describe(r, names, apps) + (if (tail.isNotEmpty()) " · " + tail.joinToString(" · ") else ""),
        ) {
            val saved = repo.saveClassifyRule(r, top)
            val answered = if (pending) repo.applyClassifyToAsks(saved.id) else 0
            val fixed = if (days > 0 && fixable) repo.fixWithClassifyRule(saved.id, days, now().toLocalDate()) else 0
            listOfNotNull("앞으로 그렇게 적어요", answered.takeIf { it > 0 }?.let { "질문 ${it}건에 답했어요" }, fixed.takeIf { it > 0 }?.let { "기록 ${it}건을 고쳤어요" }).joinToString(" · ")
        }.put("matching_entries", m.entries.size).put("matching_questions", m.asks.size)
    }

    private fun ids(a: JSONObject, max: Int): List<Long> {
        val v = a.opt("ids")
        val list = when (v) {
            is JSONArray -> (0 until v.length()).mapNotNull { (v.opt(it) as? Number)?.toLong() ?: v.optString(it).trim().toLongOrNull() }
            null -> emptyList()
            else -> v.toString().split(",").mapNotNull { it.trim().toLongOrNull() }
        }.distinct()
        if (list.isEmpty()) throw IllegalArgumentException("ids가 필요해요")
        if (list.size > max) throw IllegalArgumentException("한 번에 ${max}건까지")
        return list
    }

    private suspend fun proposeBulkEdit(a: JSONObject): JSONObject {
        val ids = ids(a, 100)
        val es = ids.map { id -> repo.entryNow(id) ?: throw IllegalArgumentException("기록 $id 를 찾지 못했어요") }
        val c = category(a.str("category"))
        val t = type(a.str("type"))
        val acc = accountByName(a.str("account"), required = a.str("account") != null)
        val label = a.str("label")
        val names = names()
        val parts = listOfNotNull(c?.let { "분류 ${it.label}" }, t?.let { "종류 ${it.name}" }, acc?.let { "통장 ${names[it]}" }, label?.let { "이름 '$it'" })
        if (parts.isEmpty()) throw IllegalArgumentException("바꿀 칸이 없어요")
        val sum = es.sumOf { it.amount }
        return change("여러 건 고치기", "기록 ${es.size}건 (합 ${won(sum)}) → " + parts.joinToString(", ")) {
            var n = 0
            ids.forEach { id ->
                val e = repo.entryNow(id) ?: return@forEach
                val next = e.copy(category = c?.name ?: e.category, type = t?.name ?: e.type, label = label ?: e.label)
                if (next != e) repo.updateEntry(next, e, applyToSameLabel = false)
                acc?.let { repo.chooseAccount(id, it) }
                n++
            }
            "기록 ${n}건을 고쳤어요"
        }
    }

    private suspend fun proposeBulkDelete(a: JSONObject): JSONObject {
        val ids = ids(a, 50)
        val es = ids.map { id -> repo.entryNow(id) ?: throw IllegalArgumentException("기록 $id 를 찾지 못했어요") }
        val why = a.str("reason")
        val sample = es.take(3).joinToString(", ") { "${short(LocalDate.ofEpochDay(it.epochDay))} ${it.label} ${won(it.amount)}" } + if (es.size > 3) " 외 ${es.size - 3}건" else ""
        return change("여러 건 지우기", "기록 ${es.size}건 지우기: $sample" + (why?.let { " ($it)" } ?: "")) {
            var n = 0
            ids.forEach { id -> repo.entryNow(id)?.let { repo.deleteEntry(it); n++ } }
            "기록 ${n}건을 지웠어요"
        }
    }

    // ── 제안 (바꾸지 않는다) ──

    private suspend fun accountByName(name: String?, required: Boolean = false): Long? {
        if (name.isNullOrBlank()) return null
        val list = repo.accountsNow().filter { !it.hidden }
        val hit = list.firstOrNull { it.name == name }
            ?: list.filter { it.name.contains(name, true) || name.contains(it.name, true) }.let { l -> l.singleOrNull() ?: l.minByOrNull { it.name.length } }
        if (hit == null && required) throw IllegalArgumentException("'$name' 자산을 찾지 못했어요 (accounts 참고)")
        return hit?.id
    }

    private fun category(id: String?): Category? {
        if (id.isNullOrBlank()) return null
        return Category.entries.firstOrNull { it.name.equals(id, true) || it.label == id }
            ?: throw IllegalArgumentException("없는 분류: $id (categories 도구 참고)")
    }

    private fun type(s: String?): EntryType? = s?.takeIf { it.isNotBlank() }?.let { t ->
        EntryType.entries.firstOrNull { it.name.equals(t, true) } ?: throw IllegalArgumentException("없는 종류: $t")
    }

    private fun won(v: Long) = "%,d원".format(v)

    private fun short(d: LocalDate) = "${d.monthValue}/${d.dayOfMonth}"

    private fun propose(p: AgentAction): JSONObject {
        proposals += p
        return JSONObject().put("proposed", p.summary).put("status", "사용자 확인을 기다려요")
    }

    private fun change(title: String, summary: String, run: suspend () -> String): JSONObject =
        propose(AgentAction(nextId++, AgentAction.Kind.CHANGE, summary = summary, title = title, run = run))

    private suspend fun proposeAdd(a: JSONObject): JSONObject {
        val d = date(a, "date") ?: throw IllegalArgumentException("date가 필요해요")
        val amount = a.long("amount")?.takeIf { it > 0 } ?: throw IllegalArgumentException("amount는 0보다 큰 정수")
        val label = a.str("label") ?: throw IllegalArgumentException("label이 필요해요")
        val t = type(a.str("type")) ?: EntryType.SPEND
        val c = category(a.str("category"))
        val acc = accountByName(a.str("account"))
        val to = if (t == EntryType.TRANSFER) accountByName(a.str("to_account")) else null
        val kind = when (t) { EntryType.INCOME -> "수입"; EntryType.TRANSFER -> "이체"; EntryType.REFUND -> "환불"; else -> "지출" }
        return propose(
            AgentAction(
                nextId++, AgentAction.Kind.ADD, date = d, amount = amount, label = label, type = t, category = c, accountId = acc, toAccountId = to,
                summary = "${short(d)} $label ${won(amount)} $kind 적기" + (c?.let { " · ${it.label}" } ?: ""),
            ),
        )
    }

    private suspend fun proposeEdit(a: JSONObject): JSONObject {
        val id = a.long("id")?.takeIf { it > 0 } ?: throw IllegalArgumentException("id가 필요해요")
        val e = repo.entryNow(id) ?: throw IllegalArgumentException("기록 $id 를 찾지 못했어요")
        val d = date(a, "date")
        val amount = a.long("amount")?.also { if (it <= 0) throw IllegalArgumentException("amount는 0보다 큰 정수") }
        val label = a.str("label")
        val t = type(a.str("type"))
        val c = category(a.str("category"))
        val acc = accountByName(a.str("account"), required = a.str("account") != null)
        val to = accountByName(a.str("to_account"), required = a.str("to_account") != null)
        val bucket = when (a.str("bucket")) { null -> null; "today" -> 0; "week" -> 1; "month" -> 2; "auto" -> -1; else -> throw IllegalArgumentException("bucket은 today·week·month·auto") }
        val want = when (a.str("need")) { null -> null; "need" -> 0; "want" -> 1; "auto" -> -1; else -> throw IllegalArgumentException("need는 need·want·auto") }
        val names = names()
        val changes = listOfNotNull(
            d?.let { "날짜 ${short(it)}" }, amount?.let { "금액 ${won(it)}" }, label?.let { "이름 '$it'" },
            t?.let { "종류 ${it.name}" }, c?.let { "분류 ${it.label}" },
            acc?.let { "통장 ${names[it]}" }, to?.let { "받은 통장 ${names[it]}" },
            bucket?.let { "예산 " + when (it) { 0 -> "오늘 몫"; 1 -> "이번 주"; 2 -> "한 달"; else -> "앱이 판단" } },
            want?.let { when (it) { 0 -> "필요"; 1 -> "욕구"; else -> "필요/욕구 분류대로" } },
        )
        if (changes.isEmpty()) throw IllegalArgumentException("바꿀 칸이 없어요")
        return propose(
            AgentAction(
                nextId++, AgentAction.Kind.EDIT, entryId = id, date = d, amount = amount, label = label, type = t, category = c,
                accountId = acc, toAccountId = to, bucket = bucket, want = want,
                summary = "${short(LocalDate.ofEpochDay(e.epochDay))} ${e.label} ${won(e.amount)} → " + changes.joinToString(", "),
            ),
        )
    }

    private suspend fun proposeDelete(a: JSONObject): JSONObject {
        val id = a.long("id")?.takeIf { it > 0 } ?: throw IllegalArgumentException("id가 필요해요")
        val e = repo.entryNow(id) ?: throw IllegalArgumentException("기록 $id 를 찾지 못했어요")
        val why = a.str("reason")
        return propose(
            AgentAction(
                nextId++, AgentAction.Kind.DELETE, entryId = id,
                summary = "${short(LocalDate.ofEpochDay(e.epochDay))} ${e.label} ${won(e.amount)} 지우기" + (why?.let { " ($it)" } ?: ""),
            ),
        )
    }

    private suspend fun proposeAnswer(a: JSONObject): JSONObject {
        val id = need(a, "id")
        val q = repo.askItemsNow().firstOrNull { it.id == id } ?: throw IllegalArgumentException("질문 $id 를 찾지 못했어요 (checkup 참고)")
        val kind = a.str("kind")?.let { k -> AskKind.entries.firstOrNull { it.name.equals(k, true) } } ?: throw IllegalArgumentException("kind가 필요해요")
        if (kind == AskKind.SETTLE) throw IllegalArgumentException("정산은 비서 화면에서 골라 주세요")
        val old = AskGuess.decode(q.guess)
        val from = accountByName(a.str("from_account"), required = a.str("from_account") != null) ?: old?.from
        val to = accountByName(a.str("to_account"), required = a.str("to_account") != null) ?: old?.to
        val cat = category(a.str("category"))?.name ?: old?.category?.takeIf { old.kind == kind }
        val remember = a.bool("remember") ?: true
        val g = AskGuess(kind, from, to, cat)
        val names = names()
        val ends = listOfNotNull(from?.let(names::get), to?.let(names::get)).joinToString(" → ")
        return change(
            "질문에 답하기",
            "${q.label} ${won(q.amount)} → ${kind.label}" + (if (ends.isNotBlank()) " ($ends)" else "") + (if (remember) " · 다음에도 이렇게" else ""),
        ) {
            repo.answerAsk(id, g, remember)
            "질문에 답했어요"
        }
    }

    private suspend fun proposeAccountRule(a: JSONObject): JSONObject {
        val word = AccountWords.clean(a.str("word") ?: throw IllegalArgumentException("word가 필요해요"))
        if (word.length < 2) throw IllegalArgumentException("word는 두 글자 이상")
        val accName = a.str("account") ?: throw IllegalArgumentException("account가 필요해요")
        val acc = accountByName(accName, required = true)!!
        val pkg = packageOf(a.str("app"))
        val days = (a.long("fix_days") ?: 60).coerceIn(0, 400)
        val names = names()
        val apps = apps()
        val n = if (days > 0) repo.wordMatches(word, pkg, days, now().toLocalDate()).count { it.accountId != acc || it.acctGuess } else 0
        val where = appName(pkg, apps)?.let { "$it 알림" } ?: "알림"
        return change(
            "규칙 배우기",
            "$where 에 '$word'이(가) 보이면 → ${names[acc]}" + (if (n > 0) " · 지난 기록 ${n}건도 고치기" else ""),
        ) {
            val fixed = repo.addAccountWord(acc, word, pkg, days, now().toLocalDate())
            if (fixed > 0) "앞으로 그렇게 적고, 지난 기록·질문 ${fixed}건도 고쳤어요" else "앞으로 그렇게 적어요"
        }.put("matching_entries_to_fix", n)
    }

    private suspend fun proposeCategoryRule(a: JSONObject): JSONObject {
        val label = a.str("label") ?: throw IllegalArgumentException("label이 필요해요")
        val c = category(a.str("category")) ?: throw IllegalArgumentException("category가 필요해요")
        if (c.income) throw IllegalArgumentException("가게 규칙은 지출 분류로만")
        return change("규칙 배우기", "'$label' 가게는 → ${c.label}") {
            val n = repo.learnCategory(label, c)
            if (n > 0) "배웠어요 · 같은 가게 ${n}건도 고쳤어요" else "배웠어요"
        }
    }

    private suspend fun proposeForget(a: JSONObject): JSONObject {
        val names = names()
        return when (a.str("kind")) {
            "category" -> {
                val key = a.str("key") ?: throw IllegalArgumentException("key가 필요해요 (rules의 category_rules)")
                val r = repo.learnedRules.first().firstOrNull { it.labelKey == key } ?: throw IllegalArgumentException("'$key' 규칙이 없어요")
                change("규칙 지우기", "가게 '${r.labelKey}' → ${Category.of(r.category).label} 잊기") { repo.forgetLearned(key); "잊었어요" }
            }
            "account_word" -> {
                val key = a.str("key") ?: throw IllegalArgumentException("key(글자)가 필요해요")
                val pkg = a.str("app")?.let { packageOf(it) }
                val accId = a.str("account")?.let { accountByName(it, required = true) }
                val hits = repo.accountWords.first().filter { (acc, r) -> r.word.equals(key, true) && (accId == null || acc.id == accId) && (a.str("app") == null || r.packageName == pkg) }
                val (acc, r) = hits.singleOrNull() ?: throw IllegalArgumentException(if (hits.isEmpty()) "'$key' 글자 규칙이 없어요" else "'$key' 규칙이 여럿이에요 — account나 app을 주세요")
                change("규칙 지우기", "알림 글자 '${r.word}' → ${acc.name} 잊기") { repo.removeAccountWord(acc.id, r); "잊었어요" }
            }
            "notification" -> {
                val id = need(a, "id")
                val r = repo.notifRules.first().firstOrNull { it.id == id } ?: throw IllegalArgumentException("기억한 알림 $id 가 없어요")
                val g = AskGuess.decode(r.decision)
                change("규칙 지우기", "기억한 알림 답 '${g?.kind?.label ?: "?"}' 잊기 (${r.count}번 쓰임)") { repo.forgetNotifRule(id); "잊었어요" }
            }
            "move" -> {
                val id = need(a, "id")
                val m = repo.moveRules.first().firstOrNull { it.id == id } ?: throw IllegalArgumentException("이체 규칙 $id 가 없어요")
                val ends = listOfNotNull(m.fromAccountId?.let(names::get), m.toAccountId?.let(names::get)).joinToString(" → ")
                change("규칙 지우기", "'${m.key}' 내 통장끼리 이체 ($ends) 잊기") { repo.forgetMoveRule(id); "잊었어요" }
            }
            "classify" -> {
                val id = need(a, "id")
                val r = repo.classifyRulesNow().firstOrNull { it.id == id } ?: throw IllegalArgumentException("분류 규칙 $id 가 없어요 (classify_rules 참고)")
                change("규칙 지우기", "내 분류 규칙 지우기: ${describe(r, names, apps())}") { repo.deleteClassifyRule(id); "지웠어요" }
            }
            else -> throw IllegalArgumentException("kind는 category·account_word·notification·move·classify")
        }
    }

    private suspend fun proposeSettings(a: JSONObject): JSONObject {
        val s = repo.settings.first() ?: throw IllegalArgumentException("아직 시작 설정을 안 했어요")
        val payDay = a.long("pay_day")?.toInt()?.also { require(it in 1..31) { "pay_day는 1~31" } }
        val settle = a.long("settlement_day")?.toInt()?.also { require(it in 1..7) { "settlement_day는 1~7" } }
        val savings = a.long("savings")?.also { require(it >= 0) { "savings는 0 이상" } }
        val owner = a.str("owner_name")
        val daily = a.strs("daily_categories")?.map { (category(it) ?: throw IllegalArgumentException("없는 분류: $it")).name }?.toSet()
        val places = a.strs("monthly_places")
        val ask = a.bool("ask_first")
        val parts = listOfNotNull(
            payDay?.let { "월급날 ${it}일" },
            settle?.let { "결산 요일 ${DayOfWeek.of(it).korean()} (다음 달부터)" },
            savings?.let { "저축 목표 ${won(it)}" },
            owner?.let { "내 이름 '$it'" },
            daily?.let { d -> "그날 쓰는 돈 분류: " + d.joinToString { Category.of(it).label } },
            places?.let { "한 달 예산에서 쓰는 곳: " + it.joinToString() },
            ask?.let { if (it) "애매한 알림 먼저 묻기 켜기" else "애매한 알림 먼저 묻기 끄기" },
        )
        if (parts.isEmpty()) throw IllegalArgumentException("바꿀 설정이 없어요")
        return change("설정 바꾸기", parts.joinToString(" · ")) {
            if (payDay != null || settle != null || savings != null) {
                repo.updateSettings(
                    repo.fixedExpenses.first(), savings ?: s.savings, DayOfWeek.of(settle ?: s.pendingSettlementDay ?: s.settlementDay),
                    applyNow = true, payDay = payDay, today = now().toLocalDate(),
                )
            }
            owner?.let { repo.saveOwnerName(it) }
            daily?.let { repo.setDailyCategories(it) }
            places?.let { repo.setMonthlyPlaces(it, now().toLocalDate()) }
            ask?.let { repo.setAskFirst(it) }
            "설정을 바꿨어요"
        }
    }

    private suspend fun proposeCategoryBudget(a: JSONObject): JSONObject {
        val c = category(a.str("category")) ?: throw IllegalArgumentException("category가 필요해요")
        if (c.income) throw IllegalArgumentException("예산은 지출 분류에만")
        val amount = need(a, "amount").coerceAtLeast(0)
        return change("예산 정하기", if (amount == 0L) "${c.label} 한 달 예산 없애기" else "${c.label} 한 달 예산 ${won(amount)}") {
            val now = repo.categoryBudgets.first().toMutableMap()
            if (amount == 0L) now.remove(c) else now[c] = amount
            repo.saveCategoryBudgets(now)
            "예산을 정했어요"
        }
    }

    private suspend fun proposeFixed(a: JSONObject): JSONObject {
        val list = repo.fixedExpenses.first()
        val action = a.str("action") ?: throw IllegalArgumentException("action이 필요해요")
        val names = names()
        val acc = accountByName(a.str("account"), required = a.str("account") != null)
        val cat = category(a.str("category"))?.name
        val day = a.long("day")?.toInt()?.also { require(it in 1..31) { "day는 1~31" } }
        suspend fun save(next: List<FixedExpenseEntity>) {
            val s = repo.settings.first() ?: throw IllegalStateException("아직 시작 설정을 안 했어요")
            repo.updateSettings(next, s.savings, DayOfWeek.of(s.pendingSettlementDay ?: s.settlementDay), applyNow = true, today = now().toLocalDate())
        }
        return when (action) {
            "add" -> {
                val name = a.str("name") ?: throw IllegalArgumentException("name이 필요해요")
                val amount = a.long("amount")?.takeIf { it > 0 } ?: throw IllegalArgumentException("amount는 0보다 큰 정수")
                val f = FixedExpenseEntity(name = name.take(20), amount = amount, day = day, accountId = acc, category = cat ?: Category.BILLS.name)
                change("고정 지출", "고정 지출 더하기: $name ${won(amount)}" + (day?.let { " · 매달 ${it}일" } ?: "") + (acc?.let { " · ${names[it]}" } ?: "")) {
                    save(repo.fixedExpenses.first() + f); "고정 지출을 더했어요"
                }
            }
            "edit" -> {
                val id = need(a, "id")
                val f = list.firstOrNull { it.id == id } ?: throw IllegalArgumentException("고정 지출 $id 가 없어요 (schedules 참고)")
                val next = f.copy(
                    name = a.str("name")?.take(20) ?: f.name, amount = a.long("amount")?.takeIf { it > 0 } ?: f.amount,
                    day = day ?: f.day, accountId = acc ?: f.accountId, category = cat ?: f.category,
                )
                if (next == f) throw IllegalArgumentException("바꿀 칸이 없어요")
                change("고정 지출", "고정 지출 '${f.name}' 고치기 → ${next.name} ${won(next.amount)}" + (next.day?.let { " · 매달 ${it}일" } ?: "")) {
                    save(repo.fixedExpenses.first().map { if (it.id == id) next else it }); "고정 지출을 고쳤어요"
                }
            }
            "delete" -> {
                val id = need(a, "id")
                val f = list.firstOrNull { it.id == id } ?: throw IllegalArgumentException("고정 지출 $id 가 없어요 (schedules 참고)")
                change("고정 지출", "고정 지출 '${f.name}' ${won(f.amount)} 지우기") {
                    save(repo.fixedExpenses.first().filter { it.id != id }); "고정 지출을 지웠어요"
                }
            }
            else -> throw IllegalArgumentException("action은 add·edit·delete")
        }
    }

    private suspend fun proposeAccount(a: JSONObject): JSONObject {
        val action = a.str("action") ?: throw IllegalArgumentException("action이 필요해요")
        val type = a.str("type")?.let { t -> AccountType.entries.firstOrNull { it.name.equals(t, true) }?.name ?: throw IllegalArgumentException("없는 자산 종류: $t") }
        val balance = a.long("balance")
        return when (action) {
            "add" -> {
                val name = a.str("name") ?: throw IllegalArgumentException("name이 필요해요")
                val t = type ?: AccountType.BANK.name
                change("자산", "자산 더하기: $name (${enumOr(t, AccountType.ETC).label})" + (balance?.let { " · 잔액 ${won(it)}" } ?: "")) {
                    repo.saveAccount(AccountEntity(name = name.take(20), type = t, opening = balance ?: 0, sortOrder = 0), today = now().toLocalDate())
                    "자산을 더했어요"
                }
            }
            "edit" -> {
                val id = accountByName(a.str("account") ?: throw IllegalArgumentException("account가 필요해요"), required = true)!!
                val acc = repo.accountsNow().first { it.id == id }
                val name = a.str("name")
                if (name == null && type == null && balance == null) throw IllegalArgumentException("바꿀 칸이 없어요")
                val parts = listOfNotNull(name?.let { "이름 '$it'" }, type?.let { "종류 ${enumOr(it, AccountType.ETC).label}" }, balance?.let { "지금 잔액 ${won(it)}로 맞추기" })
                change("자산", "${acc.name} → " + parts.joinToString(", ")) {
                    val cur = repo.accountsNow().first { it.id == id }
                    repo.saveAccount(cur.copy(name = (name ?: cur.name).take(20), type = type ?: cur.type), balance, now().toLocalDate())
                    "자산을 고쳤어요"
                }
            }
            "hide" -> {
                val id = accountByName(a.str("account") ?: throw IllegalArgumentException("account가 필요해요"), required = true)!!
                val acc = repo.accountsNow().first { it.id == id }
                change("자산", "${acc.name} 숨기기 (기록은 남아요)") {
                    repo.saveAccount(repo.accountsNow().first { it.id == id }.copy(hidden = true), today = now().toLocalDate())
                    "숨겼어요"
                }
            }
            else -> throw IllegalArgumentException("action은 add·edit·hide")
        }
    }

    private suspend fun proposePlan(a: JSONObject): JSONObject {
        val d = date(a, "date") ?: throw IllegalArgumentException("date가 필요해요")
        val amount = a.long("amount")?.takeIf { it > 0 } ?: throw IllegalArgumentException("amount는 0보다 큰 정수")
        val label = a.str("label") ?: throw IllegalArgumentException("label이 필요해요")
        val c = category(a.str("category")) ?: Category.ETC
        val monthly = a.bool("monthly") ?: false
        return change("계획", "${short(d)} $label ${won(amount)} 나갈 계획" + (if (monthly) " · 한 달에 나눠서" else "")) {
            repo.savePlan(PlanEntity(epochDay = d.toEpochDay(), amount = amount, label = label, category = c.name, monthly = monthly, createdEpochDay = now().toLocalDate().toEpochDay()))
            "계획을 더했어요"
        }
    }

    private suspend fun proposeGoal(a: JSONObject): JSONObject {
        val name = a.str("name") ?: throw IllegalArgumentException("name이 필요해요")
        val target = a.long("target")?.takeIf { it > 0 } ?: throw IllegalArgumentException("target은 0보다 큰 정수")
        return change("저축 목표", "저축 목표 '$name' ${won(target)}") {
            repo.addGoal(name.take(20), target, "🎯", now().toLocalDate()); "목표를 더했어요"
        }
    }

    private suspend fun proposeWish(a: JSONObject): JSONObject {
        val name = a.str("name") ?: throw IllegalArgumentException("name이 필요해요")
        val price = a.long("price")?.takeIf { it > 0 } ?: throw IllegalArgumentException("price는 0보다 큰 정수")
        return change("사고 싶은 것", "'$name' ${won(price)} 7일 참아 보기") {
            repo.addWish(name.take(30), price, a.str("note").orEmpty(), now().toLocalDate()); "7일 참기 목록에 넣었어요"
        }
    }
}
