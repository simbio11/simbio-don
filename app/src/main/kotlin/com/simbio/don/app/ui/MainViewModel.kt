package com.simbio.don.app.ui

import android.app.Application
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.simbio.don.app.data.DonRepository
import com.simbio.don.app.data.EntryEntity
import com.simbio.don.app.data.HomeState
import com.simbio.don.app.data.MonthView
import com.simbio.don.app.data.ReviewItemEntity
import com.simbio.don.app.data.ReviewResolution
import com.simbio.don.game.ItemKind
import com.simbio.don.notify.AppRule
import com.simbio.don.app.weather.WeatherService
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.sync.withLock
import com.simbio.don.app.calendar.CalEvent
import com.simbio.don.app.calendar.DeviceCalendar
import com.simbio.don.app.calendar.PhoneCalendar
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalDateTime

/** 앱 첫 상태: 아직 모름 / 초기 설정 필요 / 준비됨 */
sealed interface AppState {
    data object Loading : AppState
    data object NeedsOnboarding : AppState
    data class Ready(val home: HomeState) : AppState
}

class MainViewModel(app: Application) : AndroidViewModel(app) {
    private val repo = DonRepository.get(app)

    /** 날짜·시각이 바뀌면 다시 계산하도록 1분마다 */
    private val clock = MutableStateFlow(LocalDateTime.now())

    init {
        viewModelScope.launch {
            repo.dailyUpkeep(LocalDateTime.now())
            while (true) {
                delay(60_000)
                val now = LocalDateTime.now()
                // 날짜가 바뀌면 월급날·고정 지출 확인
                if (now.toLocalDate() != clock.value.toLocalDate()) repo.dailyUpkeep(now)
                clock.value = now
            }
        }
    }

    fun refreshClock() {
        val now = LocalDateTime.now()
        clock.value = now
        viewModelScope.launch {
            repo.dailyUpkeep(now)
            // 예전 알림 기록 정리 (잔액을 금액으로 적은 것·가린 계좌번호 이름) + 정산 짝 다시 보기
            runCatching { repo.tidyUp(now.toLocalDate()) }
        }
        refreshWeather()
        pcSchedule()
        // 해외 결제가 있으면 오늘 환율 (켜 둔 때만)
        viewModelScope.launch { runCatching { com.simbio.don.app.fx.FxRates.refreshIfNeeded(getApplication()) } }
    }

    /** 창밖 날씨 (null = 끔 또는 아직 모름 → 맑음) */
    val weather = MutableStateFlow(WeatherService.cached(app))

    fun refreshWeather() = viewModelScope.launch { weather.value = WeatherService.refresh(getApplication()) }

