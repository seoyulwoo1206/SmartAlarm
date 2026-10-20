package com.smartalarm.app.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

/**
 * 앱 전체 색. "미니멀 앰버": 완전 검정 바탕 + 따뜻한 주황 포인트.
 * 파란빛이 적어 밤에 눈이 덜 부시다. 색을 바꾸려면 이 파일만 고치면 된다.
 */
object AppColors {
    val background = Color(0xFF000000)

    /** 카드·그래프 바탕. 검정보다 아주 살짝 밝다. */
    val surface = Color(0xFF0F0D0B)

    /** 대화상자처럼 떠 있는 면. */
    val surfaceHigh = Color(0xFF1A1714)
    val divider = Color(0xFF2A2622)

    val textPrimary = Color(0xFFF2EDE6)
    val textSecondary = Color(0xFF9A8F80)
    val textMuted = Color(0xFF6B6258)

    val accent = Color(0xFFF0A640)
    val onAccent = Color(0xFF1F1405)
    val accentContainer = Color(0xFF3A2808)
    val onAccentContainer = Color(0xFFFFDDB0)

    val danger = Color(0xFFE66767)
    val dangerContainer = Color(0xFF3A1414)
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
    // 카드 기본 바탕: 검정 위에서 경계가 보일 만큼만 밝게.
    surfaceContainerHighest = Color(0xFF15120F),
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
