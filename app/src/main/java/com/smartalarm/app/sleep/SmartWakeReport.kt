package com.smartalarm.app.sleep

// 안드로이드 API에 의존하지 않는 순수 Kotlin 로직. (나중에 iOS와 공유할 수 있게)

/** 그날 아침 스마트 알람이 한 일. 정시에 울렸으면 왜 일찍 못 깨웠는지까지. */
enum class SmartWakeOutcome {
    /** 얕은 잠으로 보고 일찍 깨움. */
    EARLY,

    /** 기상 구간 동안 흔들림이 없었음(깊이 잔 것으로 추정). */
    QUIET,

    /** 흔들림은 있었지만 모두 주변 진동(옆 침대 등)으로 봄. */
    AMBIENT_ONLY,

    /** 내 뒤척임이 있었지만 깨울 기준에는 못 미침. */
    NOT_ENOUGH,

    /** 기상 구간에 센서 기록이 절반 넘게 비어 있음(폰이 측정을 멈춤). */
    SENSOR_GAP,

    /** 측정을 시작한 지 얼마 안 돼(자리 잡는 시간) 판단할 틈이 없었음. */
    TOO_SOON,

    /** 수면 측정을 켜지 않음. */
    NOT_TRACKING,

    /** 측정을 켰지만 알람 전에 멈춤(폰이 앱을 강제로 끔, 재부팅). */
    INTERRUPTED,
}

/**
 * 스마트 알람 결과 한 건. 알람이 울리는 화면과 밤별 수면 기록에 보여 준다.
 * 움직임으로 추정한 것이므로 문구는 "~같아서", "~로 봤어요"처럼 단정하지 않는다.
 *
 * @property moves 기상 구간에서 흔들린 30초 칸 수(누구의 움직임이든).
 * @property ambientMoves 그중 주변 진동으로 보고 뺀 칸 수.
 */
data class SmartWakeReport(
    val outcome: SmartWakeOutcome,
    val minutesEarly: Int = 0,
    val moves: Int = 0,
    val ambientMoves: Int = 0,
) {
    val ownMoves: Int get() = moves - ambientMoves

    /** 알람이 울리는 화면·알림에 보일 짧은 한 줄. */
    val alarmLine: String
        get() = when (outcome) {
            SmartWakeOutcome.EARLY -> "얕은 잠 같아서 ${minutesEarly}분 일찍 깨웠어요"
            SmartWakeOutcome.QUIET -> "뒤척임이 없어서 정시에 울렸어요"
            SmartWakeOutcome.AMBIENT_ONLY -> "옆 침대 진동만 느껴져서 정시에 울렸어요"
            SmartWakeOutcome.NOT_ENOUGH -> "뒤척임이 적어서 정시에 울렸어요"
            SmartWakeOutcome.SENSOR_GAP -> "센서 기록이 끊겨서 정시에 울렸어요"
            SmartWakeOutcome.TOO_SOON -> "측정한 지 얼마 안 돼서 정시에 울렸어요"
            SmartWakeOutcome.NOT_TRACKING -> "수면 측정을 안 켜서 정시에 울렸어요"
            SmartWakeOutcome.INTERRUPTED -> "밤사이 측정이 멈춰서 정시에 울렸어요"
        }

    /** 밤별 수면 기록에 보일 설명(시각은 화면에서 따로 붙인다). */
    val detail: String
        get() = when (outcome) {
            SmartWakeOutcome.EARLY ->
                "기상 구간에 뒤척임(또는 폰 사용)이 보여서 얕은 잠으로 봤어요."
            SmartWakeOutcome.QUIET ->
                "기상 구간 동안 뒤척임이 없어서 일찍 깨우지 않았어요."
            SmartWakeOutcome.AMBIENT_ONLY ->
                "기상 구간에 흔들림이 ${moves}번 있었지만 폰이 기울지 않아서 모두 옆 침대 진동으로 봤어요. " +
                    "내가 뒤척인 게 맞다면 폰을 몸 가까이(베개 옆 매트리스 위) 두어 보세요."
            SmartWakeOutcome.NOT_ENOUGH ->
                "기상 구간에 내 뒤척임이 ${ownMoves}번 있었지만" +
                    (if (ambientMoves > 0) "(옆 침대 진동으로 본 ${ambientMoves}번 제외)" else "") +
                    " 깨울 만큼은 아니었어요. 설정의 \"스마트 알람 기준\"을 예민하게 하면 더 쉽게 깨워요."
            SmartWakeOutcome.SENSOR_GAP ->
                "기상 구간에 센서 기록이 절반 넘게 비어 있어요. 폰의 배터리 절약 기능이 측정을 멈췄을 수 있어요."
            SmartWakeOutcome.TOO_SOON ->
                "측정을 시작하고 ${SmartWake.MIN_TRACKED_MINUTES}분이 지나야 일찍 깨워요(자리 잡는 뒤척임을 빼려고요)."
            SmartWakeOutcome.NOT_TRACKING ->
                "수면 측정을 켜야 일찍 깨울 수 있어요."
            SmartWakeOutcome.INTERRUPTED ->
                "밤사이 측정이 멈췄어요. 폰의 배터리 절약 기능이 앱을 끄거나 폰이 재부팅됐을 수 있어요."
        }
}

