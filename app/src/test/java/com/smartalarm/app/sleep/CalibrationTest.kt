package com.smartalarm.app.sleep

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CalibrationTest {
    @Test
    fun `변화량 - 첫 값은 없고 이후 차이를 돌려준다`() {
        val t = DeltaTracker()
        assertNull(t.next(0f, 0f, 9.8f))
        assertEquals(0f, t.next(0f, 0f, 9.8f)!!, 1e-6f)
        assertEquals(5f, t.next(3f, 4f, 9.8f)!!, 1e-6f)
    }

    @Test
    fun `조용한 방이면 가장 민감한 값`() {
        val r = Calibration.suggest(List(1200) { 0.01f })
        assertEquals(Calibration.MIN_THRESHOLD, r.threshold, 1e-6f)
    }

    @Test
    fun `옆 침대 진동이 크면 그보다 넉넉히 높게`() {
        // 대부분 0.05, 가끔 0.2까지 흔들림
        val others = List(1200) { if (it % 50 == 0) 0.2f else 0.05f }
        val r = Calibration.suggest(others)
        assertEquals(0.2f, r.othersPeak, 1e-6f)
        assertEquals(0.35f, r.threshold, 1e-6f) // 0.2×1.5+0.02 = 0.32 → 0.35
        assertTrue(r.separable)
    }

    @Test
    fun `내 뒤척임이 충분히 크면 구분 가능`() {
        val others = List(1200) { if (it % 50 == 0) 0.2f else 0.05f }
        val own = List(300) { if (it % 3 == 0) 2.5f else 0.1f }
        val r = Calibration.suggest(others, own)
        assertTrue(r.separable)
        assertEquals(0.35f, r.threshold, 1e-6f)
    }

    @Test
    fun `내 뒤척임이 남의 진동과 비슷하면 내 쪽을 우선하고 알려 준다`() {
        val others = List(1200) { if (it % 20 == 0) 0.35f else 0.1f }
        val own = List(300) { if (it % 2 == 0) 0.5f else 0.1f }
        val r = Calibration.suggest(others, own)
        assertFalse(r.separable)
        assertEquals(0.25f, r.threshold, 1e-6f) // 내 뒤척임 0.5의 절반
    }

    @Test
    fun `아주 큰 진동이어도 최대값을 넘지 않는다`() {
        val r = Calibration.suggest(List(100) { 3f })
        assertEquals(Calibration.MAX_THRESHOLD, r.threshold, 1e-6f)
    }
}
