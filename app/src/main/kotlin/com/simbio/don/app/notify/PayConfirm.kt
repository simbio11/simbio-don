package com.simbio.don.app.notify

import android.annotation.SuppressLint
import android.app.KeyguardManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.PixelFormat
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.provider.Settings
import android.view.ContextThemeWrapper
import android.view.Gravity
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.unit.dp
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.setViewTreeLifecycleOwner
import androidx.savedstate.SavedStateRegistry
import androidx.savedstate.SavedStateRegistryController
import androidx.savedstate.SavedStateRegistryOwner
import androidx.savedstate.setViewTreeSavedStateRegistryOwner
import com.simbio.don.app.MainActivity
import com.simbio.don.app.R
import com.simbio.don.app.UiPrefs
import com.simbio.don.app.ai.NotifJudge
import com.simbio.don.app.data.AccountBalance
import com.simbio.don.app.data.AccountEntity
import com.simbio.don.app.data.AskGuess
import com.simbio.don.app.data.AskKind
import com.simbio.don.app.data.DonRepository
import com.simbio.don.app.data.EntryEntity
import com.simbio.don.app.data.ReviewItemEntity
import com.simbio.don.app.data.ReviewResolution
import com.simbio.don.app.pc.PcAuto
import com.simbio.don.app.ui.DonColors
import com.simbio.don.app.ui.DonTheme
import com.simbio.don.app.ui.kit.Motion
import com.simbio.don.app.ui.PayConfirmHost
import com.simbio.don.app.widget.Widgets
import com.simbio.don.budget.Category
import com.simbio.don.budget.EntrySource
import com.simbio.don.budget.EntryType
import com.simbio.don.budget.Won
import com.simbio.don.notify.ReviewReason
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId

/**
 * 돈 알림이 오면 바로 확인 (0.54 지출 → 0.55 **수입·이체·환불·고정 지출·비서 질문까지**, 비오님 요청).
 *
 * - 적힌 알림: 앱이 짐작한 것(금액·이름·어디서/어디로·분류)을 카드로 보이고 그 자리에서 고른다
 * - 적기 전에 물어봐야 하는 알림(이체·애매한 입금 — "물어보고 적기"): 같은 카드에서 무엇인지 고르면 적고,
 *   지출·수입이면 이어서 통장·분류를 확인한다
 * - "다른 앱 위에 표시"를 허용했고 화면이 켜져 잠겨 있지 않으면 지금 화면 위에 ([PayOverlay]),
 *   아니면 높은 중요도 알림 — 누르면 같은 카드 창 ([PayConfirmActivity]), "맞아요" 단추 ([PayConfirmReceiver])
 *
 * 모두 이 폰 안에서만. 고른 것은 기록 고치기·비서 답과 같은 길로 배우고, 사람이 정한 것이라 AI가 다시 고치지 않는다.
 * 창이 떠 있는 동안에는 AI가 그 알림을 먼저 정하지 않는다 ([holds]).
 */
object PayConfirm {
    private const val PREFS = "pay_confirm"
    private const val CHANNEL = "pay_confirm"
    const val EXTRA_ID = "entry_id"
    const val EXTRA_ASK = "ask"
    const val ACTION_OK = "com.simbio.don.action.PAY_OK"
    private const val NOTIFICATION_BASE = 4_000
    private const val ASK_NOTIFICATION_BASE = 5_000

    /** 답하지 않은 확인 알림은 반나절 뒤 저절로 지운다 (기록·질문은 그대로) */
    private const val TIMEOUT_MS = 12 * 60 * 60 * 1000L

    /** 알림으로 뜻이 바뀐 기록(지출 → 이체)으로 볼 시간 차 */
    private const val CHANGED_WINDOW_SECONDS = 10 * 60L

    /** 창 하나: 적힌 기록([ask] false) 또는 확인함 항목([ask] true) */
    data class Key(val ask: Boolean, val id: Long)

    /** 창 시험하기: 예시 결제 (적지 않는다) */
    const val TEST_ID = 999_999_999L
    val TEST = Key(false, TEST_ID)

    /** 어떻게 알렸는지: 화면 위 창 / 알림 / 잠겨 있어 알림 + 풀면 창 / 권한이 없어 아무것도 못 함 */
    enum class Shown { WINDOW, NOTICE, LATER, BLOCKED }

    /** 알림 하나를 적은 결과 (점검 기록용) */
    data class Recorded(val shown: List<Shown>, val added: Boolean)

