package com.smartalarm.app.ui

import android.text.format.DateFormat
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Snackbar
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.smartalarm.app.BuildConfig
import com.smartalarm.app.R
import com.smartalarm.app.data.Alarm
import com.smartalarm.app.data.AlarmRepository
import com.smartalarm.app.tracking.SleepTrackingService
import com.smartalarm.app.ui.theme.AppColors
import com.smartalarm.app.update.UpdateChecker
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.ZoneId

/**
 * 메인 화면. 위: 다음 알람까지 남은 시간(크게), [top](권한 안내),
 * 가운데: 구분선으로 나눈 알람 목록, 아래: [bottom](수면 측정)과 수면 주기 계산.
 */
@Composable
fun AlarmListScreen(
    repository: AlarmRepository,
    top: @Composable () -> Unit = {},
    bottom: @Composable () -> Unit = {},
    onOpenSettings: () -> Unit = {},
    planAndTrack: Boolean = false,
    onPlanAndTrackStarted: () -> Unit = {},
    showUpdate: Boolean = false,
    onShowUpdateHandled: () -> Unit = {},
) {
    val context = LocalContext.current
    val is24Hour = DateFormat.is24HourFormat(context)
    val alarmsFlow = remember(repository) { repository.observeAll() }
    val alarms by alarmsFlow.collectAsState(initial = null)
    val scope = rememberCoroutineScope()
    val snackbar = remember { SnackbarHostState() }
    var editing by remember { mutableStateOf<Alarm?>(null) }
    var planning by rememberSaveable { mutableStateOf(false) }
    // 위젯에서 왔으면, 추천에서 고른 알람을 저장할 때 수면 측정도 같이 시작한다.
    var trackAfterSave by rememberSaveable { mutableStateOf(false) }
    var napping by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(planAndTrack) {
        if (planAndTrack) {
            planning = true
            trackAfterSave = true
            onPlanAndTrackStarted()
        }
    }
    val scheduleFailed = stringResource(R.string.schedule_failed)

    // "다음 알람까지 남은 시간"을 30초마다 갱신.
    var nowMillis by remember { mutableLongStateOf(System.currentTimeMillis()) }
    // 알람을 저장·변경한 직후에도 바로 맞는 값이 보이도록 목록이 바뀔 때마다 다시 시작.
    LaunchedEffect(alarms) {
        while (true) {
            nowMillis = System.currentTimeMillis()
            delay(30_000)
        }
    }

    // 꾹 눌러 고르기(2026-11-24 사용자 요청): 고른 알람이 하나라도 있으면 선택 모드.
    var selectedIds by rememberSaveable { mutableStateOf<Set<Long>>(emptySet()) }
    val selecting = selectedIds.isNotEmpty()
    val haptic = LocalHapticFeedback.current

    // 새 버전 안내: 화면을 열 때 (몇 시간에 한 번만) GitHub 최신 버전을 확인한다.
    var newerRelease by remember { mutableStateOf(UpdateChecker.newerRelease(context)) }
    var updating by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        newerRelease = UpdateChecker.onAppOpened(context)
        // 새 버전마다 한 번은 창으로 알려 준다("나중에"를 누르면 그 버전은 목록 위 안내 줄만).
        // 측정 중에는 띄우지 않는다: 자다가 잠결에 눌러 업데이트하면 측정이 끊긴다.
        if (newerRelease != null && SleepTrackingService.state.value == null && UpdateChecker.shouldPrompt(context)) updating = true
    }
    // 알림을 눌러 들어왔으면 "나중에"를 눌렀던 버전이어도 창을 연다.
    LaunchedEffect(showUpdate) {
        if (!showUpdate) return@LaunchedEffect
        onShowUpdateHandled()
        newerRelease = UpdateChecker.newerRelease(context) ?: UpdateChecker.onAppOpened(context)
        if (newerRelease != null) updating = true
    }
    // 다른 곳(알람이 울려 꺼짐 등)에서 사라진 알람은 선택에서도 뺀다.
    LaunchedEffect(alarms) {
        val ids = alarms.orEmpty().mapTo(HashSet()) { it.id }
        if (!ids.containsAll(selectedIds)) selectedIds = selectedIds intersect ids
    }
    BackHandler(enabled = selecting) { selectedIds = emptySet() }

    fun announce(triggerAt: Long?) {
        scope.launch {
            snackbar.currentSnackbarData?.dismiss()
            snackbar.showSnackbar(
                if (triggerAt == null) {
                    scheduleFailed
                } else {
                    "${AlarmFormat.remaining(triggerAt, System.currentTimeMillis())}에 울려요"
                },
            )
        }
    }

    /** 바로 지우고, 아래 알림의 "되돌리기"로 그대로 되살릴 수 있게 한다. */
    fun deleteWithUndo(targets: List<Alarm>) {
        scope.launch {
            val removed = repository.deleteAll(targets)
            if (removed.isEmpty()) return@launch
            snackbar.currentSnackbarData?.dismiss()
            val result = snackbar.showSnackbar(
                message = if (removed.size == 1) "알람을 지웠어요" else "알람 ${removed.size}개를 지웠어요",
                actionLabel = "되돌리기",
                duration = SnackbarDuration.Long,
            )
            if (result == SnackbarResult.ActionPerformed) repository.restore(removed)
        }
    }

    // 낮잠은 목록에 섞지 않고 위에 따로 보여 준다. 울리고 꺼진 낮잠은 숨긴다.
    val list = alarms?.filterNot { it.isNap }

    Scaffold(
        snackbarHost = {
            SnackbarHost(snackbar) {
                Snackbar(
                    snackbarData = it,
                    containerColor = AppColors.surfaceHigh,
                    contentColor = AppColors.textPrimary,
                    actionColor = AppColors.accent,
                )
            }
        },
        topBar = {
            if (selecting) {
                SelectionBar(
                    count = selectedIds.size,
                    allSelected = list.orEmpty().all { it.id in selectedIds },
                    onSelectAll = { selectedIds = list.orEmpty().mapTo(LinkedHashSet()) { it.id } },
                    onClearAll = { selectedIds = emptySet() },
                    onDelete = {
                        val targets = list.orEmpty().filter { it.id in selectedIds }
                        selectedIds = emptySet()
                        deleteWithUndo(targets)
                    },
                )
            }
        },
        floatingActionButton = {
            if (!selecting) {
                ExtendedFloatingActionButton(
                    onClick = { editing = Alarm(hour = 7, minute = 0) },
                    containerColor = MaterialTheme.colorScheme.primary,
                    contentColor = MaterialTheme.colorScheme.onPrimary,
                    modifier = Modifier.height(64.dp),
                ) {
                    Text("+  알람 추가", fontSize = 19.sp, fontWeight = FontWeight.SemiBold)
                }
            }
        },
    ) { innerPadding ->
        val nap = alarms?.firstOrNull {
            it.isNap && it.enabled && !AlarmRepository.isStaleNap(it, nowMillis)
        }
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
            contentPadding = PaddingValues(horizontal = 24.dp, vertical = 16.dp),
        ) {
            item {
                Row(verticalAlignment = Alignment.Top) {
                    Box(Modifier.weight(1f)) { NextAlarmSummary(alarms.orEmpty(), nowMillis) }
                    TextButton(onClick = onOpenSettings, modifier = Modifier.padding(top = 16.dp)) {
                        Text("설정", color = AppColors.textSecondary)
                    }
                }
            }
            newerRelease?.let { release ->
                item(key = "update") { UpdateBanner(release.tag) { updating = true } }
            }
            item { Box(Modifier.padding(bottom = 16.dp)) { top() } }
            if (nap != null) {
                item(key = "nap") {
                    HorizontalDivider(color = AppColors.divider)
                    NapRow(nap, is24Hour, onCancel = { scope.launch { repository.delete(nap) } })
                }
            }
            if (list != null && list.isEmpty()) {
                item {
                    HorizontalDivider(color = AppColors.divider)
                    Text(
                        stringResource(R.string.no_alarms),
                        color = AppColors.textSecondary,
                        modifier = Modifier.padding(vertical = 24.dp),
                    )
                }
            }
            items(list.orEmpty(), key = { it.id }) { alarm ->
                HorizontalDivider(color = AppColors.divider)
                val checked = alarm.id in selectedIds
                AlarmRow(
                    alarm = alarm,
                    is24Hour = is24Hour,
                    selecting = selecting,
                    selected = checked,
                    onClick = {
                        if (selecting) {
                            selectedIds = if (checked) selectedIds - alarm.id else selectedIds + alarm.id
                        } else {
                            editing = alarm
                        }
                    },
                    onLongClick = {
                        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                        selectedIds = selectedIds + alarm.id
                    },
                    onToggle = { enabled ->
                        scope.launch {
                            val at = repository.setEnabled(alarm, enabled)
                            if (enabled) announce(at)
                        }
                    },
                )
            }
            item {
                HorizontalDivider(color = AppColors.divider)
                Box(Modifier.padding(top = 24.dp)) { bottom() }
                TextButton(
                    onClick = { planning = true },
                    modifier = Modifier.padding(top = 8.dp),
                ) {
                    Text("수면 주기로 기상 시각 정하기 →")
                }
                TextButton(onClick = { napping = true }) {
                    Text("낮잠 자기 →")
                }
            }
            // 마지막 줄이 + 버튼에 가리지 않도록 여백.
            item { Spacer(Modifier.height(104.dp)) }
        }
    }

    if (planning) {
        SleepPlannerDialog(
            onPick = { hour, minute ->
                planning = false
                // 바로 저장하지 않고 편집 창을 열어 반복·이름을 확인한 뒤 저장하게 한다.
                editing = Alarm(hour = hour, minute = minute)
            },
            onDismiss = {
                planning = false
                trackAfterSave = false
            },
        )
    }

    val release = newerRelease
    if (updating && release != null) {
        UpdateDialog(
            release = release,
            onLater = {
                UpdateChecker.remindLater(context, release.tag)
                updating = false
            },
            onDismiss = { updating = false },
        )
    }

    if (napping) {
        NapDialog(
            onPick = { minutes ->
                napping = false
                scope.launch { announce(repository.startNap(minutes)) }
            },
            onDismiss = { napping = false },
        )
    }

    editing?.let { target ->
        AlarmEditDialog(
            initial = target,
            onDismiss = {
                editing = null
                trackAfterSave = false
            },
            onSave = { alarm ->
                editing = null
                scope.launch {
                    val at = repository.save(alarm)
                    if (trackAfterSave && at != null) SleepTrackingService.start(context)
                    trackAfterSave = false
                    announce(at)
                }
            },
            onDelete = if (target.id == 0L) {
                null
            } else {
                {
                    editing = null
                    deleteWithUndo(listOf(target))
                }
            },
        )
    }
}

