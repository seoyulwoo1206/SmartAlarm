package com.smartalarm.app.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

/**
 * 앱 전체 색. "노을 자주"(2026-11-05): 따뜻한 보랏빛 어두운 바탕 + 앰버 포인트.
 * 완전 검정은 칙칙해 보여서 바꿨다. 여전히 어둡고 파란빛이 적어 밤에 눈이 덜 부시다.
 * 색을 바꾸려면 이 파일(과 위젯용 res/values/colors.xml)만 고치면 된다.
 * 글자 대비(바탕 기준): 기본 15.8, 보조 12.5, 흐린 글자 9.6, 앰버 9.4.
 * 2026-11-21 사용자 "글씨가 작고 흐리고 가늘어" → 보조·흐린 글자를 밝게, 글자 크기·굵기를 키움([AppTypography]).
 */
object AppColors {
    val background = Color(0xFF221826)

    /** 카드 바탕. 바탕보다 살짝 밝다. */
    val surface = Color(0xFF2C2030)

    /** 대화상자처럼 떠 있는 면. */
    val surfaceHigh = Color(0xFF362840)
    val divider = Color(0xFF3D2C40)

    val textPrimary = Color(0xFFFFF4E6)
    val textSecondary = Color(0xFFE6D8E2)
    val textMuted = Color(0xFFCDBDC9)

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

/**
 * 글자 크기·굵기. 기본(Material)보다 1~2sp 크고, 본문은 보통(400) 대신 중간(500) 굵기라 어두운 바탕에서도 또렷하다.
 */
private fun TextStyle.tuned(size: Int, line: Int, weight: FontWeight) =
    copy(fontSize = size.sp, lineHeight = line.sp, fontWeight = weight)

val AppTypography: Typography = Typography().let { t ->
    t.copy(
        headlineSmall = t.headlineSmall.tuned(26, 34, FontWeight.SemiBold),
        titleLarge = t.titleLarge.tuned(23, 30, FontWeight.SemiBold),
        titleMedium = t.titleMedium.tuned(18, 26, FontWeight.SemiBold),
        titleSmall = t.titleSmall.tuned(16, 23, FontWeight.SemiBold),
        bodyLarge = t.bodyLarge.tuned(17, 25, FontWeight.Medium),
        bodyMedium = t.bodyMedium.tuned(16, 23, FontWeight.Medium),
        bodySmall = t.bodySmall.tuned(14, 21, FontWeight.Medium),
        labelLarge = t.labelLarge.tuned(15, 21, FontWeight.SemiBold),
        labelMedium = t.labelMedium.tuned(14, 20, FontWeight.SemiBold),
        labelSmall = t.labelSmall.tuned(13, 18, FontWeight.SemiBold),
    )
}

@Composable
fun SmartAlarmTheme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = colorScheme, typography = AppTypography, content = content)
}
