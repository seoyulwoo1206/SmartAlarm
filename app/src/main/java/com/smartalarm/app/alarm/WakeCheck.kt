package com.smartalarm.app.alarm

import android.app.AlarmManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import com.smartalarm.app.MainActivity
import com.smartalarm.app.R
import com.smartalarm.app.data.SettingsRepository
import com.smartalarm.app.data.SleepRepository
import com.smartalarm.app.sleep.Mood
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

/**
 * 다시 잠들기 방지(기상 확인).
 * 알람을 끄고 [ASK_AFTER_MS] 뒤 "일어났어요?" 알림 → [ANSWER_WITHIN_MS] 안에 아무 버튼도 안 누르면
 * 다시 잠든 것으로 보고 같은 알람을 **한 번만** 더 울린다. 기분 버튼을 누르면 그날 수면 기록에 남긴다.
 * (2026-11-04 실제 폰에서 5분마다 끝없이 울린 버그: 다시 울린 알람을 끄면 또 확인했기 때문. 이제 한 번뿐)
 *
 * 다시 울리는 것도 알람이므로 정확한 알람(setAlarmClock)으로 예약한다.
 */
object WakeCheck {
    private const val TAG = "WakeCheck"
    const val ASK_AFTER_MS = 3 * 60_000L
    const val ANSWER_WITHIN_MS = 2 * 60_000L

    internal const val ACTION_ASK = "com.smartalarm.app.action.WAKE_CHECK_ASK"
    internal const val ACTION_TIMEOUT = "com.smartalarm.app.action.WAKE_CHECK_TIMEOUT"
    internal const val ACTION_ANSWER = "com.smartalarm.app.action.WAKE_CHECK_ANSWER"
    internal const val EXTRA_ALARM_ID = "alarm_id"
    internal const val EXTRA_SESSION_ID = "session_id"
    internal const val EXTRA_MOOD = "mood"

    private const val CHANNEL_ID = "wake_check"
    private const val NOTIFICATION_ID = 2003
    private const val PREFS = "wake_check"
    private const val KEY_LAST_CHECK_AT = "last_check_at"
    private const val KEY_PENDING_ALARM_ID = "pending_alarm_id"

    /** 확인은 아침마다 딱 1번: 마지막 확인 뒤 이 시간 안에는 다시 확인하지 않는다(다시 알림을 눌러도). */
    const val ONCE_WINDOW_MS = 3 * 60 * 60_000L

    /**
     * 알람을 끈 직후 호출.
     * @param sessionId 그때 측정 중이던 수면 기록. 없으면 -1 (답할 때 방금 끝난 기록을 찾는다).
     */
    fun schedule(context: Context, alarmId: Long, sessionId: Long) {
        cancel(context)
        prefs(context).edit()
            .putLong(KEY_LAST_CHECK_AT, System.currentTimeMillis())
            .putLong(KEY_PENDING_ALARM_ID, alarmId)
            .apply()
        setAlarm(context, ACTION_ASK, System.currentTimeMillis() + ASK_AFTER_MS, alarmId, sessionId)
        Log.i(TAG, "기상 확인 예약: ${ASK_AFTER_MS / 60_000}분 뒤")
    }

    /** 이번 아침에 이미 확인했는지. */
    fun alreadyCheckedToday(context: Context): Boolean =
        checkedWithinWindow(prefs(context).getLong(KEY_LAST_CHECK_AT, 0), System.currentTimeMillis())

    internal fun checkedWithinWindow(lastCheckAt: Long, now: Long): Boolean =
        lastCheckAt > 0 && now - lastCheckAt in 0 until ONCE_WINDOW_MS

    // 재부팅 직후 잠금 해제 전에도 읽을 수 있게 기기 보호 저장소에 둔다(알람처럼).
    private fun prefs(context: Context) =
        context.createDeviceProtectedStorageContext().getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    /** "일어났어요?" 알림을 띄울 수 있는지. 못 띄우면 답할 수 없어서 확인 자체를 하지 않는다. */
    fun canAsk(context: Context): Boolean {
        val notifications = NotificationManagerCompat.from(context)
        if (!notifications.areNotificationsEnabled()) return false
        val channel = notifications.getNotificationChannel(CHANNEL_ID)
        return channel == null || channel.importance != NotificationManager.IMPORTANCE_NONE
    }

    /** 그 알람을 지우거나 껐으면, 기다리던 기상 확인도 취소한다(없는 알람이 다시 울리지 않게). */
    fun cancelFor(context: Context, alarmId: Long) {
        if (prefs(context).getLong(KEY_PENDING_ALARM_ID, Long.MIN_VALUE) == alarmId) cancel(context)
    }