@Composable
private fun NextAlarmSummary(alarms: List<Alarm>, nowMillis: Long) {
    val now = Instant.ofEpochMilli(nowMillis).atZone(ZoneId.systemDefault())
    val next = alarms.filter { it.enabled && !AlarmRepository.isStaleNap(it, nowMillis) }
        .minOfOrNull { AlarmRepository.triggerTimeOf(it, now) }
    Column(modifier = Modifier.padding(top = 24.dp, bottom = 24.dp)) {
        Text(
            text = if (next == null) "켜진 알람이 없어요" else "다음 알람까지",
            fontSize = 16.sp,
            color = AppColors.textSecondary,
        )
        if (next != null) {
            Text(
                text = AlarmFormat.remaining(next, nowMillis).removeSuffix(" 뒤"),
                fontSize = 36.sp,
                fontWeight = FontWeight.Normal,
                color = AppColors.textPrimary,
            )
        }
    }
}

@Composable
private fun NapRow(nap: Alarm, is24Hour: Boolean, onCancel: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text("낮잠 중", fontSize = 16.sp, color = AppColors.accent)
            Text(
                run {
                    // 다시 알림 중이면 다시 울릴 시각을 보여 준다.
                    val at = Instant.ofEpochMilli(nap.snoozedUntil ?: nap.retryAt ?: nap.napAtMillis ?: 0).atZone(ZoneId.systemDefault())
                    "${AlarmFormat.time(at.hour, at.minute, is24Hour)}에 깨워요"
                },
                fontSize = 24.sp,
                fontWeight = FontWeight.Normal,
                color = AppColors.textPrimary,
            )
        }
        TextButton(onClick = onCancel) { Text("취소", color = AppColors.textSecondary) }
    }
}

