package com.smartalarm.app.ui

import com.smartalarm.app.alarm.RepeatDays
import java.time.DayOfWeek
import java.time.Duration
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import java.util.Locale

/** 화면에 보여 줄 글자 만들기. */
object AlarmFormat {
    private val format24 = DateTimeFormatter.ofPattern("HH:mm")
    private val format12 = DateTimeFormatter.ofPattern("a h:mm", Locale.KOREAN)
    private val format12Digits = DateTimeFormatter.ofPattern("h:mm")

    fun time(hour: Int, minute: Int, is24Hour: Boolean): String =
        LocalTime.of(hour, minute).format(if (is24Hour) format24 else format12)

    /** 12시간제 숫자 부분만("7:05"). 오전/오후를 따로 작게 표시할 때. */
    fun time12Digits(hour: Int, minute: Int): String = LocalTime.of(hour, minute).format(format12Digits)

    fun dayShort(day: DayOfWeek): String = when (day) {
        DayOfWeek.MONDAY -> "월"
        DayOfWeek.TUESDAY -> "화"
        DayOfWeek.WEDNESDAY -> "수"
        DayOfWeek.THURSDAY -> "목"
        DayOfWeek.FRIDAY -> "금"
        DayOfWeek.SATURDAY -> "토"
        DayOfWeek.SUNDAY -> "일"
    }

    fun repeat(mask: Int): String = when (mask) {
        RepeatDays.NONE -> "한 번"
        RepeatDays.EVERY_DAY -> "매일"
        RepeatDays.WEEKDAYS -> "평일"
        RepeatDays.WEEKEND -> "주말"
        else -> DayOfWeek.entries.filter { RepeatDays.contains(mask, it) }.joinToString(" ") { dayShort(it) }
    }

    /** "7시간 20분 뒤" 같은 남은 시간. 분 단위는 올림해서 "0분 뒤"가 나오지 않게 한다. */
    fun remaining(triggerAtMillis: Long, nowMillis: Long): String {
        val totalMinutes = ((triggerAtMillis - nowMillis + 59_999) / 60_000).coerceAtLeast(1)
        val d = Duration.ofMinutes(totalMinutes)
        val days = d.toDays()
        val hours = d.toHoursPart()
        val minutes = d.toMinutesPart()
        return buildString {
            if (days > 0) append("${days}일 ")
            if (hours > 0) append("${hours}시간 ")
            if (minutes > 0 || (days == 0L && hours == 0)) append("${minutes}분 ")
            append("뒤")
        }.replace("  ", " ")
    }
}
