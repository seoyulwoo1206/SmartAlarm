package com.smartalarm.app.ui

import android.text.format.DateFormat
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.smartalarm.app.data.MovementEpoch
import com.smartalarm.app.data.SleepRepository
import com.smartalarm.app.data.SleepSession
import com.smartalarm.app.sleep.SleepStage
import com.smartalarm.app.sleep.SleepStages
import com.smartalarm.app.tracking.SleepTrackingService
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

private val dateFormat = DateTimeFormatter.ofPattern("M월 d일 (E)", Locale.KOREAN)

private fun duration(minutes: Int): String {
    val h = minutes / 60
    val m = minutes % 60
    return when {
        h == 0 -> "${m}분"
        m == 0 -> "${h}시간"
        else -> "${h}시간 ${m}분"
    }
}

/** 알람 목록 위에 보이는 "수면 측정 시작/끝내기" 카드. */
@Composable
fun SleepTrackingCard(onOpenHistory: () -> Unit) {
    val context = LocalContext.current
    val tracking by SleepTrackingService.state.collectAsState()
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(tracking) {
        while (tracking != null) {
            now = System.currentTimeMillis()
            delay(30_000)
        }
    }
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            val info = tracking
            if (info == null) {
                Text("수면 측정", style = MaterialTheme.typography.titleMedium)
                Text(
                    "자기 전에 시작하고 폰을 베개 옆 매트리스 위에 두세요. 소리는 녹음하지 않아요.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(onClick = { SleepTrackingService.start(context) }) { Text("수면 측정 시작") }
                    OutlinedButton(onClick = onOpenHistory) { Text("수면 기록") }
                }
            } else {
                val minutes = ((now - info.startedAt) / 60_000).toInt()
                Text("수면 측정 중 · ${duration(minutes)}", style = MaterialTheme.typography.titleMedium)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(onClick = { SleepTrackingService.stop(context) }) { Text("측정 끝내기") }
                    OutlinedButton(onClick = onOpenHistory) { Text("수면 기록") }
                }
            }
        }
    }
}

/** 지난 수면 기록 목록. */
@Composable
fun SleepHistoryScreen(repository: SleepRepository, onOpen: (Long) -> Unit, onBack: () -> Unit) {
    val sessionsFlow = remember(repository) { repository.observeSessions() }
    val sessions by sessionsFlow.collectAsState(initial = null)
    val tracking by SleepTrackingService.state.collectAsState()
    LaunchedEffect(Unit) {
        // 측정 중이 아닌데 끝 시각이 없는 기록(앱이 강제 종료된 경우)을 정리한다.
        if (SleepTrackingService.state.value == null) repository.closeOrphanedSessions()
    }
    Scaffold { padding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    TextButton(onClick = onBack) { Text("← 알람") }
                    Text("수면 기록", style = MaterialTheme.typography.headlineSmall)
                }
            }
            val list = sessions
            if (list != null && list.isEmpty()) {
                item {
                    Text(
                        "아직 기록이 없어요. 자기 전에 \"수면 측정 시작\"을 눌러 주세요.",
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(top = 32.dp),
                    )
                }
            }
            items(list.orEmpty(), key = { it.id }) { s ->
                SessionRow(s, isTracking = tracking?.sessionId == s.id, onClick = { onOpen(s.id) })
            }
        }
    }
}