@Composable
@OptIn(ExperimentalFoundationApi::class)
private fun AlarmRow(
    alarm: Alarm,
    is24Hour: Boolean,
    selecting: Boolean,
    selected: Boolean,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    onToggle: (Boolean) -> Unit,
) {
    val main = if (alarm.enabled) AppColors.textPrimary else AppColors.textMuted
    val sub = if (alarm.enabled) AppColors.textSecondary else AppColors.textMuted
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(if (selected) AppColors.accentContainer else AppColors.background)
            .combinedClickable(
                onClick = onClick,
                onLongClick = onLongClick,
                onLongClickLabel = "여러 개 고르기",
            )
            .padding(vertical = 16.dp, horizontal = if (selecting) 8.dp else 0.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f)) {
            // "오전/오후"는 작게, 숫자만 크게.
            Row(verticalAlignment = Alignment.Bottom) {
                if (!is24Hour) {
                    Text(
                        text = if (alarm.hour < 12) "오전 " else "오후 ",
                        fontSize = 19.sp,
                        color = sub,
                        modifier = Modifier.padding(bottom = 8.dp),
                    )
                }
                Text(
                    text = if (is24Hour) {
                        AlarmFormat.time(alarm.hour, alarm.minute, is24Hour = true)
                    } else {
                        AlarmFormat.time12Digits(alarm.hour, alarm.minute)
                    },
                    fontSize = 40.sp,
                    fontWeight = FontWeight.Normal,
                    color = main,
                )
            }
            val details = buildList {
                add(AlarmFormat.repeat(alarm.repeatDays))
                if (alarm.smartWindowMinutes > 0) add("스마트 ${alarm.smartWindowMinutes}분")
                if (alarm.label.isNotBlank()) add(alarm.label)
                alarm.snoozedUntil?.takeIf { alarm.enabled && it > System.currentTimeMillis() }?.let {
                    val t = Instant.ofEpochMilli(it).atZone(ZoneId.systemDefault())
                    add("다시 알림 ${AlarmFormat.time(t.hour, t.minute, is24Hour)}")
                }
            }
            Text(text = details.joinToString(" · "), fontSize = 16.sp, color = sub)
        }
        if (selecting) {
            // 줄 전체를 눌러도 고르고 빼지므로 체크 상자는 표시만.
            Checkbox(
                checked = selected,
                onCheckedChange = null,
                colors = CheckboxDefaults.colors(
                    checkedColor = AppColors.accent,
                    checkmarkColor = AppColors.onAccent,
                    uncheckedColor = AppColors.textSecondary,
                ),
            )
        } else {
            Switch(
                checked = alarm.enabled,
                onCheckedChange = onToggle,
                modifier = Modifier.semantics {
                    contentDescription = "${AlarmFormat.time(alarm.hour, alarm.minute, true)} 알람 켜기"
                },
            )
        }
    }
}