    /** 잠겨 있어 미룬 창은 이 시간 안에 풀면 띄운다 */
    private const val LATER_MS = 2 * 60 * 60 * 1000L
    private val later = LinkedHashMap<Key, Long>()
    private var unlock: BroadcastReceiver? = null

    /** 알림 권한을 앱이 한 번 물어봤는지 */
    fun askedNotify(c: Context): Boolean = prefs(c).getBoolean("asked_notify", false)

    fun markAskedNotify(c: Context) = prefs(c).edit().putBoolean("asked_notify", true).apply()

    /** 알림을 보낼 수 있는지 (권한 + 앱 알림이 안 꺼져 있음) */
    fun canNotify(c: Context): Boolean = DailyReminder.canNotify(c) && NotificationManagerCompat.from(c).areNotificationsEnabled()

    /** 창이 닫혀도 저장은 끝까지 */
    internal val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    /** 알림을 하나씩: 앞뒤를 견줘야 해서 */
    private val tracking = Mutex()

    /** 알림으로 연 창([PayConfirmActivity])이 보여 주는 것 */
    private val opened = java.util.Collections.synchronizedSet(mutableSetOf<Key>())

    internal fun hold(k: Key) {
        opened.add(k)
    }

    internal fun release(k: Key) {
        opened.remove(k)
    }

    /** 창이 지금 보여 주고 있는 것 — AI가 그 사이에 먼저 정하지 않게 */
    fun holds(ask: Boolean, id: Long): Boolean {
        val k = Key(ask, id)
        return k in opened || k in PayOverlay.showing
    }

    private fun prefs(c: Context) = c.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    /** 기본으로 켬 (돈 알림마다 바로 확인 — 비오님 요청) */
    fun on(c: Context): Boolean = prefs(c).getBoolean("on", true)

    fun setOn(c: Context, on: Boolean) = prefs(c).edit().putBoolean("on", on).apply()

    /** 앱이 확실하지 않을 때만 띄우기 */
    fun onlyUnsure(c: Context): Boolean = prefs(c).getBoolean("only_unsure", false)

    fun setOnlyUnsure(c: Context, v: Boolean) = prefs(c).edit().putBoolean("only_unsure", v).apply()

    /** 확인 창을 띄울 기록: 알림으로 적힌 돈 기록 (지출·수입·이체·환불·고정) */
    fun popsUp(e: EntryEntity): Boolean = e.source == EntrySource.NOTIFICATION.name && !e.owe

    /** 앱이 확실하지 않은 것: 어느 통장인지 짐작만 했거나 모름, 지출이면 가게 이름·분류를 모름 */
    fun unsure(e: EntryEntity): Boolean = when (e.type) {
        EntryType.TRANSFER.name -> e.settleFor == null && (e.accountId == null || e.toAccountId == null)
        EntryType.INCOME.name -> e.acctGuess || e.accountId == null || e.category == Category.OTHER_INCOME.name
        EntryType.REFUND.name -> e.acctGuess || e.accountId == null
        else -> e.acctGuess || e.accountId == null || e.nameUnknown || e.category == Category.ETC.name
    }

    // ── 알림 하나 앞뒤로 ──

    /** 알림을 적기 전의 모습 */
    data class Before(val lastId: Long, val entries: Map<Long, EntryEntity>, val reviews: Map<Long, ReviewItemEntity>)

    suspend fun before(repo: DonRepository, day: LocalDate): Before = Before(
        repo.lastEntryId(),
        repo.entriesNear(day).associateBy { it.id },
        repo.reviewsNow().associateBy { it.id },
    )

    /** [handle]로 알림([at] 시각)을 적고, 새로 생긴 것을 확인 창에 띄운다. 띄우다 실패해도 적는 일은 그대로 */
    suspend fun record(c: Context, repo: DonRepository, at: LocalDateTime, handle: suspend () -> Unit): Recorded =
        tracking.withLock {
            val was = runCatching { before(repo, at.toLocalDate()) }.getOrNull()
            handle()
            if (was == null) return@withLock Recorded(emptyList(), false)
            val added = runCatching { repo.lastEntryId() > was.lastId || repo.reviewsNow().any { it.id !in was.reviews } }.getOrDefault(false)
            val shown = mutableListOf<Shown>()
            runCatching { onRecorded(c.applicationContext, repo, was, at, shown) }
            Recorded(shown, added)
        }

