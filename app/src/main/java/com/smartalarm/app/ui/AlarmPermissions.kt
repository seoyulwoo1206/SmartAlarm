package com.smartalarm.app.ui

import android.Manifest
import android.app.AlarmManager
import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
import androidx.core.content.ContextCompat

/** 알람이 확실히 울리기 위해 필요한 권한·설정. */
enum class AlarmPermission(val title: String, val why: String) {
    NOTIFICATIONS(
        "알림 허용",
        "알람이 울릴 때 화면을 띄우고 끄기 버튼을 보여 주려면 필요해요.",
    ),
    EXACT_ALARM(
        "정확한 시각 알람",
        "이게 꺼져 있으면 알람이 몇 분씩 늦게 울릴 수 있어요.",
    ),
    FULL_SCREEN(
        "잠금화면 위 알람 화면",
        "폰이 잠겨 있을 때 알람 화면을 크게 띄우려면 필요해요.",
    ),
    BATTERY(
        "배터리 최적화 제외",
        "절전 기능이 앱을 멈추면 알람이 안 울릴 수 있어요.",
    ),
}

object AlarmPermissions {
    fun missing(context: Context): List<AlarmPermission> = AlarmPermission.entries.filterNot { isGranted(context, it) }

    fun isGranted(context: Context, permission: AlarmPermission): Boolean = when (permission) {
        AlarmPermission.NOTIFICATIONS ->
            Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
                ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) ==
                PackageManager.PERMISSION_GRANTED

        AlarmPermission.EXACT_ALARM ->
            Build.VERSION.SDK_INT < Build.VERSION_CODES.S ||
                context.getSystemService(AlarmManager::class.java).canScheduleExactAlarms()

        AlarmPermission.FULL_SCREEN ->
            Build.VERSION.SDK_INT < Build.VERSION_CODES.UPSIDE_DOWN_CAKE ||
                context.getSystemService(NotificationManager::class.java).canUseFullScreenIntent()

        AlarmPermission.BATTERY ->
            context.getSystemService(PowerManager::class.java).isIgnoringBatteryOptimizations(context.packageName)
    }

    /** 해당 권한을 켤 수 있는 설정 화면. */
    fun settingsIntent(context: Context, permission: AlarmPermission): Intent {
        val pkg = Uri.parse("package:${context.packageName}")
        return when (permission) {
            AlarmPermission.NOTIFICATIONS ->
                Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                    .putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)

            AlarmPermission.EXACT_ALARM ->
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                    Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM, pkg)
                } else {
                    appDetails(pkg)
                }

            AlarmPermission.FULL_SCREEN ->
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                    Intent(Settings.ACTION_MANAGE_APP_USE_FULL_SCREEN_INTENT, pkg)
                } else {
                    appDetails(pkg)
                }

            // 앱 하나만 예외로 두는 확인 창을 바로 띄운다.
            AlarmPermission.BATTERY ->
                Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, pkg)
        }
    }

    fun appDetails(pkg: Uri): Intent = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, pkg)

    val isSamsung: Boolean get() = Build.MANUFACTURER.equals("samsung", ignoreCase = true)
}
