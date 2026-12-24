package com.smartalarm.app.ui

import android.text.format.DateFormat
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import com.smartalarm.app.data.DataExport
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import androidx.compose.foundation.BorderStroke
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
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.smartalarm.app.data.AlarmRepository
import com.smartalarm.app.data.MovementEpoch
import com.smartalarm.app.data.SmartWakeEvent
import com.smartalarm.app.sleep.Awakening
import com.smartalarm.app.sleep.PostAlarm
import com.smartalarm.app.sleep.PostAlarmOutcome
import com.smartalarm.app.sleep.PostAlarmReport
import com.smartalarm.app.sleep.SmartWake
import com.smartalarm.app.sleep.SmartWakeOutcome
import com.smartalarm.app.sleep.SmartWakeReport
import com.smartalarm.app.data.SettingsRepository
import com.smartalarm.app.sleep.CycleEstimate
import com.smartalarm.app.sleep.CycleEstimator
import com.smartalarm.app.data.SleepRepository
import com.smartalarm.app.data.SleepSession
import com.smartalarm.app.sleep.NightReport
import com.smartalarm.app.sleep.SleepQuality
import com.smartalarm.app.sleep.SleepStage
import com.smartalarm.app.sleep.SleepStages
import com.smartalarm.app.sleep.Mood
import com.smartalarm.app.tracking.SleepTrackingService
import com.smartalarm.app.ui.theme.AppColors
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
    // 스마트 알람이 지금 무엇을 기다리는지: 가장 가까운 스마트 알람의 기상 구간.
    val is24 = DateFormat.is24HourFormat(context)
    val alarmRepository = remember(context) { AlarmRepository(context) }
    val alarms by remember(alarmRepository) { alarmRepository.observeAll() }.collectAsState(initial = emptyList())
    val smart by produceState<Pair<Long, Int>?>(null, alarms, now) {
        value = alarmRepository.smartTargets().minByOrNull { it.second }?.let { (alarm, target) -> target to alarm.smartWindowMinutes }
    }
    // 미니멀 디자인: 카드 없이 버튼 한 줄 + 짧은 안내.
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        val info = tracking
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (info == null) {
                OutlinedButton(
                    onClick = { SleepTrackingService.start(context) },
                    border = BorderStroke(1.dp, AppColors.accent),
                    colors = ButtonDefaults.outlinedButtonColors(contentColor = AppColors.accent),
                ) { Text("수면 측정 시작") }
            } else {
                Button(onClick = { SleepTrackingService.stop(context) }) { Text("측정 끝내기") }
            }
            TextButton(onClick = onOpenHistory) { Text("수면 기록", color = AppColors.textSecondary) }
        }
        val offAt = info?.alarmOffAt
        Text(
            text = if (info == null) {
                "자기 전에 시작하고 폰을 베개 옆 매트리스 위에 두세요. 소리는 녹음하지 않아요."
            } else if (offAt != null) {
                // 알람을 끈 뒤: 잠 측정은 끝났고 다시 잠들지 않는지만 잠깐 더 본다.
                val left = (PostAlarm.WATCH_MINUTES - (now - offAt) / 60_000).toInt().coerceAtLeast(1)
                "일어났는지 확인 중 · ${left}분 남음. 알람을 끈 뒤 다시 잠들지 않는지 살펴요(폰을 쓰면 바로 끝나요)."
            } else {
                "수면 측정 중 · ${duration(((now - info.startedAt) / 60_000).toInt())}"
            },
            fontSize = 15.sp,
            color = if (info == null) AppColors.textMuted else AppColors.accent,
        )
        if (offAt == null) {
            smartStatus(smart, tracking = info != null, trackingStartedAt = info?.startedAt ?: 0L, now = now, is24 = is24)?.let {
                Text(it, fontSize = 15.sp, color = AppColors.textSecondary)
            }
        }
    }
}

/**
 * 측정 카드 아래 한 줄: 스마트 알람이 언제 살피는지. 스마트 알람을 켠 알람이 없으면 null.
 * @param smart 가장 가까운 스마트 알람의 (기상 시각, 기상 구간 분).
 */