    /**
     * 알림 하나를 적은 뒤 띄울 것: 새로 적힌 기록(할부는 첫 달 한 번만), 자동 기록(고정 지출·반복 수입)이 알림으로 확인된 것,
     * 다른 쪽 알림이 와서 뜻이 바뀐 기록(지출 → 이체), 새 질문·확인함 항목(다른 쪽 알림이 합쳐진 질문 포함).
     * 다른 앱의 같은 결제가 합쳐진 것은 이미 띄운 것이라 다시 안 띄운다.
     */
    suspend fun onRecorded(c: Context, repo: DonRepository, was: Before, at: LocalDateTime, shown: MutableList<Shown>? = null): List<Key> {
        val app = c.applicationContext
        val atSec = at.atZone(ZoneId.systemDefault()).toEpochSecond()
        val near = repo.entriesNear(at.toLocalDate())
        val entries = (near + repo.entriesAfter(was.lastId)).distinctBy { it.id }
        val reviews = repo.reviewsNow()
        // 창이 떠 있는 것은 새 내용으로 다시 읽게 (바뀌었거나 사라진 것)
        val after = entries.associateBy { it.id }
        val nowReviews = reviews.associateBy { it.id }
        PayOverlay.showing.forEach { k ->
            val changed = if (k.ask) was.reviews[k.id] != nowReviews[k.id] else was.entries[k.id] != after[k.id]
            if (changed) onMain { PayOverlay.reload(k) }
        }
        if (!on(app)) return emptyList()
        val only = onlyUnsure(app)
        val fresh = entries.filter { popsUp(it) }.filter { e ->
            val old = was.entries[e.id]
            when {
                old == null -> e.id > was.lastId
                old.source != EntrySource.NOTIFICATION.name -> true
                old.type != e.type -> e.postedAtEpochSecond?.let { kotlin.math.abs(it - atSec) <= CHANGED_WINDOW_SECONDS } == true
                else -> false
            }
        }.filter { !only || unsure(it) }.distinctBy { e -> e.installmentId?.let { -it } ?: e.id }.sortedBy { it.id }
        val asks = reviews.filter { q -> was.reviews[q.id].let { it == null || it.rawText != q.rawText } }
        val keys = fresh.map { Key(false, it.id) } + asks.map { Key(true, it.id) }
        keys.forEach { k -> present(app, repo, k).let { shown?.add(it) } }
        return keys
    }

    /** 지금 화면 위에, 못 띄우면 알림으로. 화면 위 창을 허용했는데 잠겨 있으면 풀 때 창도 */
    suspend fun present(c: Context, repo: DonRepository, k: Key): Shown {
        if (canPopNow(c) && onMain { PayOverlay.show(c, k) }) return Shown.WINDOW
        val posted = postNotification(c, repo, k)
        if (PayOverlay.allowed(c) && !canPopNow(c)) {
            deferUntilUnlock(c, k)
            return Shown.LATER
        }
        return if (posted) Shown.NOTICE else Shown.BLOCKED
    }

    /** 화면이 켜져 있고 잠겨 있지 않을 때만 바로 띄운다 (잠금 화면 아래에 숨어 못 보고 닫히지 않게) */
    private fun canPopNow(c: Context): Boolean {
        if (!PayOverlay.allowed(c)) return false
        val interactive = c.getSystemService(PowerManager::class.java)?.isInteractive ?: true
        val locked = c.getSystemService(KeyguardManager::class.java)?.isKeyguardLocked ?: false
        return interactive && !locked
    }

    /** 잠금이 풀리면(또는 잠금 없이 화면이 켜지면) 띄울 것. 알림 읽기 서비스가 앱을 살려 둔다 */
    private fun deferUntilUnlock(c: Context, k: Key) {
        synchronized(later) {
            later[k] = System.currentTimeMillis()
            while (later.size > 5) later.remove(later.keys.first())
        }
        synchronized(this) {
            if (unlock != null) return
            val r = object : BroadcastReceiver() {
                override fun onReceive(context: Context, intent: Intent) = showDeferred(context.applicationContext)
            }
            val filter = IntentFilter(Intent.ACTION_USER_PRESENT).apply { addAction(Intent.ACTION_SCREEN_ON) }
            ContextCompat.registerReceiver(c.applicationContext, r, filter, ContextCompat.RECEIVER_NOT_EXPORTED)
            unlock = r
        }
    }

