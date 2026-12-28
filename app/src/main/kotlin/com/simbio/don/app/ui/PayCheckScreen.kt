package com.simbio.don.app.ui

import android.content.Context
import android.os.PowerManager
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.simbio.don.app.notify.PayConfirm
import com.simbio.don.app.notify.PayLog
import com.simbio.don.app.notify.PayOverlay
import com.simbio.don.app.notify.PaymentListenerService
import com.simbio.don.app.ui.kit.BackBar
import com.simbio.don.app.ui.kit.Button
import com.simbio.don.app.ui.kit.Icon
import com.simbio.don.app.ui.kit.SmallButton
import com.simbio.don.app.ui.kit.SubButton
import com.simbio.don.app.ui.kit.UiIcon
import com.simbio.don.app.ui.kit.card
import java.time.Instant
import java.time.ZoneId

/** 결제하자마자 창이 뜨는 데 필요한 것들의 지금 상태 */
data class PayStatus(
    val listener: Boolean = false,
    val connected: Boolean = false,
    val notify: Boolean = true,
    val overlay: Boolean = true,
    val battery: Boolean = true,
    val popupOn: Boolean = true,
) {
    /** 알림은 읽는데 창이 안 뜰 상태 (홈에서 알려 준다) */
    val popupBlocked: Boolean get() = listener && popupOn && (!notify || !overlay)

    companion object {
        fun read(c: Context) = PayStatus(
            listener = PaymentListenerService.enabled(c),
            connected = PaymentListenerService.connected,
            notify = PayConfirm.canNotify(c),
            overlay = PayOverlay.allowed(c),
            battery = c.getSystemService(PowerManager::class.java)?.isIgnoringBatteryOptimizations(c.packageName) ?: true,
            popupOn = PayConfirm.on(c),
        )
    }
}

/**
 * 돈 알림 창 점검: 결제했는데 창이 안 뜰 때 어디서 막혔는지 보이고, 그 자리에서 켜고, 시험해 본다.
 */