internal fun smartStatus(smart: Pair<Long, Int>?, tracking: Boolean, trackingStartedAt: Long, now: Long, is24: Boolean): String? {
    val (target, window) = smart ?: return null
    val from = target - window * 60_000L
    fun clock(millis: Long) = Instant.ofEpochMilli(millis).atZone(ZoneId.systemDefault()).let { AlarmFormat.time(it.hour, it.minute, is24) }
    val range = "${clock(from)}~${clock(target)}"
    return when {
        !tracking -> "스마트 알람($range)은 수면 측정을 켜야 일찍 깨워요."
        now >= target -> null
        // 측정 시작 직후 20분은 자리 잡는 시간이라 일찍 깨우지 않는다.
        target - trackingStartedAt < (SmartWake.MIN_TRACKED_MINUTES + 1) * 60_000L ->
            "스마트 알람: 측정을 시작한 지 얼마 안 돼서 ${clock(target)} 정시에 울려요."
        now >= from && now < trackingStartedAt + SmartWake.MIN_TRACKED_MINUTES * 60_000L ->
            "스마트 알람: ${clock(trackingStartedAt + SmartWake.MIN_TRACKED_MINUTES * 60_000L)}부터 살펴요" +
                "(측정 시작 후 ${SmartWake.MIN_TRACKED_MINUTES}분). ${clock(target)} 전에 뒤척이면 일찍 깨워요."
        now >= from -> "스마트 알람 살피는 중 · ${clock(target)} 전에 뒤척이면 일찍 깨워요."
        else -> "스마트 알람 대기 중 · $range 사이에 뒤척이면 일찍 깨워요."
    }
}

/** 지난 수면 기록 목록. */
@Composable
fun SleepHistoryScreen(
    repository: SleepRepository,
    onOpen: (Long) -> Unit,
    onOpenWeekly: () -> Unit,
    onBack: () -> Unit,
) {
    val sessionsFlow = remember(repository) { repository.observeSessions() }
    val sessions by sessionsFlow.collectAsState(initial = null)
    val tracking by SleepTrackingService.state.collectAsState()
    LaunchedEffect(Unit) {
        // 측정 중이 아닌데 끝 시각이 없는 기록(앱이 강제 종료된 경우)을 정리한다.
        if (SleepTrackingService.state.value == null) repository.closeOrphanedSessions()
    }
    val context = LocalContext.current
    // 기록 목록이 바뀔 때마다(측정 끝, 삭제) 내 수면 주기를 다시 추정하고 설정에도 저장한다.
    val cycle by produceState<CycleEstimate?>(null, sessions?.size) {
        value = runCatching { repository.refreshPersonalCycle(SettingsRepository(context)) }.getOrNull()
    }
    val scope = rememberCoroutineScope()
    var exportMessage by remember { mutableStateOf<String?>(null) }
    // 기록 내보내기: 저장할 곳(다운로드 폴더 등)을 고르게 하고 zip으로 쓴다.
    val exporter = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/zip")) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        exportMessage = "내보내는 중…"
        scope.launch {
            exportMessage = runCatching { withContext(Dispatchers.IO) { DataExport.write(context, uri) } }
                .fold({ n -> "밤 ${n}개 기록을 저장했어요." }, { e -> "저장하지 못했어요: ${e.message}" })
        }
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
                    Text("수면 기록", style = MaterialTheme.typography.headlineSmall, modifier = Modifier.weight(1f))
                    OutlinedButton(onClick = onOpenWeekly) { Text("주간 통계") }
                }
            }
            item { CycleLine(cycle) }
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
                val score by produceState<Int?>(null, s.id, s.endedAt) { value = repository.report(s)?.score }
                SessionRow(s, score, isTracking = tracking?.sessionId == s.id && tracking?.alarmOffAt == null, onClick = { onOpen(s.id) })
            }
            if (!list.isNullOrEmpty()) {
                item {
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp), modifier = Modifier.padding(top = 8.dp)) {
                        OutlinedButton(onClick = { exporter.launch(DataExport.fileName()) }) { Text("기록 내보내기") }
                        Text(
                            exportMessage ?: "밤마다의 움직임 기록을 파일 하나(zip)로 저장해요. " +
                                "컴퓨터로 옮겨서 스마트 알람 기준을 맞추는 데 써요. 인터넷으로 보내지 않아요.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }
    }
}

