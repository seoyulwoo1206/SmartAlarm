package com.smartalarm.app.alarm

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class WakeCheckTest {
    private val now = 1_000_000_000_000L
    private val minute = 60_000L

    @Test
    fun `한 번도 확인 안 했으면 확인한다`() {
        assertFalse(WakeCheck.checkedWithinWindow(0, now))
    }

    @Test
    fun `같은 아침(3시간 안)에는 다시 확인하지 않는다`() {
        assertTrue(WakeCheck.checkedWithinWindow(now - 20 * minute, now))
        assertTrue(WakeCheck.checkedWithinWindow(now - 179 * minute, now))
    }

    @Test
    fun `다음 날 아침에는 다시 확인한다`() {
        assertFalse(WakeCheck.checkedWithinWindow(now - 24 * 60 * minute, now))
    }

    @Test
    fun `시계가 뒤로 갔으면(마지막 확인이 미래) 확인한다`() {
        assertFalse(WakeCheck.checkedWithinWindow(now + 10 * minute, now))
    }
}
