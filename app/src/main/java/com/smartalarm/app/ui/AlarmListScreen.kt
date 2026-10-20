package com.smartalarm.app.ui

import android.text.format.DateFormat
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.smartalarm.app.R
import com.smartalarm.app.data.Alarm
import com.smartalarm.app.data.AlarmRepository
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.ZoneId

@Composable
fun AlarmListScreen(repository: AlarmRepository, header: @Composable () -> Unit = {}) {
    val context = LocalContext.current
    val is24Hour = DateFormat.is24HourFormat(context)
    val alarmsFlow = remember(repository) { repository.observeAll() }
    val alarms by alarmsFlow.collectAsState(initial = null)
    val scope = rememberCoroutineScope()
    val snackbar = remember { SnackbarHostState() }
    var editing by remember { mutableStateOf<Alarm?>(null) }
    var planning by remember { mutableStateOf(false) }
    val scheduleFailed = stringResource(R.string.schedule_failed)

    // "다음 알람까지 남은 시간"을 1분마다 갱신.
    var nowMillis by remember { mutableLongStateOf(System.currentTimeMillis()) }
    // 알람을 저장·변경한 직후에도 바로 맞는 값이 보이도록 목록이 바뀔 때마다 다시 시작.
    LaunchedEffect(alarms) {
        while (true) {
            nowMillis = System.currentTimeMillis()
            delay(30_000)
        }
    }

    fun announce(triggerAt: Long?) {
        scope.launch {
            snackbar.currentSnackbarData?.dismiss()
            snackbar.showSnackbar(
                if (triggerAt == null) {
                    scheduleFailed
                } else {
                    "${AlarmFormat.remaining(triggerAt, System.currentTimeMillis())}에 울려요"
                },
            )
        }
    }

    Scaffold(
        snackbarHost = { SnackbarHost(snackbar) },
        floatingActionButton = {
            FloatingActionButton(
                onClick = { editing = Alarm(hour = 7, minute = 0) },
                modifier = Modifier.semantics { contentDescription = "알람 추가" },
            ) {
                Text("+", fontSize = 28.sp)
            }
        },
    ) { innerPadding ->
        val list = alarms
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item { header() }
            item { NextAlarmSummary(list.orEmpty(), nowMillis) }
            item {
                OutlinedButton(
                    onClick = { planning = true },
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text("🌙 수면 주기로 기상 시각 정하기")
                }
            }
            if (list != null && list.isEmpty()) {
                item {
                    Text(
                        stringResource(R.string.no_alarms),
                        textAlign = TextAlign.Center,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 48.dp),
                    )
                }
            }
            items(list.orEmpty(), key = { it.id }) { alarm ->
                AlarmRow(
                    alarm = alarm,
                    is24Hour = is24Hour,
                    onClick = { editing = alarm },
                    onToggle = { enabled ->
                        scope.launch {
                            val at = repository.setEnabled(alarm, enabled)
                            if (enabled) announce(at)
                        }
                    },
                )
            }
            // 마지막 알람이 + 버튼에 가리지 않도록 여백.
            item { Box(Modifier.padding(bottom = 72.dp)) }
        }
    }

    if (planning) {
        SleepPlannerDialog(
            onPick = { hour, minute ->
                planning = false
                // 바로 저장하지 않고 편집 창을 열어 반복·이름을 확인한 뒤 저장하게 한다.
                editing = Alarm(hour = hour, minute = minute)
            },
            onDismiss = { planning = false },
        )
    }

    editing?.let { target ->
        AlarmEditDialog(
            initial = target,
            onDismiss = { editing = null },
            onSave = { alarm ->
                editing = null
                scope.launch { announce(repository.save(alarm)) }
            },
            onDelete = if (target.id == 0L) {
                null
            } else {
                {
                    editing = null
                    scope.launch { repository.delete(target) }
                }
            },
        )
    }
}

@Composable
private fun NextAlarmSummary(alarms: List<Alarm>, nowMillis: Long) {
    val now = Instant.ofEpochMilli(nowMillis).atZone(ZoneId.systemDefault())
    val next = alarms.filter { it.enabled }.minOfOrNull { AlarmRepository.triggerTimeOf(it, now) }
    Column(modifier = Modifier.padding(vertical = 16.dp)) {
        Text(
            text = if (next == null) "켜진 알람이 없어요" else "다음 알람",
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        if (next != null) {
            Text(
                text = AlarmFormat.remaining(next, nowMillis),
                style = MaterialTheme.typography.headlineMedium,
            )
        }
    }
}

@Composable
private fun AlarmRow(
    alarm: Alarm,
    is24Hour: Boolean,
    onClick: () -> Unit,
    onToggle: (Boolean) -> Unit,
) {
    val dim = if (alarm.enabled) Color.Unspecified else MaterialTheme.colorScheme.onSurfaceVariant
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick),
        colors = CardDefaults.cardColors(),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 20.dp, vertical = 16.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = AlarmFormat.time(alarm.hour, alarm.minute, is24Hour),
                    fontSize = 40.sp,
                    fontWeight = FontWeight.Light,
                    color = dim,
                )
                val details = buildList {
                    add(AlarmFormat.repeat(alarm.repeatDays))
                    if (alarm.smartWindowMinutes > 0) add("스마트 ${alarm.smartWindowMinutes}분")
                    if (alarm.label.isNotBlank()) add(alarm.label)
                    alarm.snoozedUntil?.takeIf { alarm.enabled && it > System.currentTimeMillis() }?.let {
                        val t = Instant.ofEpochMilli(it).atZone(ZoneId.systemDefault())
                        add("다시 알림 ${AlarmFormat.time(t.hour, t.minute, is24Hour)}")
                    }
                }
                Text(
                    text = details.joinToString(" · "),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Switch(
                checked = alarm.enabled,
                onCheckedChange = onToggle,
                modifier = Modifier.semantics {
                    contentDescription = "${AlarmFormat.time(alarm.hour, alarm.minute, true)} 알람 켜기"
                },
            )
        }
    }
}
