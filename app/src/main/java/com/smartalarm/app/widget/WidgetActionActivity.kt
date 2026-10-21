package com.smartalarm.app.widget

import android.content.Intent
import android.os.Bundle
import android.text.format.DateFormat
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.lifecycle.lifecycleScope
import com.smartalarm.app.MainActivity
import com.smartalarm.app.data.AlarmRepository
import com.smartalarm.app.tracking.SleepTrackingService
import com.smartalarm.app.ui.AlarmFormat
import kotlinx.coroutines.launch

/**
 * 위젯을 눌렀을 때 잠깐 거쳐 가는 보이지 않는 화면.
 * (앱 화면을 거쳐야 백그라운드 제한 없이 측정 서비스를 시작할 수 있다)
 * - 맞춰 둔 알람이 있으면: 그 알람을 기상 시각으로 보고 바로 측정 시작
 * - 알람이 없으면: 앱의 수면 주기 추천을 열고, 알람을 저장하면 측정도 시작
 * - 이미 측정 중이면: 앱을 연다
 */
class WidgetActionActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (SleepTrackingService.state.value != null) {
            openApp(planAndTrack = false)
            return
        }
        lifecycleScope.launch {
            val next = AlarmRepository(this@WidgetActionActivity).nextAlarm()
            if (next == null) {
                openApp(planAndTrack = true)
                return@launch
            }
            SleepTrackingService.start(this@WidgetActionActivity)
            val at = AlarmFormat.dayAndTime(
                next.second,
                System.currentTimeMillis(),
                DateFormat.is24HourFormat(this@WidgetActionActivity),
            )
            Toast.makeText(this@WidgetActionActivity, "수면 측정 시작 · $at 알람", Toast.LENGTH_LONG).show()
            finish()
        }
    }

    private fun openApp(planAndTrack: Boolean) {
        startActivity(
            Intent(this, MainActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
                .putExtra(MainActivity.EXTRA_PLAN_AND_TRACK, planAndTrack),
        )
        finish()
    }
}
