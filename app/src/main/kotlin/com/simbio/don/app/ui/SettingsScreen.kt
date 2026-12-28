package com.simbio.don.app.ui

import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.clickable
import androidx.compose.foundation.border
import androidx.compose.foundation.selection.selectable
import com.simbio.don.app.ui.kit.BackBar
import com.simbio.don.app.ui.kit.Badge
import com.simbio.don.app.ui.kit.Divider
import com.simbio.don.app.ui.kit.FilterChip
import com.simbio.don.app.ui.kit.Icon
import com.simbio.don.app.ui.kit.UiIcon
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import com.simbio.don.app.ui.kit.Button
import androidx.compose.material3.Checkbox
import com.simbio.don.app.ui.kit.SubButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import com.simbio.don.app.ui.kit.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.simbio.don.app.data.AppRuleEntity
import com.simbio.don.app.data.FixedExpenseEntity
import com.simbio.don.app.data.SeenAppEntity
import com.simbio.don.app.data.SettingsEntity
import com.simbio.don.app.data.toRule
import com.simbio.don.notify.AppRule
import com.simbio.don.notify.DefaultApps
import com.simbio.don.notify.KeywordRule
import com.simbio.don.notify.KeywordRuleCodec
import com.simbio.don.notify.RuleAction
import java.time.DayOfWeek
import kotlinx.coroutines.launch