    /** 미뤄 둔 창 띄우기 (메인 스레드). 아직 잠겨 있으면 그대로 둔다 */
    fun showDeferred(c: Context) {
        if (!canPopNow(c)) return
        val now = System.currentTimeMillis()
        val keys = synchronized(later) { later.filterValues { now - it < LATER_MS }.keys.toList().also { later.clear() } }
        keys.forEach { k -> if (PayOverlay.show(c, k)) NotificationManagerCompat.from(c).cancel(notificationId(k)) }
    }

    /** 미뤄 둔 것 비우기 (시험용) */
    fun resetDeferred(c: Context) {
        synchronized(later) { later.clear() }
        synchronized(this) {
            unlock?.let { r -> runCatching { c.applicationContext.unregisterReceiver(r) } }
            unlock = null
        }
    }

    /** 설정의 "창 시험하기": 예시 결제 창을 지금 띄운다 (적지 않는다) */
    suspend fun test(c: Context, repo: DonRepository): Shown = present(c.applicationContext, repo, TEST)

    private suspend fun <T> onMain(block: () -> T): T =
        if (Looper.myLooper() == Looper.getMainLooper()) block() else withContext(Dispatchers.Main) { block() }

    // ── 창에 보일 것 ──

    sealed interface View {
        val accounts: List<AccountEntity>

        data class Entry(
            val entry: EntryEntity,
            val app: String?,
            override val accounts: List<AccountEntity>,
            val frequent: List<Category>,
            /** 지갑 그림에 쓸 지금 잔액 */
            val balances: List<AccountBalance> = emptyList(),
        ) : View

        /** 아직 안 적은 것: 비서 질문([ReviewReason.ASK]) 또는 확인함 항목 */
        data class Ask(val item: ReviewItemEntity, val app: String?, override val accounts: List<AccountEntity>) : View
    }

    /** 창에 보일 것. 그 사이 다른 기록에 합쳐졌거나 이미 답했으면 null */
    suspend fun load(repo: DonRepository, k: Key, today: LocalDate = LocalDate.now()): View? {
        if (k == TEST) {
            val accounts = repo.accountsNow()
            val sample = EntryEntity(
                id = TEST_ID, epochDay = today.toEpochDay(), amount = 4_500, label = "창 시험 (적지 않아요)", type = EntryType.SPEND.name,
                source = EntrySource.NOTIFICATION.name, category = Category.CAFE.name,
                accountId = accounts.firstOrNull { !it.hidden }?.id,
                minuteOfDay = LocalDateTime.now().let { it.hour * 60 + it.minute },
            )
            return View.Entry(sample, "Midas", accounts, repo.frequentCategories(today), repo.balancesNow(today))
        }
        if (k.ask) {
            val q = repo.reviewsNow().firstOrNull { it.id == k.id } ?: return null
            return View.Ask(q, repo.appNameOf(q.packageName), repo.accountsNow())
        }
        val e = repo.entryNow(k.id)?.takeIf { popsUp(it) } ?: return null
        return View.Entry(e, repo.appNameOf(e.packageName), repo.accountsNow(), repo.frequentCategories(today), repo.balancesNow(today))
    }

    // ── 고른 것 적기 ──

    /**
     * 창에서 고른 것을 적는다. 창을 띄운 뒤 다른 쪽 알림·AI가 기록을 고쳤을 수 있어서, 창에서 **바꾼 칸만** 지금 기록에 얹는다.
     * 통장·분류를 바꿨으면 기록 고치기와 같은 길로 배우고(끝자리·앱·가게 → 통장, 가게 → 분류), 짐작한 통장을 맞다고 하면 확실하게 둔다.
     */
    suspend fun save(c: Context, repo: DonRepository, shown: EntryEntity, accountId: Long?, toAccountId: Long?, category: String): EntryEntity? {
        if (shown.id == TEST_ID) return null
        val now = repo.entryNow(shown.id) ?: return null
        // 그 사이 이체 등으로 바뀌었으면 손대지 않는다
        if (now.type != shown.type) return now
        val updated = now.copy(
            accountId = if (accountId != shown.accountId) accountId else now.accountId,
            toAccountId = if (toAccountId != shown.toAccountId) toAccountId else now.toAccountId,
            category = if (category != shown.category) category else now.category,
        )
        if (updated != now) repo.updateEntry(updated, now, applyToSameLabel = false)
        repo.entryNow(shown.id)?.let { e ->
            val a = e.accountId
            if (e.acctGuess && a != null) repo.chooseAccount(e.id, a, rememberApp = false)
        }
        val app = c.applicationContext
        NotifJudge.userDecided(app, listOf(shown.id))
        cancel(app, Key(false, shown.id))
        changed(app)
        return repo.entryNow(shown.id)
    }

