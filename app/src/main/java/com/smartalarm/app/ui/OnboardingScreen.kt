package com.smartalarm.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.smartalarm.app.ui.theme.AppColors
import kotlinx.coroutines.launch

/** 안내 한 장: 작은 머리글, 큰 제목, 항목들. */
private data class GuidePage(val step: String, val title: String, val points: List<String>)

private val pages = listOf(
    GuidePage(
        "스마트 알람",
        "얕은 잠일 때\n깨워 드려요",
        listOf(
            "정한 시각 전 15~45분 안에서, 뒤척임이 늘어나는 얕은 잠을 찾아 깨워요. 못 찾으면 정한 시각에 울려요.",
            "폰의 움직임 센서만 써요. 마이크로 녹음하지 않아서 룸메이트 소리에 영향받지 않아요.",
            "모든 기능이 무료예요.",
        ),
    ),
    GuidePage(
        "밤 · 1",
        "알람 맞추기",
        listOf(
            "+ 버튼 → 시각과 반복 요일을 고르고 저장해요.",
            "\"스마트 알람\"을 켜고 15 / 30 / 45분 중에 골라요. 7:00에 30분이면 6:30~7:00 사이에 깨워요.",
            "몇 시에 일어날지 모르겠으면 \"수면 주기로 기상 시각 정하기\"가 90분 주기에 맞춰 추천해 줘요.",
        ),
    ),
    GuidePage(
        "밤 · 2",
        "수면 측정 시작",
        listOf(
            "자기 전에 \"수면 측정 시작\"을 눌러요. 측정해야 스마트 알람이 일찍 깨울 수 있어요.",
            "폰은 베개 옆, 내 매트리스 위에 두세요. 충전기를 꽂아 두면 좋아요.",
            "깜빡해도 충전기를 꽂을 때나 추천 취침 시각에 \"측정 시작할까요?\" 알림이 와요. 홈 화면 위젯으로도 시작할 수 있어요.",
        ),
    ),
    GuidePage(
        "아침",
        "일어나서",
        listOf(
            "\"끄기\"를 누르면 알람과 수면 측정이 함께 끝나요. \"다시 알림\"은 몇 분 뒤 또 울려요.",
            "다시 잠들까 걱정되면 설정에서 \"다시 잠들기 방지\"를 켜요. 끄고 3분 뒤 \"일어났어요?\" 알림에 답하지 않으면 한 번 더 울려요.",
            "\"수면 기록\"에서 그래프와 수면의 질 점수, \"주간 통계\"에서 한 주를 볼 수 있어요.",
        ),
    ),
    GuidePage(
        "처음 한 번만",
        "준비하기",
        listOf(
            "알람 화면 위쪽 안내 카드에서 권한을 모두 허용해요.",
            "삼성 폰: 설정 → 애플리케이션 → 스마트 알람 → 배터리 → \"제한 없음\". 안 하면 밤에 측정이 멈출 수 있어요.",
            "기숙사 침대에서: 설정 → \"룸메이트 진동으로 자동 맞추기\". 룸메이트 뒤척임은 무시하고 내 뒤척임만 세게 맞춰 줘요.",
        ),
    ),
)

/**
 * 사용법 안내. 처음 실행할 때 뜨고, 설정의 "사용법 다시 보기"로도 연다.
 * 옆으로 넘기거나 "다음"을 누른다. 마지막 장에서 [onDone].
 */
@Composable
fun OnboardingScreen(onDone: () -> Unit) {
    val pagerState = rememberPagerState { pages.size }
    val scope = rememberCoroutineScope()
    val last = pagerState.currentPage == pages.lastIndex

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(AppColors.background)
            .safeDrawingPadding(),
    ) {
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
            if (!last) {
                TextButton(onClick = onDone, modifier = Modifier.padding(8.dp)) {
                    Text("건너뛰기", color = AppColors.textSecondary)
                }
            }
        }
        HorizontalPager(state = pagerState, modifier = Modifier.weight(1f)) { index ->
            Page(pages[index])
        }
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 28.dp, vertical = 24.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier
                    .weight(1f)
                    .semantics { contentDescription = "${pages.size}장 중 ${pagerState.currentPage + 1}장" },
            ) {
                pages.indices.forEach { i ->
                    Box(
                        Modifier
                            .size(8.dp)
                            .clip(CircleShape)
                            .background(if (i == pagerState.currentPage) AppColors.accent else AppColors.divider),
                    )
                }
            }
            Button(
                onClick = {
                    if (last) onDone() else scope.launch { pagerState.animateScrollToPage(pagerState.currentPage + 1) }
                },
            ) { Text(if (last) "시작하기" else "다음") }
        }
    }
}

@Composable
private fun Page(page: GuidePage) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 28.dp),
    ) {
        Spacer(Modifier.height(32.dp))
        Text(page.step, fontSize = 16.sp, color = AppColors.accent)
        Spacer(Modifier.height(8.dp))
        Text(
            page.title,
            fontSize = 34.sp,
            lineHeight = 42.sp,
            fontWeight = FontWeight.Normal,
            color = AppColors.textPrimary,
        )
        Spacer(Modifier.height(32.dp))
        page.points.forEachIndexed { i, point ->
            if (i > 0) Spacer(Modifier.height(20.dp))
            Row {
                Text("${i + 1}", fontSize = 17.sp, color = AppColors.accent, modifier = Modifier.padding(end = 14.dp))
                Text(point, fontSize = 17.sp, lineHeight = 26.sp, color = AppColors.textPrimary)
            }
        }
        Spacer(Modifier.height(24.dp))
    }
}
