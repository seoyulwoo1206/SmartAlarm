package com.smartalarm.app.alarm

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.util.Log
import com.smartalarm.app.MainActivity
import java.util.Date

/**
 * AlarmManager에 알람을 예약/취소한다.
 *
 * setAlarmClock()을 쓰는 이유: 도즈(절전) 모드에서도 정확한 시각에 깨워 주고,
 * 상태바에 알람 아이콘이 표시되어 시스템이 "사용자 알람"으로 취급한다.
 */
object AlarmScheduler {
    private const val TAG = "AlarmScheduler"

    /**
     * @param targetAtMillis 원래 기상 시각. 보통은 [triggerAtMillis]와 같고,
     *   스마트 알람이 일찍 깨울 때만 더 늦은 시각이다(울린 뒤 다음 회차 계산에 쓴다).
     * @return 예약에 성공하면 true. 정확한 알람 권한이 없으면 false.
     */
    fun schedule(
        context: Context,
        alarmId: Long,
        triggerAtMillis: Long,
        targetAtMillis: Long = triggerAtMillis,
    ): Boolean {
        val alarmManager = context.getSystemService(AlarmManager::class.java)
        val info = AlarmManager.AlarmClockInfo(triggerAtMillis, showAppIntent(context))
        return try {
            alarmManager.setAlarmClock(info, fireIntent(context, alarmId, targetAtMillis))
            Log.i(TAG, "예약: id=$alarmId at=${Date(triggerAtMillis)}")
            true
        } catch (e: SecurityException) {
            Log.e(TAG, "예약 실패(정확한 알람 권한 없음): id=$alarmId", e)
            false
        }
    }

    fun cancel(context: Context, alarmId: Long) {
        context.getSystemService(AlarmManager::class.java).cancel(fireIntent(context, alarmId, 0L))
        Log.i(TAG, "취소: id=$alarmId")
    }

    private fun fireIntent(context: Context, alarmId: Long, targetAtMillis: Long): PendingIntent {
        val intent = Intent(context, AlarmReceiver::class.java)
            .setAction(AlarmReceiver.ACTION_FIRE)
            // data를 알람마다 다르게 해서 PendingIntent가 서로 덮어쓰지 않게 한다.
            // (extra는 PendingIntent 구분에 쓰이지 않으므로 취소할 때 값이 달라도 같은 예약을 찾는다)
            .setData(Uri.parse("smartalarm://alarm/$alarmId"))
            .putExtra(AlarmReceiver.EXTRA_ALARM_ID, alarmId)
            .putExtra(AlarmReceiver.EXTRA_TARGET_AT, targetAtMillis)
        return PendingIntent.getBroadcast(
            context,
            alarmId.toInt(),
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }

    /** 상태바의 알람 아이콘을 눌렀을 때 열 화면. */
    private fun showAppIntent(context: Context): PendingIntent =
        PendingIntent.getActivity(
            context,
            0,
            Intent(context, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
}
