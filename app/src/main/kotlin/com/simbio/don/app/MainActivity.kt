package com.simbio.don.app

import android.Manifest
import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import kotlinx.coroutines.launch
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.background
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.graphics.graphicsLayer
import com.simbio.don.app.ui.kit.Feedback
import androidx.lifecycle.lifecycleScope
import androidx.compose.ui.platform.compositionContext
import androidx.compose.ui.graphics.toArgb
import androidx.activity.SystemBarStyle
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import com.simbio.don.app.ui.kit.twoFingerDrag
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Snackbar
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.core.app.NotificationManagerCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.simbio.don.app.data.EntryEntity
import com.simbio.don.app.data.HomeState
import com.simbio.don.app.data.LookResult
import com.simbio.don.app.data.QuickPick
import com.simbio.don.app.data.toRule
import com.simbio.don.app.lock.AppLock
import com.simbio.don.app.lock.LockScreen
import com.simbio.don.app.lock.SetPinScreen
import com.simbio.don.app.mall.NaverShopping
import com.simbio.don.app.notify.DailyReminder
import com.simbio.don.app.ui.AccountDetailScreen
import com.simbio.don.app.ui.AccountEditScreen
import com.simbio.don.app.ui.AppState
import com.simbio.don.app.ui.AssetsScreen
import com.simbio.don.app.ui.BudgetsScreen
import com.simbio.don.app.ui.CardsScreen
import com.simbio.don.app.ui.AssetCheckScreen
import com.simbio.don.app.ui.PlanScreen
import com.simbio.don.app.ui.CalendarHooks
import com.simbio.don.app.calendar.PhoneCalendar
import com.simbio.don.app.ui.CollectionScreen
import com.simbio.don.app.ui.TabSwitch
import com.simbio.don.app.ui.ScreenHost
import com.simbio.don.app.ui.ScreenStack
import com.simbio.don.app.ui.MiniGameScreen
import com.simbio.don.app.ui.CategoryManageScreen
import com.simbio.don.app.ui.DayPhase
import com.simbio.don.app.ui.DonColors
import com.simbio.don.app.ui.DonTheme
import com.simbio.don.app.ui.DressScreen
import com.simbio.don.app.ui.EntryDraft
import com.simbio.don.app.ui.EntryEditScreen
import com.simbio.don.app.ui.FurnitureScreen
import com.simbio.don.app.ui.GoalsScreen
import com.simbio.don.app.ui.SplitScreen
import com.simbio.don.app.ui.HomeScreen
import com.simbio.don.app.ui.HouseScreen
import com.simbio.don.app.ui.LedgerMode
import com.simbio.don.app.ui.LedgerScreen
import com.simbio.don.app.ui.MainViewModel
import com.simbio.don.app.ui.MallScreen
import com.simbio.don.app.ui.MilesScreen
import com.simbio.don.app.ui.MockShopScreen
import com.simbio.don.app.ui.OnboardingScreen
import com.simbio.don.app.ui.PixelRoom
import com.simbio.don.app.ui.RecurringIncomeScreen
import com.simbio.don.app.ui.ReviewScreen
import com.simbio.don.app.ui.RoomThemes
import com.simbio.don.app.ui.RuleEditScreen
import com.simbio.don.app.ui.SalaryScreen
import com.simbio.don.app.ui.SearchScreen
import com.simbio.don.app.ui.SettingsScreen
import com.simbio.don.app.ui.SettlementScreen
import com.simbio.don.app.ui.StatsScreen
import com.simbio.don.app.ui.kit.AddFab
import com.simbio.don.app.ui.kit.LocalCharacterLook
import com.simbio.don.app.ui.kit.TabBar
import com.simbio.don.app.ui.kit.TabItem
import com.simbio.don.app.ui.kit.UiIcon
import com.simbio.don.app.ui.ro
import com.simbio.don.app.weather.WeatherService
import com.simbio.don.app.widget.Widgets
import com.simbio.don.budget.Category
import com.simbio.don.budget.EntryType
import com.simbio.don.game.SharedProduct
import com.simbio.don.game.SharedTextParser
import java.time.DayOfWeek
import java.time.LocalDate

private enum class Tab(val label: String, val icon: UiIcon, val selectedIcon: UiIcon) {
    Home("홈", UiIcon.HOME, UiIcon.HOME_ON),
    Ledger("가계부", UiIcon.LIST, UiIcon.LIST_ON),
    Stats("통계", UiIcon.PIE, UiIcon.PIE_ON),
    Assets("자산", UiIcon.BANK, UiIcon.BANK_ON),
    House("내 집", UiIcon.HOUSE, UiIcon.HOUSE_ON),
}

/** AI 비서 패널이 반쯤 열렸을 때 높이 (화면의 몇 분의 몇) */
private const val AI_PEEK = 0.56f

/** 탭 위에 덮어 여는 화면 */
private sealed interface Overlay {
    data class Edit(val existing: EntryEntity?, val initial: EntryDraft? = null) : Overlay
    data object Review : Overlay
    data object Settle : Overlay
    data object Salary : Overlay
    data class EditRule(val packageName: String) : Overlay
    data class Shop(val prefill: SharedProduct?) : Overlay
    data object Budgets : Overlay
    data object Goals : Overlay
    data object Splits : Overlay
    data object CanBuy : Overlay
    data object Wishes : Overlay
    data class Ai(val mode: com.simbio.don.app.ui.AiMode) : Overlay
    data object Settings : Overlay
    data object Search : Overlay
    data class Account(val id: Long) : Overlay
    data class EditAccount(val id: Long?, val type: com.simbio.don.app.data.AccountType? = null) : Overlay
    data object AssetCheck : Overlay
    data object Plans : Overlay

    /** 실제 잔액 맞추기 */
    data object BalanceFix : Overlay

    /** 자동 기록 학습: 배운 가게·앱·카드, 자동 기록률 */
    data object Learned : Overlay

    /** 비서: 물어볼 알림·찾은 문제·기억한 알림·AI 점검 */
    data object Assistant : Overlay

    /** 돈 알림 창 점검 (창이 안 뜰 때) */
    data object PayCheck : Overlay

    /** AI 비서와 대화 (두 손가락으로 위로) */
    data object Chat : Overlay

    /** 캘린더 일정 보기 · 만들기/고치기 */
    data class EventDetail(val event: com.simbio.don.app.calendar.CalEvent) : Overlay
    data class EventEdit(val existing: com.simbio.don.app.calendar.CalEvent?, val date: LocalDate) : Overlay

    /** 홈 꾸미기 (카드 숨기기·차례) */
    data object HomeCards : Overlay
    data object Dress : Overlay
    data object Miles : Overlay
    data object Cards : Overlay
    data object Furniture : Overlay
    data object Mall : Overlay
    data object Categories : Overlay
    data object RecurringIncome : Overlay
    data object Dex : Overlay
    data class Games(val start: com.simbio.don.game.MiniGame?) : Overlay

    /** 새 암호 정하기 (켜기·바꾸기) */
    data object SetPin : Overlay

    /** 잠금 끄기 전에 지금 암호 확인 */
    data object UnlockToTurnOff : Overlay
}

class MainActivity : ComponentActivity() {
    companion object {
        /** 위젯 + 버튼 → 지출 입력 */
        const val ACTION_ADD = "com.simbio.don.action.ADD"

        /** 잔디·달력 위젯 → 가계부 달력 */
        const val ACTION_CALENDAR = "com.simbio.don.action.CALENDAR"

        /** 모은 돈 위젯 → 자산 */
        const val ACTION_ASSETS = "com.simbio.don.action.ASSETS"

        /** 최근 기록 위젯 → 가계부 (날마다 목록) */
        const val ACTION_LEDGER = "com.simbio.don.action.LEDGER"

        /** 이번 달 한눈에 위젯 → 통계 */
        const val ACTION_STATS = "com.simbio.don.action.STATS"

        /** 자동 백업 실패 알림 → 설정 (백업 카드) */
        const val ACTION_BACKUP = "com.simbio.don.action.BACKUP"

        /** 결제 확인 창의 "자세히 고치기" → 그 기록 고치기 화면 ([EXTRA_ENTRY] 기록 번호) */
        const val ACTION_EDIT = "com.simbio.don.action.EDIT"
        const val EXTRA_ENTRY = "entry_id"
    }

    private val vm: MainViewModel by viewModels()
    private var listenerEnabled by mutableStateOf(false)

    /** 결제 확인 창이 뜨는 데 필요한 것들 (홈 안내·점검 화면) */
    private var payStatus by mutableStateOf(com.simbio.don.app.ui.PayStatus())