@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
fun SettingsScreen(
    settings: SettingsEntity,
    fixed: List<FixedExpenseEntity>,
    rules: List<AppRuleEntity>,
    seenApps: List<SeenAppEntity>,
    listenerEnabled: Boolean,
    appLabel: (String) -> String?,
    onOpenListenerSettings: () -> Unit,
    onOpenBatterySettings: () -> Unit,
    /** 돈 알림 창 점검 */
    onPayCheck: () -> Unit = {},
    onSaveBudget: (List<FixedExpenseEntity>, Long, DayOfWeek, Boolean, Int?) -> Unit,
    onEditRule: (String) -> Unit,
    onBudgets: () -> Unit = {},
    onSaveRule: (AppRule) -> Unit,
    learnedCount: Int,
    onResetLearned: () -> Unit,
    /** 자동 기록 학습 화면 (배운 가게·앱·카드, 잘못 배운 것 지우기) */
    onLearned: () -> Unit = {},
    onAssistant: () -> Unit = {},
    onExport: () -> Unit,
    reminderOn: Boolean = false,
    onReminder: (Boolean) -> Unit = {},
    onPinWidget: ((com.simbio.don.app.widget.WidgetKind) -> Unit)? = null,
    themeMode: ThemeMode = ThemeMode.SYSTEM,
    onThemeMode: (ThemeMode) -> Unit = {},
    themeBg: ThemeBg = ThemeBg.PARCHMENT,
    onThemeBg: (ThemeBg) -> Unit = {},
    themeAccent: ThemeAccent = ThemeAccent.GOLD,
    onThemeAccent: (ThemeAccent) -> Unit = {},
    animationsOff: Boolean = false,
    effectsAlways: Boolean = false,
    onEffectsAlways: (Boolean) -> Unit = {},
    onOpenAnimationSettings: () -> Unit = {},
    haptics: Boolean = true,
    onHaptics: (Boolean) -> Unit = {},
    onHomeCards: () -> Unit = {},
    widgetTheme: ThemeMode = ThemeMode.SYSTEM,
    onWidgetTheme: (ThemeMode) -> Unit = {},
    widgetOpacity: Int = 100,
    onWidgetOpacity: (Int) -> Unit = {},
    /** AI 도우미: 켰으면 가린 키 (끝 네 글자) */
    aiKey: String? = null,
    aiProvider: com.simbio.don.app.ai.AiProvider = com.simbio.don.app.ai.AiProvider.CLAUDE,
    aiModel: String = com.simbio.don.app.ai.AiModel.OPUS.id,
    aiBase: String = "",
    onAiProvider: (com.simbio.don.app.ai.AiProvider) -> Unit = {},
    onAiKey: (String) -> Unit = {},
    onAiModel: (String) -> Unit = {},
    onAiBase: (String) -> Unit = {},
    /** PC로 보내기: 지금 보내기 */
    onPcSend: () -> Unit = {},
    onAiOff: () -> Unit = {},
    /** "그날 쓰는 돈"으로 볼 분류 바꾸기 */
    onDailyCategories: (Set<String>) -> Unit = {},
    /** "한 달 예산에서" 쓰는 곳 고치기 */
    onMonthlyPlaces: (List<String>) -> Unit = {},
    /** 폰 캘린더 연동 (켰을 때만 읽고 씀) */
    calendarOn: Boolean = false,
    calendars: List<com.simbio.don.app.calendar.DeviceCalendar> = emptyList(),
    shownCalendars: Set<Long>? = null,
    writeCalendar: Long? = null,
    onCalendarConnect: () -> Unit = {},
    onCalendarOff: () -> Unit = {},
    onCalendarShown: (Long, Boolean) -> Unit = { _, _ -> },
    onWriteCalendar: (Long) -> Unit = {},
    /** 이 앱 안에만 있는 일정 수 · 구글(새 일정 넣을 곳)로 옮기기 */
    appEventCount: Int = 0,
    onMoveAppEvents: () -> Unit = {},
    /** 해외 결제 환율 */
    fxRates: List<com.simbio.don.app.data.FxRateEntity> = emptyList(),
    fxAuto: Boolean = true,
    onFxAuto: (Boolean) -> Unit = {},
    onFxRate: (String, Double) -> Unit = { _, _ -> },
    version: String = "",
    weatherCity: String? = null,
    onWeatherCity: (String?) -> Unit = {},
    salary: Long = 0,
    salarySource: com.simbio.don.app.data.SalarySource = com.simbio.don.app.data.SalarySource.MANUAL,
    onSalary: () -> Unit = {},
    onBackup: () -> Unit = {},
    onRestore: () -> Unit = {},
    onCategories: () -> Unit = {},
    onRecurringIncome: () -> Unit = {},
    recurringCount: Int = 0,
    naverOn: Boolean = false,
    onNaverKeys: (String, String) -> Unit = { _, _ -> },
    onNaverClear: () -> Unit = {},
    lockOn: Boolean = false,
    onLock: (Boolean) -> Unit = {},
    onChangePin: () -> Unit = {},
    onOwnerName: (String) -> Unit = {},
    onBack: (() -> Unit)? = null,
) {
    val rows = remember(fixed) {
        mutableStateListOf<FixedRow>().apply {
            addAll(fixed.map { FixedRow(it.name, it.amount.toString(), it.day?.toString() ?: "", it.id, it.category, it.accountId) })
            if (isEmpty()) add(FixedRow())
        }
    }
    var payDay by remember(settings) { mutableStateOf(settings.payDay.toString()) }
    var confirmRestore by remember { mutableStateOf(false) }
    var savings by remember(settings) { mutableStateOf(settings.savings.toString()) }
    var settlementDay by remember(settings) { mutableStateOf(DayOfWeek.of(settings.pendingSettlementDay ?: settings.settlementDay)) }
    var applyNow by remember { mutableStateOf(true) }
    var messagingWarning by remember { mutableStateOf<AppRule?>(null) }
    var showHidden by remember { mutableStateOf(false) }

    Column(Modifier.fillMaxSize().background(DonColors.Bg)) {
    if (onBack != null) BackBar("설정", onBack)
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        if (onBack == null) ScreenTitle("설정", Modifier.padding(top = 8.dp))

        RealCard("월급", trailing = { com.simbio.don.app.ui.kit.MoreButton("고치기", onSalary) }) {
            Text(won(salary), fontSize = 22.sp, fontWeight = FontWeight.Bold, color = DonColors.Ink)
            Text(salarySourceText(salarySource), fontSize = 13.sp, color = DonColors.InkSoft)
            Text("월급날이 되면 새 달이 저절로 시작돼요. 월급이 들어오는 은행 앱을 '알림 읽을 앱'에 켜 두면 입금 알림으로 금액도 맞춰요.", fontSize = 12.sp, color = DonColors.InkMuted)
        }

        RealCard(
            "결제 알림 자동 기록",
            trailing = { Badge(if (listenerEnabled) "켜짐" else "꺼짐", if (listenerEnabled) DonColors.Good else DonColors.Warn) },
        ) {
            Text(
                "알림 접근 권한은 모든 알림을 볼 수 있는 권한이에요. 이 앱은 아래에서 고른 앱의 알림만 열어보고, 기기 밖으로 보내지 않아요.",
                fontSize = 13.sp,
                color = DonColors.InkSoft,
            )
            SubButton(onClick = onOpenListenerSettings, modifier = Modifier.fillMaxWidth()) { Text("알림 접근 설정 열기") }
            com.simbio.don.app.ui.kit.Button(onClick = onPayCheck, modifier = Modifier.fillMaxWidth()) { Text("창이 안 떠요 · 점검하기") }
            Text("갤럭시는 배터리 최적화 때문에 알림 수신이 끊길 수 있어요. '제한 없음'으로 바꿔 주세요.", fontSize = 13.sp, color = DonColors.InkSoft)
            SubButton(onClick = onOpenBatterySettings, modifier = Modifier.fillMaxWidth()) { Text("배터리 설정 열기") }
        }

        RealCard("오늘 몫") {
            val daily = settings.dailyCategories.split(',').filter { it.isNotBlank() }.toSet()
            Text(
                "고른 분류는 '그날 쓰는 돈'이라 오늘 몫에서 빠지고, 넘으면 빨갛게 알려 줘요. 나머지(경조사·쇼핑처럼 가끔 크게 쓰는 돈)와 이번 주 계획은 이번 주 남은 날에 나눠요.",
                fontSize = 12.sp,
                color = DonColors.InkMuted,
            )
            androidx.compose.foundation.layout.FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                com.simbio.don.budget.Category.spending.forEach { c ->
                    val on = c.name in daily
                    FilterChip(selected = on, onClick = { onDailyCategories(if (on) daily - c.name else daily + c.name) }, label = { Text(c.label) })
                }
            }
        }

        RealCard("한 달 예산에서 쓰는 곳") {
            val places = com.simbio.don.app.data.MonthlySpend.places(settings.monthlyPlaces)
            Text(
                "주유비처럼 한 달에 한 번 크게 나가는 돈은 이번 달 남은 날에 나눠 빼요. 그날을 빨갛게 하거나 잔디·무지출·'이대로 쓰면'을 흔들지 않고, 가계부와 통계에는 그대로 들어가요. " +
                    "기록에서 '한 달 예산에서'를 한 번 고르면 그 가게도 여기에 더해져요.",
                fontSize = 12.sp,
                color = DonColors.InkMuted,
            )
            androidx.compose.foundation.layout.FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                places.forEach { p -> FilterChip(selected = true, onClick = { onMonthlyPlaces(places - p) }, label = { Text("$p  ✕") }) }
            }
            var add by remember { mutableStateOf("") }
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = add,
                    onValueChange = { add = it.take(30) },
                    label = { Text("가게 이름 더하기 (예: 하이마트)") },
                    singleLine = true,
                    modifier = Modifier.weight(1f),
                )
                com.simbio.don.app.ui.kit.SmallButton(onClick = {
                    if (add.isNotBlank()) {
                        onMonthlyPlaces(places + add.trim())
                        add = ""
                    }
                }) { Text("더하기") }
            }
            if (places != com.simbio.don.app.data.MonthlySpend.places(com.simbio.don.app.data.MONTHLY_DEFAULT)) {
                TextButton(onClick = { onMonthlyPlaces(com.simbio.don.app.data.MonthlySpend.places(com.simbio.don.app.data.MONTHLY_DEFAULT)) }) { Text("처음대로 (주유소)") }
            }
        }

        RealCard("내 계좌끼리 옮긴 돈") {
            Text(
                "내 통장끼리 옮긴 돈은 지출·수입이 아니라 이체로 적어요. 송금으로 나간 돈과 같은 금액이 15분 안에 다른 통장에 들어오면 " +
                    "한 건의 이체로 합치고, 알림에 '내 계좌'나 내 이름이 보이면 한쪽만 와도 이체로 봐요. 잘못 적히면 기록을 눌러 바꿀 수 있어요.",
                fontSize = 13.sp,
                color = DonColors.InkSoft,
            )
            var owner by remember(settings.ownerName) { mutableStateOf(settings.ownerName.orEmpty()) }
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = owner,
                    onValueChange = { owner = it.take(40) },
                    label = { Text("내 이름 (예금주, 영문 표기는 쉼표로)") },
                    singleLine = true,
                    modifier = Modifier.weight(1f),
                )
                com.simbio.don.app.ui.kit.SmallButton(onClick = { onOwnerName(owner) }) { Text("저장") }
            }
            Text("이름은 이 폰에만 저장되고, 송금·입금 알림을 볼 때만 써요.", fontSize = 12.sp, color = DonColors.InkMuted)
        }

        RealCard("화면") {
            Text("밝기", fontSize = 15.sp, color = DonColors.Ink)
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                ThemeMode.entries.forEach { m -> FilterChip(selected = themeMode == m, onClick = { onThemeMode(m) }, label = { Text(m.label) }) }
            }
            Text("어둡게는 밤에 눈이 덜 부셔요. 위젯의 밝게·어둡게는 아래 위젯에서 따로 골라요.", fontSize = 12.sp, color = DonColors.InkMuted)
            // 0.50: 바탕색·강조색 고르기 (밝게·어둡게 둘 다 맞춰 둔 색)
            Text("바탕색", fontSize = 15.sp, color = DonColors.Ink)
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                ThemeBg.entries.forEach { b ->
                    val t = if (DonColors.dark) b.dark else b.light
                    ColorChoice(b.label, themeBg == b, onClick = { onThemeBg(b) }) {
                        // 바탕 위에 카드 한 장
                        Box(Modifier.fillMaxSize().background(androidx.compose.ui.graphics.Color(t.bg)).padding(10.dp)) {
                            Box(
                                Modifier.fillMaxSize().clip(androidx.compose.foundation.shape.RoundedCornerShape(4.dp))
                                    .background(androidx.compose.ui.graphics.Color(t.surface)),
                            )
                        }
                    }
                }
            }
            Text("강조색", fontSize = 15.sp, color = DonColors.Ink)
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                ThemeAccent.entries.forEach { a ->
                    val c = if (DonColors.dark) a.dark else a.light
                    ColorChoice(a.label, themeAccent == a, onClick = { onThemeAccent(a) }) {
                        Box(Modifier.fillMaxSize().background(androidx.compose.ui.graphics.Color(c.realFill)), contentAlignment = Alignment.Center) {
                            Text("₩", fontSize = 16.sp, fontWeight = FontWeight.Bold, color = androidx.compose.ui.graphics.Color.White)
                        }
                    }
                }
            }
            Text(
                "기본은 양피지 + 옛 금 (Midas·Mneme·Helios 신화 시리즈 색). 고르면 바로 바뀌고 위젯도 같은 색으로 바뀌어요. " +
                    "수입 파랑·지출 빨강·게임 보라 같은 뜻 있는 색은 그대로예요.",
                fontSize = 12.sp,
                color = DonColors.InkMuted,
            )
            SubButton(onClick = onHomeCards, modifier = Modifier.fillMaxWidth()) { Text("홈 꾸미기 (카드 숨기기·차례 바꾸기)") }
            Divider(Modifier.padding(vertical = 4.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("누를 때 진동", fontSize = 15.sp, color = DonColors.Ink)
                    Text("버튼·카드를 누르면 톡 하고 짧게 떨려요. 폰의 \"터치할 때 진동\"이 켜져 있어야 해요.", fontSize = 12.sp, color = DonColors.InkMuted)
                }
                Switch(checked = haptics, onCheckedChange = onHaptics)
            }
            if (animationsOff) {
                Divider(Modifier.padding(vertical = 4.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("이 앱에서는 화면 효과 보이기", fontSize = 15.sp, color = DonColors.Ink)
                        Text(
                            "폰에서 애니메이션이 꺼져 있어(애니메이션 효과 제거·절전 등) 화면 넘김·누름 효과가 안 보여요. 켜면 이 앱에서만 보여요.",
                            fontSize = 12.sp,
                            color = DonColors.Warn,
                        )
                    }
                    Switch(checked = effectsAlways, onCheckedChange = onEffectsAlways)
                }
                TextButton(onClick = onOpenAnimationSettings) { Text("폰 접근성 설정 열기") }
            }
        }

        RealCard("폰 캘린더 (선택)") {
            Text(
                "구글 캘린더·삼성 캘린더처럼 폰에 이어진 캘린더 일정을 가계부 달력에 보여 줘요. 일정마다 쓸 돈을 정해 두면 이번 주 오늘 몫에서 미리 빼 두고, 쓴 뒤 지켰는지 보여 줘요. 이 앱에서 넣은 일정은 폰 캘린더에 들어가요 (구글 캘린더면 다른 기기에도).",
                fontSize = 12.sp,
                color = DonColors.InkMuted,
            )
            Text(
                "하루판도 같은 구글 캘린더를 써요 — 여기서 '새 일정 넣을 곳'을 구글 계정 캘린더로 고르면, Midas·하루판(폰·PC)·폰 캘린더 앱·구글 캘린더 어디서 넣어도 모두 같은 일정이 보여요.",
                fontSize = 12.sp,
                color = DonColors.InkMuted,
            )
            Text(
                "일정은 이 폰 안에서만 읽고 써요. 동기화는 폰의 계정이 하고, 이 앱은 일정을 밖으로 보내지 않아요 (AI 도우미에도 안 보내요).",
                fontSize = 12.sp,
                color = DonColors.InkSoft,
            )
            if (!calendarOn) {
                com.simbio.don.app.ui.kit.Button(onClick = onCalendarConnect, modifier = Modifier.fillMaxWidth()) { Text("캘린더 연동하기") }
            } else {
                if (calendars.isEmpty()) {
                    Text("폰에 캘린더가 없어요. 폰 설정 › 계정에서 구글 계정을 추가하면 보여요.", fontSize = 13.sp, color = DonColors.Warn)
                } else {
                    Text("보일 캘린더", fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = DonColors.Ink)
                    calendars.forEach { c ->
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                            Box(Modifier.size(10.dp).clip(CircleShape).background(androidx.compose.ui.graphics.Color(c.color or 0xFF000000.toInt())))
                            Spacer(Modifier.width(10.dp))
                            Column(Modifier.weight(1f)) {
                                Text(c.name.ifBlank { "캘린더" }, fontSize = 14.sp, color = DonColors.Ink, maxLines = 1)
                                if (c.account.isNotBlank() && c.account != c.name) Text(c.account, fontSize = 11.sp, color = DonColors.InkMuted, maxLines = 1)
                            }
                            Switch(checked = shownCalendars?.contains(c.id) ?: true, onCheckedChange = { onCalendarShown(c.id, it) })
                        }
                    }
                    val writable = calendars.filter { it.writable }
                    if (writable.isNotEmpty()) {
                        Text("새 일정 넣을 곳", fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = DonColors.Ink)
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.horizontalScroll(rememberScrollState())) {
                            writable.forEach { c -> FilterChip(selected = writeCalendar == c.id, onClick = { onWriteCalendar(c.id) }, label = { Text(c.name.ifBlank { c.account }) }) }
                        }
                        val chosen = writable.firstOrNull { it.id == writeCalendar }
                        if (chosen != null && "@" !in chosen.account) {
                            Text("고른 캘린더가 구글 계정이 아니에요 — 구글 캘린더·하루판에도 보이려면 구글 계정(…@gmail.com) 캘린더를 고르세요.", fontSize = 12.sp, color = DonColors.Warn)
                        }
                        if (appEventCount > 0 && chosen != null) {
                            Text(
                                "이 앱 안에만 있는 일정이 ${appEventCount}개 있어요. 옮기면 '${chosen.name.ifBlank { chosen.account }}'에 들어가 구글 캘린더·하루판에도 보여요 (정한 예산은 그대로).",
                                fontSize = 12.sp,
                                color = DonColors.InkSoft,
                            )
                            com.simbio.don.app.ui.kit.Button(onClick = onMoveAppEvents, modifier = Modifier.fillMaxWidth()) { Text("앱 안 일정 ${appEventCount}개 옮기기") }
                        }
                    }
                }
                TextButton(onClick = onCalendarOff, color = DonColors.Warn) { Text("연동 끄기") }
            }
        }

        FxRatesCard(fxRates, fxAuto, onFxAuto, onFxRate)

        RealCard("AI 도우미 (선택)") {
            Text(
                "말로 적기 · 이번 달 점검 · 비서 점검 · AI 대화(두 손가락으로 화면을 위로 쓸어 올리기)를 도와요. 고른 회사의 내 API 키로 쓰고, 요금은 키 주인에게 나와요.",
                fontSize = 12.sp,
                color = DonColors.InkMuted,
            )
            Text(
                "누를 때만 보내요 (아래 '돈 알림은 AI가 한 번 더'가 켜져 있으면 돈 알림은 저절로 — 읽은 칸만). 점검은 합계 숫자만, AI 대화는 기록(날짜·금액·이름·분류·통장 이름·알림 앱 이름)·자산·예산·규칙·설정을 도구로 찾아봐요 — 알림 원문·메모·끝자리·캘린더는 어디에도 보내지 않아요. 키는 이 폰에만 암호화해 두고 백업에 넣지 않아요.",
                fontSize = 12.sp,
                color = DonColors.InkSoft,
            )
            AiJudgeToggle()
            Text("어느 AI", fontSize = 14.sp, color = DonColors.Ink)
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.horizontalScroll(rememberScrollState())) {
                com.simbio.don.app.ai.AiProvider.entries.forEach { p ->
                    FilterChip(selected = aiProvider == p, onClick = { onAiProvider(p) }, label = { Text(p.short) })
                }
            }
            Text(aiProvider.label, fontSize = 12.sp, color = DonColors.InkMuted)
            if (aiProvider == com.simbio.don.app.ai.AiProvider.COMPATIBLE) {
                var base by remember(aiBase) { mutableStateOf(aiBase) }
                OutlinedTextField(
                    value = base,
                    onValueChange = { base = it.trim().take(200) },
                    label = { Text("주소 (예: https://openrouter.ai/api/v1)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                if (base != aiBase) TextButton(onClick = { onAiBase(base) }) { Text("주소 저장") }
                Text("…/chat/completions 를 받는 곳이면 돼요: OpenRouter, Groq, DeepSeek, Mistral, Together, 내 컴퓨터의 Ollama(http://…:11434/v1) 등.", fontSize = 11.sp, color = DonColors.InkMuted)
            }
            if (aiKey == null) {
                var key by remember(aiProvider) { mutableStateOf("") }
                OutlinedTextField(
                    value = key,
                    onValueChange = { key = it.trim().take(300) },
                    label = { Text("API 키 (${aiProvider.keyHint})") },
                    singleLine = true,
                    visualTransformation = androidx.compose.ui.text.input.PasswordVisualTransformation(),
                    modifier = Modifier.fillMaxWidth(),
                )
                Text("키는 ${aiProvider.keyWhere}에서 만들어요.", fontSize = 12.sp, color = DonColors.InkMuted)
                com.simbio.don.app.ui.kit.Button(onClick = { onAiKey(key) }, enabled = key.length >= 8, modifier = Modifier.fillMaxWidth()) { Text("${aiProvider.short} 켜기") }
            } else {
                Text("켜짐 · 키 $aiKey", fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = DonColors.Good)
            }
            Text("모델", fontSize = 14.sp, color = DonColors.Ink)
            if (aiProvider.models.isNotEmpty()) {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.horizontalScroll(rememberScrollState())) {
                    aiProvider.models.forEach { m ->
                        FilterChip(selected = aiModel == m.id, onClick = { onAiModel(m.id) }, label = { Text(m.label) })
                    }
                }
                aiProvider.models.firstOrNull { it.id == aiModel }?.let { m ->
                    Text(
                        m.note + if (aiProvider == com.simbio.don.app.ai.AiProvider.CLAUDE && com.simbio.don.app.ai.AiModel.entries.firstOrNull { it.id == m.id }?.fallback == true) " · 거절되면 서버가 다른 모델로 다시 해 봐요" else "",
                        fontSize = 12.sp,
                        color = DonColors.InkMuted,
                    )
                }
            }
            // 내 키로 회사에서 지금 쓸 수 있는 모델을 받아 온다 (새 모델이 나와도 바로 고를 수 있게)
            if (aiKey != null) {
                val ctx = androidx.compose.ui.platform.LocalContext.current
                val scope = androidx.compose.runtime.rememberCoroutineScope()
                var fetched by remember(aiProvider) { mutableStateOf<List<com.simbio.don.app.ai.AiModelOption>?>(null) }
                var fetchMsg by remember(aiProvider) { mutableStateOf<String?>(null) }
                var loading by remember(aiProvider) { mutableStateOf(false) }
                TextButton(onClick = {
                    if (!loading) {
                        loading = true
                        fetchMsg = null
                        scope.launch {
                            com.simbio.don.app.ai.Ai.models(ctx).fold(
                                { l -> fetched = l; if (l.isEmpty()) fetchMsg = "받아 온 글 모델이 없어요" },
                                { e -> fetchMsg = e.message },
                            )
                            loading = false
                        }
                    }
                }) { Text(if (loading) "불러오는 중…" else "${aiProvider.short}에서 최신 모델 불러오기") }
                fetchMsg?.let { Text(it, fontSize = 12.sp, color = DonColors.Warn) }
                fetched?.takeIf { it.isNotEmpty() }?.let { list ->
                    Text("이 키로 쓸 수 있는 모델 ${list.size}개 · 눌러서 고르기", fontSize = 12.sp, color = DonColors.InkMuted)
                    androidx.compose.foundation.layout.FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        list.take(30).forEach { m ->
                            FilterChip(selected = aiModel == m.id, onClick = { onAiModel(m.id) }, label = { Text(m.id, fontSize = 12.sp) })
                        }
                    }
                }
            }
            // 새 모델이 나오면 이름을 직접 넣는다
            var custom by remember(aiProvider, aiModel) { mutableStateOf(if (aiProvider.models.any { it.id == aiModel }) "" else aiModel) }
            OutlinedTextField(
                value = custom,
                onValueChange = { custom = it.trim().take(100) },
                label = { Text(if (aiProvider.models.isEmpty()) "모델 이름 (예: deepseek-chat)" else "다른 모델 이름 직접 넣기") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
            if (custom.isNotBlank() && custom != aiModel) TextButton(onClick = { onAiModel(custom) }) { Text("이 모델 쓰기") }
            if (aiKey != null) TextButton(onClick = onAiOff, color = DonColors.Warn) { Text("${aiProvider.short} 키 지우기") }
        }

        RealCard("알림·위젯") {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("매일 밤 9시 지출 알림", fontSize = 15.sp, color = DonColors.Ink)
                    Text("오늘 쓴 돈과 이번 주 남은 돈, 결산이 준비되면 알려줘요.", fontSize = 12.sp, color = DonColors.InkMuted)
                }
                Switch(checked = reminderOn, onCheckedChange = onReminder)
            }
            Divider(Modifier.padding(vertical = 4.dp))
            // 0.54~0.55: 돈 알림이 오면 바로 확인 창 (짐작한 통장·분류를 보이고 고르게)
            PayConfirmSection()
            Divider(Modifier.padding(vertical = 4.dp))
            Text("홈 화면 위젯", fontSize = 15.sp, color = DonColors.Ink)
            Text("기록이 바뀌면 바로 다시 그려요. 이 폰 안의 기록만 읽어요.", fontSize = 12.sp, color = DonColors.InkMuted)
            com.simbio.don.app.widget.WidgetKind.entries.forEach { k ->
                Row(Modifier.fillMaxWidth().padding(vertical = 2.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(UiIcon.WIDGET, 18.dp, DonColors.InkMuted)
                    Spacer(Modifier.width(10.dp))
                    Column(Modifier.weight(1f)) {
                        Text(k.label, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = DonColors.Ink)
                        Text(k.description, fontSize = 11.sp, color = DonColors.InkMuted)
                    }
                    if (onPinWidget != null) {
                        com.simbio.don.app.ui.kit.SmallButton(onClick = { onPinWidget(k) }) { Text("추가") }
                    }
                }
            }
            if (onPinWidget == null) {
                Text("홈 화면을 길게 눌러 위젯 → 'Midas'를 고르세요.", fontSize = 12.sp, color = DonColors.InkSoft)
            }
            Divider(Modifier.padding(vertical = 4.dp))
            Text("위젯 색", fontSize = 15.sp, color = DonColors.Ink)
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                ThemeMode.entries.forEach { m -> FilterChip(selected = widgetTheme == m, onClick = { onWidgetTheme(m) }, label = { Text(m.label) }) }
            }
            Text("위젯 바탕", fontSize = 15.sp, color = DonColors.Ink)
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.horizontalScroll(rememberScrollState())) {
                com.simbio.don.app.widget.WidgetStyle.OPACITIES.forEach { o ->
                    FilterChip(
                        selected = widgetOpacity == o,
                        onClick = { onWidgetOpacity(o) },
                        label = { Text(if (o == 100) "꽉 차게" else if (o == 0) "투명" else "$o%") },
                    )
                }
            }
            WidgetPreview(widgetTheme, widgetOpacity)
            Text("투명하게 하면 배경화면이 비쳐요. 어두운 배경화면이면 위젯 색을 \"어둡게\"(밝은 글자)로 고르세요.", fontSize = 12.sp, color = DonColors.InkMuted)
        }

        GameCard("내 방 창밖 날씨") {
            Text("고른 도시의 지금 날씨에 따라 창밖에 비·눈·구름이 보여요. 도시 좌표만 Open-Meteo로 보내고, 가계부 기록은 보내지 않아요.", fontSize = 12.sp, color = DonColors.InkSoft)
            androidx.compose.foundation.layout.FlowRow(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                FilterChip(selected = weatherCity == null, onClick = { onWeatherCity(null) }, label = { Text("끄기") })
                com.simbio.don.app.weather.WeatherService.CITIES.forEach { c ->
                    FilterChip(selected = weatherCity == c.name, onClick = { onWeatherCity(c.name) }, label = { Text(c.name) })
                }
            }
        }

        RealCard("알림 읽을 앱") {
            Text("켜진 앱의 알림만 읽어요. 앱을 누르면 키워드 규칙을 바꿀 수 있어요.", fontSize = 13.sp, color = DonColors.InkSoft)
            // 이 폰에 없는 기본 앱은 접어 둔다
            val presetPackages = DefaultApps.presets.map { it.packageName }.toSet()
            val (shown, hidden) = rules.partition { appLabel(it.packageName) != null || it.packageName !in presetPackages }
            if (shown.isEmpty()) Text("이 폰에서 찾은 결제 앱이 없어요. 아래 '최근 알림을 보낸 앱'에서 골라 주세요.", fontSize = 13.sp)
            (if (showHidden) rules else shown).forEach { r ->
                val installed = appLabel(r.packageName) != null
                Row(
                    Modifier.fillMaxWidth().clickable { onEditRule(r.packageName) }.padding(vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(r.displayName, fontSize = 15.sp, color = DonColors.Ink)
                        if (!installed) Text("이 폰에 없음", fontSize = 12.sp, color = DonColors.InkMuted)
                    }
                    Switch(
                        checked = r.enabled,
                        onCheckedChange = { on ->
                            val rule = r.toRule().copy(enabled = on)
                            if (on && r.packageName in DefaultApps.messagingPackages) messagingWarning = rule else onSaveRule(rule)
                        },
                    )
                }
            }
            if (hidden.isNotEmpty()) {
                TextButton(onClick = { showHidden = !showHidden }) {
                    Text(if (showHidden) "이 폰에 없는 앱 숨기기" else "이 폰에 없는 기본 앱 ${hidden.size}개 보기")
                }
            }
            val ruled = rules.map { it.packageName }.toSet()
            val candidates = seenApps.filter { it.packageName !in ruled }
            if (candidates.isNotEmpty()) {
                Spacer(Modifier.height(8.dp))
                Text("최근 알림을 보낸 앱 (눌러서 추가)", fontWeight = FontWeight.Bold, fontSize = 14.sp, color = DonColors.Ink)
                candidates.take(15).forEach { a ->
                    val label = appLabel(a.packageName) ?: a.packageName
                    Text(
                        "+ $label",
                        color = DonColors.Real,
                        modifier = Modifier.fillMaxWidth().clickable {
                            val rule = AppRule(a.packageName, label, enabled = true)
                            if (a.packageName in DefaultApps.messagingPackages) messagingWarning = rule else onSaveRule(rule)
                        }.padding(vertical = 6.dp),
                    )
                }
            }
        }

        RealCard("예산") {
            OutlinedTextField(
                value = payDay,
                onValueChange = { payDay = it.filter(Char::isDigit).take(2) },
                label = { Text("월급날 (매달 며칠)") },
                supportingText = { Text("바꾸면 이번 달은 새 월급날 전날까지예요.") },
                keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(keyboardType = androidx.compose.ui.text.input.KeyboardType.Number),
                isError = payDay.toIntOrNull()?.let { it !in 1..31 } ?: true,
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
            Text("고정비", fontWeight = FontWeight.Bold, color = DonColors.InkSoft, fontSize = 14.sp)
            FixedExpenseEditor(rows)
            MoneyField("매달 먼저 떼어둘 저축", savings, { savings = it })
            Text("결산 요일 (다음 달부터 적용)", fontWeight = FontWeight.Bold, color = DonColors.InkSoft, fontSize = 14.sp)
            DayOfWeekPicker(settlementDay) { settlementDay = it }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Checkbox(checked = applyNow, onCheckedChange = { applyNow = it })
                Text("고정비·저축은 이번 달 예산에도 바로 반영", fontSize = 13.sp)
            }
            SubButton(onClick = onRecurringIncome, modifier = Modifier.fillMaxWidth()) {
                Icon(UiIcon.REPEAT, 18.dp, DonColors.InkSoft)
                Text(if (recurringCount > 0) "반복 수입 ${recurringCount}개" else "반복 수입 (부수입·용돈 등)")
            }
            Button(onClick = {
                val list = rows.mapNotNull { r ->
                    r.amount.toLongOrNull()?.takeIf { it > 0 }?.let {
                        FixedExpenseEntity(id = r.id, name = r.name.ifBlank { "고정비" }, amount = it, day = r.dayValue(), accountId = r.accountId, category = r.category)
                    }
                }
                onSaveBudget(list, savings.toLongOrNull() ?: 0, settlementDay, applyNow, payDay.toIntOrNull()?.takeIf { it in 1..31 })
            }, modifier = Modifier.fillMaxWidth()) { Text("예산 설정 저장") }
            SubButton(onClick = onBudgets, modifier = Modifier.fillMaxWidth()) { Text("카테고리별 예산 정하기") }
        }

        RealCard("카테고리 자동 분류") {
            Text("가게 이름으로 카테고리를 정해요. 기록에서 카테고리를 고치면 그 가게는 다음부터 고친 대로 분류해요.", fontSize = 13.sp, color = DonColors.InkSoft)
            Text("기억한 가게 ${learnedCount}곳", fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
            SubButton(onClick = onLearned) { Text("자동 기록 학습 보기") }
            SubButton(onClick = onAssistant) { Text("비서 (물어볼 알림·기억한 알림·점검)") }
            if (learnedCount > 0) SubButton(onClick = onResetLearned) { Text("기억한 가게 모두 지우기") }
            SubButton(onClick = onCategories, modifier = Modifier.fillMaxWidth()) {
                Icon(UiIcon.TAG, 18.dp, DonColors.InkSoft)
                Text("분류 관리 (소분류 · 직접 만들기)")
            }
        }

        GameCard("네이버 쇼핑 검색 (선택)") {
            Text(
                "Midas 몰에서 실제 상품 이름·값을 찾아 모의로 살 수 있어요. 네이버 개발자센터에서 '검색' API 애플리케이션을 만들고 " +
                    "Client ID·Secret을 넣어 주세요. 검색어만 네이버로 보내고, 가계부 기록은 보내지 않아요. 키는 이 폰에만 저장돼요.",
                fontSize = 12.sp,
                color = DonColors.InkSoft,
            )
            if (naverOn) {
                Text("켜져 있어요", fontSize = 14.sp, color = DonColors.Good, fontWeight = FontWeight.Bold)
                SubButton(onClick = onNaverClear, modifier = Modifier.fillMaxWidth()) { Text("키 지우기") }
            } else {
                var id by remember { mutableStateOf("") }
                var secret by remember { mutableStateOf("") }
                OutlinedTextField(value = id, onValueChange = { id = it.trim() }, label = { Text("Client ID") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(value = secret, onValueChange = { secret = it.trim() }, label = { Text("Client Secret") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                SubButton(onClick = { onNaverKeys(id, secret) }, enabled = id.isNotBlank() && secret.isNotBlank(), modifier = Modifier.fillMaxWidth()) { Text("저장") }
            }
        }

        RealCard("앱 잠금") {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("암호 4자리로 잠그기", fontSize = 15.sp, color = DonColors.Ink)
                    Text("앱을 열 때와 30초 넘게 나갔다 돌아올 때 암호를 물어요. 암호는 이 폰에만 있고 백업에는 안 들어가요.", fontSize = 12.sp, color = DonColors.InkMuted)
                }
                Switch(checked = lockOn, onCheckedChange = onLock, modifier = Modifier.semantics { contentDescription = "앱 잠금" })
            }
            if (lockOn) SubButton(onClick = onChangePin, modifier = Modifier.fillMaxWidth()) { Text("암호 바꾸기") }
        }

        PcSyncCard(onPcSend)

        RealCard("백업·복원") {
            AutoBackupSection()
            Divider(Modifier.padding(vertical = 4.dp))
            Text("직접 백업 — 백업 파일에는 모든 기록·설정·자산·내 방이 들어가요. 폰을 바꿀 때 파일을 옮겨서 복원하세요. 파일은 고른 곳에만 저장되고 어디로도 보내지 않아요.", fontSize = 13.sp, color = DonColors.InkSoft)
            SubButton(onClick = onBackup, modifier = Modifier.fillMaxWidth()) {
                Icon(UiIcon.UPLOAD, 18.dp, DonColors.InkSoft)
                Text("백업 파일 만들기")
            }
            SubButton(onClick = { confirmRestore = true }, modifier = Modifier.fillMaxWidth()) {
                Icon(UiIcon.RESTORE, 18.dp, DonColors.InkSoft)
                Text("백업에서 복원")
            }
            Divider(Modifier.padding(vertical = 4.dp))
            Text("엑셀이나 구글 시트에서 보려면 CSV로 내보내요.", fontSize = 13.sp, color = DonColors.InkSoft)
            SubButton(onClick = onExport, modifier = Modifier.fillMaxWidth()) {
                Icon(UiIcon.DOWNLOAD, 18.dp, DonColors.InkSoft)
                Text("내역 내보내기 (CSV)")
            }
        }

        Text(
            "Midas $version · 아이콘: Material Symbols (Google, Apache License 2.0)",
            fontSize = 11.sp,
            color = DonColors.InkMuted,
            modifier = Modifier.padding(horizontal = 4.dp),
        )
        Spacer(Modifier.height(80.dp))
    }
    }

    if (confirmRestore) {
        AlertDialog(
            onDismissRequest = { confirmRestore = false },
            title = { Text("백업에서 복원할까요?") },
            text = { Text("지금 이 폰에 있는 기록은 모두 지워지고 백업 파일의 내용으로 바뀌어요.") },
            confirmButton = { TextButton(onClick = { confirmRestore = false; onRestore() }, color = DonColors.Warn) { Text("파일 고르기") } },
            dismissButton = { TextButton(onClick = { confirmRestore = false }) { Text("취소") } },
        )
    }

    messagingWarning?.let { rule ->
        AlertDialog(
            onDismissRequest = { messagingWarning = null },
            title = { Text("문자 앱을 켤까요?") },
            text = { Text("문자에는 은행·카드사를 사칭한 스미싱이 섞여 있어요. 결제 금액이 잘못 잡힐 수 있으니 확인함을 꼭 봐주세요.") },
            confirmButton = { TextButton(onClick = { onSaveRule(rule); messagingWarning = null }) { Text("켜기") } },
            dismissButton = { TextButton(onClick = { messagingWarning = null }) { Text("취소") } },
        )
    }
}

