package com.smartalarm.app.sleep

import kotlin.math.ln
import kotlin.math.roundToInt

// 안드로이드 API에 의존하지 않는 순수 Kotlin 로직. (나중에 iOS와 공유할 수 있게)

/**
 * 측정한 밤들로 추정한 내 수면 주기.
 * @param minutes 추정한 주기(분). 쓸 만한 밤이 모자라면 null.
 * @param nightsUsed 주기를 찾은 밤 수
 * @param nightsMeasured 살펴본 밤 수(4시간 이상 측정한 밤)
 */
data class CycleEstimate(val minutes: Int?, val nightsUsed: Int, val nightsMeasured: Int)

/**
 * 뒤척임이 늘었다 줄었다 하는 간격으로 수면 주기를 대략 추정한다.
 *
 * 얕은 잠·렘수면 쪽에서 뒤척임이 늘고 깊은 잠에서 줄어드는 일이 한 주기마다 되풀이된다고 보고,
 * 하룻밤 뒤척임 그래프를 시간만큼 밀어서 자기 자신과 가장 잘 겹치는 간격(자기상관)을 찾는다.
 * 뇌파가 아니라 폰 진동만 보므로 대략적인 값이다. 여러 밤의 가운데 값(중앙값)을 써서 들쭉날쭉함을 줄인다.
 */
object CycleEstimator {
    /** 이보다 짧게 측정한 밤은 주기를 여러 번 담지 못해 쓰지 않는다. */
    const val MIN_NIGHT_MINUTES = 4 * 60
    /** 이만큼 밤이 모여야 결과를 보여 준다. */
    const val MIN_NIGHTS = 3
    /** 최근 이만큼의 밤만 본다(생활이 바뀌면 따라가도록). */
    const val MAX_NIGHTS = 14
    const val MIN_CYCLE = 70
    const val MAX_CYCLE = 120

    /** 잠드는 동안의 뒤척임은 주기와 상관없으니 앞부분은 뺀다. */
    private const val SKIP_START_MINUTES = 20
    /** 10분 정도로 부드럽게 해서 한두 번 뒤척임에 덜 흔들리게. */
    private const val SMOOTH_MINUTES = 10
    /** 이 정도는 겹쳐야 "되풀이된다"고 본다. */
    private const val MIN_CORRELATION = 0.1

    /** 하룻밤의 주기(분). 찾지 못하면 null. */
    fun estimateNight(spikes: List<Int>, epochMillis: Long = EpochAccumulator.EPOCH_MILLIS): Int? {
        val epochMinutes = epochMillis / 60_000.0
        if (spikes.size * epochMinutes < MIN_NIGHT_MINUTES) return null
        val skip = (SKIP_START_MINUTES / epochMinutes).roundToInt()
        // 크게 뒤척인 몇 번(깸)이 결과를 좌우하지 않게 로그로 눌러 준다.
        val raw = spikes.drop(skip).map { ln(1.0 + it) }
        val x = smooth(raw, (SMOOTH_MINUTES / epochMinutes / 2).roundToInt())
        val mean = x.average()
        val centered = x.map { it - mean }
        val variance = centered.sumOf { it * it } / centered.size
        if (variance < 1e-9) return null // 밤새 전혀 안 움직였거나 똑같이 움직임

        val minLag = (MIN_CYCLE / epochMinutes).roundToInt()
        val maxLag = (MAX_CYCLE / epochMinutes).roundToInt()
        if (maxLag >= centered.size / 2) return null
        val r = (minLag - 1..maxLag + 1).associateWith { lag -> correlation(centered, lag, variance) }
        // 범위 안의 봉우리(양옆보다 큰 곳) 중 가장 잘 겹치는 간격.
        val best = (minLag..maxLag)
            .filter { lag -> r.getValue(lag) >= r.getValue(lag - 1) && r.getValue(lag) >= r.getValue(lag + 1) }
            .maxByOrNull { r.getValue(it) }
            ?: return null
        if (r.getValue(best) < MIN_CORRELATION) return null
        return (best * epochMinutes).roundToInt()
    }

    /** 여러 밤의 값을 합친다. [nightsMeasured]는 화면 안내용(살펴본 밤 수). */
    fun combine(perNight: List<Int>, nightsMeasured: Int): CycleEstimate {
        if (perNight.size < MIN_NIGHTS) return CycleEstimate(null, perNight.size, nightsMeasured)
        val sorted = perNight.sorted()
        val median = if (sorted.size % 2 == 1) {
            sorted[sorted.size / 2].toDouble()
        } else {
            (sorted[sorted.size / 2 - 1] + sorted[sorted.size / 2]) / 2.0
        }
        // 5분 단위로: 1~2분 차이는 의미가 없다.
        val minutes = ((median / 5).roundToInt() * 5).coerceIn(MIN_CYCLE, MAX_CYCLE)
        return CycleEstimate(minutes, perNight.size, nightsMeasured)
    }

    private fun smooth(values: List<Double>, half: Int): List<Double> = values.indices.map { i ->
        val from = (i - half).coerceAtLeast(0)
        val to = (i + half).coerceAtMost(values.lastIndex)
        (from..to).sumOf { values[it] } / (to - from + 1)
    }

    private fun correlation(x: List<Double>, lag: Int, variance: Double): Double {
        val n = x.size - lag
        if (n <= 0) return 0.0
        var sum = 0.0
        for (i in 0 until n) sum += x[i] * x[i + lag]
        return sum / n / variance
    }
}
