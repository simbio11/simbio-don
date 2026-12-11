package com.simbio.don.app.data

import org.json.JSONArray
import org.json.JSONObject
import java.time.LocalDateTime

/**
 * 백업 파일 (JSON). 이 폰 안에서 사용자가 고른 곳에 저장하고, 어디로도 보내지 않는다.
 * 확인함(정리 안 한 결제 알림)도 담아 복원해도 잃지 않게 한다. 입금 기록·알림 보낸 앱 목록은 담지 않는다.
 */
object Backup {
    const val FORMAT = "dont-backup"
    /** 2: 직접 만든 카테고리·소분류·할부·반복 수입 (0.10), 3: 마일·집 꾸밈·뷰티샵 (0.11), 4: 칭호·미니게임 (0.12), 5: 자산 점검 (0.13), 6: 돈 나갈 계획·내 이름 (0.14) */
    const val VERSION = 15

    data class Data(
        val settings: List<SettingsEntity>,
        val fixed: List<FixedExpenseEntity>,
        val cycles: List<CycleEntity>,
        val entries: List<EntryEntity>,
        val reviews: List<ReviewItemEntity> = emptyList(),
        val rules: List<AppRuleEntity>,
        val settled: List<SettledWeekEntity>,
        val categoryRules: List<CategoryRuleEntity>,
        val mocks: List<MockPurchaseEntity>,
        val houses: List<HouseEntity>,
        val categoryBudgets: List<CategoryBudgetEntity>,
        val goals: List<SavingsGoalEntity>,
        val accounts: List<AccountEntity>,
        val categoryDefs: List<CategoryDefEntity> = emptyList(),
        val subcategories: List<SubcategoryEntity> = emptyList(),
        val installments: List<InstallmentEntity> = emptyList(),
        val recurringIncomes: List<RecurringIncomeEntity> = emptyList(),
        val mileTx: List<MileTxEntity> = emptyList(),
        val gamePlays: List<GamePlayEntity> = emptyList(),
        val assetChecks: List<AssetCheckEntity> = emptyList(),
        val plans: List<PlanEntity> = emptyList(),
        val goalMoves: List<GoalMoveEntity> = emptyList(),
        val fxRates: List<FxRateEntity> = emptyList(),
        val appEvents: List<AppEventEntity> = emptyList(),
        val wishes: List<WishEntity> = emptyList(),
        val moveRules: List<MoveRuleEntity> = emptyList(),
        val notifRules: List<NotifRuleEntity> = emptyList(),
    )

    class BadBackup(message: String) : Exception(message)

