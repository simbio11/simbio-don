package com.simbio.don.app.data

import com.simbio.don.budget.EntryType
import com.simbio.don.notify.AccountHints

/** 통장(지갑) 하나의 한 동안의 움직임: 들어온 돈 · 쓴 돈(환불은 뺌) · 다른 통장으로 보낸 돈 · 다른 통장에서 받은 돈 */
data class WalletFlow(val income: Long = 0, val spent: Long = 0, val sent: Long = 0, val received: Long = 0)

/** 통장에서 통장으로 옮긴 돈 */
data class WalletMove(val from: Long, val to: Long, val amount: Long, val count: Int)

object Wallets {
    fun flow(entries: List<EntryEntity>, id: Long): WalletFlow {
        var income = 0L
        var spent = 0L
        var sent = 0L
        var received = 0L
        entries.filterNot { it.owe }.forEach { e ->
            when (enumOr(e.type, EntryType.SPEND)) {
                EntryType.TRANSFER -> {
                    if (e.accountId == id) sent += e.amount
                    if (e.toAccountId == id) received += e.amount
                }
                EntryType.INCOME -> if (e.accountId == id) income += e.amount
                EntryType.REFUND -> if (e.accountId == id) spent -= e.amount
                EntryType.SPEND, EntryType.EXCEPTION, EntryType.FIXED -> if (e.accountId == id) spent += e.amount
            }
        }
        return WalletFlow(income, spent, sent, received)
    }

    /** 통장끼리 옮긴 돈을 (보낸, 받은)끼리 모아서, 큰 것부터 */
    fun moves(entries: List<EntryEntity>): List<WalletMove> =
        entries.filter { !it.owe && it.type == EntryType.TRANSFER.name && it.accountId != null && it.toAccountId != null && it.accountId != it.toAccountId }
            .groupBy { it.accountId!! to it.toAccountId!! }
            .map { (k, l) -> WalletMove(k.first, k.second, l.sumOf { it.amount }, l.size) }
            .sortedByDescending { it.amount }

    /** 이 통장의 알림을 알아보는 것 ("신한은행 · 끝 1234 · '생활비'"), 없으면 null */
    fun source(a: AccountEntity, appNames: Map<String, String>): String? = buildList {
        a.packageName?.let { add(appNames[it] ?: "결제 앱") }
        AccountHints.parse(a.tails).forEach { add(AccountHints.label(it)) }
        AccountWords.parse(a.words).forEach { add("'${it.word}'") }
    }.takeIf { it.isNotEmpty() }?.joinToString(" · ")
}
