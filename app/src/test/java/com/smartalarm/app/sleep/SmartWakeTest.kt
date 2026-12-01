package com.smartalarm.app.sleep

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SmartWakeTest {
    private val target = 7 * 3_600_000L // 7:00 (기준 시각만 맞으면 됨)
    private fun minutesBefore(m: Int) = target - m * 60_000L

    /** 큰 뒤척임 + 작은 뒤척임이 이어지는 5분(보통 기준에서 깨워야 하는 모양). */
    private val restless = listOf(0, 0, 0, 0, 25, 0, 0, 6, 0, 0)

    @Test
    fun `측정 시작 직후 자리 잡는 뒤척임으로는 일찍 깨우지 않는다`() {
        assertFalse(SmartWake.shouldWake(restless, minutesBefore(20), target, 30, trackedMinutes = 1))
        assertTrue(SmartWake.shouldWake(restless, minutesBefore(20), target, 30, trackedMinutes = 25))
    }

    @Test
    fun `뒤척임이 이어지면 깨운다`() {
        assertTrue(SmartWake.shouldWake(restless, minutesBefore(12), target, 30))
        assertTrue(SmartWake.shouldWake(listOf(0, 0, 0, 0, 0, 0, 7, 0, 8, 6), minutesBefore(12), target, 30))
    }

    @Test
    fun `구간 안이라도 조용하면(깊은 잠) 기다린다`() {
        assertFalse(SmartWake.shouldWake(List(10) { 0 }, minutesBefore(12), target, 30))
    }

    @Test
    fun `움찔거림이나 바깥 진동 몇 번은 얕은 잠으로 보지 않는다`() {
        // 예전 기준에서는 1분에 3번만 튀어도 깨웠다.
        assertFalse(SmartWake.shouldWake(listOf(0, 0, 3, 0, 4, 0, 2, 0, 4, 3), minutesBefore(12), target, 30))
    }

    @Test
    fun `돌아눕기 한 번이면 보통 기준에서 깨운다`() {
        // 2026-12-01 전에는 보통 기준이 3점이라 큰 뒤척임 한 번으로는 안 깨워서 거의 늘 정시에 울렸다.
        val once = listOf(0, 0, 0, 0, 0, 0, 0, 30, 0, 0)
        assertTrue(SmartWake.shouldWake(once, minutesBefore(12), target, 30, level = SmartWake.LEVEL_NORMAL))
        assertFalse(SmartWake.shouldWake(once, minutesBefore(12), target, 30, level = SmartWake.LEVEL_RELAXED))
    }

    @Test
    fun `작은 뒤척임 한 번은 예민 기준에서만 깨운다`() {
        val small = listOf(0, 0, 0, 0, 0, 0, 0, 8, 0, 0)
        assertTrue(SmartWake.shouldWake(small, minutesBefore(12), target, 30, level = SmartWake.LEVEL_SENSITIVE))
        assertFalse(SmartWake.shouldWake(small, minutesBefore(12), target, 30, level = SmartWake.LEVEL_NORMAL))
        val twice = listOf(0, 0, 0, 0, 6, 0, 0, 8, 0, 0)
        assertTrue(SmartWake.shouldWake(twice, minutesBefore(12), target, 30, level = SmartWake.LEVEL_NORMAL))
    }

    @Test
    fun `뒤척임이 끝나고 다시 조용해졌으면 기다린다`() {
        val calmedDown = listOf(25, 8, 30, 6, 0, 0, 0, 0, 0, 0)
        assertFalse(SmartWake.shouldWake(calmedDown, minutesBefore(12), target, 30))
    }

    @Test
    fun `기준을 느긋하게 하면 더 많이 움직여야 깨운다`() {
        val once = listOf(0, 0, 0, 0, 25, 0, 0, 0, 0, 0)
        assertFalse(SmartWake.shouldWake(once, minutesBefore(10), target, 30, level = SmartWake.LEVEL_RELAXED))
        assertTrue(SmartWake.shouldWake(restless, minutesBefore(10), target, 30, level = SmartWake.LEVEL_RELAXED))
    }

    @Test
    fun `구간 시작 전에는 뒤척여도 깨우지 않는다`() {
        assertFalse(SmartWake.shouldWake(restless, minutesBefore(31), target, 30))
        assertTrue(SmartWake.shouldWake(restless, minutesBefore(30), target, 30))
    }

    @Test
    fun `기상 시각이 되면 이 판단은 끝 (정해진 알람이 울린다)`() {
        assertFalse(SmartWake.shouldWake(restless, target, target, 30))
    }

    @Test
    fun `스마트 알람이 꺼져 있으면 깨우지 않는다`() {
        assertFalse(SmartWake.shouldWake(restless, minutesBefore(5), target, 0))
    }

    @Test
    fun `점수 계산`() {
        assertEquals(0, SmartWake.points(4))
        assertEquals(1, SmartWake.points(5))
        assertEquals(2, SmartWake.points(20))
        assertEquals(3, SmartWake.recentPoints(restless))
    }
}
