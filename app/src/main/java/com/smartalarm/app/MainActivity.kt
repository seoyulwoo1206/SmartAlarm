package com.smartalarm.app

import android.graphics.Color
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.unit.dp
import com.smartalarm.app.data.AlarmRepository
import com.smartalarm.app.data.SleepRepository
import com.smartalarm.app.ui.AlarmListScreen
import com.smartalarm.app.ui.PermissionCard
import com.smartalarm.app.ui.SleepHistoryScreen
import com.smartalarm.app.ui.SleepNightScreen
import com.smartalarm.app.ui.SleepTrackingCard
import com.smartalarm.app.ui.WeeklyStatsScreen

/** 화면 이동. 화면이 몇 개 없어서 별도 내비게이션 라이브러리 없이 상태로 관리한다. */
private sealed interface Screen {
    data object Alarms : Screen
    data object SleepHistory : Screen
    data class SleepNight(val sessionId: Long) : Screen
    data object Weekly : Screen
}

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // 화면이 항상 어두우므로 상태바·내비게이션바 아이콘도 항상 밝은색으로.
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(Color.TRANSPARENT),
        )
        setContent {
            // 밤에 쓰는 앱이라 처음부터 어두운 색을 쓴다.
            MaterialTheme(colorScheme = darkColorScheme()) {
                val alarms = remember { AlarmRepository(this) }
                val sleep = remember { SleepRepository(this) }
                var screen by remember { mutableStateOf<Screen>(Screen.Alarms) }

                BackHandler(enabled = screen != Screen.Alarms) {
                    screen = when (screen) {
                        is Screen.SleepNight, Screen.Weekly -> Screen.SleepHistory
                        else -> Screen.Alarms
                    }
                }

                when (val s = screen) {
                    Screen.Alarms -> AlarmListScreen(
                        alarms,
                        header = {
                            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                                PermissionCard()
                                SleepTrackingCard(onOpenHistory = { screen = Screen.SleepHistory })
                            }
                        },
                    )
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
}
