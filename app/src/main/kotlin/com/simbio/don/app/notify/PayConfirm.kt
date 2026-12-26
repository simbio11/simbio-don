package com.simbio.don.app.notify

import android.annotation.SuppressLint
import android.app.KeyguardManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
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
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateListOf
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
import com.simbio.don.app.data.AccountEntity
import com.simbio.don.app.data.DonRepository
import com.simbio.don.app.data.EntryEntity
import com.simbio.don.app.pc.PcAuto
import com.simbio.don.app.ui.DonColors
import com.simbio.don.app.ui.DonTheme
import com.simbio.don.app.ui.PayConfirmHost
import com.simbio.don.app.widget.Widgets
import com.simbio.don.budget.Category
import com.simbio.don.budget.EntrySource
import com.simbio.don.budget.EntryType
import com.simbio.don.budget.Won
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.LocalDate

/**
 * 결제하면 바로 확인 (0.54, 비오님 요청): 결제 알림으로 지출이 적히면 그 자리에서 앱이 짐작한 것
 * (금액·가게·어디서 나갔는지·분류)을 보이고 고르게 한다.
 *
 * - "다른 앱 위에 표시"를 허용했고 화면이 켜져 잠겨 있지 않으면: 지금 화면 위에 카드 창 ([PayOverlay])
 * - 아니면: 높은 중요도 알림 — 누르면 같은 카드 창 ([PayConfirmActivity]), "맞아요" 단추로 바로 확인 ([PayConfirmReceiver])
 *
 * 모두 이 폰 안에서만: 알림 글은 읽은 그대로 이 폰 DB에만 있고, 창에는 앱이 적은 기록만 보인다.
 * 고른 것은 기록 고치기와 같은 길([DonRepository.updateEntry])로 배우고, 사람이 정한 것이라 AI가 다시 고치지 않는다.
 */
object PayConfirm {
    private const val PREFS = "pay_confirm"
    private const val CHANNEL = "pay_confirm"
    const val EXTRA_ID = "entry_id"
    const val ACTION_OK = "com.simbio.don.action.PAY_OK"
    private const val NOTIFICATION_BASE = 4_000

    /** 답하지 않은 확인 알림은 반나절 뒤 저절로 지운다 (기록은 짐작대로 그대로) */
    private const val TIMEOUT_MS = 12 * 60 * 60 * 1000L

    /** 창이 닫혀도 저장은 끝까지 */
    internal val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private fun prefs(c: Context) = c.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    /** 기본으로 켬 (결제마다 바로 확인 — 비오님 요청) */
    fun on(c: Context): Boolean = prefs(c).getBoolean("on", true)

    fun setOn(c: Context, on: Boolean) = prefs(c).edit().putBoolean("on", on).apply()

    /** 앱이 확실하지 않을 때만 띄우기 */
    fun onlyUnsure(c: Context): Boolean = prefs(c).getBoolean("only_unsure", false)

    fun setOnlyUnsure(c: Context, v: Boolean) = prefs(c).edit().putBoolean("only_unsure", v).apply()

    /** 확인 창을 띄울 기록: 알림으로 적힌 지출 (이체·수입·환불·정산·고정 지출은 빼고) */
    fun popsUp(e: EntryEntity): Boolean =
        e.source == EntrySource.NOTIFICATION.name && (e.type == EntryType.SPEND.name || e.type == EntryType.EXCEPTION.name) &&
            e.settleFor == null && !e.owe && e.fixedId == null

    /** 앱이 확실하지 않은 것: 어디서 나갔는지 짐작만 했거나 모름, 가게 이름 모름, 분류를 못 정함(기타) */
    fun unsure(e: EntryEntity): Boolean =
        e.acctGuess || e.accountId == null || e.nameUnknown || e.category == Category.ETC.name

    /**
     * 알림 하나를 적은 뒤: [after] 번호 뒤에 이 앱([pkg]) 알림으로 새로 적힌 지출을 띄운다 (할부는 첫 달 한 번만).
     * 다른 앱 알림과 합쳐진 것(새 기록이 아님)은 이미 띄운 것이라 다시 안 띄운다. 띄운 기록 번호.
     */
    suspend fun onRecorded(c: Context, repo: DonRepository, after: Long, pkg: String): List<Long> {
        val app = c.applicationContext
        if (!on(app)) return emptyList()
        val only = onlyUnsure(app)
        val fresh = repo.entriesAfter(after)
            .filter { it.packageName == pkg && popsUp(it) && (!only || unsure(it)) }
            .distinctBy { e -> e.installmentId?.let { -it } ?: e.id }
        fresh.forEach { present(app, repo, it) }
        return fresh.map { it.id }
    }

    private suspend fun present(c: Context, repo: DonRepository, e: EntryEntity) {
        if (canPopNow(c) && onMain { PayOverlay.show(c, e.id) }) return
        val account = e.accountId?.let { id -> repo.accountsNow().firstOrNull { it.id == id }?.name }
        notify(c, e, account, repo.appNameOf(e.packageName))
    }

