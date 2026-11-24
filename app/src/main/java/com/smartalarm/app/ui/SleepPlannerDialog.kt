package com.smartalarm.app.ui

import android.text.format.DateFormat
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TimePicker
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.smartalarm.app.data.AppSettings
import com.smartalarm.app.data.SettingsRepository
import com.smartalarm.app.sleep.SleepCycle
import kotlinx.coroutines.delay
import java.time.LocalTime
import java.time.ZonedDateTime

private enum class PlanMode(val label: String) {
    WAKE_FROM_BEDTIME("자는 시각으로"),
    BEDTIME_FROM_WAKE("일어날 시각으로"),
}

/**
 * 90분 수면 주기 추천.
 * - 자는 시각으로: 지금(또는 고른 시각) 자면 언제 일어나면 좋은지 → 고르면 그 시각으로 알람 편집
 * - 일어날 시각으로: 그 시각에 일어나려면 언제 자면 좋은지 → 그 기상 시각으로 알람 편집
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SleepPlannerDialog(onPick: (hour: Int, minute: Int) -> Unit, onDismiss: () -> Unit) {
    val context = LocalContext.current
    val is24Hour = DateFormat.is24HourFormat(context)
    // 창을 오래 열어 둬도 "지금" 기준 계산이 어긋나지 않게 30초마다 갱신.
    var now by remember { mutableStateOf(ZonedDateTime.now()) }
    LaunchedEffect(Unit) {
        while (true) {
            delay(30_000)
            now = ZonedDateTime.now()
        }
    }
    val settingsFlow = remember { SettingsRepository(context).settings }
    val settings = settingsFlow.collectAsState(AppSettings()).value
    val fallAsleep = settings.fallAsleepMinutes
    val cycle = settings.cycleMinutes
    var mode by remember { mutableStateOf(PlanMode.WAKE_FROM_BEDTIME) }
    var picking by remember { mutableStateOf(false) }
    // null이면 "지금 잔다".
    var customBedtime by remember { mutableStateOf<LocalTime?>(null) }
    var wakeTime by remember { mutableStateOf(LocalTime.of(7, 0)) }

    fun fmt(t: ZonedDateTime) = AlarmFormat.time(t.hour, t.minute, is24Hour)

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Surface(
            shape = MaterialTheme.shapes.extraLarge,
            color = MaterialTheme.colorScheme.surfaceContainerHigh,
            modifier = Modifier.padding(16.dp),
        ) {
            Column(
                modifier = Modifier
                    .verticalScroll(rememberScrollState())
                    .padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Text("수면 주기 계산", style = MaterialTheme.typography.headlineSmall)

                SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                    PlanMode.entries.forEachIndexed { index, m ->
                        SegmentedButton(
                            selected = mode == m,
                            onClick = {
                                mode = m
                                picking = false
                            },
                            shape = SegmentedButtonDefaults.itemShape(index, PlanMode.entries.size),
                            modifier = Modifier.heightIn(min = 52.dp),
                        ) { Text(m.label) }
                    }
                }

                if (picking) {
                    val initial = when (mode) {
                        PlanMode.WAKE_FROM_BEDTIME -> customBedtime ?: now.toLocalTime()
                        PlanMode.BEDTIME_FROM_WAKE -> wakeTime
                    }
                    val state = rememberTimePickerState(initial.hour, initial.minute, is24Hour)
                    Text(
                        if (mode == PlanMode.WAKE_FROM_BEDTIME) "잠자리에 드는 시각" else "일어날 시각",
                        style = MaterialTheme.typography.titleSmall,
                    )
                    TimePicker(state = state, modifier = Modifier.align(Alignment.CenterHorizontally))
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                        TextButton(onClick = { picking = false }) { Text("취소") }
                        TextButton(
                            onClick = {
                                val picked = LocalTime.of(state.hour, state.minute)
                                if (mode == PlanMode.WAKE_FROM_BEDTIME) customBedtime = picked else wakeTime = picked
                                picking = false
                            },
                        ) { Text("확인") }
                    }
                } else if (mode == PlanMode.WAKE_FROM_BEDTIME) {
                    val bedtime = customBedtime?.let { SleepCycle.resolveBedtime(it, now) } ?: now
                    QuestionRow(
                        text = if (customBedtime == null) "지금(${fmt(now)}) 잠자리에 들면" else "${fmt(bedtime)}에 잠자리에 들면",
                        onChange = { picking = true },
                    )
                    SleepCycle.wakeOptions(bedtime, fallAsleep, cycle).forEach { option ->
                        OptionCard(
                            time = fmt(option.wakeAt),
                            sleepMinutes = option.sleepMinutes,
                            cycles = option.cycles,
                            recommended = option.isRecommended,
                            onClick = { onPick(option.wakeAt.hour, option.wakeAt.minute) },
                        )
                    }
                } else {
                    val wakeAt = SleepCycle.resolveWakeTime(wakeTime, now)
                    QuestionRow(text = "${fmt(wakeAt)}에 일어나려면", onChange = { picking = true })
                    SleepCycle.bedtimeOptions(wakeAt, fallAsleep, cycle).forEach { option ->
                        val passed = option.bedtime.isBefore(now)
                        OptionCard(
                            time = fmt(option.bedtime),
                            sleepMinutes = option.sleepMinutes,
                            cycles = option.cycles,
                            recommended = option.isRecommended && !passed,
                            note = if (passed) "이미 지났어요" else null,
                            dimmed = passed,
                            onClick = null,
                        )
                    }
                    Button(
                        onClick = { onPick(wakeAt.hour, wakeAt.minute) },
                        modifier = Modifier.fillMaxWidth(),
                    ) { Text("${fmt(wakeAt)} 알람 맞추기") }
                }

                if (!picking) {
                    Text(
                        "잠드는 데 약 ${fallAsleep}분 걸린다고 보고(설정에서 바꿀 수 있어요) " +
                            if (cycle != SleepCycle.CYCLE_MINUTES) {
                                "측정 기록으로 추정한 내 주기 ${cycle}분으로 계산했어요. 폰 진동으로 본 대략적인 값이에요."
                            } else {
                                "${SleepCycle.CYCLE_MINUTES}분 주기로 계산했어요. " +
                                    "${SleepCycle.CYCLE_MINUTES}분은 평균값이라 사람마다 다를 수 있어요."
                            },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    TextButton(onClick = onDismiss, modifier = Modifier.align(Alignment.End)) {
                        Text("닫기")
                    }
                }
            }
        }
    }
}

@Composable
private fun QuestionRow(text: String, onChange: () -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(text, style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
        TextButton(onClick = onChange) { Text("시각 바꾸기") }
    }
}

@Composable
private fun OptionCard(
    time: String,
    sleepMinutes: Int,
    cycles: Int,
    recommended: Boolean,
    onClick: (() -> Unit)?,
    note: String? = null,
    dimmed: Boolean = false,
) {
    val hours = sleepMinutes / 60
    val minutes = sleepMinutes % 60
    val duration = if (minutes == 0) "${hours}시간" else "${hours}시간 ${minutes}분"
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .alpha(if (dimmed) 0.5f else 1f)
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier),
        colors = if (recommended) {
            CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer)
        } else {
            CardDefaults.cardColors()
        },
        border = if (recommended) BorderStroke(1.dp, MaterialTheme.colorScheme.primary) else null,
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(time, fontSize = 28.sp, fontWeight = FontWeight.Normal, modifier = Modifier.weight(1f))
            Column(horizontalAlignment = Alignment.End) {
                if (recommended) {
                    Text("추천", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
                }
                Text("$duration · ${cycles}주기", style = MaterialTheme.typography.bodyMedium)
                if (note != null) {
                    Text(note, style = MaterialTheme.typography.bodySmall)
                }
            }
        }
    }
}
