package com.simbio.don.app.data

import android.content.Context
import androidx.annotation.VisibleForTesting
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import com.simbio.don.budget.CategoryGuesser

@Database(
    entities = [
        SettingsEntity::class,
        FixedExpenseEntity::class,
        CycleEntity::class,
        EntryEntity::class,
        ReviewItemEntity::class,
        IncomeEntity::class,
        AppRuleEntity::class,
        SeenAppEntity::class,
        SettledWeekEntity::class,
        CategoryRuleEntity::class,
        MockPurchaseEntity::class,
        HouseEntity::class,
        CategoryBudgetEntity::class,
        SavingsGoalEntity::class,
        AccountEntity::class,
        CategoryDefEntity::class,
        SubcategoryEntity::class,
        InstallmentEntity::class,
        RecurringIncomeEntity::class,
        MileTxEntity::class,
        GamePlayEntity::class,
        AssetCheckEntity::class,
        PlanEntity::class,
        GoalMoveEntity::class,
        FxRateEntity::class,
        BalanceGapEntity::class,
        AppEventEntity::class,
        WishEntity::class,
        MoveRuleEntity::class,
        NotifRuleEntity::class,
    ],
    version = 28,
)
abstract class DonDatabase : RoomDatabase() {
    abstract fun dao(): DonDao

