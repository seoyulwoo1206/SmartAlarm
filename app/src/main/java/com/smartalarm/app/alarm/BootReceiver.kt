package com.smartalarm.app.alarm

import android.app.AlarmManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log
import com.smartalarm.app.data.AlarmRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

/**
 * AlarmManager의 예약은 재부팅하면 모두 사라진다.
 * 재부팅(잠금 해제 전 포함)·앱 업데이트·시간/시간대 변경 때 알람을 전부 다시 예약한다.
 */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action !in HANDLED_ACTIONS) return
        Log.i(TAG, "재예약 시작: ${intent.action}")
        val pending = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try {
                AlarmRepository(context).rescheduleAll()
            } catch (e: Exception) {
                Log.e(TAG, "재예약 실패", e)
            } finally {
                pending.finish()
            }
        }
    }

    companion object {
        // 안드로이드 시스템에도 "BootReceiver" 태그가 있어서 로그가 섞이지 않게 다른 이름을 쓴다.
        private const val TAG = "SmartAlarmBoot"
        private val HANDLED_ACTIONS = setOf(
            Intent.ACTION_LOCKED_BOOT_COMPLETED,
            Intent.ACTION_BOOT_COMPLETED,
            Intent.ACTION_MY_PACKAGE_REPLACED,
            Intent.ACTION_TIME_CHANGED,
            Intent.ACTION_TIMEZONE_CHANGED,
            AlarmManager.ACTION_SCHEDULE_EXACT_ALARM_PERMISSION_STATE_CHANGED,
        )
    }
}
