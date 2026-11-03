package com.smartalarm.app.alarm

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

data class RingingAlarm(
    val alarmId: Long,
    val startedAtMillis: Long,
    val label: String = "",
    /** 스마트 알람이 정해진 시각보다 몇 분 일찍 깨웠는지. 0이면 정시. */
    val earlyMinutes: Int = 0,
    val snoozeMinutes: Int = 5,
    /** 기상 확인에 답이 없어서 한 번 더 울리는 것. 이걸 끄면 더는 확인하지 않는다(무한 반복 방지). */
    val fromWakeCheck: Boolean = false,
)

/** 지금 울리고 있는 알람. 알람 화면은 이 값이 null이 되면 스스로 닫힌다. */
object RingingState {
    private val _current = MutableStateFlow<RingingAlarm?>(null)
    val current: StateFlow<RingingAlarm?> = _current.asStateFlow()

    internal fun set(alarm: RingingAlarm?) {
        _current.value = alarm
    }
}
