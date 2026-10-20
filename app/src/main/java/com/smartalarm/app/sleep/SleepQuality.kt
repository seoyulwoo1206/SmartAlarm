package com.smartalarm.app.sleep

import kotlin.math.roundToInt

// 안드로이드 API에 의존하지 않는 순수 Kotlin 로직. (나중에 iOS와 공유할 수 있게)

/** 점수의 한 항목. 화면에서 "왜 이 점수인지" 보여 주는 데 쓴다. */
data class ScorePart(val label: String, val points: Int, val max: Int, val detail: String)

/** 하룻밤 분석 결과. */
data class NightReport(
    val startMillis: Long,
    val endMillis: Long,
    /** 누워 있던 전체 시간. */
    val inBedMinutes: Int,
    /** 잠드는 데 걸린 시간(추정). */
    val fallAsleepMinutes: Int,
    /** 잠든 뒤 실제로 잔 시간(깬 구간 제외, 추정). */
    val asleepMinutes: Int,
    /** 잠든 뒤 깬 횟수(추정). */
    val awakenings: Int,
    val deepPercent: Int,
    /** 수면의 질 점수 0~100. 측정이 너무 짧으면 null. */
    val score: Int?,
    val parts: List<ScorePart>,
)

/**
 * 수면의 질 점수(추정치). 항목별 점수를 더한다.
 * - 잠잔 시간 40점: 7~9시간 만점
 * - 잠드는 데 걸린 시간 15점: 15분 이내 만점
 * - 밤중에 깬 횟수 20점: 0번 만점, 1번마다 -5
 * - 깊은 잠 비율 25점: 40% 이상 만점
 */
object SleepQuality {
    const val MIN_SCORED_MINUTES = 3 * 60
    private const val EPOCH_MINUTES = EpochAccumulator.EPOCH_MILLIS / 60_000.0

    /** 이만큼(10분) 연속으로 "깸"이 없으면 잠든 것으로 본다. */
    private const val ONSET_QUIET_EPOCHS = 20

    fun analyze(startMillis: Long, endMillis: Long, spikes: List<Int>): NightReport {
        val stages = SleepStages.estimate(spikes)
        val inBed = ((endMillis - startMillis) / 60_000).toInt()

        val onsetIndex = findOnset(stages)
        val afterOnset = if (onsetIndex == null) emptyList() else stages.drop(onsetIndex)
        val fallAsleep = if (onsetIndex == null) inBed else (onsetIndex * EPOCH_MINUTES).roundToInt()
        val awakeAfterOnset = afterOnset.count { it == SleepStage.AWAKE }
        val asleep = ((afterOnset.size - awakeAfterOnset) * EPOCH_MINUTES).roundToInt()
        val awakenings = countRuns(afterOnset, SleepStage.AWAKE)
        val deepPercent = if (afterOnset.isEmpty()) 0 else afterOnset.count { it == SleepStage.DEEP } * 100 / afterOnset.size

        val parts = listOf(
            durationPart(asleep),
            latencyPart(fallAsleep),
            awakeningsPart(awakenings),
            deepPart(deepPercent),
        )
        val score = if (inBed < MIN_SCORED_MINUTES) null else parts.sumOf { it.points }
        return NightReport(startMillis, endMillis, inBed, fallAsleep, asleep, awakenings, deepPercent, score, parts)
    }

    private fun findOnset(stages: List<SleepStage>): Int? {
        if (stages.size < ONSET_QUIET_EPOCHS) return null
        for (i in 0..stages.size - ONSET_QUIET_EPOCHS) {
            if ((i until i + ONSET_QUIET_EPOCHS).none { stages[it] == SleepStage.AWAKE }) return i
        }
        return null
    }

    private fun countRuns(stages: List<SleepStage>, stage: SleepStage): Int {
        var runs = 0
        var inRun = false
        for (s in stages) {
            if (s == stage && !inRun) runs++
            inRun = s == stage
        }
        return runs
    }

    private fun hm(minutes: Int) = "${minutes / 60}시간 ${minutes % 60}분"

    internal fun durationPart(asleepMinutes: Int): ScorePart {
        val h = asleepMinutes / 60.0
        val points = when {
            h < 3 -> 0.0
            h < 7 -> (h - 3) / 4 * 40
            h <= 9 -> 40.0
            else -> (40 - (h - 9) * 10).coerceAtLeast(25.0)
        }.roundToInt()
        return ScorePart("잠잔 시간", points, 40, "${hm(asleepMinutes)} (7~9시간이면 만점)")
    }

    internal fun latencyPart(fallAsleepMinutes: Int): ScorePart {
        val points = when {
            fallAsleepMinutes <= 15 -> 15.0
            fallAsleepMinutes >= 45 -> 0.0
            else -> 15 * (45 - fallAsleepMinutes) / 30.0
        }.roundToInt()
        return ScorePart("잠드는 데 걸린 시간", points, 15, "${fallAsleepMinutes}분 (15분 이내면 만점)")
    }

    internal fun awakeningsPart(awakenings: Int): ScorePart =
        ScorePart("밤중에 깬 횟수", (20 - awakenings * 5).coerceAtLeast(0), 20, "${awakenings}번 (0번이면 만점)")

    internal fun deepPart(deepPercent: Int): ScorePart =
        ScorePart(
            "깊은 잠 비율",
            (deepPercent.coerceAtMost(40) * 25 / 40.0).roundToInt(),
            25,
            "$deepPercent% (40% 이상이면 만점)",
        )
}
