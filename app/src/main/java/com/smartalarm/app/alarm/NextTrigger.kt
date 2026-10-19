package com.smartalarm.app.alarm

import java.time.DayOfWeek
import java.time.LocalTime
import java.time.ZonedDateTime

// 안드로이드 API에 의존하지 않는 순수 Kotlin 로직. (나중에 iOS와 공유할 수 있게)

/** 요일 반복 비트마스크. 월요일=bit0 … 일요일=bit6. 0이면 반복 없음(한 번만). */
object RepeatDays {
    const val NONE = 0
    const val WEEKDAYS = 0b0011111
    const val WEEKEND = 0b1100000
    const val EVERY_DAY = 0b1111111

    fun bit(day: DayOfWeek): Int = 1 shl (day.value - 1)

    fun contains(mask: Int, day: DayOfWeek): Boolean = mask and bit(day) != 0

    fun toggle(mask: Int, day: DayOfWeek): Int = mask xor bit(day)
}

/**
 * [now] 이후(같은 시각 제외)로 가장 가까운 알람 시각을 돌려준다.
 * 반복 요일이 없으면 오늘 그 시각, 이미 지났으면 내일 그 시각.
 */
fun nextTriggerTime(hour: Int, minute: Int, repeatDays: Int, now: ZonedDateTime): ZonedDateTime {
    val time = LocalTime.of(hour, minute)
    for (offset in 0L..7L) {
        val date = now.toLocalDate().plusDays(offset)
        if (repeatDays != RepeatDays.NONE && !RepeatDays.contains(repeatDays, date.dayOfWeek)) continue
        val candidate = ZonedDateTime.of(date, time, now.zone)
        if (candidate.isAfter(now)) return candidate
    }
    // 반복 요일이 하나라도 있으면 8일 안에 반드시 찾으므로 여기 올 수 없다.
    error("다음 알람 시각을 찾지 못함: $hour:$minute days=$repeatDays")
}
