package com.smartalarm.app.sleep

import kotlin.math.ceil
import kotlin.math.sqrt

// 안드로이드 API에 의존하지 않는 순수 Kotlin 로직. (나중에 iOS와 공유할 수 있게)

/** 연속한 가속도 측정값 사이의 변화량(벡터 크기). 중력은 빠지고 흔들림만 남는다. */
class DeltaTracker {
    private var previous: FloatArray? = null

    /** @return 직전 값과의 차이. 첫 값이면 null. */
    fun next(x: Float, y: Float, z: Float): Float? {
        val p = previous
        previous = floatArrayOf(x, y, z)
        if (p == null) return null
        val dx = x - p[0]
        val dy = y - p[1]
        val dz = z - p[2]
        return sqrt(dx * dx + dy * dy + dz * dz)
    }
}

data class CalibrationResult(
    /** 추천 뒤척임 기준(m/s²). */
    val threshold: Float,
    /** 옆 침대 진동의 거의 최댓값(상위 0.5%). */
    val othersPeak: Float,
    /** 내 뒤척임의 강한 정도(상위 5%). 재지 않았으면 null. */
    val ownLevel: Float?,
    /** 내 뒤척임과 남의 진동이 충분히 구분되는지. 내 뒤척임을 안 쟀으면 true로 본다. */
    val separable: Boolean,
)

/**
 * 룸메이트 진동 보정.
 * 기준 = 옆 침대 진동의 거의 최댓값 × 1.5 (+ 여유 0.02),
 * 단 내 뒤척임을 쟀다면 그 강도의 절반을 넘지 않게(내 뒤척임은 확실히 잡히도록).
 */
object Calibration {
    const val MIN_THRESHOLD = 0.15f
    const val MAX_THRESHOLD = 0.6f
    private const val OTHERS_MARGIN = 1.5f
    private const val OTHERS_PAD = 0.02f
    private const val OWN_RATIO = 0.5f

    fun suggest(othersDeltas: List<Float>, ownDeltas: List<Float>? = null): CalibrationResult {
        val othersPeak = percentile(othersDeltas, 0.995)
        var threshold = (othersPeak * OTHERS_MARGIN + OTHERS_PAD).coerceIn(MIN_THRESHOLD, MAX_THRESHOLD)

        val ownLevel = ownDeltas?.takeIf { it.isNotEmpty() }?.let { percentile(it, 0.95) }
        var separable = true
        if (ownLevel != null) {
            val ownCap = ownLevel * OWN_RATIO
            if (ownCap < threshold) {
                // 남의 진동을 다 거르면 내 뒤척임까지 놓친다 → 내 뒤척임을 우선한다.
                separable = false
                threshold = ownCap.coerceIn(MIN_THRESHOLD, MAX_THRESHOLD)
            }
        }
        return CalibrationResult(roundTo005(threshold), othersPeak, ownLevel, separable)
    }

    /** 슬라이더 눈금(0.05)에 맞춰 올림. */
    private fun roundTo005(v: Float): Float =
        (ceil(v * 20f - 1e-4f) / 20f).coerceIn(MIN_THRESHOLD, MAX_THRESHOLD)

    fun percentile(values: List<Float>, p: Double): Float {
        if (values.isEmpty()) return 0f
        val sorted = values.sorted()
        val index = ((sorted.size - 1) * p).toInt().coerceIn(0, sorted.size - 1)
        return sorted[index]
    }
}
