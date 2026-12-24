package com.smartalarm.app.sleep

import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.min

// 안드로이드 API에 의존하지 않는 순수 Kotlin 로직. (나중에 iOS와 공유할 수 있게)

/** 움직임으로 추정한 수면 상태. 뇌파 측정이 아니므로 어디까지나 추정이다. */
enum class SleepStage(val label: String) {
    /** 오래 뒤척임이 없던 시간. 실제로 깊이 잤는지는 알 수 없어서 "조용한 시간"이라고 부른다. */
    DEEP("조용한 시간"),
    /** 뒤척임이 드문드문 이어지던 시간. */
    LIGHT("뒤척인 시간"),
    AWAKE("깸"),
}

/** 분석에 쓰는 30초 칸 하나. */
data class NightEpoch(
    val start: Long,
    val spikes: Int,
    val tiltDeg: Float = Epoch.UNKNOWN_TILT,
    val screenOn: Boolean = false,
    /** 칸 안에서 가장 많이 기운 순간의 각도. 재기 전(DB v5 전) 기록은 모름(-1). */
    val maxTiltDeg: Float = Epoch.UNKNOWN_TILT,
)

data class NightSummary(
    val totalMinutes: Int,
    val deepMinutes: Int,
    val lightMinutes: Int,
    val awakeMinutes: Int,
    /** 연달아 움직인 구간을 한 번으로 센 뒤척임 횟수(내 움직임만). */
    val movementEvents: Int,
) {
    val deepPercent: Int get() = if (totalMinutes == 0) 0 else deepMinutes * 100 / totalMinutes
}

/**
 * 내 뒤척임과 주변 진동(2층 침대를 같이 쓰는 룸메이트 등) 구분.
 *
 * - 내가 뒤척이면 매트리스 모양이 바뀌어 폰이 기운 채로 남는다([Epoch.tiltDeg] ≥ [OWN_TILT_DEG]).
 * - 프레임만 흔들리면 폰은 원래 자리로 돌아와 거의 안 기운다 → 주변 진동으로 보고 뺀다.
 *   단, 그날 밤 주변 진동보다 훨씬 크게(그리고 [STRONG_SPIKES] 이상) 흔들리면 기울기가 없어도 내 움직임으로 본다.
 *   (2026-12-01: 40 → 20. 실제 매트리스에서 내 뒤척임이 기울기를 남기는지 확인하지 못했으므로,
 *   1초 넘게 세게 흔들린 칸은 기울기가 없어도 버리지 않는다. 옆 침대 진동은 보통 뒤척임 기준값 아래라 여기까지 안 온다.)
 * - 기울기를 재기 전(DB v4 전) 기록은 예전처럼 흔들림을 그대로 쓴다.
 * - 2026-12-01: 뒤척였다가 제자리로 돌아오면 시작·끝 기울기는 0에 가까워 주변 진동으로 버려졌다.
 *   칸 안에서 가장 많이 기운 순간([NightEpoch.maxTiltDeg])이 [OWN_PEAK_TILT_DEG] 이상이어도 내 움직임으로 본다.
 *   프레임이 잠깐 기우는 것(룸메이트가 돌아누울 때)과 헷갈리지 않게 기준을 더 높게 잡았다(추정값, 실제 데이터로 맞출 것).
 */
object MovementFilter {
    const val OWN_TILT_DEG = 0.3f
    /** 칸 안에서 잠깐이라도 이만큼 기울었으면 내 움직임(제자리로 돌아왔어도). */
    const val OWN_PEAK_TILT_DEG = 1.0f
    /** 이만큼 기울면 폰을 손에 든 것 → 깨어 있음. */
    const val HELD_TILT_DEG = 15f
    const val STRONG_SPIKES = SmartWake.BIG_SPIKES

    /** 그날 밤 주변 진동 크기: 기울기 없이 흔들린 칸들의 상위 10%. 없으면 0. */
    fun ambientLevel(epochs: List<NightEpoch>): Int {
        val external = epochs
            .filter { it.tiltDeg >= 0f && !tilted(it) && it.spikes > 0 && !it.screenOn }
            .map { it.spikes }
            .sorted()
        if (external.isEmpty()) return 0
        return external[min(external.size - 1, (external.size * 0.9).toInt())]
    }

    /** 폰이 기울었는지: 기운 채로 남았거나, 칸 안에서 잠깐이라도 크게 기울었거나. */
    fun tilted(e: NightEpoch): Boolean = e.tiltDeg >= OWN_TILT_DEG || e.maxTiltDeg >= OWN_PEAK_TILT_DEG

