package com.smartalarm.app.sleep

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PostAlarmTest {
    private val offAt = 7 * 3_600_000L

    /** 알람을 끈 뒤 [minutes]분. [at]: 끈 뒤 몇 번째 30초 칸(0부터)에 어떤 칸을 넣을지. 나머지는 조용. */
    private fun after(minutes: Int, at: Map<Int, NightEpoch> = emptyMap()): List<NightEpoch> =
        List(minutes * 2) { i ->
            val start = offAt + i * 30_000L
            (at[i] ?: NightEpoch(0, 0, 0.02f, maxTiltDeg = 0.05f)).copy(start = start)
        }

    private fun move(spikes: Int) = NightEpoch(0, spikes, 1.2f, maxTiltDeg = 2f)
    private val phone = NightEpoch(0, 30, 20f, screenOn = true, maxTiltDeg = 25f)

    @Test
    fun `끈 뒤 측정한 것이 없으면 말하지 않는다`() {
        assertNull(PostAlarm.evaluate(emptyList(), offAt, ambient = 0))
    }

    @Test
    fun `폰을 쓰면 일어난 것`() {
        val r = PostAlarm.evaluate(after(4, mapOf(6 to phone)), offAt, 0)!!
        assertEquals(PostAlarmOutcome.GOT_UP, r.outcome)
        assertEquals(3, r.upAfterMinutes)
        assertFalse(r.byStop)
    }

    @Test
    fun `끄는 동작이 섞인 처음 1분의 화면 사용은 세지 않는다`() {
        val r = PostAlarm.evaluate(after(20, mapOf(0 to phone, 1 to phone)), offAt, 0)!!
        assertEquals(PostAlarmOutcome.BACK_ASLEEP, r.outcome)
        assertFalse(PostAlarm.isUp(phone.copy(start = offAt + 30_000L), offAt))
        assertTrue(PostAlarm.isUp(phone.copy(start = offAt + 60_000L), offAt))
    }

    @Test
    fun `20분 동안 폰이 그대로이고 조용하면 다시 잠들었을 수 있다`() {
        val r = PostAlarm.evaluate(after(20, mapOf(10 to move(8))), offAt, 0)!!
        assertEquals(PostAlarmOutcome.BACK_ASLEEP, r.outcome)
        assertEquals(20, r.watchedMinutes)
    }

    @Test
    fun `끈 직후 크게 움직이고 조용하면 폰을 두고 일어난 것`() {
        val r = PostAlarm.evaluate(after(20, mapOf(2 to move(60), 3 to move(45), 4 to move(10))), offAt, 0)!!
        assertEquals(PostAlarmOutcome.LEFT_PHONE, r.outcome)
    }

    @Test
    fun `폰은 안 썼지만 계속 뒤척이면 누워서 깨어 있는 것`() {
        val moves = (4 until 40 step 3).associateWith { move(12) }
        val r = PostAlarm.evaluate(after(20, moves), offAt, 0)!!
        assertEquals(PostAlarmOutcome.RESTLESS, r.outcome)
    }

    @Test
    fun `금방 측정을 끝냈으면 일어난 것으로 본다`() {
        val r = PostAlarm.evaluate(after(3), offAt, 0)!!
        assertEquals(PostAlarmOutcome.GOT_UP, r.outcome)
        assertTrue(r.byStop)
    }

    @Test
    fun `옆 침대 진동은 뒤척임으로 세지 않는다`() {
        // 기울기 없는 흔들림이 이어져도(룸메이트가 일어남) 내가 뒤척인 것으로 보지 않는다.
        val shakes = (4 until 40 step 3).associateWith { NightEpoch(0, 12, 0.03f, maxTiltDeg = 0.1f) }
        val r = PostAlarm.evaluate(after(20, shakes), offAt, ambient = 12)!!
        assertEquals(PostAlarmOutcome.BACK_ASLEEP, r.outcome)
    }
}

class AwakeningsTest {
    private fun quiet(n: Int) = List(n) { NightEpoch(0, 0, 0.02f) }
    private fun tossing(n: Int) = List(n) { NightEpoch(0, 30, 1.5f) }
    private fun phone(n: Int) = List(n) { NightEpoch(0, 10, 20f, screenOn = true) }
    private fun timed(epochs: List<NightEpoch>) = epochs.mapIndexed { i, e -> e.copy(start = i * 30_000L) }

