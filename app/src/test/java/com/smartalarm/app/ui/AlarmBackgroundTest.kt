package com.smartalarm.app.ui

import org.junit.Assert.assertEquals
import org.junit.Test

class AlarmBackgroundTest {
    @Test
    fun `오로라와 노을이 번갈아 보이고 끊김 없이 이어진다`() {
        assertEquals(0f, sunsetAlpha(0f), 0.001f)
        assertEquals(0f, sunsetAlpha(0.3f), 0.001f)
        assertEquals(1f, sunsetAlpha(0.5f), 0.001f)
        assertEquals(1f, sunsetAlpha(0.8f), 0.001f)
        // 한 바퀴 끝(1에 가까움)은 처음(0)과 같은 오로라여야 반복될 때 튀지 않는다.
        assertEquals(0f, sunsetAlpha(0.99999f), 0.01f)
        // 섞이는 중간은 반쯤.
        assertEquals(0.5f, sunsetAlpha(0.5f - 5_000f / 32_000 / 2), 0.01f)
    }
}
