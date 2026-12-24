package com.smartalarm.app.ui

import android.text.format.DateFormat
import com.smartalarm.app.alarm.AlarmSound
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TimePicker
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.smartalarm.app.R
import com.smartalarm.app.alarm.RepeatDays
import com.smartalarm.app.data.Alarm
import com.smartalarm.app.data.AppSettings
import com.smartalarm.app.data.SettingsRepository
import com.smartalarm.app.sleep.SmartWake
import java.time.DayOfWeek

/** 알람 추가·수정 창. [onDelete]가 null이면 새 알람이라 삭제 버튼을 숨긴다. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AlarmEditDialog(
    initial: Alarm,
    onDismiss: () -> Unit,
    onSave: (Alarm) -> Unit,
    onDelete: (() -> Unit)?,
) {
    val is24Hour = DateFormat.is24HourFormat(LocalContext.current)
    val timeState = rememberTimePickerState(initial.hour, initial.minute, is24Hour)
    var days by remember { mutableIntStateOf(initial.repeatDays) }
    var label by remember { mutableStateOf(initial.label) }
    var smartWindow by remember { mutableIntStateOf(initial.smartWindowMinutes) }
    var sound by remember { mutableStateOf(SoundChoice(initial.soundType, initial.soundUri, initial.soundName)) }
    var choosingSound by remember { mutableStateOf(false) }
    val context = LocalContext.current
    // "기본 소리"로 둔 알람이 지금 무엇으로 울리는지 보여 주려고 설정의 기본 알람 소리를 읽는다.
    val settingsFlow = remember { SettingsRepository(context).settings }
    val settings by settingsFlow.collectAsState(initial = AppSettings())
    val defaultLabel = AlarmSound.label(settings.defaultSoundType, settings.defaultSoundName)
    val effectiveType = if (sound.type == AlarmSound.DEFAULT) settings.defaultSoundType else sound.type

    SoundPicker(
        open = choosingSound,
        current = sound,
        forDefault = false,
        defaultLabel = defaultLabel,
        onClose = { choosingSound = false },
        onPick = { sound = it },
    )

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Surface(
            shape = MaterialTheme.shapes.extraLarge,
            color = MaterialTheme.colorScheme.surfaceContainerHigh,
            modifier = Modifier.padding(16.dp),
        ) {
            Column(
                modifier = Modifier
                    .verticalScroll(rememberScrollState())
                    .padding(20.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                TimePicker(state = timeState)

                Text(
                    stringResource(R.string.repeat),
                    style = MaterialTheme.typography.titleSmall,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 8.dp, bottom = 8.dp),
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    DayOfWeek.entries.forEach { day ->
                        DayToggle(
                            text = AlarmFormat.dayShort(day),
                            selected = RepeatDays.contains(days, day),
                            onClick = { days = RepeatDays.toggle(days, day) },
                        )
                    }
                }

                OutlinedTextField(
                    value = label,
                    onValueChange = { label = it },
                    label = { Text(stringResource(R.string.label_hint)) },
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 16.dp),
                )

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 16.dp),
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("스마트 알람", style = MaterialTheme.typography.titleSmall)
                        Text(
                            "뒤척임이 느껴지면 조금 일찍 깨워요",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Switch(
                        checked = smartWindow > 0,
                        onCheckedChange = { on -> smartWindow = if (on) SmartWake.DEFAULT_WINDOW_MINUTES else 0 },
                    )
                }
                if (smartWindow > 0) {
                    SingleChoiceSegmentedButtonRow(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 8.dp),
                    ) {
                        SmartWake.WINDOW_CHOICES.forEachIndexed { i, minutes ->
                            SegmentedButton(
                                selected = smartWindow == minutes,
                                onClick = { smartWindow = minutes },
                                shape = SegmentedButtonDefaults.itemShape(i, SmartWake.WINDOW_CHOICES.size),
                                modifier = Modifier.heightIn(min = 52.dp),
                            ) { Text("${minutes}분 전부터") }
                        }
                    }
                    Text(
                        "수면 측정을 켜고 자야 동작해요. 측정하지 않았거나 뒤척임이 없으면 " +
                            "정해진 시각에 울려요.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 8.dp),
                    )
                }

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 16.dp)
                        .clickable { choosingSound = true },
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("알람 소리", style = MaterialTheme.typography.titleSmall)
                        Text(
                            AlarmSound.alarmLabel(sound.type, sound.name, settings.defaultSoundType, settings.defaultSoundName),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Text("바꾸기", color = MaterialTheme.colorScheme.primary)
                }
                if (effectiveType == AlarmSound.SPOTIFY) {
                    Text(
                        "자기 전에 Spotify 앱에 로그인돼 있는지만 확인하세요. " +
                            "15초 안에 음악이 안 나오면 기본 알람음이 울려요.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 8.dp),
                    )
                }
                if (effectiveType == AlarmSound.MUSIC_APP) {
                    Text(
                        "자기 전에 Spotify·유튜브 뮤직 같은 앱에서 듣고 싶은 곡을 한 번 틀었다가 멈춰 두세요. " +
                            "알람 때 그 곡을 이어서 재생해요. 10초 안에 음악이 안 나오면 기본 알람음이 울려요.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 8.dp),
                    )
                }

                Spacer(Modifier.height(16.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (onDelete != null) {
                        TextButton(onClick = onDelete) {
                            Text(stringResource(R.string.delete), color = MaterialTheme.colorScheme.error)
                        }
                    }
                    Spacer(Modifier.weight(1f))
                    TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) }
                    Button(
                        onClick = {
                            onSave(
                                initial.copy(
                                    hour = timeState.hour,
                                    minute = timeState.minute,
                                    repeatDays = days,
                                    label = label.trim(),
                                    smartWindowMinutes = smartWindow,
                                    soundType = sound.type,
                                    soundUri = sound.uri,
                                    soundName = sound.name,
                                    enabled = true,
                                ),
                            )
                        },
                    ) { Text(stringResource(R.string.save)) }
                }
            }
        }
    }
}

@Composable
private fun DayToggle(text: String, selected: Boolean, onClick: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier
            .size(40.dp)
            .clip(CircleShape)
            .background(if (selected) colors.primary else colors.surfaceVariant)
            .clickable(role = Role.Checkbox, onClick = onClick)
            .semantics {
                this.selected = selected
                contentDescription = "${text}요일"
            },
    ) {
        Text(text, color = if (selected) colors.onPrimary else colors.onSurfaceVariant)
    }
}
