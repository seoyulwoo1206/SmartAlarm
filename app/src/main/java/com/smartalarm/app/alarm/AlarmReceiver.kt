package com.smartalarm.app.alarm

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log

/** AlarmManager가 예약 시각에 깨우면 호출된다. 바로 울림 서비스를 시작한다. */
class AlarmReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != ACTION_FIRE) return
        val alarmId = intent.getLongExtra(EXTRA_ALARM_ID, -1L)
        Log.i(TAG, "알람 발생: id=$alarmId")
        AlarmRingingService.start(context, alarmId)
    }

    companion object {
        private const val TAG = "AlarmReceiver"
        const val ACTION_FIRE = "com.smartalarm.app.action.FIRE_ALARM"
        const val EXTRA_ALARM_ID = "alarm_id"
    }
}
