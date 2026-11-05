package com.smartalarm.app.sleep

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

class CycleEstimatorTest {
    /** [cycleMinutes]마다 몇 분 동안 뒤척이고, 그 사이엔 가끔만 움직이는 가짜 밤(30초 칸). */
    private fun night(cycleMinutes: Int, hours: Int = 8, seed: Int = 1): List<Int> {
        val rnd = Random(seed)
        return (0 until hours * 120).map { i ->
            val minute = i * 0.5
            val phase = minute % cycleMinutes
            when {
                phase < 8 -> 3 + rnd.nextInt(6)
                rnd.nextDouble() < 0.03 -> 1
                else -> 0
            }
        }
    }

    @Test
    fun findsRegularCycle() {
        for (cycle in listOf(80, 90, 100, 110)) {
            val found = CycleEstimator.estimateNight(night(cycle, seed = cycle))
            assertNotNull("주기 $cycle 분을 못 찾음", found)
            assertTrue("주기 $cycle 분인데 $found 분", kotlin.math.abs(found!! - cycle) <= 3)
        }
    }

    @Test
    fun shortNightIsSkipped() {
        assertNull(CycleEstimator.estimateNight(night(90, hours = 3)))
    }

    @Test
    fun stillNightHasNoCycle() {
        assertNull(CycleEstimator.estimateNight(List(960) { 0 }))
    }

    @Test
    fun needsThreeNights() {
        assertNull(CycleEstimator.combine(listOf(95, 100), 4).minutes)
        assertEquals(2, CycleEstimator.combine(listOf(95, 100), 4).nightsUsed)
    }

    @Test
    fun usesMedianRoundedToFiveMinutes() {
        // 한 밤이 크게 튀어도 가운데 값을 쓴다.
        assertEquals(95, CycleEstimator.combine(listOf(93, 120, 71, 96, 94), 5).minutes)
        assertEquals(100, CycleEstimator.combine(listOf(98, 102, 99, 101), 4).minutes)
    }
}
