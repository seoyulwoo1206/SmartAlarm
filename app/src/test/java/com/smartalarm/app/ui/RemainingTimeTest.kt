package com.smartalarm.app.ui

import org.junit.Assert.assertEquals
import org.junit.Test

class RemainingTimeTest {
    private fun after(minutes: Long) = AlarmFormat.remaining(minutes * 60_000L, 0L)

    @Test
    fun `남은 시간을 일·시간·분으로 나눈다`() {
        assertEquals("1분 뒤", after(0))
        assertEquals("59분 뒤", after(59))
        assertEquals("1시간 뒤", after(60))
        assertEquals("7시간 20분 뒤", after(440))
        assertEquals("1일 뒤", after(1440))
        assertEquals("1일 1시간 1분 뒤", after(1501))
        assertEquals("2일 5분 뒤", after(2885))
    }

    @Test
    fun `초는 올림해서 0분이 나오지 않는다`() {
        assertEquals("1분 뒤", AlarmFormat.remaining(1_000L, 0L))
        assertEquals("2분 뒤", AlarmFormat.remaining(61_000L, 0L))
    }
}