    private var notifyAskedByButton = false
    private val notifyPermission = registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        refreshPay()
        // 두 번 거절하면 묻는 창이 더 안 떠서 설정 화면으로 보낸다
        if (!granted && notifyAskedByButton && android.os.Build.VERSION.SDK_INT >= 33 &&
            !shouldShowRequestPermissionRationale(android.Manifest.permission.POST_NOTIFICATIONS)
        ) openNotificationSettings()
        notifyAskedByButton = false
    }

    /** 앱 잠금: 잠겨 있으면 잠금 화면만 그린다 */
    private var locked by mutableStateOf(false)
    private var leftAt = 0L

    /** 쇼핑 앱에서 "공유"로 받은 글 — 모의 쇼핑 화면을 연다 */
    private var shared by mutableStateOf<SharedProduct?>(null)

    /** 위젯의 + 버튼 — 지출 입력을 바로 연다 */
    private var addRequested by mutableStateOf(false)

    /** 위젯을 눌러 열 탭 (가계부 달력·자산·가계부 목록·통계) */
    private var openRequested by mutableStateOf<String?>(null)

    /** 결제 확인 창에서 고치러 온 기록 번호 */
    private var editRequested by mutableStateOf<Long?>(null)

    private fun readShare(intent: Intent?) {
        if (intent?.action == ACTION_ADD) addRequested = true
        if (intent?.action == ACTION_EDIT) editRequested = intent.getLongExtra(EXTRA_ENTRY, -1L).takeIf { it > 0 }
        val open = intent?.action
        if (open != null && open in listOf(ACTION_CALENDAR, ACTION_ASSETS, ACTION_LEDGER, ACTION_STATS, ACTION_BACKUP)) openRequested = open
        if (intent?.action == Intent.ACTION_SEND && intent.type?.startsWith("text/") == true) {
            val text = listOfNotNull(intent.getStringExtra(Intent.EXTRA_SUBJECT), intent.getStringExtra(Intent.EXTRA_TEXT)).joinToString("\n")
            if (text.isNotBlank()) shared = SharedTextParser.parse(text)
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        readShare(intent)
    }

    /** 밝게·어둡게: 색 벌, 상태바·내비게이션바 글자색, 창 바탕 */
    private fun applyTheme() {
        val p = UiPrefs.palette(this)
        DonColors.palette = p
        // 폰에서 애니메이션을 껐으면 움직임 효과도 끈다 ("효과 늘 보기"를 켰으면 그대로)
        com.simbio.don.app.ui.kit.Motion.reduced = UiPrefs.systemAnimationsOff(this) && !UiPrefs.effectsAlways(this)
        val clear = android.graphics.Color.TRANSPARENT
        val lightScrim = android.graphics.Color.argb(0xE6, 0xFF, 0xFF, 0xFF)
        val darkScrim = android.graphics.Color.argb(0x80, 0x1B, 0x1B, 0x1B)
        enableEdgeToEdge(
            statusBarStyle = if (p.dark) SystemBarStyle.dark(clear) else SystemBarStyle.light(clear, clear),
            navigationBarStyle = if (p.dark) SystemBarStyle.dark(darkScrim) else SystemBarStyle.light(lightScrim, darkScrim),
        )
        window.setBackgroundDrawable(android.graphics.drawable.ColorDrawable(p.bg.toArgb()))
    }

    /**
     * 폰에서 애니메이션을 꺼 둬도(애니메이션 효과 제거 등) 사용자가 "이 앱에서는 효과 보이기"를 켰으면
     * 이 화면의 움직임 배율을 1로 둔 재구성기를 쓴다. 앱이 안 보일 때는 화면 시계를 멈춘다.
     */
    private fun installFullMotion() {
        val ui = androidx.compose.ui.platform.AndroidUiDispatcher.CurrentThread
        val clock = androidx.compose.runtime.PausableMonotonicFrameClock(ui[androidx.compose.runtime.MonotonicFrameClock]!!)
        val context = ui + clock + FullMotion
        val recomposer = androidx.compose.runtime.Recomposer(context)
        window.decorView.compositionContext = recomposer
        lifecycleScope.launch(context) { recomposer.runRecomposeAndApplyChanges() }
        lifecycle.addObserver(
            androidx.lifecycle.LifecycleEventObserver { _, event ->
                when (event) {
                    androidx.lifecycle.Lifecycle.Event.ON_START -> clock.resume()
                    androidx.lifecycle.Lifecycle.Event.ON_STOP -> clock.pause()
                    androidx.lifecycle.Lifecycle.Event.ON_DESTROY -> recomposer.cancel()
                    else -> Unit
                }
            },
        )
    }

    private object FullMotion : androidx.compose.ui.MotionDurationScale {
        override val scaleFactor: Float get() = 1f
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        applyTheme()
        Feedback.haptics = UiPrefs.haptics(this)
        com.simbio.don.app.ui.HomeCards.load(this)
        if (UiPrefs.effectsAlways(this) && UiPrefs.systemAnimationsOff(this)) runCatching { installFullMotion() }
        readShare(intent)
        if (DailyReminder.isOn(this)) DailyReminder.schedule(this)
        // 자동 백업: 알람을 다시 걸고, 하루 넘게 못 했으면 지금 (켜 둔 때만)
        com.simbio.don.app.backup.AutoBackup.onOpen(this)
        locked = AppLock.isOn(this)
        setContent {
            DonTheme {
                // 누르는 곳마다 쏙 들어갔다 튀어 돌아오는 효과 + 짧은 진동
                androidx.compose.runtime.CompositionLocalProvider(androidx.compose.foundation.LocalIndication provides com.simbio.don.app.ui.kit.PressIndication) {
                    Surface(Modifier.fillMaxSize(), color = DonColors.Bg) {
                        Box(Modifier.safeDrawingPadding()) {
                            if (locked) LockScreen { locked = false } else App()
                        }
                        // 아낀 돈·저축 같은 잘한 일에 톡 터지는 동전 (화면 맨 위)
                        com.simbio.don.app.ui.kit.BurstLayer()
                    }
                }
            }
        }
    }

    override fun onStart() {
        super.onStart()
        // 잠깐 다른 앱을 봤다 오는 건 봐주고, 오래 나갔다 오면 다시 잠근다
        if (leftAt > 0 && AppLock.isOn(this) && System.currentTimeMillis() - leftAt > AppLock.RELOCK_AFTER_MS) locked = true
    }

    override fun onStop() {
        super.onStop()
        leftAt = System.currentTimeMillis()
        Widgets.refresh(this)
    }

    override fun onResume() {
        super.onResume()
        listenerEnabled = NotificationManagerCompat.getEnabledListenerPackages(this).contains(packageName)
        refreshPay()
        if (listenerEnabled) {
            // 앱 업데이트 뒤 등 알림 읽기가 조용히 끊겼으면 다시 잇고, 이어진 뒤 상태를 다시 본다
            com.simbio.don.app.notify.PaymentListenerService.ensureConnected(this)
            window.decorView.postDelayed({ refreshPay() }, 4_500)
        }
        askNotifyOnce()
        com.simbio.don.app.notify.PayConfirm.showDeferred(applicationContext)
        vm.refreshClock()
        vm.pcOnResume()  // 앱을 열기만 해도 PC로 (켜 둔 때만)
        com.simbio.don.app.ai.NotifJudge.trigger(this, wait = 3_000)  // 남은 돈 알림은 AI가 한 번 더 (켜 둔 때만)
        // 폰 캘린더에서 일정을 고치고 돌아왔을 수 있다
        vm.refreshCalendar()
    }

    /** 폰 캘린더 잇기: 권한이 없으면 먼저 묻는다 */
    @Composable
    private fun calendarConnect(): () -> Unit {
        val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { r ->
            if (r.isNotEmpty() && r.values.all { it }) {
                vm.connectCalendar()
                Toast.makeText(this, "폰 캘린더를 이었어요", Toast.LENGTH_SHORT).show()
            } else {
                Toast.makeText(this, "캘린더 권한을 허용해야 이을 수 있어요", Toast.LENGTH_SHORT).show()
            }
        }
        return {
            if (PhoneCalendar.canRead(this)) vm.connectCalendar() else ask.launch(PhoneCalendar.PERMISSIONS)
        }
    }

    /** 앱 안 일정 → 구글(새 일정 넣을 곳)로 옮기기 + 결과 알림 */
    private fun moveAppEvents(): () -> Unit = {
        vm.moveAppEventsToPhone { moved, failed ->
            val msg = when {
                moved == 0 && failed == 0 -> "옮길 일정이 없어요"
                failed == 0 -> "일정 ${moved}개를 구글 캘린더로 옮겼어요 — 하루판·폰 캘린더에도 보여요"
                moved == 0 -> "옮기지 못했어요 — 설정 › 폰 캘린더에서 새 일정 넣을 곳을 골라 주세요"
                else -> "일정 ${moved}개를 옮겼고 ${failed}개는 못 옮겼어요 (앱 안에 그대로 있어요)"
            }
            Toast.makeText(this, msg, Toast.LENGTH_LONG).show()
        }
    }

    /** 가계부·홈 달력에 넘길 캘린더 상태와 동작 */
    @Composable
    private fun calendarHooks(open: (Overlay) -> Unit): CalendarHooks {
        val on by vm.calendarOn.collectAsStateWithLifecycle()
        val events by vm.calendarEvents.collectAsStateWithLifecycle()
        val write by vm.writeCalendarId.collectAsStateWithLifecycle()
        val connect = calendarConnect()
        return remember(on, events, write) {
            CalendarHooks(
                // 폰 캘린더를 안 이어도 앱 안 캘린더로 일정을 쓴다
                on = true,
                canWrite = true,
                phoneOn = on,
                events = events,
                onBudget = { e, amount -> vm.budgetEvent(e, amount) },
                onAdd = { d, title, minute, budget ->
                    vm.addCalendarEvent(d, title, minute, budget) { ok ->
                        Toast.makeText(this, if (ok) "캘린더에 넣었어요" else "캘린더에 넣지 못했어요", Toast.LENGTH_SHORT).show()
                    }
                },
                onSpent = { p -> open(Overlay.Edit(null, spentDraft(p))) },
                onConnect = connect,
                onUnlink = { p -> p.doneEntryId?.let { vm.rejectPlanMatch(p.id, it) } },
                onPickPayments = { p, ids -> vm.setPlanEntries(p.id, ids) },
            )
        }
    }

    /** 통장 없이 적힌 지출 합 (수입·환불 빼고) */
    private fun unassignedSpend(list: List<com.simbio.don.app.data.EntryEntity>): Long =
        list.filter { it.type != EntryType.INCOME.name && it.type != EntryType.REFUND.name }.sumOf { it.amount }

    /** 계획에서 "썼어요"로 여는 입력 초안 (이미 쓴 계획이면 더 쓴 돈이라 금액은 비움) */
    private fun spentDraft(p: com.simbio.don.app.data.PlanEntity): EntryDraft {
        val d = minOf(LocalDate.ofEpochDay(p.epochDay), LocalDate.now())
        return EntryDraft(d, if (p.done) 0 else p.amount, p.label, EntryType.SPEND, Category.of(p.category), "", false, planId = p.id)
    }

    private fun openListenerSettings() = startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))

    private fun refreshPay() {
        payStatus = com.simbio.don.app.ui.PayStatus.read(this)
    }

    /**
     * 확인 창을 쓰는데 알림 권한이 없으면 한 번 묻는다 — 이 권한이 없으면 창을 못 띄울 때 아무 말 없이 끝난다.
     * (전에는 밤 9시 알림을 켤 때만 물었다)
     */
    private fun askNotifyOnce() {
        if (android.os.Build.VERSION.SDK_INT < 33 || locked) return
        if (!payStatus.listener || !payStatus.popupOn || DailyReminder.canNotify(this)) return
        if (com.simbio.don.app.notify.PayConfirm.askedNotify(this)) return
        com.simbio.don.app.notify.PayConfirm.markAskedNotify(this)
        notifyPermission.launch(android.Manifest.permission.POST_NOTIFICATIONS)
    }

    private fun allowNotifications() {
        if (android.os.Build.VERSION.SDK_INT >= 33 && !DailyReminder.canNotify(this)) {
            notifyAskedByButton = true
            notifyPermission.launch(android.Manifest.permission.POST_NOTIFICATIONS)
        } else {
            openNotificationSettings()
        }
    }

    private fun openNotificationSettings() {
        runCatching { startActivity(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, packageName)) }
    }

    private fun openOverlaySettings() {
        val uri = android.net.Uri.parse("package:$packageName")
        runCatching { startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, uri)) }.onFailure { openAppInfo() }
    }

    private fun openAppInfo() {
        runCatching { startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, android.net.Uri.parse("package:$packageName"))) }
    }

    private fun openBatterySettings() = startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))

    /** 실행 아이콘이 있는 앱 (첫 설정에서 알림 앱 고르기). 이 앱은 빼고 이름순 */
    private fun installedApps(): List<com.simbio.don.app.ui.InstalledApp> = runCatching {
        val launcher = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        packageManager.queryIntentActivities(launcher, 0)
            .map { it.activityInfo.packageName }
            .distinct()
            .filter { it != packageName }
            .mapNotNull { pkg -> appLabel(pkg)?.let { com.simbio.don.app.ui.InstalledApp(pkg, it) } }
            .sortedBy { it.label }
    }.getOrDefault(emptyList())

    private fun appLabel(pkg: String): String? = try {
        packageManager.getApplicationLabel(packageManager.getApplicationInfo(pkg, 0)).toString()
    } catch (_: PackageManager.NameNotFoundException) {
        null
    }

    /**
     * 백업 파일 고르기 → 되살리기. PC Helios에 보낸 잠긴 백업이면 백업 암호를 묻는다 (0.53).
     * 고르기를 여는 함수를 돌려준다
     */
    @Composable
    private fun rememberRestore(okText: String): () -> Unit {
        var locked by remember { mutableStateOf<Pair<android.net.Uri, Boolean>?>(null) }
        var unlocking by remember { mutableStateOf(false) }
        val pick = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
            if (uri != null) {
                vm.restoreBackup(uri, needPassword = { wrong -> locked = uri to wrong }) { error ->
                    Toast.makeText(this, error ?: okText, Toast.LENGTH_LONG).show()
                }
            }
        }
        locked?.let { (uri, wrong) ->
            com.simbio.don.app.ui.BackupPasswordDialog(
                set = false,
                error = if (wrong) "백업 암호가 맞지 않아요" else null,
                busy = unlocking,
                onCancel = { locked = null },
            ) { password ->
                unlocking = true
                vm.restoreBackup(uri, password, needPassword = { w -> unlocking = false; locked = uri to w }) { error ->
                    unlocking = false
                    locked = null
                    Toast.makeText(this, error ?: okText, Toast.LENGTH_LONG).show()
                }
            }
        }
        return { pick.launch(arrayOf("application/json", "application/octet-stream", "text/plain")) }
    }

    @Composable
    private fun App() {
        val state by vm.state.collectAsStateWithLifecycle()
        when (val s = state) {
            AppState.Loading -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
            AppState.NeedsOnboarding -> {
                val apps = remember { installedApps() }
                // 새 폰·앱 데이터를 지운 뒤: 처음 설정 대신 백업 파일(자동 백업·PC에 보낸 잠긴 백업 포함)로 되살리기
                val restore = rememberRestore("되살렸어요")
                OnboardingScreen(
                    LocalDate.now(), listenerEnabled, ::openListenerSettings, apps,
                    onRestore = restore,
                ) { vm.completeOnboarding(it) }
            }
            is AppState.Ready -> CompositionLocalProvider(LocalCharacterLook provides s.home.look) { Main(s.home) }
        }
    }

    @Composable
    private fun Main(home: HomeState) {
        var tab by remember { mutableStateOf(Tab.Home) }
        // 화면 위에 연 화면들: 닫으면 바로 전 화면으로 (아래 화면은 입력하던 그대로)
        val screens = remember { ScreenStack<Overlay>() }
        var ledgerDate by remember { mutableStateOf<LocalDate?>(null) }
        var ledgerCategory by remember { mutableStateOf<Category?>(null) }
        var ledgerMode by rememberSaveable { mutableStateOf(LedgerMode.DAILY) }
        // 캘린더 탭에서 고른 날
        var calDate by remember { mutableStateOf(LocalDate.now()) }
        LaunchedEffect(shared) {
            shared?.let { screens.clear(); screens.push(Overlay.Shop(it)); shared = null }
        }
        LaunchedEffect(addRequested) {
            if (addRequested) {
                screens.clear()
                screens.push(Overlay.Edit(null))
                addRequested = false
            }
        }
        LaunchedEffect(editRequested) {
            val id = editRequested ?: return@LaunchedEffect
            editRequested = null
            vm.entry(id)?.let { e ->
                screens.clear()
                screens.push(Overlay.Edit(e))
            }
        }
        LaunchedEffect(openRequested) {
            when (openRequested) {
                ACTION_CALENDAR -> {
                    screens.clear()
                    calDate = LocalDate.now()
                    vm.showCalendarMonth(java.time.YearMonth.now())
                    ledgerMode = LedgerMode.CALENDAR
                    tab = Tab.Ledger
                }
                ACTION_ASSETS -> {
                    screens.clear()
                    tab = Tab.Assets
                }
                ACTION_LEDGER -> {
                    screens.clear()
                    ledgerMode = LedgerMode.DAILY
                    tab = Tab.Ledger
                }
                ACTION_STATS -> {
                    screens.clear()
                    tab = Tab.Stats
                }
                ACTION_BACKUP -> {
                    screens.clear()
                    screens.push(Overlay.Settings)
                }
            }
            openRequested = null
        }
        val weather by vm.weather.collectAsStateWithLifecycle()
        // 지운 기록 되돌리기
        val snackbar = remember { SnackbarHostState() }
        val deleted by vm.deleted.collectAsStateWithLifecycle()
        LaunchedEffect(deleted) {
            val e = deleted ?: return@LaunchedEffect
            val r = snackbar.showSnackbar("'${e.label.ifBlank { "지출" }}' 기록을 지웠어요", actionLabel = "되돌리기", duration = SnackbarDuration.Short)
            if (r == SnackbarResult.ActionPerformed) vm.undoDelete() else vm.clearDeleted()
        }

        BackHandler(enabled = screens.isEmpty && tab != Tab.Home) { tab = Tab.Home }

        val names = home.accounts.associate { it.account.id to it.account.name }
        val quickScope = rememberCoroutineScope()
        Box(Modifier.fillMaxSize()) {
        // 어디서든 두 손가락으로 위로 끌면 지금 화면이 살짝 밀려 올라가고 아래에서 AI 비서가 튀어나온다
        AiSheetHost(screens) {
            ScreenHost(
                screens,
                base = {
                    MainTabs(
                        home, tab, { tab = it }, screens, snackbar, names, ledgerDate, { ledgerDate = it }, ledgerCategory, { ledgerCategory = it }, ledgerMode,
                        { ledgerMode = it }, weather, calDate, { calDate = it },
                    )
                },
            ) { o, close ->
                Overlay(o, home, close, open = { screens.push(it) }, goHouse = { screens.clear(); tab = Tab.House }, screens = screens)
            }
        }
        // + 버튼을 길게 누르면 올라오는 빠른 기록 판
        com.simbio.don.app.ui.QuickAddLayer(
            open = quickAddOpen,
            entries = home.entries,
            today = home.today,
            onClose = { quickAddOpen = false },
            onSave = { d ->
                vm.save(d, null)
                quickScope.launch { snackbar.showSnackbar("${d.label} ${com.simbio.don.app.ui.won(d.amount)} 기록했어요", duration = SnackbarDuration.Short) }
            },
            onDetail = { d ->
                quickAddOpen = false
                screens.push(Overlay.Edit(null, d))
            },
        )
        }
    }

    /** 빠른 기록 판이 열려 있는지 */
    private var quickAddOpen by mutableStateOf(false)

    /** 홈 AI 카드 등에서 AI 비서 패널을 열어 달라는 요청 (한 번 늘 때마다 연다) */
    private var aiOpenRequest by mutableStateOf(0)

    /**
     * AI 비서 패널을 품은 바탕: 0 닫힘 · [AI_PEEK] 반쯤 (화면이 살짝 위로 밀리고 작아진다) · 1 끝까지 (대화 화면).
     * 두 손가락으로 끄는 만큼 따라 올라오고, 놓으면 스프링으로 톡 자리 잡는다.
     */
    @Composable
    private fun AiSheetHost(screens: ScreenStack<Overlay>, content: @Composable () -> Unit) {
        val p = remember { androidx.compose.animation.core.Animatable(0f) }
        val scope = rememberCoroutineScope()
        val spring = androidx.compose.animation.core.spring<Float>(dampingRatio = 0.74f, stiffness = 380f)
        fun go(to: Float) { scope.launch { p.animateTo(to, if (com.simbio.don.app.ui.kit.Motion.reduced) androidx.compose.animation.core.snap() else spring) } }
        fun settle(velocityUp: Float) {
            val v = p.value
            go(
                when {
                    velocityUp > 1500f -> if (v > AI_PEEK * 0.8f) 1f else AI_PEEK
                    velocityUp < -1500f -> if (v > AI_PEEK * 1.1f) AI_PEEK else 0f
                    v < AI_PEEK * 0.45f -> 0f
                    v < (AI_PEEK + 1f) / 2f -> AI_PEEK
                    else -> 1f
                },
            )
        }
        LaunchedEffect(aiOpenRequest) { if (aiOpenRequest > 0) go(AI_PEEK) }
        androidx.activity.compose.BackHandler(enabled = p.targetValue > 0f) { go(0f) }
        val view = androidx.compose.ui.platform.LocalView.current
        androidx.compose.foundation.layout.BoxWithConstraints(Modifier.fillMaxSize()) {
            val h = constraints.maxHeight.toFloat().coerceAtLeast(1f)
            val v = p.value
            val k = (v / AI_PEEK).coerceIn(0f, 1f)
            val over = ((v - AI_PEEK) / (1f - AI_PEEK)).coerceIn(0f, 1f)
            val density = androidx.compose.ui.platform.LocalDensity.current
            // 지금 화면: 위로 살짝 밀리며 작아지고 모서리가 둥글어진다
            Box(
                Modifier.fillMaxSize()
                    .graphicsLayer {
                        translationY = -h * (0.16f * k + 0.12f * over)
                        val sc = 1f - 0.05f * k - 0.03f * over
                        scaleX = sc
                        scaleY = sc
                        alpha = 1f - 0.35f * over
                        if (k > 0f) {
                            shape = androidx.compose.foundation.shape.RoundedCornerShape((28 * k).dp)
                            clip = true
                        }
                    }
                    .twoFingerDrag(
                        enabled = true,
                        onStart = { com.simbio.don.app.ui.kit.Feedback.tap(view); scope.launch { p.stop() } },
                        onDrag = { dy -> scope.launch { p.snapTo((p.value + dy / (h * 0.55f)).coerceIn(0f, 1f)) } },
                        // 두 손가락은 조금만 끌어 올려도 연다 (반쯤, 많이 올렸으면 끝까지)
                        onEnd = { vel ->
                            val v = p.value
                            go(if (v > (AI_PEEK + 1f) / 2f) 1f else if (v > 0.05f || vel > 400f) AI_PEEK else 0f)
                        },
                    ),
            ) { content() }
            if (v > 0.001f) {
                // 바깥(밀려 올라간 화면)을 누르면 닫는다
                Box(
                    Modifier.fillMaxSize()
                        .background(androidx.compose.ui.graphics.Color.Black.copy(alpha = 0.28f * k))
                        .pointerInput(Unit) { detectTapGestures { go(0f) } },
                )
                val sheetH = with(density) { (h * v).toDp() }
                Box(
                    Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(sheetH)
                        .graphicsLayer {
                            shadowElevation = 24f
                            shape = androidx.compose.foundation.shape.RoundedCornerShape(topStart = (28 * (1f - over)).dp, topEnd = (28 * (1f - over)).dp)
                            clip = true
                        },
                ) {
                    com.simbio.don.app.ui.ChatPanel(
                        lines = vm.chatLines.collectAsStateWithLifecycle().value,
                        busy = vm.chatBusy.collectAsStateWithLifecycle().value,
                        full = p.targetValue >= 1f,
                        onSend = { vm.chatAsk(it); go(1f) },
                        onAnswer = { pr, apply -> vm.chatAnswer(pr, apply) },
                        onClear = { vm.chatClear() },
                        onSettings = { go(0f); screens.push(Overlay.Settings) },
                        onClose = { go(0f) },
                        onFocusInput = { go(1f) },
                        handle = Modifier.pointerInput(Unit) {
                            var vel = 0f
                            detectVerticalDragGestures(
                                onDragStart = { scope.launch { p.stop() } },
                                onDragEnd = { settle(vel) },
                                onDragCancel = { settle(0f) },
                            ) { change, dy ->
                                change.consume()
                                vel = -dy * 60f
                                scope.launch { p.snapTo((p.value - dy / h).coerceIn(0f, 1f)) }
                            }
                        },
                    )
                }
            }
        }
    }

    @Composable
    private fun MainTabs(
        home: HomeState,
        tab: Tab,
        onTab: (Tab) -> Unit,
        screens: ScreenStack<Overlay>,
        snackbar: SnackbarHostState,
        names: Map<Long, String>,
        ledgerDate: LocalDate?,
        onLedgerDate: (LocalDate?) -> Unit,
        ledgerCategory: Category?,
        onLedgerCategory: (Category?) -> Unit,
        ledgerMode: LedgerMode,
        onLedgerMode: (LedgerMode) -> Unit,
        weather: com.simbio.don.app.weather.Weather?,
        calDate: LocalDate,
        onCalDate: (LocalDate) -> Unit,
    ) {
        val calendar = calendarHooks { screens.push(it) }
        val localEventCount by vm.appEventCount.collectAsStateWithLifecycle()
        val moveLocalEvents = moveAppEvents()
        var calView by rememberSaveable { mutableStateOf(com.simbio.don.app.ui.CalView.MONTH) }
        var calMoney by remember { mutableStateOf(UiPrefs.calendarMoney(this)) }
        Scaffold(
            containerColor = DonColors.Bg,
            snackbarHost = {
                SnackbarHost(snackbar) { data ->
                    Snackbar(
                        data,
                        shape = RoundedCornerShape(14.dp),
                        containerColor = DonColors.Toast,
                        contentColor = Color.White,
                        actionColor = DonColors.ToastAction,  // 짙은 스낵바 위 밝은 강조색
                    )
                }
            },
            bottomBar = {
                TabBar(
                    items = Tab.entries.map { TabItem(it.label, it.icon, it.selectedIcon) },
                    selected = tab.ordinal,
                ) { i ->
                    val t = Tab.entries[i]
                    if (t == Tab.Ledger || t == Tab.Stats) {
                        if (tab != Tab.Ledger && tab != Tab.Stats) vm.resetMonth()
                    }
                    onTab(t)
                }
            },
            floatingActionButton = {
                if (tab == Tab.Home || tab == Tab.Ledger) {
                    AddFab(
                        onClick = {
                            // 달력에서는 고른 날로 쓴다 (일정은 그날 카드의 "일정 추가")
                            val d = calDate.takeIf { tab == Tab.Ledger && ledgerMode == LedgerMode.CALENDAR }
                            screens.push(Overlay.Edit(null, d?.let { EntryDraft(it, 0, "", EntryType.SPEND, Category.ETC, "", false) }))
                        },
                        contentDescription = "가계부 쓰기",
                        onLongClick = { quickAddOpen = true },
                    )
                }
            },
        ) { padding ->
            TabSwitch(tab, { it.ordinal }, Modifier.padding(padding)) { t ->
                when (t) {
                    Tab.Home -> HomeScreen(
                        home = home,
                        listenerEnabled = listenerEnabled,
                        onOpenListenerSettings = ::openListenerSettings,
                        popupBlocked = payStatus.popupBlocked,
                        onPayCheck = { screens.push(Overlay.PayCheck) },
                        onReview = { screens.push(Overlay.Review) },
                        onSettle = { screens.push(Overlay.Settle) },
                        onSalary = { screens.push(Overlay.Salary) },
                        onDismissSalary = { vm.dismissSalaryNotice() },
                        onSettings = { screens.push(Overlay.Settings) },
                        onOpenEntry = { screens.push(Overlay.Edit(it)) },
                        onAllEntries = { vm.resetMonth(); onLedgerDate(null); onLedgerCategory(null); onLedgerMode(LedgerMode.DAILY); onTab(Tab.Ledger) },
                        onStats = { vm.resetMonth(); onTab(Tab.Stats) },
                        onHouse = { onTab(Tab.House) },
                        onShop = { screens.push(Overlay.Mall) },
                        onBudgets = { screens.push(Overlay.Budgets) },
                        onGoals = { screens.push(Overlay.Goals) },
                        weather = weather,
                        onWealth = { onTab(Tab.Assets) },
                        onAssetCheck = { screens.push(Overlay.AssetCheck) },
                        onPlans = { screens.push(Overlay.Plans) },
                        onCustomize = { screens.push(Overlay.HomeCards) },
                        splits = vm.splits.collectAsStateWithLifecycle().value,
                        onSplits = { screens.push(Overlay.Splits) },
                        aiOn = remember(screens.entries.size) { com.simbio.don.app.ai.Ai.isOn(this@MainActivity) },
                        onAi = { m -> screens.push(Overlay.Ai(m)) },
                        report = produceState<com.simbio.don.budget.MonthReport?>(null, home.cycle.start) { value = vm.lastMonthReport() }.value,
                        onCanBuy = { screens.push(Overlay.CanBuy) },
                        onToggleDark = {
                            UiPrefs.setThemeMode(this, if (UiPrefs.dark(this)) com.simbio.don.app.ui.ThemeMode.LIGHT else com.simbio.don.app.ui.ThemeMode.DARK)
                            applyTheme()
                            Widgets.refresh(this)
                        },
                        wishes = vm.wishes.collectAsStateWithLifecycle().value,
                        onWishes = { screens.push(Overlay.Wishes) },
                        calendar = calendar,
                        gaps = vm.balanceGaps.collectAsStateWithLifecycle().value,
                        onFixGap = { g, how -> vm.fixBalance(g.accountId, g.real - g.app, how) },
                        onDismissGap = { vm.dismissBalanceGap(it.accountId) },
                        onBalanceFix = { screens.push(Overlay.BalanceFix) },
                        unassignedSpend = unassignedSpend(vm.unassigned.collectAsStateWithLifecycle().value),
                        accountQuestions = vm.accountQuestions.collectAsStateWithLifecycle().value,
                        onChooseAccount = { e, id, remember -> vm.chooseAccount(e.id, id, remember) },
                        onNewAccount = { e -> vm.registerNewAccount(e) { name -> Toast.makeText(this, "'$name'을 내 통장으로 등록했어요", Toast.LENGTH_SHORT).show() } },
                        onSettleHint = { h ->
                            when (h) {
                                is com.simbio.don.app.data.SplitHint.Received -> vm.settleWith(h.target.entry, h.income)
                                is com.simbio.don.app.data.SplitHint.Sent -> vm.payWith(h.target, h.out)
                            }
                        },
                        onDismissHint = { vm.dismissSplitHint(it) },
                        moveQuestions = vm.moveQuestions.collectAsStateWithLifecycle().value,
                        onConfirmMove = { q, to, saving ->
                            vm.confirmMove(q, to, saving)
                            if (saving) com.simbio.don.app.ui.kit.Burst.play()
                        },
                        onDismissMove = { vm.dismissMove(it) },
                        asks = vm.askItems.collectAsStateWithLifecycle().value,
                        onAnswerAsk = { i, g, keep -> vm.answerAsk(i, g, keep) },
                        onAssistant = { screens.push(Overlay.Assistant) },
                        onChat = { aiOpenRequest++ },
                        onOpenAssets = { onTab(Tab.Assets) },
                        auto = vm.autoState.collectAsStateWithLifecycle().value,
                        onConfirmCategory = { e, c -> vm.confirmCategory(e.id, c) },
                        onLearned = { screens.push(Overlay.Learned) },
                        onAlignLiving = {
                            vm.alignLiving { v ->
                                Toast.makeText(this@MainActivity, if (v == 0L) "이미 맞아요" else "남은 생활비를 통장에 맞췄어요 (${if (v > 0) "+" else "−"}${com.simbio.don.app.ui.won(kotlin.math.abs(v))})", Toast.LENGTH_SHORT).show()
                            }
                        },
                        hints = vm.planHints.collectAsStateWithLifecycle().value,
                        onConfirmHint = { h, people -> vm.confirmPlanHint(h.plan.id, h.entry.id, people) },
                        incomeQuestions = vm.incomeQuestions.collectAsStateWithLifecycle().value,
                        ownerName = vm.settings.collectAsStateWithLifecycle().value?.ownerName,
                        onExplainIncome = { e, kind, target ->
                            vm.explainIncome(e, kind, target)
                            val msg = when (kind) {
                                com.simbio.don.app.data.DonRepository.IncomeKind.SELF -> "내 계좌 이체로 바꿨어요 (수입에서 빠짐)"
                                com.simbio.don.app.data.DonRepository.IncomeKind.HELD -> "맡은 돈으로 바꿨어요 (수입에서 빠짐)"
                                com.simbio.don.app.data.DonRepository.IncomeKind.SETTLE -> "정산으로 묶었어요"
                                com.simbio.don.app.data.DonRepository.IncomeKind.INCOME -> "수입으로 둘게요"
                            }
                            Toast.makeText(this, msg, Toast.LENGTH_SHORT).show()
                        },
                        onRejectHint = { h -> vm.rejectPlanMatch(h.plan.id, h.entry.id) },
                        onCalendarDay = { d -> onCalDate(d); vm.showCalendarMonth(java.time.YearMonth.from(d)); onLedgerCategory(null); onLedgerMode(LedgerMode.CALENDAR); onTab(Tab.Ledger) },
                        onEventDay = { d -> onCalDate(d); vm.showCalendarMonth(java.time.YearMonth.from(d)); onLedgerMode(LedgerMode.CALENDAR); onTab(Tab.Ledger) },
                        onAddFixed = { s ->
                            vm.addFixedExpense(s.label, s.amount, s.day)
                            Toast.makeText(this, "${s.label}을 고정비로 넣었어요. 다음 달부터 미리 빼 둘게요", Toast.LENGTH_SHORT).show()
                        },
                    )
                    Tab.House -> HouseScreen(
                        home = home,
                        onShop = { screens.push(Overlay.Mall) },
                        onDress = { screens.push(Overlay.Dress) },
                        onMiles = { screens.push(Overlay.Miles) },
                        onFurniture = { screens.push(Overlay.Furniture) },
                        onCards = { screens.push(Overlay.Cards) },
                        onDex = { screens.push(Overlay.Dex) },
                        onGame = { screens.push(Overlay.Games(it)) },
                        onRecycle = { vm.recycle() },
                        onDiscard = { vm.discard(it) },
                        onBuyWish = { vm.buyWished(it.id) },
                        onGiveUpWish = { vm.giveUpWished(it.id) },
                        weather = weather,
                        city = WeatherService.city(this@MainActivity)?.name,
                        pet = vm.pet.collectAsStateWithLifecycle().value,
                        onPetAct = { id ->
                            vm.petAct(id) { r ->
                                val name = home.look.callName
                                val msg = r.fold({ com.simbio.don.game.PetCare.say(it.done, name) }, { it.message ?: "지금은 할 수 없어요" })
                                Toast.makeText(this@MainActivity, msg, Toast.LENGTH_SHORT).show()
                            }
                        },
                    )
                    Tab.Assets -> AssetsScreen(
                        balances = home.accounts,
                        onOpen = { screens.push(Overlay.Account(it.id)) },
                        onAdd = { screens.push(Overlay.EditAccount(null)) },
                        onTransfer = { screens.push(Overlay.Edit(null, transferDraft(home, null))) },
                        wealth = home.wealth,
                        checkDue = home.assetCheckDue,
                        onCheck = { screens.push(Overlay.AssetCheck) },
                        onAddPot = { screens.push(Overlay.EditAccount(null, com.simbio.don.app.data.AccountType.SAVINGS)) },
                        onBalanceFix = { screens.push(Overlay.BalanceFix) },
                        month = remember(home.today) { vm.entriesBetween(home.today.withDayOfMonth(1), home.today) }
                            .collectAsStateWithLifecycle(emptyList()).value,
                        appNames = vm.appRules.collectAsStateWithLifecycle().value.associate { it.packageName to it.displayName },
                        recent = remember(home.today) { vm.entriesBetween(home.today.minusDays(40), home.today) }
                            .collectAsStateWithLifecycle<List<com.simbio.don.app.data.EntryEntity>?>(null).value,
                        today = home.today,
                        questions = vm.accountQuestions.collectAsStateWithLifecycle().value,
                        onChooseAccount = { e, id, remember -> vm.chooseAccount(e.id, id, remember) },
                        onNewAccount = { e -> vm.registerNewAccount(e) { name -> Toast.makeText(this, "'$name'을 내 통장으로 등록했어요", Toast.LENGTH_SHORT).show() } },
                    )
                    // 가계부 달력 = 캘린더 (일정·쓴 돈·계획을 한 달력에서)
                    Tab.Ledger, Tab.Stats -> {
                        val view by vm.month.collectAsStateWithLifecycle()
                        val cycles by vm.cycles.collectAsStateWithLifecycle()
                        val summaries by vm.summaries.collectAsStateWithLifecycle()
                        val yearView by vm.yearView.collectAsStateWithLifecycle()
                        val v = view ?: return@TabSwitch
                        // 다른 달을 보면 그 달 일정도 읽는다
                        LaunchedEffect(v.nominal) { vm.refreshCalendar() }
                        val i = cycles.indexOfFirst { it.nominal == v.nominal }
                        val hasPrev = i in 0 until cycles.lastIndex
                        val hasNext = i > 0
                        if (t == Tab.Ledger) {
                            // 일일·달력·주별·월별을 옆으로 넘겨 바꾼다 (탭 밑줄이 손가락을 따라간다)
                            val pager = androidx.compose.foundation.pager.rememberPagerState(initialPage = ledgerMode.ordinal) { LedgerMode.entries.size }
                            LaunchedEffect(pager.settledPage) {
                                val m = LedgerMode.entries[pager.settledPage]
                                if (m != ledgerMode) onLedgerMode(m)
                            }
                            LaunchedEffect(ledgerMode) { if (pager.currentPage != ledgerMode.ordinal) pager.animateScrollToPage(ledgerMode.ordinal) }
                            androidx.compose.foundation.layout.Column(Modifier.fillMaxSize()) {
                                Box(Modifier.padding(horizontal = 16.dp)) {
                                    com.simbio.don.app.ui.LedgerTabs(ledgerMode, onLedgerMode, position = pager.currentPage + pager.currentPageOffsetFraction)
                                }
                                androidx.compose.foundation.pager.HorizontalPager(pager, Modifier.weight(1f).fillMaxWidth(), key = { it }) { page ->
                                    val m = LedgerMode.entries[page]
                                    if (m == LedgerMode.CALENDAR) {
                                    val month by vm.calendarMonth.collectAsStateWithLifecycle()
                                    val events by vm.calendarEvents.collectAsStateWithLifecycle()
                                    val entries by vm.calendarEntries.collectAsStateWithLifecycle()
                                    val plans by vm.plans.collectAsStateWithLifecycle()
                                    com.simbio.don.app.ui.CalendarScreen(
                                        month = month,
                                        onMonth = { ym ->
                                            vm.showCalendarMonth(ym)
                                            if (java.time.YearMonth.from(calDate) != ym) onCalDate(if (ym == java.time.YearMonth.from(home.today)) home.today else ym.atDay(1))
                                        },
                                        selected = calDate,
                                        onSelect = { d ->
                                            onCalDate(d)
                                            if (java.time.YearMonth.from(d) != month) vm.showCalendarMonth(java.time.YearMonth.from(d))
                                        },
                                        today = home.today,
                                        events = events,
                                        entries = entries,
                                        plans = plans,
                                        phoneOn = calendar.phoneOn,
                                        onConnect = calendar.onConnect,
                                        localCount = localEventCount,
                                        onMoveLocal = moveLocalEvents,
                                        showMoney = calMoney,
                                        onShowMoney = { on -> UiPrefs.setCalendarMoney(this@MainActivity, on); calMoney = on },
                                        view = calView,
                                        onView = { calView = it },
                                        onOpenEvent = { screens.push(Overlay.EventDetail(it)) },
                                        onAddEvent = { d -> screens.push(Overlay.EventEdit(null, d)) },
                                        onOpenEntry = { screens.push(Overlay.Edit(it)) },
                                        onAddEntry = { d -> screens.push(Overlay.Edit(null, EntryDraft(d, 0, "", EntryType.SPEND, Category.ETC, "", false))) },
                                        accountNames = names,
                                        onPlans = { screens.push(Overlay.Plans) },
                                    )
                                    } else {
                                        LedgerScreen(
                                            view = v,
                                            summaries = summaries,
                                            accountNames = names,
                                            hasPrev = hasPrev,
                                            hasNext = hasNext,
                                            onPrev = { vm.moveMonth(-1); onLedgerDate(null) },
                                            onNext = { vm.moveMonth(1); onLedgerDate(null) },
                                            onPickMonth = { vm.pickMonth(it); onLedgerDate(null) },
                                            selectedDate = ledgerDate,
                                            onSelectDate = { onLedgerDate(it) },
                                            category = ledgerCategory,
                                            onCategory = { onLedgerCategory(it) },
                                            onOpen = { screens.push(Overlay.Edit(it)) },
                                            onSearch = { screens.push(Overlay.Search) },
                                            mode = m,
                                            showTabs = false,
                                            onMode = { onLedgerMode(it) },
                                            plans = home.plans,
                                            onPlans = { screens.push(Overlay.Plans) },
                                            calendar = calendar,
                                        )
                                    }
                                }
                            }
                        } else {
                            StatsScreen(
                                view = v,
                                hasPrev = hasPrev,
                                hasNext = hasNext,
                                onPrev = { vm.moveMonth(-1) },
                                onNext = { vm.moveMonth(1) },
                                onCategory = { c -> onLedgerCategory(c); onLedgerDate(null); onLedgerMode(LedgerMode.DAILY); onTab(Tab.Ledger) },
                                summaries = summaries,
                                onBudgets = { screens.push(Overlay.Budgets) },
                                year = yearView,
                                onPickYear = { vm.pickYear(it) },
                            )
                        }
                    }
                }
            }
        }
    }

    /** 이체 입력 초안: [from]에서 (카드면 통장 → 카드) */
    private fun transferDraft(home: HomeState, from: com.simbio.don.app.data.AccountEntity?): EntryDraft {
        val shown = home.accounts.filter { !it.account.hidden }.map { it.account }
        val card = from?.takeIf { it.type == com.simbio.don.app.data.AccountType.CARD.name }
        val bank = shown.firstOrNull { it.type == com.simbio.don.app.data.AccountType.BANK.name }
        val (a, b) = when {
            card != null -> bank?.id to card.id
            from != null -> from.id to shown.firstOrNull { it.id != from.id }?.id
            else -> bank?.id to shown.firstOrNull { it.type == com.simbio.don.app.data.AccountType.CASH.name }?.id
        }
        return EntryDraft(home.today, 0, if (card != null) "카드값" else "", EntryType.TRANSFER, Category.ETC, "", false, a, b)
    }

    /** 돈 알림 창 점검: 상태·켜기·시험·최근에 읽은 알림 */
    @Composable
    private fun PayCheckOverlay(open: (Overlay) -> Unit, onBack: () -> Unit) {
        val rules by vm.appRules.collectAsStateWithLifecycle()
        val seen by vm.seenApps.collectAsStateWithLifecycle()
        var test by remember { mutableStateOf<String?>(null) }
        val scope = androidx.compose.runtime.rememberCoroutineScope()
        // 알림 읽기가 다시 이어지거나 새 알림이 오면 보이게 조금씩 다시 본다
        var tick by remember { mutableStateOf(0) }
        LaunchedEffect(Unit) {
            while (true) {
                kotlinx.coroutines.delay(2_000)
                refreshPay()
                tick++
            }
        }
        val log = remember(tick, payStatus) { com.simbio.don.app.notify.PayLog.list(this) }
        val watched = rules.filter { it.enabled && appLabel(it.packageName) != null }.map { it.displayName }
        val ruled = rules.filter { it.enabled }.map { it.packageName }.toSet()
        val unread = remember(seen, rules) {
            seen.filter { it.packageName !in ruled }.mapNotNull { a ->
                val label = appLabel(a.packageName) ?: return@mapNotNull null
                if (com.simbio.don.notify.DefaultApps.looksLikePayment(a.packageName, label)) a.packageName to label else null
            }.take(6)
        }
        com.simbio.don.app.ui.PayCheckScreen(
            status = payStatus,
            watched = watched,
            unread = unread,
            log = log,
            test = test,
            onBack = onBack,
            onListener = ::openListenerSettings,
            onReconnect = {
                com.simbio.don.app.notify.PaymentListenerService.rebind(this)
                Toast.makeText(this, "다시 잇는 중이에요", Toast.LENGTH_SHORT).show()
            },
            onNotify = ::allowNotifications,
            onOverlay = ::openOverlaySettings,
            onAppInfo = ::openAppInfo,
            onBattery = ::openBatterySettings,
            onPopupOn = {
                com.simbio.don.app.notify.PayConfirm.setOn(this, true)
                refreshPay()
            },
            onTest = {
                scope.launch {
                    val shown = com.simbio.don.app.notify.PayConfirm.test(this@MainActivity, com.simbio.don.app.data.DonRepository.get(applicationContext))
                    test = when (shown) {
                        com.simbio.don.app.notify.PayConfirm.Shown.WINDOW -> "창을 띄웠어요. 화면 아래에 보이면 결제 때도 떠요."
                        com.simbio.don.app.notify.PayConfirm.Shown.NOTICE, com.simbio.don.app.notify.PayConfirm.Shown.LATER ->
                            "창은 못 띄우고 알림만 보냈어요. 위의 '화면 위에 창 띄우기'를 켜 주세요."
                        com.simbio.don.app.notify.PayConfirm.Shown.BLOCKED -> "아무것도 못 띄웠어요. 위의 '알림 보내기'와 '화면 위에 창 띄우기'를 켜 주세요."
                    }
                }
            },
            onWatch = { pkg ->
                appLabel(pkg)?.let { vm.saveRule(com.simbio.don.notify.AppRule(pkg, it, enabled = true)) }
            },
        )
    }

    @Composable
    private fun SettingsOverlay(home: HomeState, open: (Overlay) -> Unit, onBack: () -> Unit) {
        val settings by vm.settings.collectAsStateWithLifecycle()
        val fixed by vm.fixedExpenses.collectAsStateWithLifecycle()
        val rules by vm.appRules.collectAsStateWithLifecycle()
        val seen by vm.seenApps.collectAsStateWithLifecycle()
        val learned by vm.learned.collectAsStateWithLifecycle()
        val incomes by vm.recurringIncomes.collectAsStateWithLifecycle()
        val calendarOn by vm.calendarOn.collectAsStateWithLifecycle()
        val calendars by vm.deviceCalendars.collectAsStateWithLifecycle()
        val shownCalendars by vm.shownCalendarIds.collectAsStateWithLifecycle()
        val writeCalendar by vm.writeCalendarId.collectAsStateWithLifecycle()
        val connectCalendar = calendarConnect()
        val appEventCount by vm.appEventCount.collectAsStateWithLifecycle()
        val moveAppEvents = moveAppEvents()
        val fxRates by vm.fxRates.collectAsStateWithLifecycle()
        var fxAuto by remember { mutableStateOf(com.simbio.don.app.fx.FxRates.isAuto(this)) }
        var naverOn by remember { mutableStateOf(NaverShopping.isOn(this)) }
        var themeMode by remember { mutableStateOf(UiPrefs.themeMode(this)) }
        var themeBg by remember { mutableStateOf(UiPrefs.themeBg(this)) }
        var themeAccent by remember { mutableStateOf(UiPrefs.themeAccent(this)) }
        var effectsAlways by remember { mutableStateOf(UiPrefs.effectsAlways(this)) }
        var haptics by remember { mutableStateOf(UiPrefs.haptics(this)) }
        var widgetTheme by remember { mutableStateOf(UiPrefs.widgetTheme(this)) }
        var widgetOpacity by remember { mutableStateOf(UiPrefs.widgetOpacity(this)) }
        var aiProvider by remember { mutableStateOf(com.simbio.don.app.ai.Ai.provider(this)) }
        var aiKey by remember { mutableStateOf(com.simbio.don.app.ai.Ai.maskedKey(this)) }
        var aiModel by remember { mutableStateOf(com.simbio.don.app.ai.Ai.model(this)) }
        var aiBase by remember { mutableStateOf(com.simbio.don.app.ai.Ai.baseUrl(this)) }
        var reminderOn by remember { mutableStateOf(DailyReminder.isOn(this)) }
        var weatherCity by remember { mutableStateOf(WeatherService.city(this)?.name) }
        // 앱 잠금은 위에 연 화면(암호 정하기)에서 바뀌므로 이 화면으로 돌아올 때 다시 읽는다
        var lockOn by remember { mutableStateOf(AppLock.isOn(this)) }
        val active = com.simbio.don.app.ui.LocalScreenActive.current
        LaunchedEffect(active) { if (active) lockOn = AppLock.isOn(this@MainActivity) }
        val askNotify = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
            if (granted) {
                DailyReminder.setOn(this, true)
                reminderOn = true
            } else {
                Toast.makeText(this, "알림 권한을 허용해야 켤 수 있어요", Toast.LENGTH_SHORT).show()
            }
        }
        val widgets = AppWidgetManager.getInstance(this)
        val export = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/csv")) { uri ->
            if (uri != null) {
                vm.exportCsv(uri)
                Toast.makeText(this, "내보냈어요", Toast.LENGTH_SHORT).show()
            }
        }
        val backup = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
            if (uri != null) {
                vm.exportBackup(uri) { ok -> Toast.makeText(this, if (ok) "백업 파일을 만들었어요" else "백업하지 못했어요", Toast.LENGTH_SHORT).show() }
            }
        }
        val restore = rememberRestore("복원했어요")
        settings?.let {
            SettingsScreen(
                onPcSend = { vm.pcSendNow() },
                settings = it,
                fixed = fixed,
                rules = rules,
                seenApps = seen,
                listenerEnabled = listenerEnabled,
                appLabel = ::appLabel,
                onOpenListenerSettings = ::openListenerSettings,
                onOpenBatterySettings = ::openBatterySettings,
                onPayCheck = { open(Overlay.PayCheck) },
                onSaveBudget = { f, sv, d, now, pd ->
                    vm.updateSettings(f, sv, d, now, pd)
                    Toast.makeText(this, "저장했어요", Toast.LENGTH_SHORT).show()
                },
                onEditRule = { pkg -> open(Overlay.EditRule(pkg)) },
                onBudgets = { open(Overlay.Budgets) },
                onSaveRule = { r -> vm.saveRule(r) },
                learnedCount = learned,
                onResetLearned = { vm.resetLearned() },
                onLearned = { open(Overlay.Learned) },
                onAssistant = { open(Overlay.Assistant) },
                onExport = { export.launch("Midas_내역_${LocalDate.now()}.csv") },
                reminderOn = reminderOn,
                onReminder = { on ->
                    if (on && !DailyReminder.canNotify(this) && Build.VERSION.SDK_INT >= 33) {
                        askNotify.launch(Manifest.permission.POST_NOTIFICATIONS)
                    } else {
                        DailyReminder.setOn(this, on)
                        reminderOn = on
                    }
                },
                themeMode = themeMode,
                onThemeMode = { m ->
                    UiPrefs.setThemeMode(this, m)
                    themeMode = m
                    applyTheme()
                    Widgets.refresh(this)
                },
                themeBg = themeBg,
                onThemeBg = { b ->
                    UiPrefs.setThemeBg(this, b)
                    themeBg = b
                    applyTheme()
                    Widgets.refresh(this)
                },
                themeAccent = themeAccent,
                onThemeAccent = { a ->
                    UiPrefs.setThemeAccent(this, a)
                    themeAccent = a
                    applyTheme()
                    Widgets.refresh(this)
                },
                animationsOff = UiPrefs.systemAnimationsOff(this),
                effectsAlways = effectsAlways,
                onEffectsAlways = { on ->
                    UiPrefs.setEffectsAlways(this, on)
                    effectsAlways = on
                    // 재구성기를 바꾸려면 화면을 다시 만든다
                    if (UiPrefs.systemAnimationsOff(this)) recreate()
                },
                onOpenAnimationSettings = {
                    runCatching { startActivity(Intent(android.provider.Settings.ACTION_ACCESSIBILITY_SETTINGS)) }
                },
                widgetTheme = widgetTheme,
                onWidgetTheme = { m ->
                    UiPrefs.setWidgetTheme(this, m)
                    widgetTheme = m
                    Widgets.refresh(this)
                },
                widgetOpacity = widgetOpacity,
                onWidgetOpacity = { o ->
                    UiPrefs.setWidgetOpacity(this, o)
                    widgetOpacity = o
                    Widgets.refresh(this)
                },
                aiKey = aiKey,
                aiProvider = aiProvider,
                aiModel = aiModel,
                aiBase = aiBase,
                onAiProvider = { p ->
                    com.simbio.don.app.ai.Ai.setProvider(this, p)
                    aiProvider = p
                    aiKey = com.simbio.don.app.ai.Ai.maskedKey(this)
                    aiModel = com.simbio.don.app.ai.Ai.model(this)
                },
                onAiKey = { k ->
                    com.simbio.don.app.ai.Ai.setKey(this, k)
                    aiKey = com.simbio.don.app.ai.Ai.maskedKey(this)
                },
                onAiModel = { m ->
                    com.simbio.don.app.ai.Ai.setModel(this, m)
                    aiModel = m
                },
                onAiBase = { u ->
                    com.simbio.don.app.ai.Ai.setBaseUrl(this, u)
                    aiBase = com.simbio.don.app.ai.Ai.baseUrl(this)
                },
                onDailyCategories = { vm.setDailyCategories(it) },
                onMonthlyPlaces = { vm.setMonthlyPlaces(it) },
                calendarOn = calendarOn,
                calendars = calendars,
                shownCalendars = shownCalendars,
                writeCalendar = writeCalendar,
                onCalendarConnect = connectCalendar,
                onCalendarOff = { vm.disconnectCalendar() },
                onCalendarShown = { id, on -> vm.setCalendarShown(id, on) },
                onWriteCalendar = { vm.setWriteCalendar(it) },
                appEventCount = appEventCount,
                onMoveAppEvents = moveAppEvents,
                fxRates = fxRates,
                fxAuto = fxAuto,
                onFxAuto = { on -> com.simbio.don.app.fx.FxRates.setAuto(this, on); fxAuto = on },
                onFxRate = { c, r -> vm.saveFxRate(c, r) },
                onAiOff = {
                    com.simbio.don.app.ai.Ai.clear(this)
                    aiKey = null
                },
                onHomeCards = { open(Overlay.HomeCards) },
                haptics = haptics,
                onHaptics = { on ->
                    UiPrefs.setHaptics(this, on)
                    Feedback.haptics = on
                    haptics = on
                },
                onPinWidget = if (widgets.isRequestPinAppWidgetSupported) {
                    { k -> widgets.requestPinAppWidget(ComponentName(this, k.cls), null, null) }
                } else {
                    null
                },
                version = runCatching { packageManager.getPackageInfo(packageName, 0).versionName }.getOrNull().orEmpty(),
                weatherCity = weatherCity,
                onWeatherCity = { name ->
                    vm.setWeatherCity(name)
                    weatherCity = name
                },
                salary = home.salary,
                salarySource = home.salarySource,
                onSalary = { open(Overlay.Salary) },
                onBackup = { backup.launch("Midas_백업_${LocalDate.now()}.json") },
                onRestore = restore,
                onCategories = { open(Overlay.Categories) },
                onRecurringIncome = { open(Overlay.RecurringIncome) },
                recurringCount = incomes.size,
                naverOn = naverOn,
                onNaverKeys = { id, secret -> NaverShopping.save(this, id, secret); naverOn = true },
                onNaverClear = { NaverShopping.clear(this); naverOn = false },
                lockOn = lockOn,
                onLock = { on -> open(if (on) Overlay.SetPin else Overlay.UnlockToTurnOff) },
                onChangePin = { open(Overlay.SetPin) },
                onOwnerName = { name ->
                    vm.saveOwnerName(name)
                    Toast.makeText(this, if (name.isBlank()) "이름을 지웠어요" else "저장했어요", Toast.LENGTH_SHORT).show()
                },
                onBack = onBack,
            )
        }
    }

    @Composable
    private fun Overlay(o: Overlay, home: HomeState, close: () -> Unit, open: (Overlay) -> Unit, goHouse: () -> Unit, screens: ScreenStack<Overlay>) {
        when (o) {
            is Overlay.Edit -> {
                val learned by produceState<Map<String, Category>?>(null) { value = vm.learnedMap() }
                val picks by produceState(emptyList<QuickPick>()) { value = vm.quickPicks() }
                val frequent by produceState(emptyList<Category>()) { value = vm.frequentCategories() }
                val subs by vm.subcategories.collectAsStateWithLifecycle()
                val month by vm.month.collectAsStateWithLifecycle()
                val cycles by vm.cycles.collectAsStateWithLifecycle()
                // 지난달 기록을 고칠 때는 그 달 기준으로
                val existingDay = o.existing?.epochDay?.let { LocalDate.ofEpochDay(it) }
                val m = month?.takeIf { existingDay != null && existingDay in it.cycle }
                val exceptions = m?.entries?.count { it.type == EntryType.EXCEPTION } ?: home.ledger.exceptionCount
                val first = cycles.lastOrNull()?.let { LocalDate.ofEpochDay(it.startEpochDay) } ?: home.cycle.start
                learned?.let { l ->
                    EntryEditScreen(
                        minDate = minOf(first, existingDay ?: first),
                        maxDate = maxOf(home.cycle.end, existingDay ?: home.cycle.end),
                        today = home.today,
                        exceptionCount = exceptions,
                        canAddException = exceptions < 2,
                        learned = l,
                        existing = o.existing,
                        accounts = home.accounts.map { it.account },
                        picks = picks,
                        frequent = frequent,
                        // 새로 적을 때 결제 수단은 마지막으로 직접 적은 기록과 같게, 없으면 생활비 통장 (자산 잔액에도 반영되게)
                        initial = if (o.existing == null) {
                            val shown = home.accounts.map { it.account }.filter { !it.hidden }.sortedBy { it.sortOrder }
                            val main = (shown.firstOrNull { it.type == com.simbio.don.app.data.AccountType.BANK.name }
                                ?: shown.firstOrNull { it.type == com.simbio.don.app.data.AccountType.CASH.name })?.id
                            val last = home.entries.filter { it.source == com.simbio.don.budget.EntrySource.MANUAL.name && it.accountId != null && it.type != EntryType.TRANSFER.name }
                                .maxByOrNull { it.id }?.accountId
                            val account = last ?: main
                            val base = o.initial ?: EntryDraft(home.today, 0, "", EntryType.SPEND, Category.ETC, "", false)
                            if (base.accountId == null && base.type != EntryType.TRANSFER && account != null) base.copy(accountId = account) else base
                        } else {
                            null
                        },
                        subcategories = subs.mapValues { (_, l) -> l.map { it.name } },
                        onAddSub = { c, n -> vm.addSubcategory(c, n) },
                        onDeleteInstallment = o.existing?.installmentId?.let { id -> { vm.deleteInstallment(id) } },
                        onSave = { d ->
                            vm.save(d, o.existing) { n ->
                                Toast.makeText(this, "같은 앱 기록 ${n}건도 가게 이름을 찾아 고쳤어요", Toast.LENGTH_SHORT).show()
                            }
                        },
                        onDelete = o.existing?.let { e -> { vm.deleteEntry(e) } },
                        onUnsettle = o.existing?.takeIf { it.settleFor != null }?.let { e -> { vm.unsettle(e) } },
                        dailyCategories = home.dailyCategories,
                        plans = vm.plans.collectAsStateWithLifecycle().value,
                        onBack = close,
                    )
                }
            }
            Overlay.Review -> {
                val items by vm.reviewItems.collectAsStateWithLifecycle()
                ReviewScreen(items, home.ledger.canAddException, { i, r -> vm.resolve(i, r) }, close)
            }
            Overlay.Settle -> {
                val week = home.settleable.firstOrNull()
                if (week == null) {
                    LaunchedEffect(Unit) { close() }
                } else {
                    SettlementScreen(
                        week.result,
                        home.mockItems,
                        onDone = { ids -> vm.settle(week, ids) },
                        onBack = close,
                        streakBefore = home.streak,
                        savedTotal = home.savedTotal,
                    )
                }
            }
            Overlay.Salary -> SalaryScreen(home, { vm.updateSalary(it) }, close, onBudget = { vm.setMonthBudget(it) })
            Overlay.Settings -> SettingsOverlay(home, open, close)
            Overlay.PayCheck -> PayCheckOverlay(open, close)
            Overlay.Search -> {
                val q by vm.searchQuery.collectAsStateWithLifecycle()
                val results by vm.searchResults.collectAsStateWithLifecycle()
                SearchScreen(
                    query = q,
                    onQuery = { vm.searchQuery.value = it },
                    results = results,
                    accountNames = home.accounts.associate { it.account.id to it.account.name },
                    onOpen = { open(Overlay.Edit(it)) },
                    onBack = close,
                )
            }
            is Overlay.Account -> {
                val b = home.accounts.firstOrNull { it.account.id == o.id }
                if (b == null) {
                    LaunchedEffect(Unit) { close() }
                } else {
                    val entries by remember(o.id) { vm.entriesOfAccount(o.id) }.collectAsStateWithLifecycle(emptyList())
                    AccountDetailScreen(
                        balance = b,
                        entries = entries,
                        accountNames = home.accounts.associate { it.account.id to it.account.name },
                        onEdit = { open(Overlay.EditAccount(o.id)) },
                        onTransfer = { open(Overlay.Edit(null, transferDraft(home, b.account))) },
                        onOpen = { open(Overlay.Edit(it)) },
                        onBack = close,
                        today = home.today,
                        appNames = vm.appRules.collectAsStateWithLifecycle().value.associate { it.packageName to it.displayName },
                        onSpend = {
                            open(Overlay.Edit(null, EntryDraft(home.today, 0, "", EntryType.SPEND, Category.ETC, "", false, accountId = o.id)))
                        },
                    )
                }
            }
            is Overlay.EditAccount -> {
                val rules by vm.appRules.collectAsStateWithLifecycle()
                val existing = o.id?.let { id -> home.accounts.firstOrNull { it.account.id == id }?.account }
                AccountEditScreen(
                    existing = existing,
                    current = existing?.let { a -> home.accounts.firstOrNull { it.account.id == a.id }?.balance },
                    rules = rules,
                    onSave = { a, balance -> vm.saveAccount(a, balance) },
                    onDelete = existing?.let { a -> { vm.deleteAccount(a) } },
                    initialType = o.type ?: com.simbio.don.app.data.AccountType.BANK,
                    onBack = close,
                )
            }
            is Overlay.Shop -> MockShopScreen(
                wallet = home.wallet,
                prefill = o.prefill,
                onBuy = { n, p, k, st -> vm.buyMock(n, p, k, st) },
                onWish = { n, p, k, st -> vm.wishMock(n, p, k, st) },
                onHouse = goHouse,
                onBack = close,
            )
            Overlay.Budgets -> {
                val budgets by vm.categoryBudgets.collectAsStateWithLifecycle()
                val month by vm.month.collectAsStateWithLifecycle()
                val last = month?.takeIf { it.isCurrent }?.previousEntries.orEmpty()
                BudgetsScreen(
                    current = budgets,
                    lastMonth = com.simbio.don.budget.Stats.byCategory(last).associate { it.category to it.amount },
                    disposable = home.plan.disposable,
                    onSave = { vm.saveCategoryBudgets(it) },
                    onBack = close,
                )
            }
            Overlay.Categories -> {
                val subs by vm.subcategories.collectAsStateWithLifecycle()
                val customs by vm.customCategories.collectAsStateWithLifecycle()
                CategoryManageScreen(
                    subcategories = subs,
                    customs = customs,
                    onAddCategory = { l, inc, ic, col -> vm.addCategory(l, inc, ic, col) },
                    onUpdateCategory = { n, l, ic, col -> vm.updateCategory(n, l, ic, col) },
                    onDeleteCategory = { vm.deleteCategory(it) },
                    onAddSub = { c, n -> vm.addSubcategory(c, n) },
                    onRenameSub = { s, n -> vm.renameSubcategory(s, n) },
                    onDeleteSub = { vm.deleteSubcategory(it) },
                    onBack = close,
                )
            }
            Overlay.RecurringIncome -> {
                val items by vm.recurringIncomes.collectAsStateWithLifecycle()
                RecurringIncomeScreen(items, onSave = { vm.saveRecurringIncomes(it) }, onBack = close)
            }
            Overlay.SetPin -> SetPinScreen(
                onDone = { pin ->
                    AppLock.setPin(this, pin)
                    Toast.makeText(this, "앱 잠금을 켰어요", Toast.LENGTH_SHORT).show()
                    close()
                },
                onCancel = close,
            )
            Overlay.UnlockToTurnOff -> LockScreen {
                AppLock.turnOff(this)
                Toast.makeText(this, "앱 잠금을 껐어요", Toast.LENGTH_SHORT).show()
                close()
            }
            Overlay.Dress -> DressScreen(
                current = home.look,
                owned = home.owned,
                miles = home.miles.wallet,
                wallet = home.wallet,
                freeMakeover = home.freeMakeover,
                onApply = { look, withMiles ->
                    vm.applyLook(look, withMiles) { r ->
                        Toast.makeText(
                            this,
                            when (r) {
                                LookResult.SAVED -> "새 모습으로 바꿨어요"
                                LookResult.SAVED_FREE -> "첫 꾸미기는 공짜! 새 모습으로 바꿨어요"
                                LookResult.BOOKED -> "뷰티샵 예약했어요. 이번 주 결산 때 예산을 지키면 바뀌어요"
                                LookResult.NOT_ENOUGH_MILES -> "마일이 모자라요"
                                LookResult.NOT_ENOUGH_WALLET -> "모의 지갑이 모자라요"
                            },
                            Toast.LENGTH_SHORT,
                        ).show()
                        if (r != LookResult.NOT_ENOUGH_MILES && r != LookResult.NOT_ENOUGH_WALLET) close()
                    }
                },
                onBack = close,
            )
            Overlay.Furniture -> FurnitureScreen(
                house = home.house,
                setup = home.setup,
                miles = home.miles.wallet,
                themes = RoomThemes.all,
                preview = { level, interior ->
                    PixelRoom(home.house.copy(level = level), home.mood, phase = DayPhase.of(home.now.toLocalTime()), interior = interior)
                },
                onMove = { level ->
                    vm.moveHouse(level) { ok -> Toast.makeText(this, if (ok) "${ro(level.label)} 이사했어요!" else "마일이 모자라요", Toast.LENGTH_SHORT).show() }
                },
                onStorage = { slot ->
                    vm.buyStorage(slot) { ok -> Toast.makeText(this, if (ok) "${slot.label}이 커졌어요" else "마일이 모자라요", Toast.LENGTH_SHORT).show() }
                },
                onInterior = { part, theme, isDefault ->
                    vm.chooseInterior(part, theme, isDefault) { ok -> if (!ok) Toast.makeText(this, "마일이 모자라요", Toast.LENGTH_SHORT).show() }
                },
                onBack = close,
            )
            Overlay.Mall -> {
                val cart by vm.cart.collectAsStateWithLifecycle()
                MallScreen(
                    wallet = home.wallet,
                    salary = home.salary,
                    cart = cart,
                    naverOn = NaverShopping.isOn(this),
                    onSearchNaver = { q -> NaverShopping.search(this, q) },
                    onCart = { vm.cart.value = it },
                    onBuy = { n, p, k, st -> vm.buyMock(n, p, k, st) },
                    onWish = { n, p, k, st ->
                        vm.wishMock(n, p, k, st)
                        Toast.makeText(this, "찜했어요. 하루 뒤에 다시 물어볼게요", Toast.LENGTH_SHORT).show()
                    },
                    onManual = { open(Overlay.Shop(null)) },
                    onHouse = goHouse,
                    onBack = close,
                )
            }
            Overlay.Miles -> MilesScreen(home.miles, onDeposit = { vm.depositMiles(it) }, onWithdraw = { vm.withdrawMiles(it) }, onBack = close)
            Overlay.Cards -> CardsScreen(home.mockItems, home.salary, onBack = close)
            Overlay.HomeCards -> com.simbio.don.app.ui.HomeCardsScreen(
                com.simbio.don.app.ui.HomeCards.layout,
                onChange = { com.simbio.don.app.ui.HomeCards.save(this, it) },
                onBack = close,
            )
            Overlay.Plans -> {
                val plans by vm.plans.collectAsStateWithLifecycle()
                PlanScreen(
                    plans = plans,
                    matches = remember(plans, home.entries) { vm.planMatches(plans, home.entries) },
                    summary = home.insights.plans,
                    today = home.today,
                    onAdd = { p, toCalendar -> vm.savePlan(p, toCalendar) },
                    calendarOn = vm.calendarOn.collectAsStateWithLifecycle().value && vm.writeCalendarId.collectAsStateWithLifecycle().value != null,
                    onSpent = { p -> open(Overlay.Edit(null, spentDraft(p))) },
                    onUnlink = { p -> p.doneEntryId?.let { vm.rejectPlanMatch(p.id, it) } },
                    onLink = { p, e -> vm.linkPlan(p.id, e) },
                    onCancel = { p, c -> vm.cancelPlan(p.id, c) },
                    onDelete = { vm.deletePlan(it.id) },
                    onBack = close,
                )
            }
            is Overlay.EventDetail -> {
                val plans by vm.plans.collectAsStateWithLifecycle()
                val calEntries by vm.calendarEntries.collectAsStateWithLifecycle()
                val cals by vm.deviceCalendars.collectAsStateWithLifecycle()
                val e = o.event
                val plan = com.simbio.don.app.ui.planOf(e, plans)
                val linked = plan?.doneEntryId?.let { id -> home.entries.firstOrNull { it.id == id } ?: calEntries.firstOrNull { it.id == id } }
                com.simbio.don.app.ui.EventDetailScreen(
                    e = e,
                    calendarName = if (e.local) com.simbio.don.app.calendar.LocalCalendar.NAME else cals.firstOrNull { it.id == e.calendarId }?.name ?: "폰 캘린더",
                    plan = plan,
                    linked = linked,
                    today = home.today,
                    onEdit = { open(Overlay.EventEdit(e, e.startDate)) },
                    onDelete = {
                        vm.deleteEvent(e) { ok -> Toast.makeText(this, if (ok) "일정을 지웠어요" else "지우지 못했어요", Toast.LENGTH_SHORT).show() }
                        close()
                    },
                    onBudget = { vm.budgetEvent(e, it) },
                    onSpent = { p -> open(Overlay.Edit(null, spentDraft(p))) },
                    onUnlink = { p -> p.doneEntryId?.let { vm.rejectPlanMatch(p.id, it) } },
                    onOpenEntry = { open(Overlay.Edit(it)) },
                    onMonthly = { p, m -> vm.setPlanMonthly(p.id, m) },
                    payments = (home.entries + calEntries).distinctBy { it.id },
                    onPickPayments = { p, ids -> vm.setPlanEntries(p.id, ids) },
                    onBack = close,
                )
            }
            is Overlay.EventEdit -> {
                val plans by vm.plans.collectAsStateWithLifecycle()
                val cals by vm.deviceCalendars.collectAsStateWithLifecycle()
                val phoneOn by vm.calendarOn.collectAsStateWithLifecycle()
                val askNotify = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
                    if (!granted) Toast.makeText(this, "알림을 허용해야 일정 알림이 와요", Toast.LENGTH_SHORT).show()
                }
                val e = o.existing
                val now = java.time.LocalTime.now()
                val initial = e?.let { com.simbio.don.app.calendar.EventDraft.of(it) } ?: com.simbio.don.app.calendar.EventDraft(
                    "", o.date, if (o.date == home.today) ((now.hour + 1) * 60).coerceAtMost(23 * 60) else 9 * 60,
                )
                val choices = listOf(
                    com.simbio.don.app.ui.CalendarChoice(com.simbio.don.app.calendar.LocalCalendar.CALENDAR_ID, "Midas (이 앱 안)", com.simbio.don.app.calendar.LocalCalendar.COLOR),
                ) + if (phoneOn) cals.filter { it.writable }.map { com.simbio.don.app.ui.CalendarChoice(it.id, it.name.ifBlank { it.account }, it.color) } else emptyList()
                com.simbio.don.app.ui.EventEditScreen(
                    initial = initial,
                    isNew = e == null,
                    choices = choices,
                    target = vm.defaultTarget(),
                    budget = e?.let { com.simbio.don.app.ui.planOf(it, plans)?.amount },
                    onSave = { draft, target, budget ->
                        val local = e?.local ?: (target == com.simbio.don.app.calendar.LocalCalendar.CALENDAR_ID)
                        if (local && draft.reminder != null && !DailyReminder.canNotify(this) && Build.VERSION.SDK_INT >= 33) {
                            askNotify.launch(Manifest.permission.POST_NOTIFICATIONS)
                        }
                        vm.saveEvent(e, draft, target, budget) { ok ->
                            Toast.makeText(this, if (ok) "일정을 저장했어요" else "저장하지 못했어요", Toast.LENGTH_SHORT).show()
                        }
                        close()
                        // 일정 보기에서 고쳤으면 그 화면도 닫는다 (옛 내용이라)
                        if (e != null && screens.top is Overlay.EventDetail) screens.pop()
                    },
                    onBack = close,
                )
            }
            Overlay.Chat -> LaunchedEffect(Unit) { close(); aiOpenRequest++ }
            Overlay.Assistant -> com.simbio.don.app.ui.AssistantScreen(
                asks = vm.askItems.collectAsStateWithLifecycle().value,
                accounts = home.accounts.map { it.account },
                findings = vm.findings.collectAsStateWithLifecycle().value,
                rules = vm.notifRules.collectAsStateWithLifecycle().value,
                moveRules = vm.moveRules.collectAsStateWithLifecycle().value,
                askFirst = vm.settings.collectAsStateWithLifecycle().value?.askFirst ?: true,
                monthIncome = home.monthIncome,
                monthLiving = home.monthLiving,
                disposable = home.plan.disposable,
                appName = { pkg -> appLabel(pkg) ?: pkg },
                onAnswer = { i, g, keep -> vm.answerAsk(i, g, keep) },
                onAskFirst = { vm.setAskFirst(it) },
                onRuleAuto = { r, on -> vm.setNotifRuleAuto(r, on) },
                onForgetRule = { vm.forgetNotifRule(it) },
                onFix = { k ->
                    when (k) {
                        com.simbio.don.app.data.Finding.Kind.BALANCE_GAP, com.simbio.don.app.data.Finding.Kind.ACCOUNT_UNKNOWN -> open(Overlay.BalanceFix)
                        else -> close()
                    }
                },
                onOpenEntry = { open(Overlay.Edit(it)) },
                onLearned = { open(Overlay.Learned) },
                onAiSettings = { open(Overlay.Settings) },
                onBack = close,
            )
            Overlay.Learned -> com.simbio.don.app.ui.AutoLearnScreen(
                rate = vm.autoState.collectAsStateWithLifecycle().value.rate,
                accounts = home.accounts.map { it.account },
                appName = { pkg -> appLabel(pkg) ?: pkg },
                rules = vm.learnedRules.collectAsStateWithLifecycle().value,
                onForgetRule = { vm.forgetLearned(it) },
                onUnlinkApp = { vm.unlinkApp(it) },
                onForgetTail = { id, t -> vm.forgetTail(id, t) },
                onBack = close,
                moveRules = vm.moveRules.collectAsStateWithLifecycle().value,
                onForgetMove = { vm.forgetMoveRule(it) },
                onForgetWord = { id, r -> vm.forgetAccountWord(id, r) },
            )
            Overlay.BalanceFix -> com.simbio.don.app.ui.BalanceFixScreen(
                unassignedSpend = unassignedSpend(vm.unassigned.collectAsStateWithLifecycle().value),
                questions = vm.accountQuestions.collectAsStateWithLifecycle().value,
                onChooseAccount = { e, id, remember -> vm.chooseAccount(e.id, id, remember) },
                fixes = vm.balanceFixEntries.collectAsStateWithLifecycle().value,
                receivables = vm.splits.collectAsStateWithLifecycle().value.receivables,
                onReceived = { r ->
                    // 통장에 이미 들어온 돈: 잔액은 그대로 두고 받을 돈만 정리 (받은 통장 없음)
                    vm.settleDirect(r.entry, r.left, null)
                    Toast.makeText(this, "받을 돈 ${com.simbio.don.app.ui.won(r.left)}을 받은 것으로 정리했어요", Toast.LENGTH_SHORT).show()
                },
                onForgive = { vm.forgiveSplit(it.entry) },
                onDropFix = { e ->
                    vm.keepBalanceDropFix(e.id)
                    Toast.makeText(this, "${com.simbio.don.app.ui.won(e.amount)}을 생활비에서 뺐어요 (잔액은 그대로)", Toast.LENGTH_SHORT).show()
                },
                balances = home.accounts,
                gaps = vm.balanceGaps.collectAsStateWithLifecycle().value,
                onFix = { id, diff, how ->
                    vm.fixBalance(id, diff, how)
                    Toast.makeText(this, "잔액을 맞췄어요", Toast.LENGTH_SHORT).show()
                },
                onBack = close,
            )
            Overlay.AssetCheck -> AssetCheckScreen(
                wealth = home.wealth,
                sources = home.accounts.filter { !it.account.hidden && (it.type == com.simbio.don.app.data.AccountType.BANK || it.type == com.simbio.don.app.data.AccountType.CASH) },
                plannedSavings = home.plan.savings,
                onSave = { inputs, from -> vm.checkAssets(inputs, from) },
                onBack = close,
            )
            Overlay.Dex -> CollectionScreen(home.mockItems, home.title, onTitle = { vm.chooseTitle(it) }, onMall = { open(Overlay.Mall) }, onBack = close)
            is Overlay.Games -> MiniGameScreen(
                state = home.game,
                salary = home.salary,
                start = o.start,
                onPlay = { g, score, reward, granted -> vm.playGame(g, score, reward, granted) },
                onBack = close,
                realQuiz = if (NaverShopping.isOn(this)) { seed -> com.simbio.don.app.mall.RealQuiz.load(seed) { q -> NaverShopping.search(this, q) } } else null,
            )
            Overlay.Goals -> {
                val all by vm.goals.collectAsStateWithLifecycle()
                val moves by vm.goalMoves.collectAsStateWithLifecycle()
                GoalsScreen(
                    split = home.split,
                    goals = home.goals,
                    usedGoals = all.filter { it.used },
                    moves = moves,
                    accounts = home.accounts,
                    onAdd = { n, t, i -> vm.addGoal(n, t, i) },
                    onUpdate = { vm.updateGoal(it) },
                    onDelete = { vm.deleteGoal(it) },
                    onPut = { id, amount, source -> vm.putIntoGoal(id, amount, source) },
                    onTake = { id, amount -> vm.takeFromGoal(id, amount) },
                    onLink = { id, account -> vm.linkGoal(id, account) },
                    onUse = { vm.useGoal(it) },
                    onBack = close,
                )
            }
            is Overlay.Ai -> {
                val book by vm.splits.collectAsStateWithLifecycle()
                com.simbio.don.app.ui.AiScreen(
                    home = home,
                    splits = book,
                    start = o.mode,
                    onWrite = { d -> open(Overlay.Edit(null, d)) },
                    onSettings = { open(Overlay.Settings) },
                    onBack = close,
                )
            }
            Overlay.CanBuy -> com.simbio.don.app.ui.CanBuyScreen(
                home = home,
                onBought = { d -> open(Overlay.Edit(null, d)) },
                onWait = { name, price ->
                    vm.addWish(name, price)
                    Toast.makeText(this, "7일 뒤(${com.simbio.don.app.ui.shortDate(home.today.plusDays(7))})에 다시 물어볼게요", Toast.LENGTH_SHORT).show()
                    close()
                    open(Overlay.Wishes)
                },
                onSkip = { v ->
                    Toast.makeText(this, "${"%,d".format(v)}원 참았어요. 잘했어요!", Toast.LENGTH_SHORT).show()
                    com.simbio.don.app.ui.kit.Burst.play()
                    close()
                },
                onBack = close,
            )
            Overlay.Splits -> {
                val book by vm.splits.collectAsStateWithLifecycle()
                SplitScreen(
                    book = book,
                    accounts = home.accounts.map { it.account },
                    onSettleWith = { t, i -> vm.settleWith(t, i) },
                    onSettleDirect = { t, amount, acc -> vm.settleDirect(t, amount, acc) },
                    onForgive = { vm.forgiveSplit(it) },
                    onUnsettle = { vm.unsettle(it) },
                    onPaid = { p, acc -> vm.markPaid(p, acc) },
                    onPayWith = { p, out -> vm.payWith(p, out) },
                    onDismiss = { vm.dismissSplitHint(it) },
                    onAdd = { open(Overlay.Edit(null, EntryDraft(home.today, 0, "", EntryType.SPEND, Category.FOOD, "", false, people = 2))) },
                    onConfirmAuto = { vm.confirmAutoLink(it) },
                    onOpen = { open(Overlay.Edit(it)) },
                    onBack = close,
                )
            }
            Overlay.Wishes -> com.simbio.don.app.ui.WishScreen(
                wishes = vm.wishes.collectAsStateWithLifecycle().value,
                today = home.today,
                onBuy = { w ->
                    vm.buyWish(w)
                    open(Overlay.Edit(null, EntryDraft(home.today, w.price, w.name, EntryType.SPEND, Category.SHOPPING, "", false, want = 1)))
                },
                onSkip = { w ->
                    vm.skipWish(w)
                    Toast.makeText(this, "${com.simbio.don.app.ui.won(w.price)} 참았어요!", Toast.LENGTH_SHORT).show()
                    com.simbio.don.app.ui.kit.Burst.play()
                },
                onDelete = { vm.deleteWish(it) },
                onAdd = { open(Overlay.CanBuy) },
                onBack = close,
            )
            is Overlay.EditRule -> {
                val rules by vm.appRules.collectAsStateWithLifecycle()
                rules.firstOrNull { it.packageName == o.packageName }?.let { r ->
                    RuleEditScreen(r.toRule(), vm::saveRule, { vm.deleteRule(r.packageName) }, close)
                }
            }
        }
    }
}
