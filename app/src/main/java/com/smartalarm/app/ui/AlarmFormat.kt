package com.smartalarm.app.ui

import com.smartalarm.app.alarm.RepeatDays
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalTime
import java.time.ZoneId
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

    /** "내일 오전 7:00", "오늘 오후 1:50", "금 오전 7:00" 같은 날짜+시각. */
    fun dayAndTime(atMillis: Long, nowMillis: Long, is24Hour: Boolean): String {
        val zone = ZoneId.systemDefault()
        val at = Instant.ofEpochMilli(atMillis).atZone(zone)
        val today = Instant.ofEpochMilli(nowMillis).atZone(zone).toLocalDate()
        val day = when (at.toLocalDate()) {
            today -> "오늘"
            today.plusDays(1) -> "내일"
            else -> dayShort(at.dayOfWeek)
        }
        return "$day ${time(at.hour, at.minute, is24Hour)}"
    }

    /** "1시간 45분", "20분" 같은 길이. */
    fun duration(minutes: Int): String {
        val h = minutes / 60
        val m = minutes % 60
        return when {
            h == 0 -> "${m}분"
            m == 0 -> "${h}시간"
            else -> "${h}시간 ${m}분"
        }
    }

    /** "7시간 20분 뒤" 같은 남은 시간. 분 단위는 올림해서 "0분 뒤"가 나오지 않게 한다. */
    fun remaining(triggerAtMillis: Long, nowMillis: Long): String {
        val totalMinutes = ((triggerAtMillis - nowMillis + 59_999) / 60_000).coerceAtLeast(1)
        // Duration.toHoursPart()는 안드로이드 12부터 있어서 그 아래 폰에서는 앱이 튕긴다. 직접 나눈다.
        val days = totalMinutes / (24 * 60)
        val hours = totalMinutes / 60 % 24
        val minutes = totalMinutes % 60
        return buildString {
            if (days > 0) append("${days}일 ")
            if (hours > 0) append("${hours}시간 ")
            if (minutes > 0 || (days == 0L && hours == 0L)) append("${minutes}분 ")
            append("뒤")
        }.replace("  ", " ")
    }
}