    /** 창이 바로 닫혀도 끝까지 적는다 */
    fun saveLater(c: Context, repo: DonRepository, shown: EntryEntity, accountId: Long?, toAccountId: Long?, category: String) {
        val app = c.applicationContext
        scope.launch { runCatching { save(app, repo, shown, accountId, toAccountId, category) } }
    }

    /**
     * 비서 질문에 답한다 ([com.simbio.don.app.data.DonRepository.answerAsk]). 지출·수입·환불·고정처럼 통장·분류를
     * 더 볼 수 있는 답이면 새로 적은 기록 번호 (이어서 확인 창), 아니면 null. AI가 그 사이에 먼저 답했으면 아무것도 안 한다.
     */
    suspend fun answer(c: Context, repo: DonRepository, item: ReviewItemEntity, g: AskGuess, remember: Boolean): Long? {
        val app = c.applicationContext
        val ids = repo.answerAsk(item.id, g, remember)
        NotifJudge.userDecided(app, ids)
        cancel(app, Key(true, item.id))
        changed(app)
        val follow = g.kind == AskKind.SPEND || g.kind == AskKind.FIXED || g.kind == AskKind.INCOME || g.kind == AskKind.SALARY || g.kind == AskKind.REFUND
        if (!follow) return null
        return ids.firstOrNull { id -> repo.entryNow(id)?.let { popsUp(it) } == true }
    }

    /** 확인함 항목(중복 의심·환불·고정비 비슷 등)에 답한다. 새로 적은 기록이 있으면 그 번호 */
    suspend fun resolve(c: Context, repo: DonRepository, item: ReviewItemEntity, r: ReviewResolution): Long? {
        val app = c.applicationContext
        val last = repo.lastEntryId()
        repo.resolveReview(item, r)
        val ids = repo.entriesAfter(last)
        NotifJudge.userDecided(app, ids.map { it.id })
        cancel(app, Key(true, item.id))
        changed(app)
        return ids.firstOrNull { popsUp(it) }?.id
    }

    private fun changed(app: Context) {
        Widgets.refresh(app)
        PcAuto.trigger(app, wait = 30_000)
    }

    /** "맞아요": 짐작한 그대로 확인 */
    suspend fun confirm(c: Context, repo: DonRepository, k: Key) {
        if (k.ask) {
            val item = repo.reviewsNow().firstOrNull { it.id == k.id && it.reason == ReviewReason.ASK.name } ?: return
            val g = AskGuess.decode(item.guess) ?: return
            answer(c, repo, item, g, remember = true)
        } else {
            if (k == TEST) {
                cancel(c, k)
                return
            }
            val e = repo.entryNow(k.id) ?: return
            save(c, repo, e, e.accountId, e.toAccountId, e.category)
        }
    }

