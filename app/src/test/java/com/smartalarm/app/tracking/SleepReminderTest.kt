package com.smartalarm.app.tracking

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SleepReminderTest {
    private val hour = 60 * 60_000L
    private val now = 1_000_000_000_000L

    @Test
    fun `알람 10시간 안이고 측정 중이 아니면 알린다`() {
        assertTrue(SleepReminder.shouldRemind(now, now + 8 * hour, tracking = false, remindedFor = 0))
    }

    @Test
    fun `알람이 없거나 10시간보다 멀면 알리지 않는다`() {
        assertFalse(SleepReminder.shouldRemind(now, null, tracking = false, remindedFor = 0))
        assertFalse(SleepReminder.shouldRemind(now, now + 11 * hour, tracking = false, remindedFor = 0))
    }

    @Test
    fun `이미 측정 중이면 알리지 않는다`() {
        assertFalse(SleepReminder.shouldRemind(now, now + 8 * hour, tracking = true, remindedFor = 0))
    }

    @Test
    fun `추천 취침 시각은 알람에서 잠드는 시간과 5주기를 뺀 시각`() {
        val alarm = now + 9 * hour
        // 15분 + 90분 × 5 = 7시간 45분 전
        assertEquals(alarm - (7 * hour + 45 * 60_000L), SleepReminder.bedtimeFor(alarm, 15))
        assertEquals(alarm - (7 * hour + 30 * 60_000L) - 5 * 60_000L, SleepReminder.bedtimeFor(alarm, 5))
    }

    @Test
    fun `같은 알람에 대해선 한 번만 알린다`() {
        val alarm = now + 8 * hour
        assertFalse(SleepReminder.shouldRemind(now, alarm, tracking = false, remindedFor = alarm))
        assertTrue(SleepReminder.shouldRemind(now, alarm, tracking = false, remindedFor = alarm - 24 * hour))
    }
}
