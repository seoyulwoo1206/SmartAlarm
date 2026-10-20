package com.smartalarm.app.sleep

import kotlin.math.max
import kotlin.math.sqrt

// 안드로이드 API에 의존하지 않는 순수 Kotlin 로직. (나중에 iOS와 공유할 수 있게)

/**
 * 30초(에포크) 동안의 움직임 요약. 원시 센서 값은 너무 많아서(밤새 수십만 개)
 * 튜닝에 필요한 통계만 저장한다.
 */
data class Epoch(
    val start: Long,
    val sampleCount: Int,
    /** 연속한 두 측정값 사이 가속도 변화량(m/s²)의 평균. */
    val meanDelta: Float,
    val maxDelta: Float,
    /** 변화량이 [EpochAccumulator.spikeThreshold] 이상이었던 횟수 = 뒤척임 강도. */
    val spikeCount: Int,
)

/**
 * 가속도 센서 값을 받아 30초 단위로 묶는다.
 *
 * 움직임 = 직전 측정값과의 차이(벡터 크기). 중력은 계속 같은 방향이라 차이에서 사라지고,
 * 폰이 흔들릴 때만 값이 커진다.
 * [spikeThreshold] 아래의 작은 흔들림(옆 침대·바닥에서 전달된 진동)은 뒤척임으로 세지 않는다.
 */
class EpochAccumulator(
    private val epochMillis: Long = EPOCH_MILLIS,
    val spikeThreshold: Float = DEFAULT_SPIKE_THRESHOLD,
) {
    private var previous: FloatArray? = null
    private var epochStart = -1L
    private var count = 0
    private var sum = 0.0
    private var maxDelta = 0f
    private var spikes = 0

    /** 측정값 하나를 더한다. 에포크 경계를 넘으면 끝난 에포크를 돌려준다. */
    fun add(timeMillis: Long, x: Float, y: Float, z: Float): Epoch? {
        if (epochStart < 0) epochStart = floorToEpoch(timeMillis)
        var finished: Epoch? = null
        if (timeMillis >= epochStart + epochMillis) {
            finished = current()
            reset(floorToEpoch(timeMillis))
        }

        val p = previous
        previous = floatArrayOf(x, y, z)
        if (p != null) {
            val dx = x - p[0]
            val dy = y - p[1]
            val dz = z - p[2]
            val delta = sqrt(dx * dx + dy * dy + dz * dz)
            count++
            sum += delta
            maxDelta = max(maxDelta, delta)
            if (delta >= spikeThreshold) spikes++
        }
        return finished
    }

    /** 측정을 끝낼 때 남은 값을 마지막 에포크로 내보낸다. */
    fun flush(): Epoch? = current().also { reset(-1L) }

    private fun current(): Epoch? =
        if (count == 0) {
            null
        } else {
            Epoch(epochStart, count, (sum / count).toFloat(), maxDelta, spikes)
        }

    private fun reset(start: Long) {
        epochStart = start
        count = 0
        sum = 0.0
        maxDelta = 0f
        spikes = 0
    }

    private fun floorToEpoch(t: Long) = t - t % epochMillis

    companion object {
        const val EPOCH_MILLIS = 30_000L

        /** 처음 값. 실제 침대에서 측정한 데이터로 조정할 예정. */
        const val DEFAULT_SPIKE_THRESHOLD = 0.3f
    }
}
