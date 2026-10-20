package com.smartalarm.app.sleep

import kotlin.math.abs

// 안드로이드 API에 의존하지 않는 순수 Kotlin 로직. (나중에 iOS와 공유할 수 있게)

/** 움직임으로 추정한 수면 상태. 뇌파 측정이 아니므로 어디까지나 추정이다. */
enum class SleepStage(val label: String) {
    DEEP("깊은 잠"),
    LIGHT("얕은 잠"),
    AWAKE("깸"),
}

data class NightSummary(
    val totalMinutes: Int,
    val deepMinutes: Int,
    val lightMinutes: Int,
    val awakeMinutes: Int,
    /** 연달아 움직인 구간을 한 번으로 센 뒤척임 횟수. */
    val movementEvents: Int,
) {
    val deepPercent: Int get() = if (totalMinutes == 0) 0 else deepMinutes * 100 / totalMinutes
}

/**
 * 30초 에포크마다의 뒤척임 강도(spikeCount)로 수면 상태를 추정한다.
 *
 * 1. 앞뒤 2분(±4 에포크)을 가까울수록 크게 반영해 더한다(순간적인 흔들림에 덜 민감하게).
 * 2. 그 값이 크면 "깸".
 * 3. 앞뒤 5분 안에 움직임이 하나라도 있으면 "얕은 잠", 5분 넘게 완전히 조용하면 "깊은 잠".
 */
object SleepStages {
    private const val WINDOW = 4
    const val AWAKE_SCORE = 40.0
    private const val QUIET_EPOCHS = 10

    fun estimate(spikes: List<Int>): List<SleepStage> = spikes.indices.map { i ->
        val score = (-WINDOW..WINDOW).sumOf { k ->
            val v = spikes.getOrNull(i + k) ?: 0
            v * (1.0 - abs(k) / (WINDOW + 1.0))
        }
        val nearbyMovement = (i - QUIET_EPOCHS..i + QUIET_EPOCHS).any { (spikes.getOrNull(it) ?: 0) > 0 }
        when {
            score >= AWAKE_SCORE -> SleepStage.AWAKE
            nearbyMovement -> SleepStage.LIGHT
            else -> SleepStage.DEEP
        }
    }

    fun summarize(spikes: List<Int>, epochMillis: Long = EpochAccumulator.EPOCH_MILLIS): NightSummary {
        val stages = estimate(spikes)
        val minutesPerEpoch = epochMillis / 60_000.0
        fun minutes(count: Int) = Math.round(count * minutesPerEpoch).toInt()
        val deepCount = stages.count { it == SleepStage.DEEP }
        val lightCount = stages.count { it == SleepStage.LIGHT }
        // 누적값을 반올림해서 나누면 세 값의 합이 항상 전체와 같다.
        val total = minutes(spikes.size)
        val deep = minutes(deepCount)
        val light = minutes(deepCount + lightCount) - deep
        var events = 0
        var inEvent = false
        for (s in spikes) {
            if (s > 0 && !inEvent) events++
            inEvent = s > 0
        }
        return NightSummary(
            totalMinutes = total,
            deepMinutes = deep,
            lightMinutes = light,
            awakeMinutes = total - deep - light,
            movementEvents = events,
        )
    }
}
