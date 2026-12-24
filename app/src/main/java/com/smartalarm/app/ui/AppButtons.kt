package com.smartalarm.app.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.heightIn
import androidx.compose.material3.ButtonColors
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ProvideTextStyle
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.material3.Button as M3Button
import androidx.compose.material3.FilledTonalButton as M3FilledTonalButton
import androidx.compose.material3.OutlinedButton as M3OutlinedButton
import androidx.compose.material3.TextButton as M3TextButton

/*
 * 앱 전체 버튼(2026-11-24 사용자: "버튼들이 작은 것 같아").
 * Material 기본(높이 40dp, 글씨 15sp)보다 크게: 높이 52dp, 글씨 17sp, 좌우 여백 넓게.
 * 같은 이름으로 만들어 두어서, 화면 파일은 material3 버튼 대신 이것을 import 없이 쓴다.
 * (알람이 울리는 화면 AlarmActivity는 따로 크게 만들어 두어서 material3 버튼을 그대로 쓴다)
 */

private val MinHeight = 52.dp
private val FilledPadding = PaddingValues(horizontal = 28.dp, vertical = 12.dp)
private val TextPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp)

@Composable
private fun BigLabel(content: @Composable () -> Unit) =
    ProvideTextStyle(MaterialTheme.typography.labelLarge.copy(fontSize = 17.sp, lineHeight = 24.sp), content)

@Composable
fun TextButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    colors: ButtonColors = ButtonDefaults.textButtonColors(),
    content: @Composable RowScope.() -> Unit,
) = M3TextButton(
    onClick = onClick,
    modifier = modifier.heightIn(min = MinHeight),
    enabled = enabled,
    colors = colors,
    contentPadding = TextPadding,
) { BigLabel { content() } }

@Composable
fun Button(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    colors: ButtonColors = ButtonDefaults.buttonColors(),
    contentPadding: PaddingValues = FilledPadding,
    content: @Composable RowScope.() -> Unit,
) = M3Button(
    onClick = onClick,
    modifier = modifier.heightIn(min = MinHeight),
    enabled = enabled,
    colors = colors,
    contentPadding = contentPadding,
) { BigLabel { content() } }

@Composable
fun OutlinedButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    colors: ButtonColors = ButtonDefaults.outlinedButtonColors(),
    border: BorderStroke? = null,
    contentPadding: PaddingValues = FilledPadding,
    content: @Composable RowScope.() -> Unit,
) = M3OutlinedButton(
    onClick = onClick,
    modifier = modifier.heightIn(min = MinHeight),
    enabled = enabled,
    colors = colors,
    border = border ?: ButtonDefaults.outlinedButtonBorder(enabled),
    contentPadding = contentPadding,
) { BigLabel { content() } }

@Composable
fun FilledTonalButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    content: @Composable RowScope.() -> Unit,
) = M3FilledTonalButton(
    onClick = onClick,
    modifier = modifier.heightIn(min = MinHeight),
    enabled = enabled,
    contentPadding = FilledPadding,
) { BigLabel { content() } }