/** 측정 기록으로 추정한 내 수면 주기 한 줄. */
@Composable
private fun CycleLine(estimate: CycleEstimate?) {
    if (estimate == null) return
    val minutes = estimate.minutes
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        if (minutes != null) {
            Text("내 수면 주기 약 ${minutes}분", style = MaterialTheme.typography.titleMedium)
            Text(
                "최근 ${estimate.nightsUsed}밤의 뒤척임 간격으로 추정했어요(평균은 90분). 폰 진동으로 본 대략적인 값이에요. " +
                    "설정에서 \"내 수면 주기로 추천\"을 켜면 기상 시각 추천에 써요.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        } else {
            Text(
                "4시간 넘게 측정한 밤이 ${CycleEstimator.MIN_NIGHTS}개 이상 모이면 내 수면 주기를 추정해요 " +
                    "(지금 쓸 수 있는 밤 ${estimate.nightsUsed}개).",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun SessionRow(session: SleepSession, score: Int?, isTracking: Boolean, onClick: () -> Unit) {
    val is24 = DateFormat.is24HourFormat(LocalContext.current)
    val zone = ZoneId.systemDefault()
    val start = Instant.ofEpochMilli(session.startedAt).atZone(zone)
    val end = session.endedAt?.let { Instant.ofEpochMilli(it).atZone(zone) }
    Card(modifier = Modifier
        .fillMaxWidth()
        .clickable(onClick = onClick)) {
        Row(modifier = Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(modifier = Modifier.weight(1f)) {
            // 주간 통계와 같은 기준: 일어난 날(측정 중이면 시작한 날).
            Text((end ?: start).format(dateFormat), style = MaterialTheme.typography.titleMedium)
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
                        Mood.of(session.mood)?.let { append(" · ${it.label}") }
                    }
                },
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        if (score != null) {
            Column(horizontalAlignment = Alignment.End) {
                Text("$score", fontSize = 28.sp, fontWeight = FontWeight.SemiBold)
                Text("수면의 질", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        }
    }
}

/** 수면의 질 점수와 항목별 점수. 왜 이 점수인지 보이도록 항목을 모두 펼쳐 둔다. */
@Composable
private fun QualityCard(report: NightReport) {
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            val score = report.score
            if (score == null) {
                Text("수면의 질", style = MaterialTheme.typography.titleMedium)
                Text(
                    when {
                        report.barelyMoved -> "폰이 침대에 있었는지 확인해 주세요. 밤새 움직임이 거의 없어서 점수를 내지 않았어요."
                        report.neverAsleep -> "잠든 시각을 찾지 못했어요. 15분 동안 조용한 때가 없어서 점수를 내지 않았어요."
                        else -> "${SleepQuality.MIN_SCORED_MINUTES / 60}시간 이상 측정해야 점수를 낼 수 있어요."
                    },
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                return@Column
            }
            Row(verticalAlignment = Alignment.Bottom) {
                Text("$score", fontSize = 56.sp, fontWeight = FontWeight.SemiBold)
                Text(
                    " / 100  수면의 질 (추정)",
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(bottom = 10.dp),
                )
            }
            report.parts.forEach { part ->
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Row {
                        Text(part.label, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
                        Text("${part.points} / ${part.max}", style = MaterialTheme.typography.bodyMedium)
                    }
                    // 미터: 채운 부분과 빈 부분을 같은 파랑의 진하기로(dataviz 미터 규칙)
                    LinearProgressIndicator(
                        progress = { part.points / part.max.toFloat() },
                        color = SleepChartColors.stage(SleepStage.LIGHT),
                        trackColor = SleepChartColors.stage(SleepStage.DEEP).copy(alpha = 0.45f),
                        drawStopIndicator = {},
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Text(part.detail, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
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
    val allEpochs by epochsFlow.collectAsState(initial = emptyList())
    // 알람을 끈 뒤 더 측정한 칸(끝 시각 뒤)은 잠이 아니라 "다시 잠들었는지 확인"용이라 그래프·분석에서 뺀다.
    val epochs = remember(allEpochs, session) {
        val end = session?.endedAt
        if (end == null) allEpochs else allEpochs.filter { it.start < end }
    }
    val postAlarm by produceState<PostAlarmReport?>(null, session, allEpochs.size) {
        value = session?.let { repository.postAlarm(it) }
    }
    var showTable by remember { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf(false) }
    // 이 밤에 스마트 알람이 한 일(일찍 깨움 / 정시 + 이유). 알람이 울리면서 기록이 생기므로 칸이 늘 때 다시 읽는다.
    val smartWake by produceState<Pair<SmartWakeEvent, SmartWakeReport>?>(null, session, epochs.size) {
        value = session?.let { repository.smartWake(it) }
    }

    // 주변 진동을 빼고, 잠들기 전 시간을 나누고, 부드러운 깊이 곡선을 만든다.
    val analysis = remember(epochs) { SleepStages.analyze(epochs.map { it.toNightEpoch() }) }
    val stages = analysis.stages
    val summary = remember(analysis) { SleepStages.summarize(analysis) }
    val chartEpochs = remember(analysis) {
        epochs.mapIndexed { i, e ->
            ChartEpoch(e.start, analysis.ownSpikes[i], stages[i], analysis.depth[i], external = e.spikeCount - analysis.ownSpikes[i])
        }
    }
    val report = remember(analysis, session) {
        val s = session
        val end = s?.endedAt
        if (s == null || end == null || epochs.isEmpty()) null else SleepQuality.analyze(s.startedAt, end, analysis)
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
                        session?.let {
                            Instant.ofEpochMilli(it.endedAt ?: it.startedAt).atZone(ZoneId.systemDefault()).format(dateFormat)
                        }.orEmpty(),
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
                        StatTile("측정 시간", duration(measured), Modifier.weight(1.25f))
                        StatTile("조용한 시간", "${summary.deepPercent}%", Modifier.weight(1f))
                        StatTile("뒤척임", "${summary.movementEvents}번", Modifier.weight(0.8f))
                    }
                }
                if (report != null) {
                    item { QualityCard(report) }
                }
                session?.takeIf { it.endedAt != null }?.let { s ->
                    item {
                        MoodCard(Mood.of(s.mood)) { mood ->
                            scope.launch {
                                repository.setMood(s.id, mood)
                                session = repository.session(s.id)
                            }
                        }
                    }
                }
                smartWake?.let { (event, result) ->
                    item { SmartWakeCard(event, result, is24) }
                }
                postAlarm?.let { result ->
                    item { PostAlarmCard(result) }
                }
                if (analysis.onsetIndex != null) {
                    item { AwakeningsCard(epochs, analysis.awakenings, is24) }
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
                            "실제 수면 단계와 다를 수 있어요. 뒤척임이 뜸하고 오래 조용한 구간을 \"조용한 시간\"으로, " +
                            "처음으로 15분 동안 폰을 쓰지 않고 조용해진 때를 잠든 시각으로 보았어요. " +
                            "폰이 기울지 않은 흔들림(옆 침대 진동 등)은 내 뒤척임에서 뺐어요.",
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
                    item { HourlyTable(epochs, analysis.ownSpikes, stages, is24) }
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

/** 스마트 알람이 이 밤에 한 일: 몇 분 일찍 깨웠는지, 정시에 울렸다면 왜 일찍 못 깨웠는지. */
@Composable
private fun SmartWakeCard(event: SmartWakeEvent, result: SmartWakeReport, is24: Boolean) {
    fun clock(millis: Long) = Instant.ofEpochMilli(millis).atZone(ZoneId.systemDefault()).let { AlarmFormat.time(it.hour, it.minute, is24) }
    val early = result.outcome == SmartWakeOutcome.EARLY
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text("스마트 알람", style = MaterialTheme.typography.titleMedium)
            Text(
                if (early) {
                    "${clock(event.at)}에 깨웠어요 · ${clock(event.targetAt)}보다 ${result.minutesEarly}분 일찍"
                } else {
                    "${clock(event.targetAt)} 정시에 울렸어요"
                },
                fontSize = 17.sp,
                fontWeight = FontWeight.SemiBold,
                color = if (early) AppColors.accent else MaterialTheme.colorScheme.onSurface,
            )
            Text(
                "기상 구간 ${clock(event.targetAt - event.windowMinutes * 60_000L)}~${clock(event.targetAt)} · ${result.detail}",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

/** 알람을 끈 뒤 다시 잠들었는지(추정). */
@Composable
private fun PostAlarmCard(result: PostAlarmReport) {
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text("알람을 끈 뒤", style = MaterialTheme.typography.titleMedium)
            Text(
                result.outcome.headline,
                fontSize = 17.sp,
                fontWeight = FontWeight.SemiBold,
                color = if (result.outcome == PostAlarmOutcome.BACK_ASLEEP) AppColors.accent else MaterialTheme.colorScheme.onSurface,
            )
            Text(result.detail, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

/** 밤중에 깼다가 다시 잠든 것, 아침에 알람보다 먼저 깬 것(추정). */
@Composable
private fun AwakeningsCard(epochs: List<MovementEpoch>, awakenings: List<Awakening>, is24: Boolean) {
    fun clock(millis: Long) = Instant.ofEpochMilli(millis).atZone(ZoneId.systemDefault()).let { AlarmFormat.time(it.hour, it.minute, is24) }
    // 칸 번호 → 시각. 중간에 기록이 빈 곳이 있어도 맞도록 칸의 실제 시각을 쓴다.
    fun startOf(a: Awakening) = epochs[a.fromIndex].start
    fun endOf(a: Awakening) = epochs[a.toIndex - 1].start + 30_000L
    fun minutes(a: Awakening) = ((endOf(a) - startOf(a)) / 60_000).toInt().coerceAtLeast(1)
    val night = awakenings.filter { !it.untilEnd && it.toIndex <= epochs.size }
    val morning = awakenings.lastOrNull { it.untilEnd && it.toIndex <= epochs.size }
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text("밤중에 깬 것(추정)", style = MaterialTheme.typography.titleMedium)
            if (night.isEmpty()) {
                Text("깼다가 다시 잠든 흔적이 없어요.", color = MaterialTheme.colorScheme.onSurfaceVariant)
            } else {
                Text(
                    "${night.size}번 깼다가 다시 잠들었어요 · 깨어 있던 시간 ${duration(night.sumOf { minutes(it) })}",
                    fontSize = 17.sp,
                    fontWeight = FontWeight.SemiBold,
                )
                night.forEach { a ->
                    Text(
                        "${clock(startOf(a))}에 깸 → ${minutes(a)}분 뒤 다시 잠듦" + if (a.usedPhone) " · 폰 사용" else "",
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            morning?.let { a ->
                Text(
                    "아침: ${clock(startOf(a))}쯤 깨서 측정이 끝날 때까지 ${minutes(a)}분 깨어 있었어요" +
                        if (a.usedPhone) " · 폰 사용" else "",
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Text(
                "크게 오래 움직였거나 폰을 쓴 때를 깬 것으로 봤어요. 2분보다 짧게 깬 것은 잡지 못할 수 있어요.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

/** 아침 기분. 알림에서 답하지 못했으면 여기서 고를 수 있다. */
@Composable
private fun MoodCard(mood: Mood?, onPick: (Mood) -> Unit) {
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("일어났을 때 기분", style = MaterialTheme.typography.titleMedium)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                // 셋이 똑같은 폭으로. 여백을 줄여야 좁은 화면에서 "피곤함"이 두 줄로 나뉘지 않는다.
                val padding = PaddingValues(horizontal = 8.dp, vertical = 12.dp)
                Mood.entries.forEach { m ->
                    if (m == mood) {
                        Button(onClick = { onPick(m) }, modifier = Modifier.weight(1f), contentPadding = padding) { Text(m.label) }
                    } else {
                        OutlinedButton(onClick = { onPick(m) }, modifier = Modifier.weight(1f), contentPadding = padding) { Text(m.label) }
                    }
                }
            }
            Text(
                "기분 기록이 쌓이면 스마트 알람이 정말 개운하게 깨웠는지 확인하는 데 써요.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun StatTile(label: String, value: String, modifier: Modifier = Modifier) {
    Card(modifier = modifier.heightIn(min = 88.dp)) {
        Column(modifier = Modifier.padding(12.dp)) {
            Text(label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(value, fontSize = 19.sp, fontWeight = FontWeight.SemiBold, maxLines = 2)
        }
    }
}

/** 그래프를 보기 어려운 경우를 위한 표: 한 시간마다 뒤척임과 상태별 시간. */
@Composable
private fun HourlyTable(epochs: List<MovementEpoch>, own: List<Int>, stages: List<SleepStage>, is24: Boolean) {
    val zone = ZoneId.systemDefault()
    val rows = epochs.indices.groupBy {
        Instant.ofEpochMilli(epochs[it].start).atZone(zone).withMinute(0).withSecond(0).withNano(0)
    }
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row {
            listOf("시각", "뒤척임", "조용", "뒤척", "깸").forEach {
                Text(it, modifier = Modifier.weight(1f), style = MaterialTheme.typography.labelMedium)
            }
        }
        rows.forEach { (hour, idx) ->
            fun mins(s: SleepStage) = "${idx.count { stages[it] == s } / 2}분"
            Row {
                Text(AlarmFormat.time(hour.hour, 0, is24), modifier = Modifier.weight(1f))
                Text("${idx.sumOf { own[it] }}", modifier = Modifier.weight(1f))
                Text(mins(SleepStage.DEEP), modifier = Modifier.weight(1f))
                Text(mins(SleepStage.LIGHT), modifier = Modifier.weight(1f))
                Text(mins(SleepStage.AWAKE), modifier = Modifier.weight(1f))
            }
        }
    }
}
