package com.simbio.don.app.data

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

/** 초기 설정. 한 줄만 쓴다 (id = 0). */
@Entity(tableName = "settings")
data class SettingsEntity(
    @PrimaryKey val id: Int = 0,
    val payDay: Int,
    /** java.time.DayOfWeek 값 (1 = 월요일) */
    val settlementDay: Int,
    val savings: Long,
    /** 결산 요일 변경은 다음 달부터 적용 — 다음 주기에 쓸 값 */
    val pendingSettlementDay: Int? = null,
    /** 기본 소분류를 넣었는지 (한 번만, 지운 것을 되살리지 않게) */
    @ColumnInfo(defaultValue = "0") val subSeeded: Boolean = false,
    /** 지난 결산 마일을 한 번 소급해 줬는지 (0.11) */
    @ColumnInfo(defaultValue = "0") val milesSeeded: Boolean = false,
    /** 마일 키우기: 마지막으로 이자를 붙인 날 (epochDay) */
    val growEpochDay: Long? = null,
    /** 내 이름 (예금주) — 송금·입금 알림에 이 이름이 보이면 내 계좌끼리 옮긴 돈으로 본다 */
    val ownerName: String? = null,
    /** "그날 쓰는 돈"으로 볼 분류 (쉼표로) — 오늘 몫에서 뺀다. 나머지는 이번 주에서 나눈다 */
    @ColumnInfo(defaultValue = "FOOD,CAFE,DELIVERY,TRANSPORT") val dailyCategories: String = "FOOD,CAFE,DELIVERY,TRANSPORT",
    /** "한 달 예산에서" 쓰는 곳 (쉼표로, 이름에 들어 있으면) — 주유소처럼 한 달에 한 번 큰돈. 한 번 고르면 그 가게를 더한다 */
    @ColumnInfo(defaultValue = MONTHLY_DEFAULT) val monthlyPlaces: String = MONTHLY_DEFAULT,
    /**
     * 애매한 알림(입금·송금·이체·저축·카드값 등)은 바로 적지 않고 비서가 짐작만 해서 물어본 뒤 적는다.
     * 카드 결제처럼 분명한 건 그대로 적는다. 새로 설치한 앱·업데이트한 앱은 켜져 있다 (DB 기본값 1).
     */
    @ColumnInfo(defaultValue = "1") val askFirst: Boolean = false,
    /** 내 분류 규칙 (0.46, [com.simbio.don.notify.ClassifyRules] 저장 글) — "이 글자면 무시", "편의점이면 생활비 지출" */
    @ColumnInfo(defaultValue = "") val classifyRules: String = "",
)

/** 고정 지출. [day]를 정하면 그날 가계부에 자동으로 적는다 (그 전에 결제 알림이 오면 알림으로). */
@Entity(tableName = "fixed_expense")
data class FixedExpenseEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val amount: Long,
    /** 매달 나가는 날 (1~31, 모르면 null) */
    val day: Int? = null,
    /** 빠져나가는 자산 */
    val accountId: Long? = null,
    @ColumnInfo(defaultValue = "BILLS") val category: String = "BILLS",
    /** 마지막으로 처리한 납부일 (epochDay). 그 기록을 지워도 다시 적지 않게 */
    val lastDueEpochDay: Long? = null,
)

/** 월급이 어디서 왔는지 */
enum class SalarySource {
    /** 처음 설정에서 넣음 */
    ONBOARDING,

    /** 월급 입금 알림(또는 직접 적은 월급 수입)으로 맞춤 */
    NOTIFICATION,

    /** 새 달이 됐지만 입금을 아직 못 봐서 지난달 월급으로 둠 */
    ESTIMATED,

    /** 사용자가 고침 */
    MANUAL,
}

/** 자산 종류 */
enum class AccountType(val label: String) {
    CASH("현금"),
    BANK("은행"),
    CARD("카드"),
    ETC("기타"),

    /** 적금·예금·파킹 통장 — 모으는 돈 */
    SAVINGS("저축·예금"),

    /** 주식·펀드·연금 — 모으는 돈 (값이 오르내려 자산 점검 때 지금 금액을 적는다) */
    INVEST("투자"),
    ;

