package com.simbio.don.app.notify

import android.app.Notification
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import com.simbio.don.app.data.DonRepository
import com.simbio.don.notify.RawNotification
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import com.simbio.don.app.widget.Widgets
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId

/**
 * 결제 알림 수집.
 *
 * 알림 접근 권한은 모든 알림을 볼 수 있지만, 사용자가 고른 앱이 아니면 본문을 열지 않는다.
 * 고르지 않은 앱은 패키지 이름만 기록해 설정 화면의 "알림 보낸 앱" 목록에 쓴다.
 * 모든 처리는 기기 안에서만 하고 외부로 보내지 않는다.
 */
class PaymentListenerService : NotificationListenerService() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val repo by lazy { DonRepository.get(applicationContext) }

    /** 아직 규칙을 못 읽었으면 null — 그동안 온 알림은 DB에서 직접 확인한다 */
    @Volatile private var watched: Set<String>? = null

    /**
     * 같은 알림이 갱신돼 다시 올 때 두 번 세지 않도록 (알림 키 + 알림 시각 + 내용). 10분 지나면 잊는다 —
     * 같은 알림 칸을 다시 쓰는 앱에서 같은 금액을 또 결제한 건 새로 센다.
     */
    private val processed = object : LinkedHashMap<String, Long>(64, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Long>?) = size > 200
    }
    private val lastSeenWrite = HashMap<String, Long>()

    override fun onCreate() {
        super.onCreate()
        scope.launch {
            repo.appRules.collectLatest { rules -> watched = rules.filter { it.enabled }.map { it.packageName }.toSet() }
        }
    }

    /**
     * 알림 접근이 다시 이어졌을 때 (폰이 앱을 잠시 멈췄다가 다시 켠 뒤 등): 그동안 온 결제 알림이 알림창에 남아 있으면
     * 지금 읽는다. 이미 센 알림은 앱·시각·금액이 같아 다시 세지 않는다.
     */
    override fun onListenerConnected() {
        super.onListenerConnected()
        val active = runCatching { activeNotifications }.getOrNull() ?: return
        active.sortedBy { it.postTime }.forEach { runCatching { onNotificationPosted(it) } }
    }

    override fun onNotificationPosted(sbn: StatusBarNotification) {
        val pkg = sbn.packageName
        if (pkg == packageName) return
        val n = sbn.notification ?: return
        // 알림 시각: 앱이 정한 when (갱신돼 다시 올라와도 그대로). 비었거나 올라온 시각과 한 시간 넘게
        // 다르면(다른 뜻으로 쓰는 앱) 올라온 시각
        val time = n.`when`.takeIf { it > 0 && kotlin.math.abs(it - sbn.postTime) <= WHEN_TOLERANCE_MS } ?: sbn.postTime
        val postedAt = LocalDateTime.ofInstant(Instant.ofEpochMilli(time), ZoneId.systemDefault())
        recordSeen(pkg, sbn.postTime, postedAt)

        watched?.let { if (pkg !in it) return }
        if (n.flags and Notification.FLAG_GROUP_SUMMARY != 0) return

        val title = titleOf(n.extras)
        val text = textOf(n.extras)
        if (title.isBlank() && text.isBlank()) return

        val key = "${sbn.key}|$time|${title.hashCode()}|${text.hashCode()}"
        val now = System.currentTimeMillis()
        synchronized(processed) {
            val at = processed[key]
            if (at != null && now - at < DEDUP_MS) return
            processed[key] = now
        }
        scope.launch {
            if (watched == null && pkg !in repo.watchedPackages()) return@launch
            val before = repo.salarySnapshot()
            val lastId = repo.lastEntryId()
            repo.handleNotification(RawNotification(pkg, title, text, postedAt))
            // 0.54: 결제로 새로 적힌 지출은 바로 확인 창 (짐작한 결제 수단·분류를 보이고 고르게)
            runCatching { PayConfirm.onRecorded(applicationContext, repo, lastId, pkg) }
            // 결제 알림으로 적힌 기록도 앱을 안 열어도 PC로 (30초 모았다가 — 같은 결제 알림이 여럿 올 때 한 번만)
            com.simbio.don.app.pc.PcAuto.trigger(applicationContext, wait = 30_000)
            // 돈 알림은 앱 AI가 한 번 더 (켜 둔 때만 — 같은 돈의 다른 쪽 알림이 먼저 짝지어지게 조금 기다렸다가)
            com.simbio.don.app.ai.NotifJudge.trigger(applicationContext)
            Widgets.refresh(this@PaymentListenerService)
            // 입금 알림으로 월급이 바뀌었으면 알려준다
            val after = repo.salarySnapshot()
            if (after != null && after != before && after.third == com.simbio.don.app.data.SalarySource.NOTIFICATION) {
                val previous = if (before?.first == after.first) before.second.takeIf { before.third != com.simbio.don.app.data.SalarySource.ESTIMATED } ?: repo.previousSalary() else repo.previousSalary()
                SalaryNotifier.notify(this@PaymentListenerService, after.second, previous)
            }
        }
    }

    private fun recordSeen(pkg: String, postTime: Long, at: LocalDateTime) {
        val last = synchronized(lastSeenWrite) { lastSeenWrite[pkg] }
        if (last != null && postTime - last < SEEN_THROTTLE_MS) return
        synchronized(lastSeenWrite) { lastSeenWrite[pkg] = postTime }
        scope.launch { repo.markSeen(pkg, at) }
    }

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }

    companion object {
        fun titleOf(extras: android.os.Bundle): String =
            (extras.getCharSequence(Notification.EXTRA_TITLE) ?: extras.getCharSequence(Notification.EXTRA_TITLE_BIG))?.toString().orEmpty().trim()

        /**
         * 알림 본문: 펼친 글 + 한 줄 글(펼친 글에 없을 때) + 여러 줄 알림의 줄들 + 대화형 알림(문자)의 가장 새 메시지 + 작은 글·요약.
         * 가게 이름이 한 줄 글 말고 다른 칸에만 오는 앱이 있어서 다 모은다 (같은 글은 한 번만, 다른 칸이 이미 담고 있으면 빼고).
         * 금액은 앞에서부터 찾으니 본문이 먼저. 0.46: 한 줄 글·대화형 메시지도 읽는다.
         */
        fun textOf(extras: android.os.Bundle): String {
            val big = extras.getCharSequence(Notification.EXTRA_BIG_TEXT)?.toString().orEmpty()
            val one = extras.getCharSequence(Notification.EXTRA_TEXT)?.toString().orEmpty()
            val lines = extras.getCharSequenceArray(Notification.EXTRA_TEXT_LINES)?.map { it.toString() }.orEmpty()
            val extra = listOf(Notification.EXTRA_SUB_TEXT, Notification.EXTRA_SUMMARY_TEXT, Notification.EXTRA_INFO_TEXT)
                .mapNotNull { extras.getCharSequence(it)?.toString() }
            return joinParts(listOf(big, one) + lines + listOfNotNull(lastMessage(extras)) + extra)
        }

        /** 겹치는 글을 빼고 잇는다: 이미 있는 글 안에 든 것은 버리고, 새 글이 이미 있는 글을 담으면 그 자리를 바꾼다 */
        fun joinParts(all: List<String>): String {
            val parts = mutableListOf<String>()
            fun key(s: String) = s.replace(Regex("\\s+"), "")
            all.map { it.trim() }.filter { it.isNotEmpty() }.forEach { p ->
                val k = key(p)
                if (parts.any { k in key(it) }) return@forEach
                val i = parts.indexOfFirst { key(it) in k }
                if (i >= 0) {
                    parts[i] = p
                    // 바꾼 글이 담은 다른 조각도 뺀다
                    parts.removeAll { it !== p && key(it) in k }
                } else parts += p
            }
            return parts.joinToString("\n")
        }

        /** 대화형 알림(문자 앱 등)의 가장 새 메시지 글 */
        private fun lastMessage(extras: android.os.Bundle): String? {
            @Suppress("DEPRECATION")
            val msgs = runCatching { extras.getParcelableArray(Notification.EXTRA_MESSAGES) }.getOrNull() ?: return null
            return msgs.mapNotNull { (it as? android.os.Bundle)?.getCharSequence("text")?.toString() }.lastOrNull { it.isNotBlank() }
        }

        private const val SEEN_THROTTLE_MS = 60 * 60 * 1000L
        private const val DEDUP_MS = 10 * 60 * 1000L
        private const val WHEN_TOLERANCE_MS = 60 * 60 * 1000L
    }
}
