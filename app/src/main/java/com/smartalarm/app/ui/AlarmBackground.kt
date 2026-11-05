package com.smartalarm.app.ui

import androidx.compose.animation.core.InfiniteTransition
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import com.smartalarm.app.R
import kotlin.math.PI
import kotlin.math.sin

/**
 * 알람 화면 배경: 오로라 사진과 노을 사진이 번갈아 스르르 바뀌고,
 * 사진은 아주 천천히 흘러가듯 움직이며 그 위로 빛이 은은하게 일렁인다.
 *
 * 사진 출처(NASA, 저작권 없는 공개 자료):
 * - 오로라: iss072e188141, 국제우주정거장에서 본 북태평양 위 오로라 (2024-11-15)
 * - 노을: KSC-2014-3453, 케네디 우주센터의 해 질 녘, NASA/Ben Smegelsky (2014-08-10)
 */
@Composable
fun AlarmBackground(modifier: Modifier = Modifier) {
    val motion = rememberInfiniteTransition(label = "alarm-background")
    // 한 바퀴: 오로라 → (천천히 바뀜) → 노을 → (천천히 바뀜) → 오로라
    val cycle by motion.loop(CYCLE_MS, RepeatMode.Restart)
    // 좌우로 흘러가는 움직임과 살짝 다가왔다 멀어지는 움직임. 주기를 서로 다르게 해 반복이 덜 느껴지게.
    val pan by motion.loop(23_000, RepeatMode.Reverse)
    val zoom by motion.loop(17_000, RepeatMode.Reverse)
    val glow by motion.loop(13_000, RepeatMode.Restart)

    val sunset = sunsetAlpha(cycle)
    Box(modifier.fillMaxSize().background(Color.Black)) {
        DriftingPhoto(R.drawable.alarm_bg_aurora, alpha = 1f, pan = pan, zoom = zoom)
        DriftingPhoto(R.drawable.alarm_bg_sunset, alpha = sunset, pan = 1f - pan, zoom = 1f - zoom)
        FlowingLight(glow, sunset)
        // 시계 글자와 버튼이 사진 위에서도 잘 보이게 위아래를 살짝 어둡게.
        Box(
            Modifier.fillMaxSize().background(
                Brush.verticalGradient(
                    0f to Color.Black.copy(alpha = 0.45f),
                    0.4f to Color.Black.copy(alpha = 0.1f),
                    0.65f to Color.Black.copy(alpha = 0.2f),
                    1f to Color.Black.copy(alpha = 0.7f),
                ),
            ),
        )
    }
}

@Composable
private fun DriftingPhoto(res: Int, alpha: Float, pan: Float, zoom: Float) {
    if (alpha <= 0f) return
    Image(
        painter = painterResource(res),
        contentDescription = null,
        contentScale = ContentScale.Crop,
        modifier = Modifier
            .fillMaxSize()
            .graphicsLayer {
                this.alpha = alpha
                val scale = 1.2f + 0.12f * zoom
                scaleX = scale
                scaleY = scale
                // 확대해서 생긴 여유만큼만 좌우로 옮긴다(가장자리가 비지 않게).
                translationX = (pan * 2f - 1f) * size.width * (scale - 1f) / 2f
            },
    )
}

/** 사진 위를 천천히 흐르는 색 빛. 오로라일 땐 초록·보라, 노을일 땐 주황·분홍 쪽으로. */
@Composable
private fun FlowingLight(t: Float, sunset: Float) {
    Canvas(Modifier.fillMaxSize()) {
        val a = 2f * PI.toFloat() * t
        val glows = listOf(
            Triple(lerp(AURORA_GREEN, SUNSET_ORANGE, sunset), 0.25f + 0.2f * sin(a), 0.25f + 0.1f * sin(a + 1f)),
            Triple(lerp(AURORA_VIOLET, SUNSET_PINK, sunset), 0.75f + 0.15f * sin(a + 2f), 0.45f + 0.12f * sin(a + 3f)),
            Triple(lerp(AURORA_TEAL, SUNSET_GOLD, sunset), 0.4f + 0.25f * sin(a + 4f), 0.7f + 0.08f * sin(a + 5f)),
        )
        val radius = size.minDimension * 0.75f
        for ((color, x, y) in glows) {
            val center = Offset(size.width * x, size.height * y)
            drawCircle(
                brush = Brush.radialGradient(
                    listOf(color.copy(alpha = 0.22f), Color.Transparent),
                    center = center,
                    radius = radius,
                ),
                radius = radius,
                center = center,
            )
        }
    }
}

@Composable
private fun InfiniteTransition.loop(durationMs: Int, mode: RepeatMode) = animateFloat(
    initialValue = 0f,
    targetValue = 1f,
    animationSpec = infiniteRepeatable(tween(durationMs, easing = LinearEasing), mode),
    label = "loop",
)

/** 한 바퀴(0~1) 중 노을 사진이 얼마나 보일지. 각 사진을 한동안 보여 주고 그 사이를 천천히 섞는다. */
internal fun sunsetAlpha(cycle: Float): Float {
    val fade = FADE_MS.toFloat() / CYCLE_MS
    val half = 0.5f
    return when {
        cycle < half - fade -> 0f
        cycle < half -> smooth((cycle - (half - fade)) / fade)
        cycle < 1f - fade -> 1f
        else -> 1f - smooth((cycle - (1f - fade)) / fade)
    }
}

private fun smooth(x: Float): Float = x * x * (3f - 2f * x)

private fun lerp(a: Color, b: Color, t: Float) = Color(
    red = a.red + (b.red - a.red) * t,
    green = a.green + (b.green - a.green) * t,
    blue = a.blue + (b.blue - a.blue) * t,
)

/** 오로라 → 노을 → 오로라 한 바퀴. */
private const val CYCLE_MS = 32_000

/** 두 사진이 섞이며 바뀌는 시간. */
private const val FADE_MS = 5_000

private val AURORA_GREEN = Color(0xFF2EE6A6)
private val AURORA_VIOLET = Color(0xFF7B5CFF)
private val AURORA_TEAL = Color(0xFF3FC7E0)
private val SUNSET_ORANGE = Color(0xFFFF9A4D)
private val SUNSET_PINK = Color(0xFFFF6FA8)
private val SUNSET_GOLD = Color(0xFFF6C978)
