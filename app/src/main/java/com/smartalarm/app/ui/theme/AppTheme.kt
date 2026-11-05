package com.smartalarm.app.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

/**
 * 앱 전체 색. "노을 자주"(2026-11-05): 따뜻한 보랏빛 어두운 바탕 + 앰버 포인트.
 * 완전 검정은 칙칙해 보여서 바꿨다. 여전히 어둡고 파란빛이 적어 밤에 눈이 덜 부시다.
 * 색을 바꾸려면 이 파일(과 위젯용 res/values/colors.xml)만 고치면 된다.
 * 글자 대비(바탕 기준): 기본 15.8, 보조 8.9, 흐린 글자 5.2, 앰버 9.4 — 모두 4.5 이상.
 */
object AppColors {
    val background = Color(0xFF221826)

    /** 카드 바탕. 바탕보다 살짝 밝다. */
    val surface = Color(0xFF2C2030)

    /** 대화상자처럼 떠 있는 면. */
    val surfaceHigh = Color(0xFF362840)
    val divider = Color(0xFF3D2C40)

    val textPrimary = Color(0xFFFFF4E6)
    val textSecondary = Color(0xFFC9B6C4)
    val textMuted = Color(0xFF9C889A)

    val accent = Color(0xFFF6B350)
    val onAccent = Color(0xFF2A1A05)
    val accentContainer = Color(0xFF4A3320)
    val onAccentContainer = Color(0xFFFFDDB0)

    val danger = Color(0xFFF07A7A)
    val dangerContainer = Color(0xFF4A1C24)
    val onDangerContainer = Color(0xFFFFDAD6)
}

private val colorScheme = darkColorScheme(
    primary = AppColors.accent,
    onPrimary = AppColors.onAccent,
    primaryContainer = AppColors.accentContainer,
    onPrimaryContainer = AppColors.onAccentContainer,
    secondary = AppColors.accent,
    onSecondary = AppColors.onAccent,
    secondaryContainer = AppColors.accentContainer,
    onSecondaryContainer = AppColors.onAccentContainer,
    tertiary = AppColors.accent,
    onTertiary = AppColors.onAccent,
    background = AppColors.background,
    onBackground = AppColors.textPrimary,
    surface = AppColors.background,
    onSurface = AppColors.textPrimary,
    surfaceVariant = AppColors.surface,
    onSurfaceVariant = AppColors.textSecondary,
    surfaceContainerLowest = AppColors.background,
    surfaceContainerLow = AppColors.surface,
    surfaceContainer = AppColors.surface,
    surfaceContainerHigh = AppColors.surfaceHigh,
    // 카드 기본 바탕: 바탕 위에서 경계가 보일 만큼만 밝게.
    surfaceContainerHighest = AppColors.surface,
    outline = AppColors.textMuted,
    outlineVariant = AppColors.divider,
    error = AppColors.danger,
    errorContainer = AppColors.dangerContainer,
    onErrorContainer = AppColors.onDangerContainer,
)

@Composable
fun SmartAlarmTheme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = colorScheme, content = content)
}
