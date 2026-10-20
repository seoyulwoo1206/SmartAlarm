package com.smartalarm.app.sleep

import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.temporal.TemporalAdjusters
import kotlin.math.roundToInt

// 안드로이드 API에 의존하지 않는 순수 Kotlin 로직. (나중에 iOS와 공유할 수 있게)

/** 하루 요약. 기록이 없는 날은 값이 null. */
data class DayStat(val date: LocalDate, val asleepMinutes: Int?, val score: Int?)

data class WeekSummary(
    val weekStart: LocalDate,
    val days: List<DayStat>,
    val avgAsleepMinutes: Int?,
    val avgScore: Int?,
    val avgBedtime: LocalTime?,
    val avgWakeTime: LocalTime?,
    val nights: Int,
)

/**
 * 주간 통계. 수면은 "일어난 날"에 기록한다(일요일 밤에 자서 월요일 아침에 일어나면 월요일).
 * 하루에 여러 번 측정했으면 잔 시간은 더하고, 점수·취침/기상 시각은 가장 길게 잔 기록을 쓴다.
 */
object WeeklyStats {
    fun weekStartOf(date: LocalDate): LocalDate = date.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))

    fun summarize(reports: List<NightReport>, weekStart: LocalDate, zone: ZoneId): WeekSummary {
        val byDay = reports.groupBy { Instant.ofEpochMilli(it.endMillis).atZone(zone).toLocalDate() }
        val days = (0L until 7L).map { offset ->
            val date = weekStart.plusDays(offset)
            val list = byDay[date].orEmpty()
            val main = list.maxByOrNull { it.asleepMinutes }
            DayStat(date, list.takeIf { it.isNotEmpty() }?.sumOf { it.asleepMinutes }, main?.score)
        }
        val mains = days.mapNotNull { d -> byDay[d.date]?.maxByOrNull { it.asleepMinutes } }
        val asleep = days.mapNotNull { it.asleepMinutes }
        val scores = days.mapNotNull { it.score }
        return WeekSummary(
            weekStart = weekStart,
            days = days,
            avgAsleepMinutes = asleep.takeIf { it.isNotEmpty() }?.average()?.roundToInt(),
            avgScore = scores.takeIf { it.isNotEmpty() }?.average()?.roundToInt(),
            avgBedtime = averageClockTime(mains.map { Instant.ofEpochMilli(it.startMillis).atZone(zone).toLocalTime() }),
            avgWakeTime = averageClockTime(mains.map { Instant.ofEpochMilli(it.endMillis).atZone(zone).toLocalTime() }),
            nights = asleep.size,
        )
    }

    /**
     * 시각의 평균. 23:00과 01:00의 평균이 12:00이 아니라 00:00이 되도록,
     * 정오를 기준(0)으로 바꿔서 평균을 낸 뒤 되돌린다. (취침·기상 모두 정오를 넘나들지 않는다고 본다)
     */
    fun averageClockTime(times: List<LocalTime>): LocalTime? {
        if (times.isEmpty()) return null
        val fromNoon = times.map { t -> (t.toSecondOfDay() / 60 - 12 * 60 + 24 * 60) % (24 * 60) }
        val avg = fromNoon.average().roundToInt()
        return LocalTime.of(12, 0).plusMinutes(avg.toLong())
    }
}
