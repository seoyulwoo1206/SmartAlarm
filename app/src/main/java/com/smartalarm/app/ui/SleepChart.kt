package com.smartalarm.app.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.smartalarm.app.sleep.SleepStage
import com.smartalarm.app.ui.theme.AppColors
import java.time.Instant
import java.time.ZoneId
import java.time.ZonedDateTime
import java.time.temporal.ChronoUnit

/**
 * 그래프 색. 앱 테마(미니멀 앰버)에 맞춘 값.
 * 수면 단계는 순서가 있는 값이라 한 가지 색(앰버)의 진하기로 구분했다.
 * (validate_palette.js --mode dark --ordinal --surface #0f0d0b 통과: #8a5a10, #d08a1c, #f6c978)
 */
object SleepChartColors {
    val surface = AppColors.surface
    val inkPrimary = AppColors.textPrimary
    val inkSecondary = AppColors.textSecondary
    val inkMuted = AppColors.textMuted
    val grid = Color(0xFF1F1C19)
    val baseline = AppColors.divider

    // 뒤척임 선은 수면 상태 띠(앰버)와 헷갈리지 않게 따뜻한 회색.
    val movement = Color(0xFFB8AFA3)

    fun stage(stage: SleepStage): Color = when (stage) {
        SleepStage.DEEP -> Color(0xFF8A5A10)
        SleepStage.LIGHT -> Color(0xFFD08A1C)
        SleepStage.AWAKE -> Color(0xFFF6C978)
    }
}

/** 그래프에 그릴 30초 칸 하나. */
data class ChartEpoch(val start: Long, val spikes: Int, val stage: SleepStage)

/**
 * 위: 뒤척임 강도(선 + 옅은 면), 아래: 수면 상태 추정 띠, 맨 아래: 시각 눈금.
 * 누르거나 끌면 그 시각의 값을 위쪽에 보여 준다.
 */
