package com.smartalarm.app.sleep

import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * 지금 칸이 자기 자신을 "주변 진동 크기"로 만들어 버리던 버그(2026-12-24).
 * 기울기 없이 세게 흔들린 칸은 내 움직임으로 봐야 하는데, 다른 진동이 적으면 200번 흔들려도 0이 됐다.
 */
class AmbientSelfTest {
    private val others = listOf(0, 3, 9, 10, 15)
    private val spikes = listOf(20, 40, 200)

    /** 약한 옆 침대 진동 [n]칸(6번씩)을 조용한 칸들 사이에 섞는다. */
    private fun background(n: Int, quiet: Int = 60): List<NightEpoch> {
        val total = quiet + n
        val at = (0 until n).map { it * total / n.coerceAtLeast(1) }.toSet()
        return List(total) { i -> NightEpoch(i * 30_000L, if (i in at) 6 else 0, 0.05f, maxTiltDeg = 0.1f) }
    }

    private fun strong(index: Int, s: Int) = NightEpoch(index * 30_000L, s, 0.05f, maxTiltDeg = 0.1f)

    /** 모든 경우를 다 재서 어디가 틀렸는지 한 번에 보여 준다. */
    private fun check(measure: (background: List<NightEpoch>, strong: NightEpoch) -> Int) {
        val expected = others.flatMap { n -> spikes.map { "다른 진동 ${n}칸·${it}번 → $it" } }
        val actual = others.flatMap { n ->
            val bg = background(n)
            spikes.map { "다른 진동 ${n}칸·${it}번 → ${measure(bg, strong(bg.size, it))}" }
        }
        assertEquals(expected.joinToString("\n"), actual.joinToString("\n"))
    }

    @Test
    fun `측정 중 - 서비스와 같은 순서로 넣어도 세게 흔들린 칸은 내 움직임`() = check { bg, now ->
        val filter = LiveMovementFilter()
        bg.forEach { filter.add(it) }
        filter.add(now)
    }

    @Test
    fun `밤 전체 분석 - 세게 흔들린 칸은 내 움직임`() = check { bg, now ->
        SleepStages.analyze(bg + now).ownSpikes.last()
    }

    @Test
    fun `스마트 알람 결과 설명 - 세게 흔들린 칸은 내 뒤척임으로 센다`() = check { bg, now ->
        // 기상 시각을 마지막 칸 바로 뒤로 두고, 그 칸이 "옆 침대 진동"이 아니라 내 뒤척임으로 세졌는지 본다.
        val target = now.start + 30_000L
        val r = SmartWakeReports.evaluate(bg + now, trackingStartedAt = target - 8 * 3_600_000L, target, target, 15)
        if (r.ownMoves >= 1) now.spikes else 0
    }

    @Test
    fun `주변 진동이 정말 큰 밤에는 비슷한 크기의 흔들림을 여전히 뺀다`() {
        val filter = LiveMovementFilter()
        repeat(30) { filter.add(strong(it, 30)) }
        assertEquals(0, filter.add(strong(30, 50)))
        assertEquals(70, filter.add(strong(31, 70)))
    }
}
