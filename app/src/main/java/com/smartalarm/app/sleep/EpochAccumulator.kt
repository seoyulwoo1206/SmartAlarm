package com.smartalarm.app.sleep

import kotlin.math.acos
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
    /**
     * 이 30초 동안 폰이 기울어진 최대 각도(도). 내가 뒤척이면 매트리스가 눌려 폰이 기울고,
     * 침대 프레임만 흔들리면(룸메이트) 거의 안 기운다. 예전 기록은 [UNKNOWN_TILT].
     */
    val tiltDeg: Float = UNKNOWN_TILT,
    /** 이 30초 동안 폰 화면을 쓰고 있었는지(= 깨어 있음). */
    val screenOn: Boolean = false,
    /**
     * 이 30초 안에서 폰이 가장 많이 기울었던 순간의 각도(도). [tiltDeg]는 칸의 시작과 끝만 비교해서,
     * 뒤척였다가 제자리로 돌아오면 0에 가깝다. 이 값은 그런 움직임도 잡는다. 예전 기록은 [UNKNOWN_TILT].
     */
    val maxTiltDeg: Float = UNKNOWN_TILT,
) {
    companion object {
        const val UNKNOWN_TILT = -1f
    }
}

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
    private val deltas = DeltaTracker()
    private val tilt = TiltTracker()
    @Volatile
    private var screenOn = false
    private var epochStart = -1L
    private var count = 0
    private var sum = 0.0
    private var maxDelta = 0f
    private var spikes = 0

    /**
     * 측정값 하나를 더한다. 에포크 경계를 넘으면 끝난 에포크를 돌려준다.
     * @param countMovement false면 흔들림을 세지 않는다(알람이 울리며 폰이 진동하는 동안). 기울기는 계속 잰다.
     */
    fun add(timeMillis: Long, x: Float, y: Float, z: Float, countMovement: Boolean = true): Epoch? {
        if (epochStart < 0) epochStart = floorToEpoch(timeMillis)
        var finished: Epoch? = null
        if (timeMillis >= epochStart + epochMillis) {
            finished = current()
            reset(floorToEpoch(timeMillis))
        }

        tilt.add(x, y, z)
        val delta = deltas.next(x, y, z)
        if (delta != null) {
            count++
            if (countMovement) {
                sum += delta
                maxDelta = max(maxDelta, delta)
                if (delta >= spikeThreshold) spikes++
            }
        }
        return finished
    }

    /** 지금 칸에 "화면을 쓰는 중"이라고 표시한다(어느 스레드에서 불러도 다음 칸 계산에 반영). */
    fun markScreenOn() {
        screenOn = true
    }

    /** 측정을 끝낼 때 남은 값을 마지막 에포크로 내보낸다. */
    fun flush(): Epoch? = current().also { reset(-1L) }

    private fun current(): Epoch? =
        if (count == 0) {
            null
        } else {
            Epoch(epochStart, count, (sum / count).toFloat(), maxDelta, spikes, tilt.tiltDeg, screenOn, tilt.maxTiltDeg)
        }

    private fun reset(start: Long) {
        epochStart = start
        count = 0
        sum = 0.0
        maxDelta = 0f
        spikes = 0
        screenOn = false
        tilt.resetReference()
    }

    private fun floorToEpoch(t: Long) = t - t % epochMillis

    companion object {
        const val EPOCH_MILLIS = 30_000L


        /** 처음 값. 실제 침대에서 측정한 데이터로 조정할 예정. */
        const val DEFAULT_SPIKE_THRESHOLD = 0.3f
    }
}

/**
 * 폰의 기울기 변화. 최근 2초 동안의 가속도 평균(= 흔들림이 지워진 중력 방향)을 칸 시작 때와 끝날 때 비교한다.
 * 침대 프레임이 흔들리는 진동은 2초 평균에서 지워지고 원래 자리로 돌아오므로 거의 0,
 * 내가 뒤척여 매트리스 모양이 바뀌면 폰이 기운 채로 남아 값이 생긴다.
 *
 * [maxTiltDeg]는 칸 안에서 가장 많이 기운 순간(2026-12-01 추가): 뒤척이는 동안 매트리스가 눌렸다가
 * 제자리로 돌아와도 값이 남는다.
 */
class TiltTracker(private val window: Int = 40) {
    private val xs = FloatArray(window)
    private val ys = FloatArray(window)
    private val zs = FloatArray(window)
    private var filled = 0
    private var next = 0
    private var reference: FloatArray? = null
    private var peak = 0f

    /** 칸 시작부터 지금까지 가장 많이 기울었던 각도(도). 아직 기준이 없으면 [Epoch.UNKNOWN_TILT]. */
    val maxTiltDeg: Float
        get() = if (reference == null) Epoch.UNKNOWN_TILT else max(peak, tiltDeg)

    private fun mean(): FloatArray? {
        if (filled == 0) return null
        var x = 0f
        var y = 0f
        var z = 0f
        for (i in 0 until filled) {
            x += xs[i]
            y += ys[i]
            z += zs[i]
        }
        return floatArrayOf(x / filled, y / filled, z / filled)
    }

    /** 칸 시작부터 지금까지 기운 각도(도). 아직 값이 없으면 [Epoch.UNKNOWN_TILT]. */
    val tiltDeg: Float
        get() {
            val cur = mean() ?: return Epoch.UNKNOWN_TILT
            val ref = reference ?: return Epoch.UNKNOWN_TILT
            return angleDeg(ref, cur)
        }

    fun add(x: Float, y: Float, z: Float) {
        xs[next] = x
        ys[next] = y
        zs[next] = z
        next = (next + 1) % window
        if (filled < window) filled++
        // 처음 칸은 2초가 다 차면 그때 방향을 기준으로
        if (reference == null && filled == window) reference = mean()
        // 가장 많이 기운 순간: 0.5초(10번)마다만 확인해 계산을 아낀다(2초 평균이라 그 사이엔 거의 안 변한다).
        val ref = reference
        if (ref != null && next % PEAK_EVERY == 0) {
            mean()?.let { peak = max(peak, angleDeg(ref, it)) }
        }
    }

    /** 새 칸을 시작: 지금 방향을 기준으로. */
    fun resetReference() {
        if (filled == window) reference = mean()
        peak = 0f
    }

    companion object {
        private const val PEAK_EVERY = 10

        fun angleDeg(a: FloatArray, b: FloatArray): Float {
            val na = sqrt(a[0] * a[0] + a[1] * a[1] + a[2] * a[2])
            val nb = sqrt(b[0] * b[0] + b[1] * b[1] + b[2] * b[2])
            if (na < 1e-3f || nb < 1e-3f) return 0f
            // 아주 작은 각도도 정확하도록 double로 계산
            val cos = ((a[0].toDouble() * b[0] + a[1].toDouble() * b[1] + a[2].toDouble() * b[2]) / (na.toDouble() * nb))
                .coerceIn(-1.0, 1.0)
            return Math.toDegrees(acos(cos)).toFloat()
        }
    }
}
