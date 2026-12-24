package com.smartalarm.app.sleep

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SleepQualityTest {
    private val epochsPerHour = 120

    /** 시간(시) 단위로 밤을 만든다. 조용한 시간(0)에도 침대에서 자면 30분에 한 번은 살짝 뒤척인다. */
    private fun night(vararg blocks: Pair<Double, Int>): List<Int> =
        blocks.flatMap { (hours, spikes) ->
            List((hours * epochsPerHour).toInt()) { i -> if (spikes == 0 && i % 60 == 30) 6 else spikes }
        }

    private fun analyze(spikes: List<Int>) =
        SleepQuality.analyze(0, spikes.size * 30_000L, spikes)

    @Test
    fun `3시간 미만이면 점수를 내지 않는다`() {
        assertNull(analyze(night(2.0 to 0)).score)
    }

    @Test
    fun `8시간 가만히 잤으면 거의 만점`() {
        val r = analyze(night(8.0 to 0))
        assertEquals(0, r.fallAsleepMinutes)
        assertEquals(0, r.awakenings)
        assertEquals(100, r.score)
    }

    @Test
    fun `잠들기 전 30분 뒤척이면 잠드는 시간에 반영`() {
        val r = analyze(night(0.5 to 30, 7.5 to 0))
        assertTrue(r.fallAsleepMinutes in 30..35)
        assertTrue(r.score!! < 100)
    }

    @Test
    fun `밤중에 두 번 깨면 깬 횟수 2`() {
        val r = analyze(night(3.0 to 0, 0.25 to 30, 2.0 to 0, 0.25 to 30, 2.0 to 0))
        assertEquals(2, r.awakenings)
        assertEquals(14, r.parts.single { it.label == "밤중에 깬 횟수" }.points)
    }

    @Test
    fun `항목 점수의 합이 전체 점수`() {
        val r = analyze(night(0.3 to 30, 3.0 to 0, 0.2 to 30, 3.0 to 1))
        assertEquals(r.score, r.parts.sumOf { it.points })
    }

    @Test
    fun `잠잔 시간 점수 경계값`() {
        // 10대 권장량 8~10시간이 만점
        assertEquals(0, SleepQuality.durationPart(150).points)
        assertEquals(21, SleepQuality.durationPart(300).points)
        assertEquals(42, SleepQuality.durationPart(420).points)
        assertEquals(53, SleepQuality.durationPart(480).points)
        assertEquals(53, SleepQuality.durationPart(600).points)
        assertEquals(40, SleepQuality.durationPart(660).points)
        assertEquals(33, SleepQuality.durationPart(900).points)
    }

    @Test
    fun `한 번도 잠들지 않은 것으로 본 밤은 점수를 내지 않는다`() {
        // 8시간 내내 5분에 한 번씩 움직임 → 15분 조용한 때가 없어 잠든 시각을 못 찾는다.
        val spikes = List(8 * epochsPerHour) { if (it % 10 == 5) 6 else 0 }
        assertNull(SleepStages.analyze(SleepStages.fromSpikes(spikes)).onsetIndex)
        assertNull(analyze(spikes).score) // 예전: "깬 횟수 0번 만점"만으로 27점
    }

    @Test
    fun `항목 만점의 합은 100`() {
        assertEquals(100, analyze(night(8.0 to 0)).parts.sumOf { it.max })
    }

    @Test
    fun `조용한 시간이 적어도 잘 잤으면 점수가 깎이지 않는다`() {
        // 8시간 내내 7분 반에 한 번 살짝 뒤척임 → 조용한 시간은 줄지만 깬 것은 아니다.
        val spikes = List(8 * epochsPerHour) { if (it % 15 == 7) 6 else 0 }
        val analysis = SleepStages.analyze(SleepStages.fromSpikes(spikes))
        assertTrue(SleepStages.summarize(analysis).deepPercent < 40)
        assertEquals(100, SleepQuality.analyze(0, spikes.size * 30_000L, analysis).score)
    }
}