    /** 모으는 돈 (홈 "모은 돈"과 자산 점검에 들어감) */
    val grows: Boolean get() = this == SAVINGS || this == INVEST
}

/** 자산 (현금·통장·카드). 잔액 = 처음 잔액 + 이 자산으로 적은 수입·지출·이체. */
@Entity(tableName = "account")
data class AccountEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    /** [AccountType] 이름 */
    val type: String,
    /** 처음 잔액 (카드는 보통 0, 갚을 돈이 있으면 음수) */
    val opening: Long,
    val sortOrder: Int,
    val hidden: Boolean = false,
    /** 이 앱의 결제 알림은 이 자산으로 적는다 */
    val packageName: String? = null,
    /** 알려 준 카드·계좌 끝자리 ("c1234,a88507" — [com.simbio.don.notify.AccountHints]). 알림에 이 끝자리가 있으면 이 자산으로 적는다 */
    @ColumnInfo(defaultValue = "") val tails: String = "",
    /**
     * 알림 글자 규칙 ([AccountWords]): 알림에 이 말이 있으면 이 자산으로 적는다 (앱을 정하면 그 앱 알림에서만).
     * 예: 토스 알림에 "하나은행"이 있으면 하나은행 생활비 통장. 사용자가 AI 대화나 비서에서 정한다
     */
    @ColumnInfo(defaultValue = "") val words: String = "",
)

/** 한 주기(월급날 ~ 다음 월급날 전날). 처음 설정 때 만들고, 그다음부터는 월급날마다 자동으로 만든다. */
@Entity(tableName = "cycle")
data class CycleEntity(
    /** "2026-10" 형식 */
    @PrimaryKey val nominal: String,
    val salary: Long,
    /** 실제 입금일 (epochDay) */
    val startEpochDay: Long,
    /** 이 주기에 쓸 결산 요일 */
    val settlementDay: Int,
    val savings: Long,
    /** 이 주기 시작 때의 고정비 합계 */
    val fixedTotal: Long,
    /** 한 달 중간에 처음 시작한 달: 주 예산으로 나눌 금액을 직접 정함 */
    val budgetOverride: Long? = null,
    /** [SalarySource] 이름 */
    @ColumnInfo(defaultValue = "MANUAL") val salarySource: String = SalarySource.MANUAL.name,
    /** 새 달 시작 안내를 봤는지 */
    @ColumnInfo(defaultValue = "1") val noticeShown: Boolean = true,
    /** 이번 달 안에서 생활비를 늘리거나 줄인 만큼 (남은 생활비를 통장에 맞춤 등). 쓴 돈이 아니라 예산이 바뀐 것 */
    @ColumnInfo(defaultValue = "0") val budgetAdjust: Long = 0,
)

