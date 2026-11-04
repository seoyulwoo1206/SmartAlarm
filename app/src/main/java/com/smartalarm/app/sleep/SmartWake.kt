package com.smartalarm.app.sleep

// 안드로이드 API에 의존하지 않는 순수 Kotlin 로직. (나중에 iOS와 공유할 수 있게)

/**
 * 스마트 알람: 기상 시각 직전 [windowMinutes]분 안에서 얕은 잠으로 보이면 일찍 깨운다.
 * 기상 시각 자체의 알람은 항상 따로 예약돼 있어서, 여기서 판단을 못 해도 그 시각에는 울린다.
 */
object SmartWake {
    const val DEFAULT_WINDOW_MINUTES = 30
    val WINDOW_CHOICES = listOf(15, 30, 45)

    /** 최근 1분(30초 칸 2개) 동안의 뒤척임이 이 이상이면 얕은 잠으로 본다. 처음 값, 실제 데이터로 조정 예정. */
    const val LIGHT_SLEEP_SPIKES = 3
    const val RECENT_EPOCHS = 2

    /** 이보다 오래된 30초 칸은 "최근"으로 보지 않는다(센서가 멈췄다 돌아온 경우). */
    const val RECENT_MAX_AGE_MS = 90_000L

    /** 측정 시작 직후의 뒤척임(자리 잡기)은 얕은 잠이 아니므로, 이 시간 동안은 일찍 깨우지 않는다. */
    const val MIN_TRACKED_MINUTES = 20

    fun inWindow(nowMillis: Long, targetMillis: Long, windowMinutes: Int): Boolean =
        windowMinutes > 0 &&
            nowMillis >= targetMillis - windowMinutes * 60_000L &&
            nowMillis < targetMillis

    /**
     * @param recentSpikes 30초 칸마다의 뒤척임 수, 오래된 것부터.
     * @param minSpikes 얕은 잠으로 볼 최소 뒤척임(설정에서 조절).
     * @param trackedMinutes 측정을 시작한 지 몇 분 됐는지.
     */
    fun shouldWake(
        recentSpikes: List<Int>,
        nowMillis: Long,
        targetMillis: Long,
        windowMinutes: Int,
        minSpikes: Int = LIGHT_SLEEP_SPIKES,
        trackedMinutes: Int = Int.MAX_VALUE,
    ): Boolean =
        trackedMinutes >= MIN_TRACKED_MINUTES &&
            inWindow(nowMillis, targetMillis, windowMinutes) &&
            recentSpikes.takeLast(RECENT_EPOCHS).sum() >= minSpikes
}
