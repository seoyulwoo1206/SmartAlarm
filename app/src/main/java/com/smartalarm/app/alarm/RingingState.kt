package com.smartalarm.app.alarm

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

data class RingingAlarm(val alarmId: Long, val startedAtMillis: Long, val label: String = "")

/** 지금 울리고 있는 알람. 알람 화면은 이 값이 null이 되면 스스로 닫힌다. */
object RingingState {
    private val _current = MutableStateFlow<RingingAlarm?>(null)
    val current: StateFlow<RingingAlarm?> = _current.asStateFlow()

    internal fun set(alarm: RingingAlarm?) {
        _current.value = alarm
    }
}
