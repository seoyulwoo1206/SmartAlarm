package com.smartalarm.app

import android.Manifest
import android.graphics.Color
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.smartalarm.app.alarm.AlarmScheduler
import java.time.LocalTime
import java.time.format.DateTimeFormatter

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
                HomeScreen()
            }
        }
    }
}

/** 1-2 확인용 임시 화면. 1-3에서 알람 목록 화면으로 바뀐다. */
@Composable
fun HomeScreen() {
    val context = LocalContext.current
    var status by remember { mutableStateOf("") }

    fun scheduleTestAlarm() {
        val triggerAt = System.currentTimeMillis() + 60_000
        val ok = AlarmScheduler.schedule(context, TEST_ALARM_ID, triggerAt)
        val time = LocalTime.now().plusMinutes(1).format(DateTimeFormatter.ofPattern("HH:mm:ss"))
        status = if (ok) "$time 에 울려요" else "예약 실패: 정확한 알람 권한이 필요해요"
    }

    val notificationPermission = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { scheduleTestAlarm() }

    Scaffold { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .padding(24.dp),
            verticalArrangement = Arrangement.Center,
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text("스마트 알람", style = MaterialTheme.typography.headlineMedium)
            Button(
                onClick = {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                        notificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
                    } else {
                        scheduleTestAlarm()
                    }
                },
                modifier = Modifier.padding(top = 24.dp),
            ) {
                Text("1분 뒤 테스트 알람")
            }
            if (status.isNotEmpty()) {
                Text(status, modifier = Modifier.padding(top = 12.dp))
            }
        }
    }
}

private const val TEST_ALARM_ID = 0L

@Preview
@Composable
private fun HomeScreenPreview() {
    MaterialTheme(colorScheme = darkColorScheme()) {
        HomeScreen()
    }
}
