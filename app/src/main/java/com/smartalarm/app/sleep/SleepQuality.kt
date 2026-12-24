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
    /** 잠든 뒤 깼다가 다시 잠든 횟수(추정). 아침에 깨서 측정 끝까지 깨어 있던 것은 세지 않는다. */
    val awakenings: Int,
    /** 수면의 질 점수 0~100. 측정이 너무 짧거나, 폰이 침대에 없었던 것 같거나, 잠든 시각을 못 찾았으면 null. */
    val score: Int?,
    val parts: List<ScorePart>,
    /** 밤새 폰이 거의 흔들리지 않음 → 점수 대신 "폰이 침대에 있었는지 확인해 주세요". */
    val barelyMoved: Boolean = false,
    /** 15분 조용한 때가 한 번도 없어서 잠든 시각을 찾지 못함 → 점수 대신 그렇게 알려 준다. */
    val neverAsleep: Boolean = false,
)

/**
 * 수면의 질 점수(추정치). 항목별 점수를 더한다.
 * - 잠잔 시간 53점: 8~10시간 만점(10대 권장 수면 시간)
 * - 잠드는 데 걸린 시간 20점: 15분 이내 만점
 * - 밤중에 깬 횟수 27점: 0번 만점, 4번이면 0점 (깼다가 다시 잠든 것만. 아침에 미리 깬 것은 세지 않음)
 *
 * 2026-12-24 "조용한 시간 비율"(25점)을 뺐다: 안 움직일수록 점수가 올라서, 실제로 깊이 잤는지 모르면서
 * 좋은 밤처럼 보이게 했다. 남은 세 항목을 예전 비율(40:15:20) 그대로 100점에 맞췄다. 조용한 시간은 숫자로만 보여 준다.
 *
 * 밤새 폰이 거의 흔들리지 않았으면([MIN_SHAKEN_PER_HOUR]) 점수를 내지 않는다. 아무도 안 잔 책상 위 폰이
 * "가만히 잘 잔 밤"으로 보여 100점이 나왔다(2026-12-24).
 * 잠든 시각을 못 찾은 밤도 내지 않는다. "깬 횟수 0번"이 만점으로 들어가 27점이 나왔다.
 */
object SleepQuality {
    const val MIN_SCORED_MINUTES = 3 * 60
    private const val DURATION_MAX = 53
    private const val LATENCY_MAX = 20
    private const val AWAKENINGS_MAX = 27

    /**
     * 잠든 뒤 흔들린 30초 칸이 한 시간에 이보다 적으면 폰이 침대에 없었을 수 있다(추정값, 실제 밤 기록으로 맞출 것).
     * 내 뒤척임인지 옆 침대 진동인지는 가리지 않는다: 침대 위라면 어느 쪽이든 조금은 흔들린다.
     */
    const val MIN_SHAKEN_PER_HOUR = 1.0
    private const val EPOCH_MINUTES = EpochAccumulator.EPOCH_MILLIS / 60_000.0

    fun analyze(startMillis: Long, endMillis: Long, spikes: List<Int>): NightReport =
        analyze(startMillis, endMillis, SleepStages.analyze(SleepStages.fromSpikes(spikes, startMillis)))

    /** 잠든 시각은 [SleepStages.analyze]가 정한다(15분 동안 폰을 안 쓰고 조용해진 때). */
    fun analyze(startMillis: Long, endMillis: Long, analysis: NightAnalysis): NightReport {
        val stages = analysis.stages
        val inBed = ((endMillis - startMillis) / 60_000).toInt()

        val onsetIndex = analysis.onsetIndex
        val afterOnset = if (onsetIndex == null) emptyList() else stages.drop(onsetIndex)
        val fallAsleep = if (onsetIndex == null) inBed else (onsetIndex * EPOCH_MINUTES).roundToInt()
        val awakeAfterOnset = afterOnset.count { it == SleepStage.AWAKE }
        val asleep = ((afterOnset.size - awakeAfterOnset) * EPOCH_MINUTES).roundToInt()
        // 알람 전에 미리 깨서 누워 있던 것은 "밤중에 깬 것"이 아니라 그냥 일어난 것이라 세지 않는다(2026-12-01).
        val awakenings = analysis.nightAwakenings.size

        val parts = listOf(
            durationPart(asleep),
            latencyPart(fallAsleep),
            awakeningsPart(awakenings),
        )
        val longEnough = inBed >= MIN_SCORED_MINUTES
        val hoursAfterOnset = afterOnset.size * EPOCH_MINUTES / 60
        val barelyMoved = longEnough && onsetIndex != null && analysis.shakenEpochs < hoursAfterOnset * MIN_SHAKEN_PER_HOUR
        val neverAsleep = longEnough && onsetIndex == null
        val score = if (!longEnough || barelyMoved || neverAsleep) null else parts.sumOf { it.points }
        return NightReport(startMillis, endMillis, inBed, fallAsleep, asleep, awakenings, score, parts, barelyMoved, neverAsleep)
    }

    private fun hm(minutes: Int) = "${minutes / 60}시간 ${minutes % 60}분"

    internal fun durationPart(asleepMinutes: Int): ScorePart {
        val h = asleepMinutes / 60.0
        val ratio = when {
            h < 3 -> 0.0
            h < 8 -> (h - 3) / 5
            h <= 10 -> 1.0
            else -> (1 - (h - 10) / 4).coerceAtLeast(0.625)
        }
        val points = (DURATION_MAX * ratio).roundToInt()
        return ScorePart("잠잔 시간", points, DURATION_MAX, "${hm(asleepMinutes)} (8~10시간이면 만점)")
    }

    internal fun latencyPart(fallAsleepMinutes: Int): ScorePart {
        val points = when {
            fallAsleepMinutes <= 15 -> LATENCY_MAX.toDouble()
            fallAsleepMinutes >= 45 -> 0.0
            else -> LATENCY_MAX * (45 - fallAsleepMinutes) / 30.0
        }.roundToInt()
        return ScorePart("잠드는 데 걸린 시간", points, LATENCY_MAX, "${fallAsleepMinutes}분 (15분 이내면 만점)")
    }

    internal fun awakeningsPart(awakenings: Int): ScorePart =
        ScorePart("밤중에 깬 횟수", (AWAKENINGS_MAX * (1 - awakenings / 4.0)).coerceAtLeast(0.0).roundToInt(), AWAKENINGS_MAX, "${awakenings}번 (0번이면 만점)")
}
