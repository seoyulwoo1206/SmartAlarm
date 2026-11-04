package com.smartalarm.app.sleep

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime

class WeeklyStatsTest {
    @Test
    fun `늦잠이 섞여도 평균 기상 시각이 새벽으로 튀지 않는다`() {
        val times = List(4) { LocalTime.of(7, 0) } + LocalTime.of(12, 30)
        assertEquals(LocalTime.of(8, 6), WeeklyStats.averageClockTime(times, pivotHour = 18))
    }

    private val zone = ZoneId.of("Asia/Seoul")
    private val monday = LocalDate.of(2026, 10, 19)

    private fun millis(date: LocalDate, h: Int, m: Int) = ZonedDateTime.of(date.atTime(h, m), zone).toInstant().toEpochMilli()

    private fun report(bed: Pair<LocalDate, LocalTime>, wake: Pair<LocalDate, LocalTime>, asleep: Int, score: Int?) =
        NightReport(
            millis(bed.first, bed.second.hour, bed.second.minute),
            millis(wake.first, wake.second.hour, wake.second.minute),
            inBedMinutes = asleep + 15, fallAsleepMinutes = 15, asleepMinutes = asleep,
            awakenings = 0, deepPercent = 30, score = score, parts = emptyList(),
        )

    @Test
    fun `주의 시작은 월요일`() {
        assertEquals(monday, WeeklyStats.weekStartOf(LocalDate.of(2026, 10, 25))) // 일요일
        assertEquals(monday, WeeklyStats.weekStartOf(monday))
    }

    @Test
    fun `일어난 날 기준으로 요일에 넣는다`() {
        // 일요일(18일) 23시에 자서 월요일(19일) 7시에 일어남 → 월요일
        val r = report(LocalDate.of(2026, 10, 18) to LocalTime.of(23, 0), monday to LocalTime.of(7, 0), 465, 80)
        val week = WeeklyStats.summarize(listOf(r), monday, zone)
        assertEquals(465, week.days[0].asleepMinutes)
        assertNull(week.days[1].asleepMinutes)
        assertEquals(1, week.nights)
    }

    @Test
    fun `평균 - 기록 있는 날만`() {
        val reports = listOf(
            report(LocalDate.of(2026, 10, 18) to LocalTime.of(23, 0), monday to LocalTime.of(7, 0), 420, 70),
            report(monday to LocalTime.of(23, 30), monday.plusDays(1) to LocalTime.of(7, 0), 360, 90),
        )
        val week = WeeklyStats.summarize(reports, monday, zone)
        assertEquals(390, week.avgAsleepMinutes)
        assertEquals(80, week.avgScore)
        assertEquals(LocalTime.of(23, 15), week.avgBedtime)
        assertEquals(LocalTime.of(7, 0), week.avgWakeTime)
    }

    @Test
    fun `자정을 넘나드는 취침 시각 평균`() {
        assertEquals(LocalTime.MIDNIGHT, WeeklyStats.averageClockTime(listOf(LocalTime.of(23, 0), LocalTime.of(1, 0))))
    }

    @Test
    fun `하루에 두 번 자면 시간은 더하고 점수는 긴 쪽`() {
        val reports = listOf(
            report(LocalDate.of(2026, 10, 18) to LocalTime.of(23, 0), monday to LocalTime.of(6, 0), 400, 75),
            report(monday to LocalTime.of(13, 0), monday to LocalTime.of(13, 40), 30, null),
        )
        val week = WeeklyStats.summarize(reports, monday, zone)
        assertEquals(430, week.days[0].asleepMinutes)
        assertEquals(75, week.days[0].score)
    }
}
