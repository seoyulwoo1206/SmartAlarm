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
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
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
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.smartalarm.app.R
import com.smartalarm.app.alarm.AlarmRingingService
import com.smartalarm.app.alarm.RingingState
import com.smartalarm.app.sleep.SmartWakeOutcome
import com.smartalarm.app.sleep.SmartWakeReport
import com.smartalarm.app.ui.theme.AppColors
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
                    smartNote = ringing?.smartNote.orEmpty(),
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
    smartNote: String,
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
    // 사진 배경 위라 글자는 흰색 + 옅은 그림자로 어느 장면에서도 읽히게.
    val shadow = Shadow(androidx.compose.ui.graphics.Color.Black.copy(alpha = 0.6f), Offset(0f, 2f), 12f)
    val white = androidx.compose.ui.graphics.Color.White
    val soft = white.copy(alpha = 0.85f)
    Box(modifier = Modifier.fillMaxSize()) {
        AlarmBackground()
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(32.dp),
            verticalArrangement = Arrangement.Center,
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            // 12시간제면 "오전/오후"를 작게 앞에 붙인다(80sp 그대로면 두 줄로 갈라짐).
            val is24Hour = DateFormat.is24HourFormat(LocalContext.current)
            Row(verticalAlignment = Alignment.Bottom) {
                if (!is24Hour) {
                    Text(
                        text = if (now.hour < 12) "오전" else "오후",
                        fontSize = 28.sp,
                        color = white,
                        style = TextStyle(shadow = shadow),
                        modifier = Modifier.padding(end = 8.dp, bottom = 18.dp),
                    )
                }
                Text(
                    text = if (is24Hour) AlarmFormat.time(now.hour, now.minute, true)
                    else AlarmFormat.time12Digits(now.hour, now.minute),
                    fontSize = 80.sp,
                    fontWeight = FontWeight.Light,
                    color = white,
                    style = TextStyle(shadow = shadow),
                )
            }
            Text(
                text = label.ifBlank { stringResource(R.string.alarm_screen_message) },
                style = MaterialTheme.typography.titleMedium.copy(shadow = shadow),
                color = white,
            )
            if (fromWakeCheck) {
                Text(
                    "답이 없어서 한 번 더 울려요",
                    style = MaterialTheme.typography.bodyMedium.copy(shadow = shadow),
                    color = soft,
                    modifier = Modifier.padding(top = 8.dp),
                )
            } else if (earlyMinutes > 0 || smartNote.isNotBlank()) {
                // 스마트 알람이 한 일: 일찍 깨웠는지, 정시에 울렸다면 왜 그랬는지.
                Text(
                    if (earlyMinutes > 0) SmartWakeReport(SmartWakeOutcome.EARLY, earlyMinutes).alarmLine else smartNote,
                    style = MaterialTheme.typography.bodyMedium.copy(shadow = shadow),
                    color = soft,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.padding(top = 8.dp, start = 24.dp, end = 24.dp),
                )
            }
            Spacer(Modifier.height(64.dp))
            // 잠결에 "끄기"를 잘못 누르지 않도록 다시 알림을 위, 끄기를 아래에 둔다.
            OutlinedButton(
                onClick = onSnooze,
                border = BorderStroke(1.dp, soft),
                colors = ButtonDefaults.outlinedButtonColors(
                    // 밝은 오로라 띠 위에서도 글자가 보이게 살짝 어두운 유리처럼.
                    containerColor = androidx.compose.ui.graphics.Color.Black.copy(alpha = 0.3f),
                    contentColor = white,
                ),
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
                colors = ButtonDefaults.buttonColors(
                    containerColor = white,
                    contentColor = AppColors.background,
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(64.dp),
            ) {
                Text(stringResource(R.string.dismiss), fontSize = 20.sp)
            }
        }
    }
}