@Composable
fun PayCheckScreen(
    status: PayStatus,
    /** 지금 읽는 앱 이름 */
    watched: List<String>,
    /** 알림은 오는데 안 읽는 결제·은행 앱 (패키지, 이름) */
    unread: List<Pair<String, String>>,
    log: List<PayLog.Item>,
    /** 창 시험 결과 (아직 안 눌렀으면 null) */
    test: String?,
    onBack: () -> Unit,
    onListener: () -> Unit,
    onReconnect: () -> Unit,
    onNotify: () -> Unit,
    onOverlay: () -> Unit,
    onAppInfo: () -> Unit,
    onBattery: () -> Unit,
    onPopupOn: () -> Unit,
    onTest: () -> Unit,
    onWatch: (String) -> Unit,
) {
    Column(Modifier.fillMaxSize().background(DonColors.Bg)) {
        BackBar("돈 알림 창 점검", onBack)
        Column(
            Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            CheckCard {
                Step(
                    "알림 읽기",
                    ok = status.listener && status.connected,
                    body = when {
                        !status.listener -> "알림 접근이 꺼져 있어 결제를 하나도 못 읽어요."
                        !status.connected -> "허용은 됐는데 연결이 끊겨 있어요. '다시 연결'을 눌러 주세요."
                        else -> "연결돼 있어요."
                    },
                    action = when {
                        !status.listener -> "켜기"
                        !status.connected -> "다시 연결"
                        else -> null
                    },
                    onAction = if (status.listener) onReconnect else onListener,
                )
                Step(
                    "알림 보내기",
                    ok = status.notify,
                    body = if (status.notify) "허용돼 있어요." else "꺼져 있어요. 창을 못 띄울 때 대신 보내는 확인 알림도 안 가요.",
                    action = if (status.notify) null else "허용",
                    onAction = onNotify,
                )
                Step(
                    "화면 위에 창 띄우기",
                    ok = status.overlay,
                    body = if (status.overlay) "'다른 앱 위에 표시'가 켜져 있어요. 결제하면 지금 화면 위에 바로 떠요."
                    else "'다른 앱 위에 표시'가 꺼져 있어 창 대신 알림만 가요. 결제하자마자 창이 뜨려면 켜 주세요.",
                    action = if (status.overlay) null else "켜기",
                    onAction = onOverlay,
                )
                if (!status.overlay) {
                    Text(
                        "스위치가 회색이거나 '제한된 설정'이라고 나오면: 아래 '앱 정보 열기' → 오른쪽 위 ⋮ → '제한된 설정 허용' → 다시 켜기. 스토어가 아니라 파일로 설치한 앱은 안드로이드가 한 번 막아요.",
                        fontSize = 12.sp,
                        color = DonColors.InkSoft,
                    )
                    SubButton(onClick = onAppInfo, modifier = Modifier.fillMaxWidth()) { Text("앱 정보 열기") }
                }
                Step(
                    "배터리 절전에서 빼기",
                    ok = status.battery,
                    body = if (status.battery) "절전 대상이 아니에요." else "절전이 걸려 있으면 폰이 알림 읽기를 멈출 수 있어요. Midas를 '제한 없음'으로 바꿔 주세요.",
                    action = if (status.battery) null else "설정",
                    onAction = onBattery,
                )
                if (!status.popupOn) {
                    Step("확인 창", ok = false, body = "설정에서 꺼 두었어요.", action = "켜기", onAction = onPopupOn)
                }
            }
            CheckCard {
                Text("창 시험하기", fontSize = 15.sp, fontWeight = FontWeight.Bold, color = DonColors.Ink)
                Text("예시 결제 창을 지금 띄워 봐요. 아무것도 적지 않아요.", fontSize = 12.sp, color = DonColors.InkMuted)
                Button(onClick = onTest, modifier = Modifier.fillMaxWidth()) { Text("창 띄워 보기") }
                if (test != null) Text(test, fontSize = 13.sp, color = DonColors.Ink)
            }
            CheckCard {
                Text("읽는 앱", fontSize = 15.sp, fontWeight = FontWeight.Bold, color = DonColors.Ink)
                Text(
                    if (watched.isEmpty()) "아직 없어요. 설정 › 알림 읽을 앱에서 결제·은행 앱을 켜 주세요." else watched.joinToString(", "),
                    fontSize = 13.sp,
                    color = DonColors.InkSoft,
                )
                if (unread.isNotEmpty()) {
                    Text("알림은 오는데 안 읽고 있는 앱", fontSize = 13.sp, fontWeight = FontWeight.Bold, color = DonColors.Warn)
                    unread.forEach { (pkg, label) ->
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                            Text(label, fontSize = 14.sp, color = DonColors.Ink, modifier = Modifier.weight(1f))
                            SmallButton(onClick = { onWatch(pkg) }) { Text("읽기") }
                        }
                    }
                }
                Text("카드 승인을 문자로만 받는다면 설정 › 알림 읽을 앱에서 문자 앱을 켜야 해요.", fontSize = 12.sp, color = DonColors.InkMuted)
            }
            CheckCard {
                Text("최근에 읽은 알림", fontSize = 15.sp, fontWeight = FontWeight.Bold, color = DonColors.Ink)
                if (log.isEmpty()) {
                    Text(
                        "아직 없어요. 결제나 송금을 한 번 하고 다시 와 보세요. 그래도 비어 있으면 그 앱이 알림을 안 보냈거나 읽는 앱에 없는 거예요.",
                        fontSize = 12.sp,
                        color = DonColors.InkMuted,
                    )
                }
                log.forEach { x ->
                    val t = Instant.ofEpochMilli(x.at).atZone(ZoneId.systemDefault())
                    Column {
                        Text(
                            "${t.monthValue}/${t.dayOfMonth} ${"%02d:%02d".format(t.hour, t.minute)} · ${x.app}" + (x.amount?.let { " · ${won(it)}" } ?: ""),
                            fontSize = 12.sp,
                            color = DonColors.InkMuted,
                        )
                        Text(x.result, fontSize = 13.sp, color = if (x.ok) DonColors.Ink else DonColors.Warn)
                    }
                }
                Text("앱 이름·금액·한 일만 이 폰에 적어요. 알림 글은 적지 않아요.", fontSize = 11.sp, color = DonColors.InkMuted)
            }
            Spacer(Modifier.height(40.dp))
        }
    }
}

@Composable
private fun CheckCard(content: @Composable () -> Unit) {
    Column(Modifier.fillMaxWidth().card().padding(horizontal = 16.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) { content() }
}

@Composable
private fun Step(title: String, ok: Boolean, body: String, action: String?, onAction: () -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Icon(if (ok) UiIcon.CHECK else UiIcon.WARN, 20.dp, if (ok) DonColors.Good else DonColors.Warn)
        Spacer(Modifier.width(10.dp))
        Column(Modifier.weight(1f)) {
            Text(title, fontSize = 14.sp, fontWeight = FontWeight.Bold, color = DonColors.Ink)
            Text(body, fontSize = 12.sp, color = DonColors.InkMuted)
        }
        if (action != null) {
            Spacer(Modifier.width(8.dp))
            SmallButton(onClick = onAction) { Text(action) }
        }
    }
}
