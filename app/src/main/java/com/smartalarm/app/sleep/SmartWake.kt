package com.smartalarm.app.sleep

// 안드로이드 API에 의존하지 않는 순수 Kotlin 로직. (나중에 iOS와 공유할 수 있게)

/**
 * 스마트 알람: 기상 시각 직전의 기상 구간(15/30/45분) 안에서 뒤척임이 느껴지면 일찍 깨운다.
 * 잠의 단계를 재는 것이 아니라 폰의 흔들림만 본다.
 *
 * 정시 예약은 회차가 끝날 때까지 따로 남아 있다(com.smartalarm.app.alarm.AlarmRound). 그래서 여기서 판단을 못 해도,
 * 일찍 울린 것을 못 듣고 지나가도 정시에 울린다. 일찍 울렸을 때 직접 끄면 정시에는 울리지 않는다.
 * (2026-12-24 전에는 일찍 깨우면서 정시 예약을 지워 버려서, 못 들으면 그날은 다시 울리지 않았다)
 *
 * 2026-11-10 다시 짬: 예전 기준(최근 1분에 센서 값이 3번 튐 = 0.15초 움직임)은 움찔거림 한 번,
 * 룸메이트 쪽 진동 한 번에도 깨워서, 구간이 시작되자마자 깊은 잠에서도 울렸다.
 * 이제는 "최근 5분 동안 뒤척임이 이어지는 때"(잠이 얕아져 몸을 자주 움직이는 때)를 찾는다.
 *
 * - 30초 칸 하나에서 센서 값이 [MOVE_SPIKES]번 이상 튀면 "움직임" 1점,
 *   [BIG_SPIKES]번 이상이면(돌아눕기처럼 큰 움직임) 2점. 그보다 작은 건 무시.
 * - 최근 5분 점수가 기준([requiredPoints]) 이상이고, 마지막 움직임이 2분 안이면 깨운다
 *   (뒤척임이 끝나고 다시 깊이 잠든 뒤에 깨우지 않게).
 *
 * 2026-12-01 기준 완화(사용자: "제 기능을 못하는 것 같아"): 보통 기준이 3점(큰 움직임 + 작은 움직임)이라
 * 돌아눕기 한 번으로는 안 깨워서 거의 늘 정시에 울렸다. 이제 보통은 2점(돌아눕기 한 번 또는 작은 움직임 두 번).
 */
object SmartWake {
    const val DEFAULT_WINDOW_MINUTES = 30
    val WINDOW_CHOICES = listOf(15, 30, 45)

    /** 판단에 쓰는 최근 30초 칸 수(5분). */
    const val RECENT_EPOCHS = 10

    /** 마지막 움직임이 이 칸 수(2분) 안에 있어야 한다. */
    const val LATEST_MOVE_EPOCHS = 4

    /** 30초 동안 이만큼(약 0.25초 이상) 흔들려야 "움직임"으로 센다. 움찔·외부 진동 한 번은 무시. */
    const val MOVE_SPIKES = 5

    /** 30초 동안 이만큼(약 1초 이상) 흔들리면 돌아눕기 같은 큰 움직임. */
    const val BIG_SPIKES = 20

    /**
     * 설정 "스마트 알람 기준"에 저장된 값(예전부터 2/3/6) → 필요한 점수.
     * 예민: 작은 움직임 한 번이면, 보통: 큰 움직임 한 번(또는 작은 것 2번), 느긋: 큰 움직임 + 작은 움직임.
     */
    const val LEVEL_SENSITIVE = 2
    const val LEVEL_NORMAL = 3
    const val LEVEL_RELAXED = 6
    const val LIGHT_SLEEP_SPIKES = LEVEL_NORMAL // 예전 이름(설정 기본값)

    fun requiredPoints(level: Int): Int = when {
        level <= LEVEL_SENSITIVE -> 1
        level >= LEVEL_RELAXED -> 3
        else -> 2
    }

    /** 가장 최근 칸이 이보다 오래됐으면 센서가 멈춘 것으로 보고 판단하지 않는다. */
    const val LATEST_MAX_AGE_MS = 90_000L

    /** 이보다 오래된 칸은 "최근 5분"에 넣지 않는다. */
    const val RECENT_MAX_AGE_MS = RECENT_EPOCHS * 30_000L + 60_000L

    /** 측정 시작 직후의 뒤척임(자리 잡기)은 얕은 잠이 아니므로, 이 시간 동안은 일찍 깨우지 않는다. */
    const val MIN_TRACKED_MINUTES = 20

    fun inWindow(nowMillis: Long, targetMillis: Long, windowMinutes: Int): Boolean =
        windowMinutes > 0 &&
            nowMillis >= targetMillis - windowMinutes * 60_000L &&
            nowMillis < targetMillis

    /** 30초 칸 하나의 점수. */
    fun points(spikes: Int): Int = when {
        spikes >= BIG_SPIKES -> 2
        spikes >= MOVE_SPIKES -> 1
        else -> 0
    }

    /** 최근 칸들(오래된 것부터)의 점수 합. */
    fun recentPoints(recentSpikes: List<Int>): Int = recentSpikes.takeLast(RECENT_EPOCHS).sumOf(::points)

    /** 최근 칸들만 보고 "뒤척임이 이어지는 중"인지. */
    fun isRestless(recentSpikes: List<Int>, level: Int = LEVEL_NORMAL): Boolean {
        val recent = recentSpikes.takeLast(RECENT_EPOCHS)
        val movedLately = recent.takeLast(LATEST_MOVE_EPOCHS).any { it >= MOVE_SPIKES }
        return movedLately && recent.sumOf(::points) >= requiredPoints(level)
    }

    /**
     * @param recentSpikes 30초 칸마다의 뒤척임 수(센서 값이 기준 이상 튄 횟수), 오래된 것부터. 최근 5분이면 충분하다.
     * @param level 설정의 스마트 알람 기준(2 예민 / 3 보통 / 6 느긋).
     * @param trackedMinutes 측정을 시작한 지 몇 분 됐는지.
     */
    fun shouldWake(
        recentSpikes: List<Int>,
        nowMillis: Long,
        targetMillis: Long,
        windowMinutes: Int,
        level: Int = LEVEL_NORMAL,
        trackedMinutes: Int = Int.MAX_VALUE,
    ): Boolean =
        trackedMinutes >= MIN_TRACKED_MINUTES &&
            inWindow(nowMillis, targetMillis, windowMinutes) &&
            isRestless(recentSpikes, level)
}
