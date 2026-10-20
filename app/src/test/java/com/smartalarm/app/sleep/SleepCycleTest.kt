package com.smartalarm.app.sleep

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime

class SleepCycleTest {
    private val seoul = ZoneId.of("Asia/Seoul")

    private fun at(day: Int, hour: Int, minute: Int, second: Int = 0) =
        ZonedDateTime.of(2026, 10, day, hour, minute, second, 0, seoul)

    @Test
    fun `밤 11시에 누우면 3~6주기 기상 시각`() {
        val options = SleepCycle.wakeOptions(at(20, 23, 0))
        assertEquals(
            listOf(at(21, 3, 45), at(21, 5, 15), at(21, 6, 45), at(21, 8, 15)),
            options.map { it.wakeAt },
        )
        assertEquals(listOf(3, 4, 5, 6), options.map { it.cycles })
        assertEquals(listOf(270, 360, 450, 540), options.map { it.sleepMinutes })
    }

    @Test
    fun `5주기가 추천`() {
        val recommended = SleepCycle.wakeOptions(at(20, 23, 0)).single { it.isRecommended }
        assertEquals(5, recommended.cycles)
    }

    @Test
    fun `초는 버리고 분 단위로 계산`() {
        val options = SleepCycle.wakeOptions(at(20, 23, 0, 59))
        assertTrue(options.all { it.wakeAt.second == 0 })
        assertEquals(at(21, 3, 45), options.first().wakeAt)
    }

    @Test
    fun `잠드는 시간을 바꿀 수 있다`() {
        val options = SleepCycle.wakeOptions(at(20, 23, 0), fallAsleepMinutes = 30)
        assertEquals(at(21, 4, 0), options.first().wakeAt)
    }

    @Test
    fun `7시에 일어나려면 - 일찍 자는 순서로 취침 시각`() {
        val options = SleepCycle.bedtimeOptions(at(21, 7, 0))
        assertEquals(
            listOf(at(20, 21, 45), at(20, 23, 15), at(21, 0, 45), at(21, 2, 15)),
            options.map { it.bedtime },
        )
        assertEquals(listOf(6, 5, 4, 3), options.map { it.cycles })
        assertEquals(5, options.single { it.isRecommended }.cycles)
    }

    @Test
    fun `기상 시각 - 오늘 이미 지났으면 내일`() {
        assertEquals(at(21, 7, 0), SleepCycle.resolveWakeTime(LocalTime.of(7, 0), at(20, 22, 0)))
        assertEquals(at(21, 7, 0), SleepCycle.resolveWakeTime(LocalTime.of(7, 0), at(21, 1, 0)))
    }

    @Test
    fun `잠자리 시각 - 아직 안 온 시각은 오늘`() {
        assertEquals(at(20, 23, 30), SleepCycle.resolveBedtime(LocalTime.of(23, 30), at(20, 21, 0)))
    }

    @Test
    fun `잠자리 시각 - 자정 넘긴 시각은 내일`() {
        assertEquals(at(21, 0, 30), SleepCycle.resolveBedtime(LocalTime.of(0, 30), at(20, 23, 50)))
    }

    @Test
    fun `잠자리 시각 - 조금 전 시각은 오늘로 본다`() {
        // 이미 누워 있다가 앱을 연 경우: 30분 전에 누웠다고 입력
        assertEquals(at(20, 23, 20), SleepCycle.resolveBedtime(LocalTime.of(23, 20), at(20, 23, 50)))
    }
}
