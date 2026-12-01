package com.smartalarm.app.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.smartalarm.app.BuildConfig
import com.smartalarm.app.alarm.AlarmSound
import com.smartalarm.app.data.AppSettings
import com.smartalarm.app.data.SettingsRepository
import com.smartalarm.app.sleep.Calibration
import com.smartalarm.app.sleep.CycleEstimator
import com.smartalarm.app.sleep.SleepCycle
import com.smartalarm.app.ui.theme.AppColors
import com.smartalarm.app.update.UpdateChecker
import kotlinx.coroutines.launch
import java.util.Locale
import kotlin.math.roundToInt

private const val THRESHOLD_MIN = Calibration.MIN_THRESHOLD
private const val THRESHOLD_MAX = Calibration.MAX_THRESHOLD

/** 판단 기준과 알람 동작을 조절하는 화면. 바꾸면 바로 저장된다. */
@Composable
fun SettingsScreen(onBack: () -> Unit, onOpenGuide: () -> Unit = {}) {
    val context = LocalContext.current
    val repo = remember { SettingsRepository(context) }
    val settingsFlow = remember { repo.settings }
    val settings by settingsFlow.collectAsState(initial = null)
    val scope = rememberCoroutineScope()
    fun update(change: (AppSettings) -> AppSettings) = scope.launch { repo.update(change) }
    var calibrating by rememberSaveable { mutableStateOf(false) }
    var choosingDefaultSound by remember { mutableStateOf(false) }

    if (calibrating) {
        CalibrationDialog(
            onApply = { threshold ->
                update { it.copy(spikeThreshold = threshold) }
                calibrating = false
            },
            onDismiss = { calibrating = false },
        )
    }

    Scaffold { padding ->
        val s = settings ?: return@Scaffold
        SoundPicker(
            open = choosingDefaultSound,
            current = SoundChoice(s.defaultSoundType, s.defaultSoundUri, s.defaultSoundName),
            forDefault = true,
            defaultLabel = "",
            onClose = { choosingDefaultSound = false },
            onPick = { c -> scope.launch { repo.setDefaultSound(c.type, c.uri, c.name) } },
        )
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding),
            contentPadding = PaddingValues(horizontal = 24.dp, vertical = 16.dp),
        ) {
            item {
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(bottom = 8.dp)) {
                    TextButton(onClick = onBack) { Text("← 알람") }
                    Text("설정", fontSize = 24.sp, color = AppColors.textPrimary)
                }
            }

            item {
                Section(
                    title = "뒤척임 감지 민감도",
                    help = "옆 침대 친구가 움직일 때 내 뒤척임으로 잡히면 오른쪽(둔감)으로 옮겨 보세요. " +
                        "다음 수면 측정부터 적용돼요.",
                ) {
                    ThresholdSlider(s.spikeThreshold) { v -> update { it.copy(spikeThreshold = v) } }
                    OutlinedButton(
                        onClick = { calibrating = true },
                        border = BorderStroke(1.dp, AppColors.accent),
                        colors = ButtonDefaults.outlinedButtonColors(contentColor = AppColors.accent),
                    ) { Text("룸메이트 진동으로 자동 맞추기 (1분)") }
                }
            }
            item {
                Section(
                    title = "스마트 알람 기준",
                    help = "기상 구간에서 최근 5분 동안 얼마나 뒤척여야 \"얕은 잠\"으로 보고 깨울지예요. " +
                        "예민: 작은 뒤척임 한 번, 보통: 돌아눕기 한 번(또는 작은 뒤척임 두 번), " +
                        "느긋: 돌아눕기에 뒤척임이 더 이어질 때. 움찔거림이나 옆 침대 진동은 세지 않아요. " +
                        "깊이 자다 깨는 느낌이면 느긋하게, 늘 정시에 울리면 예민하게 바꿔 보세요. " +
                        "왜 정시에 울렸는지는 수면 기록의 그날 밤에서 볼 수 있어요.",
                ) {
                    Choice(
                        options = listOf(2 to "예민", 3 to "보통", 6 to "느긋"),
                        selected = s.smartWakeSpikes,
                    ) { v -> update { it.copy(smartWakeSpikes = v) } }
                }
            }
            item {
                Section(
                    title = "기본 알람 소리",
                    help = "소리를 \"기본 소리\"로 둔 알람(새로 만드는 알람 포함)이 이 소리로 울려요. " +
                        "알람마다 따로 고른 소리는 그대로예요. 음악이 안 나오면 폰 기본 알람음으로 대신 울려요.",
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            AlarmSound.label(s.defaultSoundType, s.defaultSoundName),
                            fontSize = 17.sp,
                            color = AppColors.textSecondary,
                            modifier = Modifier.weight(1f),
                        )
                        OutlinedButton(
                            onClick = { choosingDefaultSound = true },
                            border = BorderStroke(1.dp, AppColors.accent),
                            colors = ButtonDefaults.outlinedButtonColors(contentColor = AppColors.accent),
                        ) { Text("바꾸기") }
                    }
                }
            }
            item {
                Section(title = "다시 알림 간격") {
                    Choice(
                        options = listOf(5 to "5분", 10 to "10분", 15 to "15분"),
                        selected = s.snoozeMinutes,
                    ) { v -> update { it.copy(snoozeMinutes = v) } }
                }
            }
            item {
                Section(title = "소리가 커지는 시간", help = "작은 소리로 시작해서 이 시간 동안 점점 커져요.") {
                    Choice(
                        options = listOf(0 to "바로 크게", 30 to "30초", 60 to "1분", 120 to "2분"),
                        selected = s.rampSeconds,
                    ) { v -> update { it.copy(rampSeconds = v) } }
                }
            }
            item {
                Section(title = "잠드는 데 걸리는 시간", help = "수면 주기로 기상 시각을 계산할 때 써요.") {
                    Choice(
                        options = listOf(5 to "5분", 10 to "10분", 15 to "15분", 20 to "20분", 30 to "30분"),
                        selected = s.fallAsleepMinutes,
                    ) { v -> update { it.copy(fallAsleepMinutes = v) } }
                }
            }
            item {
                Section(
                    title = "내 수면 주기로 추천",
                    help = if (s.personalCycleMinutes > 0) {
                        "측정 기록으로 추정한 내 주기는 약 ${s.personalCycleMinutes}분이에요. 켜면 기상·취침 시각 추천과 " +
                            "낮잠 한 주기를 90분 대신 이 값으로 계산해요. 폰 진동으로 본 대략적인 값이에요."
                    } else {
                        "4시간 넘게 측정한 밤이 ${CycleEstimator.MIN_NIGHTS}개 이상 모이면 뒤척임 간격으로 내 주기를 추정해요. " +
                            "그전까지는 켜도 90분으로 계산해요."
                    },
                ) {
                    Switch(
                        checked = s.usePersonalCycle,
                        onCheckedChange = { v -> update { it.copy(usePersonalCycle = v) } },
                        modifier = Modifier.semantics { contentDescription = "내 수면 주기로 추천" },
                    )
                }
            }
            item {
                Section(
                    title = "다시 잠들기 방지",
                    help = "알람을 끄고 3분 뒤 \"일어났어요?\" 알림이 와요. 2분 안에 누르지 않으면 알람이 한 번 더 울려요(아침마다 한 번만). " +
                        "기분 버튼(개운함·보통·피곤함)을 누르면 수면 기록에 남아요.",
                ) {
                    Switch(
                        checked = s.wakeCheck,
                        onCheckedChange = { v -> update { it.copy(wakeCheck = v) } },
                        modifier = Modifier.semantics { contentDescription = "다시 잠들기 방지" },
                    )
                }
            }
            item {
                Section(
                    title = "자기 전 측정 알림",
                    help = "알람 10시간 전부터 충전기를 꽂을 때, 또는 추천 취침 시각(알람 " +
                        "${AlarmFormat.duration(s.fallAsleepMinutes + s.cycleMinutes * SleepCycle.RECOMMENDED_CYCLES)} 전)에 " +
                        "\"수면 측정 시작할까요?\" 알림을 한 번 띄워요. 소리·진동은 없어요.",
                ) {
                    Switch(
                        checked = s.sleepReminder,
                        onCheckedChange = { v -> update { it.copy(sleepReminder = v) } },
                        modifier = Modifier.semantics { contentDescription = "자기 전 측정 알림" },
                    )
                }
            }
            item {
                // 끄거나 켜거나 "처음 값으로 되돌리기"를 하면 하루 한 번 확인 예약도 같이 맞춘다.
                LaunchedEffect(s.updateNotice) { UpdateChecker.schedule(context, s.updateNotice) }
                Section(
                    title = "새 버전 알림",
                    help = "하루 한 번 GitHub에서 새 버전이 올라왔는지 확인해서 알려 줘요. 앱 안에서 바로 업데이트할 수 있어요. " +
                        "버전 번호만 확인하고 수면 기록·설정은 보내지 않아요. 지금 버전: ${BuildConfig.RELEASE_TAG}",
                ) {
                    Switch(
                        checked = s.updateNotice,
                        onCheckedChange = { v -> update { it.copy(updateNotice = v) } },
                        modifier = Modifier.semantics { contentDescription = "새 버전 알림" },
                    )
                }
            }
            item {
                HorizontalDivider(color = AppColors.divider)
                TextButton(
                    onClick = { update { AppSettings() } },
                    modifier = Modifier.padding(top = 16.dp),
                ) { Text("처음 값으로 되돌리기", color = AppColors.textSecondary) }
                TextButton(onClick = onOpenGuide) { Text("사용법 다시 보기", color = AppColors.accent) }
            }
        }
    }
}

