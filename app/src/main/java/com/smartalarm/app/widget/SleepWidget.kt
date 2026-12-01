package com.smartalarm.app.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.text.format.DateFormat
import android.util.Log
import android.widget.RemoteViews
import com.smartalarm.app.R
import com.smartalarm.app.data.AlarmRepository
import com.smartalarm.app.tracking.SleepTrackingService
import com.smartalarm.app.ui.AlarmFormat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/**
 * 홈 화면 위젯. 다음 알람 시각을 보여 주고, 누르면 [WidgetActionActivity]가 수면 측정을 시작한다.
 * 알람이 바뀌거나 측정이 시작·끝날 때 [refresh]로 다시 그린다.
 */
class SleepWidget : AppWidgetProvider() {
    override fun onUpdate(context: Context, manager: AppWidgetManager, appWidgetIds: IntArray) {
        val pending = goAsync()
        scope.launch {
            try {
                render(context.applicationContext, manager, appWidgetIds)
            } finally {
                pending.finish()
            }
        }
    }

    companion object {
        private const val TAG = "SleepWidget"
        private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

        /** 위젯을 다시 그린다. 알람 처리 도중에 불려도 절대 예외를 내지 않는다. */
        fun refresh(context: Context) {
            val app = context.applicationContext
            scope.launch {
                runCatching {
                    val manager = AppWidgetManager.getInstance(app)
                    val ids = manager.getAppWidgetIds(ComponentName(app, SleepWidget::class.java))
                    if (ids.isNotEmpty()) render(app, manager, ids)
                }.onFailure { Log.w(TAG, "위젯 갱신 실패", it) }
            }
        }

        private suspend fun render(context: Context, manager: AppWidgetManager, ids: IntArray) {
            val views = RemoteViews(context.packageName, R.layout.widget_sleep)
            val info = SleepTrackingService.state.value
            val tracking = info != null
            // 알람을 끈 뒤 다시 잠들지 않는지 잠깐 더 지켜보는 중.
            val watching = info?.alarmOffAt != null
            val next = AlarmRepository(context).nextAlarm()
            val nextText = next?.let { (_, at) ->
                AlarmFormat.dayAndTime(at, System.currentTimeMillis(), DateFormat.is24HourFormat(context))
            } ?: "알람 없음"
            views.setTextViewText(R.id.widget_label, if (watching) "일어났는지 확인 중" else if (tracking) "수면 측정 중" else "다음 알람")
            views.setTextViewText(R.id.widget_time, nextText)
            views.setTextViewText(
                R.id.widget_button,
                when {
                    tracking -> "앱 열기"
                    next == null -> "기상 시각 정하고 측정"
                    else -> "수면 측정 시작"
                },
            )
            val open = PendingIntent.getActivity(
                context,
                0,
                Intent(context, WidgetActionActivity::class.java),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
            )
            views.setOnClickPendingIntent(R.id.widget_root, open)
            views.setOnClickPendingIntent(R.id.widget_button, open)
            manager.updateAppWidget(ids, views)
        }
    }
}
