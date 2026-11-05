package com.smartalarm.app.sleep

import com.smartalarm.app.alarm.RepeatDays
import com.smartalarm.app.alarm.nextTriggerTime
import java.time.LocalTime
import java.time.ZonedDateTime
import java.time.temporal.ChronoUnit

// 안드로이드 API에 의존하지 않는 순수 Kotlin 로직. (나중에 iOS와 공유할 수 있게)

/** 추천 기상 시각 하나. */
data class WakeOption(
    val wakeAt: ZonedDateTime,
    val cycles: Int,
    /** 잠든 뒤부터 일어날 때까지(잠드는 시간 제외). */
    val sleepMinutes: Int,
) {
    val isRecommended: Boolean get() = cycles == SleepCycle.RECOMMENDED_CYCLES
}

/** 추천 취침 시각 하나. */
data class BedtimeOption(
    val bedtime: ZonedDateTime,
    val cycles: Int,
    val sleepMinutes: Int,
) {
    val isRecommended: Boolean get() = cycles == SleepCycle.RECOMMENDED_CYCLES
}

/**
 * 수면 주기에 맞춘 기상 시각 계산. 기본은 90분 주기.
 * 90분·15분은 흔히 쓰는 평균값일 뿐, 사람마다 다르다. 측정 기록이 쌓이면 [CycleEstimator]로 추정한 주기를 쓸 수 있다.
 */
object SleepCycle {
    const val CYCLE_MINUTES = 90
    const val FALL_ASLEEP_MINUTES = 15
    const val RECOMMENDED_CYCLES = 5
    val CYCLE_COUNTS = 3..6

    fun wakeOptions(
        bedtime: ZonedDateTime,
        fallAsleepMinutes: Int = FALL_ASLEEP_MINUTES,
        cycleMinutes: Int = CYCLE_MINUTES,
    ): List<WakeOption> {
        val asleepAt = bedtime.truncatedTo(ChronoUnit.MINUTES).plusMinutes(fallAsleepMinutes.toLong())
        return CYCLE_COUNTS.map { cycles ->
            val sleepMinutes = cycles * cycleMinutes
            WakeOption(asleepAt.plusMinutes(sleepMinutes.toLong()), cycles, sleepMinutes)
        }
    }

    /**
     * 반대 방향: [wakeAt]에 일어나려면 언제 잠자리에 들어야 하는지.
     * 일찍 자는 순(주기가 많은 순)으로 돌려준다.
     */
    fun bedtimeOptions(
        wakeAt: ZonedDateTime,
        fallAsleepMinutes: Int = FALL_ASLEEP_MINUTES,
        cycleMinutes: Int = CYCLE_MINUTES,
    ): List<BedtimeOption> {
        val wake = wakeAt.truncatedTo(ChronoUnit.MINUTES)
        return CYCLE_COUNTS.reversed().map { cycles ->
            val sleepMinutes = cycles * cycleMinutes
            BedtimeOption(wake.minusMinutes((sleepMinutes + fallAsleepMinutes).toLong()), cycles, sleepMinutes)
        }
    }

    /** 고른 기상 시각(시:분)을 지금 이후 가장 가까운 그 시각으로 바꾼다. */
    fun resolveWakeTime(time: LocalTime, now: ZonedDateTime): ZonedDateTime =
        nextTriggerTime(time.hour, time.minute, RepeatDays.NONE, now)

    /**
     * 사용자가 고른 "잠자리에 드는 시각"(시:분)을 실제 날짜로 바꾼다.
     * 오늘 그 시각이 이미 1시간 넘게 지났으면 내일로 본다.
     * (예: 밤 11시 50분에 "0시 30분"을 고르면 내일 0시 30분)
     */
    fun resolveBedtime(time: LocalTime, now: ZonedDateTime): ZonedDateTime {
        val today = now.with(time).truncatedTo(ChronoUnit.MINUTES)
        return if (today.isBefore(now.minusHours(1))) today.plusDays(1) else today
    }
}