    /** 자세히 고치기: 앱의 기록 고치기 화면 */
    fun detailIntent(c: Context, id: Long): Intent =
        Intent(c, MainActivity::class.java)
            .setAction(MainActivity.ACTION_EDIT)
            .putExtra(MainActivity.EXTRA_ENTRY, id)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)

    // ── 알림으로 (다른 앱 위에 못 띄울 때) ──

    fun notificationId(k: Key): Int = (if (k.ask) ASK_NOTIFICATION_BASE else NOTIFICATION_BASE) + (k.id % 1000).toInt()

    /** 알림 글 (이 폰 안에서만 만든다): "6,500원 · 스타벅스" / "신한카드 · 카페·간식 — 맞나요? 눌러서 바꿀 수 있어요" */
    fun message(e: EntryEntity, names: Map<Long, String>, app: String?): Pair<String, String> {
        val name = if (e.nameUnknown || e.label.isBlank()) app ?: "알림" else e.label
        val acct = e.accountId?.let(names::get)
        fun guessed(a: String) = if (e.acctGuess) "$a(짐작)" else a
        val tail = " — 맞나요? 눌러서 바꿀 수 있어요"
        return when (e.type) {
            EntryType.INCOME.name ->
                "+${Won.format(e.amount)} · $name" to "${acct?.let(::guessed)?.let { "$it(으)로" } ?: "어느 통장인지 몰라요"} 들어옴 · ${Category.of(e.category).label}$tail"
            EntryType.REFUND.name ->
                "+${Won.format(e.amount)} · $name 환불" to "${acct?.let(::guessed) ?: "어느 통장인지 몰라요"}$tail"
            EntryType.TRANSFER.name ->
                "${Won.format(e.amount)} · $name" to "${acct ?: "?"} → ${e.toAccountId?.let(names::get) ?: "?"}$tail"
            else ->
                "${Won.format(e.amount)} · $name" to "${acct?.let(::guessed) ?: "어디서 나갔는지 몰라요"} · ${Category.of(e.category).label}$tail"
        }
    }

    /** 확인함 항목 알림: "30,000원 · 홍길동" / "내 통장끼리 이체 같아요 — 눌러서 골라요" */
    fun askMessage(q: ReviewItemEntity, names: Map<Long, String>): Pair<String, String> {
        val income = q.action == com.simbio.don.notify.RuleAction.INCOME.name || q.action == com.simbio.don.notify.RuleAction.REFUND.name
        val title = (if (income) "+" else "") + Won.format(q.amount) + " · " + q.label.ifBlank { "알림" }
        val g = AskGuess.decode(q.guess)
        val body = if (q.reason == ReviewReason.ASK.name && g != null) {
            com.simbio.don.app.ui.askSentence(g, names) + " — 눌러서 골라요"
        } else {
            "어떤 돈인지 확인해 주세요"
        }
        return title to body
    }

    /** 확인 알림. 보냈으면 true (권한이 없으면 false) */
    suspend fun postNotification(c: Context, repo: DonRepository, k: Key): Boolean {
        if (k == TEST) return post(c, k, "4,500원 · 창 시험", "알림은 잘 와요. 눌러서 창도 확인해 보세요", okButton = false)
        val names = repo.accountsNow().associate { it.id to it.name }
        return if (k.ask) {
            val q = repo.reviewsNow().firstOrNull { it.id == k.id } ?: return false
            val (title, body) = askMessage(q, names)
            post(c, k, title, body, okButton = q.reason == ReviewReason.ASK.name && AskGuess.decode(q.guess) != null)
        } else {
            val e = repo.entryNow(k.id) ?: return false
            val (title, body) = message(e, names, repo.appNameOf(e.packageName))
            post(c, k, title, body, okButton = true)
        }
    }

    @SuppressLint("MissingPermission")
    private fun post(c: Context, k: Key, title: String, body: String, okButton: Boolean): Boolean {
        if (!canNotify(c)) return false
        val nm = c.getSystemService(NotificationManager::class.java) ?: return false
        nm.createNotificationChannel(NotificationChannel(CHANNEL, c.getString(R.string.pay_confirm_channel), NotificationManager.IMPORTANCE_HIGH))
        val nid = notificationId(k)
        val flags = PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        val open = PendingIntent.getActivity(
            c, nid,
            Intent(c, PayConfirmActivity::class.java).putExtra(EXTRA_ID, k.id).putExtra(EXTRA_ASK, k.ask).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            flags,
        )
        // 잠금 화면에는 금액·가게를 안 보인다
        val public = NotificationCompat.Builder(c, CHANNEL)
            .setSmallIcon(R.drawable.ic_payments_fill)
            .setContentTitle("돈 알림 확인")
            .setContentText("눌러서 통장·분류를 확인해요")
            .build()
        val b = NotificationCompat.Builder(c, CHANNEL)
            .setSmallIcon(R.drawable.ic_payments_fill)
            .setContentTitle(title)
            .setContentText(body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setCategory(NotificationCompat.CATEGORY_REMINDER)
            .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
            .setPublicVersion(public)
            .setContentIntent(open)
            .setAutoCancel(true)
            .setTimeoutAfter(TIMEOUT_MS)
        if (okButton) {
            val ok = PendingIntent.getBroadcast(
                c, nid,
                Intent(c, PayConfirmReceiver::class.java).setAction(ACTION_OK).putExtra(EXTRA_ID, k.id).putExtra(EXTRA_ASK, k.ask),
                flags,
            )
            b.addAction(0, "맞아요", ok)
        }
        NotificationManagerCompat.from(c).notify(nid, b.build())
        return true
    }

    fun cancel(c: Context, k: Key) {
        synchronized(later) { later.remove(k) }
        NotificationManagerCompat.from(c).cancel(notificationId(k))
    }
}

