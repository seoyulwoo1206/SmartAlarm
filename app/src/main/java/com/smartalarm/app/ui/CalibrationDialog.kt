package com.smartalarm.app.ui

import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.smartalarm.app.sleep.Calibration
import com.smartalarm.app.sleep.CalibrationResult
import com.smartalarm.app.sleep.DeltaTracker
import com.smartalarm.app.ui.theme.AppColors
import kotlinx.coroutines.delay
import java.util.Locale

private enum class Step { INTRO, OTHERS, ASK_OWN, OWN, RESULT }

private const val OTHERS_SECONDS = 60
private const val OWN_SECONDS = 15

private fun fmt(v: Float) = String.format(Locale.US, "%.2f", v)

/**
 * 룸메이트 진동 보정. 옆 침대 진동(1분)과 내 뒤척임(15초, 선택)을 재서 뒤척임 기준을 추천한다.
 * 화면을 켠 채로 앱 안에서만 재므로 따로 서비스가 필요 없다.
 */
@Composable
fun CalibrationDialog(onApply: (Float) -> Unit, onDismiss: () -> Unit) {
    var step by remember { mutableStateOf(Step.INTRO) }
    val others = remember { mutableListOf<Float>() }
    val own = remember { mutableListOf<Float>() }
    var result by remember { mutableStateOf<CalibrationResult?>(null) }

    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(color = AppColors.background, modifier = Modifier.fillMaxSize()) {
            Column(
                modifier = Modifier.padding(28.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                Spacer(Modifier.height(24.dp))
                Text("룸메이트 진동 보정", fontSize = 26.sp, color = AppColors.textPrimary)
                when (step) {
                    Step.INTRO -> {
                        Body(
                            "1. 폰을 평소처럼 내 베개 옆 매트리스 위에 두세요.\n" +
                                "2. 나는 1분 동안 가만히 누워 있어요.\n" +
                                "3. 그동안 룸메이트에게 평소처럼 뒤척이거나 침대에서 움직여 달라고 부탁하세요.",
                        )
                        Body("옆 침대에서 전해지는 흔들림을 재서, 그보다 조금 높게 기준을 잡아 줘요.", muted = true)
                        Actions(primary = "시작" to { step = Step.OTHERS }, secondary = "취소" to onDismiss)
                    }

                    Step.OTHERS -> Recording(
                        title = "옆 침대 진동을 재는 중",
                        hint = "나는 가만히, 룸메이트는 평소처럼 움직여 주세요.",
                        seconds = OTHERS_SECONDS,
                        into = others,
                        onDone = { step = Step.ASK_OWN },
                    )

                    Step.ASK_OWN -> {
                        Body("이번엔 내 뒤척임을 15초 동안 재 볼까요? 몸을 한두 번 돌려 주면 돼요.")
                        Body("재면 내 뒤척임은 확실히 잡히도록 기준을 맞춰 줘요.", muted = true)
                        Actions(
                            primary = "내 뒤척임 재기" to { step = Step.OWN },
                            secondary = "건너뛰기" to {
                                result = Calibration.suggest(others.toList())
                                step = Step.RESULT
                            },
                        )
                    }

                    Step.OWN -> Recording(
                        title = "내 뒤척임을 재는 중",
                        hint = "몸을 한두 번 돌려 주세요.",
                        seconds = OWN_SECONDS,
                        into = own,
                        onDone = {
                            result = Calibration.suggest(others.toList(), own.toList())
                            step = Step.RESULT
                        },
                    )

                    Step.RESULT -> {
                        val r = result ?: return@Column
                        Text("추천 기준 ${fmt(r.threshold)} m/s²", fontSize = 22.sp, color = AppColors.accent)
                        Body("옆 침대 진동: 최대 약 ${fmt(r.othersPeak)}")
                        r.ownLevel?.let { Body("내 뒤척임: 약 ${fmt(it)}") }
                        Body(
                            when {
                                !r.separable ->
                                    "내 뒤척임과 옆 침대 진동이 비슷해서 완전히 구분하긴 어려워요. " +
                                        "내 뒤척임이 잡히는 쪽을 우선했어요. 폰을 몸에 더 가깝게 두면 나아질 수 있어요."
                                r.ownLevel != null -> "내 뒤척임은 옆 침대 진동보다 충분히 커서 잘 구분돼요."
                                else -> "이 기준보다 약한 흔들림은 뒤척임으로 세지 않아요."
                            },
                            muted = true,
                        )
                        Actions(
                            primary = "적용" to { onApply(r.threshold) },
                            secondary = "다시 재기" to {
                                others.clear()
                                own.clear()
                                result = null
                                step = Step.INTRO
                            },
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun Body(text: String, muted: Boolean = false) {
    Text(
        text,
        fontSize = if (muted) 14.sp else 16.sp,
        lineHeight = if (muted) 21.sp else 25.sp,
        color = if (muted) AppColors.textSecondary else AppColors.textPrimary,
    )
}

@Composable
private fun Actions(primary: Pair<String, () -> Unit>, secondary: Pair<String, () -> Unit>) {
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(top = 8.dp)) {
        Button(onClick = primary.second) { Text(primary.first) }
        TextButton(onClick = secondary.second) { Text(secondary.first, color = AppColors.textSecondary) }
    }
}

/** [seconds]초 동안 가속도 변화량을 [into]에 모은다. 그동안 화면이 꺼지지 않게 한다. */
@Composable
private fun Recording(
    title: String,
    hint: String,
    seconds: Int,
    into: MutableList<Float>,
    onDone: () -> Unit,
) {
    val context = LocalContext.current
    val view = LocalView.current
    var left by remember { mutableIntStateOf(seconds) }

    DisposableEffect(Unit) {
        view.keepScreenOn = true
        val manager = context.getSystemService(SensorManager::class.java)
        val tracker = DeltaTracker()
        val listener = object : SensorEventListener {
            override fun onSensorChanged(event: SensorEvent) {
                tracker.next(event.values[0], event.values[1], event.values[2])?.let { into += it }
            }

            override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit
        }
        // 수면 측정과 같은 빈도(약 20번/초)로 재야 같은 기준으로 비교할 수 있다.
        manager.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)?.let { manager.registerListener(listener, it, 50_000) }
        onDispose {
            manager.unregisterListener(listener)
            view.keepScreenOn = false
        }
    }
    LaunchedEffect(Unit) {
        while (left > 0) {
            delay(1_000)
            left--
        }
        onDone()
    }

    Text(title, fontSize = 19.sp, fontWeight = FontWeight.Medium, color = AppColors.textPrimary)
    Text("${left}초", fontSize = 56.sp, fontWeight = FontWeight.Normal, color = AppColors.accent)
    LinearProgressIndicator(
        progress = { 1f - left / seconds.toFloat() },
        drawStopIndicator = {},
        modifier = Modifier.fillMaxWidth(),
    )
    Body(hint, muted = true)
}
