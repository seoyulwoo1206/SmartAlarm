package com.smartalarm.app.sleep

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** 아무도 안 잔 책상 위 폰이 "수면의 질 100점, 깊은 잠 100%"로 나오던 문제(2026-12-24). */
class PhoneOnDeskTest {
    private val eightHours = 8 * 120

    private fun score(epochs: List<NightEpoch>): Int? =
        SleepQuality.analyze(0, epochs.size * 30_000L, SleepStages.analyze(epochs)).score

    private fun night(moving: Map<Int, NightEpoch> = emptyMap()) =
        List(eightHours) { i -> moving[i] ?: NightEpoch(i * 30_000L, 0, 0.02f, maxTiltDeg = 0.05f) }

    @Test
    fun `책상 위에 8시간 둔 폰은 점수를 내지 않는다`() {
        assertNull(score(night()))
    }

    @Test
    fun `책상을 몇 번 건드리고 아침에 집어 들어도 점수를 내지 않는다`() {
        val bumps = listOf(100, 400, 700).associateWith { NightEpoch(it * 30_000L, 8, 0.05f, maxTiltDeg = 0.1f) }
        val pickedUp = (eightHours - 4 until eightHours).associateWith { NightEpoch(it * 30_000L, 200, 40f, screenOn = true) }
        assertNull(score(night(bumps + pickedUp)))
    }

    @Test
    fun `침대에서 가끔 뒤척인 밤은 점수가 나온다`() {
        // 30분에 한 번 돌아눕기
        val turns = (30 until eightHours step 60).associateWith { NightEpoch(it * 30_000L, 30, 1f, maxTiltDeg = 3f) }
        assertEquals(true, score(night(turns)) != null)
    }

    @Test
    fun `기울기가 안 남아 모두 주변 진동으로 봐도 흔들림이 있었으면 점수가 나온다`() {
        val shakes = (30 until eightHours step 60).associateWith { NightEpoch(it * 30_000L, 12, 0.05f, maxTiltDeg = 0.1f) }
        assertEquals(true, score(night(shakes)) != null)
    }
}