    companion object {
        @Volatile private var instance: DonDatabase? = null

        /** 화면 테스트는 파일 대신 메모리 DB를 써서 테스트끼리 기록이 섞이지 않게 한다 */
        @VisibleForTesting
        @Volatile var inMemoryForTests = false

        fun get(context: Context): DonDatabase = instance ?: synchronized(this) {
            instance ?: (
                if (inMemoryForTests) {
                    Room.inMemoryDatabaseBuilder(context.applicationContext, DonDatabase::class.java)
                } else {
                    Room.databaseBuilder(context.applicationContext, DonDatabase::class.java, "don.db")
                        .addMigrations(MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4, MIGRATION_4_5, MIGRATION_5_6, MIGRATION_6_7, MIGRATION_7_8, MIGRATION_8_9, MIGRATION_9_10, MIGRATION_10_11, MIGRATION_11_12, MIGRATION_12_13, MIGRATION_13_14, MIGRATION_14_15, MIGRATION_15_16, MIGRATION_16_17, MIGRATION_17_18, MIGRATION_18_19, MIGRATION_19_20, MIGRATION_20_21, MIGRATION_21_22, MIGRATION_22_23, MIGRATION_23_24, MIGRATION_24_25, MIGRATION_25_26, MIGRATION_26_27, MIGRATION_27_28)
                }
                ).build().also { instance = it }
        }

        @VisibleForTesting
        fun resetForTests() = synchronized(this) {
            // 메모리 DB는 닫지 않고 놓기만 한다: 앞 테스트의 화면 밖 계산이 닫힌 DB를 읽어 다음 테스트를 깨지 않게
            if (!inMemoryForTests) instance?.close()
            instance = null
        }

        /** v28: 내 분류 규칙 ("이 글자면 무시", "편의점이면 생활비 지출") */
        val MIGRATION_27_28 = object : Migration(27, 28) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE settings ADD COLUMN classifyRules TEXT NOT NULL DEFAULT ''")
            }
        }

        /** v26: 한 기록에 합친 다른 앱 알림 */
        /** v27: 알림 글자 → 자산 규칙 ("토스 알림에 하나은행이 보이면 하나은행 생활비") */
        val MIGRATION_26_27 = object : Migration(26, 27) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE account ADD COLUMN words TEXT NOT NULL DEFAULT ''")
            }
        }

        val MIGRATION_25_26 = object : Migration(25, 26) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE entry ADD COLUMN mergedFrom TEXT NOT NULL DEFAULT ''")
            }
        }

        /** v25: "한 달 예산에서" 쓰는 곳 (주유소 등) */
        val MIGRATION_24_25 = object : Migration(24, 25) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE settings ADD COLUMN monthlyPlaces TEXT NOT NULL DEFAULT '$MONTHLY_DEFAULT'")
            }
        }

        /** v24: 애매한 알림은 물어보고 적기, 비서의 짐작, 기억한 알림 */
        val MIGRATION_23_24 = object : Migration(23, 24) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE settings ADD COLUMN askFirst INTEGER NOT NULL DEFAULT 1")
                db.execSQL("ALTER TABLE review_item ADD COLUMN guess TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE review_item ADD COLUMN pattern TEXT NOT NULL DEFAULT ''")
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `notif_rule` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `packageName` TEXT NOT NULL, `pattern` TEXT NOT NULL, " +
                        "`decision` TEXT NOT NULL, `auto` INTEGER NOT NULL DEFAULT 1, `count` INTEGER NOT NULL DEFAULT 0, `sample` TEXT NOT NULL DEFAULT '', " +
                        "`amount` INTEGER NOT NULL DEFAULT 0, `byAmount` INTEGER NOT NULL DEFAULT 0)",
                )
            }
        }

        /** v23: 일정·계획 예산 하나에 결제 여럿 (1차·2차) */
        val MIGRATION_22_23 = object : Migration(22, 23) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE plan ADD COLUMN linked TEXT NOT NULL DEFAULT ''")
                db.execSQL("UPDATE plan SET linked = CAST(doneEntryId AS TEXT) WHERE doneEntryId IS NOT NULL")
            }
        }

        /** v22: 내 통장끼리 이체 배운 것, 기록마다 어느 예산에서 썼는지 고르기 */
        val MIGRATION_21_22 = object : Migration(21, 22) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE entry ADD COLUMN bucket INTEGER")
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `move_rule` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `side` TEXT NOT NULL, `key` TEXT NOT NULL, " +
                        "`fromAccountId` INTEGER, `toAccountId` INTEGER, `count` INTEGER NOT NULL DEFAULT 0)",
                )
                // 이미 양쪽 통장이 다 적힌 이체는 더 합치지 않게
                db.execSQL("UPDATE entry SET moveState = 3 WHERE type = 'TRANSFER' AND accountId IS NOT NULL AND toAccountId IS NOT NULL")
                // 한쪽만 적힌 내 계좌 이체는 다른 쪽 알림이 오면 합치게 (1 나간 쪽만, 4 들어온 쪽만)
                db.execSQL("UPDATE entry SET moveState = 1 WHERE type = 'TRANSFER' AND label = '내 계좌 이체' AND accountId IS NOT NULL AND toAccountId IS NULL")
                db.execSQL("UPDATE entry SET moveState = 4 WHERE type = 'TRANSFER' AND label = '내 계좌 이체' AND accountId IS NULL AND toAccountId IS NOT NULL")
            }
        }

        /** v21: 필요/욕구, 이체 물음 상태, 달 예산 조정, 사고 싶은 것 */
        val MIGRATION_20_21 = object : Migration(20, 21) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE entry ADD COLUMN want INTEGER")
                db.execSQL("ALTER TABLE entry ADD COLUMN moveState INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE cycle ADD COLUMN budgetAdjust INTEGER NOT NULL DEFAULT 0")
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `wish` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `name` TEXT NOT NULL, `price` INTEGER NOT NULL, " +
                        "`note` TEXT NOT NULL DEFAULT '', `createdEpochDay` INTEGER NOT NULL, `remindEpochDay` INTEGER NOT NULL, " +
                        "`status` TEXT NOT NULL DEFAULT 'WAITING', `doneEpochDay` INTEGER, `entryId` INTEGER, `notified` INTEGER NOT NULL DEFAULT 0)",
                )
            }
        }

        val MIGRATION_19_20 = object : Migration(19, 20) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE account ADD COLUMN tails TEXT NOT NULL DEFAULT ''")
            }
        }

        /** v19: 어느 통장에서 나갔는지 앱이 짐작한 기록 표시 (최근 45일 알림 기록 중 앱이 자산과 안 이어진 것) */
        val MIGRATION_18_19 = object : Migration(18, 19) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE entry ADD COLUMN acctGuess INTEGER NOT NULL DEFAULT 0")
                db.execSQL(
                    "UPDATE entry SET acctGuess = 1 WHERE source = 'NOTIFICATION' AND accountId IS NOT NULL " +
                        "AND type IN ('SPEND','EXCEPTION','INCOME','REFUND') " +
                        "AND epochDay >= CAST(julianday('now', 'localtime') - 2440587.5 AS INTEGER) - 45 " +
                        "AND (SELECT packageName FROM account WHERE account.id = entry.accountId) IS NOT entry.packageName " +
                        "AND (SELECT COUNT(*) FROM account WHERE hidden = 0 AND type IN ('BANK','CASH','CARD','ETC')) > 1",
                )
            }
        }

        /** v18: 동물 돌보기 상태, 계획을 한 달에 나눠서 (경조사는 처음부터 그렇게) */
        val MIGRATION_17_18 = object : Migration(17, 18) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE house ADD COLUMN pet TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE `plan` ADD COLUMN monthly INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE `plan` ADD COLUMN createdEpochDay INTEGER NOT NULL DEFAULT 0")
                // 예전 계획은 만든 날을 모르니 오늘로 (지난 주 예산을 거슬러 바꾸지 않게)
                db.execSQL("UPDATE `plan` SET createdEpochDay = CAST(julianday('now', 'localtime') - 2440587.5 AS INTEGER)")
                db.execSQL("UPDATE `plan` SET monthly = 1 WHERE category = 'EVENT' AND doneAmount IS NULL")
            }
        }

        /** v17: 정산 짝을 저절로 이었는지 (확인·되돌리기) */
        val MIGRATION_16_17 = object : Migration(16, 17) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE entry ADD COLUMN linkState INTEGER NOT NULL DEFAULT 0")
            }
        }

        /** v16: 외화 결제·환율, 계획 자동 연결, 알림 잔액 차이, 앱 안 캘린더 일정 */
        val MIGRATION_15_16 = object : Migration(15, 16) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE entry ADD COLUMN fxText TEXT")
                db.execSQL("ALTER TABLE entry ADD COLUMN fxGuess INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE `plan` ADD COLUMN autoLinked INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE `plan` ADD COLUMN rejected TEXT NOT NULL DEFAULT ''")
                db.execSQL("CREATE TABLE IF NOT EXISTS `fx_rate` (`currency` TEXT NOT NULL, `rate` REAL NOT NULL, `epochDay` INTEGER NOT NULL, `source` TEXT NOT NULL, PRIMARY KEY(`currency`))")
                db.execSQL("CREATE TABLE IF NOT EXISTS `balance_gap` (`accountId` INTEGER NOT NULL, `real` INTEGER NOT NULL, `app` INTEGER NOT NULL, `atEpochSecond` INTEGER NOT NULL, PRIMARY KEY(`accountId`))")
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `app_event` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `title` TEXT NOT NULL, " +
                        "`startEpochDay` INTEGER NOT NULL, `startMinute` INTEGER, `endEpochDay` INTEGER NOT NULL, `endMinute` INTEGER, " +
                        "`location` TEXT NOT NULL DEFAULT '', `memo` TEXT NOT NULL DEFAULT '', `repeat` TEXT NOT NULL DEFAULT 'NONE', " +
                        "`reminder` INTEGER, `color` INTEGER NOT NULL DEFAULT 0)",
                )
            }
        }

        /** v15: 알림 기록의 알림 글·가게 이름 모름, 앱마다 배운 가게 이름 자리 */
        val MIGRATION_14_15 = object : Migration(14, 15) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE entry ADD COLUMN rawText TEXT")
                db.execSQL("ALTER TABLE entry ADD COLUMN nameUnknown INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE app_rule ADD COLUMN merchantSpot TEXT")
            }
        }

        /** v14: 그날 쓰는 돈으로 볼 분류, 계획 ↔ 폰 캘린더 일정 */
        val MIGRATION_13_14 = object : Migration(13, 14) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE settings ADD COLUMN dailyCategories TEXT NOT NULL DEFAULT 'FOOD,CAFE,DELIVERY,TRANSPORT'")
                db.execSQL("ALTER TABLE `plan` ADD COLUMN eventId INTEGER")
                db.execSQL("ALTER TABLE `plan` ADD COLUMN calendarOwned INTEGER NOT NULL DEFAULT 0")
            }
        }

        /** v13: 더치페이 — 내 몫, 몇 명이서, 받은 정산, 보낼 돈 */
        val MIGRATION_12_13 = object : Migration(12, 13) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE entry ADD COLUMN share INTEGER")
                db.execSQL("ALTER TABLE entry ADD COLUMN people INTEGER")
                db.execSQL("ALTER TABLE entry ADD COLUMN settleFor INTEGER")
                db.execSQL("ALTER TABLE entry ADD COLUMN owe INTEGER NOT NULL DEFAULT 0")
            }
        }

        /** v11: 돈 나갈 계획, 내 이름(내 계좌끼리 송금 알아보기), 송금으로 나간 기록 표시 */
        /** v12: 목표는 따로 모은다 — 목표마다 넣고 뺀 돈, 목표에 이은 통장 */
        val MIGRATION_11_12 = object : Migration(11, 12) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS goal_move (id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, goalId INTEGER NOT NULL, " +
                        "epochDay INTEGER NOT NULL, amount INTEGER NOT NULL, source TEXT NOT NULL)",
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS index_goal_move_goalId ON goal_move (goalId)")
                db.execSQL("ALTER TABLE savings_goal ADD COLUMN accountId INTEGER")
            }
        }

        val MIGRATION_10_11 = object : Migration(10, 11) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS plan (id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, epochDay INTEGER NOT NULL, amount INTEGER NOT NULL, " +
                        "label TEXT NOT NULL, category TEXT NOT NULL, memo TEXT NOT NULL, doneEntryId INTEGER, doneAmount INTEGER, doneEpochDay INTEGER, " +
                        "canceled INTEGER NOT NULL)",
                )
                db.execSQL("ALTER TABLE settings ADD COLUMN ownerName TEXT")
                db.execSQL("ALTER TABLE entry ADD COLUMN sentOut INTEGER NOT NULL DEFAULT 0")
            }
        }

        /** v10: 자산 점검 (모으는 통장의 그날 금액) */
        val MIGRATION_9_10 = object : Migration(9, 10) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS asset_check (id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, accountId INTEGER NOT NULL, " +
                        "epochDay INTEGER NOT NULL, value INTEGER NOT NULL)",
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS index_asset_check_accountId ON asset_check (accountId)")
            }
        }

        /** v9: 칭호, 미니게임 기록 */
        val MIGRATION_8_9 = object : Migration(8, 9) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE house ADD COLUMN title TEXT NOT NULL DEFAULT ''")
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS game_play (id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, game TEXT NOT NULL, " +
                        "epochDay INTEGER NOT NULL, score INTEGER NOT NULL, miles INTEGER NOT NULL)",
                )
            }
        }

        /** v8: 마일리지·마일 키우기, 집 꾸밈(수납·인테리어·옷장), 뷰티샵 예약, 카드 반짝이 */
        val MIGRATION_7_8 = object : Migration(7, 8) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS mile_tx (id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, epochDay INTEGER NOT NULL, amount INTEGER NOT NULL, " +
                        "kind TEXT NOT NULL, account TEXT NOT NULL, memo TEXT NOT NULL, refKey TEXT)",
                )
                db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS index_mile_tx_refKey ON mile_tx (refKey)")
                db.execSQL("ALTER TABLE mock_purchase ADD COLUMN payload TEXT")
                db.execSQL("ALTER TABLE mock_purchase ADD COLUMN grade TEXT")
                db.execSQL("ALTER TABLE house ADD COLUMN setup TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE house ADD COLUMN owned TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE house ADD COLUMN freeMakeover INTEGER NOT NULL DEFAULT 1")
                db.execSQL("ALTER TABLE settings ADD COLUMN milesSeeded INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE settings ADD COLUMN growEpochDay INTEGER")
            }
        }

        /** v7: 직접 만든 카테고리·소분류, 할부, 반복 수입 */
        val MIGRATION_6_7 = object : Migration(6, 7) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS category_def (name TEXT PRIMARY KEY NOT NULL, label TEXT NOT NULL, income INTEGER NOT NULL, " +
                        "icon TEXT NOT NULL, color INTEGER NOT NULL, sortOrder INTEGER NOT NULL)",
                )
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS subcategory (id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, category TEXT NOT NULL, " +
                        "name TEXT NOT NULL, sortOrder INTEGER NOT NULL)",
                )
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS installment (id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, label TEXT NOT NULL, total INTEGER NOT NULL, " +
                        "months INTEGER NOT NULL, firstEpochDay INTEGER NOT NULL, category TEXT NOT NULL, accountId INTEGER)",
                )
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS recurring_income (id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, name TEXT NOT NULL, amount INTEGER NOT NULL, " +
                        "day INTEGER NOT NULL, accountId INTEGER, category TEXT NOT NULL DEFAULT 'SIDE_INCOME', lastDueEpochDay INTEGER)",
                )
                db.execSQL("ALTER TABLE entry ADD COLUMN sub TEXT")
                db.execSQL("ALTER TABLE entry ADD COLUMN installmentId INTEGER")
                db.execSQL("ALTER TABLE entry ADD COLUMN installmentNo TEXT")
                db.execSQL("ALTER TABLE entry ADD COLUMN incomeId INTEGER")
                db.execSQL("ALTER TABLE settings ADD COLUMN subSeeded INTEGER NOT NULL DEFAULT 0")
            }
        }

        /** v6: 캐릭터 꾸미기 (모습 한 줄) */
        val MIGRATION_5_6 = object : Migration(5, 6) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE house ADD COLUMN look TEXT NOT NULL DEFAULT ''")
            }
        }

        /** v5: 자산·이체, 기록 시각, 고정 지출 날짜(자동 기록), 월급 자동 처리 */
        val MIGRATION_4_5 = object : Migration(4, 5) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS account (id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, name TEXT NOT NULL, " +
                        "type TEXT NOT NULL, opening INTEGER NOT NULL, sortOrder INTEGER NOT NULL, hidden INTEGER NOT NULL, packageName TEXT)",
                )
                db.execSQL("ALTER TABLE entry ADD COLUMN accountId INTEGER")
                db.execSQL("ALTER TABLE entry ADD COLUMN toAccountId INTEGER")
                db.execSQL("ALTER TABLE entry ADD COLUMN minuteOfDay INTEGER")
                db.execSQL("ALTER TABLE entry ADD COLUMN fixedId INTEGER")
                db.execSQL("ALTER TABLE fixed_expense ADD COLUMN day INTEGER")
                db.execSQL("ALTER TABLE fixed_expense ADD COLUMN accountId INTEGER")
                db.execSQL("ALTER TABLE fixed_expense ADD COLUMN category TEXT NOT NULL DEFAULT 'BILLS'")
                db.execSQL("ALTER TABLE fixed_expense ADD COLUMN lastDueEpochDay INTEGER")
                db.execSQL("ALTER TABLE cycle ADD COLUMN salarySource TEXT NOT NULL DEFAULT 'MANUAL'")
                db.execSQL("ALTER TABLE cycle ADD COLUMN noticeShown INTEGER NOT NULL DEFAULT 1")
            }
        }

        /** v4: 카테고리 예산, 저축 목표, 결산 결과 저장 (연속 기록·마일리지용) */
        val MIGRATION_3_4 = object : Migration(3, 4) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("CREATE TABLE IF NOT EXISTS category_budget (category TEXT NOT NULL, amount INTEGER NOT NULL, PRIMARY KEY(category))")
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS savings_goal (id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, name TEXT NOT NULL, " +
                        "target INTEGER NOT NULL, icon TEXT NOT NULL, createdAtEpochDay INTEGER NOT NULL, sortOrder INTEGER NOT NULL, " +
                        "achievedAtEpochDay INTEGER, used INTEGER NOT NULL)",
                )
                db.execSQL("ALTER TABLE settled_week ADD COLUMN budget INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE settled_week ADD COLUMN spent INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE settled_week ADD COLUMN savedBps INTEGER NOT NULL DEFAULT -1")
                db.execSQL("ALTER TABLE settled_week ADD COLUMN overspent INTEGER NOT NULL DEFAULT 0")
            }
        }

        /** v3: 모의 쇼핑과 집 */
        val MIGRATION_2_3 = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS mock_purchase (id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, name TEXT NOT NULL, " +
                        "price INTEGER NOT NULL, kind TEXT NOT NULL, store TEXT, epochDay INTEGER NOT NULL, status TEXT NOT NULL, " +
                        "createdAtEpochSecond INTEGER NOT NULL)",
                )
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS house (id INTEGER PRIMARY KEY NOT NULL, level TEXT NOT NULL, characterName TEXT NOT NULL)",
                )
            }
        }

        /** v2: 지출에 카테고리·메모 추가, 가게별 카테고리 규칙. 기존 지출은 가게 이름으로 카테고리를 채운다. */
        val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE entry ADD COLUMN category TEXT NOT NULL DEFAULT 'ETC'")
                db.execSQL("ALTER TABLE entry ADD COLUMN memo TEXT NOT NULL DEFAULT ''")
                db.execSQL("CREATE TABLE IF NOT EXISTS category_rule (labelKey TEXT NOT NULL, category TEXT NOT NULL, PRIMARY KEY(labelKey))")
                db.query("SELECT id, label FROM entry").use { c ->
                    while (c.moveToNext()) {
                        val category = CategoryGuesser.guess(c.getString(1))
                        db.execSQL("UPDATE entry SET category = ? WHERE id = ?", arrayOf<Any>(category.name, c.getLong(0)))
                    }
                }
            }
        }
    }
}