/** 앱 하나의 키워드 규칙 편집. */
@Composable
fun RuleEditScreen(rule: AppRule, onSave: (AppRule) -> Unit, onDelete: () -> Unit, onBack: () -> Unit) {
    val fields = remember(rule) {
        RuleAction.entries.associateWith { a ->
            // 환전 규칙이 없던 때 저장한 앱은 기본 환전 낱말을 보여 준다 (읽을 때도 그걸 쓴다)
            val words = rule.keywordRules.filter { it.action == a }.flatMap { it.keywords }
                .ifEmpty { if (a == RuleAction.EXCHANGE && rule.keywordRules.none { it.action == a }) AppRule.EXCHANGE_KEYWORDS else emptyList() }
            mutableStateOf(words.joinToString(", "))
        }
    }
    var name by remember(rule) { mutableStateOf(rule.displayName) }
    Column(Modifier.fillMaxSize().background(DonColors.Bg)) {
    BackBar("키워드 규칙", onBack)
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(rule.packageName, fontSize = 12.sp, color = DonColors.InkMuted)
        OutlinedTextField(value = name, onValueChange = { name = it.take(30) }, label = { Text("표시 이름") }, singleLine = true)
        Text("알림 제목이나 본문에 아래 단어가 들어가면 그렇게 처리해요. 쉼표로 나눠 적어요. 위에 있는 규칙이 먼저예요.", fontSize = 13.sp, color = DonColors.InkSoft)
        RuleAction.entries.forEach { a ->
            var value by fields.getValue(a)
            OutlinedTextField(
                value = value,
                onValueChange = { value = it },
                label = {
                    Text(
                        when (a) {
                            RuleAction.IGNORE -> "무시 (광고 등)"
                            RuleAction.EXCHANGE -> "환전 (지출 아님, 환율을 배워요)"
                            RuleAction.REFUND -> "환불·취소"
                            RuleAction.INCOME -> "입금 (수입으로 기록, 월급 알아보기)"
                            RuleAction.SPEND -> "지출"
                        },
                    )
                },
                modifier = Modifier.fillMaxWidth(),
            )
        }
        Button(onClick = {
            val rules = RuleAction.entries.mapNotNull { a ->
                KeywordRuleCodec.splitKeywords(fields.getValue(a).value).takeIf { it.isNotEmpty() }?.let { KeywordRule(it, a) }
            }
            onSave(rule.copy(displayName = name.ifBlank { rule.displayName }, keywordRules = rules))
            onBack()
        }, modifier = Modifier.fillMaxWidth()) { Text("저장") }
        SubButton(onClick = { onSave(rule.copy(keywordRules = AppRule.DEFAULT_KEYWORD_RULES)); onBack() }, modifier = Modifier.fillMaxWidth()) { Text("기본 규칙으로 되돌리기") }
        TextButton(onClick = { onDelete(); onBack() }, color = DonColors.Warn) { Text("이 앱 목록에서 빼기") }
    }
    }
}

