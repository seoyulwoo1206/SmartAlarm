package com.smartalarm.app.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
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
 * 그래프 색. 앱 테마(노을 자주)에 맞춘 값.
 * 수면 단계는 순서가 있는 값이라 한 가지 색(앰버)의 진하기로 구분했다.
 * 가장 어두운 단계도 잘 보이도록 그래프 바탕은 앱 바탕보다 어둡게 둔다(#8a5a10 대비 3.1).
 */
object SleepChartColors {
    val surface = Color(0xFF181020)
    val inkPrimary = AppColors.textPrimary
    val inkSecondary = AppColors.textSecondary
    val inkMuted = AppColors.textMuted
    val grid = Color(0xFF2A2030)
    val baseline = AppColors.divider

    // 뒤척임 선은 수면 상태 띠(앰버)와 헷갈리지 않게 따뜻한 회색.
    val movement = Color(0xFFB8AFA3)
    /** 주변 진동으로 보고 뺀 흔들림(아주 옅게). */
    val external = Color(0xFF4A4050)
    /** 잠의 깊이 곡선. */
    val curve = Color(0xFFF6C978)

    fun stage(stage: SleepStage): Color = when (stage) {
        SleepStage.DEEP -> Color(0xFF8A5A10)
        SleepStage.LIGHT -> Color(0xFFD08A1C)
        SleepStage.AWAKE -> Color(0xFFF6C978)
    }
}

/**
 * 그래프에 그릴 30초 칸 하나.
 * @param spikes 내 뒤척임(주변 진동을 뺀 값), @param external 주변 진동으로 보고 뺀 흔들림,
 * @param depth 잠의 깊이 0(깸)~1(깊은 잠), 부드럽게 다듬은 값.
 */
data class ChartEpoch(
    val start: Long,
    val spikes: Int,
    val stage: SleepStage,
    val depth: Float = 0.5f,
    val external: Int = 0,
)

/**
 * 위: 잠의 깊이 곡선(위가 깸, 아래가 깊은 잠) + 바닥의 뒤척임 눈금, 아래: 수면 상태 추정 띠, 맨 아래: 시각 눈금.
 * 누르거나 끌면 그 시각의 값을 위쪽에 보여 준다. 측정이 끊긴 구간은 잇지 않는다.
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
    // 뒤척임 눈금 높이: 아주 큰 한두 번 때문에 나머지가 납작해지지 않게 상위 5% 값을 최대로.
    val tickMax = remember(epochs) {
        val sorted = epochs.map { it.spikes }.filter { it > 0 }.sorted()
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
                "${timeLabel(sel.start)} · ${sel.stage.label} · 뒤척임 ${sel.spikes}" +
                    if (sel.external > 0) " · 주변 진동 ${sel.external}" else ""
            },
            color = if (sel == null) SleepChartColors.inkMuted else SleepChartColors.inkPrimary,
            fontSize = 16.sp,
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
            val curveTop = 6.dp.toPx()
            val tickH = 18.dp.toPx()
            val curveBottom = plotH - tickH - 4.dp.toPx()
            fun yDepth(d: Float) = curveTop + d.coerceIn(0f, 1f) * (curveBottom - curveTop)

            // 가로 보조선(깸, 가운데, 깊은 잠)과 바닥선
            drawLine(SleepChartColors.grid, Offset(0f, curveTop), Offset(w, curveTop), 1f)
            drawLine(SleepChartColors.grid, Offset(0f, (curveTop + curveBottom) / 2), Offset(w, (curveTop + curveBottom) / 2), 1f)
            drawLine(SleepChartColors.grid, Offset(0f, curveBottom), Offset(w, curveBottom), 1f)
            drawLine(SleepChartColors.baseline, Offset(0f, plotH), Offset(w, plotH), 1f)

            // 잠의 깊이 곡선: 측정이 끊기지 않은 구간마다 부드러운 곡선(캣멀-롬 → 베지에)으로 잇는다.
            if (epochs.isNotEmpty()) {
                val segments = mutableListOf<MutableList<Offset>>()
                // 점이 너무 빽빽하면 곡선이 거칠어 보이므로 약 3px마다 하나로 묶는다(이미 부드럽게 다듬은 값이라 평균).
                val pxPerEpoch = w * 30_000f / span
                val group = (3f / pxPerEpoch).toInt().coerceAtLeast(1)
                var prevStart = Long.MIN_VALUE
                var bucket = mutableListOf<ChartEpoch>()
                fun flush() {
                    if (bucket.isEmpty()) return
                    val mid = bucket[bucket.size / 2].start + 15_000
                    segments.last().add(Offset(x(mid), yDepth(bucket.map { it.depth }.average().toFloat())))
                    bucket = mutableListOf()
                }
                epochs.forEach { e ->
                    if (segments.isEmpty() || e.start - prevStart > GAP_MILLIS) {
                        flush()
                        segments.add(mutableListOf())
                    }
                    bucket.add(e)
                    if (bucket.size >= group) flush()
                    prevStart = e.start
                }
                flush()
                segments.filter { it.isNotEmpty() }.forEach { pts ->
                    val line = smoothPath(pts)
                    val area = smoothPath(pts).apply {
                        lineTo(pts.last().x, curveBottom)
                        lineTo(pts.first().x, curveBottom)
                        close()
                    }
                    drawPath(area, SleepChartColors.curve.copy(alpha = 0.12f))
                    drawPath(
                        line,
                        SleepChartColors.curve,
                        style = Stroke(width = 2.5.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round),
                    )
                }
                // 바닥의 뒤척임 눈금: 내 뒤척임은 진하게, 주변 진동으로 뺀 흔들림은 아주 옅게.
                val tickW = (pxPerEpoch * 0.8f).coerceIn(1f, 3.dp.toPx())
                epochs.forEach { e ->
                    val cx = x(e.start + 15_000)
                    if (e.external > 0 && e.spikes == 0) {
                        val h = (kotlin.math.ln(1f + e.external) / kotlin.math.ln(1f + tickMax)).coerceIn(0.15f, 1f) * tickH * 0.5f
                        drawLine(SleepChartColors.external, Offset(cx, plotH), Offset(cx, plotH - h), tickW)
                    }
                    if (e.spikes > 0) {
                        val h = (kotlin.math.ln(1f + e.spikes) / kotlin.math.ln(1f + tickMax)).coerceIn(0.15f, 1f) * tickH
                        drawLine(SleepChartColors.movement, Offset(cx, plotH), Offset(cx, plotH - h), tickW)
                    }
                }
            }

            // 수면 상태 띠: 같은 상태가 이어지는 구간을 한 칸으로, 칸 사이 2px 간격
            val bandTop = plotH + gap
            val surfaceGap = 2.dp.toPx()
            var runStart = 0
            for (i in 1..epochs.size) {
                if (i == epochs.size || epochs[i].stage != epochs[runStart].stage || epochs[i].start - epochs[i - 1].start > GAP_MILLIS) {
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
            val labelStyle = TextStyle(color = SleepChartColors.inkMuted, fontSize = 13.sp)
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
                drawCircle(SleepChartColors.surface, radius = 6.dp.toPx(), center = Offset(sx, yDepth(e.depth)))
                drawCircle(SleepChartColors.curve, radius = 4.dp.toPx(), center = Offset(sx, yDepth(e.depth)))
            }
        }

        Text(
            "곡선이 위로 갈수록 깨어 있고, 아래로 갈수록 오래 조용했어요. 바닥의 짧은 선은 뒤척임이에요.",
            color = SleepChartColors.inkMuted,
            fontSize = 14.sp,
            modifier = Modifier.padding(top = 8.dp),
        )
        // 범례: 색만으로 구분하지 않도록 글자와 함께. 좁은 화면에서는 다음 줄로 넘긴다.
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(16.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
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
                        fontSize = 15.sp,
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
                    "내 뒤척임",
                    color = SleepChartColors.inkSecondary,
                    fontSize = 15.sp,
                    modifier = Modifier.padding(start = 6.dp),
                )
            }
        }
    }
}

/** 이보다 오래 칸이 비면 측정이 끊긴 것으로 보고 곡선을 잇지 않는다. */
private const val GAP_MILLIS = 90_000L

/** 점들을 지나가는 부드러운 곡선(캣멀-롬 스플라인을 베지에로). 위아래로 튀어나가지 않게 조금 느슨하게. */
private fun smoothPath(pts: List<Offset>): Path {
    val path = Path()
    path.moveTo(pts[0].x, pts[0].y)
    if (pts.size == 1) {
        path.lineTo(pts[0].x + 1f, pts[0].y)
        return path
    }
    val k = 1f / 6f
    for (i in 0 until pts.size - 1) {
        val p0 = pts[maxOf(i - 1, 0)]
        val p1 = pts[i]
        val p2 = pts[i + 1]
        val p3 = pts[minOf(i + 2, pts.size - 1)]
        val c1 = Offset(p1.x + (p2.x - p0.x) * k, p1.y + (p2.y - p0.y) * k)
        val c2 = Offset(p2.x - (p3.x - p1.x) * k, p2.y - (p3.y - p1.y) * k)
        path.cubicTo(c1.x, c1.y, c2.x, c2.y, p2.x, p2.y)
    }
    return path
}
