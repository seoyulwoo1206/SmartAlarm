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
     * 알람의 예약 자리([Slot]) 하나를 건다. 같은 자리에 있던 예약은 바뀐다.
     * @param stopAtMillis 예비 예약([Slot.GUARD])일 때만: 이 시각이 지나면 다시 울리지 않는다.
     * @return 예약에 성공하면 true. 정확한 알람 권한이 없으면 false.
     */
    fun schedule(context: Context, alarmId: Long, r: Reservation, stopAtMillis: Long = 0L): Boolean {
        val alarmManager = context.getSystemService(AlarmManager::class.java)
        val info = AlarmManager.AlarmClockInfo(r.at, showAppIntent(context))
        return try {
            alarmManager.setAlarmClock(info, fireIntent(context, alarmId, r, stopAtMillis))
            // 예비 예약은 울리는 동안 30초마다 새로 거니 로그에 남기지 않는다.
            if (r.slot != Slot.GUARD) Log.i(TAG, "예약: id=$alarmId ${r.slot}(${r.kind}) at=${Date(r.at)}")
            true
        } catch (e: SecurityException) {
            Log.e(TAG, "예약 실패(정확한 알람 권한 없음): id=$alarmId", e)
            false
        }
    }

    /** 울리는 동안의 예비 예약: 이것을 계속 뒤로 미루다가, 앱이 죽어 못 미루면 1분 안에 다시 울린다. */
    fun guard(context: Context, alarmId: Long, kind: RingKind, targetAtMillis: Long, stopAtMillis: Long) {
        val at = System.currentTimeMillis() + AlarmRound.GUARD_MS
        schedule(context, alarmId, Reservation(Slot.GUARD, at, kind, targetAtMillis), stopAtMillis)
    }

    fun cancel(context: Context, alarmId: Long, slot: Slot) {
        val any = Reservation(slot, 0L, RingKind.ON_TIME, 0L)
        context.getSystemService(AlarmManager::class.java).cancel(fireIntent(context, alarmId, any, 0L))
    }

    fun cancelAll(context: Context, alarmId: Long) {
        Slot.entries.forEach { cancel(context, alarmId, it) }
        Log.i(TAG, "취소: id=$alarmId")
    }

    private fun fireIntent(context: Context, alarmId: Long, r: Reservation, stopAtMillis: Long): PendingIntent {
        val intent = Intent(context, AlarmReceiver::class.java)
            .setAction(AlarmReceiver.ACTION_FIRE)
            // data를 알람·자리마다 다르게 해서 PendingIntent가 서로 덮어쓰지 않게 한다.
            // (extra는 PendingIntent 구분에 쓰이지 않으므로 취소할 때 값이 달라도 같은 예약을 찾는다)
            .setData(Uri.parse("smartalarm://alarm/$alarmId${r.slot.path}"))
            .putExtra(AlarmReceiver.EXTRA_ALARM_ID, alarmId)
            .putExtra(AlarmReceiver.EXTRA_TARGET_AT, r.target)
            .putExtra(AlarmReceiver.EXTRA_KIND, r.kind.name)
            .putExtra(AlarmReceiver.EXTRA_GUARD, r.slot == Slot.GUARD)
            .putExtra(AlarmReceiver.EXTRA_STOP_AT, stopAtMillis)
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
