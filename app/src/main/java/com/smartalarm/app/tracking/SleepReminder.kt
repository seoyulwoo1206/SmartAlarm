package com.smartalarm.app.tracking

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.job.JobInfo
import android.app.job.JobParameters
import android.app.job.JobScheduler
import android.app.job.JobService
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.text.format.DateFormat
import android.util.Log
import androidx.core.app.NotificationCompat
import com.smartalarm.app.MainActivity
import com.smartalarm.app.R
import com.smartalarm.app.data.AlarmRepository
import com.smartalarm.app.data.SettingsRepository
import com.smartalarm.app.ui.AlarmFormat
import com.smartalarm.app.widget.WidgetActionActivity
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/**
 * 자기 전에 충전기를 꽂으면 "수면 측정 시작할까요?" 조용한 알림을 띄운다.
 * 취침 시각이 매일 달라서 시각 대신 충전을 신호로 쓴다.
 *
 * 앱이 꺼져 있어도 충전을 알아채도록 안드로이드 JobScheduler에 "충전 중일 때 실행"으로 맡겨 둔다.
 * 저녁에 공부하며 충전할 때 뜨지 않게, 다음 알람 [WINDOW_MS] 전부터만 실행되게 한다.
 */
object SleepReminder {
    private const val TAG = "SleepReminder"
    private const val JOB_ID = 7001
    private const val CHANNEL_ID = "sleep_reminder"
    private const val NOTIFICATION_ID = 2002
    private const val PREFS = "sleep_reminder"
    private const val KEY_REMINDED_FOR = "reminded_for"

    /** 다음 알람까지 이 시간 안일 때만 알린다. */
    const val WINDOW_MS = 10 * 60 * 60_000L

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    /** 다음 알람에 맞춰 충전 감지 작업을 다시 맡긴다. 알람이 바뀔 때마다 부른다. 예외를 내지 않는다. */
    fun schedule(context: Context) {
        val app = context.applicationContext
        scope.launch {
            runCatching {
                val jobs = app.getSystemService(JobScheduler::class.java)
                val next = AlarmRepository(app).nextAlarm()
                if (next == null) {
                    jobs.cancel(JOB_ID)
                    return@runCatching
                }
                val delay = (next.second - WINDOW_MS - System.currentTimeMillis()).coerceAtLeast(0)
                val job = JobInfo.Builder(JOB_ID, ComponentName(app, SleepReminderJob::class.java))
                    .setRequiresCharging(true)
                    .setMinimumLatency(delay)
                    .setPersisted(true)
                    .build()
                jobs.schedule(job)
            }.onFailure { Log.w(TAG, "충전 알림 예약 실패", it) }
        }
    }

    /** 측정을 시작했으면 알림은 필요 없다. */
    fun dismiss(context: Context) {
        context.getSystemService(NotificationManager::class.java).cancel(NOTIFICATION_ID)
    }

    /**
     * 알릴지 판단. 같은 알람에 대해선 한 번만(충전기를 뺐다 꽂아도 또 뜨지 않게).
     * @param remindedFor 마지막으로 알렸던 알람 시각
     */
    internal fun shouldRemind(nowMillis: Long, nextAlarmAt: Long?, tracking: Boolean, remindedFor: Long): Boolean =
        nextAlarmAt != null &&
            !tracking &&
            nextAlarmAt > nowMillis &&
            nextAlarmAt - nowMillis <= WINDOW_MS &&
            nextAlarmAt != remindedFor

    /** 충전 중 작업이 실행됐을 때: 조건이 맞으면 알림을 띄운다. */
    internal suspend fun remindIfNeeded(context: Context) {
        if (!SettingsRepository(context).getQuickly().chargeReminder) return
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val next = AlarmRepository(context).nextAlarm()?.second
        val now = System.currentTimeMillis()
        val tracking = SleepTrackingService.state.value != null
        if (!shouldRemind(now, next, tracking, prefs.getLong(KEY_REMINDED_FOR, 0))) return
        prefs.edit().putLong(KEY_REMINDED_FOR, next!!).apply()
        show(context, next, now)
        Log.i(TAG, "충전 감지: 측정 시작 알림")
    }

    private fun show(context: Context, alarmAt: Long, now: Long) {
        val manager = context.getSystemService(NotificationManager::class.java)
        if (manager.getNotificationChannel(CHANNEL_ID) == null) {
            manager.createNotificationChannel(
                NotificationChannel(CHANNEL_ID, "수면 측정 알림", NotificationManager.IMPORTANCE_LOW).apply {
                    description = "자기 전에 충전기를 꽂으면 측정을 시작할지 물어봐요 (소리·진동 없음)"
                },
            )
        }
        // 위젯 버튼과 같은 동작: 다음 알람을 기상 시각으로 보고 바로 측정 시작.
        val start = PendingIntent.getActivity(
            context,
            1,
            Intent(context, WidgetActionActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val open = PendingIntent.getActivity(
            context,
            2,
            Intent(context, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val at = AlarmFormat.dayAndTime(alarmAt, now, DateFormat.is24HourFormat(context))
        val notification = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_alarm)
            .setContentTitle("자기 전에 수면 측정을 시작할까요?")
            .setContentText("$at 알람 · 측정해야 스마트 알람과 수면 기록이 동작해요")
            .setSilent(true)
            .setAutoCancel(true)
            .setContentIntent(open)
            .addAction(0, "측정 시작", start)
            .setTimeoutAfter(alarmAt - now)
            .build()
        runCatching { manager.notify(NOTIFICATION_ID, notification) }
            .onFailure { Log.w(TAG, "알림 권한 없음", it) }
    }
}

/** JobScheduler가 충전 중일 때 실행하는 작업. */
class SleepReminderJob : JobService() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override fun onStartJob(params: JobParameters): Boolean {
        scope.launch {
            try {
                SleepReminder.remindIfNeeded(applicationContext)
            } finally {
                jobFinished(params, false)
            }
        }
        return true
    }

    override fun onStopJob(params: JobParameters): Boolean = false
}
