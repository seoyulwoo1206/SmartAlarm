package com.smartalarm.app.ui

import android.text.format.DateFormat
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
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
import com.smartalarm.app.data.AppSettings
import com.smartalarm.app.data.SettingsRepository
import com.smartalarm.app.sleep.SleepCycle
import com.smartalarm.app.ui.theme.AppColors
import kotlinx.coroutines.delay
import java.time.ZonedDateTime

private data class NapOption(val minutes: Int, val title: String, val description: String)

/** 낮잠 길이 고르기. 고르면 그 시간 뒤에 한 번 울리는 알람이 바로 맞춰진다. */
@Composable
fun NapDialog(onPick: (minutes: Int) -> Unit, onDismiss: () -> Unit) {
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
    val fallAsleep = settingsFlow.collectAsState(AppSettings()).value.fallAsleepMinutes
    val cycle = fallAsleep + SleepCycle.CYCLE_MINUTES
    val options = listOf(
        NapOption(20, "20분", "짧은 낮잠 · 깊은 잠에 빠지기 전에 깨워요"),
        NapOption(30, "30분", "조금 더 · 일어날 때 살짝 멍할 수 있어요"),
        NapOption(cycle, AlarmFormat.duration(cycle), "한 주기 · 잠드는 ${fallAsleep}분 + ${SleepCycle.CYCLE_MINUTES}분"),
    )

    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(
            shape = MaterialTheme.shapes.extraLarge,
            color = MaterialTheme.colorScheme.surfaceContainerHigh,
            modifier = Modifier.padding(16.dp),
        ) {
            Column(modifier = Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text("낮잠", style = MaterialTheme.typography.headlineSmall)
                options.forEach { option ->
                    val wakeAt = now.plusMinutes(option.minutes.toLong())
                    Card(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { onPick(option.minutes) },
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(option.title, fontSize = 26.sp, fontWeight = FontWeight.Light)
                                Text(option.description, fontSize = 13.sp, color = AppColors.textSecondary)
                            }
                            Text(
                                AlarmFormat.time(wakeAt.hour, wakeAt.minute, is24Hour),
                                fontSize = 15.sp,
                                color = AppColors.accent,
                            )
                        }
                    }
                }
                TextButton(onClick = onDismiss, modifier = Modifier.align(Alignment.End)) { Text("닫기") }
            }
        }
    }
}
