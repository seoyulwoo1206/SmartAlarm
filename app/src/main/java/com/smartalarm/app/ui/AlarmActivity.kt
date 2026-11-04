package com.smartalarm.app.ui

import android.graphics.Color
import android.os.Build
import android.os.Bundle
import android.text.format.DateFormat
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.smartalarm.app.R
import com.smartalarm.app.alarm.AlarmRingingService
import com.smartalarm.app.alarm.RingingState
import com.smartalarm.app.ui.theme.SmartAlarmTheme
import kotlinx.coroutines.delay
import java.time.LocalTime

/** 잠금화면 위로 뜨는 알람 화면. */
class AlarmActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        showOverLockScreen()
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(Color.TRANSPARENT),
        )
        setContent {
            val ringing by RingingState.current.collectAsState()
            // 알림의 "끄기"나 자동 멈춤으로 울림이 끝나면 화면도 닫는다.
            LaunchedEffect(ringing) {
                if (ringing == null) finish()
            }
            SmartAlarmTheme {
                AlarmScreen(
                    label = ringing?.label.orEmpty(),
                    earlyMinutes = ringing?.earlyMinutes ?: 0,
                    fromWakeCheck = ringing?.fromWakeCheck ?: false,
                    snoozeMinutes = ringing?.snoozeMinutes ?: 5,
                    onSnooze = { AlarmRingingService.snooze(this) },
                    onDismiss = { AlarmRingingService.dismiss(this) },
                )
            }
        }
    }

    private fun showOverLockScreen() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
            setShowWhenLocked(true)
            setTurnScreenOn(true)
        } else {
            @Suppress("DEPRECATION")
            window.addFlags(
                WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED or
                    WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON,
            )
        }
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
    }
}

@Composable
private fun AlarmScreen(
    label: String,
    earlyMinutes: Int,
    fromWakeCheck: Boolean,
    snoozeMinutes: Int,
    onSnooze: () -> Unit,
    onDismiss: () -> Unit,
) {
    var now by remember { mutableStateOf(LocalTime.now()) }
    LaunchedEffect(Unit) {
        while (true) {
            now = LocalTime.now()
            delay(1_000)
        }
    }
    Surface(modifier = Modifier.fillMaxSize()) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(32.dp),
            verticalArrangement = Arrangement.Center,
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(
                text = AlarmFormat.time(now.hour, now.minute, DateFormat.is24HourFormat(LocalContext.current)),
                fontSize = 80.sp,
                fontWeight = FontWeight.Light,
            )
            Text(
                text = label.ifBlank { stringResource(R.string.alarm_screen_message) },
                style = MaterialTheme.typography.titleMedium,
            )
            if (fromWakeCheck) {
                Text(
                    "다시 잠든 것 같아서 한 번 더 울려요",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 8.dp),
                )
            } else if (earlyMinutes > 0) {
                Text(
                    "얕은 잠 같아서 ${earlyMinutes}분 일찍 깨웠어요",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 8.dp),
                )
            }
            Spacer(Modifier.height(64.dp))
            // 잠결에 "끄기"를 잘못 누르지 않도록 다시 알림을 위, 끄기를 아래에 둔다.
            OutlinedButton(
                onClick = onSnooze,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(64.dp),
            ) {
                Text(
                    stringResource(R.string.snooze_minutes, snoozeMinutes),
                    fontSize = 20.sp,
                )
            }
            Spacer(Modifier.height(16.dp))
            Button(
                onClick = onDismiss,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(64.dp),
            ) {
                Text(stringResource(R.string.dismiss), fontSize = 20.sp)
            }
        }
    }
}