    fun encode(d: Data, now: LocalDateTime): String = JSONObject().apply {
        put("format", FORMAT)
        put("version", VERSION)
        put("createdAt", now.toString())
        put("settings", arr(d.settings) { o, x ->
            o.put("payDay", x.payDay); o.put("settlementDay", x.settlementDay); o.put("savings", x.savings)
            o.putOpt("pendingSettlementDay", x.pendingSettlementDay); o.put("subSeeded", x.subSeeded)
            o.put("milesSeeded", x.milesSeeded); o.putOpt("growEpochDay", x.growEpochDay); o.putOpt("ownerName", x.ownerName)
            o.put("dailyCategories", x.dailyCategories); o.put("askFirst", x.askFirst); o.put("monthlyPlaces", x.monthlyPlaces)
            o.put("classifyRules", x.classifyRules)
        })
        put("fixed", arr(d.fixed) { o, x ->
            o.put("id", x.id); o.put("name", x.name); o.put("amount", x.amount); o.putOpt("day", x.day)
            o.putOpt("accountId", x.accountId); o.put("category", x.category); o.putOpt("lastDueEpochDay", x.lastDueEpochDay)
        })
        put("cycles", arr(d.cycles) { o, x ->
            o.put("nominal", x.nominal); o.put("salary", x.salary); o.put("startEpochDay", x.startEpochDay)
            o.put("settlementDay", x.settlementDay); o.put("savings", x.savings); o.put("fixedTotal", x.fixedTotal)
            o.putOpt("budgetOverride", x.budgetOverride); o.put("salarySource", x.salarySource); o.put("noticeShown", x.noticeShown)
            o.put("budgetAdjust", x.budgetAdjust)
        })
        put("entries", arr(d.entries) { o, x ->
            o.put("id", x.id); o.put("epochDay", x.epochDay); o.put("amount", x.amount); o.put("label", x.label)
            o.put("type", x.type); o.put("source", x.source); o.putOpt("packageName", x.packageName)
            o.putOpt("postedAtEpochSecond", x.postedAtEpochSecond); o.put("category", x.category); o.put("memo", x.memo)
            o.putOpt("accountId", x.accountId); o.putOpt("toAccountId", x.toAccountId); o.putOpt("minuteOfDay", x.minuteOfDay)
            o.putOpt("fixedId", x.fixedId); o.putOpt("sub", x.sub); o.putOpt("installmentId", x.installmentId)
            o.putOpt("installmentNo", x.installmentNo); o.putOpt("incomeId", x.incomeId)
            o.putOpt("share", x.share); o.putOpt("people", x.people); o.putOpt("settleFor", x.settleFor); o.put("owe", x.owe)
            o.putOpt("fxText", x.fxText); o.put("fxGuess", x.fxGuess); o.put("linkState", x.linkState); o.put("acctGuess", x.acctGuess)
            o.putOpt("want", x.want); o.put("moveState", x.moveState); o.putOpt("bucket", x.bucket); o.put("mergedFrom", x.mergedFrom)
        })
        put("reviews", arr(d.reviews) { o, x ->
            o.put("id", x.id); o.put("packageName", x.packageName); o.put("action", x.action); o.put("amount", x.amount)
            o.put("label", x.label); o.put("postedAtEpochSecond", x.postedAtEpochSecond); o.put("rawText", x.rawText)
            o.put("reason", x.reason); o.putOpt("relatedEntryId", x.relatedEntryId); o.put("guess", x.guess); o.put("pattern", x.pattern)
        })
        put("rules", arr(d.rules) { o, x ->
            o.put("packageName", x.packageName); o.put("displayName", x.displayName); o.put("enabled", x.enabled)
            o.put("keywordRules", x.keywordRules)
            x.merchantSpot?.let { o.put("merchantSpot", it) }
        })
        put("settled", arr(d.settled) { o, x ->
            o.put("nominal", x.nominal); o.put("weekIndex", x.weekIndex); o.put("settledAtEpochSecond", x.settledAtEpochSecond)
            o.put("auto", x.auto); o.put("budget", x.budget); o.put("spent", x.spent); o.put("savedBps", x.savedBps)
            o.put("overspent", x.overspent)
        })
        put("categoryRules", arr(d.categoryRules) { o, x -> o.put("labelKey", x.labelKey); o.put("category", x.category) })
        put("mocks", arr(d.mocks) { o, x ->
            o.put("id", x.id); o.put("name", x.name); o.put("price", x.price); o.put("kind", x.kind); o.putOpt("store", x.store)
            o.put("epochDay", x.epochDay); o.put("status", x.status); o.put("createdAtEpochSecond", x.createdAtEpochSecond)
            o.putOpt("payload", x.payload); o.putOpt("grade", x.grade)
        })
        put("houses", arr(d.houses) { o, x ->
            o.put("level", x.level); o.put("characterName", x.characterName); o.put("look", x.look)
            o.put("setup", x.setup); o.put("owned", x.owned); o.put("freeMakeover", x.freeMakeover); o.put("pet", x.pet)
            o.put("title", x.title)
        })
        put("categoryBudgets", arr(d.categoryBudgets) { o, x -> o.put("category", x.category); o.put("amount", x.amount) })
        put("goals", arr(d.goals) { o, x ->
            o.put("id", x.id); o.put("name", x.name); o.put("target", x.target); o.put("icon", x.icon)
            o.put("createdAtEpochDay", x.createdAtEpochDay); o.put("sortOrder", x.sortOrder)
            o.putOpt("achievedAtEpochDay", x.achievedAtEpochDay); o.put("used", x.used); o.putOpt("accountId", x.accountId)
        })
        put("accounts", arr(d.accounts) { o, x ->
            o.put("id", x.id); o.put("name", x.name); o.put("type", x.type); o.put("opening", x.opening)
            o.put("sortOrder", x.sortOrder); o.put("hidden", x.hidden); o.putOpt("packageName", x.packageName); o.put("tails", x.tails); o.put("words", x.words)
        })
        put("categoryDefs", arr(d.categoryDefs) { o, x ->
            o.put("name", x.name); o.put("label", x.label); o.put("income", x.income); o.put("icon", x.icon)
            o.put("color", x.color); o.put("sortOrder", x.sortOrder)
        })
        put("subcategories", arr(d.subcategories) { o, x ->
            o.put("id", x.id); o.put("category", x.category); o.put("name", x.name); o.put("sortOrder", x.sortOrder)
        })
        put("installments", arr(d.installments) { o, x ->
            o.put("id", x.id); o.put("label", x.label); o.put("total", x.total); o.put("months", x.months)
            o.put("firstEpochDay", x.firstEpochDay); o.put("category", x.category); o.putOpt("accountId", x.accountId)
        })
        put("recurringIncomes", arr(d.recurringIncomes) { o, x ->
            o.put("id", x.id); o.put("name", x.name); o.put("amount", x.amount); o.put("day", x.day)
            o.putOpt("accountId", x.accountId); o.put("category", x.category); o.putOpt("lastDueEpochDay", x.lastDueEpochDay)
        })
        put("mileTx", arr(d.mileTx) { o, x ->
            o.put("id", x.id); o.put("epochDay", x.epochDay); o.put("amount", x.amount); o.put("kind", x.kind)
            o.put("account", x.account); o.put("memo", x.memo); o.putOpt("refKey", x.refKey)
        })
        put("gamePlays", arr(d.gamePlays) { o, x ->
            o.put("id", x.id); o.put("game", x.game); o.put("epochDay", x.epochDay); o.put("score", x.score); o.put("miles", x.miles)
        })
        put("assetChecks", arr(d.assetChecks) { o, x ->
            o.put("id", x.id); o.put("accountId", x.accountId); o.put("epochDay", x.epochDay); o.put("value", x.value)
        })
        put("plans", arr(d.plans) { o, x ->
            o.put("id", x.id); o.put("epochDay", x.epochDay); o.put("amount", x.amount); o.put("label", x.label); o.put("category", x.category)
            o.put("memo", x.memo); o.putOpt("doneEntryId", x.doneEntryId); o.putOpt("doneAmount", x.doneAmount)
            o.putOpt("doneEpochDay", x.doneEpochDay); o.put("canceled", x.canceled)
            // 캘린더 일정 id는 이 폰에서만 뜻이 있어 다른 폰에 되살리면 이어짐이 풀린다 (계획은 그대로)
            o.putOpt("eventId", x.eventId); o.put("calendarOwned", x.calendarOwned)
            o.put("autoLinked", x.autoLinked); o.put("rejected", x.rejected); o.put("monthly", x.monthly); o.put("createdEpochDay", x.createdEpochDay)
            o.put("linked", x.linked)
        })
        put("goalMoves", arr(d.goalMoves) { o, x ->
            o.put("id", x.id); o.put("goalId", x.goalId); o.put("epochDay", x.epochDay); o.put("amount", x.amount); o.put("source", x.source)
        })
        put("fxRates", arr(d.fxRates) { o, x ->
            o.put("currency", x.currency); o.put("rate", x.rate); o.put("epochDay", x.epochDay); o.put("source", x.source)
        })
        put("appEvents", arr(d.appEvents) { o, x ->
            o.put("id", x.id); o.put("title", x.title); o.put("startEpochDay", x.startEpochDay); o.putOpt("startMinute", x.startMinute)
            o.put("endEpochDay", x.endEpochDay); o.putOpt("endMinute", x.endMinute); o.put("location", x.location); o.put("memo", x.memo)
            o.put("repeat", x.repeat); o.putOpt("reminder", x.reminder); o.put("color", x.color)
        })
        put("wishes", arr(d.wishes) { o, x ->
            o.put("id", x.id); o.put("name", x.name); o.put("price", x.price); o.put("note", x.note); o.put("createdEpochDay", x.createdEpochDay)
            o.put("remindEpochDay", x.remindEpochDay); o.put("status", x.status); o.putOpt("doneEpochDay", x.doneEpochDay); o.putOpt("entryId", x.entryId)
            o.put("notified", x.notified)
        })
        put("notifRules", arr(d.notifRules) { o, x ->
            o.put("id", x.id); o.put("packageName", x.packageName); o.put("pattern", x.pattern); o.put("decision", x.decision)
            o.put("auto", x.auto); o.put("count", x.count); o.put("sample", x.sample)
            o.put("amount", x.amount); o.put("byAmount", x.byAmount)
        })
        put("moveRules", arr(d.moveRules) { o, x ->
            o.put("id", x.id); o.put("side", x.side); o.put("key", x.key); o.putOpt("fromAccountId", x.fromAccountId)
            o.putOpt("toAccountId", x.toAccountId); o.put("count", x.count)
        })
    }.toString()