    /** 화면이 켜져 있고 잠겨 있지 않을 때만 바로 띄운다 (잠금 화면 아래에 숨어 못 보고 닫히지 않게) */
    private fun canPopNow(c: Context): Boolean {
        if (!PayOverlay.allowed(c)) return false
        val interactive = c.getSystemService(PowerManager::class.java)?.isInteractive ?: true
        val locked = c.getSystemService(KeyguardManager::class.java)?.isKeyguardLocked ?: false
        return interactive && !locked
    }

    private suspend fun <T> onMain(block: () -> T): T =
        if (Looper.myLooper() == Looper.getMainLooper()) block() else withContext(Dispatchers.Main) { block() }

    // ── 창에 보일 것 ──

    data class View(val entry: EntryEntity, val app: String?, val accounts: List<AccountEntity>, val frequent: List<Category>)

    /** 창에 보일 기록·자산·자주 쓴 분류. 그 사이 다른 기록에 합쳐졌거나 지출이 아니게 됐으면 null */
    suspend fun load(repo: DonRepository, id: Long, today: LocalDate = LocalDate.now()): View? {
        val e = repo.entryNow(id)?.takeIf { popsUp(it) } ?: return null
        return View(e, repo.appNameOf(e.packageName), repo.accountsNow(), repo.frequentCategories(today))
    }

    // ── 고른 것 적기 ──

    /**
     * 창에서 고른 것을 적는다. 창을 띄운 뒤 다른 쪽 알림·AI가 기록을 고쳤을 수 있어서, 창에서 **바꾼 칸만** 지금 기록에 얹는다.
     * 통장·분류를 바꿨으면 기록 고치기와 같은 길로 배우고(끝자리·앱·가게 → 통장, 가게 → 분류), 짐작한 통장을 맞다고 하면 확실하게 둔다.
     */
    suspend fun save(c: Context, repo: DonRepository, shown: EntryEntity, accountId: Long?, category: String): EntryEntity? {
        val now = repo.entryNow(shown.id) ?: return null
        // 그 사이 이체 등으로 바뀌었으면 손대지 않는다
        if (now.type != shown.type) return now
        val updated = now.copy(
            accountId = if (accountId != shown.accountId) accountId else now.accountId,
            category = if (category != shown.category) category else now.category,
        )
        if (updated != now) repo.updateEntry(updated, now, applyToSameLabel = false)
        repo.entryNow(shown.id)?.let { e ->
            val a = e.accountId
            if (e.acctGuess && a != null) repo.chooseAccount(e.id, a, rememberApp = false)
        }
        val app = c.applicationContext
        NotifJudge.userDecided(app, listOf(shown.id))
        cancelNotification(app, shown.id)
        Widgets.refresh(app)
        PcAuto.trigger(app, wait = 30_000)
        return repo.entryNow(shown.id)
    }

    /** 창이 바로 닫혀도 끝까지 적는다 */
    fun saveLater(c: Context, repo: DonRepository, shown: EntryEntity, accountId: Long?, category: String) {
        val app = c.applicationContext
        scope.launch { runCatching { save(app, repo, shown, accountId, category) } }
    }

    /** "맞아요": 짐작한 그대로 확인 */
    suspend fun confirm(c: Context, repo: DonRepository, id: Long): EntryEntity? {
        val e = repo.entryNow(id) ?: return null
        return save(c, repo, e, e.accountId, e.category)
    }

    /** 자세히 고치기: 앱의 기록 고치기 화면 */
    fun detailIntent(c: Context, id: Long): Intent =
        Intent(c, MainActivity::class.java)
            .setAction(MainActivity.ACTION_EDIT)
            .putExtra(MainActivity.EXTRA_ENTRY, id)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)

    // ── 알림으로 (다른 앱 위에 못 띄울 때) ──

    fun notificationId(id: Long): Int = NOTIFICATION_BASE + (id % 1000).toInt()

    /** 알림 글 (이 폰 안에서만 만든다): "4,500원 · 스타벅스" / "신한카드 · 카페·간식 — 맞나요? 눌러서 바꿀 수 있어요" */
    fun message(e: EntryEntity, account: String?, app: String?): Pair<String, String> {
        val name = if (e.nameUnknown || e.label.isBlank()) app ?: "결제" else e.label
        val where = account?.let { if (e.acctGuess) "$it(짐작)" else it } ?: "어디서 나갔는지 몰라요"
        return "${Won.format(e.amount)} · $name" to "$where · ${Category.of(e.category).label} — 맞나요? 눌러서 바꿀 수 있어요"
    }

    @SuppressLint("MissingPermission")
    fun notify(c: Context, e: EntryEntity, account: String?, app: String?) {
        if (!DailyReminder.canNotify(c)) return
        val nm = c.getSystemService(NotificationManager::class.java) ?: return
        nm.createNotificationChannel(NotificationChannel(CHANNEL, c.getString(R.string.pay_confirm_channel), NotificationManager.IMPORTANCE_HIGH))
        val nid = notificationId(e.id)
        val flags = PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        val open = PendingIntent.getActivity(
            c, nid,
            Intent(c, PayConfirmActivity::class.java).putExtra(EXTRA_ID, e.id).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            flags,
        )
        val ok = PendingIntent.getBroadcast(c, nid, Intent(c, PayConfirmReceiver::class.java).setAction(ACTION_OK).putExtra(EXTRA_ID, e.id), flags)
        val (title, body) = message(e, account, app)
        // 잠금 화면에는 금액·가게를 안 보인다
        val public = NotificationCompat.Builder(c, CHANNEL)
            .setSmallIcon(R.drawable.ic_payments_fill)
            .setContentTitle("결제 확인")
            .setContentText("눌러서 결제 수단·분류를 확인해요")
            .build()
        val n = NotificationCompat.Builder(c, CHANNEL)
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
            .addAction(0, "맞아요", ok)
            .build()
        NotificationManagerCompat.from(c).notify(nid, n)
    }

    fun cancelNotification(c: Context, id: Long) = NotificationManagerCompat.from(c).cancel(notificationId(id))
}