    @Test
    fun `밤중에 깼다가 다시 잠든 것을 찾는다`() {
        // 3시간 자고 → 10분 크게 뒤척이며 깸 → 2시간 자고 → 6분 폰 사용 → 2시간 잠
        val night = timed(quiet(360) + tossing(20) + quiet(240) + phone(12) + quiet(240))
        val a = SleepStages.analyze(night)
        assertEquals(2, a.awakenings.size)
        assertTrue(a.awakenings.none { it.untilEnd })
        val (first, second) = a.awakenings
        assertTrue("첫 깸 ${first.fromIndex}", first.fromIndex in 350..366)
        assertFalse(first.usedPhone)
        assertTrue(second.usedPhone)
        assertTrue("둘째 깸 ${second.fromIndex}..${second.toIndex}", second.fromIndex in 612..624 && second.toIndex in 630..640)
    }

    @Test
    fun `아침에 미리 깨서 끝까지 깨어 있던 것은 밤중에 깬 횟수에 넣지 않는다`() {
        val night = timed(quiet(360) + tossing(20) + quiet(480) + phone(20))
        val a = SleepStages.analyze(night)
        assertEquals(2, a.awakenings.size)
        assertTrue(a.awakenings.last().untilEnd)
        assertEquals(1, a.nightAwakenings.size)
        val report = SleepQuality.analyze(0, night.size * 30_000L, a)
        assertEquals(1, report.awakenings)
    }

    @Test
    fun `가만히 잔 밤에는 깬 것이 없다`() {
        assertTrue(SleepStages.analyze(timed(quiet(900))).awakenings.isEmpty())
    }
}

class PeakTiltTest {
    private fun feed(t: TiltTracker, n: Int, x: Float) = repeat(n) { t.add(x, 0f, 9.8f) }

    @Test
    fun `뒤척였다가 제자리로 돌아오면 끝 기울기는 0이지만 최대 기울기는 남는다`() {
        val t = TiltTracker()
        feed(t, 40, 0f)
        t.resetReference()
        feed(t, 100, 0f)
        feed(t, 60, 0.5f) // 3초 동안 약 2.9도 기움
        feed(t, 200, 0f) // 제자리로
        assertTrue("끝 기울기 ${t.tiltDeg}", t.tiltDeg < 0.05f)
        assertTrue("최대 기울기 ${t.maxTiltDeg}", t.maxTiltDeg > 2.5f)
        t.resetReference()
        assertEquals(0f, t.maxTiltDeg, 0.01f)
    }

    @Test
    fun `빠르게 떨기만 하는 진동은 최대 기울기를 거의 만들지 않는다`() {
        val t = TiltTracker()
        feed(t, 40, 0f)
        t.resetReference()
        // 프레임이 흔들리는 것: 좌우로 번갈아 0.3 m/s² (평균은 0)
        repeat(400) { i -> t.add(if (i % 2 == 0) 0.3f else -0.3f, 0f, 9.8f) }
        assertTrue("최대 기울기 ${t.maxTiltDeg}", t.maxTiltDeg < 0.2f)
    }

    @Test
    fun `잠깐 크게 기울었던 칸은 내 움직임, 살짝만 기울었던 칸은 주변 진동`() {
        val returned = NightEpoch(0, 12, tiltDeg = 0.05f, maxTiltDeg = 2f)
        val frameLean = NightEpoch(0, 12, tiltDeg = 0.05f, maxTiltDeg = 0.4f)
        assertEquals(12, MovementFilter.own(returned, ambient = 0))
        assertEquals(0, MovementFilter.own(frameLean, ambient = 0))
        // 최대 기울기를 재기 전 기록(-1)은 끝 기울기만으로 판단한다.
        assertEquals(0, MovementFilter.own(NightEpoch(0, 12, tiltDeg = 0.05f), ambient = 0))
        assertEquals(12, MovementFilter.own(NightEpoch(0, 12, tiltDeg = 0.5f), ambient = 0))
    }
}