@Entity(tableName = "entry")
data class EntryEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val epochDay: Long,
    val amount: Long,
    val label: String,
    /** com.simbio.don.budget.EntryType 이름 */
    val type: String,
    /** com.simbio.don.budget.EntrySource 이름 */
    val source: String,
    /** 알림에서 온 경우: 중복 판정용 */
    val packageName: String? = null,
    val postedAtEpochSecond: Long? = null,
    /** com.simbio.don.budget.Category 이름 */
    @ColumnInfo(defaultValue = "ETC") val category: String = "ETC",
    @ColumnInfo(defaultValue = "") val memo: String = "",
    /** 돈이 나가거나 들어온 자산 (이체면 보낸 자산) */
    val accountId: Long? = null,
    /** 이체 받은 자산 */
    val toAccountId: Long? = null,
    /** 시각 (0시부터 분, 모르면 null) */
    val minuteOfDay: Int? = null,
    /** 고정 지출에서 온 기록 */
    val fixedId: Long? = null,
    /** 소분류 */
    val sub: String? = null,
    /** 할부에서 온 기록과 몇 번째인지 ("2/6") */
    val installmentId: Long? = null,
    val installmentNo: String? = null,
    /** 반복 수입에서 온 기록 */
    val incomeId: Long? = null,
    /** 알림 글이 송금·이체로 나간 것이었음 (곧 같은 금액이 들어오면 내 계좌끼리 이체로 합친다) */
    @ColumnInfo(defaultValue = "0") val sentOut: Boolean = false,
    /** 나눠 낼 돈을 내가 다 냈을 때 내 몫 (생활비·통계에는 이만큼만, 잔액에는 낸 돈 전부). null이면 전부 내 몫 */
    val share: Long? = null,
    /** 몇 명이서 나눴는지 (보이기용) */
    val people: Int? = null,
    /** 정산으로 받은 돈이면 어느 나눠 낸 기록의 것인지 (수입이 아니라 이체처럼 잔액에만) */
    val settleFor: Long? = null,
    /** 남이 내서 내가 보낼 돈 — 아직 안 보냄 (생활비에는 들어가고 잔액은 보낼 때) */
    @ColumnInfo(defaultValue = "0") val owe: Boolean = false,
    /** 알림에서 온 기록의 알림 글 (300자, 이 폰에만 · 백업에 안 넣음). 이름을 고치면 그 앱의 가게 이름 자리를 배운다 */
    val rawText: String? = null,
    /** 알림에 가게 이름이 없어 "○○카드 결제"처럼 적은 것 — 이름을 적어 달라고 보인다 */
    @ColumnInfo(defaultValue = "0") val nameUnknown: Boolean = false,
    /** 외화로 낸 것이면 외화 금액 ("USD 12.99") — [amount]는 원화 */
    val fxText: String? = null,
    /** 알림에 원화 금액이 없어 어림 환율로 바꿨음 (환율을 받으면 다시 바꾼다) */
    @ColumnInfo(defaultValue = "0") val fxGuess: Boolean = false,
    /** 정산 짝([settleFor])을 앱이 저절로 이었는지: 0 직접·없음, 1 저절로 (확인 전), 2 "아니에요" (다시 저절로 잇지 않음) */
    @ColumnInfo(defaultValue = "0") val linkState: Int = 0,
    /** 어느 통장에서 나갔는지 앱이 짐작해서 넣은 것 (알림 앱이 자산과 안 이어져 기본 통장으로 둠) — 골라 달라고 보인다 */
    @ColumnInfo(defaultValue = "0") val acctGuess: Boolean = false,
    /** 필요(0)·욕구(1) 소비. null이면 분류로 정한다 ([com.simbio.don.budget.Wants]) */
    val want: Int? = null,
    /**
     * 내 계좌끼리 옮긴 돈:
     * 지출·수입이면 0 아직 안 물음, 2 "지출 맞아요"(다시 안 묻기).
     * 이체면 1 한쪽 알림만 봄(다른 쪽 알림이 오면 합친다), 3 양쪽 다 봄(더 합치지 않는다).
     */
    @ColumnInfo(defaultValue = "0") val moveState: Int = 0,
    /** 어느 예산에서 썼나 (직접 고름): null 앱이 판단, 0 오늘 몫(그날 쓰는 돈), 1 이번 주에 나눠서(큰 지출), 2 한 달 예산에서 */
    val bucket: Int? = null,
    /**
     * 이 기록에 합친 다른 앱 알림 (패키지, 쉼표로). 같은 결제를 카드 앱·은행 앱·월렛이 따로 알리면 한 건으로 합치는데,
     * 같은 앱이 또 알렸으면 그건 다른 결제다 (같은 가게에서 같은 금액을 두 번 산 것).
     */
    @ColumnInfo(defaultValue = "") val mergedFrom: String = "",
)

/** 사용자가 고친 가게 → 카테고리. 다음부터 같은 가게는 이 카테고리로 분류한다. */
@Entity(tableName = "category_rule")
data class CategoryRuleEntity(
    /** CategoryGuesser.key(가게 이름) */
    @PrimaryKey val labelKey: String,
    val category: String,
)