object SmartWakeReports {
    private const val EPOCH_MS = EpochAccumulator.EPOCH_MILLIS

    /** 주변 진동 크기를 잴 때 보는 시간(측정 서비스와 같게 최근 1시간). */
    private const val AMBIENT_LOOKBACK_MS = 60 * 60_000L

    /** 몇 분 일찍 울렸는지(반올림, 30초 미만은 정시). */
    fun minutesEarly(ringAt: Long, targetAt: Long): Int =
        Math.round((targetAt - ringAt) / 60_000.0).toInt().coerceAtLeast(0)

    /**
     * 측정 기록으로 스마트 알람 결과를 설명한다.
     *
     * @param epochs 그날 밤의 30초 칸들(시각 순).
     * @param trackingStartedAt 측정을 시작한 시각.
     * @param ringAt 알람이 실제로 울린 시각.
     * @param targetAt 정한 기상 시각.
     */
    fun evaluate(
        epochs: List<NightEpoch>,
        trackingStartedAt: Long,
        ringAt: Long,
        targetAt: Long,
        windowMinutes: Int,
    ): SmartWakeReport {
        val early = minutesEarly(ringAt, targetAt)
        val end = if (early > 0) ringAt else targetAt
        // 측정 시작 직후 20분은 판단하지 않으므로 그 뒤부터 본다.
        val from = maxOf(targetAt - windowMinutes * 60_000L, trackingStartedAt + SmartWake.MIN_TRACKED_MINUTES * 60_000L)
        if (early == 0 && end - from < 60_000L) return SmartWakeReport(SmartWakeOutcome.TOO_SOON)

        val ambient = MovementFilter.ambientLevel(epochs.filter { it.start >= end - AMBIENT_LOOKBACK_MS && it.start < end })
        val inWindow = epochs.filter { it.start >= from - EPOCH_MS && it.start < end }
        var moves = 0
        var own = 0
        for (e in inWindow) {
            val usingPhone = MovementFilter.isUsingPhone(e)
            if (usingPhone || e.spikes >= SmartWake.MOVE_SPIKES) moves++
            if (usingPhone || MovementFilter.own(e, ambient) >= SmartWake.MOVE_SPIKES) own++
        }
        val outcome = when {
            early > 0 -> SmartWakeOutcome.EARLY
            inWindow.size < (end - from) / EPOCH_MS / 2 -> SmartWakeOutcome.SENSOR_GAP
            moves == 0 -> SmartWakeOutcome.QUIET
            own == 0 -> SmartWakeOutcome.AMBIENT_ONLY
            else -> SmartWakeOutcome.NOT_ENOUGH
        }
        return SmartWakeReport(outcome, early, moves, moves - own)
    }
}
