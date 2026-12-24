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
import com.smartalarm.app.sleep.SleepCycle
import com.smartalarm.app.ui.AlarmFormat
import com.smartalarm.app.widget.WidgetActionActivity
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/** 알림을 띄운 계기. */
enum class ReminderReason { CHARGING, BEDTIME }

/**
 * 자기 전에 "수면 측정 시작할까요?" 조용한 알림을 띄운다. 계기는 둘 중 먼저 오는 것:
 * - 충전기를 꽂을 때: 취침 시각이 매일 달라서 시각 대신 충전을 신호로 쓴다.
 *   저녁에 공부하며 충전할 때 뜨지 않게, 다음 알람 [WINDOW_MS] 전부터만.
 * - 추천 취침 시각(알람 - 잠드는 시간 - 90분 × 5주기): 충전기를 안 꽂고 자는 날을 위해.
 *
 * 앱이 꺼져 있어도 동작하도록 둘 다 안드로이드 JobScheduler에 맡겨 둔다. 같은 알람에는 한 번만 알린다.
 */
object SleepReminder {
    private const val TAG = "SleepReminder"
    private const val CHARGING_JOB_ID = 7001
    private const val BEDTIME_JOB_ID = 7002

    /** 추천 취침 시각 작업은 기기가 조금 늦게 실행해도 이 시간 안에는 실행되게 한다. */
    private const val BEDTIME_JOB_SLACK_MS = 10 * 60_000L
    private const val CHANNEL_ID = "sleep_reminder"
    private const val NOTIFICATION_ID = 2002
    private const val PREFS = "sleep_reminder"
    private const val KEY_REMINDED_FOR = "reminded_for"

    /** 다음 알람까지 이 시간 안일 때만 알린다. */
    const val WINDOW_MS = 10 * 60 * 60_000L

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    /** 다음 알람에 맞춰 두 작업을 다시 맡긴다. 알람이 바뀔 때마다 부른다. 예외를 내지 않는다. */
    fun schedule(context: Context) {
        val app = context.applicationContext
        scope.launch {
            runCatching {
                val jobs = app.getSystemService(JobScheduler::class.java)
                val next = AlarmRepository(app).nextAlarm(includeRetry = false)
                if (next == null) {
                    jobs.cancel(CHARGING_JOB_ID)
                    jobs.cancel(BEDTIME_JOB_ID)
                    return@runCatching
                }
                val now = System.currentTimeMillis()
                val component = ComponentName(app, SleepReminderJob::class.java)
                jobs.schedule(
                    JobInfo.Builder(CHARGING_JOB_ID, component)
                        .setRequiresCharging(true)
                        .setMinimumLatency((next.second - WINDOW_MS - now).coerceAtLeast(0))
                        .setPersisted(true)
                        .build(),
                )
                val settings = SettingsRepository(app).getQuickly()
                val bedtime = bedtimeFor(next.second, settings.fallAsleepMinutes, settings.cycleMinutes)
                if (bedtime > now) {
                    val delay = bedtime - now
                    jobs.schedule(
                        JobInfo.Builder(BEDTIME_JOB_ID, component)
                            .setMinimumLatency(delay)
                            .setOverrideDeadline(delay + BEDTIME_JOB_SLACK_MS)
                            .setPersisted(true)
                            .build(),
                    )
                } else {
                    // 추천 취침 시각이 이미 지났다(늦게 알람을 맞춘 경우). 충전 알림만 남긴다.
                    jobs.cancel(BEDTIME_JOB_ID)
                }
            }.onFailure { Log.w(TAG, "측정 알림 예약 실패", it) }
        }
    }

    /** 추천 취침 시각: 알람에서 잠드는 시간과 추천 주기 수(5 × 주기)를 뺀 시각. */
    internal fun bedtimeFor(alarmAt: Long, fallAsleepMinutes: Int, cycleMinutes: Int = SleepCycle.CYCLE_MINUTES): Long =
        alarmAt - (fallAsleepMinutes + cycleMinutes * SleepCycle.RECOMMENDED_CYCLES) * 60_000L

    internal fun reasonOf(jobId: Int): ReminderReason =
        if (jobId == BEDTIME_JOB_ID) ReminderReason.BEDTIME else ReminderReason.CHARGING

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

    /** 작업이 실행됐을 때: 조건이 맞으면 알림을 띄운다. */
    internal suspend fun remindIfNeeded(context: Context, reason: ReminderReason) {
        if (!SettingsRepository(context).getQuickly().sleepReminder) return
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val next = AlarmRepository(context).nextAlarm(includeRetry = false)?.second
        val now = System.currentTimeMillis()
        val tracking = SleepTrackingService.state.value != null
        if (!shouldRemind(now, next, tracking, prefs.getLong(KEY_REMINDED_FOR, 0))) return
        prefs.edit().putLong(KEY_REMINDED_FOR, next!!).apply()
        show(context, next, now, reason)
        Log.i(TAG, "측정 시작 알림: $reason")
    }

    private fun show(context: Context, alarmAt: Long, now: Long, reason: ReminderReason) {
        val manager = context.getSystemService(NotificationManager::class.java)
        if (manager.getNotificationChannel(CHANNEL_ID) == null) {
            manager.createNotificationChannel(
                NotificationChannel(CHANNEL_ID, "수면 측정 알림", NotificationManager.IMPORTANCE_LOW).apply {
                    description = "충전기를 꽂을 때나 추천 취침 시각에 측정을 시작할지 물어봐요 (소리·진동 없음)"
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
            .setContentTitle(
                when (reason) {
                    ReminderReason.CHARGING -> "자기 전에 수면 측정을 시작할까요?"
                    ReminderReason.BEDTIME -> "잘 시간이에요 · 수면 측정을 시작할까요?"
                },
            )
            .setContentText(
                when (reason) {
                    ReminderReason.CHARGING -> "$at 알람 · 측정해야 스마트 알람과 수면 기록이 동작해요"
                    ReminderReason.BEDTIME -> "$at 알람에 맞춘 추천 취침 시각(5주기)이에요"
                },
            )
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

/** JobScheduler가 실행하는 작업(충전 중 / 추천 취침 시각). */
class SleepReminderJob : JobService() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override fun onStartJob(params: JobParameters): Boolean {
        scope.launch {
            try {
                SleepReminder.remindIfNeeded(applicationContext, SleepReminder.reasonOf(params.jobId))
            } finally {
                jobFinished(params, false)
            }
        }
        return true
    }

    override fun onStopJob(params: JobParameters): Boolean = false
}