/**
 * 다른 앱 위의 확인 카드 ("다른 앱 위에 표시" 권한). 지금 쓰는 앱의 글자 입력·뒤로 가기는 막지 않고(포커스를 안 가져감),
 * 카드 밖을 누르면 아래 앱으로 간다. 여럿이면 차례로 하나씩, 손대지 않으면 잠시 뒤 닫는다
 * (적힌 기록은 그대로, 아직 안 적은 질문은 알림으로 남긴다).
 */
object PayOverlay {
    private const val AUTO_CLOSE_MS = 40_000L
    private val main by lazy { Handler(Looper.getMainLooper()) }
    private val queue = mutableStateListOf<PayConfirm.Key>()
    private val versions = mutableStateMapOf<PayConfirm.Key, Int>()
    private var view: ComposeView? = null
    private var owner: OverlayOwner? = null

    fun allowed(c: Context): Boolean = Settings.canDrawOverlays(c)

    /** 지금 떠 있거나 기다리는 것 */
    val showing: List<PayConfirm.Key> get() = queue.toList()

    /** 메인 스레드에서. 못 띄우면 false (그때는 알림으로) */
    fun show(c: Context, k: PayConfirm.Key): Boolean {
        if (k in queue) return true
        val app = c.applicationContext
        if (!allowed(app)) return false
        if (view == null) {
            val ok = runCatching { attach(app) }.isSuccess
            if (!ok) {
                detach(app)
                return false
            }
        }
        queue.add(k)
        return true
    }

    /** 내용이 바뀌었으니 다시 읽어 그린다 */
    fun reload(k: PayConfirm.Key) {
        if (k in queue) versions[k] = (versions[k] ?: 0) + 1
    }

    /** 다 닫기 (시험용) */
    fun closeAll(c: Context) {
        queue.clear()
        versions.clear()
        detach(c.applicationContext)
    }

    private fun done(c: Context, k: PayConfirm.Key) {
        queue.remove(k)
        versions.remove(k)
        if (queue.isEmpty()) {
            // 누른 그 창을 그리는 중에 떼지 않게 다음 차례에
            main.post { if (queue.isEmpty()) detach(c) }
            // 창이 떠 있어 미뤄 둔 AI 확인
            NotifJudge.trigger(c)
        }
    }

    /** 첫 창을 [next] 확인 창으로 바꾼다 (질문에 답해 새로 적힌 기록) */
    private fun follow(c: Context, k: PayConfirm.Key, next: Long?) {
        if (next != null) {
            val key = PayConfirm.Key(false, next)
            if (key !in queue) queue.add(queue.indexOf(k).coerceAtLeast(0) + 1, key)
        }
        done(c, k)
    }

    private fun attach(c: Context) {
        DonColors.palette = UiPrefs.palette(c)
        Motion.reduced = UiPrefs.systemAnimationsOff(c) && !UiPrefs.effectsAlways(c)
        val wm = c.getSystemService(WindowManager::class.java) ?: error("창 관리자 없음")
        val o = OverlayOwner().also { it.start() }
        owner = o
        val v = ComposeView(ContextThemeWrapper(c, R.style.Theme_Don)).apply {
            setViewTreeLifecycleOwner(o)
            setViewTreeSavedStateRegistryOwner(o)
            setContent { DonTheme { Content(c) } }
        }
        view = v
        val lp = WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL,
            PixelFormat.TRANSLUCENT,
        ).apply {
            gravity = Gravity.BOTTOM
            title = "Midas 돈 알림 확인"
        }
        wm.addView(v, lp)
    }

    private fun detach(c: Context) {
        val v = view
        view = null
        owner?.stop()
        owner = null
        if (v != null) {
            runCatching { c.getSystemService(WindowManager::class.java)?.removeView(v) }
            runCatching { v.disposeComposition() }
        }
    }

    @Composable
    private fun Content(c: Context) {
        val k = queue.firstOrNull() ?: return
        var touches by remember(k) { mutableStateOf(0) }
        // 손대지 않으면 잠시 뒤 닫는다 — 만지는 동안은 기다린다. 안 적은 질문은 놓치지 않게 알림으로
        LaunchedEffect(k, touches) {
            delay(AUTO_CLOSE_MS)
            if (k.ask) PayConfirm.scope.launch { runCatching { PayConfirm.postNotification(c, DonRepository.get(c), k) } }
            done(c, k)
        }
        Box(
            Modifier.fillMaxWidth().padding(start = 10.dp, end = 10.dp, top = 6.dp, bottom = 14.dp)
                .pointerInput(k) {
                    awaitPointerEventScope {
                        while (true) {
                            awaitPointerEvent(PointerEventPass.Initial)
                            touches++
                        }
                    }
                },
        ) {
            key(k, versions[k] ?: 0) {
                PayConfirmHost(
                    k,
                    queue.size - 1,
                    onDone = { done(c, k) },
                    onFollow = { next -> follow(c, k, next) },
                    onDetail = { e ->
                        runCatching { c.startActivity(PayConfirm.detailIntent(c, e.id)) }
                        done(c, k)
                    },
                    modifier = Modifier.heightIn(max = 620.dp),
                )
            }
        }
    }
}