/**
 * 다른 앱 위의 결제 확인 카드 ("다른 앱 위에 표시" 권한). 지금 쓰는 앱의 글자 입력·뒤로 가기는 막지 않고(포커스를 안 가져감),
 * 카드 밖을 누르면 아래 앱으로 간다. 결제가 여럿이면 차례로 하나씩, 손대지 않으면 잠시 뒤 닫는다(짐작대로 적힌 그대로).
 */
object PayOverlay {
    private const val AUTO_CLOSE_MS = 40_000L
    private val main by lazy { Handler(Looper.getMainLooper()) }
    private val queue = mutableStateListOf<Long>()
    private var view: ComposeView? = null
    private var owner: OverlayOwner? = null

    fun allowed(c: Context): Boolean = Settings.canDrawOverlays(c)

    /** 지금 떠 있거나 기다리는 기록 번호 (시험·설정용) */
    val showing: List<Long> get() = queue.toList()

    /** 메인 스레드에서. 못 띄우면 false (그때는 알림으로) */
    fun show(c: Context, id: Long): Boolean {
        if (id in queue) return true
        val app = c.applicationContext
        if (!allowed(app)) return false
        if (view == null) {
            val ok = runCatching { attach(app) }.isSuccess
            if (!ok) {
                detach(app)
                return false
            }
        }
        queue.add(id)
        return true
    }

    /** 다 닫기 (시험용) */
    fun closeAll(c: Context) {
        queue.clear()
        detach(c.applicationContext)
    }

    private fun done(c: Context, id: Long) {
        queue.remove(id)
        // 누른 그 창을 그리는 중에 떼지 않게 다음 차례에
        if (queue.isEmpty()) main.post { if (queue.isEmpty()) detach(c) }
    }

    private fun attach(c: Context) {
        DonColors.palette = UiPrefs.palette(c)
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
            title = "Midas 결제 확인"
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
        val id = queue.firstOrNull() ?: return
        var touches by remember(id) { mutableStateOf(0) }
        // 손대지 않으면 잠시 뒤 닫는다 — 만지는 동안은 기다린다
        LaunchedEffect(id, touches) {
            delay(AUTO_CLOSE_MS)
            done(c, id)
        }
        Box(
            Modifier.fillMaxWidth().padding(start = 10.dp, end = 10.dp, top = 6.dp, bottom = 14.dp)
                .pointerInput(id) {
                    awaitPointerEventScope {
                        while (true) {
                            awaitPointerEvent(PointerEventPass.Initial)
                            touches++
                        }
                    }
                },
        ) {
            PayConfirmHost(
                id,
                queue.size - 1,
                onDone = { done(c, id) },
                onDetail = { e ->
                    runCatching { c.startActivity(PayConfirm.detailIntent(c, e.id)) }
                    done(c, id)
                },
                modifier = Modifier.heightIn(max = 560.dp),
            )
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

/** 결제 확인 알림을 누르면 뜨는 창 (지금 화면 위에 반투명 바탕 + 아래쪽 카드). 바탕을 누르면 닫는다 */
class PayConfirmActivity : ComponentActivity() {
    private var entryId by mutableLongStateOf(-1L)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        DonColors.palette = UiPrefs.palette(this)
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
                        PayConfirmHost(
                            entryId,
                            0,
                            onDone = { finish() },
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

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        read(intent)
    }

    private fun read(intent: Intent?): Boolean {
        val id = intent?.getLongExtra(PayConfirm.EXTRA_ID, -1L) ?: -1L
        if (id <= 0) return false
        PayConfirm.cancelNotification(this, id)
        entryId = id
        return true
    }
}

/** 결제 확인 알림의 "맞아요" — 앱을 열지 않고 짐작대로 확인 */
class PayConfirmReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != PayConfirm.ACTION_OK) return
        val id = intent.getLongExtra(PayConfirm.EXTRA_ID, -1L)
        if (id <= 0) return
        val app = context.applicationContext
        PayConfirm.cancelNotification(app, id)
        val pending = goAsync()
        PayConfirm.scope.launch {
            try {
                runCatching { PayConfirm.confirm(app, DonRepository.get(app), id) }
            } finally {
                pending.finish()
            }
        }
    }
}
