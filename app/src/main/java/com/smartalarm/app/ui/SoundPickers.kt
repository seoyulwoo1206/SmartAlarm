package com.smartalarm.app.ui

import android.media.AudioAttributes
import android.media.MediaPlayer
import android.util.Log
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import com.smartalarm.app.alarm.AlarmSound
import com.smartalarm.app.alarm.SpotifyRemote
import com.smartalarm.app.alarm.SpotifyUri
import com.spotify.android.appremote.api.SpotifyAppRemote

private const val TAG = "SoundPickers"

/** 앱에 넣은 잔잔한 기상 음악 고르기. 누르면 바로 미리 들어 볼 수 있다(미디어 볼륨). */
@Composable
fun CalmMusicDialog(
    selectedKey: String?,
    onDismiss: () -> Unit,
    onPick: (AlarmSound.BuiltinTrack) -> Unit,
) {
    val context = LocalContext.current
    var selected by rememberSaveable { mutableStateOf(selectedKey ?: AlarmSound.BUILTIN_TRACKS.first().key) }
    var playingKey by remember { mutableStateOf<String?>(null) }
    val preview = remember { arrayOfNulls<MediaPlayer>(1) }

    fun stopPreview() {
        preview[0]?.release()
        preview[0] = null
        playingKey = null
    }

    fun play(track: AlarmSound.BuiltinTrack) {
        stopPreview()
        try {
            preview[0] = MediaPlayer().apply {
                setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_MEDIA)
                        .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                        .build(),
                )
                setDataSource(context, AlarmSound.resourceUri(context, track.resId))
                isLooping = true
                prepare()
                start()
            }
            playingKey = track.key
        } catch (e: Exception) {
            Log.w(TAG, "미리 듣기 실패", e)
            stopPreview()
        }
    }

    DisposableEffect(Unit) { onDispose { stopPreview() } }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("잔잔한 기상 음악") },
        text = {
            Column {
                AlarmSound.BUILTIN_TRACKS.forEach { track ->
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(MaterialTheme.shapes.small)
                            .clickable(role = Role.RadioButton) {
                                selected = track.key
                                if (playingKey == track.key) stopPreview() else play(track)
                            }
                            .padding(vertical = 6.dp),
                    ) {
                        RadioButton(selected = selected == track.key, onClick = null)
                        Column(
                            modifier = Modifier
                                .weight(1f)
                                .padding(start = 8.dp),
                        ) {
                            Text(track.title, style = MaterialTheme.typography.titleSmall)
                            Text(
                                if (playingKey == track.key) "미리 듣는 중 · 다시 누르면 멈춰요" else track.description,
                                style = MaterialTheme.typography.bodySmall,
                                color = if (playingKey == track.key) {
                                    MaterialTheme.colorScheme.primary
                                } else {
                                    MaterialTheme.colorScheme.onSurfaceVariant
                                },
                            )
                        }
                    }
                }
                Text(
                    "앱에 들어 있는 곡이라 인터넷 없이도 울려요. 알람 때는 작게 시작해서 점점 커져요.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 8.dp),
                )
            }
        },
        confirmButton = {
            TextButton(onClick = { AlarmSound.builtin(selected)?.let(onPick) }) { Text("고르기") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("취소") } },
    )
}

/**
 * Spotify 플레이리스트 고르기(Premium 전용, 선택 기능).
 * 공유 링크를 붙여 넣고, 원하면 바로 연결해서 들어 볼 수 있다. 처음 연결할 때 Spotify가 허락을 묻는다.
 */
