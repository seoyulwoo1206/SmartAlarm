package com.smartalarm.app.sleep

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SmartWakeReportTest {
    private val start = 0L
    private val target = 8 * 3_600_000L
    private val window = 30

    /** 8시간 밤. [moves]: 기상 시각 몇 칸 전(1 = 마지막 칸)에 (뒤척임 수, 기울기). 나머지는 조용. */
    private fun night(moves: Map<Int, Pair<Int, Float>> = emptyMap(), until: Long = target): List<NightEpoch> {
        val n = ((until - start) / 30_000L).toInt()
        val total = ((target - start) / 30_000L).toInt()
        return List(n) { i ->
            val (spikes, tilt) = moves[total - i] ?: (0 to 0.02f)
            NightEpoch(start + i * 30_000L, spikes, tilt)
        }
    }

    private fun onTime(epochs: List<NightEpoch>, startedAt: Long = start) =
        SmartWakeReports.evaluate(epochs, startedAt, ringAt = target + 400, targetAt = target, windowMinutes = window)

    @Test
    fun `일찍 깨웠으면 몇 분 일찍인지`() {
        val ringAt = target - 12 * 60_000L
        val r = SmartWakeReports.evaluate(night(mapOf(25 to (30 to 1f)), until = ringAt), start, ringAt, target, window)
        assertEquals(SmartWakeOutcome.EARLY, r.outcome)
        assertEquals(12, r.minutesEarly)
        assertEquals("뒤척임이 느껴져서 12분 일찍 깨웠어요", r.alarmLine)
    }

    @Test
    fun `구간 동안 조용했으면 뒤척임이 없어서 정시`() {
        assertEquals(SmartWakeOutcome.QUIET, onTime(night()).outcome)
        // 구간 밖(40분 전)의 뒤척임은 세지 않는다.
        assertEquals(SmartWakeOutcome.QUIET, onTime(night(mapOf(80 to (30 to 1f)))).outcome)
    }

    @Test
    fun `기울기 없는 흔들림뿐이면 옆 침대 진동으로 봤다고 알려 준다`() {
        val r = onTime(night(mapOf(40 to (8 to 0.05f), 20 to (12 to 0.1f))))
        assertEquals(SmartWakeOutcome.AMBIENT_ONLY, r.outcome)
        assertEquals(2, r.moves)
        assertEquals(2, r.ambientMoves)
        assertTrue(r.detail.contains("2번"))
    }

    @Test
    fun `내 뒤척임이 있었지만 기준에 못 미친 경우`() {
        // 구간 처음에 작게 한 번 움직이고 다시 조용 → 보통 기준(2점)에 못 미쳐 정시.
        val r = onTime(night(mapOf(50 to (8 to 1f), 20 to (9 to 0.05f))))
        assertEquals(SmartWakeOutcome.NOT_ENOUGH, r.outcome)
        assertEquals(1, r.ownMoves)
        assertEquals(1, r.ambientMoves)
    }

    @Test
    fun `센서 기록이 절반 넘게 비면 끊겼다고 알려 준다`() {
        // 기상 20분 전부터 기록이 없음(폰이 측정을 멈춤).
        val r = onTime(night(until = target - 20 * 60_000L))
        assertEquals(SmartWakeOutcome.SENSOR_GAP, r.outcome)
    }

    @Test
    fun `측정을 막 시작했으면 판단할 틈이 없었다고 알려 준다`() {
        val startedAt = target - 15 * 60_000L
        val epochs = night().filter { it.start >= startedAt }
        assertEquals(SmartWakeOutcome.TOO_SOON, onTime(epochs, startedAt).outcome)
    }

    @Test
    fun `30초 안쪽 차이는 정시로 본다`() {
        assertEquals(0, SmartWakeReports.minutesEarly(target - 20_000L, target))
        assertEquals(1, SmartWakeReports.minutesEarly(target - 40_000L, target))
        assertEquals(0, SmartWakeReports.minutesEarly(target + 5_000L, target))
    }
}
