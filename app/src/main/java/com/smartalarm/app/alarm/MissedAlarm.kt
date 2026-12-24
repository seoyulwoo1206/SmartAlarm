package com.smartalarm.app.alarm

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.text.format.DateFormat
import android.util.Log
import androidx.core.app.NotificationCompat
import com.smartalarm.app.MainActivity
import com.smartalarm.app.R
import com.smartalarm.app.data.Alarm
import com.smartalarm.app.ui.AlarmFormat
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

/** "놓친 알람" 알림: 끝까지 아무도 안 껐거나, 폰이 꺼져 있어서 울리지 못한 알람. 소리는 내지 않는다. */
object MissedAlarm {
    private const val CHANNEL_ID = "missed_alarm"
    private const val NOTIFICATION_ID = 2004

    /** @param rang 울렸지만 아무도 안 껐으면 true, 그 시각에 울리지도 못했으면 false. */
    fun show(context: Context, alarm: Alarm, missedAt: Long, rang: Boolean) {
        val manager = context.getSystemService(NotificationManager::class.java)
        if (manager.getNotificationChannel(CHANNEL_ID) == null) {
            manager.createNotificationChannel(
                NotificationChannel(CHANNEL_ID, "놓친 알람", NotificationManager.IMPORTANCE_DEFAULT).apply {
                    setSound(null, null)
                    enableVibration(false)
                },
            )
        }
        val at = Instant.ofEpochMilli(missedAt).atZone(ZoneId.systemDefault())
        val clock = AlarmFormat.time(at.hour, at.minute, DateFormat.is24HourFormat(context))
        // 폰이 며칠 꺼져 있었으면 언제 것인지 알 수 있게 날짜도.
        val time = if (at.toLocalDate() == LocalDate.now()) clock else "${at.monthValue}월 ${at.dayOfMonth}일 $clock"
        val open = PendingIntent.getActivity(
            context,
            0,
            Intent(context, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val reason = if (rang) "아무도 끄지 않아서 멈췄어요" else "그 시각에 울리지 못했어요(폰이 꺼져 있었을 수 있어요)"
        val notification = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_alarm)
            .setContentTitle("놓친 알람 · $time")
            .setContentText(listOf(alarm.label, reason).filter { it.isNotBlank() }.joinToString(" · "))
            .setCategory(NotificationCompat.CATEGORY_ALARM)
            .setSilent(true)
            .setAutoCancel(true)
            .setContentIntent(open)
            .build()
        Log.w("MissedAlarm", "놓친 알람: id=${alarm.id} $time ($reason)")
        // 알람마다 하나씩(tag). 알림 권한이 없으면 안드로이드가 조용히 버린다.
        runCatching { manager.notify("missed-${alarm.id}", NOTIFICATION_ID, notification) }
            .onFailure { Log.w("MissedAlarm", "알림 실패", it) }
    }
}
