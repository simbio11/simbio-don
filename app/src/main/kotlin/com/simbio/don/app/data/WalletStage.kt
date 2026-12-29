package com.simbio.don.app.data

import com.simbio.don.budget.EntryType
import java.time.LocalDate
import java.time.YearMonth
import kotlin.math.sqrt

/** 지갑에서 돈이 한 번 움직인 것. null = 바깥 (들어온 곳 · 쓴 곳) */
data class StageMove(val entry: EntryEntity, val from: Long?, val to: Long?) {
    val id: Long get() = entry.id
    val amount: Long get() = entry.amount
}

/** 지갑 화면의 계산: 기록 → 움직임, 움직이기 전 잔액, 지갑이 얼마나 두둑한지 */
object WalletStage {
    /** 기록 → 움직임. 지갑에 없는 자산의 기록, 아직 안 보낸 돈은 움직임이 아니다 */
    fun move(e: EntryEntity, wallets: Set<Long>): StageMove? {
        if (e.owe || e.amount <= 0) return null
        val mine = e.accountId?.takeIf { it in wallets }
        val (from, to) = when (enumOr(e.type, EntryType.SPEND)) {
            EntryType.INCOME, EntryType.REFUND -> null to mine
            EntryType.SPEND, EntryType.EXCEPTION, EntryType.FIXED -> mine to null
            EntryType.TRANSFER -> mine to e.toAccountId?.takeIf { it in wallets }
        }
        return if (from == to) null else StageMove(e, from, to)
    }

    /** 오늘까지의 움직임을 일어난 차례대로 */
    fun moves(entries: List<EntryEntity>, wallets: Set<Long>, today: LocalDate): List<StageMove> =
        entries.filter { it.epochDay <= today.toEpochDay() }
            .sortedWith(compareBy({ it.epochDay }, { it.minuteOfDay ?: 0 }, { it.id }))
            .mapNotNull { move(it, wallets) }

    fun thisMonth(moves: List<StageMove>, today: LocalDate): List<StageMove> =
        moves.filter { YearMonth.from(LocalDate.ofEpochDay(it.entry.epochDay)) == YearMonth.from(today) }

    /**
     * 화면을 열었을 때 보여 줄 움직임: 지난번에 본 기록([seen]) 뒤에 생긴 것 가운데 최근 [days]일, 많으면 최근 [limit]개.
     * 한 번도 안 봤으면 가장 최근 몇 개를 보여 준다.
     */
    fun fresh(moves: List<StageMove>, seen: Long?, today: LocalDate, days: Long = 7, limit: Int = 8): List<StageMove> =
        if (seen == null) moves.takeLast(5)
        else moves.filter { it.id > seen && it.entry.epochDay > today.toEpochDay() - days }.takeLast(limit)

    /** 이 움직임이 [id] 지갑의 잔액을 바꾼 만큼. 자산 점검 날까지의 기록은 점검 금액에 이미 들어 있어 0 */
    fun effect(m: StageMove, id: Long, checkedDay: Long?): Long =
        if (checkedDay != null && m.entry.epochDay <= checkedDay) 0 else AccountBalances.change(m.entry, id)

    /**
     * 움직임을 보여 주는 도중의 잔액. 지금 잔액에서, 아직 안 떠난 돈([departed]번째부터)과 아직 안 닿은 돈([arrived]번째부터)을 뺀다.
     * 늘 지금 잔액에서 거꾸로 세므로 도중에 기록이 바뀌어도 끝나면 지금 잔액과 같다.
     */
    fun during(now: Map<Long, Long>, playing: List<StageMove>, departed: Int, arrived: Int, checked: Map<Long, Long>): Map<Long, Long> =
        now.mapValues { (id, v) ->
            var x = v
            playing.forEachIndexed { i, m ->
                if (i >= departed && m.from == id) x -= effect(m, id, checked[id])
                if (i >= arrived && m.to == id) x -= effect(m, id, checked[id])
            }
            x
        }

    /** 보여 주는 동안 가장 두둑했던 금액(빚 포함). 보는 동안 두둑함의 기준이 흔들리지 않게 */
    fun peak(now: Map<Long, Long>, playing: List<StageMove>, checked: Map<Long, Long>): Long =
        (0..playing.size).maxOf { k -> during(now, playing, k, k, checked).values.maxOfOrNull { kotlin.math.abs(it) } ?: 0L }

    /**
     * 확인 창: 적힌 기록 [stored]를 창에서 고른 대로 [chosen]으로 바꾸면 [b] 지갑이 (앞 잔액 → 뒤 잔액).
     * [counted]는 [stored]가 이미 b의 잔액에 들어 있다는 뜻 (시험 창의 예시는 안 들어 있다)
     */
    fun beforeAfter(b: AccountBalance, stored: EntryEntity, chosen: EntryEntity, counted: Boolean): Pair<Long, Long> {
        val checked = b.checkedAt?.toEpochDay()
        fun change(e: EntryEntity) = if (checked != null && e.epochDay <= checked) 0 else AccountBalances.change(e, b.account.id)
        val before = b.balance - if (counted) change(stored) else 0
        return before to before + change(chosen)
    }

    /** 두둑한 정도 0..1. 가장 많은 지갑([scale]) 기준이고, 제곱근이라 적은 돈도 보인다 */
    fun fill(amount: Long, scale: Long): Float =
        if (amount <= 0 || scale <= 0) 0f else sqrt(amount.toDouble() / scale).toFloat().coerceIn(0.12f, 1f)

    /** 날아가는 동전 수: 큰 돈일수록 많이 */
    fun coins(amount: Long): Int = when {
        amount < 10_000 -> 3
        amount < 100_000 -> 5
        amount < 1_000_000 -> 8
        else -> 12
    }
}
