package com.smartalarm.app.ui

import android.app.Activity
import android.content.Intent
import android.media.RingtoneManager
import android.net.Uri
import android.provider.Settings
import android.text.format.DateFormat
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material3.AlertDialog
import androidx.core.content.IntentCompat
import com.smartalarm.app.alarm.AlarmSound
import com.smartalarm.app.alarm.SpotifyRemote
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
    var choosingCalm by remember { mutableStateOf(false) }
    var choosingSpotify by remember { mutableStateOf(false) }
    val context = LocalContext.current

    // 폰 알람음 고르기(안드로이드 기본 창). 고르는 동안 미리 들어 볼 수 있다.
    val ringtonePicker = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        if (result.resultCode != Activity.RESULT_OK) return@rememberLauncherForActivityResult
        val uri = result.data?.let {
            IntentCompat.getParcelableExtra(it, RingtoneManager.EXTRA_RINGTONE_PICKED_URI, Uri::class.java)
        }
        sound = if (uri == null || uri == Settings.System.DEFAULT_ALARM_ALERT_URI) {
            SoundChoice(AlarmSound.DEFAULT, null, null)
        } else {
            SoundChoice(AlarmSound.RINGTONE, uri.toString(), AlarmSound.ringtoneTitle(context, uri))
        }
    }
    // 내 음악 파일 고르기. 앱을 다시 켜도 읽을 수 있게 읽기 권한을 계속 유지해 둔다.
    val filePicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        try {
            context.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
        } catch (_: SecurityException) {
            // 계속 읽을 권한을 주지 않는 파일 앱도 있다. 이 경우 나중에 못 읽으면 기본 알람음으로 울린다.
        }
        sound = SoundChoice(AlarmSound.FILE, uri.toString(), AlarmSound.fileTitle(context, uri))
    }

    if (choosingSound) {
        SoundChooserDialog(
            onDismiss = { choosingSound = false },
            onDefault = {
                choosingSound = false
                sound = SoundChoice(AlarmSound.DEFAULT, null, null)
            },
            onRingtone = {
                choosingSound = false
                val existing = if (sound.type == AlarmSound.RINGTONE) sound.uri?.let(Uri::parse)
                else Settings.System.DEFAULT_ALARM_ALERT_URI
                ringtonePicker.launch(
                    Intent(RingtoneManager.ACTION_RINGTONE_PICKER)
                        .putExtra(RingtoneManager.EXTRA_RINGTONE_TYPE, RingtoneManager.TYPE_ALARM)
                        .putExtra(RingtoneManager.EXTRA_RINGTONE_SHOW_SILENT, false)
                        .putExtra(RingtoneManager.EXTRA_RINGTONE_SHOW_DEFAULT, true)
                        .putExtra(RingtoneManager.EXTRA_RINGTONE_EXISTING_URI, existing)
                        .putExtra(RingtoneManager.EXTRA_RINGTONE_TITLE, "알람 소리"),
                )
            },
            onFile = {
                choosingSound = false
                filePicker.launch(arrayOf("audio/*"))
            },
            onMusicApp = {
                choosingSound = false
                sound = SoundChoice(AlarmSound.MUSIC_APP, null, null)
            },
            onCalm = {
                choosingSound = false
                choosingCalm = true
            },
            onSpotify = {
                choosingSound = false
                choosingSpotify = true
            },
        )
    }
    if (choosingCalm) {
        CalmMusicDialog(
            selectedKey = sound.uri.takeIf { sound.type == AlarmSound.BUILTIN },
            onDismiss = { choosingCalm = false },
            onPick = { track ->
                choosingCalm = false
                sound = SoundChoice(AlarmSound.BUILTIN, track.key, track.title)
            },
        )
    }
    if (choosingSpotify) {
        SpotifyPlaylistDialog(
            initialUri = sound.uri.takeIf { sound.type == AlarmSound.SPOTIFY },
            initialName = sound.name.takeIf { sound.type == AlarmSound.SPOTIFY },
            onDismiss = { choosingSpotify = false },
            onPick = { uri, name ->
                choosingSpotify = false
                sound = SoundChoice(AlarmSound.SPOTIFY, uri, name)
            },
        )
    }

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
                            "얕은 잠일 때 조금 일찍 깨워요",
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
                        "수면 측정을 켜고 자야 동작해요. 측정하지 않았거나 계속 깊이 자면 " +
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
                            AlarmSound.label(sound.type, sound.name),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Text("바꾸기", color = MaterialTheme.colorScheme.primary)
                }
                if (sound.type == AlarmSound.SPOTIFY) {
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
                if (sound.type == AlarmSound.MUSIC_APP) {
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

private data class SoundChoice(val type: Int, val uri: String?, val name: String?)

/** 알람 소리 종류 고르기. 확실한 것부터 위에 둔다. */
@Composable
private fun SoundChooserDialog(
    onDismiss: () -> Unit,
    onDefault: () -> Unit,
    onRingtone: () -> Unit,
    onFile: () -> Unit,
    onMusicApp: () -> Unit,
    onCalm: () -> Unit,
    onSpotify: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("알람 소리") },
        text = {
            Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                SoundOption("기본 알람음", "폰에 설정된 알람음", onDefault)
                SoundOption("잔잔한 기상 음악", "앱에 들어 있는 곡 3개. 들어 보고 골라요", onCalm)
                SoundOption("폰 알람음 고르기", "폰에 있는 알람음 중에서 골라요", onRingtone)
                SoundOption("내 음악 파일", "MP3 같은 음악 파일. 인터넷 없이도 울려요", onFile)
                SoundOption(
                    "음악 앱에서 이어 듣기",
                    "Spotify·유튜브 뮤직·멜론 등에서 마지막으로 듣던 음악. 인터넷이 필요할 수 있어요",
                    onMusicApp,
                )
                SoundOption(
                    "Spotify 플레이리스트",
                    if (SpotifyRemote.isConfigured) "Premium 계정이 있으면 원하는 플레이리스트를 골라요"
                    else "Premium 계정 + 개발자 등록이 필요해요",
                    onSpotify,
                )
            }
        },
        confirmButton = {},
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } },
    )
}

@Composable
private fun SoundOption(title: String, description: String, onClick: () -> Unit) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(MaterialTheme.shapes.small)
            .clickable(onClick = onClick)
            .padding(vertical = 10.dp, horizontal = 4.dp),
    ) {
        Text(title, style = MaterialTheme.typography.titleSmall)
        Text(description, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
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
