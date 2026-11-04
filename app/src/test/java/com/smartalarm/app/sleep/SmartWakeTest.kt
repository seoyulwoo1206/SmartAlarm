package com.smartalarm.app.sleep

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SmartWakeTest {
    @Test
    fun `측정 시작 직후 자리 잡는 뒤척임으로는 일찍 깨우지 않는다`() {
        val target = 7 * 60 * 60_000L
        val now = target - 20 * 60_000L
        assertFalse(SmartWake.shouldWake(listOf(5, 5), now, target, 30, trackedMinutes = 1))
        assertTrue(SmartWake.shouldWake(listOf(5, 5), now, target, 30, trackedMinutes = 25))
    }

    private val target = 7 * 3_600_000L // 7:00 (기준 시각만 맞으면 됨)
    private fun minutesBefore(m: Int) = target - m * 60_000L

    @Test
    fun `구간 안에서 뒤척이면 깨운다`() {
        assertTrue(SmartWake.shouldWake(listOf(0, 0, 1, 4), minutesBefore(12), target, 30))
    }

    @Test
    fun `구간 안이라도 조용하면(깊은 잠) 기다린다`() {
        assertFalse(SmartWake.shouldWake(listOf(0, 0, 0, 0), minutesBefore(12), target, 30))
    }

    @Test
    fun `한두 번 미세한 움직임은 얕은 잠으로 보지 않는다`() {
        assertFalse(SmartWake.shouldWake(listOf(0, 5, 0, 2), minutesBefore(12), target, 30))
    }

    @Test
    fun `구간 시작 전에는 뒤척여도 깨우지 않는다`() {
        assertFalse(SmartWake.shouldWake(listOf(10, 10), minutesBefore(31), target, 30))
        assertTrue(SmartWake.shouldWake(listOf(10, 10), minutesBefore(30), target, 30))
    }

    @Test
    fun `기상 시각이 되면 이 판단은 끝 (정해진 알람이 울린다)`() {
        assertFalse(SmartWake.shouldWake(listOf(10, 10), target, target, 30))
    }

    @Test
    fun `기준을 느긋하게 하면 더 크게 움직여야 깨운다`() {
        val spikes = listOf(0, 0, 2, 3)
        assertTrue(SmartWake.shouldWake(spikes, minutesBefore(10), target, 30, minSpikes = 3))
        assertFalse(SmartWake.shouldWake(spikes, minutesBefore(10), target, 30, minSpikes = 6))
    }

    @Test
    fun `스마트 알람이 꺼져 있으면 깨우지 않는다`() {
        assertFalse(SmartWake.shouldWake(listOf(10, 10), minutesBefore(5), target, 0))
    }
}
