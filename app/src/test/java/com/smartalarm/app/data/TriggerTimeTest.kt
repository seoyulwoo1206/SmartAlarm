package com.smartalarm.app.data

import com.smartalarm.app.alarm.RepeatDays
import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.ZoneId
import java.time.ZonedDateTime

class TriggerTimeTest {
    private val now = ZonedDateTime.of(2026, 10, 20, 6, 0, 0, 0, ZoneId.of("Asia/Seoul"))
    private val nowMillis = now.toInstant().toEpochMilli()
    private val alarm = Alarm(id = 1, hour = 7, minute = 0, repeatDays = RepeatDays.WEEKDAYS)

    @Test
    fun `다시 알림이 없으면 정해진 시각`() {
        val expected = now.withHour(7).toInstant().toEpochMilli()
        assertEquals(expected, AlarmRepository.triggerTimeOf(alarm, now))
    }

    @Test
    fun `다시 알림 대기 중이면 그 시각`() {
        val snooze = nowMillis + 3 * 60_000
        assertEquals(snooze, AlarmRepository.triggerTimeOf(alarm.copy(snoozedUntil = snooze), now))
    }

    @Test
    fun `폰이 꺼져서 놓친 다시 알림은 바로 울린다`() {
        val missed = nowMillis - 10 * 60_000
        assertEquals(nowMillis + 5_000, AlarmRepository.triggerTimeOf(alarm.copy(snoozedUntil = missed), now))
    }

    @Test
    fun `너무 오래전에 놓친 다시 알림은 무시하고 정해진 시각`() {
        val old = nowMillis - 3 * 60 * 60_000
        val expected = now.withHour(7).toInstant().toEpochMilli()
        assertEquals(expected, AlarmRepository.triggerTimeOf(alarm.copy(snoozedUntil = old), now))
    }

    @Test
    fun `스마트 알람이 일찍 깨운 회차는 다시 예약해도 건너뛴다`() {
        // 06:00 현재, 07:00 회차는 이미 06:40에 울려서 07:30까지 울리지 않게 기록돼 있다.
        val done = now.withHour(7).withMinute(30).toInstant().toEpochMilli()
        val expected = now.plusDays(1).withHour(7).toInstant().toEpochMilli() // 다음 평일(화→수) 07:00
        assertEquals(expected, AlarmRepository.triggerTimeOf(alarm.copy(doneUntilMillis = done), now))
    }

    @Test
    fun `지난 기록은 다음 회차에 영향이 없다`() {
        val old = nowMillis - 20 * 60 * 60_000
        val expected = now.withHour(7).toInstant().toEpochMilli()
        assertEquals(expected, AlarmRepository.triggerTimeOf(alarm.copy(doneUntilMillis = old), now))
    }

    @Test
    fun `낮잠은 정해진 정확한 시각`() {
        val nap = Alarm(hour = 6, minute = 20, napAtMillis = nowMillis + 20 * 60_000 + 30_000)
        assertEquals(nap.napAtMillis, AlarmRepository.triggerTimeOf(nap, now))
    }

    @Test
    fun `폰이 꺼져서 조금 놓친 낮잠은 바로 울린다`() {
        val nap = Alarm(hour = 5, minute = 50, napAtMillis = nowMillis - 10 * 60_000)
        assertEquals(nowMillis + 5_000, AlarmRepository.triggerTimeOf(nap, now))
        assertEquals(false, AlarmRepository.isStaleNap(nap, nowMillis))
    }

    @Test
    fun `다시 알림 중인 낮잠도 다시 알림 시각을 오래 놓쳤으면 버린다`() {
        val nap = Alarm(hour = 1, minute = 0, napAtMillis = nowMillis - 5 * 60 * 60_000, snoozedUntil = nowMillis - 2 * 60 * 60_000)
        assertEquals(true, AlarmRepository.isStaleNap(nap, nowMillis))
        val recent = nap.copy(snoozedUntil = nowMillis - 10 * 60_000)
        assertEquals(false, AlarmRepository.isStaleNap(recent, nowMillis))
    }

    @Test
    fun `오래전에 놓친 낮잠은 다음 날 울리지 않고 버린다`() {
        val nap = Alarm(hour = 3, minute = 0, napAtMillis = nowMillis - 3 * 60 * 60_000)
        assertEquals(true, AlarmRepository.isStaleNap(nap, nowMillis))
        assertEquals(false, AlarmRepository.isStaleNap(alarm, nowMillis))
    }
}
