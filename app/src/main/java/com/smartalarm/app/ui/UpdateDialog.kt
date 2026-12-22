package com.smartalarm.app.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.smartalarm.app.BuildConfig
import com.smartalarm.app.tracking.SleepTrackingService
import com.smartalarm.app.ui.theme.AppColors
import com.smartalarm.app.update.ReleaseInfo
import com.smartalarm.app.update.ReleaseNotes
import com.smartalarm.app.update.UpdateChecker
import com.smartalarm.app.update.UpdateInstaller
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Locale

private enum class Phase { INFO, NEED_PERMISSION, DOWNLOADING, INSTALLING }

/**
 * 새 버전 창(2026-11-27 사용자 요청 "앱 안에서 바로 설치까지"): 바뀐 것을 보여 주고 [업데이트]를 누르면
 * 내려받기 → 지문 확인 → 안드로이드 설치 화면. 처음엔 "이 출처 허용"을 켜도록 안내하고, 돌아오면 이어서 진행한다.
 */
@Composable
fun UpdateDialog(release: ReleaseInfo, onLater: () -> Unit, onDismiss: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var phase by remember { mutableStateOf(Phase.INFO) }
    var progress by remember { mutableFloatStateOf(0f) }
    var error by remember { mutableStateOf<String?>(null) }
    var job by remember { mutableStateOf<Job?>(null) }
    val installStatus by UpdateInstaller.status.collectAsState()
    val tracking by SleepTrackingService.state.collectAsState()

    fun start() {
        error = null
        UpdateInstaller.resetStatus()
        if (!UpdateInstaller.canInstall(context)) {
            phase = Phase.NEED_PERMISSION
            return
        }
        phase = Phase.DOWNLOADING
        progress = 0f
        job = scope.launch {
            try {
                val apk = UpdateInstaller.download(context, release) { progress = it }
                phase = Phase.INSTALLING
                withContext(Dispatchers.IO) { UpdateInstaller.install(context, apk) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                error = e.message ?: "업데이트에 실패했어요"
                phase = Phase.INFO
            }
        }
    }

    // 설치 화면에서 취소했거나 막혔으면 처음 화면으로 돌아가 이유를 보여 준다.
    LaunchedEffect(installStatus) {
        (installStatus as? UpdateInstaller.Status.Failed)?.let {
            error = it.message
            phase = Phase.INFO
        }
    }
    // "이 출처 허용" 설정에서 돌아오면 이어서 내려받는다.
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    DisposableEffect(lifecycle) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME && phase == Phase.NEED_PERMISSION && UpdateInstaller.canInstall(context)) {
                start()
            }
        }
        lifecycle.addObserver(observer)
        onDispose { lifecycle.removeObserver(observer) }
    }

    val notes = remember(release.notes) { ReleaseNotes.forDisplay(release.notes) }
    val size = if (release.apkSize > 0) String.format(Locale.US, " · %.1fMB", release.apkSize / 1_000_000.0) else ""

    AlertDialog(
        onDismissRequest = { if (phase == Phase.INFO || phase == Phase.NEED_PERMISSION) onDismiss() },
        properties = DialogProperties(dismissOnClickOutside = false),
        title = { Text("새 버전이 있어요") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text("${release.tag}$size · 지금 ${BuildConfig.RELEASE_TAG}", fontSize = 15.sp, color = AppColors.textMuted)
                when (phase) {
                    Phase.INFO -> {
                        if (notes.isNotBlank()) {
                            Column(
                                Modifier
                                    .heightIn(max = 260.dp)
                                    .verticalScroll(rememberScrollState()),
                            ) {
                                Text("바뀐 것", fontSize = 17.sp, color = AppColors.textPrimary)
                                Text(notes, fontSize = 16.sp, color = AppColors.textSecondary)
                            }
                        }
                        Text(
                            "알람·수면 기록은 그대로 남아요.",
                            fontSize = 15.sp,
                            color = AppColors.textMuted,
                        )
                        // 설치하면 앱이 잠깐 꺼지므로 하던 측정과 스마트 알람도 끝난다(알람 자체는 다시 예약돼 정시에 울린다).
                        if (tracking != null) {
                            Text(
                                "지금 수면 측정 중이에요. 업데이트하면 측정이 끊기니 일어난 뒤에 하는 게 좋아요.",
                                fontSize = 16.sp,
                                color = AppColors.danger,
                            )
                        }
                        error?.let { Text(it, fontSize = 16.sp, color = AppColors.danger) }
                    }
                    Phase.NEED_PERMISSION -> Text(
                        "처음 한 번만: 다음 화면에서 SmartAlarm의 \"이 출처 허용\"을 켜고 뒤로 돌아오세요. " +
                            "돌아오면 바로 내려받기를 시작해요.",
                        fontSize = 16.sp,
                        color = AppColors.textSecondary,
                    )
                    Phase.DOWNLOADING -> {
                        Text("내려받는 중 ${(progress * 100).toInt()}%", fontSize = 16.sp, color = AppColors.textSecondary)
                        LinearProgressIndicator(
                            progress = { progress },
                            color = AppColors.accent,
                            trackColor = AppColors.divider,
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                    Phase.INSTALLING -> Text(
                        "설치 화면에서 \"업데이트\"를 누르세요. Play 프로텍트 창이 뜨면 \"자세히\" → " +
                            "\"무시하고 설치하기\"를 고르면 돼요(이 앱은 Play 스토어 앱이 아니라서 떠요). " +
                            "설치가 끝나면 앱이 닫히니 다시 열어 주세요.",
                        fontSize = 16.sp,
                        color = AppColors.textSecondary,
                    )
                }
                if (phase == Phase.INFO || phase == Phase.NEED_PERMISSION) {
                    TextButton(onClick = {
                        context.startActivity(UpdateChecker.downloadPageIntent())
                        onDismiss()
                    }) { Text("브라우저로 받기", color = AppColors.textMuted) }
                }
            }
        },
        confirmButton = {
            when (phase) {
                Phase.INFO -> Button(onClick = { start() }) { Text(if (error == null) "업데이트" else "다시 시도") }
                Phase.NEED_PERMISSION -> Button(onClick = {
                    context.startActivity(UpdateInstaller.permissionIntent(context))
                }) { Text("허용하러 가기") }
                Phase.DOWNLOADING -> {}
                Phase.INSTALLING -> TextButton(onClick = onDismiss) { Text("닫기") }
            }
        },
        dismissButton = {
            when (phase) {
                Phase.INFO, Phase.NEED_PERMISSION -> TextButton(onClick = onLater) { Text("나중에") }
                Phase.DOWNLOADING -> TextButton(onClick = {
                    job?.cancel()
                    phase = Phase.INFO
                }) { Text("취소") }
                Phase.INSTALLING -> {}
            }
        },
    )
}