/** 확인 필요함 */
@Entity(tableName = "review_item")
data class ReviewItemEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val packageName: String,
    /** com.simbio.don.notify.RuleAction 이름 */
    val action: String,
    val amount: Long,
    val label: String,
    val postedAtEpochSecond: Long,
    /** 사용자가 판단할 수 있게 알림 문구를 남긴다. 정리하면 같이 지워진다 */
    val rawText: String,
    /** com.simbio.don.notify.ReviewReason 이름 */
    val reason: String,
    /** 중복 의심일 때 짝이 되는 지출 */
    val relatedEntryId: Long? = null,
    /** 비서의 짐작 ([AskGuess.encode]) — 물어보는 알림일 때 */
    @ColumnInfo(defaultValue = "") val guess: String = "",
    /** 알림 글의 모양 (숫자를 지운 것, [com.simbio.don.notify.NotifPattern]) — 답을 기억할 때 쓴다 */
    @ColumnInfo(defaultValue = "") val pattern: String = "",
)

/**
 * 기억한 알림: 같은 앱의 같은 모양 알림([pattern])은 사용자가 전에 고른 대로 ([decision] = [AskGuess.encode]).
 * [auto]면 묻지 않고 그대로 적고, 아니면 그 답을 먼저 골라 둔 채 묻는다. IGNORE면 버린다.
 */
@Entity(tableName = "notif_rule")
data class NotifRuleEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val packageName: String,
    val pattern: String,
    val decision: String,
    @ColumnInfo(defaultValue = "1") val auto: Boolean = true,
    @ColumnInfo(defaultValue = "0") val count: Int = 0,
    /** 사람이 알아볼 보기 글 (처음 고른 알림의 앞부분 — 이 폰에만) */
    @ColumnInfo(defaultValue = "") val sample: String = "",
    /** 마지막으로 고른 알림의 금액 */
    @ColumnInfo(defaultValue = "0") val amount: Long = 0,
    /**
     * 금액별 답: 같은 모양 알림인데 금액에 따라 답이 달랐다 (예: 같은 사람 이름으로 70만 원은 고정비 통장, 200만 원은 생활비 통장).
     * 그러면 [amount]와 비슷한 금액일 때만 이 답을 쓴다.
     */
    @ColumnInfo(defaultValue = "0") val byAmount: Boolean = false,
)

/** 은행 입금 알림 — 월급 금액 제안에만 쓴다. */
@Entity(tableName = "income")
data class IncomeEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val amount: Long,
    val postedAtEpochSecond: Long,
)

/** 알림을 읽을 앱과 키워드 규칙. */
@Entity(tableName = "app_rule")
data class AppRuleEntity(
    @PrimaryKey val packageName: String,
    val displayName: String,
    val enabled: Boolean,
    /** "IGNORE=광고,혜택;REFUND=취소,환불;..." 형식 */
    val keywordRules: String,
    /** 배운 가게 이름 자리 (MerchantSpot.encode, "2:" = 세 번째 줄 전체) */
    val merchantSpot: String? = null,
)

/**
 * 알림을 보낸 앱 목록 (본문은 저장하지 않고 패키지 이름만).
 * 설정에서 "알림 읽을 앱"을 고를 때 보여준다.
 */
@Entity(tableName = "seen_app")
data class SeenAppEntity(
    @PrimaryKey val packageName: String,
    val lastSeenEpochSecond: Long,
)

@Entity(tableName = "settled_week", primaryKeys = ["nominal", "weekIndex"])
data class SettledWeekEntity(
    val nominal: String,
    val weekIndex: Int,
    val settledAtEpochSecond: Long,
    val auto: Boolean,
    /** 결산 때의 결과 (v4부터). 그 전에 결산한 주는 savedBps = -1 (모름) */
    @ColumnInfo(defaultValue = "0") val budget: Long = 0,
    @ColumnInfo(defaultValue = "0") val spent: Long = 0,
    @ColumnInfo(defaultValue = "-1") val savedBps: Int = -1,
    @ColumnInfo(defaultValue = "0") val overspent: Long = 0,
) {
    /** 예산을 지킨 주인지 (모르면 null) */
    val kept: Boolean? get() = if (savedBps < 0) null else overspent == 0L
}

/** 카테고리별 한 달(월급날 기준) 예산. 없으면 정하지 않은 것. */
@Entity(tableName = "category_budget")
data class CategoryBudgetEntity(
    @PrimaryKey val category: String,
    val amount: Long,
)