    /** 이 칸에서 내 움직임으로 볼 뒤척임 수. 주변 진동이면 0. */
    fun own(e: NightEpoch, ambient: Int): Int = when {
        e.spikes <= 0 -> 0
        e.tiltDeg < 0f -> e.spikes
        tilted(e) -> e.spikes
        e.spikes >= maxOf(STRONG_SPIKES, ambient * 2) -> e.spikes
        else -> 0
    }

    /**
     * 칸마다 내 움직임으로 볼 뒤척임 수. 칸 하나를 판단할 때 주변 진동 크기는 **그 칸을 뺀** 나머지로 잰다.
     * 자기 자신을 넣고 재면, 진동이 적은 밤에는 그 칸이 곧 "주변 진동 크기"가 되어 아무리 세도 2배를 못 넘는다(2026-12-24).
     */
    fun ownSpikes(epochs: List<NightEpoch>): List<Int> {
        val all = ambientLevel(epochs)
        return epochs.mapIndexed { i, e ->
            // 나머지로 다시 재야 결과가 달라질 수 있는 칸(기울기 없이 세게 흔들림)만 다시 잰다.
            val alone = e.spikes >= STRONG_SPIKES && e.tiltDeg >= 0f && !tilted(e)
            own(e, if (alone) ambientLevel(epochs.filterIndexed { j, _ -> j != i }) else all)
        }
    }

    /** 폰을 쓰거나 손에 든 칸 = 확실히 깨어 있음. */
    fun isUsingPhone(e: NightEpoch): Boolean = e.screenOn || e.tiltDeg >= HELD_TILT_DEG
}

/**
 * 측정하는 동안 최근 칸들([size]개 = 1시간)로 주변 진동 크기를 재면서, 새 칸이 내 움직임인지 가린다.
 * 측정 서비스(SleepTrackingService)가 칸을 저장할 때마다 부른다.
 */
class LiveMovementFilter(private val size: Int = 120) {
    private val recent = ArrayDeque<NightEpoch>()

    /** @return 새 칸 [e]에서 내 움직임으로 볼 뒤척임 수. 주변 진동이면 0. */
    fun add(e: NightEpoch): Int {
        // 지금 칸을 넣기 전에 잰다. 넣고 재면 지금 칸이 자기 자신과 비교돼 200번 흔들려도 0이 된다(2026-12-24).
        val own = MovementFilter.own(e, MovementFilter.ambientLevel(recent))
        recent.addLast(e)
        while (recent.size > size) recent.removeFirst()
        return own
    }
}

/**
 * 잠든 뒤 깨어 있던 구간 하나(추정).
 * @property fromIndex 깬 칸.
 * @property toIndex 다시 잠든 칸(이 칸은 포함하지 않음). [untilEnd]면 칸 수와 같다.
 * @property usedPhone 깨어 있는 동안 폰을 쓰거나 들었는지.
 * @property untilEnd 다시 잠들지 않고 측정이 끝날 때까지 깨어 있었는지(= 밤중에 깬 게 아니라 아침에 깬 것).
 */
data class Awakening(
    val fromIndex: Int,
    val toIndex: Int,
    val usedPhone: Boolean,
    val untilEnd: Boolean,
) {
    val epochs: Int get() = toIndex - fromIndex
}

/** 하룻밤 분석 결과. */
data class NightAnalysis(
    val stages: List<SleepStage>,
    /** 그래프용 잠의 깊이(0 = 깸 ~ 1 = 깊은 잠), 부드럽게 이어지도록 다듬은 값. */
    val depth: List<Float>,
    /** 주변 진동을 뺀 내 움직임. */
    val ownSpikes: List<Int>,
    /** 잠든 칸. 끝까지 잠들지 못했으면 null. */
    val onsetIndex: Int?,
    val ambientLevel: Int,
    /** 잠든 뒤 깬 구간들(시각 순). 마지막이 [Awakening.untilEnd]면 아침에 깬 것. */
    val awakenings: List<Awakening> = emptyList(),
    /** 잠든 뒤 폰이 흔들린 칸 수(주변 진동 포함, 폰을 쓴 칸 제외). 폰이 침대에 있었는지 보는 데 쓴다. */
    val shakenEpochs: Int = 0,
) {
    /** 밤중에 깼다가 다시 잠든 것만(아침에 깬 것 제외). */
    val nightAwakenings: List<Awakening> get() = awakenings.filter { !it.untilEnd }
}