/** 바탕색·강조색 고르는 동그라미 하나 (고르면 테두리가 진해지고 안쪽이 조금 작아진다) */
@Composable
private fun ColorChoice(label: String, selected: Boolean, onClick: () -> Unit, swatch: @Composable () -> Unit) {
    Column(
        Modifier.clip(androidx.compose.foundation.shape.RoundedCornerShape(12.dp))
            .selectable(selected = selected, onClick = onClick, role = androidx.compose.ui.semantics.Role.RadioButton)
            .padding(horizontal = 6.dp, vertical = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Box(
            Modifier.size(46.dp)
                .border(if (selected) 2.5.dp else 1.dp, if (selected) DonColors.Ink else DonColors.Line, CircleShape)
                .padding(if (selected) 5.dp else 1.dp)
                .clip(CircleShape),
        ) { swatch() }
        Text(
            label,
            fontSize = 12.sp,
            color = if (selected) DonColors.Ink else DonColors.InkMuted,
            fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal,
        )
    }
}

/** 위젯 색·바탕 미리보기 (배경화면 위에 놓인 모습) */
@Composable
private fun WidgetPreview(theme: ThemeMode, opacity: Int) {
    val dark = when (theme) {
        ThemeMode.SYSTEM -> androidx.compose.foundation.isSystemInDarkTheme()
        ThemeMode.LIGHT -> false
        ThemeMode.DARK -> true
    }
    val ctx = androidx.compose.ui.platform.LocalContext.current
    val st = com.simbio.don.app.widget.WidgetStyle(dark, opacity, com.simbio.don.app.UiPrefs.themeBg(ctx), com.simbio.don.app.UiPrefs.themeAccent(ctx))
    val wallpaper = androidx.compose.ui.graphics.Brush.linearGradient(
        listOf(androidx.compose.ui.graphics.Color(0xFF3B4A7A), androidx.compose.ui.graphics.Color(0xFF9A6FB0), androidx.compose.ui.graphics.Color(0xFFE8B48A)),
    )
    androidx.compose.foundation.layout.Box(
        Modifier.fillMaxWidth().height(120.dp).clip(androidx.compose.foundation.shape.RoundedCornerShape(14.dp)).background(wallpaper).padding(16.dp),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            Modifier.fillMaxWidth(0.75f)
                .clip(androidx.compose.foundation.shape.RoundedCornerShape(18.dp))
                .background(androidx.compose.ui.graphics.Color(st.bg).copy(alpha = st.bgAlpha / 255f))
                .padding(horizontal = 16.dp, vertical = 12.dp),
        ) {
            Text("이번 주 남은 돈", fontSize = 11.sp, color = androidx.compose.ui.graphics.Color(st.inkMuted))
            Text("183,000원", fontSize = 20.sp, fontWeight = FontWeight.Bold, color = androidx.compose.ui.graphics.Color(st.ink))
            Text("오늘은 26,000원까지", fontSize = 11.sp, fontWeight = FontWeight.Bold, color = androidx.compose.ui.graphics.Color(st.real))
        }
    }
}

