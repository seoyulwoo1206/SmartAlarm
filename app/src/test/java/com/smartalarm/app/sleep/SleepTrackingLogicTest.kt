package com.smartalarm.app.sleep

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class EpochAccumulatorTest {
    private val g = 9.8f

    @Test
    fun `가만히 있으면 움직임 0, 뒤척임 0`() {
        val acc = EpochAccumulator()
        for (i in 0 until 600) acc.add(i * 50L, 0f, 0f, g)
        val epoch = acc.add(30_000L, 0f, 0f, g)!!
        assertEquals(0L, epoch.start)
        assertEquals(0, epoch.spikeCount)
        assertEquals(0f, epoch.maxDelta, 0.0001f)
    }

    @Test
    fun `임계값보다 작은 진동은 뒤척임으로 세지 않는다`() {
        val acc = EpochAccumulator(spikeThreshold = 0.3f)
        // 옆 침대에서 전달된 듯한 0.1 정도의 미세한 흔들림
        for (i in 0 until 600) acc.add(i * 50L, if (i % 2 == 0) 0.05f else -0.05f, 0f, g)
        val epoch = acc.flush()!!
        assertEquals(0, epoch.spikeCount)
        assertTrue(epoch.maxDelta in 0.09f..0.11f)
    }

    @Test
    fun `크게 뒤척이면 뒤척임으로 센다`() {
        val acc = EpochAccumulator(spikeThreshold = 0.3f)
        acc.add(0, 0f, 0f, g)
        acc.add(50, 3f, 0f, 8f) // 몸을 돌리며 폰이 기울어짐
        acc.add(100, 0f, 0f, g)
        val epoch = acc.flush()!!
        assertEquals(2, epoch.spikeCount)
    }

    @Test
    fun `알람이 울리는 동안의 폰 진동은 뒤척임으로 세지 않는다`() {
        val acc = EpochAccumulator(spikeThreshold = 0.3f)
        // 알람 진동: 세게 떨리지만 세지 않도록 표시해서 넣는다.
        for (i in 0 until 200) acc.add(i * 50L, if (i % 2 == 0) 1f else -1f, 0f, g, countMovement = false)
        // 알람을 끈 뒤 진짜 뒤척임 한 번
        acc.add(10_000, 0f, 0f, g, countMovement = false) // 진동이 멎는 순간까지는 알람이 울리는 중
        acc.add(10_050, 3f, 0f, 8f)
        val epoch = acc.flush()!!
        assertEquals(1, epoch.spikeCount)
        assertEquals(201, epoch.sampleCount)
    }

    @Test
    fun `30초 경계마다 에포크가 나뉜다`() {
        val acc = EpochAccumulator()
        assertNull(acc.add(10_000, 0f, 0f, g))
        assertNull(acc.add(29_999, 0f, 0f, g))
        val first = acc.add(30_000, 0f, 0f, g)
        assertEquals(0L, first!!.start)
        assertEquals(30_000L, acc.flush()!!.start)
    }
}

class SleepStagesTest {
    @Test
    fun `오래 조용하면 깊은 잠`() {
        val spikes = List(60) { 0 }
        assertTrue(SleepStages.estimate(spikes).all { it == SleepStage.DEEP })
    }

    @Test
    fun `뒤척임이 잦은 곳은 얕은 잠, 멀리는 깊은 잠`() {
        // 2시간 중 가운데 10분 동안 1분마다 뒤척임
        val spikes = MutableList(240) { 0 }.apply { for (i in 110..130 step 2) this[i] = 12 }
        val stages = SleepStages.estimate(spikes)
        assertEquals(SleepStage.LIGHT, stages[120])
        assertEquals(SleepStage.DEEP, stages[20])
        assertEquals(SleepStage.DEEP, stages[230])
    }

    @Test
    fun `계속 크게 움직이면 깸`() {
        val spikes = MutableList(60) { 0 }.apply { for (i in 25..35) this[i] = 30 }
        val stages = SleepStages.estimate(spikes)
        assertEquals(SleepStage.AWAKE, stages[30])
    }

    @Test
    fun `요약 - 시간과 뒤척임 횟수`() {
        // 30분(60 에포크) 중 두 번 뒤척임(연속된 움직임은 한 번)
        val spikes = MutableList(60) { 0 }.apply {
            this[10] = 2
            this[11] = 4
            this[40] = 1
        }
        val summary = SleepStages.summarize(spikes)
        assertEquals(30, summary.totalMinutes)
        assertEquals(2, summary.movementEvents)
        assertEquals(30, summary.deepMinutes + summary.lightMinutes + summary.awakeMinutes)
    }
}
