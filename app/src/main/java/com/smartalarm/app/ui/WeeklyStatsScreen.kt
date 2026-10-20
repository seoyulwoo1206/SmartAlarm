package com.smartalarm.app.ui

import android.text.format.DateFormat
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.smartalarm.app.data.SleepRepository
import com.smartalarm.app.sleep.WeekSummary
import com.smartalarm.app.sleep.WeeklyStats
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

private val rangeFormat = DateTimeFormatter.ofPattern("M월 d일", Locale.KOREAN)
private val rowDateFormat = DateTimeFormatter.ofPattern("M/d (E)", Locale.KOREAN)

/** 지난주와의 차이 표시: 늘면 초록 ▲, 줄면 회색 ▼. 색만이 아니라 화살표·글자로도 구분된다. */
private val deltaUp = Color(0xFF0CA30C)

private fun hours(minutes: Int): String {
    val h = minutes / 60
    val m = minutes % 60
    return when {
        h == 0 -> "${m}분"
        m == 0 -> "${h}시간"
        else -> "${h}시간 ${m}분"
    }
}

@Composable
fun WeeklyStatsScreen(repository: SleepRepository, onBack: () -> Unit) {
    val zone = ZoneId.systemDefault()
    val is24 = DateFormat.is24HourFormat(LocalContext.current)
    val today = LocalDate.now(zone)
    val thisWeek = WeeklyStats.weekStartOf(today)
    var weekStart by remember { mutableStateOf(thisWeek) }
    var showTable by remember { mutableStateOf(false) }

    // 이번 주와 지난주를 함께 불러 와서 변화량을 계산한다.
    val weeks by produceState<Pair<WeekSummary, WeekSummary>?>(null, weekStart) {
        fun load(start: LocalDate) = start.atStartOfDay(zone).toInstant().toEpochMilli() to
            start.plusDays(7).atStartOfDay(zone).toInstant().toEpochMilli()
        val (from, to) = load(weekStart)
        val (pFrom, pTo) = load(weekStart.minusDays(7))
        val current = WeeklyStats.summarize(repository.reportsEndedBetween(from, to), weekStart, zone)
        val previous = WeeklyStats.summarize(repository.reportsEndedBetween(pFrom, pTo), weekStart.minusDays(7), zone)
        value = current to previous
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
                    Text("주간 통계", style = MaterialTheme.typography.headlineSmall)
                }
            }
            item {
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                    TextButton(onClick = { weekStart = weekStart.minusDays(7) }) { Text("◀ 지난주") }
                    Text(
                        "${weekStart.format(rangeFormat)} ~ ${weekStart.plusDays(6).format(rangeFormat)}",
                        style = MaterialTheme.typography.titleMedium,
                        modifier = Modifier.weight(1f),
                        textAlign = TextAlign.Center,
                    )
                    TextButton(
                        onClick = { weekStart = weekStart.plusDays(7) },
                        enabled = weekStart < thisWeek,
                    ) { Text("다음 주 ▶") }
                }
            }

            val pair = weeks
            if (pair == null) return@LazyColumn
            val (week, prev) = pair

            if (week.nights == 0) {
                item {
                    Text(
                        "이 주에는 수면 기록이 없어요.",
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(top = 24.dp),
                    )
                }
                return@LazyColumn
            }

            item {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        WeekTile(
                            "평균 수면 시간",
                            week.avgAsleepMinutes?.let { hours(it) } ?: "-",
                            delta(week.avgAsleepMinutes, prev.avgAsleepMinutes) { hours(it) },
                            Modifier.weight(1f),
                        )
                        WeekTile(
                            "평균 수면의 질",
                            week.avgScore?.let { "${it}점" } ?: "-",
                            delta(week.avgScore, prev.avgScore) { "${it}점" },
                            Modifier.weight(1f),
                        )
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        WeekTile("평균 취침", week.avgBedtime.fmt(is24), null, Modifier.weight(1f))
                        WeekTile("평균 기상", week.avgWakeTime.fmt(is24), null, Modifier.weight(1f))
                    }
                }
            }
            item {
                ChartCard("요일별 수면 시간") {
                    val max = maxOf(9 * 60, week.days.maxOf { it.asleepMinutes ?: 0 })
                    WeekBarChart(
                        days = week.days,
                        value = { it.asleepMinutes },
                        maxValue = max,
                        gridValues = listOf(0, 240, 480),
                        format = { if (it % 60 == 0) "${it / 60}h" else hours(it) },
                        description = "요일별 수면 시간 막대그래프",
                        today = today,
                    )
                }
            }
            item {
                ChartCard("요일별 수면의 질") {
                    WeekBarChart(
                        days = week.days,
                        value = { it.score },
                        maxValue = 100,
                        gridValues = listOf(0, 50, 100),
                        format = { "$it" },
                        description = "요일별 수면의 질 점수 막대그래프",
                        today = today,
                    )
                }
            }
            item {
                Text(
                    "일어난 날을 기준으로 모았어요. 점수와 수면 시간은 폰의 움직임으로 추정한 값이에요. " +
                        "점수는 3시간 이상 측정한 날만 계산돼요.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            item {
                TextButton(onClick = { showTable = !showTable }) {
                    Text(if (showTable) "표 접기" else "표로 보기")
                }
            }
            if (showTable) {
                item {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Row {
                            listOf("날짜", "수면 시간", "수면의 질").forEach {
                                Text(it, modifier = Modifier.weight(1f), style = MaterialTheme.typography.labelMedium)
                            }
                        }
                        week.days.forEach { d ->
                            Row {
                                Text(d.date.format(rowDateFormat), modifier = Modifier.weight(1f))
                                Text(d.asleepMinutes?.let { hours(it) } ?: "-", modifier = Modifier.weight(1f))
                                Text(d.score?.let { "${it}점" } ?: "-", modifier = Modifier.weight(1f))
                            }
                        }
                    }
                }
            }
        }
    }
}

private fun LocalTime?.fmt(is24: Boolean) = this?.let { AlarmFormat.time(it.hour, it.minute, is24) } ?: "-"

private data class Delta(val text: String, val up: Boolean)

private fun delta(now: Int?, before: Int?, format: (Int) -> String): Delta? {
    if (now == null || before == null || now == before) return null
    val diff = now - before
    return Delta("지난주보다 ${format(kotlin.math.abs(diff))} ${if (diff > 0) "▲" else "▼"}", diff > 0)
}

@Composable
private fun WeekTile(label: String, value: String, delta: Delta?, modifier: Modifier = Modifier) {
    Card(modifier = modifier.heightIn(min = 96.dp)) {
        Column(modifier = Modifier.padding(12.dp)) {
            Text(label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(value, fontSize = 22.sp, fontWeight = FontWeight.SemiBold)
            if (delta != null) {
                Text(
                    delta.text,
                    style = MaterialTheme.typography.bodySmall,
                    color = if (delta.up) deltaUp else MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
private fun ChartCard(title: String, content: @Composable () -> Unit) {
    Card(colors = CardDefaults.cardColors(containerColor = SleepChartColors.surface)) {
        Column(modifier = Modifier.padding(16.dp)) {
            Text(title, style = MaterialTheme.typography.titleMedium, color = SleepChartColors.inkPrimary)
            Column(modifier = Modifier.padding(top = 8.dp)) { content() }
        }
    }
}