    fun setWeatherCity(name: String?) {
        WeatherService.setCity(getApplication(), name)
        weather.value = null
        refreshWeather()
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    val state: StateFlow<AppState> = repo.settings
        .flatMapLatest { s ->
            if (s == null) flowOf(AppState.NeedsOnboarding)
            else repo.home(clock).map { h -> if (h == null) AppState.NeedsOnboarding else AppState.Ready(h) }
        }
        .flowOn(Dispatchers.Default).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), AppState.Loading)

    val settings = repo.settings.flowOn(Dispatchers.Default).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)
    val fixedExpenses = repo.fixedExpenses.flowOn(Dispatchers.Default).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())
    val reviewItems = repo.reviewItems.flowOn(Dispatchers.Default).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())
    val appRules = repo.appRules.flowOn(Dispatchers.Default).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())
    val seenApps = repo.seenApps.flowOn(Dispatchers.Default).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    // 내역·통계: 고른 달 (null = 이번 달)
    val cycles = repo.cycles.flowOn(Dispatchers.Default).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    /** 달마다 요약 (월별 추이·모은 돈) */
    val summaries = repo.summaries(clock).flowOn(Dispatchers.Default).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val categoryBudgets = repo.categoryBudgets.flowOn(Dispatchers.Default).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyMap())

    fun saveCategoryBudgets(b: Map<com.simbio.don.budget.Category, Long>) = viewModelScope.launch { repo.saveCategoryBudgets(b) }

    val goals = repo.goals.flowOn(Dispatchers.Default).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    fun addGoal(name: String, target: Long, icon: String) = viewModelScope.launch { repo.addGoal(name, target, icon, clock.value.toLocalDate()) }

    fun updateGoal(g: com.simbio.don.app.data.SavingsGoalEntity) = viewModelScope.launch { repo.updateGoal(g) }

    fun deleteGoal(g: com.simbio.don.app.data.SavingsGoalEntity) = viewModelScope.launch { repo.deleteGoal(g) }

    fun putIntoGoal(goalId: Long, amount: Long, source: com.simbio.don.app.data.GoalSource) =
        viewModelScope.launch { repo.putIntoGoal(goalId, amount, source, clock.value.toLocalDate()) }

    fun takeFromGoal(goalId: Long, amount: Long) = viewModelScope.launch { repo.takeFromGoal(goalId, amount, clock.value.toLocalDate()) }

    fun linkGoal(goalId: Long, accountId: Long?) = viewModelScope.launch { repo.linkGoal(goalId, accountId) }

    fun useGoal(goalId: Long) = viewModelScope.launch { repo.useGoal(goalId, clock.value.toLocalDate()) }

    val goalMoves = repo.goalMoves.flowOn(Dispatchers.Default).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())
    private val selectedNominal = MutableStateFlow<String?>(null)

    @OptIn(ExperimentalCoroutinesApi::class)
    val month: StateFlow<MonthView?> = combine(selectedNominal, repo.cycles, clock) { sel, cs, t -> Triple(sel, cs, t) }
        .flatMapLatest { (sel, cs, t) ->
            val nominal = sel?.takeIf { n -> cs.any { it.nominal == n } } ?: cs.firstOrNull()?.nominal
            if (nominal == null) flowOf(null) else repo.month(nominal, t.toLocalDate())
        }
        .flowOn(Dispatchers.Default).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    /** [delta] = -1 지난달, +1 다음 달 */
    fun moveMonth(delta: Int) {
        val cs = cycles.value
        val current = month.value?.nominal ?: return
        val i = cs.indexOfFirst { it.nominal == current }
        // cycles는 최신순
        cs.getOrNull(i - delta)?.let { selectedNominal.value = it.nominal }
    }

    fun resetMonth() {
        selectedNominal.value = null
    }

    fun pickMonth(nominal: String) {
        selectedNominal.value = nominal
    }

    val learned = repo.learnedCount.flowOn(Dispatchers.Default).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), 0)
    suspend fun learnedMap() = repo.learned()
    fun resetLearned() = viewModelScope.launch { repo.resetLearned() }

    /** [learned]: 알림 기록 이름을 고쳐 같은 앱 기록도 고친 수 (0이면 없음) */
    fun save(draft: EntryDraft, existing: EntryEntity?, learned: (Int) -> Unit = {}) = viewModelScope.launch {
        if (existing == null && draft.months > 1) {
            repo.addInstallment(
                draft.date, draft.amount, draft.months, draft.label, draft.category, draft.sub, draft.memo, draft.accountId, draft.minuteOfDay,
            )
            draft.planId?.let { repo.completePlan(it, null, draft.amount, draft.date) }
        } else if (existing == null) {
            val id = repo.addManual(
                draft.date, draft.amount, draft.label, draft.type, draft.category, draft.memo,
                draft.accountId, draft.toAccountId, draft.minuteOfDay, LocalDateTime.now(), draft.sub,
                share = draft.share, people = draft.people, owe = draft.owe, want = draft.want,
            )
            draft.bucket?.let { repo.setEntryBucket(id, it) }
            // 계획에서 "썼어요"로 적었거나 고른 계획이 있으면 그 계획과 잇는다 (계획과 실제를 견줌), 아니면 맞는 계획을 찾아 잇는다
            (draft.linkPlanId ?: draft.planId)?.let { repo.completePlan(it, id, draft.share ?: draft.amount, draft.date) } ?: repo.autoLinkPlans()
            // 나눠 냈거나 보낼 돈이면 이미 들어오거나 나간 돈과 정산 짝을
            if (draft.share != null || draft.owe) repo.autoMatch()
        } else {
            // 사용자가 고친 기록은 AI가 다시 바꾸지 않는다
            com.simbio.don.app.ai.NotifJudge.userDecided(getApplication(), listOf(existing.id))
            val n = repo.updateEntry(
                existing.copy(
                    epochDay = draft.date.toEpochDay(),
                    amount = draft.amount,
                    label = draft.label.ifBlank { existing.label },
                    type = draft.type.name,
                    category = draft.category.name,
                    memo = draft.memo,
                    accountId = if (draft.owe) null else if (existing.settleFor != null) existing.accountId else draft.accountId,
                    toAccountId = if (draft.type == com.simbio.don.budget.EntryType.TRANSFER) draft.toAccountId else null,
                    minuteOfDay = draft.minuteOfDay,
                    sub = draft.sub,
                    share = draft.share?.takeIf { it in 0 until draft.amount },
                    people = draft.people,
                    owe = draft.owe,
                    want = draft.want,
                    bucket = draft.bucket,
                ),
                existing,
                draft.applyToSameLabel,
            )
            if (n > 0) learned(n)
            // 고른 계획으로 바꾸기: 이어져 있던 계획은 풀고(다시 저절로 잇지 않게) 새 계획과 잇는다
            draft.unlinkPlanId?.let { repo.rejectPlanMatch(it, existing.id) }
            draft.linkPlanId?.let { repo.completePlan(it, existing.id, draft.share ?: draft.amount, draft.date) }
            // 나눠 냈다고 고치면 내 몫으로 계획과 다시 견준다
            if (draft.share != existing.share || draft.amount != existing.amount) {
                repo.autoLinkPlans()
                repo.autoMatch()
            }
            if (draft.owe != existing.owe) repo.autoMatch()
        }
        pcSchedule()
    }

    // ── PC로 보내기 (생활관리 데스크탑, 켤 때만) — 앱을 열 때마다·기록할 때 (pc/PcAuto, 자동은 2분에 한 번까지) ──
    private fun pcSchedule(force: Boolean = false, wait: Long = 3_000) =
        com.simbio.don.app.pc.PcAuto.trigger(getApplication(), force, wait)

    /** 앱 화면으로 돌아올 때마다 (MainActivity.onResume) */
    fun pcOnResume() = pcSchedule(wait = 1_500)

    /** 설정의 '지금 보내기' */
    fun pcSendNow() = pcSchedule(force = true, wait = 0)

    suspend fun lastMonthReport() = withContext(Dispatchers.Default) { repo.lastMonthReport() }

    fun setDailyCategories(names: Set<String>) = viewModelScope.launch { repo.setDailyCategories(names) }

    // ── 더치페이 정산 ──
    private val splitPrefs = app.getSharedPreferences("splits", android.content.Context.MODE_PRIVATE)
    private val dismissedHints = MutableStateFlow(
        splitPrefs.getStringSet("dismissed", emptySet()).orEmpty().mapNotNull { it.toLongOrNull() }.toSet(),
    )
    val splits = repo.splitBook(dismissedHints).flowOn(Dispatchers.Default).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), com.simbio.don.app.data.SplitBook.Empty)

    /** "아니에요": 이 입금·송금은 다시 안 묻는다 (최근 300개만 기억) */
    fun dismissSplitHint(key: Long) {
        val next = (dismissedHints.value + key).sortedDescending().take(300).toSet()
        dismissedHints.value = next
        splitPrefs.edit().putStringSet("dismissed", next.map { it.toString() }.toSet()).apply()
    }

    fun settleWith(target: EntryEntity, income: EntryEntity) = viewModelScope.launch { repo.settleWith(target, income) }
    fun settleDirect(target: EntryEntity, amount: Long, accountId: Long?) = viewModelScope.launch { repo.settleDirect(target, amount, accountId, LocalDate.now()) }
    val incomeQuestions = repo.incomeQuestions().flowOn(Dispatchers.Default).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())
    fun explainIncome(e: EntryEntity, kind: DonRepository.IncomeKind, targetId: Long? = null) =
        viewModelScope.launch { repo.explainIncome(e.id, kind, targetId) }
    val pet = repo.pet.flowOn(Dispatchers.Default).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), com.simbio.don.game.PetState())
    fun petAct(actionId: String, done: (Result<com.simbio.don.game.CareAction>) -> Unit) = viewModelScope.launch { done(repo.petAct(actionId)) }
    fun confirmAutoLink(e: EntryEntity) = viewModelScope.launch { repo.confirmAutoLink(e.id) }
    fun forgiveSplit(target: EntryEntity) = viewModelScope.launch { repo.forgiveSplit(target) }
    fun unsettle(receipt: EntryEntity) = viewModelScope.launch { repo.unsettle(receipt) }
    fun markPaid(owe: EntryEntity, accountId: Long?) = viewModelScope.launch { repo.markPaid(owe, accountId) }
    fun payWith(owe: EntryEntity, out: EntryEntity) = viewModelScope.launch { repo.payWith(owe, out) }

    // ── 자산 ──
    val accountBalances = repo.accountBalances.flowOn(Dispatchers.Default).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    fun entriesBetween(from: LocalDate, to: LocalDate) = repo.entriesBetweenDays(from, to)

    fun saveAccount(a: com.simbio.don.app.data.AccountEntity, balance: Long? = null) = viewModelScope.launch {
        val saved = repo.saveAccount(a, balance)
        // 등록한 알림 정보(앱·끝 번호·글자)로 최근의 짐작 기록도 이 통장으로
        repo.applyHints(if (a.id != 0L) a.id else saved)
    }

    fun deleteAccount(a: com.simbio.don.app.data.AccountEntity) = viewModelScope.launch { repo.deleteAccount(a) }

    fun checkAssets(inputs: List<com.simbio.don.app.data.DonRepository.AssetCheckInput>, from: Long?) =
        viewModelScope.launch { repo.checkAssets(inputs, from, LocalDate.now()) }

    fun entriesOfAccount(id: Long) = repo.entriesOfAccount(id).flowOn(Dispatchers.Default)

    // ── 전체 검색 ──
    val searchQuery = MutableStateFlow("")

    @OptIn(ExperimentalCoroutinesApi::class)
    val searchResults: StateFlow<List<EntryEntity>> = searchQuery.flatMapLatest { repo.search(it) }
        .flowOn(Dispatchers.Default).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    // ── 백업 ──
    fun exportBackup(uri: Uri, done: (Boolean) -> Unit) = viewModelScope.launch(Dispatchers.IO) {
        val ok = runCatching {
            val json = repo.exportBackup(LocalDateTime.now())
            getApplication<Application>().contentResolver.openOutputStream(uri)?.use { it.write(json.toByteArray(Charsets.UTF_8)) }
                ?: error("파일을 열 수 없어요")
        }.isSuccess
        if (ok) com.simbio.don.app.backup.AutoBackup.markManual(getApplication())
        kotlinx.coroutines.withContext(Dispatchers.Main) { done(ok) }
    }

    /** 복원 결과: null = 성공, 아니면 이유 */
    /**
     * 백업 파일로 되살리기. PC Helios에 보낸 잠긴 백업(0.53)이면 [password]로 푼다 —
     * 없거나 틀리면 [needPassword](틀렸나)만 부르고 [done]은 안 부른다
     */
    fun restoreBackup(uri: Uri, password: String? = null, needPassword: (Boolean) -> Unit = {}, done: (String?) -> Unit) = viewModelScope.launch(Dispatchers.IO) {
        var ask: Boolean? = null
        val error = try {
            val text = getApplication<Application>().contentResolver.openInputStream(uri)?.use { it.readBytes().toString(Charsets.UTF_8) }
                ?: error("파일을 열 수 없어요")
            val json = com.simbio.don.app.backup.BackupCrypto.open(text, password)
            repo.restoreBackup(json)
            repo.dailyUpkeep(LocalDateTime.now())
            // 같은 암호로 다시 PC에 보낼 수 있게 (폰 키 저장소에만)
            if (password != null && password.length >= com.simbio.don.app.backup.BackupCrypto.MIN_PASSWORD && com.simbio.don.app.backup.BackupCrypto.isLocked(text)) {
                com.simbio.don.app.backup.BackupPassword.set(getApplication(), password)
            }
            null
        } catch (e: com.simbio.don.app.backup.BackupCrypto.NeedPassword) {
            ask = false
            null
        } catch (e: com.simbio.don.app.backup.BackupCrypto.WrongPassword) {
            ask = true
            null
        } catch (e: com.simbio.don.app.data.Backup.BadBackup) {
            e.message
        } catch (e: Exception) {
            "복원하지 못했어요"
        }
        kotlinx.coroutines.withContext(Dispatchers.Main) {
            val a = ask
            if (a != null) needPassword(a) else done(error)
        }
    }

    fun exportCsv(uri: Uri) = viewModelScope.launch(Dispatchers.IO) {
        val csv = repo.exportCsv()
        getApplication<Application>().contentResolver.openOutputStream(uri)?.use { it.write(csv.toByteArray(Charsets.UTF_8)) }
    }

    fun completeOnboarding(setup: OnboardingResult) = viewModelScope.launch {
        repo.completeOnboarding(
            setup.salary, setup.payDay, setup.fixed, setup.savings, setup.settlementDay, LocalDate.now(),
            setup.firstCycleBudget, setup.accounts, setup.look, setup.apps, setup.ownerName,
            askFirst = true,
        )
    }

    fun saveLook(look: com.simbio.don.game.CharacterLook) = viewModelScope.launch { repo.saveLook(look) }

    // ── 카테고리·소분류·할부·반복 수입 ──
    val customCategories = repo.customCategories.flowOn(Dispatchers.Default).stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())
    val subcategories = repo.subcategories.flowOn(Dispatchers.Default).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyMap())
    val recurringIncomes = repo.recurringIncomes.flowOn(Dispatchers.Default).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    fun addCategory(label: String, income: Boolean, icon: String, color: Long) = viewModelScope.launch { repo.addCategory(label, income, icon, color) }
    fun updateCategory(name: String, label: String, icon: String, color: Long) = viewModelScope.launch { repo.updateCategory(name, label, icon, color) }
    fun deleteCategory(name: String) = viewModelScope.launch { repo.deleteCategory(name) }
    fun addSubcategory(c: com.simbio.don.budget.Category, name: String) = viewModelScope.launch { repo.addSubcategory(c, name) }
    fun renameSubcategory(s: com.simbio.don.app.data.SubcategoryEntity, name: String) = viewModelScope.launch { repo.renameSubcategory(s, name) }
    fun deleteSubcategory(s: com.simbio.don.app.data.SubcategoryEntity) = viewModelScope.launch { repo.deleteSubcategory(s) }
    fun deleteInstallment(id: Long) = viewModelScope.launch { repo.deleteInstallment(id) }
    fun saveRecurringIncomes(items: List<com.simbio.don.app.data.RecurringIncomeEntity>) = viewModelScope.launch { repo.saveRecurringIncomes(items) }

    // ── Midas 몰 ──
    /** 장바구니 (앱을 닫으면 비워진다) */
    val cart = MutableStateFlow<List<com.simbio.don.game.CartLine>>(emptyList())

    // ── 마일·가게 ──
    fun depositMiles(n: Long) = viewModelScope.launch { repo.depositMiles(n) }
    fun withdrawMiles(n: Long) = viewModelScope.launch { repo.withdrawMiles(n) }
    fun moveHouse(level: com.simbio.don.game.HouseLevel, done: (Boolean) -> Unit) = viewModelScope.launch { done(repo.moveHouse(level)) }
    fun buyStorage(slot: com.simbio.don.game.Slot, done: (Boolean) -> Unit) = viewModelScope.launch { done(repo.buyStorage(slot)) }
    fun chooseInterior(part: com.simbio.don.game.Shop.Interior, theme: String, isDefault: Boolean, done: (Boolean) -> Unit) =
        viewModelScope.launch { done(repo.chooseInterior(part, theme, isDefault)) }
    fun applyLook(look: com.simbio.don.game.CharacterLook, payWithMiles: Boolean, done: (com.simbio.don.app.data.LookResult) -> Unit) =
        viewModelScope.launch { done(repo.applyLook(look, payWithMiles)) }

    /** 연간 통계에서 보는 해 */
    private val year = MutableStateFlow(LocalDate.now().year)

    @OptIn(ExperimentalCoroutinesApi::class)
    val yearView = year.flatMapLatest { repo.year(it) }.flowOn(Dispatchers.Default).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    fun pickYear(y: Int) { year.value = y }

    fun updateSettings(
        fixed: List<com.simbio.don.app.data.FixedExpenseEntity>,
        savings: Long,
        settlementDay: DayOfWeek,
        applyNow: Boolean,
        payDay: Int? = null,
    ) = viewModelScope.launch { repo.updateSettings(fixed, savings, settlementDay, applyNow, payDay) }

    private val _deleted = MutableStateFlow<EntryEntity?>(null)

    /** 방금 지운 기록 (되돌리기 안내용) */
    val deleted: StateFlow<EntryEntity?> = _deleted

    fun deleteEntry(e: EntryEntity) = viewModelScope.launch {
        repo.deleteEntry(e)
        _deleted.value = e
    }

    fun undoDelete() {
        val e = _deleted.value ?: return
        _deleted.value = null
        viewModelScope.launch { repo.restoreEntry(e) }
    }

    fun clearDeleted() {
        _deleted.value = null
    }

    suspend fun quickPicks() = clock.value.toLocalDate().let { d -> withContext(Dispatchers.Default) { repo.quickPicks(d) } }
    /** 기록 하나 (결제 확인 창에서 고치러 올 때) */
    suspend fun entry(id: Long) = repo.entryNow(id)

    suspend fun frequentCategories() = clock.value.toLocalDate().let { d -> withContext(Dispatchers.Default) { repo.frequentCategories(d) } }

    fun resolve(item: ReviewItemEntity, r: ReviewResolution) = viewModelScope.launch { repo.resolveReview(item, r) }

    fun settle(week: com.simbio.don.app.data.PendingWeek, returnIds: Set<Long>) =
        viewModelScope.launch { repo.settle(week, LocalDateTime.now(), returnIds) }

    fun buyMock(name: String, price: Long, kind: ItemKind, store: String?) =
        viewModelScope.launch { repo.buyMock(name, price, kind, store, LocalDate.now(), LocalDateTime.now()) }

    fun wishMock(name: String, price: Long, kind: ItemKind, store: String?) =
        viewModelScope.launch { repo.wishMock(name, price, kind, store, LocalDateTime.now()) }

    fun buyWished(id: Long) = viewModelScope.launch { repo.buyWished(id, LocalDateTime.now()) }

    fun giveUpWished(id: Long) = viewModelScope.launch { repo.giveUpWished(id) }

    fun recycle() = viewModelScope.launch { repo.recycle() }

    fun chooseTitle(title: String) = viewModelScope.launch { repo.chooseTitle(title) }

    fun saveOwnerName(name: String) = viewModelScope.launch { repo.saveOwnerName(name) }

    // ── 돈 나갈 계획 ──
    val plans = repo.plans.flowOn(Dispatchers.Default).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    /** 계획과 맞을 것 같은 결제 (물어볼 것) */
    val planHints = repo.planHints(LocalDate.now()).flowOn(Dispatchers.Default).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    fun confirmPlanHint(planId: Long, entryId: Long, people: Int?) = viewModelScope.launch { repo.confirmPlanHint(planId, entryId, people) }

    /** 아니에요 (저절로 이었던 것이면 풀기) */
    fun rejectPlanMatch(planId: Long, entryId: Long) = viewModelScope.launch { repo.rejectPlanMatch(planId, entryId) }
    fun setPlanEntries(planId: Long, ids: List<Long>) = viewModelScope.launch { repo.setPlanEntries(planId, ids) }

    /** 배운 내 통장끼리 이체 */
    val moveRules = repo.moveRules.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())
    fun forgetMoveRule(id: Long) = viewModelScope.launch { repo.forgetMoveRule(id) }
    fun forgetAccountWord(accountId: Long, rule: com.simbio.don.app.data.AccountWords.Rule) = viewModelScope.launch { repo.removeAccountWord(accountId, rule) }

    // ── AI 대화 (두 손가락으로 위로 밀면) ──
    private val harness = com.simbio.don.app.data.LedgerHarness(repo)
    private val agent = com.simbio.don.app.ai.AgentChat(harness, { req -> com.simbio.don.app.ai.Ai.turn(getApplication(), req) })
    val chatLines = MutableStateFlow<List<com.simbio.don.app.ai.ChatLine>>(emptyList())
    val chatBusy = MutableStateFlow(false)

    fun chatAsk(text: String) {
        if (text.isBlank() || chatBusy.value) return
        chatBusy.value = true
        chatLines.value = chatLines.value + com.simbio.don.app.ai.ChatLine.You(text.trim())
        viewModelScope.launch {
            try {
                agent.ask(text) { line -> chatLines.value = chatLines.value + line }
            } finally {
                chatBusy.value = false
            }
        }
    }

    fun chatClear() {
        if (chatBusy.value) return
        agent.clear()
        chatLines.value = emptyList()
    }

    /** 제안에 답하기: [apply]면 반영하고, 아니면 버린다 */
    fun chatAnswer(p: com.simbio.don.app.ai.ChatLine.Proposal, apply: Boolean) = viewModelScope.launch {
        if (p.state != 0) return@launch
        val a = p.action
        // 같은 제안을 두 번 누르지 않게 먼저 표시
        chatLines.value = chatLines.value.map { if (it is com.simbio.don.app.ai.ChatLine.Proposal && it.action.id == a.id) it.copy(state = 3) else it }
        val result: Result<String?> = if (!apply) Result.success(null) else runCatching { applyAction(a) }
        val note = result.getOrNull()
        val ok = apply && result.isSuccess && note != null
        chatLines.value = chatLines.value.map { if (it is com.simbio.don.app.ai.ChatLine.Proposal && it.action.id == a.id) it.copy(state = if (ok) 1 else 2, note = note.orEmpty()) else it }
        if (apply && !ok) {
            val why = result.exceptionOrNull()?.message ?: "그 기록을 찾지 못했어요"
            chatLines.value = chatLines.value + com.simbio.don.app.ai.ChatLine.Problem("적용하지 못했어요: $why")
        }
        agent.note(
            if (ok) "사용자가 제안 '${a.summary}'을 적용했어요" + (note?.takeIf { it.isNotBlank() }?.let { " ($it)" } ?: "")
            else "사용자가 제안 '${a.summary}'을 적용하지 않았어요",
        )
    }

    /** 제안 반영. 끝나면 덧붙일 한 줄 (없으면 빈 글, 못 했으면 null) */
    private suspend fun applyAction(a: com.simbio.don.app.data.AgentAction): String? {
        when (a.kind) {
            com.simbio.don.app.data.AgentAction.Kind.ADD -> {
                val type = a.type ?: com.simbio.don.budget.EntryType.SPEND
                val cat = a.category ?: if (type == com.simbio.don.budget.EntryType.INCOME) com.simbio.don.budget.Category.OTHER_INCOME else com.simbio.don.budget.Category.ETC
                save(EntryDraft(a.date ?: clock.value.toLocalDate(), a.amount ?: return null, a.label.orEmpty(), type, cat, "", false, accountId = a.accountId, toAccountId = a.toAccountId), null).join()
                return ""
            }
            com.simbio.don.app.data.AgentAction.Kind.EDIT -> {
                val e = repo.entryNow(a.entryId ?: return null) ?: return null
                val draft = EntryDraft(
                    a.date ?: java.time.LocalDate.ofEpochDay(e.epochDay), a.amount ?: e.amount, a.label ?: e.label,
                    a.type ?: runCatching { com.simbio.don.budget.EntryType.valueOf(e.type) }.getOrDefault(com.simbio.don.budget.EntryType.SPEND), a.category ?: com.simbio.don.budget.Category.of(e.category),
                    e.memo, false, a.accountId ?: e.accountId, a.toAccountId ?: e.toAccountId, e.minuteOfDay, e.sub,
                    share = e.share, people = e.people, owe = e.owe,
                    want = when (a.want) { null -> e.want; -1 -> null; else -> a.want },
                    bucket = when (a.bucket) { null -> e.bucket; -1 -> null; else -> a.bucket },
                )
                save(draft, e).join()
                // 통장을 골랐으면 사용자가 고를 때와 같은 길로 (짐작 표시를 지우고 알림 끝자리를 그 통장으로 배운다)
                a.accountId?.let { repo.chooseAccount(e.id, it) }
                return ""
            }
            com.simbio.don.app.data.AgentAction.Kind.DELETE -> {
                val e = repo.entryNow(a.entryId ?: return null) ?: return null
                repo.deleteEntry(e)
                return ""
            }
            com.simbio.don.app.data.AgentAction.Kind.CHANGE -> return (a.run ?: return null).invoke()
        }
    }

    // ── 비서: 애매한 알림은 묻고 적기, 기억한 알림 ──
    val askItems = repo.askItems.flowOn(Dispatchers.Default).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())
    fun answerAsk(item: com.simbio.don.app.data.ReviewItemEntity, g: com.simbio.don.app.data.AskGuess, remember: Boolean) =
        viewModelScope.launch {
            // 사용자가 답해 적은 기록은 AI가 다시 바꾸지 않는다
            com.simbio.don.app.ai.NotifJudge.userDecided(getApplication(), repo.answerAsk(item.id, g, remember))
            com.simbio.don.app.notify.PayConfirm.cancel(getApplication(), com.simbio.don.app.notify.PayConfirm.Key(true, item.id))
        }
    val notifRules = repo.notifRules.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())
    fun forgetNotifRule(id: Long) = viewModelScope.launch { repo.forgetNotifRule(id) }
    fun setNotifRuleAuto(r: com.simbio.don.app.data.NotifRuleEntity, auto: Boolean) = viewModelScope.launch { repo.setNotifRuleAuto(r, auto) }
    fun setAskFirst(on: Boolean) = viewModelScope.launch { repo.setAskFirst(on) }
    fun setMonthlyPlaces(places: List<String>) = viewModelScope.launch { repo.setMonthlyPlaces(places) }
    val findings = repo.findings(clock.value.toLocalDate()).flowOn(Dispatchers.Default).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    /** 어느 자산인지 없이 적힌 수입·지출 (자산 잔액에 안 들어감) */
    val unassigned = repo.unassignedEntries.flowOn(Dispatchers.Default).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    /** 자동 기록 상태: 확인할 결제들과 자동 기록률 */
    val autoState = repo.autoState().flowOn(Dispatchers.Default).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), DonRepository.AutoState(emptyList(), com.simbio.don.budget.AutoRate(0, 0)))

    fun confirmCategory(entryId: Long, category: com.simbio.don.budget.Category) = viewModelScope.launch { repo.confirmCategory(entryId, category) }

    val learnedRules = repo.learnedRules.flowOn(Dispatchers.Default).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())
    fun forgetLearned(key: String) = viewModelScope.launch { repo.forgetLearned(key) }
    fun unlinkApp(accountId: Long) = viewModelScope.launch { repo.unlinkApp(accountId) }
    fun forgetTail(accountId: Long, tail: String) = viewModelScope.launch { repo.forgetTail(accountId, tail) }

    /** 어느 통장에서 나갔는지·들어왔는지 골라 줄 기록 (자산 없이 적힌 것 + 앱이 짐작해 넣은 것) */
    val accountQuestions = repo.accountQuestions.flowOn(Dispatchers.Default).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    /** 사고 싶은 것 (7일 참기) */
    val wishes = repo.wishes.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    fun addWish(name: String, price: Long) = viewModelScope.launch {
        repo.addWish(name, price, today = clock.value.toLocalDate())
        com.simbio.don.app.notify.WishReminders.reschedule(getApplication())
    }

    fun buyWish(w: com.simbio.don.app.data.WishEntity) = viewModelScope.launch { repo.buyWish(w.id, null, clock.value.toLocalDate()) }
    fun skipWish(w: com.simbio.don.app.data.WishEntity) = viewModelScope.launch { repo.skipWish(w.id, clock.value.toLocalDate()) }
    fun deleteWish(w: com.simbio.don.app.data.WishEntity) = viewModelScope.launch { repo.deleteWish(w.id) }

    /** 이 기록의 통장을 새 내 통장으로 등록 (만든 통장 이름을 알려 준다) */
    fun registerNewAccount(e: EntryEntity, done: (String) -> Unit = {}) = viewModelScope.launch {
        val id = repo.registerNewAccount(e.id) ?: return@launch
        repo.accountsNow().firstOrNull { it.id == id }?.let { done(it.name) }
    }

    /** 내 계좌끼리 옮긴 것 같은 돈 */
    val moveQuestions = repo.moveQuestions(clock.value.toLocalDate()).flowOn(Dispatchers.Default).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    fun confirmMove(q: com.simbio.don.app.data.MoveQuestion, toAccountId: Long?, savings: Boolean) = viewModelScope.launch {
        com.simbio.don.app.ai.NotifJudge.userDecided(getApplication(), listOf(q.out.id))
        repo.confirmMove(q.out.id, q.into?.id, toAccountId, savings)
    }

    fun dismissMove(q: com.simbio.don.app.data.MoveQuestion) = viewModelScope.launch { repo.dismissMove(q.out.id, q.into?.id) }

    fun chooseAccount(entryId: Long, accountId: Long, rememberApp: Boolean, done: (Int) -> Unit = {}) = viewModelScope.launch {
        com.simbio.don.app.ai.NotifJudge.userDecided(getApplication(), listOf(entryId))
        done(repo.chooseAccount(entryId, accountId, rememberApp))
    }

    val balanceFixEntries = repo.balanceFixEntries.flowOn(Dispatchers.Default).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    fun keepBalanceDropFix(entryId: Long) = viewModelScope.launch { repo.keepBalanceDropFix(entryId) }

    // ── 실제 잔액 맞추기 ──
    val balanceGaps = repo.balanceGaps.flowOn(Dispatchers.Default).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    fun fixBalance(accountId: Long, diff: Long, how: com.simbio.don.app.data.DonRepository.BalanceFix) =
        viewModelScope.launch { repo.fixBalance(accountId, diff, how) }

    fun alignLiving(done: (Long) -> Unit = {}) = viewModelScope.launch { done(repo.alignLivingToBank()) }

    fun dismissBalanceGap(accountId: Long) = viewModelScope.launch { repo.dismissBalanceGap(accountId) }

    // ── 환율 ──
    val fxRates = repo.fxRates.flowOn(Dispatchers.Default).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    fun saveFxRate(currency: String, rate: Double) =
        viewModelScope.launch { repo.saveFxRate(currency, rate, com.simbio.don.app.data.DonRepository.FX_MANUAL) }

    /** 계획 저장. [toCalendar]면 폰 캘린더에도 하루 종일 일정으로 넣는다 (계획을 지우면 그 일정도 지움) */
    fun savePlan(p: com.simbio.don.app.data.PlanEntity, toCalendar: Boolean = false) = viewModelScope.launch {
        val c = getApplication<Application>()
        val eventId = if (toCalendar && p.eventId == null) {
            withContext(Dispatchers.IO) { PhoneCalendar.insert(c, p.label, java.time.LocalDate.ofEpochDay(p.epochDay), null, p.amount) }
        } else null
        repo.savePlan(if (eventId != null) p.copy(eventId = eventId, calendarOwned = true) else p)
        repo.autoLinkPlans()
        if (eventId != null) refreshCalendar()
    }

    fun deletePlan(id: Long) = viewModelScope.launch {
        val p = repo.planNow(id)
        repo.deletePlan(id)
        if (p?.calendarOwned == true && p.eventId != null) {
            withContext(Dispatchers.IO) { PhoneCalendar.delete(getApplication(), p.eventId) }
            refreshCalendar()
        }
    }
    fun setPlanMonthly(id: Long, monthly: Boolean) = viewModelScope.launch { repo.setPlanMonthly(id, monthly) }
    fun cancelPlan(id: Long, canceled: Boolean) = viewModelScope.launch { repo.cancelPlan(id, canceled) }
    fun linkPlan(id: Long, e: com.simbio.don.app.data.EntryEntity) = viewModelScope.launch { repo.linkPlan(id, e) }

    // ── 캘린더: 폰 캘린더(켰을 때만, 동기화는 폰 계정이) + 이 앱 안 캘린더 ──
    val calendarOn = MutableStateFlow(false)
    private val phoneEvents = MutableStateFlow<List<CalEvent>>(emptyList())
    val deviceCalendars = MutableStateFlow<List<DeviceCalendar>>(emptyList())
    val writeCalendarId = MutableStateFlow<Long?>(null)
    val shownCalendarIds = MutableStateFlow<Set<Long>?>(null)

    /** 캘린더 탭에서 보고 있는 달 */
    val calendarMonth = MutableStateFlow(java.time.YearMonth.now())

    /** 읽을 범위: 가계부 달·오늘 앞뒤 6주·캘린더 탭 달을 모두 덮게 */
    private val calendarRange = MutableStateFlow(LocalDate.now().minusDays(7) to LocalDate.now().plusDays(49))

    /** 날짜별 일정 (폰 + 앱 안) */
    val calendarEvents: StateFlow<Map<LocalDate, List<CalEvent>>> =
        combine(phoneEvents, repo.appEvents, calendarRange) { phone, local, range ->
            PhoneCalendar.byDay(phone + com.simbio.don.app.calendar.LocalCalendar.toEvents(local, range.first, range.second))
        }.flowOn(Dispatchers.Default).stateIn(viewModelScope, SharingStarted.Eagerly, emptyMap())

    /** 캘린더 탭 달력(앞뒤 주 포함)의 가계부 기록 */
    @OptIn(ExperimentalCoroutinesApi::class)
    val calendarEntries: StateFlow<List<EntryEntity>> = calendarMonth.flatMapLatest { ym ->
        val (from, to) = gridRange(ym)
        repo.entriesIn(from, to)
    }.flowOn(Dispatchers.Default).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    /** 달력 칸 (일요일부터 6주) */
    fun gridRange(ym: java.time.YearMonth): Pair<LocalDate, LocalDate> {
        val first = ym.atDay(1)
        val start = first.minusDays((first.dayOfWeek.value % 7).toLong())
        return start to start.plusDays(41)
    }

    fun showCalendarMonth(ym: java.time.YearMonth) {
        calendarMonth.value = ym
        refreshCalendar()
    }

    /** 일정 다시 읽기 */
    fun refreshCalendar() = viewModelScope.launch(Dispatchers.IO) { loadCalendar() }

    /** 한 번에 하나씩 (켜기와 다시 읽기가 겹쳐 옛 값을 쓰지 않게) */
    private val calendarLock = kotlinx.coroutines.sync.Mutex()

    private suspend fun loadCalendar() = calendarLock.withLock {
        val c = getApplication<Application>()
        val today = LocalDate.now()
        val viewed = month.value?.cycle
        val (gridFrom, gridTo) = gridRange(calendarMonth.value)
        val from = minOf(viewed?.start ?: today, today.minusDays(7), gridFrom)
        val to = maxOf(viewed?.end ?: today, today.plusDays(49), gridTo)
        calendarRange.value = from to to
        val on = PhoneCalendar.isOn(c)
        calendarOn.value = on
        writeCalendarId.value = PhoneCalendar.writeCalendarId(c)
        shownCalendarIds.value = PhoneCalendar.shownIds(c)
        val events = if (on) PhoneCalendar.events(c, from, to).values.flatten() else emptyList()
        deviceCalendars.value = if (on) PhoneCalendar.calendars(c) else emptyList()
        if (events != phoneEvents.value) {
            phoneEvents.value = events
            // 위젯 달력의 일정 점도
            com.simbio.don.app.widget.Widgets.refresh(c)
        }
    }

    /** 권한을 받은 뒤 켠다. 새 일정 넣을 곳을 안 골랐으면 구글 기본 캘린더(계정 이름과 같은 것) 먼저 */
    fun connectCalendar() = viewModelScope.launch(Dispatchers.IO) {
        val c = getApplication<Application>()
        PhoneCalendar.setOn(c, true)
        if (PhoneCalendar.writeCalendarId(c) == null) {
            val cals = PhoneCalendar.calendars(c).filter { it.writable }
            val pick = cals.firstOrNull { it.name == it.account && "@" in it.account } ?: cals.firstOrNull { "@" in it.account } ?: cals.firstOrNull()
            pick?.let { PhoneCalendar.setWriteCalendarId(c, it.id) }
        }
        loadCalendar()
    }

    /** 이 앱 안에만 있는 일정 수 (폰 캘린더를 이었으면 구글로 옮기자고 권한다) */
    val appEventCount: StateFlow<Int> = repo.appEvents.map { it.size }
        .stateIn(viewModelScope, SharingStarted.Eagerly, 0)

    /**
     * 앱 안 일정을 모두 새 일정 넣을 캘린더(구글)로 옮긴다 — 넣은 것만 앱 안에서 지우고 예산도 새 일정에 잇는다.
     * 구글 캘린더에 들어가면 폰 캘린더 앱·하루판에도 보인다 (docs/41). [done]은 (옮긴 수, 못 옮긴 수).
     */
    fun moveAppEventsToPhone(done: (Int, Int) -> Unit = { _, _ -> }) = viewModelScope.launch {
        val c = getApplication<Application>()
        val target = writeCalendarId.value?.takeIf { calendarOn.value } ?: withContext(Dispatchers.IO) { PhoneCalendar.writeCalendarId(c) }
        if (target == null || !PhoneCalendar.isOn(c)) { done(0, repo.appEventsNow().size); return@launch }
        var moved = 0
        var failed = 0
        for (a in repo.appEventsNow()) {
            val id = withContext(Dispatchers.IO) { PhoneCalendar.insert(c, com.simbio.don.app.calendar.LocalCalendar.draftOf(a), target) }
            if (id == null) { failed++; continue }
            repo.repointPlans(com.simbio.don.app.calendar.LocalCalendar.eventId(a.id), id)
            repo.deleteAppEvent(a.id)
            moved++
        }
        if (moved > 0) {
            repo.autoLinkPlans()
            com.simbio.don.app.notify.EventReminders.reschedule(c)
        }
        loadCalendar()
        done(moved, failed)
    }

    fun disconnectCalendar() {
        PhoneCalendar.setOn(getApplication(), false)
        refreshCalendar()
    }

    fun setCalendarShown(id: Long, shown: Boolean) {
        val c = getApplication<Application>()
        val all = deviceCalendars.value.map { it.id }.toSet()
        val now = PhoneCalendar.shownIds(c) ?: all
        PhoneCalendar.setShownIds(c, if (shown) now + id else now - id)
        refreshCalendar()
    }

    fun setWriteCalendar(id: Long) {
        PhoneCalendar.setWriteCalendarId(getApplication(), id)
        writeCalendarId.value = id
    }

    /** 일정에 쓸 돈 정하기 → 돈 나갈 계획 (이번 주 오늘 몫에서 미리 빠짐) */
    fun budgetEvent(e: CalEvent, amount: Long) = viewModelScope.launch {
        repo.budgetForEvent(e.eventId, e.title, e.startDate, amount)
        repo.autoLinkPlans()
    }

    /** 새 일정이 들어갈 캘린더: 폰 캘린더를 이었고 넣을 곳이 있으면 거기, 아니면 앱 안 */
    fun defaultTarget(): Long = writeCalendarId.value?.takeIf { calendarOn.value } ?: com.simbio.don.app.calendar.LocalCalendar.CALENDAR_ID

    /** 일정 넣기 (+ 쓸 돈을 적었으면 예산도). 못 넣으면 false */
    fun addCalendarEvent(date: LocalDate, title: String, minuteOfDay: Int?, budget: Long?, done: (Boolean) -> Unit = {}) =
        saveEvent(null, com.simbio.don.app.calendar.EventDraft(title, date, minuteOfDay, memo = PhoneCalendar.budgetMemo(budget)), defaultTarget(), budget, done)

    /**
     * 일정 만들기·고치기. [target]은 새 일정의 캘린더 (앱 안이면 LocalCalendar.CALENDAR_ID).
     * [budget]이 있으면 그 일정(시작 날)에 쓸 돈으로 계획을 만들거나 금액을 바꾼다. 날을 옮기면 안 쓴 예산도 따라간다.
     */
    fun saveEvent(existing: CalEvent?, draft: com.simbio.don.app.calendar.EventDraft, target: Long, budget: Long?, done: (Boolean) -> Unit = {}) =
        viewModelScope.launch {
            val c = getApplication<Application>()
            val local = existing?.local ?: (target == com.simbio.don.app.calendar.LocalCalendar.CALENDAR_ID)
            val id: Long? = when {
                existing == null && local -> repo.saveAppEvent(null, draft)
                existing == null -> withContext(Dispatchers.IO) { PhoneCalendar.insert(c, draft, target) }
                local -> repo.saveAppEvent(com.simbio.don.app.calendar.LocalCalendar.entityId(existing.eventId), draft)
                else -> existing.eventId.takeIf { withContext(Dispatchers.IO) { PhoneCalendar.update(c, existing.eventId, draft) } }
            }
            if (id != null) {
                if (existing != null) repo.movePlansOfEvent(id, existing.startDate, draft.startDate)
                if (budget != null) repo.budgetForEvent(id, draft.title, draft.startDate, budget)
                repo.autoLinkPlans()
                if (local) com.simbio.don.app.notify.EventReminders.reschedule(c)
            }
            loadCalendar()
            done(id != null)
        }

    /** 일정 지우기 (안 쓴 그 일정 예산도) */
    fun deleteEvent(e: CalEvent, done: (Boolean) -> Unit = {}) = viewModelScope.launch {
        val c = getApplication<Application>()
        val ok = if (e.local) {
            repo.deleteAppEvent(com.simbio.don.app.calendar.LocalCalendar.entityId(e.eventId)); true
        } else {
            withContext(Dispatchers.IO) { PhoneCalendar.delete(c, e.eventId) }
        }
        if (ok) {
            repo.deletePlansOfEvent(e.eventId)
            if (e.local) com.simbio.don.app.notify.EventReminders.reschedule(c)
        }
        loadCalendar()
        done(ok)
    }

    fun planMatches(plans: List<com.simbio.don.app.data.PlanEntity>, entries: List<com.simbio.don.app.data.EntryEntity>) = repo.planMatches(plans, entries)

    fun addFixedExpense(name: String, amount: Long, day: Int?) = viewModelScope.launch { repo.addFixedExpense(name, amount, day) }

    /** 미니게임 한 판 기록 → 실제로 받은 마일 */
    fun playGame(game: com.simbio.don.game.MiniGame, score: Int, reward: Long, granted: (Long) -> Unit) =
        viewModelScope.launch { granted(repo.playGame(game, score, reward, LocalDate.now())) }
    fun discard(ids: Set<Long>) = viewModelScope.launch { repo.discard(ids) }

    fun updateSalary(amount: Long) = viewModelScope.launch { repo.updateSalary(amount) }
    fun setMonthBudget(amount: Long) = viewModelScope.launch { repo.setMonthBudget(amount, clock.value) }

    fun dismissSalaryNotice() = viewModelScope.launch { repo.dismissSalaryNotice() }

    fun saveRule(rule: AppRule) = viewModelScope.launch { repo.saveRule(rule) }
    fun deleteRule(pkg: String) = viewModelScope.launch { repo.deleteRule(pkg) }
}
