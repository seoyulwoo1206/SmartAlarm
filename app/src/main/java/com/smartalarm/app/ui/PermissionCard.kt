package com.smartalarm.app.ui

import android.Manifest
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect

/**
 * 알람에 필요한 권한 중 빠진 것만 보여 주는 안내 카드.
 * 설정 화면에 다녀오면(화면이 다시 보일 때) 상태를 새로 확인한다.
 */
@Composable
fun PermissionCard() {
    val context = LocalContext.current
    var missing by remember { mutableStateOf(AlarmPermissions.missing(context)) }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        missing = AlarmPermissions.missing(context)
    }

    // 알림은 먼저 시스템 허용 창을 띄우고, 이미 거절했으면 설정 화면으로 보낸다.
    val notificationLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { granted ->
        if (!granted) open(context, AlarmPermissions.settingsIntent(context, AlarmPermission.NOTIFICATIONS))
        missing = AlarmPermissions.missing(context)
    }

    if (missing.isEmpty()) return

    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                "알람이 확실히 울리려면 설정이 필요해요",
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onErrorContainer,
            )
            missing.forEach { permission ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                        Text(
                            permission.title,
                            style = MaterialTheme.typography.bodyLarge,
                            color = MaterialTheme.colorScheme.onErrorContainer,
                        )
                        Text(
                            permission.why,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onErrorContainer,
                        )
                    }
                    FilledTonalButton(
                        onClick = {
                            if (permission == AlarmPermission.NOTIFICATIONS &&
                                Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU
                            ) {
                                notificationLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                            } else {
                                open(context, AlarmPermissions.settingsIntent(context, permission))
                            }
                        },
                    ) { Text("설정하기") }
                }
            }
            if (AlarmPermissions.isSamsung && AlarmPermission.BATTERY in missing) {
                Text(
                    "삼성 폰은 추가로: 설정 → 배터리 → 백그라운드 사용 제한 → " +
                        "'절전 예외 앱'에 스마트 알람을 넣어 주세요.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onErrorContainer,
                )
            }
        }
    }
}

/** 기기마다 없는 설정 화면이 있어서, 실패하면 앱 정보 화면으로 대신 연다. */
private fun open(context: Context, intent: Intent) {
    try {
        context.startActivity(intent)
    } catch (_: ActivityNotFoundException) {
        context.startActivity(AlarmPermissions.appDetails(Uri.parse("package:${context.packageName}")))
    }
}