/**
 * 자동 백업 (0.52) — 매일 새벽 고른 폴더에 백업 파일을 저절로 만들고, 마지막으로 백업한 날을 늘 보여 준다.
 * 폰을 잃어도 되살리려면 폰 밖으로 옮겨지는 폴더(Syncthing으로 PC와 맞추는 폴더 등)여야 한다 — Midas는 인터넷을 안 쓴다
 */
@Composable
fun AutoBackupSection() {
    val ctx = androidx.compose.ui.platform.LocalContext.current
    var cfg by remember { mutableStateOf(com.simbio.don.app.backup.AutoBackup.config(ctx)) }
    remember { com.simbio.don.app.backup.AutoBackup.lastStatus(ctx) }
    val status by com.simbio.don.app.backup.AutoBackup.status.collectAsState()
    val pcFolder = remember { com.simbio.don.app.pc.PcSync.config(ctx).folder }
    var busy by remember { mutableStateOf(false) }
    fun backupNow() {
        busy = true
        com.simbio.don.app.backup.AutoBackup.runNow(ctx) { busy = false }
    }
    fun change(next: com.simbio.don.app.backup.AutoBackup.Config, now: Boolean) {
        cfg = next
        com.simbio.don.app.backup.AutoBackup.save(ctx, next)
        if (now && next.ready) backupNow()
    }
    val pick = androidx.activity.compose.rememberLauncherForActivityResult(androidx.activity.result.contract.ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri != null) {
            runCatching {
                ctx.contentResolver.takePersistableUriPermission(uri, android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION or android.content.Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
            }
            change(cfg.copy(on = true, target = com.simbio.don.app.backup.AutoBackup.Target.FOLDER, folder = uri.toString()), now = true)
        }
    }
    // 마지막 백업 (자동·직접 중 늦은 것)
    remember { com.simbio.don.app.backup.AutoBackup.lastBackupAt(ctx) }
    val last by com.simbio.don.app.backup.AutoBackup.lastAt.collectAsState()
    Row(verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text("자동 백업", fontSize = 15.sp, color = DonColors.Ink)
            Text(
                "매일 새벽 3시쯤 고른 폴더에 백업 파일을 저절로 만들어요. 최근 7개와 달마다 하나씩(6달) 남기고 오래된 건 지워요. " +
                    "PC Helios에도 잠가서 보낼 수 있어요.",
                fontSize = 12.sp, color = DonColors.InkMuted,
            )
        }
        Switch(
            checked = cfg.on,
            onCheckedChange = { on -> change(cfg.copy(on = on), now = on) },
            modifier = Modifier.semantics { contentDescription = "자동 백업" },
        )
    }
    if (last == 0L) {
        com.simbio.don.app.ui.kit.WarnLine("아직 백업한 적이 없어요")
    } else {
        val stale = System.currentTimeMillis() - last > 3 * 24 * 3_600_000L
        Text(
            "마지막 백업: ${com.simbio.don.app.backup.AutoBackup.shortDate(last)} (${com.simbio.don.app.backup.AutoBackup.ago(last)})",
            fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = if (stale) DonColors.Warn else DonColors.Ink,
        )
    }
    if (cfg.on) {
        if (cfg.target == com.simbio.don.app.backup.AutoBackup.Target.NONE) {
            if (cfg.pc) Text("폰 안 폴더에도 두려면 골라 주세요 (안 골라도 PC에는 보내요)", fontSize = 13.sp, color = DonColors.InkSoft)
            else Text("어디에 둘지 골라 주세요", fontSize = 13.sp, color = DonColors.Warn)
        } else {
            Text("저장할 곳: ${com.simbio.don.app.backup.AutoBackup.label(ctx, cfg)}", fontSize = 13.sp, color = DonColors.Ink)
        }
        Text(
            "폰을 잃어도 되살리려면 폰 밖으로 옮겨지는 폴더여야 해요 — PC와 Syncthing으로 맞추는 폴더라면 PC에도 그대로 남아요. " +
                "백업 파일엔 알림 글·메모까지 다 들어 있으니 내 폰·내 PC에만 두세요.",
            fontSize = 12.sp, color = DonColors.InkMuted,
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            SubButton(onClick = { pick.launch(null) }, modifier = Modifier.weight(1f)) {
                Text(if (cfg.target == com.simbio.don.app.backup.AutoBackup.Target.FOLDER) "다른 폴더" else "폴더 고르기")
            }
            if (pcFolder.isNotBlank() && cfg.target != com.simbio.don.app.backup.AutoBackup.Target.PC) {
                SubButton(onClick = { change(cfg.copy(target = com.simbio.don.app.backup.AutoBackup.Target.PC), now = true) }, modifier = Modifier.weight(1f)) {
                    Text("PC 폴더에 두기")
                }
            }
        }
        if (cfg.target == com.simbio.don.app.backup.AutoBackup.Target.PC) Text(
            "'PC로 보내기'에서 고른 Syncthing 폴더 안 Midas 자리(devices/dont/backup)에 둬요. PC Helios는 이 파일을 읽지 않고, Syncthing이 PC로 옮기기만 해요. " +
                "Helios가 구글 드라이브로 옮겼다면 이 폴더는 PC에 안 갈 수 있어요 — 아래 'PC Helios에도 두기'를 켜 두면 확실해요.",
            fontSize = 12.sp, color = DonColors.InkMuted,
        )
        if (cfg.ready) SubButton(onClick = { backupNow() }, enabled = !busy, modifier = Modifier.fillMaxWidth()) {
            Text(if (busy) "백업하는 중…" else "지금 백업")
        }
        status?.let { s ->
            Text(
                (if (s.ok) "✓ " else "⚠ ") + "${com.simbio.don.app.backup.AutoBackup.shortDate(s.at)} · ${if (s.auto) "자동" else "지금 백업"} · ${s.message}",
                fontSize = 12.sp, color = if (s.ok) DonColors.InkMuted else DonColors.Warn,
            )
            s.note?.let { com.simbio.don.app.ui.kit.WarnLine(it, fontSize = 12) }
        }
        Divider(Modifier.padding(vertical = 4.dp))
        PcBackupPart(cfg) { next, now -> change(next, now) }
    }
}