/** 창 밖(서비스)에서 그리는 Compose 창의 수명 — 띄울 때 켜고, 닫을 때 끈다 */
private class OverlayOwner : SavedStateRegistryOwner {
    private val registry = LifecycleRegistry(this)
    private val saved = SavedStateRegistryController.create(this)
    override val lifecycle: Lifecycle get() = registry
    override val savedStateRegistry: SavedStateRegistry get() = saved.savedStateRegistry

    fun start() {
        saved.performRestore(null)
        registry.currentState = Lifecycle.State.RESUMED
    }

    fun stop() {
        if (registry.currentState != Lifecycle.State.INITIALIZED && registry.currentState != Lifecycle.State.DESTROYED) {
            registry.currentState = Lifecycle.State.DESTROYED
        }
    }
}

/** 확인 알림을 누르면 뜨는 창 (지금 화면 위에 반투명 바탕 + 아래쪽 카드). 바탕을 누르면 닫는다 */
class PayConfirmActivity : ComponentActivity() {
    private var current by mutableStateOf<PayConfirm.Key?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        DonColors.palette = UiPrefs.palette(this)
        Motion.reduced = UiPrefs.systemAnimationsOff(this) && !UiPrefs.effectsAlways(this)
        if (!read(intent)) {
            finish()
            return
        }
        setContent {
            DonTheme {
                Box(
                    Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.45f))
                        .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) { finish() }
                        .safeDrawingPadding()
                        .padding(10.dp),
                    contentAlignment = Alignment.BottomCenter,
                ) {
                    // 카드를 눌러도 닫히지 않게 여기서 받는다
                    Box(Modifier.clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) {}) {
                        val k = current ?: return@Box
                        key(k) {
                            PayConfirmHost(
                                k,
                                0,
                                onDone = { finish() },
                                onFollow = { next -> if (next == null) finish() else show(PayConfirm.Key(false, next)) },
                                onDetail = { e ->
                                    startActivity(PayConfirm.detailIntent(this@PayConfirmActivity, e.id))
                                    finish()
                                },
                            )
                        }
                    }
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        read(intent)
    }

    override fun onStart() {
        super.onStart()
        current?.let { PayConfirm.hold(it) }
    }

    override fun onStop() {
        current?.let { PayConfirm.release(it) }
        super.onStop()
    }

    private fun show(k: PayConfirm.Key) {
        current?.let { PayConfirm.release(it) }
        current = k
        PayConfirm.hold(k)
    }

    private fun read(intent: Intent?): Boolean {
        val id = intent?.getLongExtra(PayConfirm.EXTRA_ID, -1L) ?: -1L
        if (id <= 0) return false
        val k = PayConfirm.Key(intent?.getBooleanExtra(PayConfirm.EXTRA_ASK, false) == true, id)
        PayConfirm.cancel(this, k)
        show(k)
        return true
    }
}

/** 확인 알림의 "맞아요" — 앱을 열지 않고 짐작대로 확인 */
class PayConfirmReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != PayConfirm.ACTION_OK) return
        val id = intent.getLongExtra(PayConfirm.EXTRA_ID, -1L)
        if (id <= 0) return
        val k = PayConfirm.Key(intent.getBooleanExtra(PayConfirm.EXTRA_ASK, false), id)
        val app = context.applicationContext
        PayConfirm.cancel(app, k)
        val pending = goAsync()
        PayConfirm.scope.launch {
            try {
                runCatching { PayConfirm.confirm(app, DonRepository.get(app), k) }
            } finally {
                pending.finish()
            }
        }
    }
}
