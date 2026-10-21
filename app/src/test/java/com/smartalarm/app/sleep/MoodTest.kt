package com.smartalarm.app.sleep

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class MoodTest {
    @Test
    fun `저장 값으로 기분을 되찾는다`() {
        Mood.entries.forEach { assertEquals(it, Mood.of(it.code)) }
    }

    @Test
    fun `답이 없거나 모르는 값이면 null`() {
        assertNull(Mood.of(null))
        assertNull(Mood.of(0))
    }
}
