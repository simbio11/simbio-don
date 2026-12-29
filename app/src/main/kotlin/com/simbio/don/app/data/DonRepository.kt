package com.simbio.don.app.data

import com.simbio.don.game.Slot
import com.simbio.don.game.Shop
import com.simbio.don.game.Miles
import com.simbio.don.game.MileGrowth
import com.simbio.don.game.HouseSetup
import com.simbio.don.game.CardGrade
import com.simbio.don.game.Dex
import com.simbio.don.game.MiniGame
import com.simbio.don.game.MiniGameRewards
import com.simbio.don.game.Sets
import com.simbio.don.notify.SelfTransfer
import com.simbio.don.budget.Subcategories
import com.simbio.don.budget.addSafely
import com.simbio.don.budget.RecurringIncomes
import com.simbio.don.budget.Installments
import android.content.Context
import com.simbio.don.budget.BudgetEngine
import com.simbio.don.budget.Category
import com.simbio.don.budget.CategoryGuesser
import com.simbio.don.budget.Entry
import com.simbio.don.budget.Stats
import com.simbio.don.budget.CycleLedger
import com.simbio.don.budget.CyclePlan
import com.simbio.don.budget.EntrySource
import com.simbio.don.budget.EntryType
import com.simbio.don.budget.FixedExpense
import com.simbio.don.budget.PayCycle
import com.simbio.don.budget.Payday
import com.simbio.don.budget.Settlement
import com.simbio.don.budget.WeekResult
import com.simbio.don.game.HouseLayout
import com.simbio.don.game.CharacterLook
import com.simbio.don.game.HouseLevel
import com.simbio.don.game.ItemKind
import com.simbio.don.game.MockItem
import com.simbio.don.game.MockWallet
import com.simbio.don.game.Mood
import com.simbio.don.game.Moods
import com.simbio.don.game.PurchaseStatus
import com.simbio.don.game.Wishlist
import com.simbio.don.game.WeeklySettlement
import com.simbio.don.notify.AppRule
import com.simbio.don.notify.Decision
import com.simbio.don.notify.DefaultApps
import com.simbio.don.notify.NotificationParser
import com.simbio.don.notify.ParsedPayment
import com.simbio.don.notify.RawNotification
import com.simbio.don.notify.ReviewPolicy
import com.simbio.don.notify.ReviewReason
import com.simbio.don.notify.RuleAction
import androidx.room.withTransaction
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.withContext
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import com.simbio.don.notify.ParseResult
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.Mutex
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.YearMonth

/** 결산할 수 있는 지난 주. 새 달이 시작돼도 지난달 마지막 주는 결산 화면으로 본다 */
data class PendingWeek(val nominal: String, val result: WeekResult)

/** 새 달이 자동으로 시작됐다는 안내 ([previous]는 지난달 월급) */
data class SalaryNotice(val salary: Long, val source: SalarySource, val start: LocalDate, val previous: Long? = null)

/** 홈에 보여주는 분석: 월말 예측·무지출 날·한 줄 분석·정기 결제·다가오는 결제·이번 달 계획 */
data class HomeInsights(
    val plans: com.simbio.don.budget.PlanSummary? = null,
    val forecast: com.simbio.don.budget.MonthForecast? = null,
    val noSpend: com.simbio.don.budget.NoSpend? = null,
    val insights: List<com.simbio.don.budget.Insight> = emptyList(),
    val subscriptions: List<com.simbio.don.budget.Subscription> = emptyList(),
    val upcoming: List<com.simbio.don.budget.Upcoming> = emptyList(),
)

/** 첫 화면에 필요한 것 전부. */
/** 계획과 맞을 것 같은 실제 지출 */
data class PlanHint(val plan: PlanEntity, val entry: EntryEntity, val fit: com.simbio.don.budget.PlanFit)

data class HomeState(
    val today: LocalDate,
    /** 지금 (1분마다 갱신) — 방 창밖 시간대, 찜 24시간 */
    val now: LocalDateTime,
    val payDay: Int,
    val cycle: PayCycle,
    val plan: CyclePlan,
    val ledger: CycleLedger,
    val results: List<WeekResult>,
    val currentWeek: WeekResult?,
    val savedSoFar: Long,
    val reviewCount: Int,
    /** 결산할 수 있는 지난 주 (가장 오래된 것부터) */
    val settleable: List<PendingWeek>,
    /** 끝난 주가 있지만 확인함이 남아 정오까지 결산을 기다리는 중 */
    val waitingForInbox: Boolean,
    /** 다음 달이 시작될 예상 월급날 */
    val nextExpectedPayday: LocalDate,
    /** 이번 달 월급 */
    val salary: Long,
    val salarySource: SalarySource,
    /** 새 달이 자동으로 시작돼 안내할 것 (봤으면 null) */
    val salaryNotice: SalaryNotice?,
    /** 이번 달 생활비가 계획에서 바뀐 만큼과 이유 (더 한 저축·통장에 맞춤) */
    val budgetChange: BudgetChange = BudgetChange.None,
    /** 이번 주기 기록 (최신순) */
    val entries: List<EntryEntity>,
    /** 이번 달 가계부 지출 (고정·예외 지출 포함, 환불 뺌) */
    val monthSpent: Long,
    /** 이번 달 생활비로 쓴 돈 (고정 지출 뺌) */
    val monthLiving: Long,
    /** 이번 주 남은 돈 ÷ 남은 날 */
    val todayAllowance: Long,
    // ── 게임 ──
    val mockEntities: List<MockPurchaseEntity>,
    val mockItems: List<MockItem>,
    /** 모의 지갑 = 이번 달 가용액 − 실제 쓴 생활비 − 아직 돌려받지 않은 모의 구매 */
    val wallet: Long,
    val house: HouseLayout,
    val mood: Mood,
    // ── 가계부 더 ──
    /** 이번 달 수입 */
    val monthIncome: Long = 0,
    val categoryBudgets: Map<Category, Long> = emptyMap(),
    /** 지금까지 모은 돈 모두 (저축 + 목표 + 아직 목표에 안 넣은 아낀 돈) */
    val savedTotal: Long = 0,
    /** 이번 달 생활비에서 아낀 돈 (지금까지) */
    val savedThisMonth: Long = 0,
    val goals: List<GoalProgress> = emptyList(),
    /** 예산을 지킨 결산이 몇 주 연속인지 */
    val streak: Int = 0,
    /** 자산과 잔액 */
    val accounts: List<AccountBalance> = emptyList(),
    /** 내 캐릭터 모습 */
    val look: CharacterLook = CharacterLook.MALE,
    /** 집 친구(동물) 돌보기 상태 — 방에서 표정·말풍선에 쓴다 */
    val pet: com.simbio.don.game.PetState = com.simbio.don.game.PetState(),
    // ── M2 ──
    val miles: MileState = MileState(),
    /** 수납 가구·인테리어 */
    val setup: HouseSetup = HouseSetup(),
    /** 옷장에서 산 것 */
    val owned: Set<String> = emptySet(),
    /** 첫 꾸미기(얼굴·머리)는 공짜 */
    val freeMakeover: Boolean = true,
    // ── M3 ──
    /** 집 화면에 다는 칭호 (없으면 빈 칸) */
    val title: String = "",
    val game: GameState = GameState(),
    // ── 0.13 ──
    /** 모으는 돈 (저축·투자 통장) */
    val wealth: Wealth = Wealth(emptyList(), emptyList()),
    /** 이번 달 자산 점검을 아직 안 함 (모으는 통장이 있고, 월급날 뒤 점검이 없음) */
    val assetCheckDue: Boolean = false,
    val insights: HomeInsights = HomeInsights(),
    /** 돈 나갈 계획 (전부) */
    val plans: List<PlanEntity> = emptyList(),
    // ── 0.16 ──
    /** 모은 돈 나눠 보기 (저축 · 목표 · 아낀 돈) */
    val split: SavingsSplit = SavingsSplit(),
    // ── 0.19 ──
    /** "그날 쓰는 돈"으로 볼 분류 이름 */
    val dailyCategories: Set<String> = com.simbio.don.budget.DayBudgets.DEFAULT_DAILY,
    /** 오늘 몫: 그날 지출은 오늘 몫에서, 큰 지출·이번 주 계획은 이번 주에서 */
    val day: com.simbio.don.budget.DayBudget = com.simbio.don.budget.DayBudget.Empty,
) {
    val shipping: List<MockItem> get() = mockItems.filter { it.status == PurchaseStatus.SHIPPING }

    /** 찜 목록 (오래된 것부터) */
    val wishes: List<MockItem> get() = mockItems.filter { it.status == PurchaseStatus.WISHED }.sortedBy { it.createdAt }

    /** 하루가 지나 다시 물어볼 찜 */
    val readyWishes: List<MockItem>
        get() = wishes.filter { w -> w.createdAt?.let { Wishlist.isReady(it, now) } ?: true }

    /** 찜했다가 안 산 돈 */
    val gaveUpTotal: Long get() = Wishlist.gaveUpTotal(mockItems)
}

/** 내역·통계 화면용 한 달 묶음. */
data class MonthView(
    val categoryBudgets: Map<Category, Long> = emptyMap(),
    val nominal: String,
    val cycle: PayCycle,
    val plan: CyclePlan,
    val results: List<WeekResult>,
    val entities: List<EntryEntity>,
    val entries: List<Entry>,
    val previousEntries: List<Entry>,
    val today: LocalDate,
    val isCurrent: Boolean,
)

/** 마일 지갑과 키우기 */
data class MileState(
    val wallet: Long = 0,
    val grow: Long = 0,
    /** 최근 기록 (새 것 먼저) */
    val history: List<MileTxEntity> = emptyList(),
) {
    val total: Long get() = wallet + grow

    companion object {
        fun of(tx: List<MileTxEntity>) = MileState(
            wallet = tx.filter { it.account == "WALLET" }.sumOf { it.amount },
            grow = tx.filter { it.account == "GROW" }.sumOf { it.amount },
            history = tx.take(100),
        )
    }
}

/**
 * 이번 주 미니게임 마일: 이번 주에 들어온 결산 마일의 10%까지 ([cap]), 그중 이미 받은 것 ([earned]).
 * 결산 마일이 0이면 미니게임은 마일 없이 논다.
 */
data class GameState(
    val settled: Long = 0,
    val cap: Long = 0,
    val earned: Long = 0,
    /** 지금까지 한 판들 (새 것 먼저) */
    val plays: List<GamePlayEntity> = emptyList(),
) {
    val left: Long get() = (cap - earned).coerceAtLeast(0)

    /** 가장 잘한 판: 얼마일까는 많이 맞힐수록, 짝 맞추기는 적게 뒤집을수록 */
    fun best(game: MiniGame): Int? {
        val mine = plays.filter { it.game == game.name }.map { it.score }
        return if (game == MiniGame.MEMORY) mine.minOrNull() else mine.maxOrNull()
    }

    companion object {
        fun of(tx: List<MileTxEntity>, plays: List<GamePlayEntity>, week: com.simbio.don.budget.Week?): GameState {
            if (week == null) return GameState(plays = plays)
            val range = week.start.toEpochDay()..week.end.toEpochDay()
            val settled = tx.filter { (it.kind == "EARN" || it.kind == "BONUS") && it.epochDay in range }.sumOf { it.amount }
            val earned = tx.filter { it.kind == "GAME" && it.epochDay in range }.sumOf { it.amount }
            return GameState(settled, MiniGameRewards.weeklyCap(settled), earned, plays)
        }
    }
}

/** 뷰티샵·옷장에서 모습을 바꾼 결과 */
enum class LookResult {
    /** 바로 바뀜 (옷만 바꿨거나 마일로 냄) */
    SAVED,

    /** 첫 꾸미기라 공짜로 바뀜 */
    SAVED_FREE,

    /** 모의 지갑으로 예약 — 이번 주 결산 때 예산을 지키면 바뀐다 */
    BOOKED,
    NOT_ENOUGH_MILES,
    NOT_ENOUGH_WALLET,
}

/** 연간 통계: 그 해에 시작한 달(월급 주기)들 */
data class YearView(
    val year: Int,
    /** 고를 수 있는 해 (기록이 있는 해, 최근 먼저) */
    val years: List<Int>,
    /** 달마다 수입·지출 (1월부터) */
    val months: List<com.simbio.don.budget.MonthTotal>,
    val entries: List<Entry>,
) {
    val income: Long get() = months.sumOf { it.income }
    val expense: Long get() = months.sumOf { it.expense }
}

enum class ReviewResolution { APPLY_SPEND, APPLY_REFUND, APPLY_EXCEPTION, APPLY_FIXED, DISMISS }

class DonRepository(private val dao: DonDao, private val db: DonDatabase? = null) {

    /**
     * 읽고 → 판단하고 → 쓰는 작업은 한 번에 하나씩. 알림 두 개가 동시에 오거나
     * 결산·월급 확인 버튼을 두 번 눌러도 같은 돈이 두 번 기록되지 않게.
     */
    private val writeLock = Mutex()

    /** 쓰기는 한 번에 하나씩, 계산이 많아 화면(메인 스레드)을 멈추지 않게 다른 스레드에서 */
    private suspend fun <T> locked(block: suspend () -> T): T =
        withContext(Dispatchers.Default) { writeLock.withLock { block() } }

    val settings: Flow<SettingsEntity?> = dao.settings()

    /** 직접 만든 카테고리. 읽을 때마다 [Category]에 알려 준다 (기록을 읽기 전에 이름을 알게) */
    val customCategories: Flow<List<Category>> =
        dao.categoryDefs().map { defs -> defs.map { it.toCategory() }.also { Category.register(it) } }

    /** 카테고리 이름 → 소분류 */
    val subcategories: Flow<Map<String, List<SubcategoryEntity>>> = dao.subcategories().map { it.groupBy { s -> s.category } }

    val recurringIncomes: Flow<List<RecurringIncomeEntity>> = dao.recurringIncomes()
    val fixedExpenses: Flow<List<FixedExpenseEntity>> = dao.fixedExpenses()
    /** 확인함 (비서가 묻는 것은 따로 [askItems]) */
    val reviewItems: Flow<List<ReviewItemEntity>> = dao.reviewItems().map { l -> l.filter { it.reason != ReviewReason.ASK.name } }
    val appRules: Flow<List<AppRuleEntity>> = dao.appRules()
    val seenApps: Flow<List<SeenAppEntity>> = dao.seenApps()

    /** 홈에 함께 보여주는 것들 (카테고리 예산·목표·결산 기록) */
    private data class HomeExtras(
        val budgets: Map<Category, Long>,
        val goals: List<SavingsGoalEntity>,
        val settled: List<SettledWeekEntity>,
        val moves: List<GoalMoveEntity> = emptyList(),
    )

    private val extras: Flow<HomeExtras> = combine(dao.categoryBudgets(), dao.goals(), dao.allSettledWeeks(), dao.goalMoves()) { b, g, w, m ->
        HomeExtras(b.associate { Category.of(it.category) to it.amount }, g, w, m)
    }

    /** 달마다 요약 (최신 달 먼저): 월별 추이·모은 돈 */
    @OptIn(ExperimentalCoroutinesApi::class)
    fun summaries(now: Flow<LocalDateTime>): Flow<List<CycleSummary>> =
        combine(dao.settings(), dao.cycles()) { s, cs -> s to cs }.flatMapLatest { (s, cs) ->
            if (s == null || cs.isEmpty()) return@flatMapLatest flowOf(emptyList())
            combine(dao.entriesSince(cs.last().startEpochDay), now, dao.accounts()) { all, t, accounts -> Summaries.cycles(s.payDay, cs, all, t.toLocalDate(), accounts) }
        }

    /** 자산과 지금 잔액 */
    val accountBalances: Flow<List<AccountBalance>> =
        combine(dao.accounts(), dao.accountEntries(), dao.assetChecks()) { accounts, entries, checks -> AccountBalances.compute(accounts, entries, checks, LocalDate.now()) }

    /** 모으는 돈 (저축·투자 통장): 지금 금액·넣은 돈·달마다 */
    fun wealth(now: Flow<LocalDateTime>): Flow<Wealth> = balancesAndWealth(now).map { it.second }

    /** 잔액과 모으는 돈을 한 번 읽은 기록으로 같이 (모든 기록을 여러 번 읽지 않게) */
    private fun balancesAndWealth(now: Flow<LocalDateTime>): Flow<Pair<List<AccountBalance>, Wealth>> =
        combine(dao.accounts(), dao.accountEntries(), dao.assetChecks(), dao.goals(), now) { a, e, c, g, t ->
            val b = AccountBalances.compute(a, e, c, t.toLocalDate())
            // 목표에 이은 통장은 저축이 아니라 그 목표의 돈
            val forGoals = g.filter { !it.used }.mapNotNull { it.accountId }.toSet()
            b to AccountBalances.wealth(b.filter { it.account.id !in forGoals }, e, c, t.toLocalDate())
        }

    /** 최근 100일 기록 (한 줄 분석·정기 결제 찾기) */
    @OptIn(ExperimentalCoroutinesApi::class)
    private fun recentEntries(now: Flow<LocalDateTime>): Flow<List<EntryEntity>> =
        now.map { it.toLocalDate().minusDays(RECENT_DAYS).toEpochDay() }.distinctUntilChanged().flatMapLatest { dao.entriesSince(it) }

    private data class HomeMore(
        val miles: List<MileTxEntity>,
        val plays: List<GamePlayEntity>,
        val wealth: Wealth,
        val balances: List<AccountBalance>,
        val fixed: List<FixedExpenseEntity>,
        val recent: List<EntryEntity>,
        val plans: List<PlanEntity> = emptyList(),
    )

    /** PC로 보내기(생활관리 데스크탑) 재료 — [since]부터의 기록·자산·고정 지출. 알림 글·메모는 보내는 쪽(PcSnapshot)에서 뺀다 */
    suspend fun pcData(since: LocalDate): Triple<List<EntryEntity>, List<AccountEntity>, List<FixedExpenseEntity>> =
        Triple(dao.entriesBetweenNow(since.toEpochDay(), Long.MAX_VALUE / 2), dao.accounts().first(), dao.fixedExpensesNow())

    @OptIn(ExperimentalCoroutinesApi::class)
    fun home(now: Flow<LocalDateTime>): Flow<HomeState?> {
        val more = combine(
            combine(dao.mileTx(), dao.gamePlays(), balancesAndWealth(now)) { m, g, w -> Triple(m, g, w) },
            dao.fixedExpenses(),
            recentEntries(now),
            dao.plans(),
        ) { mgw, f, r, p -> HomeMore(mgw.first, mgw.second, mgw.third.second, mgw.third.first, f, r, p) }
        return combine(homeBase(now), extras, summaries(now), more) { h, x, sums, mo ->
            val accounts = mo.balances
            h?.let {
                val goals = Summaries.goals(x.goals, x.moves, accounts.associate { b -> b.account.id to b.balance })
                val split = Summaries.split(sums, mo.wealth.pots.takeIf { p -> p.isNotEmpty() }?.let { mo.wealth.total }, goals, x.moves)
                val miles = mo.miles
                val plays = mo.plays
                val day = dayOf(it, mo.plans)
                it.copy(
                    miles = MileState.of(miles),
                    game = GameState.of(miles, plays, it.currentWeek?.week),
                    wealth = mo.wealth,
                    assetCheckDue = mo.wealth.pots.isNotEmpty() && (mo.wealth.lastCheck?.isBefore(it.cycle.start) ?: true),
                    insights = insightsOf(it, mo.fixed, mo.recent, mo.plans),
                    plans = mo.plans,
                    day = day,
                    todayAllowance = day.allowance,
                    categoryBudgets = x.budgets,
                    // 목표는 넣은 돈(또는 이은 통장)으로만 찬다 — 예금·적금(저축)은 목표에 저절로 안 들어간다
                    goals = goals,
                    split = split,
                    savedTotal = split.total,
                    savedThisMonth = split.leftoverThisMonth,
                    streak = Summaries.streak(x.settled),
                    accounts = accounts,
                )
            }
        }
    }

    /** 오늘 몫 (이번 주 기록과 아직 안 쓴 계획으로) */
    private fun dayOf(h: HomeState, plans: List<PlanEntity>): com.simbio.don.budget.DayBudget {
        val w = h.currentWeek ?: return com.simbio.don.budget.DayBudget.Empty
        // 한 달에 나눠서 계획으로 쓴 기록·"한 달 예산에서" 고른 기록은 주 예산에서 이미 나눠 뺐으니 이번 주 지출로 세지 않는다
        val spreadIds = plans.filter { it.monthly }.flatMap { it.entryIds }.toSet() + h.entries.filter { monthBucket(it) }.map { it.id }
        val pairs = h.entries.filter { LocalDate.ofEpochDay(it.epochDay) in w.week && it.id !in spreadIds }
            .mapNotNull { e -> runCatching { e to e.toEntry() }.getOrNull() }
        // 계획에서 "썼어요"로 이은 기록 (미리 떼어 둔 돈이라 큰 지출로)
        val linkedIds = plans.flatMap { it.entryIds }.toSet()
        val linked = java.util.Collections.newSetFromMap(java.util.IdentityHashMap<com.simbio.don.budget.Entry, Boolean>())
        pairs.filter { it.first.id in linkedIds }.forEach { linked += it.second }
        // 기록에서 직접 고른 예산 (오늘 몫 / 이번 주에 나눠서)
        val chosen = java.util.IdentityHashMap<com.simbio.don.budget.Entry, Boolean>()
        pairs.forEach { (e, x) -> e.bucket?.takeIf { it == 0 || it == 1 }?.let { chosen[x] = it == 1 } }
        return com.simbio.don.budget.DayBudgets.of(
            w, pairs.map { it.second }, h.today, h.dailyCategories,
            plans.filter { it.open && !it.monthly }.map { LocalDate.ofEpochDay(it.epochDay) to it.amount },
            planned = { it in linked },
            chosen = { chosen[it] },
        )
    }

    /** "그날 쓰는 돈"으로 볼 분류 바꾸기 */
    suspend fun setDailyCategories(names: Set<String>) {
        val s = dao.settingsNow() ?: return
        dao.saveSettings(s.copy(dailyCategories = names.sorted().joinToString(",")))
    }

    private fun insightsOf(h: HomeState, fixed: List<FixedExpenseEntity>, recent: List<EntryEntity>, plans: List<PlanEntity> = emptyList()): HomeInsights {
        val planList = plans.map { it.toPlan() }
        // "한 달 예산에서" 쓴 큰돈(주유비 등)은 날마다 보는 속도·무지출·평소와 비교에서 뺀다 (한 달 예산에서는 미리 뺀다)
        val entries = MonthlySpend.daily(h.entries).map { it.toEntry() }
        val monthlyTotal = h.entries.filter(MonthlySpend::isMonthly).sumOf { it.share ?: it.amount }
        val recentEntries = MonthlySpend.daily(recent).mapNotNull { e -> runCatching { e.toEntry() }.getOrNull() }
        val upcoming = com.simbio.don.budget.UpcomingPayments.of(
            fixed.map { Triple(it.name, it.amount, it.day) },
            fixed.map { f -> f.lastDueEpochDay?.let { LocalDate.ofEpochDay(it) } },
            h.cycle,
            h.today,
        ).toMutableList()
        // 일주일 안의 내 계획
        com.simbio.don.budget.Plans.upcoming(planList, h.today, h.today.plusDays(7)).forEach { p ->
            upcoming += com.simbio.don.budget.Upcoming(p.label, p.amount, p.date, income = false, planned = true)
        }
        // 월급날도 일주일 안이면
        if (!h.nextExpectedPayday.isBefore(h.today) && !h.nextExpectedPayday.isAfter(h.today.plusDays(7))) {
            upcoming += com.simbio.don.budget.Upcoming("월급날", h.salary, h.nextExpectedPayday, income = true)
        }
        return HomeInsights(
            forecast = com.simbio.don.budget.Forecast.month(
                entries, h.cycle.start, h.cycle.end, (h.plan.disposable - monthlyTotal).coerceAtLeast(0), h.today,
                planList.filter { it.open }.map { it.date to it.amount },
            ),
            plans = com.simbio.don.budget.Plans.summary(planList, h.cycle.start, h.cycle.end),
            // 무지출은 이번 달에 처음 적은 날부터 센다 (기록을 안 한 날까지 "안 쓴 날"로 치지 않게)
            noSpend = entries.minOfOrNull { it.date }?.let { first ->
                com.simbio.don.budget.NoSpendDays.of(entries, maxOf(h.cycle.start, first), h.today)
            } ?: com.simbio.don.budget.NoSpend(emptySet(), 0),
            insights = com.simbio.don.budget.Insights.of(recentEntries, h.currentWeek?.week?.start ?: h.today, h.today),
            subscriptions = com.simbio.don.budget.Subscriptions.detect(recentEntries, known = fixed.map { it.name }),
            upcoming = upcoming.sortedBy { it.date },
        )
    }

    /**
     * 한 달 장부: 기록을 담고, "한 달에 나눠서" 계획(경조사 등)은 그 주만 깎지 않고 만든 주부터 남은 주에 나눠 뺀다.
     * 그 계획으로 쓴 기록은 주 지출로 다시 세지 않는다 (예외 지출 한도와 따로).
     */
    private fun ledgerOf(plan: com.simbio.don.budget.CyclePlan, entries: List<EntryEntity>, plans: List<PlanEntity>): CycleLedger {
        val monthly = plans.filter { it.monthly && !it.canceled }
        val linked = monthly.flatMap { it.entryIds }.toSet()
        val spreads = monthly.mapNotNull { p ->
            val day = LocalDate.ofEpochDay(p.epochDay)
            val amount = if (p.done) p.doneAmount ?: 0 else p.amount
            if (amount <= 0 || day !in plan.cycle) null
            else com.simbio.don.budget.Spread(LocalDate.ofEpochDay(p.createdEpochDay).coerceAtMost(day), amount)
        }
        // "한 달 예산에서" 고른 지출: 그날이 든 주부터 남은 날 모두에 나눠 뺀다 (그 주에 몰아서 깎지 않게)
        val own = entries.filter { monthBucket(it) && LocalDate.ofEpochDay(it.epochDay) in plan.cycle }
        val all = spreads + own.mapNotNull { e ->
            runCatching { e.toEntry() }.getOrNull()?.let { x -> com.simbio.don.budget.Spread(x.date, x.amount) }
        }
        val moved = linked + own.map { it.id }
        return entries.fold(CycleLedger(plan, spreads = all)) { l, e ->
            runCatching { l.addSafely(e.toEntry().let { x -> if (e.id in moved) x.copy(type = EntryType.TRANSFER) else x }) }.getOrDefault(l)
        }
    }

    /** 사용자가 "한 달 예산에서"로 고른 생활비 지출 */
    private fun monthBucket(e: EntryEntity) = e.bucket == 2 && e.type == EntryType.SPEND.name

    /** 지난달에 아직 결산하지 않은 주 (지난달 마지막 주는 새 달이 돼도 결산 화면으로 본다) */
    private data class PrevMonth(val nominal: String, val results: List<WeekResult>, val settled: Set<Int>)

    @OptIn(ExperimentalCoroutinesApi::class)
    private fun previousMonth(s: SettingsEntity, cycles: List<CycleEntity>): Flow<PrevMonth?> {
        val c = cycles.getOrNull(1) ?: return flowOf(null)
        val cycle = cycleOf(c, cycles[0], s.payDay)
        return combine(dao.entriesBetween(cycle.start.toEpochDay(), cycle.end.toEpochDay()), dao.settledWeeks(c.nominal), dao.plans(), dao.accounts()) { entries, settled, plans, accounts ->
            val plan = planFor(c, cycle, BudgetChange.of(c, entries, accounts))
            val ledger = ledgerOf(plan, entries, plans)
            PrevMonth(c.nominal, ledger.results(), settled.map { it.weekIndex }.toSet())
        }
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    private fun homeBase(now: Flow<LocalDateTime>): Flow<HomeState?> =
        combine(dao.settings(), dao.cycles(), customCategories) { s, cs, _ -> s to cs }.flatMapLatest { (s, cs) ->
            val c = cs.firstOrNull()
            if (s == null || c == null) return@flatMapLatest flowOf(null)
            val cycle = c.toPayCycle(s.payDay)
            combine(
                dao.entriesBetween(cycle.start.toEpochDay(), cycle.end.toEpochDay()),
                combine(dao.reviewItems(), dao.settledWeeks(c.nominal), previousMonth(s, cs)) { r, w, p -> Triple(r.filter { it.reason != ReviewReason.ASK.name }, w, p) },
                now,
                combine(dao.mockPurchases(), dao.house(), dao.plans()) { m, h, p -> Triple(m, h, p) },
                dao.accounts(),
            ) { entries, rw, t, game, accounts ->
                buildHome(s, c, cycle, entries, rw.first, rw.second, t, game.first, game.second, rw.third, cs.getOrNull(1)?.salary, game.third, accounts)
            }
        }

    private fun buildHome(
        s: SettingsEntity,
        c: CycleEntity,
        cycle: PayCycle,
        entries: List<EntryEntity>,
        reviews: List<ReviewItemEntity>,
        settled: List<SettledWeekEntity>,
        now: LocalDateTime,
        mocks: List<MockPurchaseEntity> = emptyList(),
        house: HouseEntity? = null,
        prev: PrevMonth? = null,
        prevSalary: Long? = null,
        plans: List<PlanEntity> = emptyList(),
        accounts: List<AccountEntity> = emptyList(),
    ): HomeState {
        val change = BudgetChange.of(c, entries, accounts)
        val plan = planFor(c, cycle, change)
        val ledger = ledgerOf(plan, entries, plans)
        val results = ledger.results()
        val today = now.toLocalDate()
        val settledIdx = settled.map { it.weekIndex }.toSet()
        val inboxEmpty = reviews.isEmpty()
        val nextPayday = Payday.nextExpected(cycle.nominal, s.payDay)
        val current = plan.weekIndexOf(today)?.let { results[it] }
        val asEntries = entries.map { it.toEntry() }
        val living = Stats.livingTotal(asEntries)
        val items = mocks.map { it.toItem() }
        val wallet = MockWallet.balance(plan.disposable, living, items)
        val prevPending = prev?.results.orEmpty().filterIndexed { i, r ->
            i !in prev!!.settled && Settlement.canSettle(r.week.end, now, inboxEmpty)
        }.map { PendingWeek(prev!!.nominal, it) }
        val source = enumOr(c.salarySource, SalarySource.MANUAL)
        return HomeState(
            today = today,
            now = now,
            payDay = s.payDay,
            cycle = cycle,
            plan = plan,
            ledger = ledger,
            results = results,
            currentWeek = current,
            savedSoFar = ledger.savedSoFar(today),
            reviewCount = reviews.size,
            settleable = prevPending + results.filterIndexed { i, r ->
                i !in settledIdx && Settlement.canSettle(r.week.end, now, inboxEmpty)
            }.map { PendingWeek(c.nominal, it) },
            waitingForInbox = !inboxEmpty && results.anyIndexed { i, r ->
                i !in settledIdx && today.isAfter(r.week.end) && !Settlement.mustAutoSettle(r.week.end, now)
            },
            nextExpectedPayday = nextPayday,
            salary = c.salary,
            salarySource = source,
            salaryNotice = if (c.noticeShown) null else SalaryNotice(c.salary, source, cycle.start, prevSalary),
            budgetChange = change,
            entries = entries,
            monthSpent = Stats.total(asEntries),
            monthLiving = living,
            monthIncome = Stats.income(asEntries),
            todayAllowance = current?.let { Stats.todayAllowance(it, today) } ?: 0,
            mockEntities = mocks,
            mockItems = items,
            wallet = wallet,
            house = HouseLayout.of(enumOr(house?.level, HouseLevel.ONE_ROOM), items, HouseSetup.decode(house?.setup).bonus()),
            look = CharacterLook.decode(house?.look),
            pet = com.simbio.don.game.PetCare.passTime(com.simbio.don.game.PetState.decode(house?.pet), now),
            setup = HouseSetup.decode(house?.setup),
            owned = house?.owned.orEmpty().split(',').filter { it.isNotBlank() }.toSet(),
            freeMakeover = house?.freeMakeover ?: true,
            title = house?.title.orEmpty(),
            mood = Moods.of(current, today, wallet, plan.disposable, cycle),
            dailyCategories = s.dailyCategories.split(',').filter { it.isNotBlank() }.toSet(),
        )
    }

    // ── 모의 쇼핑·집 ─────────────────────────────────────────

    suspend fun buyMock(name: String, price: Long, kind: ItemKind, store: String?, date: LocalDate, now: LocalDateTime) {
        // 반려동물 용품은 바로 와서 집 친구를 돌보는 데 쓴다 (사료·간식은 쌓이고, 장난감·잠자리·하네스는 생긴다)
        com.simbio.don.game.Dex.productOf(name)?.let { p ->
            if (com.simbio.don.game.PetCare.effects.containsKey(p.id)) locked { savePetLocked(com.simbio.don.game.PetCare.bought(petLocked(now), p.id)) }
        }
        dao.insertMock(
            MockPurchaseEntity(
                name = name.ifBlank { kind.label }.take(40),
                price = price,
                kind = kind.name,
                store = store,
                epochDay = date.toEpochDay(),
                status = PurchaseStatus.SHIPPING.name,
                createdAtEpochSecond = now.epochSecond(),
            ),
        )
    }

    /** 찜하기: 지갑에서 빠지지 않고, 하루 뒤에 다시 묻는다 */
    suspend fun wishMock(name: String, price: Long, kind: ItemKind, store: String?, now: LocalDateTime) {
        dao.insertMock(
            MockPurchaseEntity(
                name = name.ifBlank { kind.label }.take(40),
                price = price,
                kind = kind.name,
                store = store,
                epochDay = now.toLocalDate().toEpochDay(),
                status = PurchaseStatus.WISHED.name,
                createdAtEpochSecond = now.epochSecond(),
            ),
        )
    }

    /** 찜한 물건을 모의로 산다 (오늘 산 것으로 이번 주 결산에 들어간다) */
    suspend fun buyWished(id: Long, now: LocalDateTime) {
        val w = dao.mockPurchasesNow().firstOrNull { it.id == id && it.status == PurchaseStatus.WISHED.name } ?: return
        dao.updateMocks(
            listOf(w.copy(status = PurchaseStatus.SHIPPING.name, epochDay = now.toLocalDate().toEpochDay(), createdAtEpochSecond = now.epochSecond())),
        )
    }

    /** 찜했다가 안 산다 = 참은 돈 */
    suspend fun giveUpWished(id: Long) {
        val w = dao.mockPurchasesNow().firstOrNull { it.id == id && it.status == PurchaseStatus.WISHED.name } ?: return
        dao.updateMocks(listOf(w.copy(status = PurchaseStatus.GAVE_UP.name)))
    }

    /** 먹고 남은 쓰레기 치우기 */
    suspend fun recycle() {
        val trash = dao.mockPurchasesNow().filter {
            it.status == PurchaseStatus.DELIVERED.name && ItemKind.of(it.kind).isFood
        }
        dao.updateMocks(trash.map { it.copy(status = PurchaseStatus.RECYCLED.name) })
    }

    /** 집에서 비우기 (도감에는 남는다) */
    suspend fun discard(ids: Set<Long>) {
        val items = dao.mockPurchasesNow().filter { it.id in ids && it.status == PurchaseStatus.DELIVERED.name }
        dao.updateMocks(items.map { it.copy(status = PurchaseStatus.DISCARDED.name) })
    }

    /** 그 주 모의 구매를 배송 또는 반품으로 정리 */
    /**
     * 그 주 모의 구매 결산: 넘긴 만큼 반품, 나머지는 도착 (카드 반짝이는 그 주 아낀 비율로).
     * 도착한 뷰티샵 예약은 얼굴·머리를 바꾼다 (옷은 지금 입은 그대로).
     */
    private suspend fun settleMocks(start: LocalDate, end: LocalDate, overspent: Long, returnIds: Set<Long>?, savedBps: Int? = null) {
        val all = dao.mockPurchasesNow()
        val week = WeeklySettlement.shippingIn(all.map { it.toItem() }, start, end)
        val picked = returnIds?.takeIf { WeeklySettlement.isEnough(week, it, overspent) }
            ?: WeeklySettlement.autoPick(week, overspent)
        val ids = week.map { it.id }.toSet()
        val grade = CardGrade.of(savedBps?.takeIf { it >= 0 }).name
        val settled = all.filter { it.id in ids }.map {
            if (it.id in picked) it.copy(status = PurchaseStatus.RETURNED.name) else it.copy(status = PurchaseStatus.DELIVERED.name, grade = grade)
        }
        dao.updateMocks(settled)
        settled.filter { it.status == PurchaseStatus.DELIVERED.name && it.payload?.startsWith(LOOK_PAYLOAD) == true }
            .sortedBy { it.id }
            .forEach { m ->
                val h = dao.houseNow() ?: HouseEntity()
                val face = CharacterLook.decode(m.payload!!.removePrefix(LOOK_PAYLOAD))
                dao.saveHouse(h.copy(look = Shop.withClothes(face, CharacterLook.decode(h.look)).encode()))
            }
    }

    // ── 내역·통계 ─────────────────────────────────────────────

    val cycles: Flow<List<CycleEntity>> = dao.cycles()

    @OptIn(ExperimentalCoroutinesApi::class)
    fun month(nominal: String, today: LocalDate): Flow<MonthView?> =
        combine(monthBase(nominal, today), dao.categoryBudgets()) { m, b -> m?.copy(categoryBudgets = b.associate { Category.of(it.category) to it.amount }) }

    @OptIn(ExperimentalCoroutinesApi::class)
    private fun monthBase(nominal: String, today: LocalDate): Flow<MonthView?> =
        combine(dao.settings(), dao.cycles(), customCategories) { s, cs, _ -> s to cs }.flatMapLatest { (s, cs) ->
            val idx = cs.indexOfFirst { it.nominal == nominal }
            if (s == null || idx < 0) return@flatMapLatest flowOf(null)
            val c = cs[idx]
            val cycle = cycleOf(c, cs.getOrNull(idx - 1), s.payDay)
            val prev = cs.getOrNull(idx + 1)?.let { p -> cycleOf(p, c, s.payDay) }
            combine(
                dao.entriesBetween(cycle.start.toEpochDay(), cycle.end.toEpochDay()),
                prev?.let { dao.entriesBetween(it.start.toEpochDay(), it.end.toEpochDay()) } ?: flowOf(emptyList()),
                dao.plans(),
                dao.accounts(),
            ) { entities, prevEntities, plans, accounts ->
                val plan = planFor(c, cycle, BudgetChange.of(c, entities, accounts))
                val entries = entities.map { it.toEntry() }
                val ledger = ledgerOf(plan, entities, plans)
                MonthView(
                    nominal = c.nominal,
                    cycle = cycle,
                    plan = plan,
                    results = ledger.results(),
                    entities = entities,
                    entries = entries,
                    previousEntries = prevEntities.map { it.toEntry() },
                    today = today,
                    isCurrent = idx == 0,
                )
            }
        }

    /** 연간 통계: [year]년에 시작한 달들의 수입·지출과 기록 */
    @OptIn(ExperimentalCoroutinesApi::class)
    fun year(year: Int): Flow<YearView?> =
        combine(dao.settings(), dao.cycles(), customCategories) { s, cs, _ -> s to cs }.flatMapLatest { (s, cs) ->
            if (s == null || cs.isEmpty()) return@flatMapLatest flowOf(null)
            val years = cs.map { YearMonth.parse(it.nominal).year }.distinct().sortedDescending()
            // cs는 최신 달 먼저: 다음 달은 바로 앞 칸
            val inYear = cs.withIndex().filter { YearMonth.parse(it.value.nominal).year == year }
                .map { (i, c) -> c to cycleOf(c, cs.getOrNull(i - 1), s.payDay) }
                .sortedBy { it.first.nominal }
            if (inYear.isEmpty()) return@flatMapLatest flowOf(YearView(year, years, emptyList(), emptyList()))
            val from = inYear.first().second.start.toEpochDay()
            val to = inYear.last().second.end.toEpochDay()
            dao.entriesBetweenFlow(from, to).map { all ->
                val entries = all.map { it.toEntry() }
                val months = inYear.map { (c, cycle) ->
                    val m = entries.filter { it.date in cycle }
                    com.simbio.don.budget.MonthTotal(YearMonth.parse(c.nominal), Stats.income(m), Stats.total(m))
                }
                YearView(year, years, months, entries)
            }
        }

    /** 다음 주기가 이미 있으면 그 시작 전날까지, 아니면 다음 예상 월급날 전날까지. */
    private fun cycleOf(c: CycleEntity, next: CycleEntity?, payDay: Int): PayCycle {
        val base = c.toPayCycle(payDay)
        val nextStart = next?.let { LocalDate.ofEpochDay(it.startEpochDay) } ?: return base
        return base.copy(end = nextStart.minusDays(1).coerceAtLeast(base.start))
    }

    /** 내역 CSV (엑셀에서 열 수 있게 UTF-8 BOM). */
    suspend fun exportCsv(): String {
        val rows = dao.allEntriesNow()
        val names = dao.accountsNow().associate { it.id to it.name }
        fun q(v: String) = "\"" + v.replace("\"", "\"\"") + "\""
        return buildString {
            append('\uFEFF')
            append("날짜,시각,구분,카테고리,내용,금액,자산,받은 자산,메모,기록 방식\n")
            rows.forEach { e ->
                val type = typeLabel(enumOr(e.type, EntryType.SPEND))
                val src = when (e.source) {
                    EntrySource.NOTIFICATION.name -> "알림 자동"
                    EntrySource.RECURRING.name -> "고정 지출 자동"
                    else -> "직접 입력"
                }
                val time = e.minuteOfDay?.let { "%02d:%02d".format(it / 60, it % 60) }.orEmpty()
                append(
                    listOf(
                        LocalDate.ofEpochDay(e.epochDay).toString(), time, type, Category.of(e.category).label, q(e.label),
                        e.amount.toString(), q(e.accountId?.let(names::get).orEmpty()), q(e.toAccountId?.let(names::get).orEmpty()),
                        q(e.memo), src,
                    ).joinToString(","),
                )
                append('\n')
            }
        }
    }

    private inline fun <T> List<T>.anyIndexed(predicate: (Int, T) -> Boolean): Boolean {
        forEachIndexed { i, t -> if (predicate(i, t)) return true }
        return false
    }

    /** 이번 달 예산: 월급 − 고정비 − 저축 (또는 직접 정한 생활비) + 이번 달 안에서 바뀐 만큼 ([BudgetChange]) */
    private fun planFor(c: CycleEntity, cycle: PayCycle, change: BudgetChange = BudgetChange(c.budgetAdjust, 0, 0, c.savings)): CyclePlan = BudgetEngine.plan(
        cycle,
        salary = c.salary,
        fixedExpenses = listOf(FixedExpense("고정비", c.fixedTotal)),
        savings = c.savings,
        settlementDay = DayOfWeek.of(c.settlementDay),
        disposableOverride = c.budgetOverride,
        adjust = change.total,
    )

    /** 기록·자산으로 이번 달 예산 */
    private suspend fun planNow(c: CycleEntity, cycle: PayCycle, entries: List<EntryEntity>): CyclePlan =
        planFor(c, cycle, BudgetChange.of(c, entries, dao.accountsNow()))

    // ── 카테고리·소분류 ─────────────────────────────────────────

    private suspend fun registerCategories() = Category.register(dao.categoryDefsNow().map { it.toCategory() })

    /** 카테고리 직접 만들기 ("U" + 번호) */
    suspend fun addCategory(label: String, income: Boolean, icon: String, color: Long): Category = locked {
        val defs = dao.categoryDefsNow()
        val next = (defs.mapNotNull { it.name.removePrefix(Category.CUSTOM_PREFIX).toIntOrNull() }.maxOrNull() ?: 0) + 1
        val def = CategoryDefEntity("${Category.CUSTOM_PREFIX}$next", label.trim().take(12).ifBlank { "내 분류" }, income, icon, color, defs.size)
        dao.saveCategoryDef(def)
        registerCategories()
        def.toCategory()
    }

    /** 이름·아이콘·색 고치기 (수입/지출은 그대로) */
    suspend fun updateCategory(name: String, label: String, icon: String, color: Long) = locked {
        val def = dao.categoryDefsNow().firstOrNull { it.name == name } ?: return@locked
        dao.saveCategoryDef(def.copy(label = label.trim().take(12).ifBlank { def.label }, icon = icon, color = color))
        registerCategories()
    }

    /** 직접 만든 카테고리 지우기: 그 기록·고정 지출·반복 수입·가게 기억은 기타(수입이면 기타 수입)로 */
    suspend fun deleteCategory(name: String) = locked {
        val def = dao.categoryDefsNow().firstOrNull { it.name == name } ?: return@locked
        val to = if (def.income) Category.OTHER_INCOME.name else Category.ETC.name
        transaction {
            dao.moveCategory(name, to)
            dao.moveFixedCategory(name, to)
            dao.moveIncomeCategory(name, to)
            dao.moveRuleCategory(name, to)
            dao.deleteCategoryBudget(name)
            dao.deleteSubcategoriesOf(name)
            dao.deleteCategoryDef(name)
        }
        registerCategories()
    }

    /** 소분류 더하기 (같은 이름이 있으면 그대로) */
    suspend fun addSubcategory(category: Category, name: String) = locked {
        val n = name.trim().take(12)
        if (n.isEmpty()) return@locked
        val mine = dao.subcategoriesNow().filter { it.category == category.name }
        if (mine.any { it.name == n }) return@locked
        dao.saveSubcategory(SubcategoryEntity(category = category.name, name = n, sortOrder = mine.size))
    }

    /** 소분류 이름 바꾸기 — 이미 적은 기록도 같이 */
    suspend fun renameSubcategory(s: SubcategoryEntity, name: String) = locked {
        val n = name.trim().take(12)
        if (n.isEmpty() || n == s.name) return@locked
        if (dao.subcategoriesNow().any { it.category == s.category && it.name == n }) return@locked
        transaction {
            dao.saveSubcategory(s.copy(name = n))
            dao.renameSub(s.category, s.name, n)
        }
    }

    /** 소분류 지우기 — 그 기록은 카테고리만 남는다 */
    suspend fun deleteSubcategory(s: SubcategoryEntity) = locked {
        transaction {
            dao.deleteSubcategory(s.id)
            dao.renameSub(s.category, s.name, null)
        }
    }

    /** 처음 한 번 기본 소분류를 넣는다 (지운 것을 다시 넣지 않게 표시) */
    private suspend fun seedSubcategoriesLocked() {
        val s = dao.settingsNow() ?: return
        if (s.subSeeded) return
        val have = dao.subcategoriesNow().map { it.category }.toSet()
        dao.insertSubcategories(
            Subcategories.defaults.filterKeys { it.name !in have }.flatMap { (c, names) ->
                names.mapIndexed { i, n -> SubcategoryEntity(category = c.name, name = n, sortOrder = i) }
            },
        )
        dao.saveSettings(s.copy(subSeeded = true))
    }

    // ── 할부 ─────────────────────────────────────────────────

    /**
     * 할부로 산 것: [months]개월로 나눠 산 날부터 달마다 같은 날 지출로 적는다 (남는 원은 첫 달에).
     * 알림에서 왔으면 [from]의 앱·시각을 첫 기록에 남겨 같은 알림을 두 번 세지 않게 한다.
     */
    suspend fun addInstallment(
        date: LocalDate,
        total: Long,
        months: Int,
        label: String,
        category: Category,
        sub: String? = null,
        memo: String = "",
        accountId: Long? = null,
        minuteOfDay: Int? = null,
    ): Long = locked {
        if (label.isNotBlank() && !category.income) learn(label, category)
        addInstallmentLocked(date, total, months, label.ifBlank { "할부" }, category, sub, memo, accountId, minuteOfDay, null)
    }

    private suspend fun addInstallmentLocked(
        date: LocalDate,
        total: Long,
        months: Int,
        label: String,
        category: Category,
        sub: String?,
        memo: String,
        accountId: Long?,
        minuteOfDay: Int?,
        from: ParsedPayment?,
    ): Long {
        val amounts = Installments.split(total, months)
        val dates = Installments.dates(date, months)
        var id = 0L
        transaction {
            id = dao.insertInstallment(InstallmentEntity(label = label, total = total, months = months, firstEpochDay = date.toEpochDay(), category = category.name, accountId = accountId))
            amounts.forEachIndexed { i, a ->
                dao.insertEntry(
                    EntryEntity(
                        epochDay = dates[i].toEpochDay(),
                        amount = a,
                        label = label,
                        type = EntryType.SPEND.name,
                        source = if (i == 0 && from != null) EntrySource.NOTIFICATION.name else EntrySource.MANUAL.name,
                        packageName = if (i == 0) from?.packageName else null,
                        postedAtEpochSecond = if (i == 0) from?.postedAt?.epochSecond() else null,
                        category = category.name,
                        memo = memo,
                        accountId = accountId,
                        minuteOfDay = if (i == 0) minuteOfDay else null,
                        sub = sub,
                        installmentId = id,
                        installmentNo = "${i + 1}/$months",
                    ),
                )
            }
        }
        return id
    }

    /** 할부 전체 지우기 (나눠 적은 기록 모두) */
    suspend fun deleteInstallment(id: Long) = locked {
        transaction {
            dao.deleteInstallmentEntries(id)
            dao.deleteInstallment(id)
        }
    }

    suspend fun installment(id: Long): InstallmentEntity? = dao.installment(id)

    // ── 반복 수입 ─────────────────────────────────────────────

    /**
     * 반복 수입 목록 저장. 새로 넣은 것은 이번 달 이미 지난 날을 건너뛴다 (이미 받은 것).
     * 이미 있던 것은 처리한 날을 그대로 둔다.
     */
    suspend fun saveRecurringIncomes(items: List<RecurringIncomeEntity>, today: LocalDate = LocalDate.now()) = locked {
        val before = dao.recurringIncomesNow().associateBy { it.id }
        val s = dao.settingsNow()
        val cycle = s?.let { dao.latestCycleNow()?.toPayCycle(it.payDay) }
        val keep = items.filter { it.id != 0L }.map { it.id }.toSet()
        transaction {
            before.keys.filter { it !in keep }.forEach { dao.deleteRecurringIncome(it) }
            items.filter { it.amount > 0 && it.day in 1..31 }.forEach { r ->
                val old = before[r.id]
                val last = when {
                    old != null -> old.lastDueEpochDay
                    cycle != null -> Payday.dueDates(cycle, r.day).lastOrNull { !it.isAfter(today) }?.toEpochDay()
                    else -> null
                }
                dao.upsertRecurringIncome(r.copy(name = r.name.trim().take(20), lastDueEpochDay = last))
            }
        }
        recordDueIncomeLocked(today)
    }

    /** 반복 수입 중 들어올 날이 오늘까지인 것을 적는다 (그 근처에 이미 적은 수입이 있으면 안 적음) */
    private suspend fun recordDueIncomeLocked(today: LocalDate) {
        val s = dao.settingsNow() ?: return
        val c = dao.latestCycleNow() ?: return
        val cycle = c.toPayCycle(s.payDay)
        val incomes = dao.entriesBetweenNow(cycle.start.toEpochDay(), cycle.end.toEpochDay()).filter { it.type == EntryType.INCOME.name }
        dao.recurringIncomesNow().forEach { r ->
            val due = Payday.dueDates(cycle, r.day).filter { !it.isAfter(today) && it.toEpochDay() > (r.lastDueEpochDay ?: Long.MIN_VALUE) }
            if (due.isEmpty()) return@forEach
            due.forEach { d ->
                val near = incomes.any { e ->
                    kotlin.math.abs(e.epochDay - d.toEpochDay()) <= FIXED_MATCH_DAYS &&
                        (e.incomeId == r.id || (e.incomeId == null && (e.label == r.name || e.amount == r.amount)))
                }
                if (!near) {
                    dao.insertEntry(
                        EntryEntity(
                            epochDay = d.toEpochDay(),
                            amount = r.amount,
                            label = r.name,
                            type = EntryType.INCOME.name,
                            source = EntrySource.RECURRING.name,
                            category = r.category,
                            accountId = r.accountId,
                            incomeId = r.id,
                        ),
                    )
                }
            }
            dao.upsertRecurringIncome(r.copy(lastDueEpochDay = due.last().toEpochDay()))
        }
    }

    /**
     * 입금 알림이 반복 수입이면 그것으로 적는다. 그 날 근처에 저절로 적어 둔 것이 있으면 실제 금액·날짜로 고친다.
     * 이름이 알림에 있으면 바로, 금액·날짜만 맞으면 월급처럼 보이지 않을 때만. 반복 수입이 아니면 false.
     */
    private suspend fun recordIncomeFromPayment(p: ParsedPayment): Boolean {
        val date = p.postedAt.toLocalDate()
        val (_, cycle) = cycleAt(date) ?: return false
        val text = p.rawText + " " + p.label
        val lastSalary = dao.latestCycleNow()?.salary ?: 0
        val r = dao.recurringIncomesNow().firstOrNull { r ->
            val named = r.name.length >= 2 && r.name in text
            RecurringIncomes.matches(text, p.amount, date, r.toRecurring(), cycle) &&
                (named || !Payday.isSalaryDeposit(text, p.amount, lastSalary))
        } ?: return false
        val existing = dao.entriesBetweenNow(cycle.start.toEpochDay(), cycle.end.toEpochDay())
            .filter { it.incomeId == r.id && kotlin.math.abs(it.epochDay - date.toEpochDay()) <= FIXED_MATCH_DAYS }
            .minByOrNull { kotlin.math.abs(it.epochDay - date.toEpochDay()) }
        val replace = existing?.takeIf { it.source == EntrySource.RECURRING.name }
        val entry = EntryEntity(
            id = replace?.id ?: 0,
            epochDay = date.toEpochDay(),
            amount = p.amount,
            label = r.name,
            type = EntryType.INCOME.name,
            source = EntrySource.NOTIFICATION.name,
            packageName = p.packageName,
            postedAtEpochSecond = p.postedAt.epochSecond(),
            category = r.category,
            accountId = accountFor(p.packageName) ?: r.accountId ?: mainAccount(),
            acctGuess = accountFor(p.packageName) == null && r.accountId == null && ambiguous(),
            minuteOfDay = p.postedAt.hour * 60 + p.postedAt.minute,
            incomeId = r.id,
        )
        if (replace != null) dao.updateEntry(entry) else dao.insertEntry(entry)
        // 들어오기로 한 날 전에 먼저 들어왔으면 그날 또 적지 않게
        val due = Payday.dueDates(cycle, r.day).minByOrNull { kotlin.math.abs(it.toEpochDay() - date.toEpochDay()) }
        if (due != null && due.toEpochDay() > (r.lastDueEpochDay ?: Long.MIN_VALUE)) {
            dao.upsertRecurringIncome(r.copy(lastDueEpochDay = due.toEpochDay()))
        }
        return true
    }

    // ── 마일리지 ─────────────────────────────────────────────

    /** 이번 주를 포함해 예산을 연속으로 지킨 주 수 (결산 순서대로) */
    private suspend fun streakAt(nominal: String, index: Int): Int {
        val all = dao.allSettledWeeksNow().sortedWith(compareBy({ it.nominal }, { it.weekIndex }))
        val upto = all.filter { it.nominal < nominal || (it.nominal == nominal && it.weekIndex <= index) }
        var n = 0
        for (w in upto.asReversed()) if (w.kept == true) n++ else break
        return n
    }

    private fun weekName(nominal: String, index: Int) = "${YearMonth.parse(nominal).monthValue}월 ${index + 1}주"

    /** 결산한 주의 마일을 지갑에 (같은 주는 한 번만) */
    private suspend fun earnMilesLocked(nominal: String, index: Int, r: WeekResult?, today: LocalDate) {
        r ?: return
        insertEarned(nominal, index, Miles.forWeek(r.savedBps, r.overspent, r.week.days, streakAt(nominal, index)), r.savedBps, today)
    }

    private suspend fun insertEarned(nominal: String, index: Int, e: Miles.Earned, savedBps: Int, today: LocalDate) {
        val name = weekName(nominal, index)
        if (e.base > 0) {
            dao.insertMileTx(MileTxEntity(epochDay = today.toEpochDay(), amount = e.base, kind = "EARN", memo = "$name ${savedBps / 100}% 아낌", refKey = "$nominal#$index:EARN"))
        }
        if (e.bonus > 0) {
            dao.insertMileTx(MileTxEntity(epochDay = today.toEpochDay(), amount = e.bonus, kind = "BONUS", memo = "$name 연속 보너스 +${e.bonusBps / 100}%", refKey = "$nominal#$index:BONUS"))
        }
    }

    /** 마일이 생기기 전에 결산한 주도 한 번 적립해 준다 (일수는 7일로 봄) */
    private suspend fun seedMilesLocked(today: LocalDate) {
        val s = dao.settingsNow() ?: return
        if (s.milesSeeded) return
        var streak = 0
        dao.allSettledWeeksNow().sortedWith(compareBy({ it.nominal }, { it.weekIndex })).forEach { w ->
            streak = if (w.kept == true) streak + 1 else 0
            insertEarned(w.nominal, w.weekIndex, Miles.forWeek(w.savedBps, w.overspent, 7, streak), w.savedBps, today)
        }
        dao.saveSettings(s.copy(milesSeeded = true))
    }

    /** 마일 키우기: 맡긴 지 한 주가 지날 때마다 0.5%씩 (복리) */
    private suspend fun growMilesLocked(today: LocalDate) {
        val s = dao.settingsNow() ?: return
        val since = s.growEpochDay
        if (since == null) {
            dao.saveSettings(s.copy(growEpochDay = today.toEpochDay()))
            return
        }
        val weeks = ((today.toEpochDay() - since) / 7).toInt()
        if (weeks <= 0) return
        val balance = dao.mileBalance("GROW")
        val interest = MileGrowth.grow(balance, weeks) - balance
        if (interest > 0) {
            dao.insertMileTx(MileTxEntity(epochDay = today.toEpochDay(), amount = interest, kind = "INTEREST", account = "GROW", memo = "${weeks}주 키움"))
        }
        dao.saveSettings(s.copy(growEpochDay = since + weeks * 7L))
    }

    /** 지갑 → 키우기 */
    suspend fun depositMiles(amount: Long, today: LocalDate = LocalDate.now()): Boolean = locked {
        if (amount <= 0 || dao.mileBalance("WALLET") < amount) return@locked false
        transaction {
            dao.insertMileTx(MileTxEntity(epochDay = today.toEpochDay(), amount = -amount, kind = "DEPOSIT", memo = "키우기에 넣음"))
            dao.insertMileTx(MileTxEntity(epochDay = today.toEpochDay(), amount = amount, kind = "DEPOSIT", account = "GROW", memo = "지갑에서"))
        }
        true
    }

    /** 키우기 → 지갑 */
    suspend fun withdrawMiles(amount: Long, today: LocalDate = LocalDate.now()): Boolean = locked {
        if (amount <= 0 || dao.mileBalance("GROW") < amount) return@locked false
        transaction {
            dao.insertMileTx(MileTxEntity(epochDay = today.toEpochDay(), amount = -amount, kind = "WITHDRAW", account = "GROW", memo = "지갑으로 뺌"))
            dao.insertMileTx(MileTxEntity(epochDay = today.toEpochDay(), amount = amount, kind = "WITHDRAW", memo = "키우기에서"))
        }
        true
    }

    /** 지갑에서 마일 쓰기. 모자라면 false */
    private suspend fun spendMilesLocked(miles: Long, memo: String, today: LocalDate): Boolean {
        if (miles <= 0) return true
        if (dao.mileBalance("WALLET") < miles) return false
        dao.insertMileTx(MileTxEntity(epochDay = today.toEpochDay(), amount = -miles, kind = "BUY", memo = memo))
        return true
    }

    // ── 가구점·이사·옷장·뷰티샵 ─────────────────────────────────

    private suspend fun houseLocked(): HouseEntity = dao.houseNow() ?: HouseEntity()

    // ── 집 친구(동물) 돌보기 ───────────────────────────────────

    /** 돌보기 상태: 저장된 값에서 지금까지 배고파지고 심심해진 만큼 (1분마다 다시 센다, 저장은 돌봐 줄 때) */
    val pet: Flow<com.simbio.don.game.PetState> = combine(dao.house(), minuteClock()) { h, now ->
        com.simbio.don.game.PetCare.passTime(com.simbio.don.game.PetState.decode(h?.pet), now)
    }

    private fun minuteClock(): Flow<LocalDateTime> = kotlinx.coroutines.flow.flow {
        while (true) {
            emit(LocalDateTime.now())
            kotlinx.coroutines.delay(60_000)
        }
    }

    private suspend fun petLocked(now: LocalDateTime): com.simbio.don.game.PetState =
        com.simbio.don.game.PetCare.passTime(com.simbio.don.game.PetState.decode(houseLocked().pet), now)

    private suspend fun savePetLocked(s: com.simbio.don.game.PetState) {
        dao.saveHouse(houseLocked().copy(pet = s.encode()))
    }

    private suspend fun passPetDaysLocked(now: LocalDateTime) {
        if (!CharacterLook.decode(houseLocked().look).isPet) return
        savePetLocked(petLocked(now))
    }

    /** 시험용: 돌보기 상태를 바로 바꾼다 */
    @androidx.annotation.VisibleForTesting
    suspend fun debugSetPet(f: (com.simbio.don.game.PetState) -> com.simbio.don.game.PetState) = locked { savePetLocked(f(petLocked(LocalDateTime.now()))) }

    /** 돌보기 행동 ([com.simbio.don.game.CareAction.id]). 해 줬으면 그 행동, 못 하면 그 까닭 */
    suspend fun petAct(actionId: String, now: LocalDateTime = LocalDateTime.now()): Result<com.simbio.don.game.CareAction> = locked {
        val s = petLocked(now)
        val kind = CharacterLook.decode(houseLocked().look).kind.kind
        val a = com.simbio.don.game.PetCare.action(s, kind, actionId)
            ?: return@locked Result.failure(IllegalStateException("지금은 할 수 없어요"))
        com.simbio.don.game.PetCare.blocked(s, a, now)?.let { return@locked Result.failure(IllegalStateException(it)) }
        savePetLocked(com.simbio.don.game.PetCare.act(s, a, now))
        Result.success(a)
    }

    /** 이사 (더 큰 집으로만) */
    suspend fun moveHouse(level: HouseLevel, today: LocalDate = LocalDate.now()): Boolean = locked {
        val h = houseLocked()
        if (level.ordinal <= enumOr(h.level, HouseLevel.ONE_ROOM).ordinal) return@locked false
        if (!spendMilesLocked(Shop.moveCost(level), "${level.label}로 이사", today)) return@locked false
        dao.saveHouse(h.copy(level = level.name))
        true
    }

    /** 수납 가구 한 단계 올리기 */
    suspend fun buyStorage(slot: Slot, today: LocalDate = LocalDate.now()): Boolean = locked {
        val h = houseLocked()
        val setup = HouseSetup.decode(h.setup)
        val next = (setup.storage[slot] ?: 0) + 1
        if (next > Shop.MAX_STORAGE_LEVEL) return@locked false
        if (!spendMilesLocked(Shop.storageCost(next), "${slot.label} ${next}단계", today)) return@locked false
        dao.saveHouse(h.copy(setup = setup.copy(storage = setup.storage + (slot to next)).encode()))
        true
    }

    /** 인테리어 색 고르기. 처음 고르는 색이면 마일로 산다 ([isDefault]면 공짜) */
    suspend fun chooseInterior(part: Shop.Interior, theme: String, isDefault: Boolean, today: LocalDate = LocalDate.now()): Boolean = locked {
        val h = houseLocked()
        val setup = HouseSetup.decode(h.setup)
        val key = "${part.name}:$theme"
        val owned = isDefault || key in setup.ownedInterior
        if (!owned && !spendMilesLocked(part.cost, "${part.label} $theme", today)) return@locked false
        dao.saveHouse(
            h.copy(setup = setup.copy(ownedInterior = if (owned) setup.ownedInterior else setup.ownedInterior + key, interior = setup.interior + (part to theme)).encode()),
        )
        true
    }

    /** 옷장에서 사기 ("top:knit") */
    suspend fun buyWardrobe(keys: List<String>, today: LocalDate = LocalDate.now()): Boolean = locked { buyWardrobeLocked(keys, today) }

    private suspend fun buyWardrobeLocked(keys: List<String>, today: LocalDate): Boolean {
        val h = houseLocked()
        val owned = h.owned.split(',').filter { it.isNotBlank() }.toSet()
        val need = keys.filter { it !in owned && Shop.wardrobeCost(it) > 0 }.distinct()
        if (need.isEmpty()) return true
        if (!spendMilesLocked(need.sumOf { Shop.wardrobeCost(it) }, "옷장 ${need.size}개", today)) return false
        dao.saveHouse(h.copy(owned = (owned + need).joinToString(",")))
        return true
    }

    /**
     * 새 모습 저장. 옷·모자·소품은 옷장에 있어야 하고 (없으면 마일로 산다), 얼굴·머리가 바뀌면 뷰티샵 값이 든다:
     * 첫 꾸미기는 공짜, [payWithMiles]면 마일로 바로, 아니면 모의 지갑으로 예약해 이번 주 결산 때 바뀐다.
     */
    suspend fun applyLook(next: CharacterLook, payWithMiles: Boolean, now: LocalDateTime = LocalDateTime.now()): LookResult = locked {
        val today = now.toLocalDate()
        val h = houseLocked()
        val current = CharacterLook.decode(h.look)
        val owned = h.owned.split(',').filter { it.isNotBlank() }.toSet()
        val procedures = Shop.procedures(current, next)
        val won = procedures.sumOf { it.won }
        val clothesMiles = Shop.wardrobeNeeded(next, owned).sumOf { Shop.wardrobeCost(it) }
        val beautyMiles = if (procedures.isEmpty() || h.freeMakeover || !payWithMiles) 0 else Miles.ofWon(won)
        if (dao.mileBalance("WALLET") < clothesMiles + beautyMiles) return@locked LookResult.NOT_ENOUGH_MILES
        if (procedures.isNotEmpty() && !h.freeMakeover && !payWithMiles && walletNowLocked(today) < won) return@locked LookResult.NOT_ENOUGH_WALLET
        buyWardrobeLocked(Shop.wardrobeNeeded(next, owned), today)
        val h2 = houseLocked()
        when {
            procedures.isEmpty() -> {
                dao.saveHouse(h2.copy(look = next.encode()))
                LookResult.SAVED
            }
            h.freeMakeover -> {
                dao.saveHouse(h2.copy(look = next.encode(), freeMakeover = false))
                LookResult.SAVED_FREE
            }
            payWithMiles -> {
                spendMilesLocked(beautyMiles, "뷰티샵 " + procedures.joinToString("·") { it.label }, today)
                dao.saveHouse(h2.copy(look = next.encode()))
                LookResult.SAVED
            }
            else -> {
                // 옷은 바로 갈아입고, 얼굴·머리는 결산 때
                dao.saveHouse(h2.copy(look = Shop.withClothes(current, next).encode()))
                dao.insertMock(
                    MockPurchaseEntity(
                        name = "뷰티샵 · " + procedures.joinToString("·") { it.label },
                        price = won,
                        kind = ItemKind.BEAUTY.name,
                        store = "뷰티샵",
                        epochDay = today.toEpochDay(),
                        status = PurchaseStatus.SHIPPING.name,
                        createdAtEpochSecond = now.epochSecond(),
                        payload = LOOK_PAYLOAD + next.encode(),
                    ),
                )
                LookResult.BOOKED
            }
        }
    }

    /** 지금 모의 지갑 (홈과 같은 계산) */
    private suspend fun walletNowLocked(today: LocalDate): Long {
        val s = dao.settingsNow() ?: return 0
        val c = dao.latestCycleNow() ?: return 0
        val cycle = c.toPayCycle(s.payDay)
        val inCycle = dao.entriesBetweenNow(cycle.start.toEpochDay(), cycle.end.toEpochDay())
        val plan = planNow(c, cycle, inCycle)
        val living = Stats.livingTotal(inCycle.map { it.toEntry() })
        return MockWallet.balance(plan.disposable, living, dao.mockPurchasesNow().map { it.toItem() })
    }

    // ── 캐릭터 ─────────────────────────────────────────────────

    /** 캐릭터 모습 저장 (집 단계·이름은 그대로) */
    suspend fun saveLook(look: CharacterLook) = locked { saveLookLocked(look) }

    // ── 도감·세트·미니게임 ─────────────────────────────────────

    /** 칭호 달기 (세트·도감으로 얻은 것만, 빈 칸이면 떼기) */
    suspend fun chooseTitle(title: String): Boolean = locked {
        val got = Dex.gotIds(dao.mockPurchasesNow().map { it.toItem() })
        if (title.isNotEmpty() && title !in Sets.titles(got)) return@locked false
        dao.saveHouse(houseLocked().copy(title = title))
        true
    }

    /**
     * 미니게임 한 판 기록. [reward]는 점수로 정한 마일이고, 이번 주 상한(결산 마일의 10%) 안에서만 지갑에 넣는다.
     * 실제로 받은 마일을 돌려준다.
     */
    suspend fun playGame(game: MiniGame, score: Int, reward: Long, today: LocalDate = LocalDate.now()): Long = locked {
        val week = cycleAt(today)?.let { (c, cycle) -> planFor(c, cycle).let { plan -> plan.weekIndexOf(today)?.let(plan.weeks::get) } }
        val state = GameState.of(dao.mileTxNow(), emptyList(), week)
        val miles = MiniGameRewards.grant(reward, state.cap, state.earned)
        transaction {
            dao.insertGamePlay(GamePlayEntity(game = game.name, epochDay = today.toEpochDay(), score = score, miles = miles))
            if (miles > 0) dao.insertMileTx(MileTxEntity(epochDay = today.toEpochDay(), amount = miles, kind = "GAME", memo = game.label))
        }
        miles
    }

    private suspend fun saveLookLocked(look: CharacterLook) {
        val h = dao.houseNow() ?: HouseEntity()
        dao.saveHouse(h.copy(look = look.encode()))
    }

    // ── 초기 설정 ──────────────────────────────────────────────

    /** 처음 설정에서 만들 자산 */
    data class AccountDraft(val name: String, val type: AccountType, val opening: Long, val packageName: String? = null, val tails: String = "")

    /**
     * 처음 설정. 월급은 여기서 한 번만 받고, 다음 달부터는 월급날·입금 알림으로 자동으로 맞춘다.
     *
     * 한 달 중간에 시작하면 지난 날의 지출은 모르므로 오늘부터 기록하고, [firstCycleBudget](남은 기간 생활비)만
     * 주 예산으로 나눈다. 없으면 남은 날 몫으로 계산한다.
     */
    suspend fun completeOnboarding(
        salary: Long,
        payDay: Int,
        fixed: List<FixedExpense>,
        savings: Long,
        settlementDay: DayOfWeek,
        today: LocalDate,
        firstCycleBudget: Long? = null,
        accounts: List<AccountDraft> = emptyList(),
        look: CharacterLook = CharacterLook.MALE,
        /** 결제 알림을 읽을 앱 (null이면 기본 앱 목록을 켜 둔다) */
        apps: List<AppRule>? = null,
        /** 내 이름 (예금주, 쉼표로 여러 표기) — 보낸 사람이 나면 내 계좌끼리 옮긴 돈 */
        ownerName: String? = null,
        /** 애매한 알림은 물어보고 적기 (앱에서 처음 설정하면 켠다) */
        askFirst: Boolean = false,
    ) = locked {
        saveLookLocked(look)
        val ids = accounts.mapIndexed { i, a ->
            dao.saveAccount(AccountEntity(name = a.name.take(20), type = a.type.name, opening = a.opening, sortOrder = i, packageName = a.packageName, tails = a.tails))
        }
        // 모으는 통장은 시작 금액을 첫 점검으로 남긴다 (다음 월급날부터 점검)
        accounts.forEachIndexed { i, a -> if (a.type.grows) dao.insertAssetCheck(AssetCheckEntity(accountId = ids[i], epochDay = today.toEpochDay(), value = a.opening)) }
        dao.saveSettings(SettingsEntity(payDay = payDay, settlementDay = settlementDay.value, savings = savings, ownerName = ownerName?.trim()?.take(40)?.ifBlank { null }, askFirst = askFirst))
        // 고정 지출은 보통 통장에서 나간다
        val bankId = accounts.indexOfFirst { it.type == AccountType.BANK }.takeIf { it >= 0 }?.let { ids[it] }
        dao.replaceFixedExpenses(fixed.map { FixedExpenseEntity(name = it.name, amount = it.amount, day = it.day, accountId = bankId) })
        val cycle = PayCycle.containing(today, payDay)
        val midCycle = today.isAfter(cycle.start)
        dao.saveCycle(
            CycleEntity(
                nominal = cycle.nominal.toString(),
                salary = salary,
                startEpochDay = (if (midCycle) today else cycle.start).toEpochDay(),
                settlementDay = settlementDay.value,
                savings = savings,
                fixedTotal = fixed.sumOf { it.amount },
                budgetOverride = if (midCycle) {
                    firstCycleBudget ?: BudgetEngine.proratedDisposable(
                        (salary - fixed.sumOf { it.amount } - savings).coerceAtLeast(0), cycle, today,
                    )
                } else {
                    null
                },
                salarySource = SalarySource.ONBOARDING.name,
            ),
        )
        if (apps == null) {
            dao.insertAppRulesIfAbsent(DefaultApps.presets.map { it.toEntity() })
        } else {
            // 고른 앱은 켜고, 고르지 않은 기본 앱은 꺼 둔다 (설정에서 다시 켤 수 있게 목록에는 남김)
            val chosen = apps.map { it.packageName }.toSet()
            dao.insertAppRulesIfAbsent(apps.map { it.copy(enabled = true).toEntity() } + DefaultApps.presets.filter { it.packageName !in chosen }.map { it.copy(enabled = false).toEntity() })
        }
        recordDueFixedLocked(today)
        seedSubcategoriesLocked()
    }

    /** 정기 결제를 고정비로 (다음 달부터 월급에서 먼저 빼고, 이번 달은 이미 나간 것으로 둔다) */
    suspend fun addFixedExpense(name: String, amount: Long, day: Int?) {
        val s = dao.settingsNow() ?: return
        val now = dao.fixedExpensesNow()
        if (now.any { CategoryGuesser.key(it.name) == CategoryGuesser.key(name) }) return
        updateSettings(now + FixedExpenseEntity(name = name.take(20), amount = amount, day = day), s.savings, DayOfWeek.of(s.settlementDay), applyNow = false)
    }

    /**
     * 예산 설정 바꾸기. 고정비·저축은 [applyNow]면 이번 달에도 바로 반영 (결산 요일은 다음 달부터).
     * [payDay]를 바꾸면 이번 달은 새 월급날 전날까지가 된다.
     */
    suspend fun updateSettings(
        fixed: List<FixedExpenseEntity>,
        savings: Long,
        settlementDay: DayOfWeek,
        applyNow: Boolean,
        payDay: Int? = null,
        today: LocalDate = LocalDate.now(),
    ) = locked {
        val s = dao.settingsNow() ?: return@locked
        // 이미 처리한 납부일은 그대로 두고, 새로 넣은 고정비는 이번 달 이미 지난 납부일을 건너뛴다 (이미 낸 것)
        val before = dao.fixedExpensesNow().associateBy { it.id }
        val cycle0 = dao.latestCycleNow()?.toPayCycle(s.payDay)
        dao.syncFixedExpenses(
            fixed.map { f ->
                val old = before[f.id]
                when {
                    old != null -> f.copy(lastDueEpochDay = old.lastDueEpochDay)
                    cycle0 != null && f.day != null ->
                        f.copy(lastDueEpochDay = Payday.dueDates(cycle0, f.day).lastOrNull { !it.isAfter(today) }?.toEpochDay())
                    else -> f
                }
            },
        )
        val newPayDay = payDay?.takeIf { it in 1..31 && it != s.payDay && payDayFits(it) } ?: s.payDay
        dao.saveSettings(
            s.copy(
                payDay = newPayDay,
                savings = savings,
                pendingSettlementDay = settlementDay.value.takeIf { it != s.settlementDay },
            ),
        )
        if (applyNow) {
            dao.latestCycleNow()?.let { c ->
                val newFixed = fixed.sumOf { f -> f.amount }
                // 한 달 중간에 시작한 첫 달은 예산을 따로 정해 두었으므로, 바뀐 만큼을 남은 날 몫으로 더하거나 뺀다
                val override = c.budgetOverride?.let { o ->
                    val diff = (c.fixedTotal + c.savings) - (newFixed + savings)
                    val full = PayCycle.cycleFor(YearMonth.parse(c.nominal), s.payDay)
                    val from = LocalDate.ofEpochDay(c.startEpochDay)
                    val part = BudgetEngine.proratedDisposable(kotlin.math.abs(diff), full, from)
                    (o + if (diff >= 0) part else -part).coerceAtLeast(0)
                }
                dao.saveCycle(c.copy(savings = savings, fixedTotal = newFixed, budgetOverride = override))
            }
        }
    }

    /** 새 월급날로 이번 달 끝이 이번 달 시작보다 앞서지 않는지 */
    private suspend fun payDayFits(payDay: Int): Boolean {
        val c = dao.latestCycleNow() ?: return true
        val end = Payday.nextExpected(YearMonth.parse(c.nominal), payDay).minusDays(1)
        return !end.isBefore(LocalDate.ofEpochDay(c.startEpochDay))
    }

    // ── 월급날 자동 처리 ─────────────────────────────────────

    /**
     * 날짜가 바뀌었을 때 할 일: 월급날이 지났으면 새 달을 시작하고, 오늘까지 나간 고정 지출을 적는다.
     * 앱을 켤 때, 1분마다, 입금 알림이 올 때 부른다 (할 일이 없으면 아무것도 안 함).
     */
    suspend fun dailyUpkeep(now: LocalDateTime) = locked {
        rollOverLocked(now)
        passPetDaysLocked(now)
        recordDueFixedLocked(now.toLocalDate())
        recordDueIncomeLocked(now.toLocalDate())
        seedSubcategoriesLocked()
        seedMilesLocked(now.toLocalDate())
        growMilesLocked(now.toLocalDate())
    }

    /** 월급날이 지났으면 새 달을 시작한다. 여러 달 안 켰으면 그 달들도 차례로. */
    private suspend fun rollOverLocked(now: LocalDateTime) {
        val today = now.toLocalDate()
        repeat(24) {
            val s = dao.settingsNow() ?: return
            val c = dao.latestCycleNow() ?: return
            val nominal = YearMonth.parse(c.nominal)
            val expected = Payday.nextExpected(nominal, s.payDay)
            val lastStart = LocalDate.ofEpochDay(c.startEpochDay)
            // 다음 월급날 즈음 들어온 월급 (예상보다 며칠 일찍 ~ 며칠 늦게)
            val from = maxOf(expected.minusDays(Payday.EARLY_DAYS), lastStart.plusDays(1))
            val to = minOf(today, expected.plusDays(Payday.LATE_DAYS))
            // 상여·용돈처럼 적은 입금은 월급으로 보지 않는다 (지난 월급의 70% 이상만, 가장 큰 것)
            val deposit = if (from.isAfter(to)) {
                null
            } else {
                dao.salaryIncomeBetween(from.toEpochDay(), to.toEpochDay()).firstOrNull { it.amount * 10 >= c.salary * 7 }
            }
            val start = Payday.nextStart(expected, today, deposit?.let { LocalDate.ofEpochDay(it.epochDay) }) ?: return
            startCycleLocked(c, s, nominal.plusMonths(1), start, deposit?.amount, now)
        }
    }

    /**
     * 새 달 시작. 지난달은 새 달 시작 전날에 끝나고, 지난달 마지막 주를 뺀 남은 주는 자동 결산한다
     * (마지막 주는 결산 화면에서 본다). 그 전 달에 남은 주는 모두 자동 결산.
     */
    private suspend fun startCycleLocked(prev: CycleEntity, s: SettingsEntity, nominal: YearMonth, start: LocalDate, salary: Long?, now: LocalDateTime) {
        val cycles = dao.cyclesNow()
        cycles.getOrNull(1)?.let { older ->
            settleAllRemaining(older, cycleOf(older, prev, s.payDay), now, keepLast = false)
        }
        val prevCycle = prev.toPayCycle(s.payDay).let { it.copy(end = start.minusDays(1).coerceAtLeast(it.start)) }
        settleAllRemaining(prev, prevCycle, now, keepLast = true)
        // 결산 화면으로 남는 지난달 마지막 주 전에 산 모의 구매가 영영 "배송 중"으로 남지 않게.
        // 월급이 일찍 들어와 짧아진 마지막 날들이 이미 결산한 주에 합쳐졌으면 새 달 시작 전 것 모두
        val lastWeek = planFor(prev, prevCycle).weeks.lastOrNull()
        val lastSettled = lastWeek != null && dao.settledWeeksNow(prev.nominal).any { it.weekIndex == lastWeek.index }
        val until = if (lastWeek == null || lastSettled) start else lastWeek.start
        val stale = dao.mockPurchasesNow().filter { it.status == PurchaseStatus.SHIPPING.name && it.epochDay < until.toEpochDay() }
        if (stale.isNotEmpty()) dao.updateMocks(stale.map { it.copy(status = PurchaseStatus.DELIVERED.name) })
        val settlementDay = s.pendingSettlementDay ?: s.settlementDay
        dao.saveCycle(
            CycleEntity(
                nominal = nominal.toString(),
                salary = salary ?: prev.salary,
                startEpochDay = start.toEpochDay(),
                settlementDay = settlementDay,
                savings = s.savings,
                fixedTotal = dao.fixedExpensesNow().sumOf { it.amount },
                salarySource = (if (salary != null) SalarySource.NOTIFICATION else SalarySource.ESTIMATED).name,
                noticeShown = false,
            ),
        )
        dao.saveSettings(s.copy(settlementDay = settlementDay, pendingSettlementDay = null))
    }

    /**
     * 새 달 즈음 월급이 들어오면 이번 달 월급을 맞춘다: 아직 못 봤으면(지난달 월급으로 둠) 그 금액으로,
     * 이미 입금으로 맞췄는데 더 큰 입금이 오면(먼저 온 건 상여 등) 큰 쪽으로. 직접 고친 월급은 그대로.
     */
    private suspend fun adjustSalaryLocked(amount: Long, date: LocalDate) {
        val c = dao.latestCycleNow() ?: return
        val source = enumOr(c.salarySource, SalarySource.MANUAL)
        val start = LocalDate.ofEpochDay(c.startEpochDay)
        if (date.isBefore(start.minusDays(Payday.EARLY_DAYS)) || date.isAfter(start.plusDays(Payday.LATE_DAYS))) return
        val apply = source == SalarySource.ESTIMATED || (source == SalarySource.NOTIFICATION && amount > c.salary)
        if (apply) dao.saveCycle(c.copy(salary = amount, salarySource = SalarySource.NOTIFICATION.name, noticeShown = false))
    }

    /** 지금 달 월급과 어디서 왔는지 (알림 서비스가 월급이 바뀌었는지 볼 때) */
    suspend fun salarySnapshot(): Triple<String, Long, SalarySource>? =
        dao.latestCycleNow()?.let { Triple(it.nominal, it.salary, enumOr(it.salarySource, SalarySource.MANUAL)) }

    /** 지난달 월급 (없으면 null) */
    suspend fun previousSalary(): Long? = dao.cyclesNow().getOrNull(1)?.salary

    /** 이번 달 월급 고치기 */
    suspend fun updateSalary(amount: Long) = locked {
        val c = dao.latestCycleNow() ?: return@locked
        if (amount <= 0) return@locked
        dao.saveCycle(c.copy(salary = amount, salarySource = SalarySource.MANUAL.name, noticeShown = true))
    }

    /** 새 달 안내 닫기 */
    suspend fun dismissSalaryNotice() = locked {
        val c = dao.latestCycleNow() ?: return@locked
        if (!c.noticeShown) dao.saveCycle(c.copy(noticeShown = true))
    }

    private suspend fun settleAllRemaining(c: CycleEntity, cycle: PayCycle, now: LocalDateTime, keepLast: Boolean) {
        val done = dao.settledWeeksNow(c.nominal).map { it.weekIndex }.toSet()
        val plan = planFor(c, cycle)
        val last = plan.weeks.lastOrNull()?.index
        plan.weeks.filter { it.index !in done && !(keepLast && it.index == last) }.forEach { w ->
            resolveLeftoverReviews(w.end)
            val r = weekResultNow(c, cycle, w.index)
            settleMocks(w.start, w.end, r?.overspent ?: 0, null, r?.savedBps)
            dao.markSettled(settledOf(c.nominal, w.index, now, true, r))
            earnMilesLocked(c.nominal, w.index, r, now.toLocalDate())
        }
    }

    // ── 고정 지출 자동 기록 ───────────────────────────────────

    /** 고정 지출과 그 기록을 같은 것으로 보는 날짜 차이 (알림이 며칠 일찍·늦게 와도) */
    private val FIXED_MATCH_DAYS = 10L

    /** [date]가 들어 있는 주기 (다음 주기가 있으면 그 시작 전날까지) */
    private suspend fun cycleAt(date: LocalDate): Pair<CycleEntity, PayCycle>? {
        val s = dao.settingsNow() ?: return null
        val cycles = dao.cyclesNow()
        cycles.forEachIndexed { i, c ->
            val cycle = cycleOf(c, cycles.getOrNull(i - 1), s.payDay)
            if (date in cycle) return c to cycle
        }
        return null
    }

    /**
     * 이번 달 납부일이 오늘까지인 고정 지출 중 아직 처리하지 않은 납부일을 적는다 (한 달에 두 번 올 수도 있다).
     * 그 납부일 근처에 이미 알림·직접 기록한 고정 지출이 있으면 새로 적지 않는다.
     */
    private suspend fun recordDueFixedLocked(today: LocalDate) {
        val s = dao.settingsNow() ?: return
        val c = dao.latestCycleNow() ?: return
        val cycle = c.toPayCycle(s.payDay)
        val inCycle = dao.entriesBetweenNow(cycle.start.toEpochDay(), cycle.end.toEpochDay())
            .filter { it.type == EntryType.FIXED.name }
        dao.fixedExpensesNow().forEach { f ->
            val day = f.day ?: return@forEach
            val due = Payday.dueDates(cycle, day).filter { !it.isAfter(today) && it.toEpochDay() > (f.lastDueEpochDay ?: Long.MIN_VALUE) }
            if (due.isEmpty()) return@forEach
            due.forEach { d ->
                val near = inCycle.any { e ->
                    kotlin.math.abs(e.epochDay - d.toEpochDay()) <= FIXED_MATCH_DAYS &&
                        (e.fixedId == f.id || (e.fixedId == null && (e.label == f.name || e.amount == f.amount)))
                }
                if (!near) {
                    dao.insertEntry(
                        EntryEntity(
                            epochDay = d.toEpochDay(),
                            amount = f.amount,
                            label = f.name,
                            type = EntryType.FIXED.name,
                            source = EntrySource.RECURRING.name,
                            category = f.category,
                            accountId = f.accountId,
                            fixedId = f.id,
                        ),
                    )
                }
            }
            dao.upsertFixedExpense(f.copy(lastDueEpochDay = due.last().toEpochDay()))
        }
    }

    /**
     * 결제 알림이 고정 지출이면 고정 지출로 적는다 (결제한 날이 든 달 기준).
     * 그 납부일에 자동으로 적어 둔 것이 있으면 실제 금액·날짜로 고친다. 이미 알림으로 적은 고정 지출이면 false (확인함으로).
     */
    private suspend fun recordFixedFromPayment(p: ParsedPayment): Boolean {
        val date = p.postedAt.toLocalDate()
        val (_, cycle) = cycleAt(date) ?: return false
        val f = dao.fixedExpensesNow().firstOrNull {
            Payday.matchesFixed(p.rawText, p.amount, date, it.toFixed(), cycle)
        } ?: return false
        return applyFixedPayment(f, cycle, p, strict = true)
    }

    /**
     * 고정 지출 [f]의 결제 [p]를 적는다. 가까운 날짜의 자동 기록(아직 결제 확인 안 됨)이 있으면 그것을 고치고,
     * 이미 확인된 기록이 있으면 [strict]일 때 false (중복일 수 있어 확인함으로), 아니면 하나 더 적는다.
     */
    private suspend fun applyFixedPayment(f: FixedExpenseEntity, cycle: PayCycle, p: ParsedPayment, strict: Boolean): Boolean {
        val date = p.postedAt.toLocalDate()
        val existing = dao.entriesBetweenNow(cycle.start.toEpochDay(), cycle.end.toEpochDay())
            .filter { it.fixedId == f.id && kotlin.math.abs(it.epochDay - date.toEpochDay()) <= FIXED_MATCH_DAYS }
            .minByOrNull { kotlin.math.abs(it.epochDay - date.toEpochDay()) }
        val replace = existing?.takeIf { it.source == EntrySource.RECURRING.name }
        if (existing != null && replace == null && strict) return false
        val entry = EntryEntity(
            id = replace?.id ?: 0,
            epochDay = date.toEpochDay(),
            amount = p.amount,
            label = f.name,
            type = EntryType.FIXED.name,
            source = EntrySource.NOTIFICATION.name,
            packageName = p.packageName,
            postedAtEpochSecond = p.postedAt.epochSecond(),
            category = f.category,
            accountId = accountFor(p.packageName) ?: f.accountId ?: mainAccount(),
            acctGuess = accountFor(p.packageName) == null && f.accountId == null && ambiguous(),
            minuteOfDay = p.postedAt.hour * 60 + p.postedAt.minute,
            fixedId = f.id,
        )
        if (replace != null) dao.updateEntry(entry) else dao.insertEntry(entry)
        // 납부일 전에 먼저 빠져나갔으면 그 납부일에 또 적지 않게
        val due = f.day?.let { d -> Payday.dueDates(cycle, d).minByOrNull { kotlin.math.abs(it.toEpochDay() - date.toEpochDay()) } }
        if (due != null && due.toEpochDay() > (f.lastDueEpochDay ?: Long.MIN_VALUE)) {
            dao.upsertFixedExpense(f.copy(lastDueEpochDay = due.toEpochDay()))
        }
        return true
    }

    /**
     * 생활비가 나가는 기본 통장: 알림 앱을 자산에 안 이었거나 직접 적을 때 자산을 안 고르면 여기로
     * (안 숨긴 통장 중 첫째, 없으면 현금). 이게 없으면 자산 탭 잔액에 생활비가 안 줄어든다.
     */
    suspend fun mainAccount(): Long? {
        val shown = dao.accountsNow().filter { !it.hidden }.sortedBy { it.sortOrder }
        return (shown.firstOrNull { it.type == AccountType.BANK.name } ?: shown.firstOrNull { it.type == AccountType.CASH.name })?.id
    }

    /** 결제·입금을 적을 자산과, 앱이 짐작한 것인지 ([guess] — 골라 달라고 보인다) */
    private data class Routed(val id: Long?, val guess: Boolean)

    /** 끝자리가 맞는 자산: 앱이 배운 것이 먼저, 그다음 직접 적어 둔 번호 */
    private fun byTail(accounts: List<AccountEntity>, tail: String?, text: String): AccountEntity? {
        val hints = com.simbio.don.notify.AccountHints
        tail?.let { t -> accounts.firstOrNull { t in hints.parse(it.tails) } }?.let { return it }
        return accounts.firstOrNull { a -> hints.parse(a.tails).any { it.startsWith("u") && hints.matches(it, tail, text) } }
    }

    /**
     * 사용자가 등록해 둔 것만으로 정해지는 '이 알림이 온 통장': 끝 번호 → 글자 규칙 → 이은 앱. 짐작은 안 한다.
     * (체크카드 결제는 카드 앱이 알려도 통장 돈이라 카드 자산으로 정하지 않는다)
     * [appToo]가 false면 끝 번호·글자만 — 페이 앱처럼 여러 통장 알림을 보내는 앱이 있어서.
     */
    fun registeredSource(accounts: List<AccountEntity>, text: String, pkg: String?, appToo: Boolean = true): AccountEntity? {
        val shown = accounts.filter { !it.hidden }
        byTail(shown, com.simbio.don.notify.AccountHints.tail(text), text)?.let { return it }
        AccountWords.match(shown, text, pkg)?.let { return it }
        if (!appToo) return null
        return shown.firstOrNull { pkg != null && it.packageName == pkg }?.takeUnless { it.type == AccountType.CARD.name && "체크" in text }
    }

    /**
     * 통장에 알림(앱·끝 번호·글자)을 등록한 뒤: 최근 [days]일의 짐작이거나 자산 없는 기록 중 이 통장 것을 이 통장으로.
     * 같은 글자 규칙이 다른 자산에 있으면 지운다 (한 규칙은 한 통장). 고친 수.
     */
    suspend fun applyHints(accountId: Long, days: Long = 60, today: LocalDate = LocalDate.now()): Int = locked {
        val all = dao.accountsNow()
        val target = all.firstOrNull { it.id == accountId } ?: return@locked 0
        AccountWords.parse(target.words).forEach { rule ->
            all.filter { it.id != accountId }.forEach { other ->
                val next = AccountWords.remove(other.words, rule)
                if (next != other.words) dao.saveAccount(other.copy(words = next))
            }
        }
        val accounts = dao.accountsNow()
        val since = today.minusDays(days).toEpochDay()
        var n = 0
        dao.allEntriesNow().filter { e ->
            e.epochDay >= since && e.type != EntryType.TRANSFER.name && e.rawText != null && (e.acctGuess || unassigned(e)) &&
                registeredSource(accounts, e.rawText, e.packageName)?.id == accountId
        }.forEach { dao.updateEntry(it.copy(accountId = accountId, acctGuess = false)); n++ }
        n
    }

    /** 돈이 드나드는 자산이 둘 이상이면 어느 쪽인지 헷갈릴 수 있다 */
    private suspend fun ambiguous(): Boolean =
        dao.accountsNow().count { !it.hidden && it.type in SPENDABLE } > 1

    /**
     * 이 결제를 적을 자산. 순서: ① 알림의 카드·계좌 끝자리가 알려 준 자산 → ② 신용카드면 카드 자산 → ③ 이은 앱의 자산 → ④ 기본 통장(짐작).
     *
     * 신용카드 결제는 통장이 아니라 카드 자산 (카드값을 낼 때 통장 → 카드로 옮긴다) —
     * 예전엔 카드 앱을 자산과 안 이었으면 기본 통장(생활비 통장)에서 나간 것으로 적혀 통장 잔액이 줄었다.
     *
     * 끝자리는 저절로 배운다: 확실히 정해진 자산(이은 앱·카드사)에 아직 끝자리가 없으면 이 끝자리를 그 자산 것으로 기억하고,
     * 이미 다른 끝자리를 아는 자산에 새 끝자리가 오면(카드가 여러 장일 수 있어) 짐작으로 표시해 물어본다.
     */
    private suspend fun route(p: ParsedPayment): Routed {
        val accounts = dao.accountsNow().filter { !it.hidden }
        val text = p.rawText.ifBlank { p.label }
        val tail = com.simbio.don.notify.AccountHints.tail(text)
        byTail(accounts, tail, text)?.let { return Routed(it.id, false) }
        // 사용자가 알려 준 글자 규칙 ("토스 알림에 하나은행이 보이면 하나은행 생활비")
        AccountWords.match(accounts, text, p.packageName)?.let { return Routed(it.id, false) }

        suspend fun sure(a: AccountEntity): Routed {
            if (tail == null) return Routed(a.id, false)
            val known = com.simbio.don.notify.AccountHints.parse(a.tails)
            if (known.isEmpty()) {
                dao.saveAccount(a.copy(tails = com.simbio.don.notify.AccountHints.encode(listOf(tail))))
                return Routed(a.id, false)
            }
            // 다른 끝자리를 이미 아는 자산에 새 끝자리: 같은 앱의 다른 카드일 수 있다
            return Routed(a.id, true)
        }

        val linked = accounts.firstOrNull { it.packageName == p.packageName }
        val card = if (p.action == RuleAction.INCOME) null else com.simbio.don.notify.CreditCards.company(p.packageName, text)
        if (card == null) {
            // 체크카드는 통장에서 바로 나간다 (카드 앱이 카드 자산과 이어져 있어도) — 어느 통장인지는 모르니 짐작 표시
            if ("체크" in text && (linked == null || linked.type == AccountType.CARD.name)) {
                // 은행 통장이 하나뿐이면 그 통장이 확실하다 (끝자리도 그 통장 것으로 기억)
                val banks = accounts.filter { it.type == AccountType.BANK.name }
                // 은행 앱이 보낸 체크카드 결제면 그 은행 이름의 내 통장 (카카오뱅크 앱 → "카카오뱅크" 통장)
                if (linked == null) appInstitution(p.packageName)?.takeIf { it.kind == com.simbio.don.notify.InstitutionKind.BANK }
                    ?.let { institutionAccount(it, banks) }?.let { return sure(it) }
                banks.singleOrNull()?.let { return sure(it) }
                return Routed(mainAccount() ?: linked?.id, ambiguous())
            }
            if (linked != null) return sure(linked)
            // 앱이 아직 자산과 안 이어졌으면 그 앱 금융사의 내 자산 (삼성증권 앱 알림을 기본 통장(하나은행)으로 적지 않게)
            appInstitution(p.packageName)?.let { inst ->
                institutionAccount(inst, accounts)?.let { return sure(it) }
                if (inst.kind == com.simbio.don.notify.InstitutionKind.INVEST) return Routed(newInstitutionAccountLocked(inst).id, false)
            }
            val main = mainAccount()
            return Routed(main, main != null && ambiguous())
        }
        // 앱이 카드 자산과 이어져 있어도, 알림에 다른 카드사 이름이 있으면 (문자 앱 등) 그 카드사로
        if (linked != null && linked.type != AccountType.BANK.name && linked.type != AccountType.CASH.name && fitsCompany(linked, card)) return sure(linked)
        val cardId = cardAccount(card, p.packageName, tail)
        return dao.accountsNow().firstOrNull { it.id == cardId }?.let { sure(it) } ?: Routed(cardId, false)
    }

    /** 카드사 이름에 맞는 카드 자산 (없으면 만든다: 처음 잔액 0, 쓴 만큼 갚을 돈이 쌓인다) */
    private suspend fun cardAccount(company: String, pkg: String?, tail: String? = null): Long {
        val all = dao.accountsNow()
        val cards = all.filter { it.type == AccountType.CARD.name && !it.hidden }
        val key = com.simbio.don.notify.CreditCards.key(company)
        val unknown = company == com.simbio.don.notify.CreditCards.UNKNOWN
        tail?.let { t -> byTail(cards, t, "") }?.let { return it.id }
        if (!unknown) cards.firstOrNull { key in it.name }?.let { return it.id }
        cards.firstOrNull { it.packageName != null && it.packageName == pkg && fitsCompany(it, company) }?.let { return it.id }
        // 카드가 하나뿐이고 이름에 다른 카드사가 안 적혀 있으면 그 카드 (카드사를 모르는 결제면 하나뿐인 카드)
        cards.singleOrNull()?.takeIf { c -> unknown || com.simbio.don.notify.CreditCards.company(null, c.name + " 승인") == null }?.let { return it.id }
        // 문자 앱은 여러 카드사 알림이 같이 오니 카드 자산과 잇지 않는다
        val usedPkg = pkg != null && (all.any { it.packageName == pkg } || pkg in com.simbio.don.notify.DefaultApps.messagingPackages)
        return dao.saveAccount(
            AccountEntity(
                name = company, type = AccountType.CARD.name, opening = 0,
                sortOrder = (all.maxOfOrNull { it.sortOrder } ?: 0) + 1,
                packageName = if (usedPkg) null else pkg,
            ),
        )
    }

    /** 이 카드 자산이 그 카드사 것일 수 있나: 이름에 그 카드사가 있거나, 이름에 카드사가 없거나, 카드사를 모르는 결제 */
    private fun fitsCompany(a: AccountEntity, company: String): Boolean {
        if (company == com.simbio.don.notify.CreditCards.UNKNOWN) return true
        val named = com.simbio.don.notify.CreditCards.company(null, a.name + " 승인") ?: return true
        return named == company || com.simbio.don.notify.CreditCards.key(company) in a.name
    }

    /** 어느 자산에서 나갔는지 없는 수입·지출 (자산 잔액에 안 들어간 것). 외화 지갑·보낼 돈·정산은 일부러 비워 둔 것이라 뺌 */
    private fun unassigned(e: EntryEntity): Boolean =
        e.accountId == null && !e.owe && e.settleFor == null && e.fxText == null &&
            e.type != EntryType.TRANSFER.name

    val unassignedEntries: Flow<List<EntryEntity>> = dao.entriesWithoutAccount().map { l -> l.filter(::unassigned) }

    // ── 사고 싶은 것: 7일 참아 보기 ─────────────────────────────

    val wishes: Flow<List<WishEntity>> = dao.wishes()

    suspend fun wishesNow(): List<WishEntity> = dao.wishesNow()

    /** 사고 싶은 것 담기: 7일 뒤에 "아직도 사고 싶나요?"를 묻는다. 만든 id */
    suspend fun addWish(name: String, price: Long, note: String = "", today: LocalDate = LocalDate.now()): Long =
        dao.saveWish(
            WishEntity(
                name = name.trim().take(30).ifBlank { "사고 싶은 것" }, price = price.coerceAtLeast(0), note = note.take(100),
                createdEpochDay = today.toEpochDay(), remindEpochDay = com.simbio.don.budget.WaitRule.remindOn(today).toEpochDay(),
            ),
        )

    /** 참았는데도 사고 싶어서 샀다 (가계부에 적은 기록과 잇는다) */
    suspend fun buyWish(id: Long, entryId: Long?, today: LocalDate = LocalDate.now()) {
        val w = dao.wishesNow().firstOrNull { it.id == id } ?: return
        dao.saveWish(w.copy(status = "BOUGHT", doneEpochDay = today.toEpochDay(), entryId = entryId))
    }

    /** 안 사기로 했다 = 참아서 아낀 돈 */
    suspend fun skipWish(id: Long, today: LocalDate = LocalDate.now()) {
        val w = dao.wishesNow().firstOrNull { it.id == id } ?: return
        dao.saveWish(w.copy(status = "SKIPPED", doneEpochDay = today.toEpochDay()))
    }

    suspend fun deleteWish(id: Long) = dao.deleteWish(id)

    /** 7일이 다 돼서 알림을 보낼 것 (아직 안 보낸 것) — 보냈다고 표시한다 */
    suspend fun takeDueWishes(today: LocalDate = LocalDate.now()): List<WishEntity> {
        val due = dao.wishesNow().filter { it.status == "WAITING" && !it.notified && it.remindEpochDay <= today.toEpochDay() }
        due.forEach { dao.saveWish(it.copy(notified = true)) }
        return due
    }

    /** 내 계좌끼리 옮긴 것 같은 돈 (최근 40일): 출금↔입금 짝, 또는 짝 없는 큰 송금 */
    fun moveQuestions(today: LocalDate = LocalDate.now()): Flow<List<MoveQuestion>> =
        combine(dao.entriesBetween(today.minusDays(40).toEpochDay(), today.plusDays(1).toEpochDay()), dao.accounts()) { e, a -> Moves.find(e, a) }

    /**
     * 내 계좌끼리 옮긴 돈이 맞아요: 나간 송금을 [toAccountId]로 옮긴 이체로 바꾼다 (지출에서 빠진다).
     * 짝이 되는 입금([into])이 있으면 그 입금은 지우고 받은 통장으로 잇고, 금액 차이는 수수료 지출로 남긴다.
     * 받은 통장이 저축·투자면 저축으로 — 계획한 저축을 넘은 만큼 이번 달 생활비가 줄어 남은 날에 다시 나뉜다.
     * [toAccountId]가 null이면 앱에 없는 저축([savings])이거나 내 다른 통장으로 나간 것.
     */
    suspend fun confirmMove(outId: Long, intoId: Long?, toAccountId: Long?, savings: Boolean = false) = locked {
        val out = dao.entryNow(outId) ?: return@locked
        val into = intoId?.let { dao.entryNow(it) }
        val to = into?.accountId ?: toAccountId
        val toAccount = to?.let { id -> dao.accountsNow().firstOrNull { it.id == id } }
        val toType = toAccount?.let { enumOr(it.type, AccountType.ETC) }
        val moved = into?.amount ?: out.amount
        val label = if (savings || toType?.grows == true) BudgetChange.SAVE_IN else "내 계좌로 옮김"
        dao.updateEntry(
            out.copy(
                type = EntryType.TRANSFER.name, amount = moved, toAccountId = to, label = label,
                memo = listOf(out.label, out.memo).filter { it.isNotBlank() && it != label }.joinToString(" · ").take(100),
                category = Category.ETC.name, sentOut = false, acctGuess = false, want = null,
                // 받은 통장 알림이 아직 안 왔고 올 수 있으면 기다렸다가 합친다 (두 번 적지 않게)
                moveState = if (into != null || toAccount?.packageName == null) 3 else 1,
            ),
        )
        // 배운다: 다음부터 이 통장에서 이 이름으로 나가면 저 통장으로 옮긴 것
        learnMoveLocked("OUT", out.label, out.accountId, to, out.nameUnknown)
        into?.let { learnMoveLocked("IN", it.label, out.accountId, to, it.nameUnknown) }
        if (into != null) {
            dao.deleteEntry(into)
            val fee = out.amount - into.amount
            if (fee > 0) {
                dao.insertEntry(
                    EntryEntity(
                        epochDay = out.epochDay, amount = fee, label = "이체 수수료", type = EntryType.SPEND.name,
                        source = EntrySource.MANUAL.name, category = Category.ETC.name, accountId = out.accountId,
                    ),
                )
            }
        }
    }

    /** 내 계좌끼리 옮긴 게 아니에요 — 다시 안 묻는다 */
    suspend fun dismissMove(outId: Long, intoId: Long?) = locked {
        dao.entryNow(outId)?.let { dao.updateEntry(it.copy(moveState = 2)) }
        intoId?.let { dao.entryNow(it) }?.let { dao.updateEntry(it.copy(moveState = 2)) }
    }

    /** 어느 통장인지 골라 줄 기록: 자산 없이 적힌 것 + 앱이 짐작해 넣은 것 (최근 것 먼저, 이체·정산·보낼 돈은 뺌) */
    val accountQuestions: Flow<List<EntryEntity>> = dao.entriesNeedingAccount().map { l ->
        l.filter { e -> unassigned(e) || (e.acctGuess && e.type != EntryType.TRANSFER.name && !e.owe && e.settleFor == null) }
    }

    /**
     * 이 기록의 통장이 아직 자산에 없는 내 새 통장이다: 알림 앱 이름(+끝자리)으로 통장을 만들고 그 앱·끝자리를 잇는다.
     * 알림에 거래 뒤 잔액이 있으면 그 잔액으로 맞춘다. 만든 통장 id.
     */
    suspend fun accountsNow(): List<AccountEntity> = dao.accountsNow()

    /** 지금 자산별 잔액 (확인 창의 지갑) */
    suspend fun balancesNow(today: LocalDate = LocalDate.now()): List<AccountBalance> =
        AccountBalances.compute(dao.accountsNow(), dao.allEntriesNow(), dao.assetChecksNow(), today)

    /** AI 대화 하네스가 읽는 것 (폰 안에서 골라 필요한 칸만 보낸다) */
    suspend fun allEntriesNow(): List<EntryEntity> = dao.allEntriesNow()

    suspend fun entryNow(id: Long): EntryEntity? = dao.entryNow(id)

    /** 지금 가장 새 기록 번호 (없으면 0) — 알림 하나로 새로 적힌 기록을 찾을 때 */
    suspend fun lastEntryId(): Long = dao.maxEntryId() ?: 0L

    /** [after] 번호 뒤에 새로 적힌 기록 (오래된 것부터) */
    suspend fun entriesAfter(after: Long): List<EntryEntity> = dao.entriesAfterNow(after)

    /** [day] 둘레의 기록 (알림 하나가 고친 기록을 앞뒤로 견줄 때) */
    suspend fun entriesNear(day: LocalDate): List<EntryEntity> =
        dao.entriesBetweenNow(day.toEpochDay() - 60, day.toEpochDay() + 2)

    /** 점검 기록용: 알림을 돈으로 읽었는지와 금액 */
    suspend fun readMoney(n: RawNotification): Pair<Long?, Boolean> {
        val p = when (val r = NotificationParser.parse(n, dao.appRulesNow().map { it.toRule() }, fxRateMap())) {
            is ParseResult.Payment -> r.payment
            is ParseResult.Unclassified -> r.payment
            else -> return null to false
        }
        return p.amount to !com.simbio.don.notify.MoneyMoves.isNotMoney(p.rawText)
    }

    /** 확인함의 모든 항목 (비서 질문 포함) */
    suspend fun reviewsNow(): List<ReviewItemEntity> = dao.reviewItemsNow()

    /** 알림 앱의 보일 이름 (모르면 null) */
    suspend fun appNameOf(pkg: String?): String? = pkg?.let { p -> dao.appRulesNow().firstOrNull { it.packageName == p }?.displayName }

    suspend fun askItemsNow(): List<ReviewItemEntity> = dao.reviewItemsNow().filter { it.reason == ReviewReason.ASK.name }

    /** 배운 내 통장끼리 이체 (보기·잊기) */
    val moveRules: Flow<List<MoveRuleEntity>> = dao.moveRules()

    suspend fun forgetMoveRule(id: Long) = dao.deleteMoveRule(id)

    /** 이 기록을 어느 예산에서 쓴 것으로 볼지 (null 앱이 판단, 0 오늘 몫, 1 이번 주에 나눠서) */
    suspend fun setEntryBucket(entryId: Long, bucket: Int?) = locked {
        dao.entryNow(entryId)?.let {
            dao.updateEntry(it.copy(bucket = bucket))
            learnMonthly(it, bucket)
        }
    }

    suspend fun registerNewAccount(entryId: Long): Long? {
        val e = dao.entryNow(entryId) ?: return null
        val pkg = e.packageName
        val raw = e.rawText.orEmpty()
        val rule = pkg?.let { p -> dao.appRulesNow().firstOrNull { it.packageName == p } }
        val tail = com.simbio.don.notify.AccountHints.tail(raw)?.takeIf { it.startsWith("a") }
        val base = (rule?.displayName ?: "새 통장").replace(Regex("""\s*(앱|뱅킹|스타뱅킹|SOL|쏠)$"""), "").ifBlank { "새 통장" }
        val accounts = dao.accountsNow()
        val linked = pkg == null || pkg in com.simbio.don.notify.DefaultApps.messagingPackages || accounts.any { it.packageName == pkg }
        val id = saveAccount(
            AccountEntity(
                name = (base + (tail?.let { " ${it.drop(1).takeLast(4)}" } ?: "")).take(20), type = AccountType.BANK.name, opening = 0,
                sortOrder = (accounts.maxOfOrNull { it.sortOrder } ?: 0) + 1, packageName = if (linked) null else pkg, tails = tail.orEmpty(),
            ),
        )
        chooseAccount(entryId, id, rememberApp = false)
        // 알림의 거래 뒤 잔액으로 맞춘다
        NotificationParser.extractBalance(raw)?.let { after ->
            dao.accountsNow().firstOrNull { it.id == id }?.let { saveAccount(it, after, LocalDate.ofEpochDay(e.epochDay)) }
        }
        return id
    }

    /**
     * 이 기록은 [accountId] 통장(카드)에서 나갔다·들어왔다. [rememberApp]이면 그 알림 앱을 그 자산에 이어,
     * 같은 앱에서 온 다른 짐작 기록도 같이 정하고 앞으로 그 앱 알림은 그 자산으로 적는다.
     */
    suspend fun chooseAccount(entryId: Long, accountId: Long, rememberApp: Boolean = false): Int = locked {
        val e = dao.entryNow(entryId) ?: return@locked 0
        val pkg = e.packageName
        var n = 0
        dao.updateEntry(e.copy(accountId = accountId, acctGuess = false)); n++
        // 카드·계좌 끝자리를 기억: 같은 끝자리는 앞으로 이 자산으로, 이미 적힌 같은 끝자리 기록도 같이 정한다
        val tail = e.rawText?.let { com.simbio.don.notify.AccountHints.tail(it) }
        if (tail != null) {
            val all = dao.accountsNow()
            all.filter { it.id != accountId && tail in com.simbio.don.notify.AccountHints.parse(it.tails) }.forEach {
                dao.saveAccount(it.copy(tails = com.simbio.don.notify.AccountHints.encode(com.simbio.don.notify.AccountHints.parse(it.tails) - tail)))
            }
            all.firstOrNull { it.id == accountId }?.let { a ->
                val known = com.simbio.don.notify.AccountHints.parse(a.tails)
                if (tail !in known) dao.saveAccount(a.copy(tails = com.simbio.don.notify.AccountHints.encode(known + tail)))
            }
            dao.allEntriesNow().filter { it.id != entryId && (it.acctGuess || unassigned(it)) && it.type != EntryType.TRANSFER.name && it.rawText?.let { r -> com.simbio.don.notify.AccountHints.tail(r) } == tail }
                .forEach { dao.updateEntry(it.copy(accountId = accountId, acctGuess = false)); n++ }
        }
        if (rememberApp && pkg != null) {
            dao.accountsNow().filter { it.id != accountId && it.packageName == pkg }.forEach { dao.saveAccount(it.copy(packageName = null)) }
            dao.accountsNow().firstOrNull { it.id == accountId && it.packageName == null }?.let { dao.saveAccount(it.copy(packageName = pkg)) }
            dao.allEntriesNow().filter { it.id != entryId && it.packageName == pkg && (it.acctGuess || unassigned(it)) && it.type != EntryType.TRANSFER.name }
                .forEach { dao.updateEntry(it.copy(accountId = accountId, acctGuess = false)); n++ }
        }
        n
    }

    // ── 알림 글자 → 자산 규칙 ([AccountWords]) ──

    /** 알림 글자 규칙 (자산, 규칙) */
    val accountWords: Flow<List<Pair<AccountEntity, AccountWords.Rule>>> = dao.accounts().map { l ->
        l.filter { !it.hidden }.flatMap { a -> AccountWords.parse(a.words).map { a to it } }
    }

    /** 이 규칙에 맞는 최근 [days]일 기록 (이체 빼고, 알림에서 온 것만). 알림 글은 이 폰 안에서만 본다 */
    suspend fun wordMatches(word: String, pkg: String?, days: Long = 60, today: LocalDate = LocalDate.now()): List<EntryEntity> {
        val rule = AccountWords.Rule(AccountWords.clean(word), pkg)
        if (rule.word.length < 2) return emptyList()
        val since = today.minusDays(days).toEpochDay()
        return dao.allEntriesNow().filter { e ->
            e.epochDay >= since && e.type != EntryType.TRANSFER.name && e.rawText != null && rule.matches(e.rawText, e.packageName)
        }
    }

    /**
     * 알림 글자 규칙 더하기: 앞으로 이 글자가 든 알림(앱을 정하면 그 앱만)은 [accountId] 자산으로 적는다.
     * 같은 규칙이 다른 자산에 있으면 옮기고, [fixDays]일 안의 맞는 기록과 아직 답하지 않은 질문의 짐작도 이 자산으로 고친다 (고친 수).
     */
    suspend fun addAccountWord(accountId: Long, word: String, pkg: String?, fixDays: Long = 60, today: LocalDate = LocalDate.now()): Int = locked {
        val rule = AccountWords.Rule(AccountWords.clean(word), pkg?.trim()?.ifBlank { null })
        require(rule.word.length >= 2) { "글자는 두 글자 이상" }
        val all = dao.accountsNow()
        val target = all.firstOrNull { it.id == accountId } ?: throw IllegalArgumentException("자산을 찾지 못했어요")
        all.filter { it.id != accountId && AccountWords.parse(it.words).any { r -> r.packageName == rule.packageName && r.word.equals(rule.word, true) } }
            .forEach { dao.saveAccount(it.copy(words = AccountWords.remove(it.words, rule))) }
        dao.saveAccount(target.copy(words = AccountWords.add(target.words, rule)))
        var n = 0
        if (fixDays > 0) {
            val since = today.minusDays(fixDays).toEpochDay()
            dao.allEntriesNow().filter { e ->
                e.epochDay >= since && e.type != EntryType.TRANSFER.name && e.rawText != null && rule.matches(e.rawText, e.packageName) &&
                    (e.accountId != accountId || e.acctGuess)
            }.forEach { dao.updateEntry(it.copy(accountId = accountId, acctGuess = false)); n++ }
            dao.reviewItemsNow().filter { it.reason == ReviewReason.ASK.name && rule.matches(it.rawText, it.packageName) }.forEach { q ->
                val g = AskGuess.decode(q.guess) ?: return@forEach
                if (g.kind == AskKind.IGNORE) return@forEach
                val next = if (q.action == RuleAction.INCOME.name) g.copy(to = accountId) else g.copy(from = accountId)
                if (next != g) { dao.updateReview(q.copy(guess = next.encode())); n++ }
            }
        }
        n
    }

    suspend fun removeAccountWord(accountId: Long, rule: AccountWords.Rule) = locked {
        dao.accountsNow().firstOrNull { it.id == accountId }?.let { dao.saveAccount(it.copy(words = AccountWords.remove(it.words, rule))) }
    }

    /**
     * PC로 보내기 양방향 (0.36) — 생활관리 PC 알림함에서 답한 '어느 통장'·'필요/욕구'를 받아 채운다.
     * 폰에 아직 빈 칸만 채운다(이미 폰에서 정한 건 그대로 — 폰이 정본). 통장은 이름으로 찾고("현금"은 현금 자산),
     * 고를 때와 같은 길([chooseAccount])로 넣어 잔액·끝자리 기억이 같이 맞는다. 채운 칸 수를 돌려준다.
     */
    suspend fun applyPcChanges(changes: List<com.simbio.don.app.pc.PcChange>): Int {
        var n = 0
        val accounts = dao.accountsNow().filter { !it.hidden }
        for (c in changes) {
            val e = dao.entryNow(c.entryId) ?: continue
            c.account?.let { name ->
                val a = accounts.firstOrNull { it.name == name }
                    ?: accounts.firstOrNull { name == AccountType.CASH.label && it.type == AccountType.CASH.name }
                if (a != null && unassigned(e)) { chooseAccount(e.id, a.id); n++ }
            }
            c.want?.let { w ->
                n += locked {
                    val cur = dao.entryNow(c.entryId)
                    val spend = cur?.let { runCatching { EntryType.valueOf(it.type) }.getOrNull()?.spendLike } == true
                    if (cur != null && spend && cur.want == null) { dao.updateEntry(cur.copy(want = if (w) 1 else 0)); 1 } else 0
                }
            }
        }
        return n
    }

    private suspend fun accountFor(pkg: String?): Long? =
        pkg?.let { p -> dao.accountsNow().firstOrNull { it.packageName == p && !it.hidden }?.id }

    // ── 지출 ─────────────────────────────────────────────────

    /** 직접 적기. 월급 수입을 적으면 월급 입금 알림과 똑같이 새 달·월급을 맞춘다. */
    suspend fun addManual(
        date: LocalDate,
        amount: Long,
        label: String,
        type: EntryType,
        category: Category? = null,
        memo: String = "",
        accountId: Long? = null,
        toAccountId: Long? = null,
        minuteOfDay: Int? = null,
        now: LocalDateTime? = null,
        sub: String? = null,
        /** 더치페이: 내가 다 냈으면 내 몫과 몇 명이서, 남이 냈으면 [owe] (보낼 돈) */
        share: Long? = null,
        people: Int? = null,
        owe: Boolean = false,
        /** 필요(0)·욕구(1), null이면 분류대로 */
        want: Int? = null,
    ) = locked {
        val name = label.ifBlank {
            when (type) {
                EntryType.EXCEPTION -> "예외 지출"
                EntryType.INCOME -> "수입"
                EntryType.TRANSFER -> "이체"
                EntryType.FIXED -> "고정 지출"
                else -> "지출"
            }
        }
        val cat = when {
            type == EntryType.TRANSFER -> Category.ETC
            category != null -> category
            type == EntryType.INCOME -> Category.guessIncome(name, amount, dao.latestCycleNow()?.salary ?: 0)
            else -> CategoryGuesser.guess(name, learned())
        }
        // 가게별 카테고리 기억은 지출에만 (수입 카테고리를 지출 추측에 섞지 않게)
        if (category != null && label.isNotBlank() && !category.income && type != EntryType.TRANSFER) learn(name, category)
        val id = dao.insertEntry(
            EntryEntity(
                epochDay = date.toEpochDay(),
                amount = amount,
                label = name,
                type = type.name,
                source = EntrySource.MANUAL.name,
                category = cat.name,
                memo = memo,
                accountId = if (owe && type.spendLike) null else accountId,
                toAccountId = if (type == EntryType.TRANSFER) toAccountId else null,
                minuteOfDay = minuteOfDay,
                sub = sub?.takeIf { type != EntryType.TRANSFER && it.isNotBlank() },
                share = share?.takeIf { type.spendLike && !owe && it in 0 until amount },
                people = people?.takeIf { type.spendLike && it > 1 },
                owe = owe && type.spendLike,
                want = want?.takeIf { type.spendLike },
            ),
        )
        if (type == EntryType.INCOME && cat == Category.SALARY) {
            adjustSalaryLocked(amount, date)
            rollOverLocked(now ?: LocalDateTime.now())
        }
        if (type == EntryType.SPEND) autoMonthly(id)
        id
    }

    // ── 한 달 예산에서 쓰는 곳 (주유소 등) ─────────────────────

    /** "한 달 예산에서" 쓰는 곳 목록 */
    val monthlyPlaces: Flow<List<String>> = dao.settings().map { MonthlySpend.places(it?.monthlyPlaces ?: MONTHLY_DEFAULT) }

    private suspend fun placesNow(): List<String> = MonthlySpend.places(dao.settingsNow()?.monthlyPlaces ?: MONTHLY_DEFAULT)

    /** 기억한 곳에서 쓴 지출이고 아직 예산을 안 골랐으면 "한 달 예산에서"로 */
    private suspend fun autoMonthly(id: Long) {
        val e = dao.entryNow(id) ?: return
        if (e.type == EntryType.SPEND.name && e.bucket == null && MonthlySpend.matches(e.label, placesNow())) dao.updateEntry(e.copy(bucket = 2))
    }

    /** 최근 기록 중 기억한 곳에서 쓴 것 (예산을 안 고른 것)을 "한 달 예산에서"로 */
    private suspend fun applyMonthlyPlaces(today: LocalDate) {
        val places = placesNow()
        if (places.isEmpty()) return
        dao.entriesBetweenNow(today.minusDays(60).toEpochDay(), today.plusDays(1).toEpochDay())
            .filter { it.type == EntryType.SPEND.name && it.bucket == null && MonthlySpend.matches(it.label, places) }
            .forEach { dao.updateEntry(it.copy(bucket = 2)) }
    }

    /**
     * 사용자가 기록의 예산을 골랐다: "한 달 예산에서"면 그 가게를 기억하고 (같은 가게 최근 기록도),
     * "오늘 몫"·"이번 주"면 그 가게를 잊는다.
     */
    private suspend fun learnMonthly(e: EntryEntity, bucket: Int?, today: LocalDate = LocalDate.now()) {
        if (e.type != EntryType.SPEND.name || e.label.isBlank() || e.nameUnknown) return
        val s = dao.settingsNow() ?: return
        val places = MonthlySpend.places(s.monthlyPlaces)
        when (bucket) {
            2 -> if (!MonthlySpend.matches(e.label, places)) {
                dao.saveSettings(s.copy(monthlyPlaces = MonthlySpend.join(places + e.label.trim().take(30))))
                applyMonthlyPlaces(today)
            }
            0, 1 -> {
                val keep = places.filterNot { e.label.contains(it, ignoreCase = true) }
                if (keep.size != places.size) dao.saveSettings(s.copy(monthlyPlaces = MonthlySpend.join(keep)))
            }
        }
    }

    /** 설정에서 "한 달 예산에서" 쓰는 곳 고치기 (더하면 최근 기록에도) */
    suspend fun setMonthlyPlaces(places: List<String>, today: LocalDate = LocalDate.now()) = locked {
        val s = dao.settingsNow() ?: return@locked
        dao.saveSettings(s.copy(monthlyPlaces = MonthlySpend.join(places)))
        applyMonthlyPlaces(today)
    }

    // ── 돈 나갈 계획 ───────────────────────────────────────────

    val plans: Flow<List<PlanEntity>> = dao.plans()

    suspend fun savePlan(p: PlanEntity): Long {
        val fresh = p.id == 0L
        return dao.savePlan(
            p.copy(
                label = p.label.trim().take(30).ifBlank { "계획" },
                createdEpochDay = p.createdEpochDay.takeIf { it > 0 } ?: LocalDate.now().toEpochDay(),
                // 경조사는 처음부터 한 달에 나눠서 (그 주만 망가지지 않게)
                monthly = p.monthly || (fresh && p.category == Category.EVENT.name),
            ),
        )
    }

    /** 이번 주에서 / 한 달에 나눠서 */
    suspend fun setPlanMonthly(id: Long, monthly: Boolean) {
        val p = dao.plansNow().firstOrNull { it.id == id } ?: return
        dao.savePlan(p.copy(monthly = monthly, createdEpochDay = if (monthly) LocalDate.now().toEpochDay() else p.createdEpochDay))
    }

    suspend fun deletePlan(id: Long) = dao.deletePlan(id)

    /** 안 쓰기로 함 (그만큼 아낀 돈) / 되돌리기 */
    suspend fun cancelPlan(id: Long, canceled: Boolean = true) {
        val p = dao.plansNow().firstOrNull { it.id == id } ?: return
        dao.savePlan(p.copy(canceled = canceled))
    }

    /**
     * 계획을 실제 기록과 잇는다 (썼어요). 이미 쓴 계획에 다른 기록을 또 이으면 더한다 (더 썼어요 — 2차 같은).
     */
    suspend fun completePlan(id: Long, entryId: Long?, amount: Long, date: LocalDate) {
        val p = planNow(id) ?: return
        // 이미 이은 결제를 다시 이으면 (금액을 고친 것) 그 결제 몫만 바꿔 다시 더한다
        if (entryId != null && entryId in p.entryIds) {
            val others = p.entryIds.filter { it != entryId }.mapNotNull { dao.entryNow(it) }.sumOf { it.share ?: it.amount }
            dao.savePlan(p.copy(doneAmount = others + amount, canceled = false))
            return
        }
        val more = p.done && (entryId == null || entryId != p.doneEntryId)
        val ids = (p.entryIds + listOfNotNull(entryId)).distinct()
        dao.savePlan(
            if (more) p.copy(doneAmount = (p.doneAmount ?: 0) + amount, doneEpochDay = maxOf(p.doneEpochDay ?: date.toEpochDay(), date.toEpochDay()), linked = ids.joinToString(","))
            else p.copy(doneEntryId = entryId, doneAmount = amount, doneEpochDay = date.toEpochDay(), canceled = false, linked = ids.joinToString(",")),
        )
    }

    /**
     * 이 예산으로 쓴 결제를 직접 고른다 (1차·2차처럼 여럿). 실제 쓴 돈 = 고른 결제의 내 몫 합.
     * 빼낸 결제는 다시 저절로 잇지 않고, 하나도 안 고르면 아직 안 쓴 예산으로 돌아간다.
     */
    suspend fun setPlanEntries(planId: Long, entryIds: List<Long>) = locked {
        val p = planNow(planId) ?: return@locked
        val picked = entryIds.distinct().mapNotNull { dao.entryNow(it) }
        val removed = p.entryIds.filter { it !in picked.map { e -> e.id } }
        val rejected = (p.rejected.split(",").filter { it.isNotBlank() } + removed.map { it.toString() }).distinct().joinToString(",")
        dao.savePlan(
            if (picked.isEmpty()) {
                p.copy(doneEntryId = null, doneAmount = null, doneEpochDay = null, linked = "", autoLinked = false, rejected = rejected)
            } else {
                p.copy(
                    doneEntryId = picked.first().id, doneAmount = picked.sumOf { it.share ?: it.amount }, doneEpochDay = picked.maxOf { it.epochDay },
                    linked = picked.joinToString(",") { it.id.toString() }, autoLinked = false, canceled = false, rejected = rejected,
                )
            },
        )
    }

    suspend fun planNow(id: Long): PlanEntity? = dao.plansNow().firstOrNull { it.id == id }

    /**
     * 캘린더 일정에 예산을 정한다 (이미 있으면 금액만 바꿈). 분류는 일정 이름으로 짐작.
     * 반복 일정은 날마다 따로라서 일정 id와 날짜로 찾는다.
     */
    suspend fun budgetForEvent(eventId: Long, title: String, date: LocalDate, amount: Long, owned: Boolean = false): Long {
        val old = dao.plansNow().firstOrNull { it.eventId == eventId && it.epochDay == date.toEpochDay() }
        if (old != null) {
            dao.savePlan(old.copy(amount = amount))
            return old.id
        }
        return savePlan(
            PlanEntity(
                epochDay = date.toEpochDay(),
                amount = amount,
                label = title,
                category = com.simbio.don.budget.Plans.categoryFor(title).name,
                eventId = eventId,
                calendarOwned = owned,
            ),
        )
    }

    /** 이미 적힌 지출을 이 계획을 쓴 것으로 */
    suspend fun linkPlan(id: Long, entry: EntryEntity) = completePlan(id, entry.id, entry.amount, LocalDate.ofEpochDay(entry.epochDay))

    /** 계획을 쓴 것 같은 실제 지출 (계획 id → 기록, 확실·아마 모두). 이미 다른 계획에 이은 기록·아니라고 한 것은 빼고 */
    fun planMatches(plans: List<PlanEntity>, entries: List<EntryEntity>): Map<Long, EntryEntity> =
        planCandidates(plans, entries).groupBy { it.plan.id }.mapValues { (_, l) -> l.first().entry }

    /** 계획과 아직 안 이은 지출 짝 (가장 잘 맞는 계획 하나씩, 잘 맞는 순) */
    private fun planCandidates(plans: List<PlanEntity>, entries: List<EntryEntity>): List<PlanHint> {
        val linked = plans.flatMap { it.entryIds }.toSet()
        val open = plans.filter { it.open }
        if (open.isEmpty()) return emptyList()
        return entries.filter { e ->
            e.id !in linked && e.settleFor == null && e.installmentId == null &&
                (e.type == EntryType.SPEND.name || e.type == EntryType.EXCEPTION.name)
        }.mapNotNull { e ->
            val entry = runCatching { e.toEntry() }.getOrNull() ?: return@mapNotNull null
            val pairs = open.filter { !it.rejects(e.id) }.map { it to it.toPlan() }
            com.simbio.don.budget.Plans.best(pairs, entry, paid = e.amount, alreadySplit = e.share != null)?.let { (p, fit) -> PlanHint(p, e, fit) }
        }.sortedWith(compareBy({ it.fit.kind.ordinal }, { kotlin.math.abs(it.entry.epochDay - it.plan.epochDay) }))
    }

    /**
     * 확실히 맞는 지출은 계획과 저절로 잇는다 (계획 하나에 기록 하나). 이은 계획은 "자동으로 이었어요"로 보이고 풀 수 있다.
     * 알림·직접 적기·계획 저장 뒤에 부른다. 이은 수
     */
    suspend fun autoLinkPlans(today: LocalDate = LocalDate.now()): Int = locked { autoLinkPlansLocked(today) }

    private suspend fun autoLinkPlansLocked(today: LocalDate): Int {
        val plans = dao.plansNow()
        if (plans.none { it.open }) return 0
        val entries = dao.entriesBetweenNow(today.minusDays(30).toEpochDay(), today.plusDays(3).toEpochDay())
        val used = mutableSetOf<Long>()
        var n = 0
        planCandidates(plans, entries).filter { it.fit.kind == com.simbio.don.budget.PlanFitKind.STRONG }.forEach { h ->
            if (!used.add(h.plan.id)) return@forEach
            dao.savePlan(
                h.plan.copy(
                    doneEntryId = h.entry.id, doneAmount = h.entry.share ?: h.entry.amount, doneEpochDay = h.entry.epochDay, canceled = false, autoLinked = true,
                    linked = h.entry.id.toString(),
                ),
            )
            n++
        }
        return n
    }

    /** 물어볼 짝: 아마 맞는 것·엔빵 같은 것 (확실한 것은 이미 이었다) */
    fun planHints(today: LocalDate): Flow<List<PlanHint>> =
        combine(dao.plans(), dao.entriesBetween(today.minusDays(30).toEpochDay(), today.plusDays(3).toEpochDay())) { plans, entries ->
            val seen = mutableSetOf<Long>()
            planCandidates(plans, entries).filter { it.fit.kind != com.simbio.don.budget.PlanFitKind.STRONG && seen.add(it.plan.id) }
        }

    /** "맞아요": 이 지출이 그 계획. [people]이면 그만큼 나눠 낸 것으로 (내 몫만 생활비) */
    suspend fun confirmPlanHint(planId: Long, entryId: Long, people: Int? = null) = locked {
        val p = planNow(planId) ?: return@locked
        var e = dao.entryNow(entryId) ?: return@locked
        // 몇 명이서는 내가 고른 대로 (1 = 혼자 → 예전에 나눠 적은 게 있으면 풀기, 이미 받은 정산이 있으면 그대로)
        if (people != null && people > 1 && e.people != people) {
            e = e.copy(share = Splits.myShare(e.amount, people), people = people)
            dao.updateEntry(e)
        } else if (people == 1 && e.share != null && dao.allEntriesNow().none { it.settleFor == e.id }) {
            e = e.copy(share = null, people = null)
            dao.updateEntry(e)
        }
        dao.savePlan(p.copy(doneEntryId = e.id, doneAmount = e.share ?: e.amount, doneEpochDay = e.epochDay, canceled = false, autoLinked = false, linked = e.id.toString()))
        // 나눠 냈다고 했으면 이미 들어온 친구 돈을 정산으로
        autoMatchLocked(LocalDate.ofEpochDay(e.epochDay).plusDays(Splits.WINDOW_DAYS).coerceAtMost(LocalDate.now()))
    }

    /** "아니에요": 이 지출은 그 계획이 아님 (다시 묻거나 잇지 않음). 저절로 이었던 것이면 풀어 준다 */
    suspend fun rejectPlanMatch(planId: Long, entryId: Long) = locked {
        val p = planNow(planId) ?: return@locked
        val rejected = (p.rejected.split(",").filter { it.isNotBlank() } + entryId.toString()).distinct().joinToString(",")
        val rest = p.entryIds.filter { it != entryId }.mapNotNull { dao.entryNow(it) }
        dao.savePlan(
            when {
                entryId !in p.entryIds -> p.copy(rejected = rejected)
                rest.isEmpty() -> p.copy(doneEntryId = null, doneAmount = null, doneEpochDay = null, linked = "", autoLinked = false, rejected = rejected)
                // 1차·2차 중 하나만 뺀다: 남은 결제로 다시 센다
                else -> p.copy(
                    doneEntryId = rest.first().id, doneAmount = rest.sumOf { it.share ?: it.amount }, doneEpochDay = rest.maxOf { it.epochDay },
                    linked = rest.joinToString(",") { it.id.toString() }, autoLinked = false, rejected = rejected,
                )
            },
        )
    }

    /**
     * 위젯 잔디: 최근 [weeks]주 생활비를 하루 몫([dailyPlan])과 견준다.
     * 앱을 쓰기 시작한 첫 달 전은 기록이 없으니 빈칸.
     */
    suspend fun grass(today: LocalDate, weeks: Int, dailyPlan: Long): com.simbio.don.budget.Grass {
        val since = dao.cyclesNow().lastOrNull()?.let { LocalDate.ofEpochDay(it.startEpochDay) }
        val from = today.minusWeeks(weeks.toLong() + 1)
        val entries = MonthlySpend.daily(dao.entriesBetweenNow(from.toEpochDay(), today.toEpochDay())).map { it.toEntry() }
        return com.simbio.don.budget.Grasses.of(entries, today, weeks, dailyPlan, since)
    }

    /**
     * 기록 고치기. 카테고리를 바꾸면 그 가게를 기억하고,
     * [applyToSameLabel]이면 같은 가게의 다른 기록도 같이 바꾼다.
     */
    /** 기록 고치기. 알림 기록의 이름을 고쳤으면 그 앱의 가게 이름 자리를 배워 같은 앱 기록도 고친 수를 돌려준다 */
    suspend fun updateEntry(updated: EntryEntity, previous: EntryEntity, applyToSameLabel: Boolean): Int {
        val renamed = updated.label.isNotBlank() && updated.label != previous.label
        dao.updateEntry(if (renamed) updated.copy(nameUnknown = false) else updated)
        if (updated.bucket != previous.bucket) locked { learnMonthly(updated, updated.bucket) }
        // 금액을 고치면 내 몫·이은 계획도 맞춘다
        if (updated.amount != previous.amount || updated.share != previous.share) locked { syncAmountLocked(dao.entryNow(updated.id) ?: updated, recomputeShare = false) }
        // 나눠 내기를 끄면 받은 정산은 다시 수입으로
        if (updated.share == null && previous.share != null) releaseReceipts(updated.id)
        // "○○카드 결제"처럼 가게를 모르는 이름은 분류를 배우지 않는다 (그 앱 결제가 다 같은 분류가 되지 않게)
        if (updated.category != previous.category && !Category.of(updated.category).income && !(previous.nameUnknown && !renamed)) {
            learn(updated.label, Category.of(updated.category))
            if (applyToSameLabel) {
                val key = CategoryGuesser.key(updated.label)
                val same = dao.allEntriesNow().filter { it.id != updated.id && it.type != EntryType.INCOME.name && CategoryGuesser.key(it.label) == key }
                dao.updateEntries(same.map { it.copy(category = updated.category) })
            }
        }
        // 알림 기록의 통장·종류(이체·지출·수입)·받는 통장을 고쳤으면 다음 같은 알림에도 그대로 (0.43)
        runCatching { learnFromEdit(previous, dao.entryNow(updated.id) ?: updated) }
        return if (renamed) learnMerchantSpot(updated) else 0
    }

    private val INCOMING_WORDS = listOf("입금", "들어왔", "받았", "받은", "→ 내")
    private val OUTGOING_WORDS = listOf("출금", "보냈", "결제", "승인", "송금")

    /** 고친 것에서 배운 것 (사람이 읽을 한 줄) — 시험·AI 결과 표시용 */
    data class Learned(val what: String)

    /** 여러 통장·은행이 한 앱으로 오는 앱 (문자·월렛·페이·토스) — 고친 통장을 앱 전체에 잇지 않는다 */
    private fun multiAccountApp(pkg: String): Boolean =
        pkg in com.simbio.don.notify.DefaultApps.messagingPackages ||
            com.simbio.don.notify.Institutions.of(com.simbio.don.notify.InstitutionKind.PAY).any { pkg in it.packages }

    /** 이 자산 이름이 이 금융사 것인지 ("하나은행 생활비" ↔ 하나은행, "삼성증권 CMA" ↔ 삼성증권) */
    private fun accountOf(inst: com.simbio.don.notify.Institution, a: AccountEntity): Boolean {
        if (a.hidden) return false
        val t = enumOr(a.type, AccountType.ETC)
        if ((t == AccountType.CARD) != (inst.kind == com.simbio.don.notify.InstitutionKind.CARD)) return false
        return com.simbio.don.notify.Institutions.keys(inst).any { it in a.name }
    }

    /**
     * 사용자가 알림 기록을 고쳤다 → 다음 같은 알림에 반영한다.
     * - 종류를 바꿨거나(지출 ↔ 이체 ↔ 수입) 이체의 통장을 바꿨으면: 같은 앱의 같은 모양 알림은 이 답으로 (기억한 알림, 비서 답과 같은 곳)
     * - 지출·수입의 통장만 바꿨으면: 끝자리 → 그 앱을 그 통장에 잇기(한 통장만 오는 앱) → 알림에 보인 금융사 이름 → 가게 이름 글자 규칙
     */
    suspend fun learnFromEdit(before: EntryEntity, after: EntryEntity): Learned? {
        val pkg = after.packageName ?: return null
        val raw = after.rawText?.substringBefore(AskGuess.PAIR_SEP)?.takeIf { it.isNotBlank() } ?: return null
        if (after.source != EntrySource.NOTIFICATION.name || after.settleFor != null || after.installmentId != null) return null
        val typeChanged = before.type != after.type
        val moveChanged = after.type == EntryType.TRANSFER.name && (before.accountId != after.accountId || before.toAccountId != after.toAccountId)
        if (typeChanged || moveChanged) {
            val kind = when (after.type) {
                EntryType.TRANSFER.name -> AskKind.TRANSFER
                EntryType.INCOME.name -> if (after.category == Category.SALARY.name) AskKind.SALARY else AskKind.INCOME
                EntryType.REFUND.name -> AskKind.REFUND
                EntryType.FIXED.name -> AskKind.FIXED
                else -> AskKind.SPEND
            }
            val g = when (kind) {
                AskKind.TRANSFER -> AskGuess(kind, after.accountId, after.toAccountId)
                AskKind.INCOME, AskKind.SALARY -> AskGuess(kind, to = after.accountId, category = after.category)
                AskKind.SPEND, AskKind.FIXED -> AskGuess(kind, after.accountId, category = after.category)
                else -> AskGuess(kind)
            }
            val (t, x) = splitRaw(raw)
            val pattern = com.simbio.don.notify.NotifPattern.of(t, x)
            // 알림이 들어온 돈이었는지 (이체로 적힌 것은 글로 본다)
            val incoming = before.type == EntryType.INCOME.name || before.type == EntryType.REFUND.name ||
                (before.type == EntryType.TRANSFER.name && INCOMING_WORDS.any { it in raw } && OUTGOING_WORDS.none { it in raw })
            // 받는·보낸 사람: 지출·수입이면 이름, 이체면 메모에 둔 알림 이름
            val who = if (before.type == EntryType.TRANSFER.name) before.memo else before.label
            val item = ReviewItemEntity(
                packageName = pkg, action = if (incoming) RuleAction.INCOME.name else RuleAction.SPEND.name,
                amount = after.amount, label = after.label, postedAtEpochSecond = after.postedAtEpochSecond ?: 0, rawText = raw,
                reason = ReviewReason.ASK.name, pattern = pattern,
            )
            locked {
                rememberLocked(item, g.encode())
                if (kind == AskKind.TRANSFER) {
                    val side = if (item.action == RuleAction.INCOME.name) "IN" else "OUT"
                    learnMoveLocked(side, who, after.accountId, after.toAccountId, before.nameUnknown)
                }
            }
            return Learned("같은 모양 알림은 다음부터 '${kind.label}'(으)로")
        }
        val acc = after.accountId ?: return null
        if (acc == before.accountId) return null
        if (after.type == EntryType.TRANSFER.name) return null
        val accounts = dao.accountsNow()
        val chosen = accounts.firstOrNull { it.id == acc } ?: return null
        val tail = com.simbio.don.notify.AccountHints.tail(raw)
        val linkedHere = accounts.any { it.packageName == pkg && !it.hidden }
        val appInst = com.simbio.don.notify.Institutions.ofApp(pkg, dao.appRulesNow().firstOrNull { it.packageName == pkg }?.displayName)
        // 그 앱 알림이 한 통장 것만 오면(은행·증권 앱) 앱을 그 통장에 잇는다 — 다음부터 그 앱 알림은 다 그 통장
        // (그 금융사 이름의 다른 자산이 있으면 잇지 않는다 — 같은 은행 통장이 둘일 수 있어서)
        val link = !linkedHere && !multiAccountApp(pkg) &&
            (appInst == null || accountOf(appInst, chosen) || accounts.none { it.id != acc && accountOf(appInst, it) })
        chooseAccount(after.id, acc, rememberApp = link)
        if (tail != null) return Learned("끝자리 ${tail.drop(1)} 알림은 ${chosen.name}(으)로")
        if (link) return Learned("이 앱 알림은 ${chosen.name}(으)로")
        // 알림에 보인 금융사 이름이 그 통장 것이면 그 이름을 규칙으로 ("토스 알림에 하나은행 → 하나은행 생활비")
        val word = com.simbio.don.notify.Institutions.mentioned(raw).firstOrNull { inst -> accountOf(inst, chosen) && inst != appInst }
            ?.let { inst -> com.simbio.don.notify.Institutions.keys(inst).filter { it.length >= 3 && it in raw }.maxByOrNull { it.length } }
            // 아니면 그 가게 이름 (같은 곳 결제는 같은 통장)
            ?: after.label.trim().takeIf { !after.nameUnknown && it.length >= 2 && it in raw && !com.simbio.don.notify.Merchants.isGateway(it) }
            ?: return Learned("이 기록만 고쳤어요")
        addAccountWord(acc, word, pkg, fixDays = 30)
        return Learned("${appInst?.name ?: "이 앱"} 알림에 '$word'이(가) 보이면 ${chosen.name}(으)로")
    }

    /**
     * 알림 기록의 이름을 사용자가 고치면, 그 이름이 알림 글 어디에 있었는지 배워 그 앱의 다음 알림부터 같은 자리에서 찾는다.
     * 같은 앱에서 가게 이름을 몰랐거나 예전 규칙이 잘못 뽑은 기록도 그 자리로 다시 찾아 고친다 (고친 수).
     * 알림 글에 없는 이름이면 배우지 않는다.
     */
    private suspend fun learnMerchantSpot(e: EntryEntity): Int {
        val pkg = e.packageName ?: return 0
        val (title, text) = splitRaw(e.rawText ?: return 0)
        val spot = com.simbio.don.notify.MerchantExtractor.learn(title, text, e.label) ?: return 0
        val rule = dao.appRulesNow().firstOrNull { it.packageName == pkg } ?: return 0
        dao.saveAppRule(rule.copy(merchantSpot = spot.encode()))
        val learned = learned()
        val fixed = dao.allEntriesNow()
            .filter { it.id != e.id && it.packageName == pkg && it.rawText != null }
            .mapNotNull { o ->
                val (t, x) = splitRaw(o.rawText!!)
                // 사용자가 이름을 손대지 않은 기록만 (이름 모름이거나 예전 규칙이 뽑은 그대로)
                if (!o.nameUnknown && o.label != com.simbio.don.notify.MerchantExtractor.extract(t, x, rule.displayName)) return@mapNotNull null
                val name = com.simbio.don.notify.MerchantExtractor.extract(t, x, rule.displayName, spot).takeIf { it.isNotBlank() && it != o.label } ?: return@mapNotNull null
                val guess = CategoryGuesser.guess(name, learned)
                o.copy(label = name, nameUnknown = false, category = if (o.category == Category.ETC.name && guess != Category.ETC) guess.name else o.category)
            }
        dao.updateEntries(fixed)
        return fixed.size
    }

    /** 저장한 알림 글 → 제목(첫 줄)과 본문 */
    private fun splitRaw(raw: String): Pair<String, String> =
        raw.split('\n', limit = 2).let { it[0] to it.getOrElse(1) { "" } }

    suspend fun learned(): Map<String, Category> =
        dao.categoryRulesNow().associate { it.labelKey to Category.of(it.category) }

    private suspend fun learn(label: String, category: Category) =
        dao.saveCategoryRule(CategoryRuleEntity(CategoryGuesser.key(label), category.name))

    suspend fun resetLearned() = dao.clearCategoryRules()

    // ── 자동 기록 학습: 확신 없는 것만 묻고, 알려 준 만큼 배운다 ──────────────────

    /** 사용자가 확인해 줄 알림 기록 하나와 무엇을 모르는지 */
    data class AutoCheck(val entry: EntryEntity, val needsCategory: Boolean, val needsName: Boolean, val needsAccount: Boolean)

    /** 최근 알림 기록의 자동화 상태: 확인할 것들과 자동 기록률 */
    data class AutoState(val checks: List<AutoCheck>, val rate: com.simbio.don.budget.AutoRate) {
        /** 분류·가게 이름을 물어볼 것 (통장은 따로 "어느 통장이에요?"가 물어본다) */
        val toAsk: List<AutoCheck> get() = checks.filter { it.needsCategory || it.needsName }
    }

    /**
     * 알림으로 적힌 최근 [days]일 기록 중 확신 없는 것: 가게 분류를 키워드로도 못 맞췄고 알려 준 적도 없음(기타),
     * 가게 이름을 못 뽑음, 어느 통장인지 짐작만 함. 한 번 알려 주면 규칙으로 남아 다음부턴 안 묻는다.
     */
    fun autoState(days: Long = 30): Flow<AutoState> =
        kotlinx.coroutines.flow.combine(dao.entriesSince(LocalDate.now().minusDays(days).toEpochDay()), dao.categoryRules()) { all, rules ->
            val learned = rules.associate { it.labelKey to Category.of(it.category) }
            val notif = all.filter { it.source == EntrySource.NOTIFICATION.name && it.type != EntryType.TRANSFER.name && it.type != EntryType.REFUND.name }
            val checks = notif.mapNotNull { e ->
                val spend = e.type == EntryType.SPEND.name || e.type == EntryType.EXCEPTION.name
                val cat = spend && !e.nameUnknown && e.category == Category.ETC.name && CategoryGuesser.basis(e.label, learned) == CategoryGuesser.Basis.UNKNOWN
                val acct = e.acctGuess || unassigned(e)
                if (cat || e.nameUnknown || acct) AutoCheck(e, cat, e.nameUnknown, acct) else null
            }.sortedWith(compareByDescending<AutoCheck> { it.entry.epochDay }.thenByDescending { it.entry.id })
            AutoState(checks, com.simbio.don.budget.AutoRate(notif.size, checks.size))
        }

    /** "이 가게는 이 분류예요": 기록과 같은 가게의 다른 기록도 바꾸고, 가게를 기억해 다음부터 저절로 */
    suspend fun confirmCategory(entryId: Long, category: Category): Int = locked {
        val e = dao.entryNow(entryId) ?: return@locked 0
        learn(e.label, category)
        val key = CategoryGuesser.key(e.label)
        val same = dao.allEntriesNow().filter { it.type != EntryType.INCOME.name && CategoryGuesser.key(it.label) == key && it.category != category.name }
        dao.updateEntries(same.map { it.copy(category = category.name) })
        same.size
    }

    /** 가게 이름 → 분류를 배우고, 같은 가게로 적힌 기록도 그 분류로 (고친 수) — AI 대화의 규칙 제안 */
    suspend fun learnCategory(label: String, category: Category): Int = locked {
        val key = CategoryGuesser.key(label)
        require(key.isNotBlank()) { "가게 이름이 비었어요" }
        learn(label, category)
        val same = dao.allEntriesNow().filter { it.type != EntryType.INCOME.name && CategoryGuesser.key(it.label) == key && it.category != category.name }
        dao.updateEntries(same.map { it.copy(category = category.name) })
        same.size
    }

    suspend fun installmentsNow(): List<InstallmentEntity> = dao.allInstallments()

    /** 배운 가게 목록 (가게 이름 → 분류) */
    val learnedRules: Flow<List<CategoryRuleEntity>> = dao.categoryRules()

    suspend fun forgetLearned(key: String) = dao.deleteCategoryRule(key)

    /** 이 자산에 이은 알림 앱을 푼다 */
    suspend fun unlinkApp(accountId: Long) = locked {
        dao.accountsNow().firstOrNull { it.id == accountId }?.let { dao.saveAccount(it.copy(packageName = null)) }
    }

    /** 이 자산의 카드·계좌 끝자리 하나를 잊는다 */
    suspend fun forgetTail(accountId: Long, tail: String) = locked {
        dao.accountsNow().firstOrNull { it.id == accountId }?.let {
            dao.saveAccount(it.copy(tails = com.simbio.don.notify.AccountHints.encode(com.simbio.don.notify.AccountHints.parse(it.tails) - tail)))
        }
    }

    val learnedCount: Flow<Int> = dao.categoryRules().map { it.size }

    suspend fun deleteEntry(e: EntryEntity) = locked { deleteEntryLocked(e) }

    private suspend fun deleteEntryLocked(e: EntryEntity) {
        dao.deleteEntry(e)
        releaseReceipts(e.id)
        // 이 기록으로 "썼어요"였던 계획은 다시 안 쓴 계획으로 (계획 금액이 사라지지도, 두 번 세지도 않게)
        // 지운 결제는 이어 둔 예산에서 빼고 남은 결제로 다시 센다
        dao.plansNow().filter { e.id in it.entryIds }.forEach { p ->
            val rest = p.entryIds.filter { it != e.id }.mapNotNull { dao.entryNow(it) }
            dao.savePlan(
                if (rest.isEmpty()) p.copy(doneEntryId = null, doneAmount = null, doneEpochDay = null, autoLinked = false, linked = "")
                else p.copy(doneEntryId = rest.first().id, doneAmount = rest.sumOf { it.share ?: it.amount }, linked = rest.joinToString(",") { it.id.toString() }),
            )
        }
    }

    /** 지운 기록 되살리기 (같은 id로) */
    suspend fun restoreEntry(e: EntryEntity) = locked {
        dao.insertEntry(e)
        // 지울 때 풀었던 계획과 다시 견준다
        autoLinkPlansLocked(LocalDate.ofEpochDay(e.epochDay))
    }

    /** 최근 90일에서 자주 쓴 곳 */
    suspend fun quickPicks(today: LocalDate): List<QuickPick> =
        QuickPicks.from(dao.entriesBetweenNow(today.minusDays(90).toEpochDay(), today.toEpochDay()))

    /** 최근 90일에 자주 쓴 지출 분류 (입력 화면에서 앞에) */
    suspend fun frequentCategories(today: LocalDate): List<Category> =
        QuickPicks.categories(dao.entriesBetweenNow(today.minusDays(90).toEpochDay(), today.toEpochDay()))

    /** 날짜 사이의 기록 (통장 화면의 이번 달) */
    fun entriesBetweenDays(from: LocalDate, to: LocalDate): Flow<List<EntryEntity>> = dao.entriesBetween(from.toEpochDay(), to.toEpochDay())

    fun entries(cycle: PayCycle): Flow<List<EntryEntity>> =
        dao.entriesBetween(cycle.start.toEpochDay(), cycle.end.toEpochDay())

    // ── 결제 알림 ─────────────────────────────────────────────

    suspend fun watchedPackages(): Set<String> = dao.appRulesNow().filter { it.enabled }.map { it.packageName }.toSet()

    suspend fun markSeen(pkg: String, at: LocalDateTime) = dao.markSeen(SeenAppEntity(pkg, at.epochSecond()))

    suspend fun handleNotification(n: RawNotification) = locked {
        // 월급날 새벽에 온 알림이 지난달에 적히지 않게, 새 달이 됐으면 먼저 시작한다
        rollOverLocked(n.postedAt)
        val rules = dao.appRulesNow().map { it.toRule() }
        appNames = rules.associate { it.packageName to it.displayName }
        val result = NotificationParser.parse(n, rules, fxRateMap())
        val parsed = when (result) {
            is ParseResult.Payment -> result.payment
            is ParseResult.Unclassified -> result.payment
            else -> null
        }
        // 결제 예정·명세서 안내, 잔액 부족으로 실패한 알림은 돈이 안 움직였다
        if (parsed != null && com.simbio.don.notify.MoneyMoves.isNotMoney(parsed.rawText)) return@locked
        val since = n.postedAt.minus(ReviewPolicy.DUPLICATE_WINDOW).epochSecond()
        val recentEntries = dao.notificationEntriesSince(since)
        val inbox = dao.reviewItemsNow().filter { it.postedAtEpochSecond >= since }
        // 0.46: 내 분류 규칙에 맞아 종류를 정한 알림 (지출·수입·환불은 아래 보통 흐름으로 짝 찾기까지 하고 분류만 규칙대로)
        var ruled: com.simbio.don.notify.ClassifyRule? = null
        // 같은 앱이 같은 알림을 다시 올린 것 (앱을 다시 켠 뒤 갱신된 알림 등) — 이미 센 것
        if (parsed != null) {
            val at = parsed.postedAt.epochSecond()
            // 할부는 첫 달 몫만 적으므로 금액 대신 앱·시각으로 본다
            val seen = recentEntries.any {
                it.packageName == parsed.packageName && it.postedAtEpochSecond == at && (it.amount == parsed.amount || it.installmentId != null)
            } ||
                inbox.any { it.packageName == parsed.packageName && it.amount == parsed.amount && it.postedAtEpochSecond == at }
            if (seen) return@locked
            // 0.46: 내 분류 규칙이 가장 먼저 (위에서부터 처음 맞는 것) — 묻지 않고 규칙대로
            classifyRuleFor(parsed)?.let { r ->
                countClassifyHitLocked(r.id)
                if (r.action == com.simbio.don.notify.ClassifyAction.IGNORE) return@locked
                val before = dao.maxEntryId() ?: 0L
                if (applyClassifyDirectLocked(parsed, r)) {
                    parsed.balanceAfter?.let { checkBalanceLocked(parsed.packageName, it, parsed.postedAt) }
                    if ((dao.maxEntryId() ?: 0L) > before) { autoLinkPlansLocked(n.postedAt.toLocalDate()); autoMatchLocked(n.postedAt.toLocalDate()) }
                    return@locked
                }
                ruled = r
            }
            // 애매한 알림은 바로 적지 않고 비서가 짐작해서 묻는다 (설정 "물어보고 적기"), 기억한 알림은 전에 고른 대로
            if (ruled == null && askOrRememberLocked(n, parsed, result is ParseResult.Unclassified)) {
                parsed.balanceAfter?.let { checkBalanceLocked(parsed.packageName, it, parsed.postedAt) }
                return@locked
            }
            // 카드값·현금 뽑기·페이 충전·적금은 지출·수입이 아니라 내 돈끼리 옮긴 것
            val move = if (ruled == null) moveKind(parsed) else null
            if (move != null) {
                insertMove(parsed, move, recentEntries)
                parsed.balanceAfter?.let { checkBalanceLocked(parsed.packageName, it, parsed.postedAt) }
                return@locked
            }
        }
        // 내 통장끼리 옮긴 돈: 수입·지출이 아니라 이체 한 건으로 (다른 쪽 알림은 합치고, 배운 통장·짝·내 이름으로 알아본다)
        if (parsed != null && ruled == null && handleOwnMoveLocked(parsed)) {
            parsed.balanceAfter?.let { checkBalanceLocked(parsed.packageName, it, parsed.postedAt) }
            return@locked
        }
        // 할부 첫 기록은 산 금액 전체로 견준다 (다른 앱에 온 같은 결제 알림과 짝이 맞게)
        // 이 앱 알림을 이미 합친 기록은 빼고 (같은 앱이 또 알렸으면 다른 결제 — 같은 가게에서 같은 금액을 두 번 산 것)
        val recent = recentEntries.filter { e -> parsed == null || parsed.packageName !in e.mergedFrom.split(',') }.mapNotNull { e ->
            e.toParsedOrNull()?.let { p ->
                val total = e.installmentId?.let { dao.installment(it)?.total }
                (if (total != null) p.copy(amount = total) else p) to e.id
            }
        }
        // 확인함에 있는 것도 짝 찾기에 넣는다 (둘 다 확인함에 들어가 정오에 둘 다 반영되는 것을 막음)
        val pending = inbox.map { it.toParsed() to null }
        val fixed = dao.fixedExpensesNow().map { it.toFixed() }

        val owner = dao.settingsNow()?.ownerName
        val lastId = dao.maxEntryId() ?: 0L
        val forced = ruled?.let { r -> parsed?.let { classifyForced(it, r) } }
        val decision = ReviewPolicy.decide(forced?.let { ParseResult.Payment(it) } ?: result, (recent + pending).map { it.first }, fixed)
        when (val d = decision) {
            null -> Unit
            is Decision.Exchange -> insertExchange(d.payment)
            // 내 통장끼리 옮긴 돈은 위에서(handleOwnMoveLocked) 이미 이체로 적었다
            is Decision.AutoApply -> when {
                // 해외 결제가 며칠 뒤 원화 청구 금액으로 다시 오면 그 기록의 금액만 고친다
                mergeForeignBilling(d.payment) -> Unit
                !recordFixedFromPayment(d.payment) -> insertFromPayment(d.payment, EntryType.SPEND)
            }
            is Decision.Income -> run {
                dao.insertIncome(IncomeEntity(amount = d.payment.amount, postedAtEpochSecond = d.payment.postedAt.epochSecond()))
                // 다른 앱에 같은 입금이 막 잡혔으면 한 번만 적는다 (은행 알림이면 그 통장으로 확실히)
                val dupId = recent.firstOrNull { (p, _) -> ReviewPolicy.isDuplicate(d.payment, p) }?.second
                if (dupId != null) mergeDuplicateLocked(d.payment, dupId)
                val dup = dupId != null
                if (!dup && !recordIncomeFromPayment(d.payment)) {
                    val category = insertFromPayment(d.payment, EntryType.INCOME)
                    // 월급이 들어오면 이번 달 월급을 맞추고, 월급날 전에 들어왔으면 그날부터 새 달
                    if (category == Category.SALARY) {
                        adjustSalaryLocked(d.payment.amount, d.payment.postedAt.toLocalDate())
                        rollOverLocked(d.payment.postedAt)
                    }
                }
            }
            is Decision.NeedsReview -> if (d.reason == ReviewReason.LOOKS_LIKE_FIXED_EXPENSE && recordFixedFromPayment(d.payment)) {
                Unit
            } else if (d.reason == ReviewReason.POSSIBLE_DUPLICATE && d.related?.let { rel -> recent.firstOrNull { it.first == rel }?.second }?.let { mergeDuplicateLocked(d.payment, it) } == true) {
                // 같은 돈을 두 앱이 알림: 한 건으로 두고 더 확실한 통장을 따랐다
                d.payment.balanceAfter?.let { checkBalanceLocked(d.payment.packageName, it, d.payment.postedAt) }
            } else if (d.reason == ReviewReason.REFUND && refundOriginalLocked(d.payment) != null) {
                // 같은 금액의 원래 결제가 있는 승인취소: 그 결제의 통장·분류로 바로 환불
                insertRefund(d.payment)
            } else dao.insertReview(
                ReviewItemEntity(
                    packageName = d.payment.packageName,
                    action = d.payment.action.name,
                    amount = d.payment.amount,
                    label = d.payment.label,
                    postedAtEpochSecond = d.payment.postedAt.epochSecond(),
                    rawText = d.payment.rawText.take(300),
                    reason = d.reason.name,
                    relatedEntryId = d.related?.let { rel -> recent.firstOrNull { it.first == rel }?.second },
                ),
            )
        }
        // 내 분류 규칙의 분류·이름·통장을 방금 적은(합친) 기록에
        if (ruled != null && forced != null) adjustClassifiedLocked(ruled!!, forced, lastId)
        // 알림에 온 잔액과 앱 잔액 견주기 (확인함으로 간 것은 아직 안 센 것이라 빼고)
        if (parsed?.balanceAfter != null && decision != null && decision !is Decision.NeedsReview) {
            checkBalanceLocked(parsed.packageName, parsed.balanceAfter!!, parsed.postedAt)
        }
        // 새로 적은 지출이 계획과 맞으면 잇는다 (계획과 실제가 둘 다 세이지 않게)
        if ((dao.maxEntryId() ?: 0L) > lastId) {
            autoLinkPlansLocked(n.postedAt.toLocalDate())
            // 친구가 보낸 내 몫·내가 보낸 보낼 돈이 딱 맞으면 정산으로 (수입·지출로 두 번 세지 않게)
            autoMatchLocked(n.postedAt.toLocalDate())
        }
    }

    // ── 내 돈끼리 옮기기 (카드값·현금·충전·적금) ─────────────────

    private suspend fun moveKind(p: ParsedPayment): com.simbio.don.notify.MoveKind? {
        com.simbio.don.notify.MoneyMoves.kind(p.rawText + " " + p.label, p.action)?.let { return it }
        // 통장에서 "출금 · 신한카드"처럼 카드사로 나가면 카드값
        if (p.action == RuleAction.SPEND && com.simbio.don.notify.MoneyMoves.isCardBillFromBank(p.rawText)) {
            val mine = dao.accountsNow().firstOrNull { it.packageName == p.packageName && !it.hidden }
            if (mine != null && enumOr(mine.type, AccountType.ETC) == AccountType.BANK) return com.simbio.don.notify.MoveKind.CARD_BILL
        }
        return null
    }

    /** 카드값·현금·충전·저축이 어느 자산에서 어느 자산으로 가는지 (기록하지 않고 짐작만) */
    private suspend fun moveEnds(p: ParsedPayment, kind: com.simbio.don.notify.MoveKind): Pair<Long?, Long?> {
        val accounts = dao.accountsNow().filter { !it.hidden }
        val mine = AccountWords.match(accounts, p.rawText.ifBlank { p.label }, p.packageName) ?: accounts.firstOrNull { it.packageName == p.packageName }
        val mineType = mine?.let { enumOr(it.type, AccountType.ETC) }
        val text = p.rawText + " " + p.label
        val main = mainAccount()
        fun typed(vararg t: AccountType) = accounts.filter { enumOr(it.type, AccountType.ETC) in t }
        fun named(l: List<AccountEntity>) = l.firstOrNull { it.name.length >= 2 && it.name in text }
        fun pick(l: List<AccountEntity>) = (named(l) ?: l.singleOrNull())?.id
        val spendable = mine?.takeIf { mineType != null && !mineType.grows && mineType != AccountType.CARD }?.id
        return when (kind) {
            com.simbio.don.notify.MoveKind.CARD_BILL ->
                if (mineType == AccountType.CARD) main to mine.id else (spendable ?: main) to pick(typed(AccountType.CARD))
            com.simbio.don.notify.MoveKind.CASH -> (spendable ?: main) to pick(typed(AccountType.CASH))
            com.simbio.don.notify.MoveKind.CHARGE ->
                // 페이 앱이 보낸 "충전 완료"면 그 앱으로 들어온 것, 통장이 보낸 거면 이름이 맞는 페이로 나간 것
                if (mine != null && mineType != AccountType.BANK) main to mine.id else (spendable ?: main) to named(typed(AccountType.ETC, AccountType.CASH))?.id
            com.simbio.don.notify.MoveKind.SAVINGS -> (spendable ?: main) to (mine?.takeIf { mineType?.grows == true }?.id ?: pick(typed(AccountType.SAVINGS, AccountType.INVEST)))
            com.simbio.don.notify.MoveKind.SAVINGS_OUT -> (mine?.takeIf { mineType?.grows == true }?.id ?: pick(typed(AccountType.SAVINGS, AccountType.INVEST))) to (spendable ?: main)
        }
    }

    private suspend fun insertMove(p: ParsedPayment, kind: com.simbio.don.notify.MoveKind, recent: List<EntryEntity>) {
        val (from, to) = moveEnds(p, kind)
        val toId = to.takeIf { it != from }
        // 같은 돈을 다른 앱(카드 앱·통장 앱)이 또 알렸으면 빈 쪽만 채운다
        val twin = recent.firstOrNull { it.type == EntryType.TRANSFER.name && it.amount == p.amount && it.packageName != p.packageName && it.label == moveLabel(kind) }
        if (twin != null) {
            dao.updateEntry(twin.copy(accountId = twin.accountId ?: from, toAccountId = twin.toAccountId ?: toId))
            return
        }
        dao.insertEntry(
            EntryEntity(
                epochDay = p.postedAt.toLocalDate().toEpochDay(),
                amount = p.amount,
                label = moveLabel(kind),
                type = EntryType.TRANSFER.name,
                source = EntrySource.NOTIFICATION.name,
                packageName = p.packageName,
                postedAtEpochSecond = p.postedAt.epochSecond(),
                category = Category.ETC.name,
                memo = p.label.takeIf { it.isNotBlank() }.orEmpty(),
                accountId = from,
                toAccountId = toId,
                minuteOfDay = p.postedAt.hour * 60 + p.postedAt.minute,
                rawText = p.rawText.take(300).ifBlank { null },
            ),
        )
    }

    private fun moveLabel(kind: com.simbio.don.notify.MoveKind) = when (kind) {
        com.simbio.don.notify.MoveKind.CARD_BILL -> "카드값"
        com.simbio.don.notify.MoveKind.CASH -> "현금 뽑기"
        com.simbio.don.notify.MoveKind.CHARGE -> "충전"
        com.simbio.don.notify.MoveKind.SAVINGS -> "저축 넣기"
        com.simbio.don.notify.MoveKind.SAVINGS_OUT -> "저축 찾기"
    }

    private val MASKED = Regex("""\*{2,}""")

    // ── 정산 짝 저절로 잇기 ─────────────────────────────────────

    /** 정산 짝 다시 보기 (나눠 냈다고 고친 뒤 등) */
    suspend fun autoMatch(today: LocalDate = LocalDate.now()) = locked { autoMatchLocked(today) }

    /**
     * 금액이 딱 맞는 정산만 저절로 잇는다: 들어온 돈이 한 사람 몫·남은 받을 돈 전부와 같으면 정산으로(수입 아님),
     * 나간 송금이 보낼 돈과 같으면 보낸 것으로(지출 두 번 아님). 확인 전까지 정산 화면에 "저절로 이었어요"로 보이고 되돌릴 수 있다.
     */
    private suspend fun autoMatchLocked(today: LocalDate) {
        val from = today.minusDays(Splits.WINDOW_DAYS * 2).toEpochDay()
        repeat(30) {
            val entries = dao.entriesBetweenNow(from, today.plusDays(1).toEpochDay())
            val hint = Splits.book(entries).hints.firstOrNull { it.isExact() } ?: return
            when (hint) {
                is SplitHint.Received -> dao.updateEntry(
                    hint.income.copy(
                        type = EntryType.TRANSFER.name, toAccountId = hint.income.accountId, accountId = null,
                        settleFor = hint.target.entry.id, sentOut = false, linkState = 1,
                    ),
                )
                is SplitHint.Sent -> dao.updateEntry(
                    hint.out.copy(type = EntryType.TRANSFER.name, settleFor = hint.target.id, sentOut = false, linkState = 1),
                )
            }
        }
    }

    /**
     * 기록 금액이 바뀐 뒤(환율·원화 청구·직접 고침): 몇 명이서 나눈 거면 내 몫을 다시, 내 몫이 낸 돈보다 크면 줄이고,
     * 이 기록으로 "썼어요"인 계획의 쓴 돈도 맞춘다.
     */
    private suspend fun syncAmountLocked(e0: EntryEntity, recomputeShare: Boolean = true) {
        val n = e0.people
        val e = when {
            recomputeShare && e0.share != null && n != null && n > 1 -> e0.copy(share = Splits.myShare(e0.amount, n))
            e0.share != null && e0.share > e0.amount -> e0.copy(share = e0.amount)
            else -> e0
        }
        dao.updateEntry(e)
        dao.plansNow().filter { e.id in it.entryIds }.forEach { p -> dao.savePlan(p.copy(doneAmount = p.entryIds.mapNotNull { id -> if (id == e.id) e else dao.entryNow(id) }.sumOf { it.share ?: it.amount })) }
    }

    // ── 누구 돈이에요? (들어온 돈이 정말 수입인지) ───────────────────

    /** 들어온 돈의 정체 */
    enum class IncomeKind {
        /** 나눠 낸 것의 정산 */
        SETTLE,

        /** 내 다른 통장에서 옮긴 돈 */
        SELF,

        /** 친구가 맡긴 돈 (대신 내 줄 돈) — 내 수입이 아님 */
        HELD,

        /** 수입 맞아요 (다시 안 묻기) */
        INCOME,
    }

    /** 최근 2주 알림으로 들어온 돈 중 아직 정체를 안 정한 것 (월급·반복 수입·정산·확인한 것은 빼고) */
    fun incomeQuestions(today: LocalDate = LocalDate.now()): Flow<List<EntryEntity>> =
        dao.entriesBetween(today.minusDays(14).toEpochDay(), today.plusDays(1).toEpochDay()).map { l ->
            l.filter { e ->
                e.type == EntryType.INCOME.name && e.source == EntrySource.NOTIFICATION.name && e.settleFor == null &&
                    e.incomeId == null && e.linkState == 0 && e.category != Category.SALARY.name && e.amount >= 5_000
            }.sortedByDescending { it.postedAtEpochSecond ?: it.epochDay }
        }

    /**
     * 들어온 돈의 정체를 정한다. 내 돈 옮김이면 이체로 (보낸 사람이 사람 이름이고 내 이름을 아직 안 정했으면 그 이름을 내 이름으로 —
     * 다음부터 그 이름에서 온 돈은 저절로 이체), 맡은 돈이면 수입이 아닌 이체로, 정산이면 [targetId]의 정산으로.
     */
    suspend fun explainIncome(entryId: Long, kind: IncomeKind, targetId: Long? = null) = locked {
        val e = dao.entryNow(entryId) ?: return@locked
        when (kind) {
            IncomeKind.SETTLE -> {
                val t = targetId?.let { dao.entryNow(it) } ?: return@locked
                dao.updateEntry(e.copy(type = EntryType.TRANSFER.name, toAccountId = e.accountId, accountId = null, settleFor = t.id, sentOut = false, linkState = 0))
            }
            IncomeKind.SELF -> {
                val who = e.label.trim().removeSuffix("님")
                val s = dao.settingsNow()
                val names = com.simbio.don.notify.SelfTransfer.names(s?.ownerName)
                if (s != null && who !in names && com.simbio.don.notify.SelfTransfer.PERSON.matches(who) && '*' !in who) {
                    dao.saveSettings(s.copy(ownerName = (names + who).joinToString(", ")))
                }
                // 내 다른 통장에서 나간 같은 돈이 지출로 적혀 있으면 그쪽이 보낸 통장 (지출 기록은 지워 두 번 세지 않는다)
                val out = dao.entriesBetweenNow(e.epochDay - MOVE_ABSORB_DAYS, e.epochDay + MOVE_ABSORB_DAYS).filter { o ->
                    o.type == EntryType.SPEND.name && o.sentOut && o.amount == e.amount && o.moveState == 0 && o.settleFor == null &&
                        o.accountId != null && o.accountId != e.accountId
                }.minByOrNull { kotlin.math.abs(it.epochDay - e.epochDay) }
                out?.let { dao.deleteEntry(it) }
                dao.updateEntry(
                    e.copy(
                        type = EntryType.TRANSFER.name, label = SELF_TRANSFER_LABEL, memo = listOf(e.label, e.memo).filter { it.isNotBlank() }.joinToString(" · "),
                        category = Category.ETC.name, toAccountId = e.accountId, accountId = out?.accountId, linkState = 0,
                        // 보낸 통장 알림이 나중에 오면 합친다
                        moveState = if (out != null) 3 else 4,
                    ),
                )
                learnMoveLocked("IN", e.label, out?.accountId, e.accountId, e.nameUnknown)
                out?.let { learnMoveLocked("OUT", it.label, it.accountId, e.accountId, it.nameUnknown) }
            }
            IncomeKind.HELD -> dao.updateEntry(
                e.copy(
                    type = EntryType.TRANSFER.name, label = HELD_LABEL, memo = listOf(e.label, e.memo).filter { it.isNotBlank() }.joinToString(" · "),
                    category = Category.ETC.name, toAccountId = e.accountId, accountId = null, linkState = 0,
                ),
            )
            IncomeKind.INCOME -> dao.updateEntry(e.copy(linkState = 2))
        }
    }

    /**
     * 앱을 열 때 최근 알림 기록 정리: 거래 뒤 잔액을 금액으로 잘못 적은 것 고치기(고친 뒤 다른 앱이 같은 돈을 적었으면 하나만),
     * 가린 계좌번호("240-******-88507")를 이름으로 적은 것 다시 찾기, 정산 짝 다시 보기.
     */
    suspend fun tidyUp(today: LocalDate = LocalDate.now()) = locked {
        migrateAlignEntriesLocked()
        // 주유소처럼 한 달 예산에서 쓰는 곳 (아직 예산을 안 고른 최근 기록)
        applyMonthlyPlaces(today)
        // 예전에 지출+수입이나 반쪽 두 개로 남은 내 통장끼리 이체를 한 건으로
        fixOwnMovesLocked(today)
        val recent = dao.entriesBetweenNow(today.minusDays(60).toEpochDay(), today.plusDays(1).toEpochDay())
        val rules = dao.appRulesNow().associateBy { it.packageName }
        val fixed = mutableListOf<EntryEntity>()
        recent.filter { it.source == EntrySource.NOTIFICATION.name && it.rawText != null }.forEach { e ->
            val raw = e.rawText!!
            var u = e
            val body = raw.replace('\n', ' ')
            val bal = NotificationParser.extractBalance(body)
            val amt = NotificationParser.extractAmount(body)
            if (bal != null && e.amount == bal && amt != null && amt != bal && e.fxText == null && e.installmentId == null && e.share == null) {
                u = u.copy(amount = amt)
            }
            if (MASKED.containsMatchIn(e.label)) {
                val r = rules[e.packageName]
                val (t, x) = splitRaw(raw)
                val name = com.simbio.don.notify.MerchantExtractor.extract(t, x, r?.displayName.orEmpty(), com.simbio.don.notify.MerchantSpot.decode(r?.merchantSpot))
                val action = if (e.type == EntryType.INCOME.name) RuleAction.INCOME else RuleAction.SPEND
                u = u.copy(label = name.ifBlank { NotificationParser.fallbackLabel(r?.displayName.orEmpty(), action) }.take(40), nameUnknown = name.isBlank())
            }
            if (u != e) {
                dao.updateEntry(u)
                if (u.amount != e.amount) fixed += u
            }
        }
        // 금액을 고쳤더니 다른 앱이 이미 적은 같은 돈이면 (같은 종류·같은 금액·5분 안) 고친 쪽을 지운다
        fixed.forEach { u ->
            val at = u.postedAtEpochSecond ?: return@forEach
            val twin = recent.any { o ->
                o.id != u.id && o.packageName != u.packageName && o.type == u.type && o.amount == u.amount &&
                    kotlin.math.abs((o.postedAtEpochSecond ?: Long.MIN_VALUE / 2) - at) <= 300
            }
            if (twin) dao.deleteEntry(u)
        }
        fixCardSpendsLocked(recent)
        autoMatchLocked(today)
    }

    /**
     * 신용카드 결제가 통장에 적혀 통장 잔액이 줄어 있던 것 고치기: 알림으로 적힌 결제 중 신용카드인데
     * 은행·현금 자산에 들어간 것을 카드 자산으로 옮긴다.
     */
    private suspend fun fixCardSpendsLocked(recent: List<EntryEntity>) {
        val accounts = dao.accountsNow().associateBy { it.id }
        recent.filter {
            it.source == EntrySource.NOTIFICATION.name && it.accountId != null && it.installmentId == null &&
                (it.type == EntryType.SPEND.name || it.type == EntryType.REFUND.name)
        }.forEach { e ->
            val a = accounts[e.accountId] ?: return@forEach
            if (a.type != AccountType.BANK.name && a.type != AccountType.CASH.name) return@forEach
            val card = com.simbio.don.notify.CreditCards.company(e.packageName, e.rawText ?: "") ?: return@forEach
            dao.updateEntry(e.copy(accountId = cardAccount(card, e.packageName), acctGuess = false))
        }
    }

    /** 저절로 이은 짝이 맞아요 */
    suspend fun confirmAutoLink(entryId: Long) = locked {
        dao.entryNow(entryId)?.let { dao.updateEntry(it.copy(linkState = 0)) }
    }

    // ── 해외 결제·환전 ─────────────────────────────────────────

    /** 받아 둔 환율 (통화 → 1단위에 원) */
    suspend fun fxRateMap(): Map<String, Double> = dao.fxRatesNow().associate { it.currency to it.rate }

    val fxRates: Flow<List<FxRateEntity>> = dao.fxRates()

    /**
     * 환전: 지출이 아니라 이체 (원화를 외화로 사면 그 앱 자산에서 나감, 팔면 들어옴). 원화·외화가 같이 오면 환율을 배운다.
     */
    private suspend fun insertExchange(p: ParsedPayment) {
        val f = p.foreign
        val won = NotificationParser.extractAmount(p.rawText)
        if (f != null && won != null) {
            com.simbio.don.notify.Currencies.rateOf(won, f)
                ?.takeIf { com.simbio.don.notify.Currencies.plausible(f.currency, it) }
                ?.let { saveFxRateLocked(f.currency, it, FX_EXCHANGE, p.postedAt.toLocalDate()) }
        }
        val sell = listOf("원화로", "팔았", "매도", "외화 판매").any { it in p.rawText }
        val account = accountFor(p.packageName)
        dao.insertEntry(
            EntryEntity(
                epochDay = p.postedAt.toLocalDate().toEpochDay(),
                amount = p.amount,
                label = p.label,
                type = EntryType.TRANSFER.name,
                source = EntrySource.NOTIFICATION.name,
                packageName = p.packageName,
                postedAtEpochSecond = p.postedAt.epochSecond(),
                category = Category.ETC.name,
                accountId = if (sell) null else account,
                toAccountId = if (sell) account else null,
                minuteOfDay = p.postedAt.hour * 60 + p.postedAt.minute,
                rawText = p.rawText.take(300).ifBlank { null },
                fxText = f?.text(),
                fxGuess = p.rateGuess,
            ),
        )
    }

    /** 이 앱으로 최근 [currency]를 산 적이 있으면 (외화 지갑에서 낸 결제) */
    private suspend fun boughtForeign(pkg: String, currency: String, at: LocalDate): Boolean =
        dao.entriesBetweenNow(at.minusDays(90).toEpochDay(), at.toEpochDay()).any {
            it.packageName == pkg && it.type == EntryType.TRANSFER.name && it.fxText?.startsWith("$currency ") == true
        }

    /**
     * 해외 결제의 원화 청구 알림: 같은 앱에서 일주일 안에 외화로 적은 기록이 이름이 겹치고 금액이 ±15% 안이면
     * 새로 적지 않고 그 기록의 금액을 청구 금액으로 고친다.
     */
    private suspend fun mergeForeignBilling(p: ParsedPayment): Boolean {
        if (p.foreign != null) return false
        val date = p.postedAt.toLocalDate()
        val key = CategoryGuesser.key(p.label)
        if (key.length < 2) return false
        val target = dao.entriesBetweenNow(date.minusDays(7).toEpochDay(), date.toEpochDay()).firstOrNull { e ->
            e.packageName == p.packageName && e.fxText != null && e.type == EntryType.SPEND.name &&
                CategoryGuesser.key(e.label).let { it.isNotEmpty() && (it in key || key in it) } &&
                kotlin.math.abs(e.amount - p.amount) * 100 <= p.amount * 15
        } ?: return false
        syncAmountLocked(target.copy(amount = p.amount, fxGuess = false))
        return true
    }

    /** 환율 저장. 직접 정한 환율과 2주 안의 내 환전 환율은 공개 환율이 덮지 않는다. 어림으로 바꿨던 기록은 이 환율로 다시 */
    suspend fun saveFxRate(currency: String, rate: Double, source: String, today: LocalDate = LocalDate.now()) =
        locked { saveFxRateLocked(currency, rate, source, today) }

    private suspend fun saveFxRateLocked(currency: String, rate: Double, source: String, today: LocalDate) {
        if (rate <= 0) return
        val old = dao.fxRatesNow().firstOrNull { it.currency == currency }
        if (source == FX_PUBLIC && old != null &&
            (old.source == FX_MANUAL || (old.source == FX_EXCHANGE && today.toEpochDay() - old.epochDay <= 14))
        ) return
        dao.saveFxRate(FxRateEntity(currency, rate, today.toEpochDay(), source))
        val guessed = dao.allEntriesNow().filter { it.fxGuess && it.fxText?.startsWith("$currency ") == true }
        guessed.mapNotNull { e ->
            com.simbio.don.notify.Currencies.find(e.fxText!!)?.let { f -> e.copy(amount = f.toWon(rate), fxGuess = false) }
        }.forEach { syncAmountLocked(it) }
    }

    /** 공개 환율을 받아야 할 때: 어림으로 바꾼 기록이 있거나, 최근 해외 결제가 있는데 오늘 안 받았을 때 */
    suspend fun needsFxRefresh(today: LocalDate): Set<String> {
        val recent = dao.entriesBetweenNow(today.minusDays(30).toEpochDay(), today.toEpochDay()).filter { it.fxText != null }
        val rates = dao.fxRatesNow().associateBy { it.currency }
        return recent.mapNotNull { e -> e.fxText?.substringBefore(' ') }.filter { c ->
            recent.any { it.fxGuess && it.fxText?.startsWith("$c ") == true } || (rates[c]?.epochDay ?: 0) < today.toEpochDay()
        }.toSet()
    }

    // ── 앱 안 캘린더 ──────────────────────────────────────────

    val appEvents: Flow<List<AppEventEntity>> = dao.appEvents()

    suspend fun appEventsNow(): List<AppEventEntity> = dao.appEventsNow()

    /** 앱 안 캘린더 일정 저장 → 일정 id (음수, 계획과 이을 때 쓰는 것) */
    suspend fun saveAppEvent(entityId: Long?, d: com.simbio.don.app.calendar.EventDraft): Long {
        val e = com.simbio.don.app.calendar.LocalCalendar.entity(entityId ?: 0, d)
        val id = dao.saveAppEvent(e).takeIf { it > 0 } ?: entityId ?: 0
        return com.simbio.don.app.calendar.LocalCalendar.eventId(id)
    }

    suspend fun deleteAppEvent(entityId: Long) = dao.deleteAppEvent(entityId)

    /** 일정을 지우면 아직 안 쓴 그 일정 예산도 지운다 (쓴 기록과 견준 것은 남김) */
    suspend fun deletePlansOfEvent(eventId: Long) {
        dao.plansNow().filter { it.eventId == eventId && it.open }.forEach { dao.deletePlan(it.id) }
    }

    /** 일정이 다른 캘린더로 옮겨 가면 (앱 안 → 구글) 그 일정에 이은 계획도 새 일정 id로 */
    suspend fun repointPlans(from: Long, to: Long) {
        if (from == to) return
        dao.plansNow().filter { it.eventId == from }.forEach { dao.savePlan(it.copy(eventId = to)) }
    }

    /** 일정 날을 옮기면 그 일정의 안 쓴 예산도 같은 날로 */
    suspend fun movePlansOfEvent(eventId: Long, from: LocalDate, to: LocalDate) {
        if (from == to) return
        dao.plansNow().filter { it.eventId == eventId && it.open && it.epochDay == from.toEpochDay() }
            .forEach { dao.savePlan(it.copy(epochDay = to.toEpochDay())) }
    }

    fun entriesIn(from: LocalDate, to: LocalDate): Flow<List<EntryEntity>> = dao.entriesBetween(from.toEpochDay(), to.toEpochDay())

    // ── 실제 잔액과 맞추기 ─────────────────────────────────────

    val balanceGaps: Flow<List<BalanceGapEntity>> = dao.balanceGaps()

    /** 알림의 잔액 [real]과 그 앱 자산(통장·현금)의 앱 잔액이 다르면 남겨 둔다 (같으면 지움) */
    private suspend fun checkBalanceLocked(pkg: String, real: Long, at: LocalDateTime) {
        val account = balanceAccountOf(pkg, dao.accountsNow()) ?: return
        checkBalanceOfLocked(account, real, at)
    }

    /** 잔액을 견줄 수 있는 자산 (통장·현금) */
    private fun balanceLike(a: AccountEntity): Boolean =
        !a.hidden && enumOr(a.type, AccountType.ETC).let { t -> t == AccountType.BANK || t == AccountType.CASH }

    /** 알림 앱 [pkg]의 잔액이 어느 자산 것인지 (앱과 이은 통장 → 그 금융사 이름의 통장) */
    private fun balanceAccountOf(pkg: String, all: List<AccountEntity>): AccountEntity? =
        all.firstOrNull { it.packageName == pkg && balanceLike(it) } ?: institutionAccount(appInstitution(pkg), all.filter { balanceLike(it) })

    /** 알림의 잔액 [real]과 자산 [account]의 앱 잔액 견주기 (다르면 남기고, 같으면 지움) */
    private suspend fun checkBalanceOfLocked(account: AccountEntity, real: Long, at: LocalDateTime) {
        // 늦게 읽은 옛 알림이면 그 뒤 기록까지 센 잔액과 견주게 되니 건너뛴다
        val sec = at.epochSecond()
        val later = dao.entriesBetweenNow(at.toLocalDate().toEpochDay(), Long.MAX_VALUE / 2).any { e ->
            (e.accountId == account.id || e.toAccountId == account.id) &&
                ((e.postedAtEpochSecond ?: Long.MIN_VALUE) > sec || (e.postedAtEpochSecond == null && e.epochDay > at.toLocalDate().toEpochDay()))
        }
        if (later) return
        val app = balanceOf(account, at.toLocalDate())
        if (app == real) dao.deleteBalanceGap(account.id) else dao.saveBalanceGap(BalanceGapEntity(account.id, real, app, sec))
    }

    private suspend fun balanceOf(a: AccountEntity, upTo: LocalDate = LocalDate.now()): Long =
        AccountBalances.compute(listOf(a), dao.allEntriesNow(), dao.assetChecksNow().filter { it.accountId == a.id }, upTo).single().balance

    /** 실제 잔액과 다른 만큼을 어떻게 볼지 */
    enum class BalanceFix {
        /** 빠진 지출 (생활비에 들어감) */
        MISSING_SPEND,

        /** 빠진 입금 (수입) */
        MISSING_INCOME,

        /** 지출을 더 셌음 (생활비에서 뺌) */
        OVERCOUNTED,

        /** 잔액만 맞춤 (기록·생활비는 그대로) */
        BALANCE_ONLY,

        /** 잔액을 맞추고 이번 달 남은 생활비도 통장 기준으로 맞춤 (차이만큼 "생활비 맞춤" 기록) */
        ALIGN_LIVING,
    }

    /**
     * 자산 [accountId]의 잔액을 실제와 맞춘다. [diff] = 실제 − 앱 (음수면 실제가 적음).
     * 빠진 지출·입금·더 센 지출은 오늘 날짜 기록으로 남겨 생활비도 맞고, 잔액만 맞추면 처음 잔액을 옮긴다.
     */
    suspend fun fixBalance(accountId: Long, diff: Long, how: BalanceFix, today: LocalDate = LocalDate.now()) {
        val a = dao.accountsNow().firstOrNull { it.id == accountId } ?: return
        if (diff != 0L) when (how) {
            BalanceFix.MISSING_SPEND -> addManual(today, kotlin.math.abs(diff), "빠진 지출 (잔액 맞춤)", EntryType.SPEND, Category.ETC, "실제 잔액과 맞춘 차이", accountId)
            BalanceFix.MISSING_INCOME -> addManual(today, kotlin.math.abs(diff), "빠진 입금 (잔액 맞춤)", EntryType.INCOME, Category.OTHER_INCOME, "실제 잔액과 맞춘 차이", accountId)
            BalanceFix.OVERCOUNTED -> addManual(today, kotlin.math.abs(diff), "더 센 지출 (잔액 맞춤)", EntryType.REFUND, Category.ETC, "실제 잔액과 맞춘 차이", accountId)
            BalanceFix.BALANCE_ONLY -> saveAccount(a, balanceOf(a, today) + diff, today)
            BalanceFix.ALIGN_LIVING -> saveAccount(a, balanceOf(a, today) + diff, today)
        }
        if (how == BalanceFix.ALIGN_LIVING) alignLivingToBank(LocalDateTime.of(today, java.time.LocalTime.now()))
        dao.deleteBalanceGap(accountId)
    }

    /**
     * 이번 달 남은 생활비를 생활비 통장 기준으로 맞춘다: 통장 잔액(+현금·페이 − 생활비로 쓴 카드값 + 받을 돈 − 보낼 돈 − 통장 없는 지출)과
     * 남은 생활비의 차이만큼 **이번 달 생활비를 고친다** (쓴 돈·환불로 적지 않는다 — 그러면 이번 주 남은 돈만 갑자기 커지거나 작아졌다).
     * 고친 만큼은 오늘부터 남은 날에 다시 나뉜다. 통장 잔액은 그대로. 맞춘 금액 (+면 생활비가 늘었다, 0이면 이미 맞음)을 돌려준다.
     */
    suspend fun alignLivingToBank(now: LocalDateTime = LocalDateTime.now()): Long {
        val h = home(flowOf(now)).first() ?: return 0
        val book = splitBookNow(today = now.toLocalDate())
        val unassigned = unassignedEntries.first().filter { it.type != EntryType.INCOME.name && it.type != EntryType.REFUND.name }.sumOf { it.amount }
        val gap = LivingGap.of(h.accounts, book, unassigned, h.plan.disposable - h.monthLiving, h.entries, h.today) ?: return 0
        val rest = gap.rest
        if (rest == 0L) return 0
        locked { adjustBudgetLocked(rest) }
        return rest
    }

    /** 이번 달 생활비를 [diff]만큼 늘리거나 줄인다 (남은 날에 다시 나뉜다) */
    suspend fun adjustBudget(diff: Long) = locked { adjustBudgetLocked(diff) }

    private suspend fun adjustBudgetLocked(diff: Long) {
        val c = dao.latestCycleNow() ?: return
        dao.saveCycle(c.copy(budgetAdjust = c.budgetAdjust + diff))
    }

    /**
     * 이번 달 생활비를 [amount]로 정한다 (월급·고정비·저축은 그대로 두고 생활비만): 지금 생활비와의 차이를 조정으로 남긴다.
     */
    suspend fun setMonthBudget(amount: Long, now: LocalDateTime = LocalDateTime.now()) {
        val h = home(flowOf(now)).first() ?: return
        val diff = amount.coerceAtLeast(0) - h.plan.disposable
        if (diff != 0L) adjustBudget(diff)
    }

    /** 0.30까지 "생활비 맞춤" 기록(환불·지출)으로 남긴 것을 이번 달 생활비 조정으로 바꾼다 (통장 잔액은 그대로) */
    private suspend fun migrateAlignEntriesLocked() {
        val s = dao.settingsNow() ?: return
        val c = dao.latestCycleNow() ?: return
        val cycle = c.toPayCycle(s.payDay)
        val old = dao.entriesBetweenNow(cycle.start.toEpochDay(), cycle.end.toEpochDay()).filter { it.label == ALIGN_LABEL }
        if (old.isEmpty()) return
        var diff = 0L
        old.forEach { e ->
            diff += if (e.type == EntryType.REFUND.name) e.amount else -e.amount
            val a = e.accountId?.let { id -> dao.accountsNow().firstOrNull { it.id == id } }
            val before = a?.let { balanceOf(it) }
            dao.deleteEntry(e)
            if (a != null && before != null) saveAccount(a, before)
        }
        dao.saveCycle(c.copy(budgetAdjust = c.budgetAdjust + diff))
    }

    suspend fun dismissBalanceGap(accountId: Long) = dao.deleteBalanceGap(accountId)

    /** 잔액 맞추기로 남긴 기록 (빠진 지출·입금·더 센 지출) */
    val balanceFixEntries: Flow<List<EntryEntity>> = dao.entriesLabeled(FIX_LABELS.toList())

    /**
     * 잔액 맞춤 기록을 생활비에서 뺀다 (잔액은 그대로): 이미 적힌 지출이 통장에 안 들어가 생긴 차이를
     * "빠진 지출"로 넣어 지출이 두 번 세였을 때. 기록을 지우고 그 자산의 처음 잔액을 옮겨 잔액을 지킨다.
     */
    suspend fun keepBalanceDropFix(entryId: Long) {
        val e = dao.entryNow(entryId) ?: return
        val a = e.accountId?.let { id -> dao.accountsNow().firstOrNull { it.id == id } }
        val before = a?.let { balanceOf(it) }
        dao.deleteEntry(e)
        if (a != null && before != null) saveAccount(a, before)
    }

    /** 자산의 지금 앱 잔액 */
    suspend fun balanceNow(accountId: Long): Long? = dao.accountsNow().firstOrNull { it.id == accountId }?.let { balanceOf(it) }

    // ── 물어보고 적기 (비서) ──────────────────────────────────

    /** 묻는 알림인가: 입금·송금·이체·저축·카드값·현금·충전, 어떤 말에도 안 걸린 것. 카드 결제처럼 분명한 건 아니다 */
    private suspend fun askable(p: ParsedPayment, unclassified: Boolean): Boolean {
        if (unclassified || moveKind(p) != null) return true
        val income = p.action == RuleAction.INCOME
        if (!income && !SelfTransfer.isSendOut(p)) return false
        // 분명한 것은 묻지 않고 적는다: 내 이름이 보이는 입금(내가 보낸 돈 — 보낸 통장은 그쪽 알림이 오면 채운다),
        // 받는 통장이 분명한 내 이름 송금("토뱅 심비오", 배운 것), 이자·캐시백·환급 같은 수입
        if (SelfTransfer.looksSelf(p, dao.settingsNow()?.ownerName) && (income || selfDestination(p) != null)) return false
        if (income && Category.guessIncome(p.rawText + " " + p.label, p.amount, 0) == Category.INTEREST) return false
        return true
    }

    /**
     * 기억한 알림이면 전에 고른 대로 적고(또는 버리고), "물어보고 적기"면 비서의 짐작과 함께 확인함에 넣는다. 처리했으면 true.
     * 확인해서 적은 내 통장끼리 이체의 다른 쪽 알림은 묻지 않고 그 이체에 합친다.
     */
    private suspend fun askOrRememberLocked(n: RawNotification, p: ParsedPayment, unclassified: Boolean): Boolean {
        val s = dao.settingsNow()
        val pattern = com.simbio.don.notify.NotifPattern.of(n.title, n.text)
        val rule = ruleFor(dao.notifRulesNow(), p.packageName, pattern, p.amount)
        val remembered = rule?.let { AskGuess.decode(it.decision) }
        if (rule != null && remembered != null && rule.auto) {
            if (remembered.kind == AskKind.IGNORE) return true
            // 확인한 이체의 다른 쪽이면 그쪽에 합친다 (두 번 적지 않게)
            if (absorbOwnMoveLocked(p)) return true
            // 이 알림의 통장으로 빈 쪽을 채운다: 나간 돈이면 보낸 통장, 들어온 돈이면 받은 통장
            val move = remembered.kind == AskKind.TRANSFER || remembered.kind == AskKind.SAVINGS
            val own = if (move) ownAccountOf(p, dao.accountsNow())?.id else null
            val g = when {
                !move -> remembered
                p.action == RuleAction.INCOME -> remembered.copy(to = remembered.to ?: own)
                else -> remembered.copy(from = remembered.from ?: own)
            }
            applyAskLocked(p, g, paired = false)
            dao.saveNotifRule(rule.copy(count = rule.count + 1))
            return true
        }
        if (s?.askFirst != true) return false
        val ask = askable(p, unclassified)
        // 묻지 않아도 되는 내 이름 송금·입금도, 다른 쪽 알림을 묻고 있으면 그 질문과 짝짓는다 (아래)
        if (!ask && !SelfTransfer.looksSelf(p, s.ownerName)) return false
        if (absorbOwnMoveLocked(p)) return true
        val raw = p.rawText.trim()
        val at = p.postedAt.epochSecond()
        val pending = dao.reviewItemsNow().filter { it.reason == com.simbio.don.notify.ReviewReason.ASK.name }
        // 이미 물어본 알림이 또 왔다 (다른 쪽을 합쳐 둔 것 포함)
        if (raw.isNotEmpty() && pending.any { it.amount == p.amount && it.rawText.contains(raw) }) return true
        // 같은 돈의 다른 쪽(나간 알림 ↔ 들어온 알림)을 이미 묻고 있으면 한 질문으로 합친다: 내 통장끼리 이체
        val income = p.action == RuleAction.INCOME
        val out = !income && SelfTransfer.isSendOut(p)
        val accounts = dao.accountsNow()
        val mine = ownAccountOf(p, accounts)
        if (income || out) {
            val names = SelfTransfer.names(s.ownerName)
            val other = pending.filter { q ->
                q.amount == p.amount && kotlin.math.abs(q.postedAtEpochSecond - at) <= MOVE_PAIR_SECONDS &&
                    (if (income) q.action != RuleAction.INCOME.name else q.action == RuleAction.INCOME.name) &&
                    !someoneElse(q.label, names) && !someoneElse(p.label, names) && !differentPeople(q.label, p.label)
            }.minByOrNull { kotlin.math.abs(it.postedAtEpochSecond - at) }
            if (other != null) {
                val otherAccount = ownAccountOf(other.toParsed(), accounts)?.id ?: AskGuess.decode(other.guess)?.let { g -> if (income) g.from else g.to }
                if (otherAccount == null || otherAccount != mine?.id) {
                    val from = if (income) otherAccount else mine?.id
                    val to = if (income) (mine ?: newOwnAccountLocked(p))?.id else otherAccount
                    // 두 알림에 같은 사람 이름(내 이름)이 보이면 분명한 내 통장끼리 이체: 묻지 않고 적고 그 이름을 기억한다
                    val who = whoOf(p.label)
                    if (who != null && who == whoOf(other.label) && from != null && to != null) {
                        val merged = other.copy(rawText = (other.rawText + AskGuess.PAIR_SEP + raw).take(600))
                        val g = AskGuess(AskKind.TRANSFER, from, to)
                        applyAskLocked(merged.toParsed(), g, paired = true)
                        dao.deleteReview(other)
                        // 분명한 답이라 기억해 둔다 (다음 달 같은 송금은 같은 통장으로 — 금액마다 다르면 금액별로)
                        if (other.pattern.isNotBlank()) rememberLocked(other, g.encode())
                        // 이 이체를 적은 뒤에 (이름을 알게 되면 묻던 다른 것도 이체로 고친다)
                        learnOwnerLocked(who)
                        return true
                    }
                    dao.updateReview(
                        other.copy(
                            guess = AskGuess(AskKind.TRANSFER, from, to, why = "나간 알림과 들어온 알림이 같은 금액이에요").encode(),
                            rawText = (other.rawText + AskGuess.PAIR_SEP + raw).take(600),
                        ),
                    )
                    return true
                }
            }
        }
        // 묻지 않아도 되는 것이면 여기서 끝 (보통대로 적는다)
        if (!ask) return false
        val guess = remembered?.copy(why = "전에 이렇게 골랐어요") ?: guessLocked(p, mine, accounts)
        dao.insertReviewItem(
            ReviewItemEntity(
                packageName = p.packageName, action = p.action.name, amount = p.amount, label = p.label,
                postedAtEpochSecond = at, rawText = raw, reason = com.simbio.don.notify.ReviewReason.ASK.name,
                guess = guess.encode(), pattern = pattern,
            ),
        )
        return true
    }

    /** 비서의 짐작: 이 알림은 아마 무엇인지 (기록하지 않는다) */
    private suspend fun guessLocked(p: ParsedPayment, mine: AccountEntity?, accounts: List<AccountEntity>): AskGuess {
        val text = p.rawText + " " + p.label
        val shown = accounts.filter { !it.hidden }
        val grows = shown.filter { enumOr(it.type, AccountType.ETC).grows }
        val c = dao.latestCycleNow()
        moveKind(p)?.let { kind ->
            val (from, to) = moveEnds(p, kind)
            return when (kind) {
                com.simbio.don.notify.MoveKind.CARD_BILL -> AskGuess(AskKind.CARD_BILL, from, to, why = "카드값 출금 같아요")
                com.simbio.don.notify.MoveKind.CASH -> AskGuess(AskKind.CASH, from, to, why = "ATM·현금 출금 같아요")
                com.simbio.don.notify.MoveKind.CHARGE -> AskGuess(AskKind.CHARGE, from, to, why = "페이·머니 충전 같아요")
                com.simbio.don.notify.MoveKind.SAVINGS -> AskGuess(AskKind.SAVINGS, from, to, why = "적금·저축 넣기 같아요")
                com.simbio.don.notify.MoveKind.SAVINGS_OUT -> AskGuess(AskKind.TRANSFER, from, to, why = "적금·예금을 찾은 것 같아요")
            }
        }
        val income = p.action == RuleAction.INCOME
        val key = moveKey(p.label)
        val rules = if (key.isBlank()) emptyList() else dao.moveRulesNow().filter { it.key == key }
        if (income) {
            rules.filter { it.side == "IN" && it.toAccountId == mine?.id }.map { it.fromAccountId }.distinct().singleOrNull()?.let {
                return AskGuess(AskKind.TRANSFER, it, mine?.id, why = "전에 '${p.label}'에게서 온 돈은 내 통장끼리 이체였어요")
            }
            if (SelfTransfer.looksSelf(p, dao.settingsNow()?.ownerName)) return AskGuess(AskKind.TRANSFER, null, mine?.id, why = "보낸 사람이 나예요")
            // 나눠 낸 돈을 받은 것
            val book = Splits.book(dao.entriesBetweenNow(p.postedAt.toLocalDate().minusDays(Splits.WINDOW_DAYS).toEpochDay(), p.postedAt.toLocalDate().toEpochDay()))
            book.receivables.firstOrNull { r ->
                val per = r.perPerson ?: r.left
                kotlin.math.abs(p.amount - per) <= Splits.near(per) || p.amount == r.left
            }?.let { r -> return AskGuess(AskKind.SETTLE, to = mine?.id, target = r.entry.id, why = "'${r.entry.label}' 나눠 낸 돈과 금액이 맞아요") }
            val lastSalary = c?.salary ?: 0
            if (com.simbio.don.budget.Payday.isSalaryDeposit(text, p.amount, lastSalary)) {
                return AskGuess(AskKind.SALARY, to = mine?.id, category = Category.SALARY.name, why = "월급 같은 입금이에요")
            }
            return AskGuess(AskKind.INCOME, to = mine?.id, category = Category.guessIncome(text, p.amount, 0).takeIf { it != Category.SALARY }?.name ?: Category.OTHER_INCOME.name)
        }
        // 송금으로 나간 돈
        rules.filter { it.side == "OUT" && it.fromAccountId == mine?.id }.map { it.toAccountId }.distinct().singleOrNull()?.let {
            return AskGuess(AskKind.TRANSFER, mine?.id, it, why = "전에 '${p.label}'에게 보낸 돈은 내 통장끼리 이체였어요")
        }
        namedOther(p, accounts, mine)?.let { return AskGuess(AskKind.TRANSFER, mine?.id, it.id, why = "알림에 '${it.name}'이 보여요") }
        // "토뱅 심비오": 받는 은행에 내 통장이 있고 받는 사람이 남이라고 알 수 없으면
        if (!someoneElse(p.label, SelfTransfer.names(dao.settingsNow()?.ownerName))) counterAccount(p, accounts, mine)?.let {
            return AskGuess(AskKind.TRANSFER, mine?.id, it.id, why = "받는 은행이 '${it.name}'과 같아요")
        }
        // 월급날 나누기: 계획한 저축·고정 지출·생활비와 같은 금액이면
        if (c != null) {
            val near = { a: Long -> a > 0 && kotlin.math.abs(a - p.amount) <= maxOf(1_000L, a / 100) }
            val fixedTotal = c.fixedTotal
            val living = (c.budgetOverride ?: (c.salary - c.fixedTotal - c.savings)).coerceAtLeast(0)
            if (near(c.savings)) return AskGuess(AskKind.SAVINGS, mine?.id, grows.singleOrNull()?.id, why = "계획한 저축(${com.simbio.don.budget.Won.format(c.savings)})과 같은 금액이에요")
            val fixedAccount = shown.firstOrNull { a -> a.id != mine?.id && listOf("고정", "월세", "관리비", "공과금").any { it in a.name } }
            if (near(fixedTotal)) return AskGuess(AskKind.TRANSFER, mine?.id, fixedAccount?.id, why = "고정 지출 합(${com.simbio.don.budget.Won.format(fixedTotal)})과 같은 금액이에요 — 고정비 통장으로 옮긴 것 같아요")
            if (near(living)) {
                val livingAccount = shown.filter { enumOr(it.type, AccountType.ETC) == AccountType.BANK && it.id != mine?.id }.minByOrNull { it.sortOrder }
                return AskGuess(AskKind.TRANSFER, mine?.id, livingAccount?.id, why = "이번 달 생활비(${com.simbio.don.budget.Won.format(living)})와 같은 금액이에요 — 생활비 통장으로 옮긴 것 같아요")
            }
            dao.fixedExpensesNow().firstOrNull { f -> near(f.amount) || (f.name.length >= 2 && f.name in text) }?.let { f ->
                return AskGuess(AskKind.FIXED, mine?.id, category = f.category, why = "고정 지출 '${f.name}'과 같아요")
            }
        }
        if (SelfTransfer.looksSelf(p, dao.settingsNow()?.ownerName)) return AskGuess(AskKind.TRANSFER, mine?.id, null, why = "받는 사람이 나예요")
        return AskGuess(AskKind.SPEND, mine?.id, category = CategoryGuesser.guess(p.label, learned()).name, why = "다른 사람에게 보낸 돈 같아요")
    }

    /**
     * 사용자가 고른 답([g])대로 적는다. [paired]면 나간·들어온 알림 둘 다 본 이체 (다른 쪽을 기다리지 않는다).
     */
    private suspend fun applyAskLocked(p: ParsedPayment, g: AskGuess, paired: Boolean) {
        val day = p.postedAt.toLocalDate().toEpochDay()
        val minute = p.postedAt.hour * 60 + p.postedAt.minute
        fun moveEntry(label: String, from: Long?, to: Long?, state: Int) = EntryEntity(
            epochDay = day, amount = p.amount, label = label, type = EntryType.TRANSFER.name, source = EntrySource.NOTIFICATION.name,
            packageName = p.packageName, postedAtEpochSecond = p.postedAt.epochSecond(), category = Category.ETC.name,
            memo = p.label, accountId = from, toAccountId = to, minuteOfDay = minute, rawText = p.rawText.take(600).ifBlank { null }, moveState = state,
        )
        suspend fun lastEntry() = dao.maxEntryId()?.let { dao.entryNow(it) }
        val accounts = dao.accountsNow()
        when (g.kind) {
            AskKind.IGNORE -> Unit
            AskKind.SPEND -> {
                insertFromPayment(p, EntryType.SPEND)
                lastEntry()?.let { e -> dao.updateEntry(e.copy(accountId = g.from ?: e.accountId, acctGuess = g.from == null && e.acctGuess, category = g.category ?: e.category, sentOut = SelfTransfer.isSendOut(p))) }
            }
            AskKind.FIXED -> if (!recordFixedFromPayment(p)) insertFixedPlain(p)
            AskKind.INCOME, AskKind.SALARY -> {
                insertFromPayment(p, EntryType.INCOME)
                val cat = if (g.kind == AskKind.SALARY) Category.SALARY.name else g.category
                lastEntry()?.let { e -> dao.updateEntry(e.copy(accountId = g.to ?: e.accountId, category = cat ?: e.category, acctGuess = g.to == null && e.acctGuess)) }
                if (g.kind == AskKind.SALARY) {
                    dao.insertIncome(IncomeEntity(amount = p.amount, postedAtEpochSecond = p.postedAt.epochSecond()))
                    adjustSalaryLocked(p.amount, p.postedAt.toLocalDate())
                    rollOverLocked(p.postedAt)
                }
            }
            AskKind.TRANSFER, AskKind.SAVINGS -> {
                val from = g.from
                val to = g.to
                // 다른 쪽 통장 알림이 올 수 있으면 기다렸다가 합친다 (두 번 적지 않게)
                // 다른 쪽 통장을 모르거나 그 통장 앱 알림이 올 수 있으면 기다린다 (오면 그 이체에 합친다)
                val waitIn = !paired && p.action != RuleAction.INCOME && (to == null || accounts.firstOrNull { it.id == to }?.packageName != null)
                val waitOut = !paired && p.action == RuleAction.INCOME && (from == null || accounts.firstOrNull { it.id == from }?.packageName != null)
                val state = when { waitIn -> 1; waitOut -> 4; else -> 3 }
                val label = if (g.kind == AskKind.SAVINGS || to?.let { id -> accounts.firstOrNull { it.id == id }?.let { a -> enumOr(a.type, AccountType.ETC).grows } } == true) BudgetChange.SAVE_IN else SELF_TRANSFER_LABEL
                dao.insertEntry(moveEntry(label, from, to, state))
                if (p.action == RuleAction.INCOME) learnMoveLocked("IN", p.label, from, to, p.nameUnknown) else learnMoveLocked("OUT", p.label, from, to, p.nameUnknown)
            }
            AskKind.CARD_BILL -> dao.insertEntry(moveEntry("카드값", g.from, g.to, 3))
            AskKind.CASH -> dao.insertEntry(moveEntry("현금 뽑기", g.from, g.to, 3))
            AskKind.CHARGE -> dao.insertEntry(moveEntry("충전", g.from, g.to, 3))
            AskKind.SETTLE -> {
                insertFromPayment(p, EntryType.INCOME)
                val e = lastEntry()
                val target = g.target?.let { dao.entryNow(it) }
                if (e != null && target != null) {
                    dao.updateEntry(e.copy(type = EntryType.TRANSFER.name, toAccountId = g.to ?: e.accountId, accountId = null, settleFor = target.id, sentOut = false, linkState = 0))
                }
            }
            AskKind.REFUND -> insertRefund(p)
        }
    }

    /**
     * 비서의 질문에 답한다: [g]대로 적고 확인함에서 지운다. [remember]면 같은 앱의 같은 모양 알림은 다음부터 묻지 않고 그대로.
     */
    suspend fun answerAsk(itemId: Long, g: AskGuess, remember: Boolean): List<Long> = locked {
        val item = dao.reviewItemsNow().firstOrNull { it.id == itemId } ?: return@locked emptyList()
        val lastId = dao.maxEntryId() ?: 0L
        val p = item.toParsed()
        val paired = item.rawText.contains(AskGuess.PAIR_SEP) && AskGuess.decode(item.guess)?.kind == AskKind.TRANSFER && g.kind == AskKind.TRANSFER
        applyAskLocked(p, g, paired)
        dao.deleteReview(item)
        // "내 통장끼리"라고 답한 송금의 사람 이름은 내 이름 (예금주) — 다음부터 묻지 않게
        if (g.kind == AskKind.TRANSFER) whoOf(p.label)?.let { if (com.simbio.don.notify.SelfTransfer.PERSON.matches(it) && '*' !in it) learnOwnerLocked(it) }
        // 정산은 그때 그 기록에만 맞는 답이라 기억하지 않는다
        if (remember && item.pattern.isNotBlank() && g.kind != AskKind.SETTLE) rememberLocked(item, g.copy(why = "").encode())
        // 이 답으로 새로 적은 기록 (AI가 다시 바꾸지 않게)
        ((lastId + 1)..(dao.maxEntryId() ?: 0L)).toList()
    }

    /** 금액이 비슷한지 (기억한 금액별 답을 쓸 때): 1천 원 또는 1% 안 */
    private fun ruleNear(a: Long, b: Long) = kotlin.math.abs(a - b) <= maxOf(1_000L, maxOf(a, b) / 100)

    /** 이 알림에 쓸 기억한 답: 금액별 답이 맞으면 그것, 아니면 금액과 상관없는 답 */
    private fun ruleFor(rules: List<NotifRuleEntity>, pkg: String, pattern: String, amount: Long): NotifRuleEntity? {
        val same = rules.filter { it.packageName == pkg && it.pattern == pattern }
        return same.filter { it.byAmount && ruleNear(it.amount, amount) }.minByOrNull { kotlin.math.abs(it.amount - amount) }
            ?: same.firstOrNull { !it.byAmount }
    }

    /**
     * 답을 기억한다. 같은 모양 알림에 전과 다른 답을 했으면 (금액이 달라서) 덮어쓰지 않고 금액별 답 둘로 나눈다 —
     * 월급날 같은 사람 이름으로 고정비 통장·생활비 통장에 보내는 송금처럼.
     */
    private suspend fun rememberLocked(item: ReviewItemEntity, decision: String) {
        val same = dao.notifRulesNow().filter { it.packageName == item.packageName && it.pattern == item.pattern }
        val sample = item.rawText.substringBefore(AskGuess.PAIR_SEP).replace('\n', ' ').trim().take(60)
        val hit = same.filter { it.byAmount && ruleNear(it.amount, item.amount) }.minByOrNull { kotlin.math.abs(it.amount - item.amount) }
        val any = same.firstOrNull { !it.byAmount }
        fun fresh(byAmount: Boolean) = NotifRuleEntity(
            packageName = item.packageName, pattern = item.pattern, decision = decision, count = 1, sample = sample, amount = item.amount, byAmount = byAmount,
        )
        when {
            hit != null -> dao.saveNotifRule(hit.copy(decision = decision, auto = true, count = hit.count + 1, amount = item.amount, sample = sample))
            // 같은 답이거나 같은 금액에서 마음을 바꿨으면 그 답을 고친다
            any != null && (any.decision == decision || ruleNear(any.amount, item.amount)) ->
                dao.saveNotifRule(any.copy(decision = decision, auto = true, count = any.count + 1, amount = item.amount, sample = sample))
            any != null -> {
                dao.saveNotifRule(any.copy(byAmount = true))
                dao.saveNotifRule(fresh(byAmount = true))
            }
            same.isNotEmpty() -> dao.saveNotifRule(fresh(byAmount = true))
            else -> dao.saveNotifRule(fresh(byAmount = false))
        }
    }

    /** 물어볼 알림의 짐작을 바꾼다 (AI가 짐작했지만 확실하지 않을 때 — 사용자가 누르면 적힌다) */
    suspend fun updateAskGuess(itemId: Long, g: AskGuess) = locked {
        dao.reviewItemsNow().firstOrNull { it.id == itemId && it.reason == ReviewReason.ASK.name }?.let { dao.updateReview(it.copy(guess = g.encode())) }
    }

    /** 통장을 짐작해 적은 알림 기록 (최근 [days]일) — AI가 골라 줄 것 */
    suspend fun guessedAccountEntries(today: LocalDate = LocalDate.now(), days: Long = 7): List<EntryEntity> =
        dao.allEntriesNow().filter { it.acctGuess && it.packageName != null && it.rawText != null && it.epochDay >= today.minusDays(days).toEpochDay() }

    /** 그 기록의 통장을 정한다 — 사용자가 고칠 때와 같은 길이라 다음 같은 알림에도 반영된다 (끝자리·앱 잇기·글자 규칙) */
    suspend fun settleAccount(entryId: Long, accountId: Long): Learned? {
        val e = dao.entryNow(entryId) ?: return null
        if (e.accountId == accountId) { dao.updateEntry(e.copy(acctGuess = false)); return null }
        val n = e.copy(accountId = accountId, acctGuess = false)
        dao.updateEntry(n)
        return learnFromEdit(e, n)
    }

    /** 내 이름 (예금주)으로 보이는지 — AI에 이름 대신 "나"로만 보낼 때 */
    suspend fun looksMine(p: ParsedPayment): Boolean = SelfTransfer.looksSelf(p, dao.settingsNow()?.ownerName)

    // ── 0.49: 돈 알림마다 앱 AI가 한 번 더 ([com.simbio.don.app.ai.NotifJudge]) ──────────

    /** AI가 다시 볼 알림 기록 한 건: 저장해 둔 알림 글을 폰 안에서 다시 읽은 것 ([p]·[reading]) */
    data class AiView(val entry: EntryEntity, val p: ParsedPayment, val reading: com.simbio.don.notify.NotificationReading)

    /** AI가 고른 답 (자산은 id). [balanceAccount]: 알림에 온 잔액이 어느 자산 것인지 */
    data class AiFix(val kind: AskKind, val from: Long?, val to: Long?, val balanceAccount: Long?, val category: String?)

    /** AI 확인으로 바뀐 것 (사람이 읽을 말 — 비었으면 앱이 적은 그대로) */
    data class AiFixed(val changes: List<String>, val learned: Learned?)

    private val aiReviewTypes = setOf(EntryType.SPEND.name, EntryType.INCOME.name, EntryType.TRANSFER.name)

    /**
     * AI가 한 번 더 볼 알림 기록 (최근 [hours]시간, 오래된 것부터): 알림에서 온 지출·수입·이체.
     * 내 분류 규칙·기억한 답(사용자가 고르거나 고친 것, AI가 전에 확실하다고 한 것)으로 적힌 알림,
     * 양쪽 알림을 다 본 내 통장끼리 이체, "내 계좌끼리 아니에요"라고 정한 것, 고정 지출·할부·정산·나눠 내기·반복 수입은 뺀다.
     */
    suspend fun aiReviewCandidates(now: LocalDateTime = LocalDateTime.now(), hours: Long = 36): List<AiView> {
        val since = now.minusHours(hours).epochSecond()
        val rules = dao.appRulesNow().map { it.toRule() }
        val notifRules = dao.notifRulesNow()
        val owner = dao.settingsNow()?.ownerName
        val today = now.toLocalDate()
        return dao.entriesBetweenNow(today.minusDays(hours / 24 + 1).toEpochDay(), today.plusDays(1).toEpochDay())
            .filter { e ->
                e.source == EntrySource.NOTIFICATION.name && e.packageName != null && !e.rawText.isNullOrBlank() &&
                    (e.postedAtEpochSecond ?: 0L) >= since && e.type in aiReviewTypes &&
                    // 양쪽 알림을 다 본 이체, "내 계좌끼리 아니에요"라고 한 것(2)은 이미 정해진 것
                    !(e.type == EntryType.TRANSFER.name && e.moveState == 3) && e.moveState != 2 &&
                    e.fixedId == null && e.installmentId == null && e.incomeId == null && e.settleFor == null && e.share == null && !e.owe
            }
            .sortedBy { it.postedAtEpochSecond }
            .mapNotNull { e -> aiViewOf(e, rules, owner)?.takeIf { !decidedByUser(it, notifRules) } }
    }

    private suspend fun aiViewOf(e: EntryEntity, rules: List<AppRule>, owner: String?): AiView? {
        val pkg = e.packageName ?: return null
        val raw = e.rawText?.substringBefore(AskGuess.PAIR_SEP)?.takeIf { it.isNotBlank() } ?: return null
        val at = e.postedAtEpochSecond?.toLocalDateTime() ?: return null
        val (t, x) = splitRaw(raw)
        val n = RawNotification(pkg, t, x, at)
        val rates = fxRateMap()
        // 그 뒤에 앱 알림 읽기를 껐어도 이미 적힌 기록은 읽는다
        val rule = rules.firstOrNull { it.packageName == pkg }?.copy(enabled = true) ?: return null
        val p = when (val r = NotificationParser.parse(n, listOf(rule), rates)) {
            is ParseResult.Payment -> r.payment
            is ParseResult.Unclassified -> r.payment
            else -> return null
        }
        return AiView(e, p, com.simbio.don.notify.NotificationReader.read(n, rule, rule.displayName, owner, rates))
    }

    /** 사용자가 정한 대로 적힌 알림인지: 내 분류 규칙에 맞거나, 같은 모양 알림의 답을 기억해 둠 */
    private suspend fun decidedByUser(v: AiView, notifRules: List<NotifRuleEntity>): Boolean {
        if (classifyRuleFor(v.p) != null) return true
        val (t, x) = splitRaw(v.p.rawText)
        return ruleFor(notifRules, v.p.packageName, com.simbio.don.notify.NotifPattern.of(t, x), v.p.amount)?.auto == true
    }

    /** 이 기록이 지금 무엇으로 적혀 있는지 (AI에 보일 말) */
    fun kindOf(e: EntryEntity): AskKind = when (e.type) {
        EntryType.INCOME.name -> if (e.category == Category.SALARY.name) AskKind.SALARY else AskKind.INCOME
        EntryType.REFUND.name -> AskKind.REFUND
        EntryType.FIXED.name -> AskKind.FIXED
        EntryType.TRANSFER.name -> when (e.label) {
            "카드값" -> AskKind.CARD_BILL
            "현금 뽑기" -> AskKind.CASH
            "충전" -> AskKind.CHARGE
            BudgetChange.SAVE_IN -> AskKind.SAVINGS
            else -> AskKind.TRANSFER
        }
        else -> AskKind.SPEND
    }

    /** 같은 갈래의 내 돈 옮기기인지 (이체 ↔ 저축은 받는 통장으로 정해지므로 같은 갈래) */
    private fun sameMove(a: AskKind, b: AskKind): Boolean {
        val save = setOf(AskKind.TRANSFER, AskKind.SAVINGS)
        return a == b || (a in save && b in save)
    }

    private fun aiMoveLabel(kind: AskKind, to: Long?, accounts: List<AccountEntity>): String = when (kind) {
        AskKind.CARD_BILL -> "카드값"
        AskKind.CASH -> "현금 뽑기"
        AskKind.CHARGE -> "충전"
        AskKind.SAVINGS -> BudgetChange.SAVE_IN
        else -> if (accounts.firstOrNull { it.id == to }?.let { enumOr(it.type, AccountType.ETC).grows } == true) BudgetChange.SAVE_IN else SELF_TRANSFER_LABEL
    }

    /**
     * AI가 확실하다고 한 답으로 알림 기록을 고친다 — 사용자가 고칠 때와 같은 길([learnFromEdit])이라 다음 같은 알림에도 반영된다.
     * [seen]은 AI에 보인 그 기록 (그 사이 사용자가 고쳤거나 지웠으면 손대지 않는다).
     * 나간 돈 ↔ 들어온 돈은 알림이 정한 것이라 바꾸지 않는다. 내 계좌끼리로 바꾸면 따로 적힌 다른 쪽 알림은 한 건으로 합치고,
     * 알림에 잔액이 있으면 고친 통장(또는 AI가 고른 통장)의 앱 잔액과 견준다.
     */
    suspend fun aiFixEntry(seen: EntryEntity, fix: AiFix): AiFixed? {
        if (dao.entryNow(seen.id) != seen) return null
        val v = aiViewOf(seen, dao.appRulesNow().map { it.toRule() }, dao.settingsNow()?.ownerName) ?: return null
        val (learnAs, changes) = locked { aiFixLocked(v, fix) }
        if (learnAs == null) return AiFixed(changes, null)
        if (learnAs.type == EntryType.SPEND.name && learnAs.category != seen.category && !learnAs.nameUnknown) learn(learnAs.label, Category.of(learnAs.category))
        return AiFixed(changes, runCatching { learnFromEdit(seen, learnAs) }.getOrNull())
    }

    /** 고친 뒤 (배울 모양 — 이 알림 기록이 이렇게 바뀐 것, 바뀐 말). 바꿀 게 없으면 배울 모양은 null */
    private suspend fun aiFixLocked(v: AiView, fix: AiFix): Pair<EntryEntity?, List<String>> {
        val e = dao.entryNow(v.entry.id)?.takeIf { it == v.entry } ?: return null to emptyList()
        val accounts = dao.accountsNow()
        fun name(id: Long?) = accounts.firstOrNull { it.id == id }?.name ?: "모름"
        fun hasApp(id: Long?) = id == null || accounts.firstOrNull { it.id == id }?.packageName != null
        val incoming = v.reading.income ?: (e.type == EntryType.INCOME.name)
        val was = kindOf(e)
        val k = fix.kind
        val spend = k == AskKind.SPEND || k == AskKind.FIXED
        // 카드값·현금·충전은 나간 돈만
        val move = k == AskKind.TRANSFER || k == AskKind.SAVINGS || (!incoming && (k == AskKind.CARD_BILL || k == AskKind.CASH || k == AskKind.CHARGE))
        val salary = e.type == EntryType.INCOME.name && e.category == Category.SALARY.name
        val changes = mutableListOf<String>()
        // 기록에 쓴 것 (다른 쪽 알림에 합쳤으면 그 기록) · 배울 모양
        var written: EntryEntity? = null
        var learnAs: EntryEntity? = null
        when {
            // 내 계좌끼리로 적혔지만 남에게·가게에 쓴 돈
            spend && !incoming && e.type == EntryType.TRANSFER.name -> {
                val label = v.p.label.ifBlank { e.memo }
                val acc = fix.from ?: e.accountId
                val cat = fix.category?.takeIf { !Category.of(it).income } ?: CategoryGuesser.guess(label, learned()).name
                written = e.copy(
                    type = EntryType.SPEND.name, label = label, nameUnknown = v.p.nameUnknown, memo = "", accountId = acc, toAccountId = null,
                    category = cat, sub = null, moveState = 2, sentOut = SelfTransfer.isSendOut(v.p), acctGuess = false,
                )
                changes += "${was.label} → 지출"
                if (acc != e.accountId) changes += "통장 ${name(e.accountId)} → ${name(acc)}"
            }
            // 내 계좌끼리로 적혔지만 남이 보낸 돈 (월급으로 바꾸는 것은 앱의 월급 판단에 맡긴다)
            k == AskKind.INCOME && incoming && e.type == EntryType.TRANSFER.name -> {
                val label = v.p.label.ifBlank { e.memo }
                val acc = fix.to ?: e.toAccountId
                val cat = fix.category?.takeIf { Category.of(it).income && it != Category.SALARY.name } ?: Category.OTHER_INCOME.name
                written = e.copy(
                    type = EntryType.INCOME.name, label = label, nameUnknown = v.p.nameUnknown, memo = "", accountId = acc, toAccountId = null,
                    category = cat, sub = null, moveState = 2, sentOut = false, acctGuess = false,
                )
                changes += "${was.label} → 수입"
            }
            // 지출·수입의 통장·분류
            spend && !incoming && e.type == EntryType.SPEND.name || (k == AskKind.INCOME || k == AskKind.SALARY) && incoming && e.type == EntryType.INCOME.name -> {
                val acc = (if (incoming) fix.to else fix.from) ?: e.accountId
                val cat = fix.category?.takeIf { c -> !salary && c != Category.SALARY.name && Category.of(c).income == incoming } ?: e.category
                if (acc != e.accountId || cat != e.category || (e.acctGuess && acc != null)) {
                    written = e.copy(accountId = acc, category = cat, acctGuess = e.acctGuess && acc == null)
                    if (acc != e.accountId) changes += "통장 ${name(e.accountId)} → ${name(acc)}"
                    if (cat != e.category) changes += "분류 ${Category.of(e.category).label} → ${Category.of(cat).label}"
                }
            }
            // 지출·수입으로 적혔지만 내 돈끼리 옮긴 것 (이체·저축·카드값·현금·충전)
            move && !salary && (e.type == EntryType.SPEND.name && !incoming || e.type == EntryType.INCOME.name && incoming) -> {
                val from = if (incoming) fix.from else fix.from ?: e.accountId
                val to = if (incoming) fix.to ?: e.accountId else fix.to
                if (from != null && from == to) return null to emptyList()
                val waits = k == AskKind.TRANSFER || k == AskKind.SAVINGS
                val moved = e.copy(
                    type = EntryType.TRANSFER.name, label = aiMoveLabel(k, to, accounts), memo = e.label, category = Category.ETC.name, sub = null,
                    sentOut = false, acctGuess = false, want = null, accountId = from, toAccountId = to,
                    moveState = when { !waits -> 3; incoming && hasApp(from) -> 4; !incoming && hasApp(to) -> 1; else -> 3 },
                )
                changes += "${was.label} → ${k.label}"
                val other = if (waits) aiOtherSideLocked(e, incoming, from, to) else null
                val result = when {
                    other == null -> moved
                    // 한쪽만 본 이체의 다른 쪽이면 그 이체에 합친다
                    other.type == EntryType.TRANSFER.name -> {
                        deleteEntryLocked(e)
                        changes += "다른 쪽 알림과 한 건으로"
                        other.copy(
                            accountId = other.accountId ?: from, toAccountId = other.toAccountId ?: to, moveState = 3,
                            rawText = listOfNotNull(other.rawText, e.rawText).joinToString("\n").take(600),
                        )
                    }
                    // 다른 쪽 알림이 지출·수입으로 따로 적혀 있으면 지우고 이 이체에 잇는다 (두 번 세지 않게)
                    else -> {
                        deleteEntryLocked(other)
                        changes += "따로 적힌 다른 쪽 알림을 합침"
                        moved.copy(
                            accountId = from ?: other.accountId, toAccountId = to ?: other.accountId, moveState = 3,
                            rawText = listOfNotNull(e.rawText, other.rawText).joinToString("\n").take(600),
                        )
                    }
                }
                written = result
                // 배울 것은 이 알림 쪽 기록이 이렇게 바뀐 것 (다른 쪽에서 알게 된 통장까지)
                val learnt = if (incoming) moved.copy(accountId = result.accountId) else moved.copy(toAccountId = result.toAccountId)
                learnAs = learnt
                changes += "${name(learnt.accountId)} → ${name(learnt.toAccountId)}"
            }
            // 이체의 통장·갈래 (이체 ↔ 카드값 등)
            move && e.type == EntryType.TRANSFER.name -> {
                val from = fix.from ?: e.accountId
                val to = fix.to ?: e.toAccountId
                if (from != null && from == to) return null to emptyList()
                val label = if (sameMove(was, k)) e.label else aiMoveLabel(k, to, accounts)
                val state = when (e.moveState) {
                    1 -> if (hasApp(to)) 1 else 3
                    4 -> if (hasApp(from)) 4 else 3
                    else -> e.moveState
                }
                if (from != e.accountId || to != e.toAccountId || label != e.label) {
                    written = e.copy(accountId = from, toAccountId = to, label = label, moveState = state)
                    if (label != e.label) changes += "${was.label} → ${k.label}"
                    if (from != e.accountId || to != e.toAccountId) changes += "${name(from)} → ${name(to)}"
                }
            }
        }
        val w = written
        if (w != null) {
            dao.updateEntry(w)
            if (learnAs == null) learnAs = w
        }
        // 알림에 온 잔액: 돈이 빠지거나 들어온 내 통장(AI가 고른 통장이 먼저)과 견준다
        val real = v.reading.balanceAfter ?: v.p.balanceAfter
        if (real != null) {
            val now = w ?: e
            val side = if (now.type == EntryType.TRANSFER.name) (if (incoming) now.toAccountId else now.accountId) else now.accountId
            val pick = (fix.balanceAccount ?: side)?.let { id -> accounts.firstOrNull { it.id == id && balanceLike(it) } }
            val auto = balanceAccountOf(v.p.packageName, accounts)
            if (pick != null && (w != null || pick.id != auto?.id)) {
                val sec = v.p.postedAt.epochSecond()
                // 앱이 이 알림 잔액을 다른 통장과 견줘 남긴 차이는 지운다 (통장을 잘못 짚었던 것)
                if (auto != null && auto.id != pick.id && dao.balanceGaps().first().any { it.accountId == auto.id && it.atEpochSecond == sec }) dao.deleteBalanceGap(auto.id)
                checkBalanceOfLocked(pick, real, v.p.postedAt)
                if (pick.id != auto?.id) changes += "잔액 ${"%,d".format(real)}원은 ${pick.name} 것"
            }
        }
        return learnAs to changes
    }

    /** 내 계좌끼리 이체로 바꾼 알림의 다른 쪽이 이미 적혀 있는지 (같은 금액, 30분 안, 반대 방향) */
    private suspend fun aiOtherSideLocked(e: EntryEntity, incoming: Boolean, from: Long?, to: Long?): EntryEntity? {
        val at = e.postedAtEpochSecond ?: return null
        return dao.entriesBetweenNow(e.epochDay - 1, e.epochDay + 1).filter { o ->
            o.id != e.id && o.amount == e.amount && o.source == EntrySource.NOTIFICATION.name &&
                o.settleFor == null && !o.owe && o.share == null && o.installmentId == null && o.fixedId == null && o.incomeId == null &&
                kotlin.math.abs((o.postedAtEpochSecond ?: (Long.MIN_VALUE / 2)) - at) <= MOVE_PAIR_SECONDS &&
                if (incoming) {
                    (o.type == EntryType.SPEND.name && o.moveState != 2 && o.accountId != null && o.accountId != to && (from == null || o.accountId == from)) ||
                        (o.type == EntryType.TRANSFER.name && o.moveState == 1 && (from == null || o.accountId == from) && (o.toAccountId == null || o.toAccountId == to))
                } else {
                    (o.type == EntryType.INCOME.name && o.moveState != 2 && o.category != Category.SALARY.name && o.accountId != null && o.accountId != from && (to == null || o.accountId == to)) ||
                        (o.type == EntryType.TRANSFER.name && o.moveState == 4 && (to == null || o.toAccountId == to) && (o.accountId == null || o.accountId == from))
                }
        }.minByOrNull { kotlin.math.abs((it.postedAtEpochSecond ?: 0L) - at) }
    }

    /** 확인함의 물어볼 것 (비서) */
    val askItems: Flow<List<ReviewItemEntity>> = dao.reviewItems().map { l -> l.filter { it.reason == com.simbio.don.notify.ReviewReason.ASK.name } }

    /** 비서의 점검: 폰 안에서 찾은 꼬인 곳 */
    fun findings(today: LocalDate = LocalDate.now()): Flow<List<Finding>> =
        combine(dao.allEntries(), askItems, dao.balanceGaps(), accountQuestions, dao.accounts()) { e, a, g, q, acc ->
            // 내 통장끼리인지 물을 것은 질문 카드와 같은 기준 (최근 40일)
            val recent = e.filter { it.epochDay >= today.minusDays(40).toEpochDay() && it.epochDay <= today.plusDays(1).toEpochDay() }
            AssistantCheck.find(e, a, g, q.size, Moves.find(recent, acc).size, today.toEpochDay())
        }

    /** 기억한 알림 (보기·끄기·잊기) */
    val notifRules: Flow<List<NotifRuleEntity>> = dao.notifRules()

    suspend fun forgetNotifRule(id: Long) = dao.deleteNotifRule(id)

    suspend fun setNotifRuleAuto(rule: NotifRuleEntity, auto: Boolean) = dao.saveNotifRule(rule.copy(auto = auto))

    /** "물어보고 적기" 켜고 끄기 */
    suspend fun setAskFirst(on: Boolean) {
        val s = dao.settingsNow() ?: return
        dao.saveSettings(s.copy(askFirst = on))
    }

    // ── 내 분류 규칙 (0.46) ──────────────────────────────────
    // "이 글자가 보이면 무시", "편의점이면 생활비 지출"처럼 사용자가(또는 AI 제안을 눌러) 정한 규칙. 알림이 오면 가장 먼저 본다.

    val classifyRules: Flow<List<com.simbio.don.notify.ClassifyRule>> = dao.settings().map { com.simbio.don.notify.ClassifyRules.decode(it?.classifyRules) }

    suspend fun classifyRulesNow(): List<com.simbio.don.notify.ClassifyRule> = com.simbio.don.notify.ClassifyRules.decode(dao.settingsNow()?.classifyRules)

    private suspend fun saveClassifyRulesLocked(rules: List<com.simbio.don.notify.ClassifyRule>) {
        val s = dao.settingsNow() ?: throw IllegalStateException("아직 시작 설정을 안 했어요")
        dao.saveSettings(s.copy(classifyRules = com.simbio.don.notify.ClassifyRules.encode(rules)))
    }

    /** 규칙 더하기(id 0)·고치기. [top]이면 맨 위로 (가장 먼저 본다), 아니면 제자리(새 규칙은 맨 아래). 저장한 규칙을 돌려준다 */
    suspend fun saveClassifyRule(rule: com.simbio.don.notify.ClassifyRule, top: Boolean = false): com.simbio.don.notify.ClassifyRule = locked {
        val now = classifyRulesNow()
        val clean = rule.copy(
            words = com.simbio.don.notify.ClassifyRules.cleanWords(rule.words),
            notWords = com.simbio.don.notify.ClassifyRules.cleanWords(rule.notWords),
            label = rule.label?.trim()?.take(40)?.ifBlank { null },
            category = rule.category?.trim()?.ifBlank { null },
            note = rule.note.trim().take(80),
        )
        require(clean.words.isNotEmpty()) { "찾을 글자가 필요해요" }
        val saved = if (clean.id <= 0L) clean.copy(id = (now.maxOfOrNull { it.id } ?: 0L) + 1, hits = 0) else clean
        val idx = now.indexOfFirst { it.id == saved.id }
        val rest = now.filter { it.id != saved.id }
        val next = when {
            top -> listOf(saved) + rest
            idx >= 0 -> rest.toMutableList().apply { add(idx.coerceAtMost(size), saved) }
            else -> rest + saved
        }
        saveClassifyRulesLocked(next)
        saved
    }

    suspend fun deleteClassifyRule(id: Long) = locked { saveClassifyRulesLocked(classifyRulesNow().filter { it.id != id }) }

    /** 규칙 순서 바꾸기: [toIndex] 자리로 (0이 맨 위) */
    suspend fun moveClassifyRule(id: Long, toIndex: Int) = locked {
        val now = classifyRulesNow()
        val r = now.firstOrNull { it.id == id } ?: return@locked
        val rest = now.filter { it.id != id }.toMutableList()
        rest.add(toIndex.coerceIn(0, rest.size), r)
        saveClassifyRulesLocked(rest)
    }

    private fun classifyInput(pkg: String?, raw: String?, label: String, amount: Long, income: Boolean) =
        com.simbio.don.notify.ClassifyRule.Input(pkg.orEmpty(), raw.orEmpty() + "\n" + label, amount, income)

    private suspend fun classifyRuleFor(p: ParsedPayment): com.simbio.don.notify.ClassifyRule? {
        val rules = classifyRulesNow()
        if (rules.isEmpty()) return null
        return com.simbio.don.notify.ClassifyRules.first(
            rules, classifyInput(p.packageName, p.rawText, p.label, p.amount, p.action == RuleAction.INCOME || p.action == RuleAction.REFUND),
        )
    }

    private suspend fun countClassifyHitLocked(id: Long) =
        saveClassifyRulesLocked(classifyRulesNow().map { if (it.id == id) it.copy(hits = it.hits + 1) else it })

    /**
     * 이체·저축·카드값·현금·충전·고정 지출·월급 규칙은 바로 그대로 적는다 (처리했으면 true).
     * 지출·수입·환불은 false — 보통 흐름(다른 앱에 온 같은 돈 합치기·고정 지출·환불 짝)으로 적고 분류만 규칙대로 ([adjustClassifiedLocked]).
     */
    private suspend fun applyClassifyDirectLocked(p: ParsedPayment, r: com.simbio.don.notify.ClassifyRule): Boolean {
        val kind = AskKind.valueOf(r.action.name)
        if (kind == AskKind.SPEND || kind == AskKind.INCOME || kind == AskKind.REFUND || kind == AskKind.IGNORE) return false
        val move = kind == AskKind.TRANSFER || kind == AskKind.SAVINGS
        // 확인한 이체의 다른 쪽 알림이면 그쪽에 합친다 (두 번 적지 않게)
        if (move && absorbOwnMoveLocked(p)) return true
        val q = r.label?.let { p.copy(label = it, nameUnknown = false) } ?: p
        val income = p.action == RuleAction.INCOME
        val own = ownAccountOf(p, dao.accountsNow())?.id
        val g = AskGuess(
            kind,
            from = r.fromAccount ?: if (!income && kind != AskKind.SALARY && kind != AskKind.FIXED) own else null,
            to = r.toAccount ?: if (income || kind == AskKind.SALARY) own else null,
            category = r.category,
        )
        applyAskLocked(q, g, paired = false)
        return true
    }

    /** 지출·수입·환불 규칙: 알림의 방향·이름을 규칙대로 바꾼 것 */
    private fun classifyForced(p: ParsedPayment, r: com.simbio.don.notify.ClassifyRule): ParsedPayment {
        val action = when (r.action) {
            com.simbio.don.notify.ClassifyAction.SPEND -> RuleAction.SPEND
            com.simbio.don.notify.ClassifyAction.INCOME -> RuleAction.INCOME
            com.simbio.don.notify.ClassifyAction.REFUND -> RuleAction.REFUND
            else -> p.action
        }
        return p.copy(action = action, label = r.label ?: p.label, nameUnknown = r.label == null && p.nameUnknown)
    }

    /** 방금 적은(또는 다른 앱 기록에 합친) 기록에 규칙의 분류·이름·통장을 */
    private suspend fun adjustClassifiedLocked(r: com.simbio.don.notify.ClassifyRule, p: ParsedPayment, lastId: Long) {
        val at = p.postedAt.epochSecond()
        val hit = dao.notificationEntriesSince(at - 3_600).filter { e ->
            (e.id > lastId && e.packageName == p.packageName && e.postedAtEpochSecond == at) ||
                (p.packageName in e.mergedFrom.split(',') && e.amount == p.amount)
        }.maxByOrNull { it.id } ?: return
        if (hit.type == EntryType.TRANSFER.name) return
        val income = hit.type == EntryType.INCOME.name
        val acc = if (income) r.toAccount else r.fromAccount
        val next = hit.copy(
            category = r.category ?: hit.category,
            label = r.label ?: hit.label,
            accountId = acc ?: hit.accountId,
            acctGuess = if (acc != null) false else hit.acctGuess,
        )
        if (next != hit) dao.updateEntry(next)
    }

    /** 규칙에 맞는 최근 기록·답 안 한 질문 (폰 안에서 알림 글로 찾는다) */
    data class ClassifyPreview(val entries: List<EntryEntity>, val asks: List<ReviewItemEntity>)

    suspend fun classifyMatches(rule: com.simbio.don.notify.ClassifyRule, days: Long = 60, today: LocalDate = LocalDate.now()): ClassifyPreview {
        val r = rule.copy(enabled = true)
        val since = today.minusDays(days).toEpochDay()
        val es = dao.allEntriesNow().filter { e ->
            e.epochDay >= since && e.rawText != null &&
                r.matches(classifyInput(e.packageName, e.rawText, e.label, e.amount, e.type == EntryType.INCOME.name || e.type == EntryType.REFUND.name))
        }
        val asks = askItemsNow().filter { q -> r.matches(classifyInput(q.packageName, q.rawText, q.label, q.amount, q.action == RuleAction.INCOME.name || q.action == RuleAction.REFUND.name)) }
        return ClassifyPreview(es, asks)
    }

    /**
     * 아직 답하지 않은 질문 중 규칙에 맞는 것을 규칙대로 답한다 (답한 수). [onlyId]를 주면 그 규칙만.
     * 무시 규칙에 맞는 질문은 적지 않고 지운다.
     */
    suspend fun applyClassifyToAsks(onlyId: Long? = null): Int = locked {
        val rules = classifyRulesNow().filter { onlyId == null || it.id == onlyId }
        if (rules.isEmpty()) return@locked 0
        var n = 0
        dao.reviewItemsNow().filter { it.reason == ReviewReason.ASK.name }.forEach { q ->
            val income = q.action == RuleAction.INCOME.name || q.action == RuleAction.REFUND.name
            val r = com.simbio.don.notify.ClassifyRules.first(rules, classifyInput(q.packageName, q.rawText, q.label, q.amount, income)) ?: return@forEach
            if (r.action != com.simbio.don.notify.ClassifyAction.IGNORE) {
                val kind = AskKind.valueOf(r.action.name)
                val old = AskGuess.decode(q.guess)
                val keep = old?.kind == kind
                val g = AskGuess(kind, r.fromAccount ?: old?.from?.takeIf { keep || kind == AskKind.SPEND }, r.toAccount ?: old?.to?.takeIf { keep || kind == AskKind.INCOME }, r.category)
                val p = q.toParsed().let { p -> r.label?.let { p.copy(label = it, nameUnknown = false) } ?: p }
                val paired = q.rawText.contains(AskGuess.PAIR_SEP) && kind == AskKind.TRANSFER
                applyAskLocked(p, g, paired)
            }
            dao.deleteReview(q)
            countClassifyHitLocked(r.id)
            n++
        }
        n
    }

    /** 지출·수입 규칙의 분류·이름을 [days]일 안의 맞는 기록에도 (고친 수). 다른 종류 규칙은 지난 기록을 건드리지 않는다 */
    suspend fun fixWithClassifyRule(id: Long, days: Long = 60, today: LocalDate = LocalDate.now()): Int = locked {
        val r = classifyRulesNow().firstOrNull { it.id == id } ?: return@locked 0
        if (r.category == null && r.label == null) return@locked 0
        val types = when (r.action) {
            com.simbio.don.notify.ClassifyAction.SPEND, com.simbio.don.notify.ClassifyAction.FIXED -> setOf(EntryType.SPEND.name, EntryType.EXCEPTION.name, EntryType.FIXED.name)
            com.simbio.don.notify.ClassifyAction.INCOME, com.simbio.don.notify.ClassifyAction.SALARY -> setOf(EntryType.INCOME.name)
            else -> return@locked 0
        }
        val cat = r.category?.takeIf { c -> Category.entries.any { it.name == c } }
        var n = 0
        classifyMatches(r, days, today).entries.filter { it.type in types }.forEach { e ->
            val next = e.copy(category = cat ?: e.category, label = r.label ?: e.label)
            if (next != e) { dao.updateEntry(next); n++ }
        }
        n
    }

    // ── 내 통장끼리 이체 ───────────────────────────────────────

    /** 이 알림이 어느 내 통장 것인지: 알림 속 끝자리 → 그 앱과 이은 통장 (카드는 빼고) */
    private fun ownAccountOf(p: ParsedPayment, accounts: List<AccountEntity>): AccountEntity? {
        val shown = accounts.filter { !it.hidden && enumOr(it.type, AccountType.ETC) != AccountType.CARD }
        val text = p.rawText.ifBlank { p.label }
        byTail(shown, com.simbio.don.notify.AccountHints.tail(text), text)?.let { return it }
        AccountWords.match(shown, p.rawText.ifBlank { p.label }, p.packageName)?.let { return it }
        shown.firstOrNull { it.packageName == p.packageName }?.let { return it }
        // 앱이 아직 안 이어졌으면 그 앱 금융사의 내 자산 (이름으로)
        return institutionAccount(appInstitution(p.packageName), shown)
    }

    /** 알림 앱 → 보이는 이름 (suspend가 아닌 곳에서도 금융사를 알아보려고 알림을 받을 때마다 새로) */
    @Volatile private var appNames: Map<String, String> = emptyMap()

    private fun appInstitution(pkg: String): com.simbio.don.notify.Institution? =
        com.simbio.don.notify.Institutions.ofApp(pkg, appNames[pkg])?.takeIf { it.kind != com.simbio.don.notify.InstitutionKind.PAY }

    /** 이 금융사의 내 자산 (이름으로 — 둘 이상이면 그 금융사 앱과 이은 것, 아니면 정하지 않음) */
    private fun institutionAccount(inst: com.simbio.don.notify.Institution?, accounts: List<AccountEntity>, except: Long? = null): AccountEntity? {
        inst ?: return null
        val hits = accounts.filter { it.id != except && accountOf(inst, it) }
        return hits.singleOrNull() ?: hits.firstOrNull { a -> a.packageName != null && a.packageName in inst.packages }
    }

    /** 증권사 자산이 없으면 만든다 (투자 — 옮긴 돈은 모은 돈으로). 은행은 이름이 겹칠 수 있어 만들지 않는다 */
    private suspend fun newInstitutionAccountLocked(inst: com.simbio.don.notify.Institution): AccountEntity {
        val accounts = dao.accountsNow()
        institutionAccount(inst, accounts)?.let { return it }
        val pkg = inst.packages.firstOrNull { p -> accounts.none { it.packageName == p } && (appNames.isEmpty() || p in appNames) }
        val id = saveAccount(
            AccountEntity(
                name = inst.name, type = AccountType.INVEST.name, opening = 0,
                sortOrder = (accounts.maxOfOrNull { it.sortOrder } ?: 0) + 1, packageName = pkg,
            ),
        )
        return dao.accountsNow().first { it.id == id }
    }

    /**
     * 이체 짝·배운 것에 쓰는 이름 열쇠: 받는·보낸 **사람 이름**일 때만 ("홍길동님" → "홍길동", "김*수").
     * "이체"·"KB국민"·"입금되었어요"처럼 사람이 아닌 말이면 빈 값 — 그런 걸 배우면 다른 송금까지 이체로 보게 된다.
     */
    private fun moveKey(label: String): String = whoOf(label)?.let { CategoryGuesser.key(it) } ?: ""

    /** 받는·보낸 사람 이름만: "홍길동(카카오뱅크)" "홍길동님" "홍길동 카카오" → "홍길동". 사람 이름이 아니면 null */
    private fun whoOf(label: String): String? {
        val first = label.replace(Regex("""\([^)]*\)|\[[^\]]*]"""), " ").trim().split(Regex("""\s+""")).firstOrNull().orEmpty().removeSuffix("님")
        return first.takeIf { SelfTransfer.PERSON.matches(it) }
    }

    /** 보낸 쪽·받은 쪽 이름이 둘 다 사람 이름인데 서로 다르면 다른 사람끼리 주고받은 돈 (내 계좌끼리면 둘 다 내 이름) */
    private fun differentPeople(a: String, b: String): Boolean {
        val x = whoOf(a) ?: return false
        val y = whoOf(b) ?: return false
        return '*' !in x && '*' !in y && x != y
    }

    /** 알림 글에 내 다른 통장 이름이나 그 통장 끝자리가 보이면 그 통장 */
    private fun namedOther(p: ParsedPayment, accounts: List<AccountEntity>, mine: AccountEntity?): AccountEntity? {
        val text = p.rawText + " " + p.label
        return accounts.filter { !it.hidden && it.id != mine?.id && enumOr(it.type, AccountType.ETC) != AccountType.CARD }.firstOrNull { a ->
            (a.name.length >= 3 && a.name in text) ||
                com.simbio.don.notify.AccountHints.parse(a.tails).any { t ->
                    t.startsWith("a") && Regex("""\*[-*]*${Regex.escape(t.drop(1))}(?!\d)""").containsMatchIn(text) ||
                        t.startsWith("u") && com.simbio.don.notify.AccountHints.matches(t, null, p.rawText)
                }
        }
    }

    /**
     * 송금 알림에 적힌 받는(보낸) 쪽 은행("토뱅 심비오")의 내 통장 — 그 은행 앱에 이은 통장이나 이름에 은행 이름이 든 통장.
     * 이 알림 앱의 통장([mine])은 빼고, 하나로 정해질 때만.
     */
    private fun counterAccount(p: ParsedPayment, accounts: List<AccountEntity>, mine: AccountEntity?): AccountEntity? {
        val inst = com.simbio.don.notify.Banks.counter(p.rawText) ?: return null
        val shown = accounts.filter { !it.hidden && it.id != mine?.id && enumOr(it.type, AccountType.ETC) != AccountType.CARD }
        val byApp = shown.filter { a -> a.packageName != null && a.packageName in inst.packages }
        if (byApp.size == 1) return byApp.single()
        institutionAccount(inst, shown)?.let { return it }
        val word = inst.name.removeSuffix("은행").removeSuffix("뱅크").ifBlank { inst.name }
        return shown.filter { a -> word in a.name || inst.labelWords.any { it in a.name } }.singleOrNull()
    }

    /** 내 이름으로 보낸 돈의 받는 내 통장이 분명하면 그 통장 (받는 은행이 적혀 있거나, 그 이름으로 한 통장에만 보냈거나, 알림에 통장이 보이거나) */
    private suspend fun selfDestination(p: ParsedPayment): Long? {
        val accounts = dao.accountsNow()
        val mine = ownAccountOf(p, accounts)
        counterAccount(p, accounts, mine)?.let { return it.id }
        val key = moveKey(p.label)
        if (!p.nameUnknown && key.isNotBlank()) {
            dao.moveRulesNow().filter { it.key == key && it.side == "OUT" && it.fromAccountId == mine?.id }.mapNotNull { it.toAccountId }.distinct().singleOrNull()?.let { return it }
        }
        return namedOther(p, accounts, mine)?.id
    }

    /** 사람 이름처럼 보이는데 내 이름이 아님 (남에게 보낸·남이 보낸 돈) */
    private fun someoneElse(label: String, names: List<String>): Boolean {
        val who = whoOf(label) ?: return false
        return '*' !in who && names.isNotEmpty() && names.none { who == it || who.startsWith(it) }
    }

    /** 내 통장끼리 이체를 배운다 (같은 열쇠·방향이면 횟수만 올린다) */
    private suspend fun learnMoveLocked(side: String, label: String, from: Long?, to: Long?, generic: Boolean = false) {
        val key = moveKey(label)
        // 받는·보낸 사람 이름을 못 찾아 앱 이름으로 적은 것("KB스타뱅킹 이체")은 배우지 않는다 — 다른 송금까지 이체로 보게 된다
        if (generic || key.isBlank() || (from == null && to == null)) return
        val rules = dao.moveRulesNow()
        val same = rules.firstOrNull { it.side == side && it.key == key && it.fromAccountId == from && it.toAccountId == to }
        dao.saveMoveRule((same ?: MoveRuleEntity(side = side, key = key, fromAccountId = from, toAccountId = to)).let { it.copy(count = it.count + 1) })
    }

    /**
     * 내 통장끼리 옮긴 돈이면 이체 한 건으로 적고 true. 순서:
     * 1. 이미 한쪽 알림으로 적은 이체의 다른 쪽이면 합친다 (사흘 안, 같은 금액, 방향이 맞으면) — 두 번 적지 않는다.
     * 2. 반대쪽 알림이 막 적혀 있으면(같은 금액, 30분 안, 서로 다른 내 통장) 그 기록을 이체로 바꾼다.
     * 3. 배운 것(이 통장에서 이 사람·이름으로 나가면 저 통장) 또는 알림에 보이는 내 다른 통장 이름·끝자리.
     * 4. 내 이름·"내 계좌" 같은 말이면 한쪽만이라도 이체로 (다른 쪽 알림이 오면 1번에서 합친다).
     * 받는 통장이 앱에 없는데 그 앱 알림이 왔으면 새 내 통장으로 등록한다 (알림 잔액이 있으면 그 잔액으로).
     */
    /**
     * 사용자가 이미 확인해 적은 내 통장끼리 이체의 다른 쪽 알림이면 그 이체에 합치고 true (0·1번 — 짐작이 아니라 이미 정한 기록을 채우는 것).
     * 이미 합친 알림이 또 와도 true (버린다).
     */
    private suspend fun absorbOwnMoveLocked(p: ParsedPayment): Boolean {
        val income = p.action == RuleAction.INCOME
        val out = !income && SelfTransfer.isSendOut(p)
        if (!income && !out) return false
        val accounts = dao.accountsNow()
        var mine = ownAccountOf(p, accounts)
        val day = p.postedAt.toLocalDate().toEpochDay()
        val nearby = dao.entriesBetweenNow(day - MOVE_ABSORB_DAYS, day + 1)
        val at = p.postedAt.epochSecond()
        val raw = p.rawText.trim()

        // 0. 이미 합친 다른 쪽 알림이 또 온 것
        if (raw.isNotEmpty() && nearby.any { e ->
                e.type == EntryType.TRANSFER.name && e.amount == p.amount && e.moveState == 3 && (e.rawText ?: "").contains(raw) &&
                    kotlin.math.abs((e.postedAtEpochSecond ?: at) - at) <= MOVE_PAIR_SECONDS * 4
            }
        ) return true

        // 1. 한쪽만 본 이체의 다른 쪽
        val half = nearby.filter { e ->
            e.type == EntryType.TRANSFER.name && e.amount == p.amount && !e.owe && e.settleFor == null &&
                if (income) e.moveState == 1 && e.accountId != mine?.id && (e.toAccountId == null || e.toAccountId == mine?.id)
                else e.moveState == 4 && e.toAccountId != mine?.id && (e.accountId == null || e.accountId == mine?.id)
        }.minByOrNull { kotlin.math.abs((it.postedAtEpochSecond ?: at) - at) }
        if (half != null) {
            if (mine == null && (if (income) half.toAccountId else half.accountId) == null) mine = newOwnAccountLocked(p)
            val done = if (income) half.copy(toAccountId = half.toAccountId ?: mine?.id) else half.copy(accountId = half.accountId ?: mine?.id)
            dao.updateEntry(done.copy(moveState = 3, rawText = listOfNotNull(half.rawText, raw.ifBlank { null }).joinToString("\n").take(600)))
            learnMoveLocked(if (income) "IN" else "OUT", p.label, done.accountId, done.toAccountId, p.nameUnknown)
            sameNameIsMineLocked(p.label, half.memo)
            return true
        }

        return false
    }

    private suspend fun handleOwnMoveLocked(p: ParsedPayment): Boolean {
        if (absorbOwnMoveLocked(p)) return true
        val income = p.action == RuleAction.INCOME
        val out = !income && SelfTransfer.isSendOut(p)
        if (!income && !out) return false
        val accounts = dao.accountsNow()
        var mine = ownAccountOf(p, accounts)
        val day = p.postedAt.toLocalDate().toEpochDay()
        val nearby = dao.entriesBetweenNow(day - MOVE_ABSORB_DAYS, day + 1)
        val at = p.postedAt.epochSecond()
        val raw = p.rawText.trim()

        val names = SelfTransfer.names(dao.settingsNow()?.ownerName)
        // 2. 반대쪽 알림이 막 적혀 있다 (같은 금액, 30분 안, 서로 다른 통장)
        val opposite = nearby.filter { e ->
            e.amount == p.amount && e.moveState == 0 && e.settleFor == null && !e.owe && e.share == null && e.installmentId == null &&
                (if (income) e.type == EntryType.SPEND.name && e.sentOut else e.type == EntryType.INCOME.name && e.incomeId == null && e.linkState != 2) &&
                e.accountId != null && e.accountId != mine?.id &&
                kotlin.math.abs((e.postedAtEpochSecond ?: Long.MIN_VALUE / 2) - at) <= MOVE_PAIR_SECONDS
        }.minByOrNull { kotlin.math.abs((it.postedAtEpochSecond ?: 0) - at) }
        // 남에게 보낸 돈과 남이 보낸 돈이 우연히 같은 금액이면 합치지 않는다 (내 이름을 알 때)
        if (opposite != null && !someoneElse(p.label, names) && !someoneElse(opposite.label, names) && !differentPeople(p.label, opposite.label)) {
            if (mine == null) mine = newOwnAccountLocked(p)
            val from = if (income) opposite.accountId else mine?.id
            val to = if (income) mine?.id else opposite.accountId
            dao.updateEntry(
                opposite.copy(
                    type = EntryType.TRANSFER.name, label = SELF_TRANSFER_LABEL, category = Category.ETC.name, sub = null, sentOut = false,
                    memo = listOf(opposite.label, opposite.memo).filter { it.isNotBlank() }.joinToString(" · ").take(100),
                    accountId = from, toAccountId = to, moveState = 3, acctGuess = false, want = null,
                    rawText = listOfNotNull(opposite.rawText, raw.ifBlank { null }).joinToString("\n").take(600),
                ),
            )
            learnMoveLocked("OUT", if (income) opposite.label else p.label, from, to, if (income) opposite.nameUnknown else p.nameUnknown)
            learnMoveLocked("IN", if (income) p.label else opposite.label, from, to, if (income) p.nameUnknown else opposite.nameUnknown)
            sameNameIsMineLocked(p.label, opposite.label)
            return true
        }

        // 3. 배운 것 · 알림에 보이는 내 다른 통장 (받는·보낸 사람을 모르는 알림은 배운 것으로 정하지 않는다)
        val key = moveKey(p.label)
        val learned = if (p.nameUnknown || key.isBlank()) emptyList() else dao.moveRulesNow().filter { r ->
            r.key == key && if (income) r.side == "IN" && (r.toAccountId == mine?.id) else r.side == "OUT" && r.fromAccountId == mine?.id
        }
        val ownerSays = SelfTransfer.looksSelf(p, dao.settingsNow()?.ownerName)
        // 받는 은행이 적혀 있고("토뱅 심비오") 받는 사람이 나면 그 은행의 내 통장 (배운 것보다 먼저 — 알림이 직접 알려 준 것)
        var counter = if (ownerSays) counterAccount(p, accounts, mine) else null
        // 받는·보낸 쪽이 증권사인데 그 자산이 아직 없으면 만든다 ("출금 1,000,000원 삼성증권" → 하나은행 → 삼성증권)
        if (counter == null && ownerSays) {
            val inst = SelfTransfer.toFinancial(p) ?: com.simbio.don.notify.Banks.counter(p.rawText)
            if (inst?.kind == com.simbio.don.notify.InstitutionKind.INVEST && inst != appInstitution(p.packageName)) counter = newInstitutionAccountLocked(inst)
        }
        val other = when {
            counter != null -> counter.id
            // 같은 이름으로 여러 통장에 보냈으면 어느 쪽인지 정하지 않고 다른 쪽 알림을 기다린다
            learned.isNotEmpty() -> learned.map { if (income) it.fromAccountId else it.toAccountId }.distinct().singleOrNull()
            else -> namedOther(p, accounts, mine)?.id
        }
        val known = learned.isNotEmpty() || other != null
        // 4. 내 이름·"내 계좌" 같은 말
        val self = known || ownerSays
        if (!self) return false
        // 내 돈인데 그 앱이 아직 자산이 아니면 새 내 통장으로
        if (mine == null && accounts.isNotEmpty()) mine = newOwnAccountLocked(p)
        // (방금 만든 증권 자산도 보이게 새로 읽는다)
        val otherHasApp = other?.let { id -> dao.accountsNow().firstOrNull { it.id == id }?.packageName != null } ?: true
        dao.insertEntry(
            EntryEntity(
                epochDay = p.postedAt.toLocalDate().toEpochDay(),
                amount = p.amount,
                label = SELF_TRANSFER_LABEL,
                type = EntryType.TRANSFER.name,
                source = EntrySource.NOTIFICATION.name,
                packageName = p.packageName,
                postedAtEpochSecond = at,
                category = Category.ETC.name,
                memo = p.label.takeIf { it.isNotBlank() }.orEmpty(),
                accountId = if (income) other else mine?.id,
                toAccountId = if (income) mine?.id else other,
                minuteOfDay = p.postedAt.hour * 60 + p.postedAt.minute,
                rawText = raw.take(300).ifBlank { null },
                // 다른 쪽 통장 알림도 올 수 있으면 기다린다 (오면 1번에서 합친다)
                moveState = if (!otherHasApp) 3 else if (income) 4 else 1,
            ),
        )
        return true
    }

    /**
     * 예전에 잘못 남은 내 통장끼리 이체를 정리한다 (앱을 열 때 최근 [days]일):
     * 1. 송금 지출 + 다른 내 통장 입금이 같은 금액·30분 안 → 이체 한 건 (입금 기록은 지운다)
     * 2. 한쪽만 적힌 이체 + 그 다른 쪽이 수입·지출로 따로 적힌 것 (사흘 안) → 합친다
     * 3. 나간 쪽만 적힌 이체 + 들어온 쪽만 적힌 이체 → 한 건으로
     * 남끼리 주고받은 돈(이름이 다르거나 내 이름이 아님), 월급, 정산·보낼 돈은 건드리지 않는다. 고친 건수.
     */
    private suspend fun fixOwnMovesLocked(today: LocalDate, days: Long = 60): Int {
        val all = dao.entriesBetweenNow(today.minusDays(days).toEpochDay(), today.plusDays(1).toEpochDay())
        val names = SelfTransfer.names(dao.settingsNow()?.ownerName)
        val gone = mutableSetOf<Long>()
        var n = 0
        fun near(a: EntryEntity, b: EntryEntity, sec: Long): Boolean {
            val x = a.postedAtEpochSecond ?: return kotlin.math.abs(a.epochDay - b.epochDay) * 86_400 <= sec
            val y = b.postedAtEpochSecond ?: return kotlin.math.abs(a.epochDay - b.epochDay) * 86_400 <= sec
            return kotlin.math.abs(x - y) <= sec
        }
        fun rawOut(e: EntryEntity) = e.type == EntryType.SPEND.name && e.sentOut && e.moveState == 0 && e.accountId != null &&
            e.settleFor == null && !e.owe && e.share == null && e.installmentId == null && e.id !in gone
        fun rawIn(e: EntryEntity) = e.type == EntryType.INCOME.name && e.moveState == 0 && e.accountId != null && e.settleFor == null &&
            e.incomeId == null && e.linkState != 2 && e.category != Category.SALARY.name && e.id !in gone
        fun others(a: EntryEntity, b: EntryEntity) = someoneElse(a.label, names) || someoneElse(b.label, names) || differentPeople(a.label, b.label)
        val absorb = MOVE_ABSORB_DAYS * 86_400

        // 1. 송금 지출 + 입금
        all.filter(::rawOut).forEach { o ->
            val i = all.filter { rawIn(it) && it.amount == o.amount && it.accountId != o.accountId && near(o, it, MOVE_PAIR_SECONDS) && !others(o, it) }
                .minByOrNull { kotlin.math.abs((it.postedAtEpochSecond ?: 0) - (o.postedAtEpochSecond ?: 0)) } ?: return@forEach
            dao.updateEntry(
                o.copy(
                    type = EntryType.TRANSFER.name, label = SELF_TRANSFER_LABEL, category = Category.ETC.name, sub = null, sentOut = false, want = null,
                    memo = listOf(o.label, o.memo).filter { it.isNotBlank() }.joinToString(" · ").take(100),
                    toAccountId = i.accountId, moveState = 3, acctGuess = false,
                    rawText = listOfNotNull(o.rawText, i.rawText).joinToString("\n").take(600),
                ),
            )
            dao.deleteEntry(i)
            gone += o.id; gone += i.id
            learnMoveLocked("OUT", o.label, o.accountId, i.accountId, o.nameUnknown)
            learnMoveLocked("IN", i.label, o.accountId, i.accountId, i.nameUnknown)
            n++
        }
        // 2. 한쪽만 적힌 이체 + 따로 적힌 다른 쪽
        all.filter { it.type == EntryType.TRANSFER.name && (it.moveState == 1 || it.moveState == 4) && it.id !in gone }.forEach { t ->
            val other = if (t.moveState == 1) {
                all.filter { rawIn(it) && it.amount == t.amount && it.accountId != t.accountId && (t.toAccountId == null || it.accountId == t.toAccountId) && near(t, it, absorb) }
            } else {
                all.filter { rawOut(it) && it.amount == t.amount && it.accountId != t.toAccountId && (t.accountId == null || it.accountId == t.accountId) && near(t, it, absorb) }
            }.minByOrNull { kotlin.math.abs(it.epochDay - t.epochDay) } ?: return@forEach
            dao.updateEntry(
                if (t.moveState == 1) t.copy(toAccountId = t.toAccountId ?: other.accountId, moveState = 3)
                else t.copy(accountId = t.accountId ?: other.accountId, moveState = 3),
            )
            dao.deleteEntry(other)
            gone += t.id; gone += other.id
            n++
        }
        // 3. 나간 쪽만 + 들어온 쪽만
        val outs = all.filter { it.type == EntryType.TRANSFER.name && it.moveState == 1 && it.id !in gone }
        val ins = all.filter { it.type == EntryType.TRANSFER.name && it.moveState == 4 && it.id !in gone }.toMutableList()
        outs.forEach { a ->
            val b = ins.firstOrNull { b ->
                b.amount == a.amount && near(a, b, absorb) && b.toAccountId != a.accountId &&
                    (a.toAccountId == null || a.toAccountId == b.toAccountId) && (b.accountId == null || b.accountId == a.accountId)
            } ?: return@forEach
            ins.remove(b)
            dao.updateEntry(a.copy(toAccountId = a.toAccountId ?: b.toAccountId, moveState = 3))
            dao.deleteEntry(b)
            n++
        }
        return n
    }

    /** 내 통장끼리 이체로 들어온·나간 앱이 아직 자산이 아니면 새 내 통장으로 (알림 잔액이 있으면 그 잔액으로 맞춘다) */
    private suspend fun newOwnAccountLocked(p: ParsedPayment): AccountEntity? {
        val accounts = dao.accountsNow()
        if (p.packageName in com.simbio.don.notify.DefaultApps.messagingPackages) return null
        appInstitution(p.packageName)?.takeIf { it.kind == com.simbio.don.notify.InstitutionKind.INVEST }?.let { return newInstitutionAccountLocked(it) }
        val rule = dao.appRulesNow().firstOrNull { it.packageName == p.packageName }
        val tail = com.simbio.don.notify.AccountHints.tail(p.rawText)?.takeIf { it.startsWith("a") }
        val base = (rule?.displayName ?: "새 통장").replace(Regex("""\s*(앱|뱅킹|스타뱅킹|SOL|쏠)$"""), "").ifBlank { "새 통장" }
        val name = (base + (tail?.let { " ${it.drop(1).takeLast(4)}" } ?: "")).take(20)
        val linked = accounts.any { it.packageName == p.packageName }
        val id = saveAccount(
            AccountEntity(
                name = name, type = AccountType.BANK.name, opening = 0, sortOrder = (accounts.maxOfOrNull { it.sortOrder } ?: 0) + 1,
                packageName = if (linked) null else p.packageName, tails = tail.orEmpty(),
            ),
        )
        val created = dao.accountsNow().firstOrNull { it.id == id } ?: return null
        // 알림의 거래 뒤 잔액으로 처음 잔액을 정한다 (이 거래 전 잔액 = 뒤 잔액 ∓ 이 금액)
        p.balanceAfter?.let { after ->
            val before = if (p.action == RuleAction.INCOME) after - p.amount else after + p.amount
            dao.saveAccount(created.copy(opening = before))
        }
        return dao.accountsNow().firstOrNull { it.id == id }
    }

    /** 내 이름 (예금주) 저장: 송금·입금 알림에 보이면 내 계좌끼리로 본다 */
    /**
     * 내 통장끼리 이체의 나간 쪽·들어온 쪽 알림에 같은 사람 이름이 보이면 그게 내 이름(예금주)이다
     * (하나 "출금 500원 심비오" + 토스 "심비오 → 내 토스뱅크 통장").
     */
    private suspend fun sameNameIsMineLocked(a: String?, b: String?) {
        val x = a?.let { whoOf(it) } ?: return
        val y = b?.let { whoOf(it) } ?: return
        if (x == y) learnOwnerLocked(x)
    }

    /** 내 이름을 하나 더 기억한다 (이미 있으면 그대로). 처음 알게 됐으면 그 이름으로 적힌 최근 기록·질문도 이체로 고친다 */
    private suspend fun learnOwnerLocked(name: String) {
        val n = name.trim()
        if (!com.simbio.don.notify.SelfTransfer.PERSON.matches(n) || '*' in n) return
        val s = dao.settingsNow() ?: return
        val names = com.simbio.don.notify.SelfTransfer.names(s.ownerName)
        if (names.any { it == n }) return
        dao.saveSettings(s.copy(ownerName = (names + n).joinToString(", ").take(40)))
        ownerLearnedLocked(n)
    }

    /**
     * 내 이름을 막 알게 됐다: 그 전 사흘 안에 그 이름으로 적힌 송금(지출)·입금(수입)은 내 통장끼리 이체였다.
     * 받는 은행이 적힌 송금("토뱅 심비오")은 그 은행의 내 통장으로, 아니면 다른 쪽 알림을 기다린다. 묻고 있던 것도 같게 적는다.
     */
    private suspend fun ownerLearnedLocked(name: String) {
        val accounts = dao.accountsNow()
        val recentFrom = (dao.maxEntryId()?.let { dao.entryNow(it)?.epochDay } ?: LocalDate.now().toEpochDay()) - MOVE_ABSORB_DAYS
        dao.entriesBetweenNow(recentFrom, recentFrom + MOVE_ABSORB_DAYS * 2 + 1).forEach { e ->
            if (e.source != EntrySource.NOTIFICATION.name || e.moveState != 0 || whoOf(e.label) != name) return@forEach
            if (e.settleFor != null || e.owe || e.share != null || e.installmentId != null || e.incomeId != null) return@forEach
            val p = e.toParsedOrNull()?.copy(rawText = e.rawText.orEmpty()) ?: return@forEach
            val mine = accounts.firstOrNull { it.id == e.accountId }
            when {
                e.type == EntryType.SPEND.name && e.sentOut -> {
                    val to = counterAccount(p, accounts, mine)
                    dao.updateEntry(
                        e.copy(
                            type = EntryType.TRANSFER.name, label = SELF_TRANSFER_LABEL, memo = e.label, category = Category.ETC.name, sub = null,
                            sentOut = false, toAccountId = to?.id, moveState = if (to?.packageName != null) 1 else 3, want = null, bucket = null,
                        ),
                    )
                }
                e.type == EntryType.INCOME.name -> dao.updateEntry(
                    e.copy(type = EntryType.TRANSFER.name, label = SELF_TRANSFER_LABEL, memo = e.label, category = Category.ETC.name, sub = null, accountId = null, toAccountId = e.accountId, moveState = 4),
                )
            }
        }
        // 묻고 있던 것: 다른 쪽 통장이 분명할 때만(양쪽 알림을 짝지었거나 받는 은행이 적혀 있을 때) 바로 적고, 아니면 계속 묻는다
        dao.reviewItemsNow().filter { it.reason == ReviewReason.ASK.name && whoOf(it.label) == name }.forEach { item ->
            val p = item.toParsed()
            val mine = ownAccountOf(p, accounts)
            val g = AskGuess.decode(item.guess)
            val paired = item.rawText.contains(AskGuess.PAIR_SEP)
            val income = p.action == RuleAction.INCOME
            val counter = if (income) null else counterAccount(p, accounts, mine)
            // 입금은 내가 보낸 돈이라 바로 이체로 (보낸 통장은 그쪽 알림이 오면), 송금은 받는 통장이 분명할 때만
            if (!income && !paired && counter == null) return@forEach
            val move = if (income) AskGuess(AskKind.TRANSFER, g?.from?.takeIf { g.kind == AskKind.TRANSFER }, mine?.id)
            else AskGuess(AskKind.TRANSFER, mine?.id, counter?.id ?: g?.to?.takeIf { g.kind == AskKind.TRANSFER })
            applyAskLocked(p, move, paired = paired)
            dao.deleteReview(item)
            if (item.pattern.isNotBlank()) rememberLocked(item, move.encode())
        }
    }

    suspend fun saveOwnerName(name: String) = locked {
        val s = dao.settingsNow() ?: return@locked
        dao.saveSettings(s.copy(ownerName = name.trim().take(40).ifBlank { null }))
    }

    /** 알림으로 기록. 고른 카테고리를 돌려준다 */
    private suspend fun insertFromPayment(p: ParsedPayment, type: EntryType): Category {
        val learned = learned()
        val lastSalary = dao.latestCycleNow()?.salary ?: 0
        val category = if (type == EntryType.INCOME) {
            if (Payday.isSalaryDeposit(p.rawText + " " + p.label, p.amount, lastSalary)) {
                Category.SALARY
            } else {
                Category.guessIncome(p.rawText, p.amount, 0).takeIf { it != Category.SALARY } ?: Category.OTHER_INCOME
            }
        } else {
            CategoryGuesser.guess(p.label, learned).takeIf { it != Category.ETC } ?: CategoryGuesser.guess(p.rawText, learned)
        }
        // 외화로만 온 결제를 이 앱에서 미리 산 외화로 냈으면 원화 통장은 환전 때 이미 줄었다
        val f = p.foreign
        val fromWallet = f != null && type == EntryType.SPEND && NotificationParser.extractAmount(p.rawText) == null &&
            boughtForeign(p.packageName, f.currency, p.postedAt.toLocalDate())
        val routed = if (fromWallet) Routed(null, false) else route(p)
        val account = routed.id
        // 할부 결제 알림 ("3개월")이면 달마다 나눠 적는다
        val months = if (type == EntryType.SPEND) Installments.monthsIn(p.rawText) else null
        if (months != null && p.amount >= months) {
            addInstallmentLocked(
                p.postedAt.toLocalDate(), p.amount, months, p.label, category, null, "", account,
                p.postedAt.hour * 60 + p.postedAt.minute, p,
            )
            return category
        }
        val newId = dao.insertEntry(
            EntryEntity(
                epochDay = p.postedAt.toLocalDate().toEpochDay(),
                amount = p.amount,
                label = p.label,
                type = type.name,
                source = EntrySource.NOTIFICATION.name,
                packageName = p.packageName,
                postedAtEpochSecond = p.postedAt.epochSecond(),
                category = category.name,
                accountId = account,
                minuteOfDay = p.postedAt.hour * 60 + p.postedAt.minute,
                sentOut = type == EntryType.SPEND && SelfTransfer.isSendOut(p),
                rawText = p.rawText.take(300).ifBlank { null },
                nameUnknown = p.nameUnknown,
                fxText = p.foreign?.text(),
                fxGuess = p.rateGuess,
                acctGuess = routed.guess,
            ),
        )
        // 주유소처럼 "한 달 예산에서" 쓰는 곳이면 그렇게 (날마다 보는 것에서 빠진다)
        if (type == EntryType.SPEND) autoMonthly(newId)
        return category
    }

    /**
     * 취소·환불: 나눠 낸 결제가 취소되면 생활비에서는 내 몫만큼만 돌려받은 것으로 (전액이면 남은 받을 돈도 닫는다).
     * 원래 결제는 같은 앱·같은 금액(또는 이름이 겹치는) 최근 90일 지출에서 찾는다.
     */
    /**
     * 승인취소의 원래 결제: 90일 안, 같은 앱이거나 가게 이름이 닮은 지출 중 금액이 가장 가까운 것.
     * [exact]면 금액이 같고 아직 취소되지 않은 것만 (자동으로 환불할 때).
     */
    private suspend fun refundOriginalLocked(p: ParsedPayment, exact: Boolean = true): EntryEntity? {
        val date = p.postedAt.toLocalDate()
        val key = CategoryGuesser.key(p.label)
        val within = dao.entriesBetweenNow(date.minusDays(90).toEpochDay(), date.toEpochDay())
        val refunds = within.filter { it.type == EntryType.REFUND.name }
        return within
            .filter { enumOr(it.type, EntryType.SPEND).spendLike && it.amount >= p.amount && (!exact || it.amount == p.amount) }
            .filter { it.packageName == p.packageName || (key.length >= 2 && CategoryGuesser.key(it.label).let { k -> k.isNotEmpty() && (k in key || key in k) }) }
            // 이미 같은 금액으로 취소된 결제는 빼고
            .filter { o -> !exact || refunds.none { r -> r.amount == o.amount && r.id > o.id && (r.packageName == o.packageName || CategoryGuesser.key(r.label) == CategoryGuesser.key(o.label)) } }
            .minWithOrNull(compareBy<EntryEntity>({ kotlin.math.abs(it.amount - p.amount) }, { -it.epochDay }))
    }

    private suspend fun insertRefund(p: ParsedPayment) {
        val before = dao.maxEntryId() ?: 0L
        insertFromPayment(p, EntryType.REFUND)
        var refund = dao.entryNow(dao.maxEntryId() ?: return).takeIf { it?.id ?: 0 > before } ?: return
        val original = refundOriginalLocked(p, exact = false) ?: return
        // 돌려받는 돈은 낸 자산으로, 분류도 원래 결제 그대로
        refund = refund.copy(accountId = original.accountId ?: refund.accountId, acctGuess = original.accountId == null && refund.acctGuess, category = original.category, label = if (refund.nameUnknown) original.label else refund.label)
        dao.updateEntry(refund)
        val share = original.share ?: return
        val mine = share * p.amount / original.amount
        val full = p.amount == original.amount && dao.allEntriesNow().none { it.settleFor == original.id }
        dao.updateEntry(refund.copy(share = mine, settleFor = if (full) original.id else null))
    }

    /** 가게 이름이 아니라 앱·결제 수단 이름이라 더 나은 이름이 오면 바꿀 것 ("카카오페이", "토스", "송금") */
    /**
     * 같은 돈을 알린 새 알림의 가게 이름이 지금 기록 이름보다 나은지:
     * 지금 이름이 흐릿하고(앱 이름·결제대행사) 새 이름은 또렷하거나, 둘 다 또렷한데 지금 것은 은행 앱이 적은 것이고 새 것은 카드·페이 앱 것.
     */
    private fun betterName(e: EntryEntity, oldApp: String?, p: ParsedPayment, newApp: String?): Boolean {
        if (p.label.isBlank() || p.nameUnknown || com.simbio.don.notify.Merchants.isGateway(p.label)) return false
        if (genericLabel(e.copy(label = p.label, nameUnknown = false), newApp)) return false
        if (genericLabel(e, oldApp) || com.simbio.don.notify.Merchants.isGateway(e.label)) return true
        if (com.simbio.don.notify.Merchants.same(e.label, p.label)) return p.label.length > e.label.length
        val bank = com.simbio.don.notify.InstitutionKind.BANK
        val oldBank = com.simbio.don.notify.Institutions.all.any { it.kind == bank && e.packageName in it.packages }
        val newBank = com.simbio.don.notify.Institutions.all.any { it.kind == bank && p.packageName in it.packages }
        return oldBank && !newBank
    }

    private fun genericLabel(e: EntryEntity, displayName: String?): Boolean {
        if (e.nameUnknown) return true
        val k = CategoryGuesser.key(e.label)
        if (displayName != null && CategoryGuesser.key(displayName) == k) return true
        return listOf("카카오페이", "네이버페이", "토스", "삼성페이", "페이코", "송금", "결제", "출금", "입금", "체크카드", "신용카드").any { CategoryGuesser.key(it) == k }
    }

    /** [accountId] 자산에 카드·계좌 끝자리를 기억한다 (다른 자산이 이미 가진 끝자리면 그대로 둔다) */
    private suspend fun learnTailLocked(accountId: Long, tail: String?) {
        tail ?: return
        val all = dao.accountsNow()
        if (all.any { tail in com.simbio.don.notify.AccountHints.parse(it.tails) }) return
        all.firstOrNull { it.id == accountId }?.let { a ->
            dao.saveAccount(a.copy(tails = com.simbio.don.notify.AccountHints.encode(com.simbio.don.notify.AccountHints.parse(a.tails) + tail)))
        }
    }

    /**
     * 같은 돈을 두 앱이 알렸을 때 (체크카드 승인 + 은행 출금, 페이 결제 + 카드 승인, 토스 송금 + 은행 출금):
     * 두 번 적지 않고 이미 적힌 기록 하나로 둔다. 어느 자산인지는 더 확실한 쪽을 따른다 —
     * 신용카드 승인이면 그 카드, 은행·카드 앱에 이은 자산이면 그 자산 (앞 기록이 짐작이었을 때).
     * 가게 이름도 더 나은 쪽으로, 끝자리는 그 자산 것으로 기억한다. 합쳤으면 true.
     * 둘 다 확실한데 서로 다른 자산이면 진짜 두 번 낸 것일 수 있어 합치지 않는다 (확인함으로).
     */
    private suspend fun mergeDuplicateLocked(p: ParsedPayment, entryId: Long): Boolean {
        val e0 = dao.entryNow(entryId) ?: return false
        if (e0.type == EntryType.TRANSFER.name) return false
        if (p.packageName in e0.mergedFrom.split(',')) return false
        // 카드 앱은 "취소", 은행 앱은 "입금"으로 같은 환불을 알린다: 입금으로 먼저 적었으면 환불로
        val e = if (p.action == RuleAction.REFUND && e0.type == EntryType.INCOME.name) {
            e0.copy(type = EntryType.REFUND.name, category = CategoryGuesser.guess(e0.label, learned()).name)
        } else e0
        val accounts = dao.accountsNow().filter { !it.hidden }
        val newApp = accounts.firstOrNull { it.packageName == p.packageName }
        val oldApp = accounts.firstOrNull { it.packageName == e.packageName }
        val oldSure = e.accountId != null && !e.acctGuess && (oldApp?.id == e.accountId || e.rawText?.let { com.simbio.don.notify.AccountHints.tail(it) }?.let { t -> accounts.any { it.id == e.accountId && t in com.simbio.don.notify.AccountHints.parse(it.tails) } } == true)
        val newTail = com.simbio.don.notify.AccountHints.tail(p.rawText)
        val credit = if (p.action == RuleAction.INCOME) null else com.simbio.don.notify.CreditCards.company(p.packageName, p.rawText)
        val newSure: Long? = when {
            newTail != null -> accounts.firstOrNull { newTail in com.simbio.don.notify.AccountHints.parse(it.tails) }?.id
            else -> null
        } ?: when {
            credit != null -> cardAccount(credit, p.packageName, newTail)
            // 체크카드 승인은 카드 앱이 알려도 통장 돈이라 앱에 이은 카드를 따르지 않는다
            "체크" in p.rawText -> null
            newApp != null -> newApp.id
            else -> null
        }
        var updated = e
        when {
            newSure != null && !oldSure -> updated = updated.copy(accountId = newSure, acctGuess = false)
            newSure != null && oldSure && newSure != e.accountId -> return false
        }
        // 이름: 더 정확한 쪽으로 — 앞 기록이 앱 이름·결제대행사(토스페이·VAN)처럼 흐릿하거나,
        // 은행 앱이 가게 이름을 줄여 적었고(코레일유통주식) 카드·월렛 앱이 가게를 제대로 적었으면 그쪽
        val rules = dao.appRulesNow().associateBy { it.packageName }
        if (betterName(e, rules[e.packageName]?.displayName, p, rules[p.packageName]?.displayName)) {
            val learnedCats = learned()
            val oldGuess = CategoryGuesser.guess(e.label, learnedCats)
            val guess = CategoryGuesser.guess(p.label, learnedCats)
            // 분류는 앞 이름으로 짐작만 했던 것(사용자가 고르지 않은 것)일 때만 새 이름으로
            val auto = e.category == Category.ETC.name || e.category == oldGuess.name
            updated = updated.copy(
                label = p.label.take(40),
                nameUnknown = false,
                category = if (auto && guess != Category.ETC && e.type != EntryType.INCOME.name) guess.name else updated.category,
            )
        }
        // 어느 앱 알림을 합쳤는지 (같은 앱이 또 알리면 다른 결제로)
        updated = updated.copy(mergedFrom = (e.mergedFrom.split(',').filter { it.isNotBlank() } + p.packageName).distinct().joinToString(","))
        if (updated != e0) dao.updateEntry(updated)
        // 끝자리 기억: 두 알림의 끝자리 모두 정해진 자산 것으로 (체크카드 끝자리는 그 통장 것)
        updated.accountId?.let { id ->
            if (!updated.acctGuess) {
                learnTailLocked(id, e.rawText?.let { com.simbio.don.notify.AccountHints.tail(it) })
                learnTailLocked(id, newTail)
            }
        }
        return true
    }

    /** 고정 지출과 이름·날짜로 짝을 못 찾았지만 사용자가 고정 지출이라고 한 것: 금액이 가장 가까운 고정 지출로 */
    private suspend fun insertFixedPlain(p: ParsedPayment) {
        val date = p.postedAt.toLocalDate()
        val f = dao.fixedExpensesNow().minByOrNull { kotlin.math.abs(it.amount - p.amount) }
        val cycle = cycleAt(date)?.second
        if (f != null && cycle != null) {
            applyFixedPayment(f, cycle, p, strict = false)
            return
        }
        dao.insertEntry(
            EntryEntity(
                epochDay = date.toEpochDay(),
                amount = p.amount,
                label = f?.name ?: p.label,
                type = EntryType.FIXED.name,
                source = EntrySource.NOTIFICATION.name,
                packageName = p.packageName,
                postedAtEpochSecond = p.postedAt.epochSecond(),
                category = f?.category ?: Category.BILLS.name,
                accountId = accountFor(p.packageName) ?: f?.accountId ?: mainAccount(),
                acctGuess = accountFor(p.packageName) == null && f?.accountId == null && ambiguous(),
                minuteOfDay = p.postedAt.hour * 60 + p.postedAt.minute,
                fixedId = f?.id,
            ),
        )
    }

    suspend fun resolveReview(item: ReviewItemEntity, resolution: ReviewResolution) = locked {
        resolveReviewLocked(item, resolution)
    }

    /** [writeLock]을 쥔 상태에서만 부른다 (Mutex는 다시 잠글 수 없음) */
    private suspend fun resolveReviewLocked(item: ReviewItemEntity, resolution: ReviewResolution) {
        // 두 번 눌러도 한 번만
        if (dao.reviewItemsNow().none { it.id == item.id }) return
        val p = item.toParsed()
        when (resolution) {
            ReviewResolution.APPLY_SPEND -> insertFromPayment(p, EntryType.SPEND)
            ReviewResolution.APPLY_REFUND -> insertRefund(p)
            ReviewResolution.APPLY_EXCEPTION -> insertFromPayment(p, EntryType.EXCEPTION)
            ReviewResolution.APPLY_FIXED -> if (!recordFixedFromPayment(p)) insertFixedPlain(p)
            ReviewResolution.DISMISS -> Unit
        }
        dao.deleteReview(item)
    }

    // ── 결산 ─────────────────────────────────────────────────

    /**
     * 주간 결산. [returnIds]는 사용자가 고른 반품 물건 (null이면 자동으로 고른다).
     * 자동 결산이면 확인함을 먼저 정리하고, 정리된 지출로 초과액을 다시 계산한다.
     */
    suspend fun settle(pending: PendingWeek, now: LocalDateTime, returnIds: Set<Long>? = null) = locked {
        val s = dao.settingsNow() ?: return@locked
        val cycles = dao.cyclesNow()
        val i = cycles.indexOfFirst { it.nominal == pending.nominal }
        if (i < 0) return@locked
        val c = cycles[i]
        val week = pending.result
        // 이미 결산한 주 (버튼 두 번 누름 등)
        if (dao.settledWeeksNow(c.nominal).any { it.weekIndex == week.week.index }) return@locked
        val auto = Settlement.mustAutoSettle(week.week.end, now)
        if (auto) resolveLeftoverReviews(week.week.end)
        val result = weekResultNow(c, cycleOf(c, cycles.getOrNull(i - 1), s.payDay), week.week.index) ?: week
        settleMocks(result.week.start, result.week.end, result.overspent, returnIds, result.savedBps)
        dao.markSettled(settledOf(c.nominal, week.week.index, now, auto, result))
        earnMilesLocked(c.nominal, week.week.index, result, now.toLocalDate())
    }

    private fun settledOf(nominal: String, index: Int, now: LocalDateTime, auto: Boolean, r: WeekResult?) = SettledWeekEntity(
        nominal = nominal,
        weekIndex = index,
        settledAtEpochSecond = now.epochSecond(),
        auto = auto,
        budget = r?.budget ?: 0,
        spent = r?.spent ?: 0,
        savedBps = r?.savedBps ?: -1,
        overspent = r?.overspent ?: 0,
    )

    private suspend fun weekResultNow(c: CycleEntity, cycle: PayCycle, index: Int): WeekResult? {
        val entries = dao.entriesBetweenNow(cycle.start.toEpochDay(), cycle.end.toEpochDay())
        val plan = planNow(c, cycle, entries)
        val ledger = ledgerOf(plan, entries, dao.plansNow())
        return ledger.results().getOrNull(index)
    }

    /**
     * 정오 자동 결산 때 확인함에 남은 그 주 알림: 중복 의심은 버리고, 고정 지출 의심은 아직 안 적은 고정 지출이면
     * 고정 지출로, 환불은 환불로, 나머지는 지출로 반영.
     */
    private suspend fun resolveLeftoverReviews(weekEnd: LocalDate) {
        val limit = weekEnd.plusDays(1).atStartOfDay().epochSecond()
        // 비서가 묻는 것(입금·이체 등)은 사용자가 골라야 적는다 — 결산 때 저절로 지출로 넣지 않는다
        dao.reviewItemsNow().filter { it.postedAtEpochSecond < limit && it.reason != ReviewReason.ASK.name }.forEach { item ->
            val resolution = when (item.reason) {
                // 짝이 되는 지출이 이미 반영돼 있다
                ReviewReason.POSSIBLE_DUPLICATE.name -> ReviewResolution.DISMISS
                ReviewReason.LOOKS_LIKE_FIXED_EXPENSE.name ->
                    if (fixedAlreadyPaid(item.amount, item.postedAtEpochSecond.toLocalDateTime().toLocalDate())) ReviewResolution.APPLY_SPEND else ReviewResolution.APPLY_FIXED
                else -> if (item.action == RuleAction.REFUND.name) ReviewResolution.APPLY_REFUND else ReviewResolution.APPLY_SPEND
            }
            resolveReviewLocked(item, resolution)
        }
    }

    /** 이 금액에 가장 가까운 고정 지출이 그날 근처에 이미 결제 확인됐는지 (자동으로만 적어 둔 건 아직 아님) */
    private suspend fun fixedAlreadyPaid(amount: Long, date: LocalDate): Boolean {
        val f = dao.fixedExpensesNow().minByOrNull { kotlin.math.abs(it.amount - amount) } ?: return true
        val cycle = cycleAt(date)?.second ?: return true
        return dao.entriesBetweenNow(cycle.start.toEpochDay(), cycle.end.toEpochDay()).any {
            it.fixedId == f.id && it.source != EntrySource.RECURRING.name && kotlin.math.abs(it.epochDay - date.toEpochDay()) <= FIXED_MATCH_DAYS
        }
    }

    // ── 카테고리 예산·저축 목표 ───────────────────────────────

    val categoryBudgets: Flow<Map<Category, Long>> = dao.categoryBudgets().map { l -> l.associate { Category.of(it.category) to it.amount } }

    suspend fun saveCategoryBudgets(budgets: Map<Category, Long>) =
        dao.replaceCategoryBudgets(budgets.filterValues { it > 0 }.map { (c, a) -> CategoryBudgetEntity(c.name, a) })

    val goals: Flow<List<SavingsGoalEntity>> = dao.goals()

    suspend fun addGoal(name: String, target: Long, icon: String, today: LocalDate) {
        val order = (dao.goalsNow().maxOfOrNull { it.sortOrder } ?: -1) + 1
        dao.saveGoal(SavingsGoalEntity(name = name.take(30), target = target, icon = icon, createdAtEpochDay = today.toEpochDay(), sortOrder = order))
    }

    suspend fun updateGoal(g: SavingsGoalEntity) = dao.saveGoal(g)

    /** 목표 지우기: 넣은 돈 기록도 지워 아낀 돈은 다시 넣을 수 있게 된다 */
    suspend fun deleteGoal(g: SavingsGoalEntity) = locked {
        dao.deleteGoalMoves(g.id)
        dao.deleteGoal(g)
    }

    val goalMoves: Flow<List<GoalMoveEntity>> = dao.goalMoves()

    // ── 지난달 성적표 ─────────────────────────────────────────

    /** 지난달(월급날 기준) 성적표. 지난달이 없으면 null */
    suspend fun lastMonthReport(): com.simbio.don.budget.MonthReport? {
        val s = dao.settingsNow() ?: return null
        val cs = dao.cyclesNow()
        if (cs.size < 2) return null
        fun entriesOf(p: com.simbio.don.budget.CyclePlan) = suspend {
            dao.entriesBetweenNow(p.cycle.start.toEpochDay(), p.cycle.end.toEpochDay()).mapNotNull { runCatching { it.toEntry() }.getOrNull() }
        }
        val plan = Summaries.plan(s.payDay, cs, 1)
        val before = if (cs.size >= 3) entriesOf(Summaries.plan(s.payDay, cs, 2))() else null
        return com.simbio.don.budget.MonthReports.of(plan, entriesOf(plan)(), before)
    }

    // ── 더치페이 정산 ──────────────────────────────────────────

    /** 최근 넉 달 기록으로 만든 정산 장부. [dismissed]: "아니에요"로 다시 안 물을 기록 */
    fun splitBook(dismissed: Flow<Set<Long>>, today: LocalDate = LocalDate.now()): Flow<SplitBook> =
        combine(dao.entriesBetween(today.minusDays(120).toEpochDay(), today.plusDays(400).toEpochDay()), dismissed) { list, d ->
            Splits.book(list, d)
        }

    suspend fun splitBookNow(dismissed: Set<Long> = emptySet(), today: LocalDate = LocalDate.now()): SplitBook =
        Splits.book(dao.entriesBetweenNow(today.minusDays(120).toEpochDay(), today.plusDays(400).toEpochDay()), dismissed)

    /** 들어온 돈 [income]은 [target]의 정산 — 수입에서 빼고 그 통장 잔액에만 */
    suspend fun settleWith(target: EntryEntity, income: EntryEntity) = locked {
        val now = dao.entryNow(income.id) ?: return@locked
        dao.updateEntry(
            now.copy(type = EntryType.TRANSFER.name, toAccountId = now.accountId, accountId = null, settleFor = target.id, sentOut = false, linkState = 0),
        )
    }

    /** 현금 등으로 받음 (기록된 입금이 없을 때): 받은 통장을 고르면 그 잔액에 더한다 */
    suspend fun settleDirect(target: EntryEntity, amount: Long, accountId: Long?, date: LocalDate): Long = locked {
        if (amount <= 0) return@locked 0L
        dao.insertEntry(
            EntryEntity(
                epochDay = date.toEpochDay(),
                amount = amount,
                label = "정산 받음",
                type = EntryType.TRANSFER.name,
                source = EntrySource.MANUAL.name,
                memo = target.label,
                toAccountId = accountId,
                settleFor = target.id,
            ),
        )
    }

    /** 남은 받을 돈은 안 받기로 — 그만큼 내 몫(내 지출)이 된다 */
    suspend fun forgiveSplit(target: EntryEntity) = locked {
        val e = dao.entryNow(target.id) ?: return@locked
        val received = dao.allEntriesNow().filter { it.settleFor == e.id }.sumOf { it.amount }
        dao.updateEntry(e.copy(share = (e.amount - received).coerceIn(0, e.amount)))
    }

    /** 정산으로 묶은 것을 되돌린다: 입금이면 다시 수입으로, 직접 적은 것이면 지운다 */
    suspend fun unsettle(receipt: EntryEntity) = locked {
        val e = dao.entryNow(receipt.id) ?: return@locked
        if (e.source == EntrySource.MANUAL.name && e.label == "정산 받음") dao.deleteEntry(e) else dao.updateEntry(unlinked(e).copy(linkState = 2))
    }

    /** 보낼 돈을 보냄 — 고른 통장에서 나간다 */
    suspend fun markPaid(owe: EntryEntity, accountId: Long?) = locked {
        val e = dao.entryNow(owe.id) ?: return@locked
        dao.updateEntry(e.copy(owe = false, accountId = accountId))
    }

    /** 보낼 돈 [owe]를 송금 [out]으로 보냈다: 송금 기록이 그 지출(내 몫)이 된다 — 날짜·내용·분류는 보낼 돈 것으로 */
    suspend fun payWith(owe: EntryEntity, out: EntryEntity) = locked {
        val o = dao.entryNow(owe.id) ?: return@locked
        val t = dao.entryNow(out.id) ?: return@locked
        transaction {
            dao.updateEntry(
                t.copy(
                    epochDay = o.epochDay, label = o.label, type = o.type, category = o.category, sub = o.sub,
                    memo = listOf(o.memo, "${t.label}에게 보냄").filter { it.isNotBlank() }.joinToString(" · "),
                    sentOut = false, people = o.people,
                ),
            )
            dao.deleteEntry(o)
        }
    }

    private fun asIncome(e: EntryEntity) =
        e.copy(type = EntryType.INCOME.name, accountId = e.toAccountId, toAccountId = null, settleFor = null)

    /** 정산 짝 풀기: 받은 입금은 다시 수입, 보낸 송금은 다시 송금 지출, 환불은 짝만 푼다 */
    private fun unlinked(e: EntryEntity): EntryEntity = when {
        e.type == EntryType.REFUND.name -> e.copy(settleFor = null)
        e.type == EntryType.TRANSFER.name && e.accountId != null && e.toAccountId == null ->
            e.copy(type = EntryType.SPEND.name, settleFor = null, sentOut = true)
        else -> asIncome(e)
    }

    /** [entryId]에 묶인 정산을 푼다 (나눠 낸 기록을 지우거나 나눠 내기를 껐을 때) */
    private suspend fun releaseReceipts(entryId: Long) {
        val receipts = dao.allEntriesNow().filter { it.settleFor == entryId }
        receipts.forEach { r ->
            if (r.source == EntrySource.MANUAL.name && r.label == "정산 받음") dao.deleteEntry(r) else dao.updateEntry(unlinked(r).copy(linkState = 0))
        }
    }

    /** 목표에 넣기. [source]: 아낀 돈에서 / 따로 생긴 돈 */
    suspend fun putIntoGoal(goalId: Long, amount: Long, source: GoalSource, today: LocalDate) = locked {
        if (amount <= 0) return@locked
        dao.insertGoalMove(GoalMoveEntity(goalId = goalId, epochDay = today.toEpochDay(), amount = amount, source = source.name))
    }

    /** 목표에서 빼기: 아낀 돈에서 넣었던 만큼은 아낀 돈으로 돌아가고, 나머지는 따로 생긴 돈에서 뺀다 */
    suspend fun takeFromGoal(goalId: Long, amount: Long, today: LocalDate) = locked {
        if (amount <= 0) return@locked
        val mine = dao.goalMovesNow().filter { it.goalId == goalId }
        val total = mine.sumOf { it.amount }.coerceAtLeast(0)
        val out = minOf(amount, total)
        val fromSaved = minOf(out, mine.filter { it.source == GoalSource.SAVED.name }.sumOf { it.amount }.coerceAtLeast(0))
        val day = today.toEpochDay()
        if (fromSaved > 0) dao.insertGoalMove(GoalMoveEntity(goalId = goalId, epochDay = day, amount = -fromSaved, source = GoalSource.SAVED.name))
        if (out - fromSaved > 0) dao.insertGoalMove(GoalMoveEntity(goalId = goalId, epochDay = day, amount = -(out - fromSaved), source = GoalSource.EXTRA.name))
    }

    /** 목표에 통장 잇기 (null이면 떼기). 이으면 그 통장 잔액이 목표에 모은 돈 */
    suspend fun linkGoal(goalId: Long, accountId: Long?) {
        val g = dao.goalsNow().firstOrNull { it.id == goalId } ?: return
        dao.saveGoal(g.copy(accountId = accountId))
    }

    /** 목표를 이루고 실제로 썼어요 — 모은 돈은 쓴 것으로 남는다 */
    suspend fun useGoal(goalId: Long, today: LocalDate) {
        val g = dao.goalsNow().firstOrNull { it.id == goalId } ?: return
        dao.saveGoal(g.copy(used = true, achievedAtEpochDay = g.achievedAtEpochDay ?: today.toEpochDay()))
    }

    // ── 자산 ─────────────────────────────────────────────────

    val accounts: Flow<List<AccountEntity>> = dao.accounts()

    /**
     * 자산 저장. 있던 자산을 고치며 [balance](지금 잔액)를 주면 지금까지 적은 기록은 그대로 두고 잔액만 그 금액으로 맞춘다:
     * 점검한 적 있는 모으는 통장은 오늘 점검으로(넣은 돈은 그대로), 다른 자산은 처음 잔액을 그만큼 옮겨서.
     */
    suspend fun saveAccount(input: AccountEntity, balance: Long? = null, today: LocalDate = LocalDate.now()): Long {
        val stored = if (input.id != 0L) dao.accountsNow().firstOrNull { it.id == input.id } else null
        var a = input
        var checkToday: Long? = null
        if (stored != null && balance != null) {
            val checks = dao.assetChecksNow().filter { it.accountId == stored.id }
            val current = AccountBalances.compute(listOf(stored), dao.allEntriesNow(), checks, today).single().balance
            val grows = enumOr(input.type, AccountType.ETC).grows
            a = when {
                current == balance -> input.copy(opening = stored.opening)
                grows && checks.isNotEmpty() -> input.copy(opening = stored.opening).also { checkToday = balance }
                else -> input.copy(opening = stored.opening + (balance - current)).also { if (grows) checkToday = balance }
            }
        }
        val order = if (a.id == 0L) (dao.accountsNow().maxOfOrNull { it.sortOrder } ?: -1) + 1 else a.sortOrder
        // 한 앱의 알림은 한 자산으로만
        if (a.packageName != null) {
            dao.accountsNow().filter { it.id != a.id && it.packageName == a.packageName }.forEach { dao.saveAccount(it.copy(packageName = null)) }
        }
        val id = dao.saveAccount(a.copy(name = a.name.take(20), sortOrder = order))
        // 새 모으는 통장은 시작 금액을 첫 점검으로
        if (a.id == 0L && enumOr(a.type, AccountType.ETC).grows) {
            dao.insertAssetCheck(AssetCheckEntity(accountId = id, epochDay = today.toEpochDay(), value = a.opening))
        }
        // 고칠 때 upsert는 -1을 돌려주므로 원래 id로
        checkToday?.let { dao.insertAssetCheck(AssetCheckEntity(accountId = a.id, epochDay = today.toEpochDay(), value = it)) }
        return id
    }

    /** 자산 지우기. 그 자산으로 적은 기록은 남기고 자산만 비운다 */
    /** 자산 점검 한 줄: [added]는 이번에 넣은 돈, [value]는 넣은 뒤 지금 금액 */
    data class AssetCheckInput(val accountId: Long, val added: Long, val value: Long)

    /**
     * 월급날 자산 점검: 모으는 통장마다 넣은 돈은 [fromAccountId]에서 옮긴 이체로 적고, 지금 금액을 남긴다.
     * 지금 금액과 (지난 금액 + 넣은 돈)의 차이가 그동안 불어나거나 줄어든 돈이다.
     */
    suspend fun checkAssets(inputs: List<AssetCheckInput>, fromAccountId: Long?, today: LocalDate = LocalDate.now()) = locked {
        val accounts = dao.accountsNow().associateBy { it.id }
        transaction {
            inputs.forEach { i ->
                val a = accounts[i.accountId] ?: return@forEach
                if (i.added > 0) {
                    dao.insertEntry(
                        EntryEntity(
                            epochDay = today.toEpochDay(),
                            amount = i.added,
                            label = "${a.name}에 넣기",
                            type = EntryType.TRANSFER.name,
                            source = EntrySource.MANUAL.name,
                            category = Category.ETC.name,
                            memo = "자산 점검",
                            accountId = fromAccountId?.takeIf { it != a.id },
                            toAccountId = a.id,
                        ),
                    )
                }
                dao.insertAssetCheck(AssetCheckEntity(accountId = a.id, epochDay = today.toEpochDay(), value = i.value.coerceAtLeast(0)))
            }
        }
    }

    suspend fun deleteAccount(a: AccountEntity) = locked {
        dao.deleteAssetChecksOf(a.id)
        dao.detachAccountFrom(a.id)
        dao.detachAccountTo(a.id)
        dao.detachAccountFixed(a.id)
        dao.deleteAccount(a)
    }

    fun entriesOfAccount(id: Long): Flow<List<EntryEntity>> = dao.entriesOfAccount(id)

    /** 위젯 '최근 기록' (0.51): 오늘까지 적힌 기록 [limit]개, 최신순 (지난 달 것도) */
    suspend fun recentEntries(today: LocalDate, limit: Int): List<EntryEntity> = dao.recentNow(today.toEpochDay(), limit)

    // ── 전체 검색 ─────────────────────────────────────────────

    fun search(query: String): Flow<List<EntryEntity>> {
        val q = query.trim().replace(",", "").removeSuffix("원")
        return if (q.isEmpty()) flowOf(emptyList()) else dao.search(q)
    }

    // ── 백업·복원 ─────────────────────────────────────────────

    /** 처음 설정을 마쳤는지 (자동 백업이 빈 가계부로 예전 백업을 밀어내지 않게) */
    suspend fun isSetUp(): Boolean = dao.settingsNow() != null

    /** 모든 기록을 JSON 한 덩어리로 (이 폰 안에서 파일로 저장한다) */
    suspend fun exportBackup(now: LocalDateTime): String = Backup.encode(
        Backup.Data(
            settings = listOfNotNull(dao.settingsNow()),
            fixed = dao.allFixed(),
            cycles = dao.allCycles(),
            entries = dao.allEntriesNow(),
            reviews = dao.allReviews(),
            rules = dao.allRules(),
            settled = dao.allSettled(),
            categoryRules = dao.categoryRulesNow(),
            mocks = dao.mockPurchasesNow(),
            houses = dao.allHouses(),
            categoryBudgets = dao.allCategoryBudgets(),
            goals = dao.goalsNow(),
            accounts = dao.accountsNow(),
            categoryDefs = dao.categoryDefsNow(),
            subcategories = dao.subcategoriesNow(),
            installments = dao.allInstallments(),
            recurringIncomes = dao.recurringIncomesNow(),
            mileTx = dao.mileTxNow(),
            gamePlays = dao.gamePlaysNow(),
            assetChecks = dao.assetChecksNow(),
            plans = dao.plansNow(),
            goalMoves = dao.goalMovesNow(),
            fxRates = dao.fxRatesNow(),
            appEvents = dao.appEventsNow(),
            wishes = dao.wishesNow(),
            moveRules = dao.moveRulesNow(),
            notifRules = dao.notifRulesNow(),
        ),
        now,
    )

    /** 백업으로 지금 기록을 모두 바꾼다. 파일이 잘못됐으면 아무것도 바꾸지 않고 예외 */
    suspend fun restoreBackup(json: String) {
        val d = Backup.decode(json)
        locked {
            transaction {
                dao.wipeSettings(); dao.wipeFixed(); dao.wipeCycles(); dao.wipeEntries(); dao.wipeReviews(); dao.wipeIncome()
                dao.wipeRules(); dao.wipeSeen(); dao.wipeSettled(); dao.wipeCategoryRules(); dao.wipeMocks(); dao.wipeHouses()
                dao.wipeCategoryBudgets(); dao.wipeGoals(); dao.wipeAccounts()
                dao.wipeCategoryDefs(); dao.wipeSubcategories(); dao.wipeInstallments(); dao.wipeRecurringIncomes(); dao.wipeMileTx()
                dao.wipeGamePlays(); dao.wipeAssetChecks(); dao.wipePlans(); dao.wipeGoalMoves()
                dao.wipeFxRates(); dao.wipeBalanceGaps(); dao.wipeAppEvents(); dao.wipeWishes(); dao.wipeMoveRules(); dao.wipeNotifRules()
                dao.putSettings(d.settings); dao.putFixed(d.fixed); dao.putCycles(d.cycles); dao.putEntries(d.entries)
                dao.putReviews(d.reviews); dao.putRules(d.rules); dao.putSettled(d.settled); dao.putCategoryRules(d.categoryRules)
                dao.putMocks(d.mocks); dao.putHouses(d.houses); dao.putCategoryBudgets(d.categoryBudgets); dao.putGoals(d.goals)
                dao.putAccounts(d.accounts)
                dao.putCategoryDefs(d.categoryDefs); dao.putSubcategories(d.subcategories); dao.putInstallments(d.installments)
                dao.putRecurringIncomes(d.recurringIncomes); dao.putMileTx(d.mileTx)
                dao.putGamePlays(d.gamePlays); dao.putAssetChecks(d.assetChecks); dao.putPlans(d.plans); dao.putGoalMoves(d.goalMoves)
                dao.putFxRates(d.fxRates); dao.putAppEvents(d.appEvents); dao.putWishes(d.wishes); dao.putMoveRules(d.moveRules); dao.putNotifRules(d.notifRules)
            }
            Category.register(dao.categoryDefsNow().map { it.toCategory() })
        }
    }

    private suspend fun transaction(block: suspend () -> Unit) {
        val database = db
        if (database != null) database.withTransaction { block() } else block()
    }

    // ── 알림 규칙 ─────────────────────────────────────────────

    suspend fun saveRule(rule: AppRule) = dao.saveAppRule(rule.toEntity())
    suspend fun deleteRule(pkg: String) = dao.deleteAppRule(pkg)

    companion object {
        /** 뷰티샵 예약 내용 앞에 붙는 글자 */
        const val LOOK_PAYLOAD = "look:"

        /** 돈이 나가고 들어오는 자산 종류 (모으는 통장·투자 빼고) */
        private val SPENDABLE = setOf(AccountType.BANK.name, AccountType.CASH.name, AccountType.CARD.name, AccountType.ETC.name)

        /** 내 계좌끼리 옮긴 돈 기록 이름 */
        const val SELF_TRANSFER_LABEL = "내 계좌 이체"

        /** 한쪽만 본 내 계좌 이체에 다른 쪽 알림을 합치는 기간 (일) */
        const val MOVE_ABSORB_DAYS = 3L

        /** 반대쪽 알림과 저절로 짝짓는 시간 (초) — 이보다 멀면 묻는다 */
        const val MOVE_PAIR_SECONDS = 30L * 60
        const val HELD_LABEL = "맡은 돈 (친구 돈)"

        /** 환율이 어디서 왔는지 */
        const val FX_EXCHANGE = "EXCHANGE"
        const val FX_PUBLIC = "PUBLIC"
        const val FX_MANUAL = "MANUAL"

        /** 잔액 맞추기로 남기는 기록 이름 */
        const val ALIGN_LABEL = "생활비 맞춤 (통장 기준)"
        val FIX_LABELS = setOf("빠진 지출 (잔액 맞춤)", "빠진 입금 (잔액 맞춤)", "더 센 지출 (잔액 맞춤)", ALIGN_LABEL)

        /** 한 줄 분석·정기 결제 찾기에 보는 날 수 */
        const val RECENT_DAYS = 100L

        fun typeLabel(t: EntryType): String = when (t) {
            EntryType.SPEND -> "지출"
            EntryType.REFUND -> "환불"
            EntryType.EXCEPTION -> "예외 지출"
            EntryType.INCOME -> "수입"
            EntryType.FIXED -> "고정 지출"
            EntryType.TRANSFER -> "이체"
        }

        @Volatile private var instance: DonRepository? = null
        fun get(context: Context): DonRepository = instance ?: synchronized(this) {
            instance ?: DonDatabase.get(context).let { d -> DonRepository(d.dao(), d) }.also { instance = it }
        }

        @androidx.annotation.VisibleForTesting
        fun resetForTests() = synchronized(this) {
            instance = null
            DonDatabase.resetForTests()
        }
    }
}
