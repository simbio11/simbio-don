package com.simbio.don.app.notify

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

/**
 * 알림 읽기 점검 기록 (최근 20개): 고른 앱의 알림마다 어떻게 했는지 한 줄. 창이 안 뜰 때 어디서 막혔는지 보려고.
 * 앱 이름·금액·한 일만 — 알림 글은 적지 않는다. 이 폰에만 있고 백업에도 안 넣는다.
 */
object PayLog {
    data class Item(val at: Long, val app: String, val amount: Long?, val result: String, val ok: Boolean)

    private const val MAX = 20

    private fun prefs(c: Context) = c.getSharedPreferences("pay_log", Context.MODE_PRIVATE)

    fun list(c: Context): List<Item> = runCatching {
        val a = JSONArray(prefs(c).getString("items", "[]"))
        (0 until a.length()).map { i ->
            val o = a.getJSONObject(i)
            Item(o.getLong("at"), o.getString("app"), if (o.has("amount")) o.getLong("amount") else null, o.getString("result"), o.getBoolean("ok"))
        }
    }.getOrDefault(emptyList())

    /** 새 것이 앞 */
    @Synchronized
    fun add(c: Context, item: Item) {
        val a = JSONArray()
        (listOf(item) + list(c)).take(MAX).forEach { x ->
            a.put(JSONObject().put("at", x.at).put("app", x.app).put("result", x.result).put("ok", x.ok).apply { x.amount?.let { put("amount", it) } })
        }
        prefs(c).edit().putString("items", a.toString()).apply()
    }

    fun clear(c: Context) = prefs(c).edit().clear().apply()

    /** 알림 하나를 어떻게 했는지 한 줄. [money]는 돈 알림으로 읽었는지, [on]은 확인 창이 켜져 있는지 */
    fun result(r: PayConfirm.Recorded, money: Boolean, on: Boolean): Pair<String, Boolean> = when {
        PayConfirm.Shown.WINDOW in r.shown -> "화면에 창을 띄웠어요" to true
        PayConfirm.Shown.LATER in r.shown -> "잠겨 있어 알림으로 — 잠금을 풀면 창이 떠요" to true
        PayConfirm.Shown.NOTICE in r.shown -> "알림으로만 알렸어요 (다른 앱 위에 표시가 꺼져 있어요)" to false
        PayConfirm.Shown.BLOCKED in r.shown -> "적었지만 알림 권한이 없어 아무것도 못 띄웠어요" to false
        r.added && !on -> "적었어요 (확인 창 꺼 둠)" to true
        r.added -> "적었어요 (확실해서 창 없이)" to true
        money -> "이미 적은 알림이거나 돈이 안 움직인 알림이에요" to true
        else -> "돈 알림이 아니라고 봤어요" to false
    }
}
