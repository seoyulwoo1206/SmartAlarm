package com.smartalarm.app.ui

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.media.RingtoneManager
import android.net.Uri
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.content.IntentCompat
import com.smartalarm.app.alarm.AlarmSound
import com.smartalarm.app.alarm.SpotifyRemote

/** 알람 소리 하나: 종류·주소·이름(Alarm.soundType/soundUri/soundName과 같은 뜻). */
data class SoundChoice(val type: Int, val uri: String?, val name: String?)

/** 폰에 저장된 파일만 고르게 한다. 클라우드(드라이브 등)에만 있는 파일은 알람 때 인터넷이 없으면 못 읽는다. */
private class OpenLocalDocument : ActivityResultContracts.OpenDocument() {
    override fun createIntent(context: Context, input: Array<String>): Intent =
        super.createIntent(context, input).putExtra(Intent.EXTRA_LOCAL_ONLY, true)
}

/**
 * 알람 소리 고르기 전체 흐름(종류 고르기 → 기상 음악·폰 알람음·음악 파일·Spotify 창).
 * 알람 편집 창과 설정의 "기본 알람 소리"가 같이 쓴다.
 *
 * @param open true면 종류 고르기 창을 띄운다. 창을 닫거나 다음 단계로 넘어가면 [onClose].
 * @param forDefault 설정의 기본 소리를 고를 때 true: 첫 항목이 "폰 기본 알람음"이 된다.
 *   알람 편집 창(false)에서는 첫 항목이 "기본 소리"(= 설정을 따라감, 지금 [defaultLabel]).
 */
@Composable
fun SoundPicker(
    open: Boolean,
    current: SoundChoice,
    forDefault: Boolean,
    defaultLabel: String,
    onClose: () -> Unit,
    onPick: (SoundChoice) -> Unit,
) {
    val context = LocalContext.current
    val pick by rememberUpdatedState(onPick)
    var choosingCalm by remember { mutableStateOf(false) }
    var choosingSpotify by remember { mutableStateOf(false) }

    // 폰 알람음 고르기(안드로이드 기본 창). 고르는 동안 미리 들어 볼 수 있다.
    val ringtonePicker = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        if (result.resultCode != Activity.RESULT_OK) return@rememberLauncherForActivityResult
        val uri = result.data?.let {
            IntentCompat.getParcelableExtra(it, RingtoneManager.EXTRA_RINGTONE_PICKED_URI, Uri::class.java)
        }
        pick(
            when {
                uri != null && uri != Settings.System.DEFAULT_ALARM_ALERT_URI ->
                    SoundChoice(AlarmSound.RINGTONE, uri.toString(), AlarmSound.ringtoneTitle(context, uri))
                forDefault -> SoundChoice(AlarmSound.DEFAULT, null, null)
                // 알람에서 "폰 기본 알람음"을 고르면, 설정의 기본 소리를 바꿔도 이 알람은 폰 기본 알람음으로 남는다.
                else -> SoundChoice(AlarmSound.RINGTONE, Settings.System.DEFAULT_ALARM_ALERT_URI.toString(), "폰 기본 알람음")
            },
        )
    }
    // 내 음악 파일 고르기. 앱을 다시 켜도 읽을 수 있게 읽기 권한을 계속 유지해 둔다.
    val filePicker = rememberLauncherForActivityResult(remember { OpenLocalDocument() }) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        try {
            context.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
        } catch (_: SecurityException) {
            // 계속 읽을 권한을 주지 않는 파일 앱도 있다. 이 경우 나중에 못 읽으면 기본 알람음으로 울린다.
        }
        pick(SoundChoice(AlarmSound.FILE, uri.toString(), AlarmSound.fileTitle(context, uri)))
    }

    if (open) {
        AlertDialog(
            onDismissRequest = onClose,
            title = { Text(if (forDefault) "기본 알람 소리" else "알람 소리") },
            text = {
                Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                    if (forDefault) {
                        SoundOption("폰 기본 알람음", "폰에 설정된 알람음") {
                            onClose()
                            pick(SoundChoice(AlarmSound.DEFAULT, null, null))
                        }
                    } else {
                        SoundOption("기본 소리", "지금: $defaultLabel · 설정에서 바꾸면 같이 바뀌어요") {
                            onClose()
                            pick(SoundChoice(AlarmSound.DEFAULT, null, null))
                        }
                    }
                    SoundOption("잔잔한 기상 음악", "앱에 들어 있는 곡 3개. 들어 보고 골라요") {
                        onClose()
                        choosingCalm = true
                    }
                    SoundOption("폰 알람음 고르기", "폰에 있는 알람음 중에서 골라요") {
                        onClose()
                        val existing = if (current.type == AlarmSound.RINGTONE) current.uri?.let(Uri::parse)
                        else Settings.System.DEFAULT_ALARM_ALERT_URI
                        ringtonePicker.launch(
                            Intent(RingtoneManager.ACTION_RINGTONE_PICKER)
                                .putExtra(RingtoneManager.EXTRA_RINGTONE_TYPE, RingtoneManager.TYPE_ALARM)
                                .putExtra(RingtoneManager.EXTRA_RINGTONE_SHOW_SILENT, false)
                                .putExtra(RingtoneManager.EXTRA_RINGTONE_SHOW_DEFAULT, true)
                                .putExtra(RingtoneManager.EXTRA_RINGTONE_EXISTING_URI, existing)
                                .putExtra(RingtoneManager.EXTRA_RINGTONE_TITLE, "알람 소리"),
                        )
                    }
                    SoundOption("내 음악 파일", "MP3 같은 음악 파일. 인터넷 없이도 울려요") {
                        onClose()
                        filePicker.launch(arrayOf("audio/*"))
                    }
                    SoundOption(
                        "음악 앱에서 이어 듣기",
                        "Spotify·유튜브 뮤직·멜론 등에서 마지막으로 듣던 음악. 인터넷이 필요할 수 있어요",
                    ) {
                        onClose()
                        pick(SoundChoice(AlarmSound.MUSIC_APP, null, null))
                    }
                    SoundOption(
                        "Spotify 플레이리스트",
                        if (SpotifyRemote.isConfigured) "Premium 계정이 있으면 원하는 플레이리스트를 골라요"
                        else "Premium 계정 + 개발자 등록이 필요해요",
                    ) {
                        onClose()
                        choosingSpotify = true
                    }
                }
            },
            confirmButton = {},
            dismissButton = { TextButton(onClick = onClose) { Text("취소") } },
        )
    }
    if (choosingCalm) {
        CalmMusicDialog(
            selectedKey = current.uri.takeIf { current.type == AlarmSound.BUILTIN },
            onDismiss = { choosingCalm = false },
            onPick = { track ->
                choosingCalm = false
                pick(SoundChoice(AlarmSound.BUILTIN, track.key, track.title))
            },
        )
    }
    if (choosingSpotify) {
        SpotifyPlaylistDialog(
            initialUri = current.uri.takeIf { current.type == AlarmSound.SPOTIFY },
            initialName = current.name.takeIf { current.type == AlarmSound.SPOTIFY },
            onDismiss = { choosingSpotify = false },
            onPick = { uri, name ->
                choosingSpotify = false
                pick(SoundChoice(AlarmSound.SPOTIFY, uri, name))
            },
        )
    }
}

@Composable
private fun SoundOption(title: String, description: String, onClick: () -> Unit) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(MaterialTheme.shapes.small)
            .clickable(onClick = onClick)
            .padding(vertical = 12.dp, horizontal = 4.dp),
    ) {
        Text(title, style = MaterialTheme.typography.titleSmall)
        Text(description, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}
