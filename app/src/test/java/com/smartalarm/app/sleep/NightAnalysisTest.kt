package com.smartalarm.app.sleep

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin
import kotlin.random.Random

class MovementFilterTest {
    private fun e(spikes: Int, tilt: Float, screen: Boolean = false) = NightEpoch(0, spikes, tilt, screen)

    @Test
    fun `폰이 기울지 않은 흔들림은 주변 진동으로 뺀다`() {
        assertEquals(0, MovementFilter.own(e(10, 0.05f), ambient = 0))
        assertEquals(10, MovementFilter.own(e(10, 1.0f), ambient = 0))
    }

    @Test
    fun `기울기가 없어도 아주 크게 흔들리면 내 움직임`() {
        assertEquals(60, MovementFilter.own(e(60, 0.1f), ambient = 5))
    }

    @Test
    fun `진동이 많은 밤엔 기준이 올라간다`() {
        val noisy = List(50) { e(30, 0.05f) } + e(50, 0.1f)
        val ambient = MovementFilter.ambientLevel(noisy)
        assertEquals(30, ambient)
        assertEquals(0, MovementFilter.own(noisy.last(), ambient))
    }

    @Test
    fun `기울기를 모르는 예전 기록은 그대로 쓴다`() {
        assertEquals(7, MovementFilter.own(e(7, Epoch.UNKNOWN_TILT), ambient = 0))
    }
}

class NightAnalysisTest {
    private fun quiet(n: Int) = List(n) { NightEpoch(0, 0, 0f) }

    @Test
    fun `누워서 폰을 쓰는 동안은 잠들기 전`() {
        val night = List(40) { NightEpoch(0, 0, 0f, screenOn = true) } + quiet(200)
        val a = SleepStages.analyze(night)
        assertEquals(40, a.onsetIndex)
        assertEquals(SleepStage.AWAKE, a.stages[10])
        assertEquals(SleepStage.DEEP, a.stages[150])
    }

    @Test
    fun `뒤척이며 잠 못 드는 시간도 잠들기 전`() {
        // 20분 동안 1~2분마다 내가 뒤척임(폰이 기욺) → 그 뒤 조용
        val restless = List(40) { i -> if (i % 3 == 0) NightEpoch(0, 25, 1f) else NightEpoch(0, 0, 0f) }
        val a = SleepStages.analyze(restless + quiet(200))
        assertTrue("잠든 칸 ${a.onsetIndex}", a.onsetIndex!! in 36..42)
        val r = SleepQuality.analyze(0, 240 * 30_000L, a)
        assertTrue(r.fallAsleepMinutes in 18..21)
    }

    @Test
    fun `룸메이트 진동만 있는 밤은 깊은 잠으로 남는다`() {
        val rnd = Random(3)
        val night = List(240) { if (rnd.nextInt(4) == 0) NightEpoch(0, rnd.nextInt(5, 35), 0.05f) else NightEpoch(0, 0, 0.02f) }
        val a = SleepStages.analyze(night)
        assertEquals(0, a.onsetIndex)
        assertTrue(a.ownSpikes.all { it == 0 })
        assertTrue(a.stages.all { it == SleepStage.DEEP })
    }

    @Test
    fun `상태 띠가 5분보다 짧게 깜빡이지 않는다`() {
        val rnd = Random(7)
        val night = List(600) { if (rnd.nextInt(12) == 0) NightEpoch(0, rnd.nextInt(5, 30), 1f) else NightEpoch(0, 0, 0f) }
        val a = SleepStages.analyze(night)
        val from = a.onsetIndex!!
        var i = from
        while (i < a.stages.size) {
            var j = i
            while (j < a.stages.size && a.stages[j] == a.stages[i]) j++
            if (a.stages[i] != SleepStage.AWAKE) assertTrue("칸 $i~$j ${a.stages[i]}", j - i >= 10)
            i = j
        }
    }

    @Test
    fun `깊이 곡선은 부드럽게 이어진다`() {
        val rnd = Random(11)
        val night = List(600) { if (rnd.nextInt(15) == 0) NightEpoch(0, rnd.nextInt(5, 60), 1f) else NightEpoch(0, 0, 0f) }
        val d = SleepStages.analyze(night).depth
        val maxJump = (1 until d.size).maxOf { abs(d[it] - d[it - 1]) }
        assertTrue("가장 큰 한 칸 변화 $maxJump", maxJump < 0.12f)
    }
}

class TiltTrackerTest {
    private val g = 9.81f

    @Test
    fun `폰이 기운 채로 남으면 그 각도`() {
        val t = TiltTracker()
        repeat(60) { t.add(0f, 0f, g) }
        t.resetReference()
        val rad = Math.toRadians(2.0)
        repeat(60) { t.add((g * sin(rad)).toFloat(), 0f, (g * cos(rad)).toFloat()) }
        assertEquals(2f, t.tiltDeg, 0.05f)
    }

    @Test
    fun `프레임이 흔들리기만 하면 거의 0`() {
        val t = TiltTracker()
        repeat(60) { t.add(0f, 0f, g) }
        t.resetReference()
        // 2Hz로 1.5 m/s² 흔들림(20Hz 측정)
        repeat(600) { i -> t.add((1.5 * sin(2 * Math.PI * 2 * i / 20.0)).toFloat(), 0f, g) }
        assertTrue("기울기 ${t.tiltDeg}", t.tiltDeg < MovementFilter.OWN_TILT_DEG)
    }
}