/**
 * 모으는 목표 (작은 목표: 여행·새 폰 등). 예금·적금·투자(저축)와 따로, 목표마다 넣은 돈([GoalMoveEntity])으로 찬다.
 * [accountId]를 이으면 그 통장 잔액이 곧 목표에 모은 돈 (그 통장은 저축 합계에서 빠진다).
 * 쓴 목표(used)는 모은 돈을 쓴 것으로 남는다.
 */
@Entity(tableName = "savings_goal")
data class SavingsGoalEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val target: Long,
    /** 아이콘 이름 (ui UiIcon) */
    val icon: String,
    val createdAtEpochDay: Long,
    val sortOrder: Int,
    val achievedAtEpochDay: Long? = null,
    val used: Boolean = false,
    val accountId: Long? = null,
)

/** 목표에 넣거나 뺀 돈 ([amount] 음수면 뺌). [source]: 아낀 돈에서(SAVED) / 따로 생긴 돈(EXTRA) */
@Entity(tableName = "goal_move", indices = [Index("goalId")])
data class GoalMoveEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val goalId: Long,
    val epochDay: Long,
    val amount: Long,
    val source: String,
)

/** 목표에 넣은 돈이 어디서 왔는지 */
enum class GoalSource(val label: String) {
    /** 생활비에서 아낀 돈 (결산으로 남은 돈) */
    SAVED("아낀 돈에서"),

    /** 보너스·용돈처럼 따로 생긴 돈 */
    EXTRA("따로 생긴 돈"),
}

/** 모의로 산 물건. 실제 돈과 무관한 게임 기록이다. */
@Entity(tableName = "mock_purchase")
data class MockPurchaseEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val price: Long,
    /** com.simbio.don.game.ItemKind 이름 */
    val kind: String,
    /** 공유해 온 쇼핑몰 (없으면 null) */
    val store: String? = null,
    val epochDay: Long,
    /** com.simbio.don.game.PurchaseStatus 이름 */
    val status: String,
    val createdAtEpochSecond: Long,
    /** 서비스면 내용 ("look:…" = 뷰티샵 시술, 도착하면 얼굴·머리가 바뀐다) */
    val payload: String? = null,
    /** 도착할 때 정한 카드 반짝이 (com.simbio.don.game.CardGrade 이름) */
    val grade: String? = null,
)

/** 내 집과 캐릭터. 한 줄만 쓴다 (id = 0). */
@Entity(tableName = "house")
data class HouseEntity(
    @PrimaryKey val id: Int = 0,
    /** com.simbio.don.game.HouseLevel 이름 */
    val level: String = "ONE_ROOM",
    val characterName: String = "나",
    /** 캐릭터 모습 (com.simbio.don.game.CharacterLook.encode). 비면 기본 */
    val look: String = "",
    /** 수납 가구·인테리어 (com.simbio.don.game.HouseSetup.encode) */
    @ColumnInfo(defaultValue = "") val setup: String = "",
    /** 옷장에서 산 것 ("top:knit,hat:cap") */
    @ColumnInfo(defaultValue = "") val owned: String = "",
    /** 첫 꾸미기는 공짜 (얼굴·머리 바꾸기 한 번) */
    @ColumnInfo(defaultValue = "1") val freeMakeover: Boolean = true,
    /** 집 화면에 다는 칭호 (세트·도감으로 얻음, 비면 없음) */
    @ColumnInfo(defaultValue = "") val title: String = "",
    /** 집 친구(동물) 돌보기 상태 (com.simbio.don.game.PetState.encode) */
    @ColumnInfo(defaultValue = "") val pet: String = "",
)

/** 직접 만든 카테고리. [name]은 "U" + 번호 (기록에는 이 이름이 저장된다) */
@Entity(tableName = "category_def")
data class CategoryDefEntity(
    @PrimaryKey val name: String,
    val label: String,
    val income: Boolean,
    /** ui/kit 아이콘 이름 */
    val icon: String,
    /** ARGB */
    val color: Long,
    val sortOrder: Int = 0,
)

/** 소분류. 카테고리마다 순서대로 */
@Entity(tableName = "subcategory")
data class SubcategoryEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    /** com.simbio.don.budget.Category 이름 */
    val category: String,
    val name: String,
    val sortOrder: Int = 0,
)

