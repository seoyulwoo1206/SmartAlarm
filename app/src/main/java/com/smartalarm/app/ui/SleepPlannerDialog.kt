package com.smartalarm.app.ui

import android.text.format.DateFormat
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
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
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TimePicker
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.smartalarm.app.sleep.SleepCycle
import com.smartalarm.app.sleep.WakeOption
import java.time.LocalTime
import java.time.ZonedDateTime

/**
 * 잠자리에 드는 시각을 기준으로 90분 주기에 맞춘 기상 시각을 추천한다.
 * 하나를 고르면 [onPick]으로 시·분을 넘긴다(알람 편집 창에서 최종 저장).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SleepPlannerDialog(onPick: (hour: Int, minute: Int) -> Unit, onDismiss: () -> Unit) {
    val is24Hour = DateFormat.is24HourFormat(LocalContext.current)
    val now = remember { ZonedDateTime.now() }
    var pickingBedtime by remember { mutableStateOf(false) }
    val bedtimeState = rememberTimePickerState(now.hour, now.minute, is24Hour)
    // null이면 "지금 잔다", 아니면 사용자가 고른 잠자리 시각.
    var customBedtime by remember { mutableStateOf<LocalTime?>(null) }

    val bedtime = customBedtime?.let { SleepCycle.resolveBedtime(it, now) } ?: now
    val options = SleepCycle.wakeOptions(bedtime)

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Surface(
            shape = MaterialTheme.shapes.extraLarge,
            modifier = Modifier.padding(16.dp),
        ) {
            Column(
                modifier = Modifier
                    .verticalScroll(rememberScrollState())
                    .padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Text("언제 일어날까요?", style = MaterialTheme.typography.headlineSmall)

                if (pickingBedtime) {
                    Text("잠자리에 드는 시각", style = MaterialTheme.typography.titleSmall)
                    TimePicker(
                        state = bedtimeState,
                        modifier = Modifier.align(Alignment.CenterHorizontally),
                    )
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                        TextButton(onClick = { pickingBedtime = false }) { Text("취소") }
                        TextButton(
                            onClick = {
                                customBedtime = LocalTime.of(bedtimeState.hour, bedtimeState.minute)
                                pickingBedtime = false
                            },
                        ) { Text("확인") }
                    }
                } else {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            text = if (customBedtime == null) {
                                "지금(${AlarmFormat.time(now.hour, now.minute, is24Hour)}) 잠자리에 들면"
                            } else {
                                "${AlarmFormat.time(bedtime.hour, bedtime.minute, is24Hour)}에 잠자리에 들면"
                            },
                            style = MaterialTheme.typography.titleMedium,
                            modifier = Modifier.weight(1f),
                        )
                        TextButton(onClick = { pickingBedtime = true }) { Text("시각 바꾸기") }
                    }

                    options.forEach { option ->
                        WakeOptionCard(option, is24Hour, onClick = {
                            onPick(option.wakeAt.hour, option.wakeAt.minute)
                        })
                    }

                    Text(
                        "잠드는 데 약 ${SleepCycle.FALL_ASLEEP_MINUTES}분 걸린다고 보고, " +
                            "${SleepCycle.CYCLE_MINUTES}분 주기가 끝나는 시각을 골랐어요. " +
                            "${SleepCycle.CYCLE_MINUTES}분은 평균값이라 사람마다 다를 수 있어요.",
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
private fun WakeOptionCard(option: WakeOption, is24Hour: Boolean, onClick: () -> Unit) {
    val hours = option.sleepMinutes / 60
    val minutes = option.sleepMinutes % 60
    val duration = if (minutes == 0) "${hours}시간" else "${hours}시간 ${minutes}분"
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick),
        colors = if (option.isRecommended) {
            CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer)
        } else {
            CardDefaults.cardColors()
        },
        border = if (option.isRecommended) BorderStroke(1.dp, MaterialTheme.colorScheme.primary) else null,
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                AlarmFormat.time(option.wakeAt.hour, option.wakeAt.minute, is24Hour),
                fontSize = 28.sp,
                fontWeight = FontWeight.Light,
                modifier = Modifier.weight(1f),
            )
            Column(horizontalAlignment = Alignment.End) {
                if (option.isRecommended) {
                    Text(
                        "추천",
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.primary,
                    )
                }
                Text(
                    "$duration · ${option.cycles}주기",
                    style = MaterialTheme.typography.bodyMedium,
                )
            }
        }
    }
}
