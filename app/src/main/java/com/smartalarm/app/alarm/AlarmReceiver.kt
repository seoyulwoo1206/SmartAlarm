package com.smartalarm.app.alarm

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log
import com.smartalarm.app.data.AlarmRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

/** AlarmManager가 예약 시각에 깨우면 호출된다. 바로 울림 서비스를 시작한다. */
class AlarmReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != ACTION_FIRE) return
        val alarmId = intent.getLongExtra(EXTRA_ALARM_ID, -1L)
        val now = System.currentTimeMillis()
        val targetAt = intent.getLongExtra(EXTRA_TARGET_AT, now).takeIf { it > 0 } ?: now
        val kind = RingKind.entries.firstOrNull { it.name == intent.getStringExtra(EXTRA_KIND) } ?: RingKind.ON_TIME
        if (!intent.getBooleanExtra(EXTRA_GUARD, false)) {
            Log.i(TAG, "알람 발생: id=$alarmId $kind")
            // 울림 서비스가 뜨기도 전에 앱이 죽는 경우까지 대비해 예비 예약부터 건다.
            val stopAt = now + AlarmRound.RING_MS
            AlarmScheduler.guard(context, alarmId, kind, targetAt, stopAt)
            AlarmRingingService.start(context, alarmId, targetAt, kind, stopAt)
            return
        }
        // 예비 예약이 왔다. 잘 울리고 있으면 할 일이 없고, 아니면 울리던 앱이 죽은 것이다.
        if (RingingState.current.value != null) return
        val stopAt = intent.getLongExtra(EXTRA_STOP_AT, 0L)
        if (now < stopAt) {
            Log.w(TAG, "울리던 앱이 죽어서 다시 울림: id=$alarmId $kind")
            AlarmRingingService.start(context, alarmId, targetAt, kind, stopAt, revived = true)
            return
        }
        Log.w(TAG, "울리던 앱이 죽었고 울릴 시간도 끝남: id=$alarmId")
        val pending = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try {
                AlarmRepository(context).autoStopped()
            } catch (e: Exception) {
                Log.e(TAG, "자동 멈춤 처리 실패", e)
            } finally {
                pending.finish()
            }
        }
    }

    companion object {
        private const val TAG = "AlarmReceiver"
        const val ACTION_FIRE = "com.smartalarm.app.action.FIRE_ALARM"
        const val EXTRA_ALARM_ID = "alarm_id"
        const val EXTRA_TARGET_AT = "target_at"
        const val EXTRA_KIND = "kind"
        const val EXTRA_GUARD = "guard"
        const val EXTRA_STOP_AT = "stop_at"
    }
}