/** 할부 하나. 달마다 나눈 기록이 [EntryEntity.installmentId]로 이어진다 */
@Entity(tableName = "installment")
data class InstallmentEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val label: String,
    val total: Long,
    val months: Int,
    /** 처음 낸 날 (산 날) */
    val firstEpochDay: Long,
    val category: String,
    val accountId: Long? = null,
)

/** 반복 수입 (월급 말고). [day]일에 가계부에 저절로 적고, 입금 알림이 오면 알림으로 고친다 */
@Entity(tableName = "recurring_income")
data class RecurringIncomeEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val amount: Long,
    val day: Int,
    val accountId: Long? = null,
    @ColumnInfo(defaultValue = "SIDE_INCOME") val category: String = "SIDE_INCOME",
    val lastDueEpochDay: Long? = null,
)

/** 마일이 오간 기록. 지갑([account] = WALLET)과 키우기(GROW)의 잔액은 이 기록의 합 */
@Entity(tableName = "mile_tx", indices = [androidx.room.Index(value = ["refKey"], unique = true)])
data class MileTxEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val epochDay: Long,
    /** 들어오면 +, 나가면 − */
    val amount: Long,
    /** EARN · BONUS · BUY · DEPOSIT · WITHDRAW · INTEREST · GAME */
    val kind: String,
    /** WALLET · GROW */
    val account: String = "WALLET",
    val memo: String = "",
    /** 같은 결산을 두 번 적립하지 않게 ("2026-10#2:EARN"), 그 밖엔 null */
    val refKey: String? = null,
)

/** 미니게임 한 판 ([miles]는 상한 안에서 실제로 받은 마일) */
@Entity(tableName = "game_play")
data class GamePlayEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    /** com.simbio.don.game.MiniGame 이름 */
    val game: String,
    val epochDay: Long,
    val score: Int,
    val miles: Long,
)

/**
 * 자산 점검: 모으는 통장(저축·투자)의 그날 실제 금액. 점검 뒤 잔액 = 이 금액 + 그 뒤 기록.
 * 넣은 돈(원금)과 견줘 불어난 돈을 본다.
 */
@Entity(tableName = "asset_check", indices = [androidx.room.Index(value = ["accountId"])])
data class AssetCheckEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val accountId: Long,
    val epochDay: Long,
    val value: Long,
)

/**
 * 돈 나갈 계획: 아직 안 쓴, 쓸 예정인 돈. 실제 기록과 따로 두고, 쓰면 그 기록과 이어 계획과 실제를 견준다.
 * [doneEntryId]·[doneAmount]가 있으면 썼음, [canceled]면 안 쓰기로 함.
 */
/**
 * 사고 싶은 것: 바로 사지 않고 [remindEpochDay]까지 참아 본다 (7일). 그날 "아직도 사고 싶나요?"를 묻고,
 * 그래도 사고 싶으면 사서 가계부에 적고([entryId]), 안 사면 참아서 아낀 돈이 된다.
 */
/**
 * 내 통장끼리 옮긴 돈을 배운 것: [fromAccountId] 통장에서 [key](받는 사람·내용)로 나간 송금은 [toAccountId] 통장으로 간 이체,
 * 또는 [toAccountId] 통장에 [key](보낸 사람)로 들어온 돈은 [fromAccountId]에서 온 이체. 둘 중 하나는 null일 수 있다(앱에 없는 통장).
 * [side]: OUT 나간 알림에서 배운 것, IN 들어온 알림에서 배운 것.
 */
@Entity(tableName = "move_rule")
data class MoveRuleEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val side: String,
    val key: String,
    val fromAccountId: Long?,
    val toAccountId: Long?,
    @ColumnInfo(defaultValue = "0") val count: Int = 0,
)

@Entity(tableName = "wish")
data class WishEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val price: Long,
    @ColumnInfo(defaultValue = "") val note: String = "",
    val createdEpochDay: Long,
    val remindEpochDay: Long,
    /** WAITING 참는 중 · BOUGHT 샀음 · SKIPPED 안 사기로 함 */
    @ColumnInfo(defaultValue = "WAITING") val status: String = "WAITING",
    val doneEpochDay: Long? = null,
    val entryId: Long? = null,
    /** 참은 날이 다 돼 알림을 보냈는지 */
    @ColumnInfo(defaultValue = "0") val notified: Boolean = false,
)