@Composable
private fun Section(title: String, help: String? = null, content: @Composable () -> Unit) {
    HorizontalDivider(color = AppColors.divider)
    Column(
        modifier = Modifier.padding(vertical = 20.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Text(title, fontSize = 18.sp, color = AppColors.textPrimary)
        content()
        if (help != null) Text(help, fontSize = 15.sp, color = AppColors.textMuted)
    }
}

/** 슬라이더는 끄는 동안 화면에만 반영하고, 손을 뗄 때 저장한다(저장이 너무 잦지 않게). */
@Composable
private fun ThresholdSlider(value: Float, onChange: (Float) -> Unit) {
    var current by remember(value) { mutableFloatStateOf(value) }
    val label = when {
        current < 0.25f -> "민감"
        current > 0.4f -> "둔감"
        else -> "보통"
    }
    Column {
        Text(
            "$label (${String.format(Locale.US, "%.2f", current)} m/s²)",
            fontSize = 16.sp,
            color = AppColors.accent,
        )
        Slider(
            value = current,
            onValueChange = { current = (it * 20).roundToInt() / 20f },
            onValueChangeFinished = { onChange(current) },
            valueRange = THRESHOLD_MIN..THRESHOLD_MAX,
            steps = ((THRESHOLD_MAX - THRESHOLD_MIN) / 0.05f).roundToInt() - 1,
            modifier = Modifier.semantics { contentDescription = "뒤척임 감지 민감도" },
        )
        Row(modifier = Modifier.fillMaxWidth()) {
            Text("민감", fontSize = 14.sp, color = AppColors.textMuted, modifier = Modifier.weight(1f))
            Text("둔감", fontSize = 14.sp, color = AppColors.textMuted)
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun <T> Choice(options: List<Pair<T, String>>, selected: T, onSelect: (T) -> Unit) {
    SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
        options.forEachIndexed { i, (value, label) ->
            SegmentedButton(
                selected = value == selected,
                onClick = { onSelect(value) },
                shape = SegmentedButtonDefaults.itemShape(i, options.size),
                modifier = Modifier.heightIn(min = 52.dp),
                icon = {},
            ) { Text(label, fontSize = 15.sp, maxLines = 1) }
        }
    }
}