/**
 * PC Helios에도 두기 (0.53) — 백업 암호로 잠근 백업을 'PC로 보내기'와 같은 길로 PC에.
 * Helios에서 '구글 드라이브에 저장'을 켜 두면 드라이브에도 남는다. PC·드라이브에선 속을 못 읽는다
 */
@Composable
private fun PcBackupPart(cfg: com.simbio.don.app.backup.AutoBackup.Config, change: (com.simbio.don.app.backup.AutoBackup.Config, Boolean) -> Unit) {
    val ctx = androidx.compose.ui.platform.LocalContext.current
    val pcLink by com.simbio.don.app.pc.PcSync.status.collectAsState()
    val direct = remember(pcLink) { com.simbio.don.app.pc.PcSync.config(ctx).direct }
    var pwSet by remember { mutableStateOf(com.simbio.don.app.backup.BackupPassword.isSet(ctx)) }
    // true = 켜려고 암호를 정함, false = 암호만 바꿈
    var asking by remember { mutableStateOf<Boolean?>(null) }
    remember { com.simbio.don.app.backup.AutoBackup.pcLastStatus(ctx) }
    val st by com.simbio.don.app.backup.AutoBackup.pcStatus.collectAsState()
    val okAt = remember(st) { com.simbio.don.app.backup.AutoBackup.pcLastOkAt(ctx) }
    Row(verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text("PC Helios에도 두기", fontSize = 15.sp, color = DonColors.Ink)
            Text(
                "백업 암호로 잠가서 'PC로 보내기'와 같은 길(Tailscale·집 와이파이)로 PC에 보내요. Helios에서 '구글 드라이브에 저장'을 켜 두면 드라이브에도 남아요. " +
                    "PC·드라이브에선 속을 못 읽어요.",
                fontSize = 12.sp, color = DonColors.InkMuted,
            )
        }
        Switch(
            checked = cfg.pc,
            onCheckedChange = { on -> if (on && !pwSet) asking = true else change(cfg.copy(pc = on), on) },
            modifier = Modifier.semantics { contentDescription = "PC에도 백업" },
        )
    }
    if (cfg.pc) {
        if (!direct) com.simbio.don.app.ui.kit.WarnLine("먼저 아래 'PC로 보내기'에 PC 연결 링크를 넣어 주세요 — 그 길로 보내요", fontSize = 12)
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                if (pwSet) "백업 암호: 정해 둠 — 잊으면 PC 백업을 못 풀어요" else "백업 암호를 정해 주세요",
                fontSize = 13.sp, color = if (pwSet) DonColors.Ink else DonColors.Warn, modifier = Modifier.weight(1f),
            )
            TextButton(onClick = { asking = false }) { Text(if (pwSet) "암호 바꾸기" else "정하기") }
        }
        val late = okAt == 0L || System.currentTimeMillis() - okAt > com.simbio.don.app.backup.AutoBackup.PC_OVERDUE_MS
        Text(
            if (okAt > 0) "PC에 마지막: ${com.simbio.don.app.backup.AutoBackup.shortDate(okAt)} (${com.simbio.don.app.backup.AutoBackup.ago(okAt)})" else "아직 PC에 보낸 적이 없어요",
            fontSize = 13.sp, color = if (late) DonColors.Warn else DonColors.Ink,
        )
        st?.let { s ->
            Text(
                (if (s.ok) "✓ " else "⚠ ") + "${com.simbio.don.app.backup.AutoBackup.shortDate(s.at)} · ${if (s.auto) "자동" else "지금 백업"} · ${s.message}",
                fontSize = 12.sp, color = if (s.ok) DonColors.InkMuted else DonColors.Warn,
            )
            s.note?.let { com.simbio.don.app.ui.kit.WarnLine(it, fontSize = 12) }
        }
        Text(
            "되살릴 땐 PC(또는 구글 드라이브 Helios/state/money/backup)의 Midas_백업_날짜.enc.json을 폰으로 옮겨 '백업 파일로 되살리기' → 백업 암호.",
            fontSize = 12.sp, color = DonColors.InkMuted,
        )
    }
    asking?.let { turningOn ->
        BackupPasswordDialog(set = true, onCancel = { asking = null }) { pw ->
            com.simbio.don.app.backup.BackupPassword.set(ctx, pw)
            pwSet = true
            asking = null
            if (turningOn) change(cfg.copy(pc = true), true)
        }
    }
}