@Composable
fun SleepChart(
    epochs: List<ChartEpoch>,
    startMillis: Long,
    endMillis: Long,
    is24Hour: Boolean,
    modifier: Modifier = Modifier,
) {
    val zone = ZoneId.systemDefault()
    val measurer = rememberTextMeasurer()
    var selected by remember(epochs) { mutableStateOf<Int?>(null) }
    val span = (endMillis - startMillis).coerceAtLeast(60_000L)
    // 아주 큰 한두 번의 움직임 때문에 나머지가 납작해지지 않도록 상위 5% 값을 위쪽 끝으로.
    val yMax = remember(epochs) {
        val sorted = epochs.map { it.spikes }.sorted()
        (sorted.getOrNull((sorted.size * 0.95).toInt().coerceAtMost(sorted.size - 1)) ?: 0).coerceAtLeast(5)
    }

    fun timeLabel(millis: Long): String {
        val t = Instant.ofEpochMilli(millis).atZone(zone)
        return AlarmFormat.time(t.hour, t.minute, is24Hour)
    }

    Column(modifier = modifier) {
        // 선택한 지점의 값(툴팁). 비어 있을 때는 안내 문구.
        val sel = selected?.let { epochs.getOrNull(it) }
        Text(
            text = if (sel == null) {
                "그래프를 누르면 그 시각의 상태를 볼 수 있어요"
            } else {
                "${timeLabel(sel.start)} · ${sel.stage.label} · 뒤척임 ${sel.spikes}"
            },
            color = if (sel == null) SleepChartColors.inkMuted else SleepChartColors.inkPrimary,
            fontSize = 14.sp,
            modifier = Modifier.padding(bottom = 8.dp),
        )

        Canvas(
            modifier = Modifier
                .fillMaxWidth()
                .height(220.dp)
                .semantics { contentDescription = "밤새 뒤척임과 수면 상태 추정 그래프" }
                .pointerInput(epochs) {
                    fun pick(x: Float) {
                        if (epochs.isEmpty()) return
                        val t = startMillis + (x / size.width * span).toLong()
                        selected = epochs.indices.minByOrNull { kotlin.math.abs(epochs[it].start - t) }
                    }
                    detectTapGestures { pick(it.x) }
                }
                .pointerInput(epochs) {
                    detectDragGestures(onDragEnd = {}) { change, _ ->
                        if (epochs.isEmpty()) return@detectDragGestures
                        val t = startMillis + (change.position.x / size.width * span).toLong()
                        selected = epochs.indices.minByOrNull { kotlin.math.abs(epochs[it].start - t) }
                    }
                },
        ) {
            val axisH = 24.dp.toPx()
            val bandH = 28.dp.toPx()
            val gap = 8.dp.toPx()
            val plotH = size.height - axisH - bandH - gap
            val w = size.width
            fun x(t: Long) = ((t - startMillis).toFloat() / span) * w
            fun y(v: Int) = plotH - (v.coerceAtMost(yMax).toFloat() / yMax) * plotH

            // 가로 보조선(반, 끝)과 바닥선
            drawLine(SleepChartColors.grid, Offset(0f, 0f), Offset(w, 0f), 1f)
            drawLine(SleepChartColors.grid, Offset(0f, plotH / 2), Offset(w, plotH / 2), 1f)
            drawLine(SleepChartColors.baseline, Offset(0f, plotH), Offset(w, plotH), 1f)

            // 뒤척임: 2px 선 + 10% 면. 긴 밤은 5분씩 묶어 그 구간의 최댓값으로 그려서 선이 빽빽하지 않게.
            if (epochs.isNotEmpty()) {
                val line = Path()
                val area = Path()
                val bucket = if (epochs.size > 120) 10 else 1
                val points = epochs.chunked(bucket).map { group ->
                    ChartEpoch(group.first().start + (group.size - 1) * 15_000L, group.maxOf { it.spikes }, group.first().stage)
                }
                points.forEachIndexed { i, e ->
                    val px = x(e.start + 15_000)
                    val py = y(e.spikes)
                    if (i == 0) {
                        line.moveTo(px, py)
                        area.moveTo(px, plotH)
                        area.lineTo(px, py)
                    } else {
                        line.lineTo(px, py)
                        area.lineTo(px, py)
                    }
                }
                area.lineTo(x(points.last().start + 15_000), plotH)
                area.close()
                drawPath(area, SleepChartColors.movement.copy(alpha = 0.10f))
                drawPath(
                    line,
                    SleepChartColors.movement,
                    style = Stroke(width = 2.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round),
                )
            }

            // 수면 상태 띠: 같은 상태가 이어지는 구간을 한 칸으로, 칸 사이 2px 간격
            val bandTop = plotH + gap
            val surfaceGap = 2.dp.toPx()
            var runStart = 0
            for (i in 1..epochs.size) {
                if (i == epochs.size || epochs[i].stage != epochs[runStart].stage) {
                    val left = x(epochs[runStart].start)
                    val right = x(epochs[i - 1].start + 30_000)
                    val wRun = (right - left - surfaceGap).coerceAtLeast(1f)
                    drawRoundRect(
                        color = SleepChartColors.stage(epochs[runStart].stage),
                        topLeft = Offset(left, bandTop),
                        size = Size(wRun, bandH),
                        cornerRadius = androidx.compose.ui.geometry.CornerRadius(4.dp.toPx()),
                    )
                    runStart = i
                }
            }

            // 시각 눈금: 시작·끝은 항상, 그 사이는 정시마다(길면 2시간마다). 글자가 겹치면 건너뛴다.
            val labelStyle = TextStyle(color = SleepChartColors.inkMuted, fontSize = 11.sp)
            val labelY = size.height - measurer.measure("0", labelStyle).size.height
            val startLabel = measurer.measure(timeLabel(startMillis), labelStyle)
            val endLabel = measurer.measure(timeLabel(endMillis), labelStyle)
            drawText(startLabel, topLeft = Offset(0f, labelY))
            drawText(endLabel, topLeft = Offset(w - endLabel.size.width, labelY))
            val minGap = 8.dp.toPx()
            val start = Instant.ofEpochMilli(startMillis).atZone(zone)
            val stepHours = if (span > 8 * 3_600_000L) 2L else 1L
            var tick: ZonedDateTime = start.truncatedTo(ChronoUnit.HOURS).plusHours(1)
            var lastRight = startLabel.size.width.toFloat()
            while (tick.toInstant().toEpochMilli() < endMillis) {
                val tx = x(tick.toInstant().toEpochMilli())
                drawLine(SleepChartColors.grid, Offset(tx, 0f), Offset(tx, plotH), 1f)
                val label = measurer.measure(AlarmFormat.time(tick.hour, 0, is24Hour), labelStyle)
                val lx = tx - label.size.width / 2
                // 앞 글자나 끝 시각 글자와 붙으면 이 눈금 글자는 건너뛴다(선은 그대로).
                val fits = lx > lastRight + minGap &&
                    lx + label.size.width < w - endLabel.size.width - minGap
                if (fits) {
                    drawText(label, topLeft = Offset(lx, labelY))
                    lastRight = lx + label.size.width
                }
                tick = tick.plusHours(stepHours)
            }

            // 선택 표시: 세로선 + 점(2px 바탕색 테두리)
            selected?.let { epochs.getOrNull(it) }?.let { e ->
                val sx = x(e.start + 15_000)
                drawLine(SleepChartColors.inkSecondary, Offset(sx, 0f), Offset(sx, bandTop + bandH), 1f)
                drawCircle(SleepChartColors.surface, radius = 6.dp.toPx(), center = Offset(sx, y(e.spikes)))
                drawCircle(SleepChartColors.movement, radius = 4.dp.toPx(), center = Offset(sx, y(e.spikes)))
            }
        }

        // 범례: 색만으로 구분하지 않도록 글자와 함께
        Row(
            horizontalArrangement = Arrangement.spacedBy(16.dp),
            modifier = Modifier.padding(top = 12.dp),
        ) {
            SleepStage.entries.forEach { stage ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(
                        Modifier
                            .size(12.dp)
                            .background(SleepChartColors.stage(stage), RoundedCornerShape(3.dp)),
                    )
                    Text(
                        stage.label,
                        color = SleepChartColors.inkSecondary,
                        fontSize = 13.sp,
                        modifier = Modifier.padding(start = 6.dp),
                    )
                }
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    Modifier
                        .size(width = 14.dp, height = 2.dp)
                        .background(SleepChartColors.movement),
                )
                Text(
                    "뒤척임",
                    color = SleepChartColors.inkSecondary,
                    fontSize = 13.sp,
                    modifier = Modifier.padding(start = 6.dp),
                )
            }
        }
    }
}