/**
 * 30초 칸들로 수면 상태를 추정한다.
 *
 * 1. 주변 진동을 빼고 내 움직임만 남긴다([MovementFilter]).
 * 2. 움직임을 앞뒤 몇 분에 걸쳐 부드럽게 퍼뜨린다(가우시안 평균). 크게 오래 움직이면 "깸".
 * 3. 마지막·다음 움직임에서 멀수록 깊다고 보고 0~1 깊이를 만든다 → 그래프 곡선.
 * 4. 5분보다 짧게 바뀌는 상태는 앞뒤에 합쳐서 띠가 깜빡이지 않게 한다.
 * 5. 처음으로 15분 동안 폰을 안 쓰고 조용해진 때를 잠든 시각으로 보고, 그 전은 "깸"(잠들기 전).
 */
object SleepStages {
    /** 앞뒤 2분 정도로 퍼뜨린 움직임이 이만큼이면 깸(3분 가까이 크게 계속 움직인 정도). */
    const val AWAKE_LEVEL = 1.6
    /** 앞뒤 5분 정도로 퍼뜨린 움직임(뒤척임이 잦은 정도)이 이만큼이면 잠이 아주 얕다. */
    private const val RESTLESS_LEVEL = 0.7
    /** 마지막 움직임에서 이만큼(20분) 지나야 가장 깊어진다 → 골짜기가 완만한 U자가 된다. */
    private const val QUIET_FOR_DEEPEST = 40
    private const val DEEP_DEPTH = 0.75f
    private const val AWAKE_DEPTH = 0.15f
    private const val MIN_RUN = 10
    /** 폰을 쓰지 않은 "깸"은 2분 이상일 때만 따로 보인다. */
    private const val MIN_AWAKE_RUN = 4
    /** 잠든 것으로 보려면 이만큼(15분) 조용해야 한다. */
    const val ONSET_EPOCHS = 30
    private const val ONSET_MAX_POINTS = 2

    fun analyze(epochs: List<NightEpoch>): NightAnalysis {
        val n = epochs.size
        val ambient = MovementFilter.ambientLevel(epochs)
        val own = MovementFilter.ownSpikes(epochs)
        val usingPhone = epochs.map(MovementFilter::isUsingPhone)
        if (n == 0) return NightAnalysis(emptyList(), emptyList(), own, null, ambient)

        val moves = own.map { ln(1.0 + it) }
        val activity = smooth(moves, sigma = 4.0) // 지금 크게 움직이는 중인지(깸)
        val restless = smooth(moves, sigma = 10.0) // 요즘 몇 분 동안 뒤척임이 잦은지(얕은 잠)
        val quiet = quietDistance(own)
        val raw = DoubleArray(n) { i ->
            if (usingPhone[i] || activity[i] >= AWAKE_LEVEL) {
                0.0
            } else {
                // 잠든 상태는 0.25~1: 뒤척임이 잦을수록 얕고, 조용한 시간이 길수록 깊다. 0 근처는 "깸"만.
                val calm = 1.0 - (restless[i] / RESTLESS_LEVEL).coerceIn(0.0, 1.0)
                0.25 + 0.75 * calm * (0.75 + 0.25 * (quiet[i].toDouble() / QUIET_FOR_DEEPEST).coerceAtMost(1.0))
            }
        }
        val depth = smooth(raw.toList(), sigma = 3.0).map { it.toFloat() }

        val onset = findOnset(activity, own, usingPhone)
        val stages = MutableList(n) { i ->
            when {
                onset == null || i < onset -> SleepStage.AWAKE
                usingPhone[i] || activity[i] >= AWAKE_LEVEL || depth[i] < AWAKE_DEPTH -> SleepStage.AWAKE
                depth[i] >= DEEP_DEPTH -> SleepStage.DEEP
                else -> SleepStage.LIGHT
            }
        }
        mergeShortRuns(stages, from = onset ?: n, keep = usingPhone)
        // 그래프도 잠들기 전은 "깸" 높이로. 잠든 시각에서 뚝 떨어지지 않게 한 번 더 부드럽게.
        val shownDepth = smooth(
            depth.mapIndexed { i, d -> if (onset == null || i < onset) minOf(d, AWAKE_DEPTH / 2).toDouble() else d.toDouble() },
            sigma = 2.0,
        ).map { it.toFloat() }
        val shaken = if (onset == null) 0 else (onset until n).count { !usingPhone[it] && epochs[it].spikes >= SmartWake.MOVE_SPIKES }
        return NightAnalysis(stages, shownDepth, own, onset, ambient, findAwakenings(stages, onset, usingPhone), shaken)
    }

    /** 잠든 뒤의 "깸" 구간들. 끝까지 이어지는 마지막 구간은 아침에 깬 것으로 표시한다. */
    private fun findAwakenings(stages: List<SleepStage>, onset: Int?, usingPhone: List<Boolean>): List<Awakening> {
        if (onset == null) return emptyList()
        val found = mutableListOf<Awakening>()
        var i: Int = onset
        while (i < stages.size) {
            if (stages[i] != SleepStage.AWAKE) {
                i++
                continue
            }
            var j = i
            while (j < stages.size && stages[j] == SleepStage.AWAKE) j++
            found += Awakening(i, j, usedPhone = (i until j).any { usingPhone[it] }, untilEnd = j == stages.size)
            i = j
        }
        return found
    }