@Composable
fun SpotifyPlaylistDialog(
    initialUri: String?,
    initialName: String?,
    onDismiss: () -> Unit,
    onPick: (uri: String, name: String) -> Unit,
) {
    val context = LocalContext.current
    var text by rememberSaveable { mutableStateOf(initialUri.orEmpty()) }
    val parsed = SpotifyUri.parse(text)
    var title by rememberSaveable { mutableStateOf(initialName.takeIf { initialUri != null }) }
    var titleFor by rememberSaveable { mutableStateOf(initialUri) }
    var status by remember { mutableStateOf<String?>(null) }
    var connecting by remember { mutableStateOf(false) }
    var playing by remember { mutableStateOf(false) }
    var remote by remember { mutableStateOf<SpotifyAppRemote?>(null) }
    val currentParsed by rememberUpdatedState(parsed)

    DisposableEffect(Unit) {
        onDispose {
            remote?.let { if (playing) SpotifyRemote.pauseAndDisconnect(it) else SpotifyRemote.disconnect(it) }
        }
    }

    fun startPreview(uri: String) {
        val r = remote
        if (r != null && r.isConnected) {
            SpotifyRemote.play(r, uri)
            return
        }
        connecting = true
        status = "Spotify에 연결하는 중…"
        SpotifyRemote.connect(context, showAuth = true) { connected, error ->
            connecting = false
            if (connected == null) {
                status = SpotifyRemote.describe(error)
                return@connect
            }
            remote = connected
            status = null
            connected.userApi.capabilities.setResultCallback { caps ->
                if (!caps.canPlayOnDemand) {
                    status = "이 Spotify 계정은 Premium이 아니라서 원하는 플레이리스트를 고를 수 없어요. " +
                        "다른 알람 소리를 써 주세요."
                }
            }
            connected.playerApi.subscribeToPlayerState().setEventCallback { state -> playing = !state.isPaused }
            connected.playerApi.subscribeToPlayerContext().setEventCallback { ctx ->
                // 지금 고른 링크의 이름만 받아 둔다(다른 곡이 틀어져 있던 정보는 무시).
                val now = currentParsed
                if (now != null && ctx.uri == now && !ctx.title.isNullOrBlank()) {
                    title = ctx.title
                    titleFor = now
                }
            }
            currentParsed?.let { SpotifyRemote.play(connected, it) }
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Spotify 플레이리스트") },
        text = {
            Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                if (!SpotifyRemote.isConfigured) {
                    Text(
                        "Spotify Premium이 있는 사람만 쓰는 기능이에요. 쓰려면 Spotify 개발자 대시보드에 이 앱을 " +
                            "등록하고 받은 Client ID를 앱에 넣어 다시 빌드해야 해요. 다른 알람 소리는 그대로 쓸 수 있어요.",
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    return@Column
                }
                Text(
                    "Spotify에서 플레이리스트(또는 앨범·아티스트)의 ⋯ → 공유 → 링크 복사를 누른 뒤 여기에 붙여 넣으세요. " +
                        "알람 때 섞어서 재생하고, 15초 안에 음악이 안 나오면 기본 알람음이 울려요.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                OutlinedTextField(
                    value = text,
                    onValueChange = { text = it },
                    label = { Text("Spotify 링크") },
                    singleLine = true,
                    isError = text.isNotBlank() && parsed == null,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 12.dp),
                )
                val hint = when {
                    text.isBlank() -> null
                    parsed != null -> if (title != null && titleFor == parsed) "✓ $title" else "✓ 링크를 알아봤어요"
                    SpotifyUri.isShortLink(text) ->
                        "짧은 링크(spotify.link)는 못 읽어요. 브라우저에서 열어 open.spotify.com 주소를 복사해 주세요."
                    else -> "플레이리스트·앨범·아티스트 링크가 아니에요."
                }
                hint?.let {
                    Text(
                        it,
                        style = MaterialTheme.typography.bodySmall,
                        color = if (parsed != null) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error,
                        modifier = Modifier.padding(top = 4.dp),
                    )
                }
                OutlinedButton(
                    enabled = parsed != null && !connecting,
                    onClick = {
                        val r = remote
                        if (playing && r != null) {
                            r.playerApi.pause()
                        } else {
                            parsed?.let(::startPreview)
                        }
                    },
                    modifier = Modifier.padding(top = 8.dp),
                ) { Text(if (playing) "멈추기" else "연결하고 들어 보기") }
                status?.let {
                    Text(it, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(top = 4.dp))
                }
                if (!SpotifyRemote.isInstalled(context)) {
                    Text(
                        "이 폰에 Spotify 앱이 없어요. 알람 때는 기본 알람음이 울려요.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                        modifier = Modifier.padding(top = 4.dp),
                    )
                }
            }
        },
        confirmButton = {
            if (SpotifyRemote.isConfigured) {
                TextButton(
                    enabled = parsed != null,
                    onClick = {
                        val uri = parsed ?: return@TextButton
                        onPick(uri, title.takeIf { titleFor == uri } ?: "플레이리스트")
                    },
                ) { Text("고르기") }
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(if (SpotifyRemote.isConfigured) "취소" else "닫기") } },
    )
}
