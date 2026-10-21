package com.smartalarm.app

import android.graphics.Color
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.lifecycle.lifecycleScope
import com.smartalarm.app.data.AlarmRepository
import com.smartalarm.app.data.SleepRepository
import com.smartalarm.app.ui.AlarmListScreen
import com.smartalarm.app.ui.PermissionCard
import com.smartalarm.app.ui.SettingsScreen
import com.smartalarm.app.ui.SleepHistoryScreen
import com.smartalarm.app.ui.SleepNightScreen
import com.smartalarm.app.ui.SleepTrackingCard
import com.smartalarm.app.ui.WeeklyStatsScreen
import com.smartalarm.app.ui.theme.SmartAlarmTheme
import kotlinx.coroutines.launch

/** 화면 이동. 화면이 몇 개 없어서 별도 내비게이션 라이브러리 없이 상태로 관리한다. */
private sealed interface Screen {
    data object Alarms : Screen
    data object SleepHistory : Screen
    data class SleepNight(val sessionId: Long) : Screen
    data object Weekly : Screen
    data object Settings : Screen
}

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // 안전장치: 앱이 "강제 중지"되면 안드로이드가 예약 알람을 모두 지운다.
        // 앱을 열 때마다 다시 예약해 두면, 강제 중지 후 한 번만 열어도 알람이 되살아난다.
        lifecycleScope.launch { AlarmRepository(this@MainActivity).rescheduleAll() }
        // 화면이 항상 어두우므로 상태바·내비게이션바 아이콘도 항상 밝은색으로.
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(Color.TRANSPARENT),
        )
        setContent {
            // 밤에 쓰는 앱이라 처음부터 어두운 색을 쓴다(색은 ui/theme/AppTheme.kt).
            SmartAlarmTheme {
                val alarms = remember { AlarmRepository(this) }
                val sleep = remember { SleepRepository(this) }
                var screen by remember { mutableStateOf<Screen>(Screen.Alarms) }
                // 위젯에서 "알람 없음" 상태로 눌렀을 때: 수면 주기 추천을 열고, 알람을 저장하면 측정도 시작.
                val planAndTrack = remember { intent.getBooleanExtra(EXTRA_PLAN_AND_TRACK, false) }

                BackHandler(enabled = screen != Screen.Alarms) {
                    screen = when (screen) {
                        is Screen.SleepNight, Screen.Weekly -> Screen.SleepHistory
                        else -> Screen.Alarms
                    }
                }

                when (val s = screen) {
                    Screen.Alarms -> AlarmListScreen(
                        alarms,
                        top = { PermissionCard() },
                        bottom = { SleepTrackingCard(onOpenHistory = { screen = Screen.SleepHistory }) },
                        onOpenSettings = { screen = Screen.Settings },
                        planAndTrack = planAndTrack,
                    )
                    Screen.Settings -> SettingsScreen(onBack = { screen = Screen.Alarms })
                    Screen.SleepHistory -> SleepHistoryScreen(
                        sleep,
                        onOpen = { screen = Screen.SleepNight(it) },
                        onOpenWeekly = { screen = Screen.Weekly },
                        onBack = { screen = Screen.Alarms },
                    )
                    Screen.Weekly -> WeeklyStatsScreen(sleep, onBack = { screen = Screen.SleepHistory })
                    is Screen.SleepNight -> SleepNightScreen(
                        sleep,
                        s.sessionId,
                        onBack = { screen = Screen.SleepHistory },
                    )
                }
            }
        }
    }

    companion object {
        const val EXTRA_PLAN_AND_TRACK = "com.smartalarm.app.extra.PLAN_AND_TRACK"
    }
}