/**
 * PC로 보내기 — 생활관리 데스크탑 (켤 때만, 사용자가 넣은 내 PC 서버로만). docs/decisions.md 0.35 · 0.36(양방향)
 * 연결 링크는 PC에서 `python -m app pair`가 찍어 주는 lifeapp://pair?… (QR을 찍으면 나오는 글자 그대로)
 */
@Composable
fun PcSyncCard(onSend: () -> Unit) {
    val ctx = androidx.compose.ui.platform.LocalContext.current
    var cfg by remember { mutableStateOf(com.simbio.don.app.pc.PcSync.config(ctx)) }
    var link by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }
    remember { com.simbio.don.app.pc.PcSync.lastStatus(ctx) }
    val status by com.simbio.don.app.pc.PcSync.status.collectAsState()
    // 폴더로 (0.42): 하루판과 같이 Syncthing으로 맞추는 폴더를 고른다 — Tailscale 없이, PC가 꺼져 있어도 남겨 둠
    val pickFolder = androidx.activity.compose.rememberLauncherForActivityResult(androidx.activity.result.contract.ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri != null) {
            runCatching {
                ctx.contentResolver.takePersistableUriPermission(uri, android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION or android.content.Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
            }
            com.simbio.don.app.pc.PcFolder.reset(ctx)
            cfg = cfg.copy(folder = uri.toString())
            com.simbio.don.app.pc.PcSync.save(ctx, cfg)
            error = null
            onSend()
        }
    }
    RealCard("PC로 보내기 (생활관리)", trailing = {
        Switch(checked = cfg.enabled, onCheckedChange = { on ->
            cfg = cfg.copy(enabled = on)
            com.simbio.don.app.pc.PcSync.save(ctx, cfg)
        })
    }) {
        Text(
            "켜면 내 PC의 생활관리(하루판)로만 가계부 숫자를 보내요 — 거래(날짜·금액·분류·가게 이름·자산), 이번 달 예산, 자산 잔액, 고정 지출. " +
                "알림 글·메모·카드 끝자리는 보내지 않아요. 앱을 열 때와 기록할 때 보내요.\n" +
                "PC 알림함에서 답한 '어느 통장'·'필요/욕구'는 받아 와서 비어 있는 칸만 채워요.",
            fontSize = 13.sp, color = DonColors.InkSoft,
        )
        if (cfg.enabled) {
            // ① 폴더 (Syncthing) — Tailscale 없이
            Text("① 폴더로 (Syncthing · Tailscale 필요 없음)", fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = DonColors.Ink)
            if (cfg.folder.isNotBlank()) {
                Text("폴더: ${com.simbio.don.app.pc.PcFolder.label(cfg.folder)}", fontSize = 13.sp, color = DonColors.Ink)
            }
            Text(
                "하루판과 같이 Syncthing으로 맞추는 폴더(하루판 폴더 전체나 그 안의 _sync)를 고르세요. Midas는 그 폴더에 파일만 남기고, " +
                    "PC 하루판이 켜져 있을 때 읽어 가요 — PC가 꺼져 있어도 남겨 두었다가 켜지면 반영. 옮기는 건 Syncthing이 해요(Midas는 인터넷을 안 씀).",
                fontSize = 12.sp, color = DonColors.InkMuted,
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                SubButton(onClick = { pickFolder.launch(null) }, modifier = Modifier.weight(1f)) { Text(if (cfg.folder.isBlank()) "폴더 고르기" else "다른 폴더") }
                if (cfg.folder.isNotBlank()) SubButton(onClick = {
                    cfg = cfg.copy(folder = "")
                    com.simbio.don.app.pc.PcSync.save(ctx, cfg)
                }, modifier = Modifier.weight(1f)) { Text("폴더 빼기") }
            }
            // ② PC 서버에 바로 (Tailscale·집 와이파이)
            Text("② PC 서버에 바로 (Tailscale·집 와이파이, 선택)", fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = DonColors.Ink)
            if (cfg.url.isNotBlank()) Text("연결: ${cfg.url}" + (if (cfg.lan.isNotBlank()) "\n집 와이파이: ${cfg.lan} (Tailscale이 꺼져 있으면 이걸로)" else ""),
                fontSize = 13.sp, color = DonColors.Ink)
            OutlinedTextField(
                value = link, onValueChange = { link = it.trim() }, singleLine = true,
                label = { Text(if (cfg.url.isBlank()) "연결 링크 (lifeapp://pair?…)" else "다른 PC로 바꾸기 — 연결 링크") },
                modifier = Modifier.fillMaxWidth(),
            )
            if (link.isNotBlank()) SubButton(onClick = {
                val p = com.simbio.don.app.pc.PcLink.parse(link)
                if (p == null) {
                    error = "링크를 읽지 못했어요 — PC에서 python -m app pair 가 보여 주는 lifeapp://pair?… 전체를 넣어 주세요"
                } else {
                    cfg = cfg.copy(url = p.first, token = p.second, lan = com.simbio.don.app.pc.PcLink.lan(link).orEmpty())
                    com.simbio.don.app.pc.PcSync.save(ctx, cfg)
                    link = ""
                    error = null
                    onSend()
                }
            }, modifier = Modifier.fillMaxWidth()) { Text("연결하고 보내기") }
            error?.let { Text(it, fontSize = 13.sp, color = DonColors.Warn) }
            if (cfg.ready) SubButton(onClick = onSend, modifier = Modifier.fillMaxWidth()) { Text("지금 보내기") }
            if (cfg.ready) Text(
                if (cfg.direct && cfg.folder.isNotBlank()) "PC 서버에 닿으면 바로 보내고, 안 닿으면(Tailscale이 꺼졌거나 밖이면) 폴더에 남겨요."
                else if (cfg.direct) "밖에서는 Tailscale, 집에서는 같은 와이파이로도 보내요. 위에서 폴더도 고르면 둘 다 안 될 때 폴더로 남겨요."
                else "폴더로만 보내요. PC 서버 연결 링크는 없어도 돼요.",
                fontSize = 12.sp, color = DonColors.InkMuted,
            )
            status?.let { s ->
                val at = java.time.Instant.ofEpochMilli(s.at).atZone(java.time.ZoneId.systemDefault())
                Text(
                    (if (s.ok) "✓ " else "⚠ ") + "${at.monthValue}/${at.dayOfMonth} ${"%02d:%02d".format(at.hour, at.minute)} · ${s.message}",
                    fontSize = 12.sp, color = if (s.ok) DonColors.InkMuted else DonColors.Warn,
                )
            }
        }
    }
}
