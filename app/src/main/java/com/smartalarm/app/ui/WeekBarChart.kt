package com.smartalarm.app.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.smartalarm.app.sleep.DayStat
import com.smartalarm.app.sleep.SleepStage
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale

private val dayLabelFormat = DateTimeFormatter.ofPattern("E", Locale.KOREAN)
private val tooltipDateFormat = DateTimeFormatter.ofPattern("M/d (E)", Locale.KOREAN)

/**
 * 월~일 7칸 막대그래프(한 가지 값). 막대를 누르면 위쪽에 그날 값을 보여 준다.
 * 막대: 최대 24dp 굵기, 위쪽만 4dp 둥글게, 바닥선에서 시작(dataviz 막대 규칙).
 */
@Composable
fun WeekBarChart(
    days: List<DayStat>,
    value: (DayStat) -> Int?,
    maxValue: Int,
    gridValues: List<Int>,
    format: (Int) -> String,
    description: String,
    today: LocalDate,
    modifier: Modifier = Modifier,
) {
    val measurer = rememberTextMeasurer()
    var selected by remember(days) { mutableStateOf<Int?>(null) }

    Column(modifier = modifier) {
        val sel = selected?.let { days.getOrNull(it) }
        Text(
            text = when {
                sel == null -> "막대를 누르면 그날 값을 볼 수 있어요"
                value(sel) == null -> "${sel.date.format(tooltipDateFormat)} · 기록 없음"
                else -> "${sel.date.format(tooltipDateFormat)} · ${format(value(sel)!!)}"
            },
            color = if (sel == null) SleepChartColors.inkMuted else SleepChartColors.inkPrimary,
            fontSize = 16.sp,
            modifier = Modifier.padding(bottom = 8.dp),
        )
        Canvas(
            modifier = Modifier
                .fillMaxWidth()
                .height(180.dp)
                .semantics { contentDescription = description }
                .pointerInput(days) {
                    detectTapGestures { pos ->
                        val axisW = 36.dp.toPx()
                        val slot = (size.width - axisW) / 7f
                        val i = ((pos.x - axisW) / slot).toInt()
                        selected = if (i in 0..6) i else null
                    }
                },
        ) {
            val axisW = 36.dp.toPx()
            val labelH = 22.dp.toPx()
            val plotTop = 8.dp.toPx()
            val plotBottom = size.height - labelH
            val plotH = plotBottom - plotTop
            val slot = (size.width - axisW) / 7f
            val barW = minOf(24.dp.toPx(), slot * 0.5f)
            val radius = 4.dp.toPx()
            val axisStyle = TextStyle(color = SleepChartColors.inkMuted, fontSize = 13.sp)
            fun y(v: Int) = plotBottom - (v.coerceAtMost(maxValue).toFloat() / maxValue) * plotH

            // 가로 보조선 + 왼쪽 눈금
            gridValues.forEach { g ->
                val gy = y(g)
                drawLine(SleepChartColors.grid, Offset(axisW, gy), Offset(size.width, gy), 1f)
                val label = measurer.measure(format(g), axisStyle)
                drawText(label, topLeft = Offset(0f, gy - label.size.height / 2))
            }
            drawLine(SleepChartColors.baseline, Offset(axisW, plotBottom), Offset(size.width, plotBottom), 1f)

            days.forEachIndexed { i, day ->
                val cx = axisW + slot * i + slot / 2
                val v = value(day)
                if (v != null && v > 0) {
                    val top = y(v)
                    val path = Path().apply {
                        addRoundRect(
                            RoundRect(
                                left = cx - barW / 2, top = top, right = cx + barW / 2, bottom = plotBottom,
                                topLeftCornerRadius = CornerRadius(radius),
                                topRightCornerRadius = CornerRadius(radius),
                                bottomLeftCornerRadius = CornerRadius.Zero,
                                bottomRightCornerRadius = CornerRadius.Zero,
                            ),
                        )
                    }
                    val dim = selected != null && selected != i
                    drawPath(path, SleepChartColors.stage(SleepStage.LIGHT).copy(alpha = if (dim) 0.45f else 1f))
                }
                val isToday = day.date == today
                val dayLabel = measurer.measure(
                    day.date.format(dayLabelFormat),
                    TextStyle(
                        color = if (isToday) SleepChartColors.inkPrimary else SleepChartColors.inkMuted,
                        fontSize = 14.sp,
                    ),
                )
                drawText(dayLabel, topLeft = Offset(cx - dayLabel.size.width / 2, size.height - dayLabel.size.height))
            }
        }
    }
}