/** 선택 모드일 때 화면 맨 위: 고른 개수, 전체 선택/해제, 취소, 삭제. */
@Composable
private fun SelectionBar(
    count: Int,
    allSelected: Boolean,
    onSelectAll: () -> Unit,
    onClearAll: () -> Unit,
    onDelete: () -> Unit,
) {
    Column(
        Modifier
            .fillMaxWidth()
            .background(AppColors.surface)
            .statusBarsPadding(),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 24.dp, end = 8.dp, top = 8.dp, bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                "${count}개 선택",
                fontSize = 20.sp,
                fontWeight = FontWeight.SemiBold,
                color = AppColors.textPrimary,
                modifier = Modifier.weight(1f),
            )
            TextButton(onClick = if (allSelected) onClearAll else onSelectAll) {
                Text(if (allSelected) "전체 해제" else "전체 선택", color = AppColors.textSecondary)
            }
            TextButton(onClick = onClearAll) { Text("취소", color = AppColors.textSecondary) }
        }
        Button(
            onClick = onDelete,
            colors = ButtonDefaults.buttonColors(
                containerColor = AppColors.dangerContainer,
                contentColor = AppColors.onDangerContainer,
            ),
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 24.dp, end = 24.dp, bottom = 12.dp),
        ) { Text("${count}개 삭제") }
        HorizontalDivider(color = AppColors.divider)
    }
}

/** 새 버전이 올라왔을 때 목록 위에 보이는 안내. 누르면 내려받기 페이지(브라우저). */
@Composable
private fun UpdateBanner(tag: String, onOpen: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(bottom = 16.dp)
            .background(AppColors.accentContainer, RoundedCornerShape(16.dp))
            .padding(start = 20.dp, end = 8.dp, top = 12.dp, bottom = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text("새 버전이 있어요", fontSize = 18.sp, fontWeight = FontWeight.SemiBold, color = AppColors.onAccentContainer)
            Text("$tag · 지금 ${BuildConfig.RELEASE_TAG}", fontSize = 15.sp, color = AppColors.onAccentContainer)
        }
        TextButton(onClick = onOpen) { Text("업데이트", color = AppColors.accent) }
    }
}
