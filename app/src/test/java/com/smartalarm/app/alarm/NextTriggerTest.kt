package com.smartalarm.app.alarm

import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.DayOfWeek
import java.time.ZoneId
import java.time.ZonedDateTime

class NextTriggerTest {
    private val seoul = ZoneId.of("Asia/Seoul")

    // 2026-10-19는 월요일
    private fun at(day: Int, hour: Int, minute: Int, second: Int = 0) =
        ZonedDateTime.of(2026, 10, day, hour, minute, second, 0, seoul)

    @Test
    fun `한 번 알람 - 아직 안 지났으면 오늘`() {
        assertEquals(at(19, 7, 0), nextTriggerTime(7, 0, RepeatDays.NONE, at(19, 6, 30)))
    }

    @Test
    fun `한 번 알람 - 이미 지났으면 내일`() {
        assertEquals(at(20, 7, 0), nextTriggerTime(7, 0, RepeatDays.NONE, at(19, 23, 0)))
    }

    @Test
    fun `정각에 울린 직후 다시 계산하면 다음 날`() {
        assertEquals(at(20, 7, 0), nextTriggerTime(7, 0, RepeatDays.NONE, at(19, 7, 0, 1)))
        assertEquals(at(20, 7, 0), nextTriggerTime(7, 0, RepeatDays.NONE, at(19, 7, 0)))
    }

    @Test
    fun `평일 반복 - 금요일 밤이면 다음 월요일`() {
        assertEquals(at(26, 7, 0), nextTriggerTime(7, 0, RepeatDays.WEEKDAYS, at(23, 22, 0)))
    }

    @Test
    fun `주말 반복 - 월요일이면 토요일`() {
        assertEquals(at(24, 9, 30), nextTriggerTime(9, 30, RepeatDays.WEEKEND, at(19, 10, 0)))
    }

    @Test
    fun `한 요일만 - 그 요일 시각이 지났으면 일주일 뒤`() {
        val mondayOnly = RepeatDays.bit(DayOfWeek.MONDAY)
        assertEquals(at(26, 7, 0), nextTriggerTime(7, 0, mondayOnly, at(19, 8, 0)))
    }

    @Test
    fun `자정 넘어가는 시각`() {
        assertEquals(at(20, 0, 5), nextTriggerTime(0, 5, RepeatDays.EVERY_DAY, at(19, 23, 59)))
    }

    @Test
    fun `요일 토글`() {
        val mask = RepeatDays.toggle(RepeatDays.NONE, DayOfWeek.WEDNESDAY)
        assertEquals(true, RepeatDays.contains(mask, DayOfWeek.WEDNESDAY))
        assertEquals(RepeatDays.NONE, RepeatDays.toggle(mask, DayOfWeek.WEDNESDAY))
    }
}