@Composable
private fun SessionRow(session: SleepSession, isTracking: Boolean, onClick: () -> Unit) {
    val is24 = DateFormat.is24HourFormat(LocalContext.current)
    val zone = ZoneId.systemDefault()
    val start = Instant.ofEpochMilli(session.startedAt).atZone(zone)
    val end = session.endedAt?.let { Instant.ofEpochMilli(it).atZone(zone) }
    Card(modifier = Modifier
        .fillMaxWidth()
        .clickable(onClick = onClick)) {
        Column(modifier = Modifier.padding(16.dp)) {
            Text(start.format(dateFormat), style = MaterialTheme.typography.titleMedium)
            Text(
                buildString {
                    append(AlarmFormat.time(start.hour, start.minute, is24))
                    append(" ~ ")
                    if (end == null || isTracking) {
                        append("측정 중")
                    } else {
                        append(AlarmFormat.time(end.hour, end.minute, is24))
                        append(" · ")
                        append(duration(((session.endedAt - session.startedAt) / 60_000).toInt()))
                    }
                },
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

/** 하룻밤 상세: 요약 숫자, 그래프, 시간대별 표. */
@Composable
fun SleepNightScreen(repository: SleepRepository, sessionId: Long, onBack: () -> Unit) {
    val is24 = DateFormat.is24HourFormat(LocalContext.current)
    val scope = rememberCoroutineScope()
    var session by remember { mutableStateOf<SleepSession?>(null) }
    LaunchedEffect(sessionId) { session = repository.session(sessionId) }
    val epochsFlow = remember(sessionId) { repository.observeEpochs(sessionId) }
    val epochs by epochsFlow.collectAsState(initial = emptyList())
    var showTable by remember { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf(false) }

    val spikes = epochs.map { it.spikeCount }
    val stages = remember(epochs) { SleepStages.estimate(spikes) }
    val summary = remember(epochs) { SleepStages.summarize(spikes) }
    val chartEpochs = remember(epochs, stages) {
        epochs.mapIndexed { i, e -> ChartEpoch(e.start, e.spikeCount, stages[i]) }
    }

    Scaffold { padding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            item {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    TextButton(onClick = onBack) { Text("← 기록") }
                    Text(
                        session?.let { Instant.ofEpochMilli(it.startedAt).atZone(ZoneId.systemDefault()).format(dateFormat) }
                            .orEmpty(),
                        style = MaterialTheme.typography.headlineSmall,
                    )
                }
            }
            if (epochs.isEmpty()) {
                item {
                    Text(
                        "아직 기록된 데이터가 없어요. 30초마다 저장돼요.",
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            } else {
                item {
                    // 30초 칸 수가 아니라 실제 시작·끝 시각으로 계산해야 목록 화면과 같은 값이 나온다.
                    val measured = session?.let { s ->
                        (((s.endedAt ?: System.currentTimeMillis()) - s.startedAt) / 60_000).toInt()
                    } ?: summary.totalMinutes
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        StatTile("측정 시간", duration(measured), Modifier.weight(1f))
                        StatTile("깊은 잠(추정)", "${summary.deepPercent}%", Modifier.weight(1f))
                        StatTile("뒤척임", "${summary.movementEvents}번", Modifier.weight(1f))
                    }
                }
                item {
                    Card(colors = CardDefaults.cardColors(containerColor = SleepChartColors.surface)) {
                        SleepChart(
                            epochs = chartEpochs,
                            startMillis = epochs.first().start,
                            endMillis = epochs.last().start + 30_000,
                            is24Hour = is24,
                            modifier = Modifier.padding(16.dp),
                        )
                    }
                }
                item {
                    Text(
                        "폰의 움직임으로 추정한 결과예요. 병원의 수면 검사처럼 뇌파를 재는 것이 아니라서 " +
                            "실제 수면 단계와 다를 수 있어요. 5분 넘게 거의 움직이지 않은 구간을 \"깊은 잠\"으로 보았어요.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                item {
                    TextButton(onClick = { showTable = !showTable }) {
                        Text(if (showTable) "시간대별 표 접기" else "시간대별 표 보기")
                    }
                }
                if (showTable) {
                    item { HourlyTable(epochs, stages, is24) }
                }
            }
            item {
                TextButton(onClick = { confirmDelete = true }) {
                    Text("이 기록 삭제", color = MaterialTheme.colorScheme.error)
                }
            }
        }
    }

    if (confirmDelete) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text("기록을 삭제할까요?") },
            text = { Text("삭제하면 되돌릴 수 없어요.") },
            confirmButton = {
                TextButton(onClick = {
                    confirmDelete = false
                    scope.launch {
                        repository.delete(sessionId)
                        onBack()
                    }
                }) { Text("삭제", color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text("취소") } },
        )
    }
}

@Composable
private fun StatTile(label: String, value: String, modifier: Modifier = Modifier) {
    Card(modifier = modifier.heightIn(min = 88.dp)) {
        Column(modifier = Modifier.padding(12.dp)) {
            Text(label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(value, fontSize = 20.sp, fontWeight = FontWeight.SemiBold)
        }
    }
}

/** 그래프를 보기 어려운 경우를 위한 표: 한 시간마다 뒤척임과 상태별 시간. */
@Composable
private fun HourlyTable(epochs: List<MovementEpoch>, stages: List<SleepStage>, is24: Boolean) {
    val zone = ZoneId.systemDefault()
    val rows = epochs.indices.groupBy {
        Instant.ofEpochMilli(epochs[it].start).atZone(zone).withMinute(0).withSecond(0).withNano(0)
    }
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row {
            listOf("시각", "뒤척임", "깊은", "얕은", "깸").forEach {
                Text(it, modifier = Modifier.weight(1f), style = MaterialTheme.typography.labelMedium)
            }
        }
        rows.forEach { (hour, idx) ->
            fun mins(s: SleepStage) = "${idx.count { stages[it] == s } / 2}분"
            Row {
                Text(AlarmFormat.time(hour.hour, 0, is24), modifier = Modifier.weight(1f))
                Text("${idx.sumOf { epochs[it].spikeCount }}", modifier = Modifier.weight(1f))
                Text(mins(SleepStage.DEEP), modifier = Modifier.weight(1f))
                Text(mins(SleepStage.LIGHT), modifier = Modifier.weight(1f))
                Text(mins(SleepStage.AWAKE), modifier = Modifier.weight(1f))
            }
        }
    }
}