@Entity(tableName = "plan")
data class PlanEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val epochDay: Long,
    val amount: Long,
    val label: String,
    /** com.simbio.don.budget.Category 이름 */
    val category: String = "ETC",
    val memo: String = "",
    val doneEntryId: Long? = null,
    val doneAmount: Long? = null,
    val doneEpochDay: Long? = null,
    val canceled: Boolean = false,
    /** 폰 캘린더 일정과 이어졌으면 그 일정 id (CalendarContract.Events._ID) */
    val eventId: Long? = null,
    /** 이 앱이 캘린더에 만든 일정이면 계획을 지울 때 일정도 지운다 */
    @ColumnInfo(defaultValue = "0") val calendarOwned: Boolean = false,
    /** 들어온 결제와 저절로 이었음 (아니면 "아니에요"로 풀 수 있게) */
    @ColumnInfo(defaultValue = "0") val autoLinked: Boolean = false,
    /** "이 계획 아니에요" 한 기록 id들 ("12,40") — 다시 묻거나 잇지 않는다 */
    @ColumnInfo(defaultValue = "") val rejected: String = "",
    /** 한 달에 나눠서 (경조사처럼 큰돈): 그 주만 깎지 않고 이번 달 남은 주에 나눠 뺀다 */
    @ColumnInfo(defaultValue = "0") val monthly: Boolean = false,
    /** 만든 날 (한 달에 나눠서면 이 주부터 나눈다, 0 = 모름 → 그 달 처음부터) */
    @ColumnInfo(defaultValue = "0") val createdEpochDay: Long = 0,
    /** 이 예산으로 쓴 결제들 ("12,40" — 1차·2차처럼 여럿). 비었으면 [doneEntryId] 하나 */
    @ColumnInfo(defaultValue = "") val linked: String = "",
) {
    fun rejects(entryId: Long): Boolean = rejected.split(",").any { it == entryId.toString() }

    /** 이 예산과 이은 결제 id들 */
    val entryIds: List<Long>
        get() = linked.split(",").mapNotNull { it.trim().toLongOrNull() }.ifEmpty { listOfNotNull(doneEntryId) }

    val done: Boolean get() = doneAmount != null
    val open: Boolean get() = !done && !canceled
}

/** 환율 (1단위에 몇 원). [source]: EXCHANGE(내 환전 알림) · PUBLIC(공개 환율) · MANUAL(직접) */
@Entity(tableName = "fx_rate")
data class FxRateEntity(
    @PrimaryKey val currency: String,
    val rate: Double,
    val epochDay: Long,
    val source: String,
)

/** 알림에 온 잔액과 앱이 계산한 잔액이 다를 때 (자산마다 마지막 한 건) */
@Entity(tableName = "balance_gap")
data class BalanceGapEntity(
    @PrimaryKey val accountId: Long,
    /** 알림에 적힌 실제 잔액 */
    val real: Long,
    /** 그때 앱이 계산한 잔액 */
    val app: Long,
    val atEpochSecond: Long,
)

/** 폰 캘린더를 안 이었을 때 이 앱 안에 두는 일정 (이으면 폰 캘린더로 옮길 수 있다) */
@Entity(tableName = "app_event")
data class AppEventEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val title: String,
    val startEpochDay: Long,
    /** 0시부터 분 (하루 종일이면 null) */
    val startMinute: Int? = null,
    val endEpochDay: Long,
    val endMinute: Int? = null,
    @ColumnInfo(defaultValue = "") val location: String = "",
    @ColumnInfo(defaultValue = "") val memo: String = "",
    /** 반복: NONE · DAILY · WEEKLY · MONTHLY · YEARLY */
    @ColumnInfo(defaultValue = "NONE") val repeat: String = "NONE",
    /** 몇 분 전에 알림 (없으면 null) */
    val reminder: Int? = null,
    @ColumnInfo(defaultValue = "0") val color: Int = 0,
)