    /** 기상 확인을 모두 취소한다(답했거나 새 알람이 울릴 때). */
    fun cancel(context: Context) {
        val alarms = context.getSystemService(AlarmManager::class.java)
        listOf(ACTION_ASK, ACTION_TIMEOUT).forEach { alarms.cancel(pending(context, it, -1, -1)) }
        context.getSystemService(NotificationManager::class.java).cancel(NOTIFICATION_ID)
    }

    private fun pending(context: Context, action: String, alarmId: Long, sessionId: Long): PendingIntent =
        PendingIntent.getBroadcast(
            context,
            action.hashCode(),
            Intent(context, WakeCheckReceiver::class.java)
                .setAction(action)
                .putExtra(EXTRA_ALARM_ID, alarmId)
                .putExtra(EXTRA_SESSION_ID, sessionId),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )

    private fun setAlarm(context: Context, action: String, at: Long, alarmId: Long, sessionId: Long) {
        val show = PendingIntent.getActivity(
            context,
            0,
            Intent(context, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        context.getSystemService(AlarmManager::class.java)
            .setAlarmClock(AlarmManager.AlarmClockInfo(at, show), pending(context, action, alarmId, sessionId))
    }

    /** "일어났어요?" 알림을 띄우고, 답이 없을 때 다시 울릴 알람을 건다. */
    internal fun ask(context: Context, alarmId: Long, sessionId: Long) {
        val manager = context.getSystemService(NotificationManager::class.java)
        if (manager.getNotificationChannel(CHANNEL_ID) == null) {
            manager.createNotificationChannel(
                NotificationChannel(CHANNEL_ID, "기상 확인", NotificationManager.IMPORTANCE_HIGH).apply {
                    description = "알람을 끈 뒤 다시 잠들지 않았는지 확인해요"
                    setSound(null, null)
                    enableVibration(false)
                },
            )
        }
        fun answer(mood: Mood?, requestCode: Int) = PendingIntent.getBroadcast(
            context,
            requestCode,
            Intent(context, WakeCheckReceiver::class.java)
                .setAction(ACTION_ANSWER)
                .putExtra(EXTRA_SESSION_ID, sessionId)
                .putExtra(EXTRA_MOOD, mood?.code ?: 0),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val notification = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_alarm)
            .setContentTitle("일어났어요?")
            .setContentText("${ANSWER_WITHIN_MS / 60_000}분 안에 누르지 않으면 알람이 다시 울려요. 기분을 골라 주세요.")
            .setCategory(NotificationCompat.CATEGORY_ALARM)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setSilent(true)
            .setAutoCancel(true)
            // 알림을 누르거나 밀어서 지워도 깨어 있다는 뜻이다.
            .setContentIntent(answer(null, 20))
            .setDeleteIntent(answer(null, 21))
            .apply { Mood.entries.forEach { addAction(0, it.label, answer(it, 10 + it.code)) } }
            .build()
        runCatching { manager.notify(NOTIFICATION_ID, notification) }
            .onFailure { Log.w(TAG, "알림 권한 없음", it) }
        setAlarm(context, ACTION_TIMEOUT, System.currentTimeMillis() + ANSWER_WITHIN_MS, alarmId, sessionId)
    }
}

class WakeCheckReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val alarmId = intent.getLongExtra(WakeCheck.EXTRA_ALARM_ID, -1)
        val sessionId = intent.getLongExtra(WakeCheck.EXTRA_SESSION_ID, -1)
        when (intent.action) {
            WakeCheck.ACTION_ASK -> WakeCheck.ask(context, alarmId, sessionId)
            WakeCheck.ACTION_TIMEOUT -> {
                WakeCheck.cancel(context)
                val pending = goAsync()
                CoroutineScope(Dispatchers.IO).launch {
                    try {
                        // 기다리는 사이 설정에서 껐으면 울리지 않는다.
                        if (SettingsRepository(context).getQuickly().wakeCheck) {
                            Log.i(TAG, "기상 확인 답 없음 → 한 번 더 울림: id=$alarmId")
                            AlarmRingingService.start(context, alarmId, System.currentTimeMillis(), fromWakeCheck = true)
                        }
                    } finally {
                        pending.finish()
                    }
                }
            }
            WakeCheck.ACTION_ANSWER -> {
                WakeCheck.cancel(context)
                val mood = Mood.of(intent.getIntExtra(WakeCheck.EXTRA_MOOD, 0))
                Log.i(TAG, "깨어 있음 확인: 기분=${mood?.label ?: "-"}")
                if (mood == null) return
                val pending = goAsync()
                CoroutineScope(Dispatchers.IO).launch {
                    try {
                        SleepRepository(context).setMood(sessionId, mood)
                    } finally {
                        pending.finish()
                    }
                }
            }
        }
    }

    private companion object {
        const val TAG = "WakeCheck"
    }
}