    /** 예전처럼 뒤척임 수만 있을 때(기울기·화면 정보 없음). */
    fun estimate(spikes: List<Int>): List<SleepStage> = analyze(fromSpikes(spikes)).stages

    fun fromSpikes(spikes: List<Int>, start: Long = 0L): List<NightEpoch> =
        spikes.mapIndexed { i, s -> NightEpoch(start + i * EpochAccumulator.EPOCH_MILLIS, s) }

    fun summarize(spikes: List<Int>, epochMillis: Long = EpochAccumulator.EPOCH_MILLIS): NightSummary =
        summarize(analyze(fromSpikes(spikes)), epochMillis)

    fun summarize(analysis: NightAnalysis, epochMillis: Long = EpochAccumulator.EPOCH_MILLIS): NightSummary {
        val stages = analysis.stages
        val minutesPerEpoch = epochMillis / 60_000.0
        fun minutes(count: Int) = Math.round(count * minutesPerEpoch).toInt()
        val deepCount = stages.count { it == SleepStage.DEEP }
        val lightCount = stages.count { it == SleepStage.LIGHT }
        // 누적값을 반올림해서 나누면 세 값의 합이 항상 전체와 같다.
        val total = minutes(stages.size)
        val deep = minutes(deepCount)
        val light = minutes(deepCount + lightCount) - deep
        var events = 0
        var inEvent = false
        for (s in analysis.ownSpikes) {
            if (s > 0 && !inEvent) events++
            inEvent = s > 0
        }
        return NightSummary(total, deep, light, total - deep - light, events)
    }

    /** 가우시안 가중 평균(앞뒤 3σ). 끝부분은 있는 값만으로 나눠 가장자리가 꺼지지 않게. */
    private fun smooth(values: List<Double>, sigma: Double): DoubleArray {
        val r = (sigma * 3).toInt()
        val w = DoubleArray(2 * r + 1) { k -> exp(-((k - r) * (k - r)) / (2 * sigma * sigma)) }
        val total = w.sum()
        return DoubleArray(values.size) { i ->
            var sum = 0.0
            for (k in -r..r) {
                val v = values.getOrNull(i + k) ?: continue
                sum += v * w[k + r]
            }
            sum / total
        }
    }

    /** 칸마다 가장 가까운 내 움직임까지의 거리(칸 수). 움직임이 없으면 아주 큰 값. */
    private fun quietDistance(own: List<Int>): IntArray {
        val n = own.size
        val far = 10_000
        val d = IntArray(n) { far }
        var last = -far
        for (i in 0 until n) {
            if (own[i] > 0) last = i
            d[i] = i - last
        }
        last = n + far
        for (i in n - 1 downTo 0) {
            if (own[i] > 0) last = i
            d[i] = min(d[i], last - i)
        }
        return d
    }

    private fun findOnset(activity: DoubleArray, own: List<Int>, usingPhone: List<Boolean>): Int? {
        val n = own.size
        val need = min(ONSET_EPOCHS, n)
        for (i in 0..n - need) {
            val end = i + need
            if ((i until end).any { usingPhone[it] || activity[it] >= AWAKE_LEVEL }) continue
            if ((i until end).sumOf { SmartWake.points(own[it]) } > ONSET_MAX_POINTS) continue
            return i
        }
        return null
    }

    /**
     * 짧게 끼어든 상태를 앞(없으면 뒤) 상태로 합친다. 잠들기 전 구간([from] 앞)과
     * 폰을 쓴 칸이 들어 있는 "깸"([keep])은 짧아도 남긴다.
     */
    private fun mergeShortRuns(stages: MutableList<SleepStage>, from: Int, keep: List<Boolean>) {
        repeat(3) {
            var i = from
            while (i < stages.size) {
                var j = i
                while (j < stages.size && stages[j] == stages[i]) j++
                val len = j - i
                val minLen = if (stages[i] == SleepStage.AWAKE) MIN_AWAKE_RUN else MIN_RUN
                val usedPhone = stages[i] == SleepStage.AWAKE && (i until j).any { keep[it] }
                if (len < minLen && !usedPhone) {
                    val replacement = when {
                        i > from -> stages[i - 1]
                        j < stages.size -> stages[j]
                        else -> null
                    }
                    if (replacement != null) for (k in i until j) stages[k] = replacement
                }
                i = j
            }
        }
    }
}