    fun decode(json: String): Data {
        val root = try {
            JSONObject(json)
        } catch (e: Exception) {
            throw BadBackup("백업 파일이 아니에요")
        }
        if (root.optString("format") != FORMAT) throw BadBackup("Midas 백업 파일이 아니에요")
        if (root.optInt("version") > VERSION) throw BadBackup("더 새 버전 앱에서 만든 백업이에요. 앱을 업데이트해 주세요")
        return try {
            Data(
                settings = list(root, "settings") { o ->
                    SettingsEntity(payDay = o.getInt("payDay"), settlementDay = o.getInt("settlementDay"), savings = o.getLong("savings"),
                        pendingSettlementDay = o.intOrNull("pendingSettlementDay"), subSeeded = o.optBoolean("subSeeded", false),
                        milesSeeded = o.optBoolean("milesSeeded", false), growEpochDay = o.longOrNull("growEpochDay"),
                        ownerName = o.strOrNull("ownerName"),
                        dailyCategories = o.optString("dailyCategories", "FOOD,CAFE,DELIVERY,TRANSPORT"), askFirst = o.optBoolean("askFirst", true),
                        monthlyPlaces = o.optString("monthlyPlaces", MONTHLY_DEFAULT), classifyRules = o.optString("classifyRules", ""))
                },
                fixed = list(root, "fixed") { o ->
                    FixedExpenseEntity(o.getLong("id"), o.getString("name"), o.getLong("amount"), o.intOrNull("day"),
                        o.longOrNull("accountId"), o.optString("category", "BILLS"), o.longOrNull("lastDueEpochDay"))
                },
                cycles = list(root, "cycles") { o ->
                    CycleEntity(o.getString("nominal"), o.getLong("salary"), o.getLong("startEpochDay"), o.getInt("settlementDay"),
                        o.getLong("savings"), o.getLong("fixedTotal"), o.longOrNull("budgetOverride"),
                        o.optString("salarySource", SalarySource.MANUAL.name), o.optBoolean("noticeShown", true), o.optLong("budgetAdjust", 0))
                },
                entries = list(root, "entries") { o ->
                    EntryEntity(o.getLong("id"), o.getLong("epochDay"), o.getLong("amount"), o.getString("label"), o.getString("type"),
                        o.getString("source"), o.strOrNull("packageName"), o.longOrNull("postedAtEpochSecond"),
                        o.optString("category", "ETC"), o.optString("memo", ""), o.longOrNull("accountId"), o.longOrNull("toAccountId"),
                        o.intOrNull("minuteOfDay"), o.longOrNull("fixedId"), o.strOrNull("sub"), o.longOrNull("installmentId"),
                        o.strOrNull("installmentNo"), o.longOrNull("incomeId"), share = o.longOrNull("share"),
                        people = o.intOrNull("people"), settleFor = o.longOrNull("settleFor"), owe = o.optBoolean("owe", false),
                        fxText = o.strOrNull("fxText"), fxGuess = o.optBoolean("fxGuess", false), linkState = o.optInt("linkState", 0), acctGuess = o.optBoolean("acctGuess", false),
                        want = o.intOrNull("want"), moveState = o.optInt("moveState", 0), bucket = o.intOrNull("bucket"),
                        mergedFrom = o.optString("mergedFrom", ""))
                },
                reviews = list(root, "reviews") { o ->
                    ReviewItemEntity(o.getLong("id"), o.getString("packageName"), o.getString("action"), o.getLong("amount"),
                        o.getString("label"), o.getLong("postedAtEpochSecond"), o.getString("rawText"), o.getString("reason"),
                        o.longOrNull("relatedEntryId"), o.optString("guess", ""), o.optString("pattern", ""))
                },
                rules = list(root, "rules") { o ->
                    AppRuleEntity(o.getString("packageName"), o.getString("displayName"), o.getBoolean("enabled"), o.getString("keywordRules"), o.optString("merchantSpot").ifBlank { null })
                },
                settled = list(root, "settled") { o ->
                    SettledWeekEntity(o.getString("nominal"), o.getInt("weekIndex"), o.getLong("settledAtEpochSecond"), o.getBoolean("auto"),
                        o.optLong("budget"), o.optLong("spent"), o.optInt("savedBps", -1), o.optLong("overspent"))
                },
                categoryRules = list(root, "categoryRules") { o -> CategoryRuleEntity(o.getString("labelKey"), o.getString("category")) },
                mocks = list(root, "mocks") { o ->
                    MockPurchaseEntity(o.getLong("id"), o.getString("name"), o.getLong("price"), o.getString("kind"), o.strOrNull("store"),
                        o.getLong("epochDay"), o.getString("status"), o.getLong("createdAtEpochSecond"), o.strOrNull("payload"), o.strOrNull("grade"))
                },
                houses = list(root, "houses") { o ->
                    HouseEntity(level = o.getString("level"), characterName = o.getString("characterName"), look = o.optString("look", ""),
                        setup = o.optString("setup", ""), owned = o.optString("owned", ""), freeMakeover = o.optBoolean("freeMakeover", true),
                        title = o.optString("title", ""), pet = o.optString("pet", ""))
                },
                categoryBudgets = list(root, "categoryBudgets") { o -> CategoryBudgetEntity(o.getString("category"), o.getLong("amount")) },
                goals = list(root, "goals") { o ->
                    SavingsGoalEntity(o.getLong("id"), o.getString("name"), o.getLong("target"), o.getString("icon"),
                        o.getLong("createdAtEpochDay"), o.getInt("sortOrder"), o.longOrNull("achievedAtEpochDay"), o.getBoolean("used"),
                        o.longOrNull("accountId"))
                },
                accounts = list(root, "accounts") { o ->
                    AccountEntity(o.getLong("id"), o.getString("name"), o.getString("type"), o.getLong("opening"), o.getInt("sortOrder"),
                        o.getBoolean("hidden"), o.strOrNull("packageName"), o.optString("tails"), o.optString("words"))
                },
                categoryDefs = list(root, "categoryDefs") { o ->
                    CategoryDefEntity(o.getString("name"), o.getString("label"), o.getBoolean("income"), o.getString("icon"),
                        o.getLong("color"), o.optInt("sortOrder"))
                },
                subcategories = list(root, "subcategories") { o ->
                    SubcategoryEntity(o.getLong("id"), o.getString("category"), o.getString("name"), o.optInt("sortOrder"))
                },
                installments = list(root, "installments") { o ->
                    InstallmentEntity(o.getLong("id"), o.getString("label"), o.getLong("total"), o.getInt("months"),
                        o.getLong("firstEpochDay"), o.getString("category"), o.longOrNull("accountId"))
                },
                recurringIncomes = list(root, "recurringIncomes") { o ->
                    RecurringIncomeEntity(o.getLong("id"), o.getString("name"), o.getLong("amount"), o.getInt("day"),
                        o.longOrNull("accountId"), o.optString("category", "SIDE_INCOME"), o.longOrNull("lastDueEpochDay"))
                },
                mileTx = list(root, "mileTx") { o ->
                    MileTxEntity(o.getLong("id"), o.getLong("epochDay"), o.getLong("amount"), o.getString("kind"), o.optString("account", "WALLET"),
                        o.optString("memo", ""), o.strOrNull("refKey"))
                },
                gamePlays = list(root, "gamePlays") { o ->
                    GamePlayEntity(o.getLong("id"), o.getString("game"), o.getLong("epochDay"), o.getInt("score"), o.getLong("miles"))
                },
                assetChecks = list(root, "assetChecks") { o ->
                    AssetCheckEntity(o.getLong("id"), o.getLong("accountId"), o.getLong("epochDay"), o.getLong("value"))
                },
                plans = list(root, "plans") { o ->
                    PlanEntity(o.getLong("id"), o.getLong("epochDay"), o.getLong("amount"), o.getString("label"), o.optString("category", "ETC"),
                        o.optString("memo", ""), o.longOrNull("doneEntryId"), o.longOrNull("doneAmount"), o.longOrNull("doneEpochDay"),
                        o.optBoolean("canceled", false), o.longOrNull("eventId"), o.optBoolean("calendarOwned", false),
                        o.optBoolean("autoLinked", false), o.optString("rejected", ""), o.optBoolean("monthly", false), o.optLong("createdEpochDay", 0),
                        o.optString("linked", o.longOrNull("doneEntryId")?.toString() ?: ""))
                },
                goalMoves = list(root, "goalMoves") { o ->
                    GoalMoveEntity(o.getLong("id"), o.getLong("goalId"), o.getLong("epochDay"), o.getLong("amount"), o.optString("source", GoalSource.EXTRA.name))
                },
                fxRates = list(root, "fxRates") { o ->
                    FxRateEntity(o.getString("currency"), o.getDouble("rate"), o.getLong("epochDay"), o.optString("source", "MANUAL"))
                },
                appEvents = list(root, "appEvents") { o ->
                    AppEventEntity(o.getLong("id"), o.getString("title"), o.getLong("startEpochDay"), o.intOrNull("startMinute"), o.getLong("endEpochDay"),
                        o.intOrNull("endMinute"), o.optString("location", ""), o.optString("memo", ""), o.optString("repeat", "NONE"),
                        o.intOrNull("reminder"), o.optInt("color", 0))
                },
                wishes = list(root, "wishes") { o ->
                    WishEntity(o.getLong("id"), o.getString("name"), o.getLong("price"), o.optString("note", ""), o.getLong("createdEpochDay"),
                        o.getLong("remindEpochDay"), o.optString("status", "WAITING"), o.longOrNull("doneEpochDay"), o.longOrNull("entryId"), o.optBoolean("notified", false))
                },
                notifRules = list(root, "notifRules") { o ->
                    NotifRuleEntity(o.getLong("id"), o.getString("packageName"), o.getString("pattern"), o.getString("decision"),
                        o.optBoolean("auto", true), o.optInt("count", 0), o.optString("sample", ""),
                        o.optLong("amount", 0), o.optBoolean("byAmount", false))
                },
                moveRules = list(root, "moveRules") { o ->
                    MoveRuleEntity(o.getLong("id"), o.getString("side"), o.getString("key"), o.longOrNull("fromAccountId"), o.longOrNull("toAccountId"), o.optInt("count", 0))
                },
            ).also {
                if (it.settings.isEmpty() || it.cycles.isEmpty()) throw BadBackup("백업에 설정이 없어요")
            }
        } catch (e: BadBackup) {
            throw e
        } catch (e: Exception) {
            throw BadBackup("백업 파일이 망가졌어요")
        }
    }

    private fun <T> arr(items: List<T>, fill: (JSONObject, T) -> Unit): JSONArray =
        JSONArray().apply { items.forEach { put(JSONObject().also { o -> fill(o, it) }) } }

    private fun <T> list(root: JSONObject, key: String, read: (JSONObject) -> T): List<T> {
        val a = root.optJSONArray(key) ?: return emptyList()
        return (0 until a.length()).map { read(a.getJSONObject(it)) }
    }

    private fun JSONObject.longOrNull(k: String): Long? = if (has(k) && !isNull(k)) getLong(k) else null
    private fun JSONObject.intOrNull(k: String): Int? = if (has(k) && !isNull(k)) getInt(k) else null
    private fun JSONObject.strOrNull(k: String): String? = if (has(k) && !isNull(k)) getString(k) else null
}
