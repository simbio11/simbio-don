package com.simbio.don.app.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.simbio.don.app.ui.kit.RingGauge
import com.simbio.don.app.ui.kit.RollingText
import com.simbio.don.budget.DayBudget

/** 홈 맨 위 인사와 오늘 게이지 (0.47) — 계산은 화면 없이 시험할 수 있게 따로 */
object HomeHero {
    /** 시간과 오늘 형편에 맞춘 한 줄 인사 */
    fun greeting(hour: Int, day: DayBudget): String = when {
        day.over -> "오늘은 조금 넘었어요. 내일 다시 맞춰요"
        day.allowance > 0 && day.spentToday == 0L && hour >= 17 -> "오늘은 아직 무지출이에요"
        hour < 5 -> "늦은 밤이에요. 오늘도 수고했어요"
        hour < 11 -> "좋은 아침이에요"
        hour < 14 -> "점심 맛있게 드세요"
        hour < 18 -> "오후도 차곡차곡"
        else -> "오늘 하루 수고했어요"
    }

    /** 게이지에 채울 몫: 남은 비율 (넘었으면 1 = 빨간 고리가 꽉 참) */
    fun ringFraction(day: DayBudget): Float = when {
        day.over -> 1f
        day.allowance <= 0 -> 0f
        else -> (day.left.toFloat() / day.allowance).coerceIn(0f, 1f)
    }

    /** 남은 비율(%) — 넘었으면 0 */
    fun percentLeft(day: DayBudget): Int = if (day.over) 0 else (ringFraction(day) * 100).toInt()

    /** 게이지 색: 넉넉하면 초록, 반 아래면 주황, 다 써 가면·넘으면 빨강 */
    enum class Tone { GOOD, CAREFUL, LOW }

    fun tone(day: DayBudget): Tone {
        val f = ringFraction(day)
        return when {
            day.over || (day.allowance > 0 && f < 0.2f) -> Tone.LOW
            f < 0.5f -> Tone.CAREFUL
            else -> Tone.GOOD
        }
    }
}

private fun HomeHero.Tone.color(): Color = when (this) {
    HomeHero.Tone.GOOD -> DonColors.Good
    HomeHero.Tone.CAREFUL -> DonColors.Fire
    HomeHero.Tone.LOW -> DonColors.Warn
}

/** 오늘 남은 돈: 왼쪽 고리 게이지(남은 %) + 오른쪽 큰 금액 */
@Composable
fun TodayHero(day: DayBudget) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        RingGauge(HomeHero.ringFraction(day), HomeHero.tone(day).color(), Modifier.size(84.dp), stroke = 9.dp) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text(
                    if (day.over) "넘음" else "${HomeHero.percentLeft(day)}%",
                    fontSize = 17.sp,
                    fontWeight = FontWeight.ExtraBold,
                    color = if (day.over) DonColors.Warn else DonColors.Ink,
                )
                Text("남음".takeUnless { day.over } ?: "오늘 몫", fontSize = 10.sp, color = DonColors.InkMuted)
            }
        }
        Spacer(Modifier.width(16.dp))
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                if (day.over) "오늘 몫을 넘었어요" else "오늘 남은 돈",
                fontSize = 13.sp,
                fontWeight = FontWeight.SemiBold,
                color = if (day.over) DonColors.Warn else DonColors.InkMuted,
            )
            // 처음 보일 때 0에서 굴러 올라오고, 바뀌면 자리마다 굴러간다
            RollingText(
                if (day.over) "+" + won(-day.left) else won(day.left),
                30.sp,
                if (day.over) DonColors.Warn else DonColors.Ink,
                FontWeight.ExtraBold,
                rollInKey = "home.today",
            )
            Text("쓴 돈 ${won(day.spentToday)} · 오늘 몫 ${won(day.allowance)}", fontSize = 12.sp, color = DonColors.InkSoft, maxLines = 1)
        }
    }
}
