package com.smartalarm.app.debug

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log
import com.smartalarm.app.alarm.AlarmRingingService
import com.smartalarm.app.alarm.RingKind
import com.smartalarm.app.data.AlarmRepository
import com.smartalarm.app.data.AppDatabase
import com.smartalarm.app.data.MovementEpoch
import com.smartalarm.app.data.SleepDatabase
import com.smartalarm.app.data.SleepSession
import com.smartalarm.app.sleep.EpochAccumulator
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import kotlin.random.Random

/**
 * 개발용(debug 빌드에만 포함): 최근 2주 치 가짜 수면 기록을 넣어 주간 통계 화면을 확인한다.
 * adb shell am broadcast -a com.smartalarm.app.debug.SEED_SLEEP -n com.smartalarm.app/.debug.DebugSeedReceiver
 *
 * 알람을 지금 바로 울리기(기다리지 않고 울림·기상 확인 테스트):
 * adb shell am broadcast -a com.smartalarm.app.debug.RING_NOW --el alarm_id 1 -n com.smartalarm.app/.debug.DebugSeedReceiver
 *
 * 알람 하나를 지금부터 N분 뒤(스마트 구간 W분)로 바꾸기(스마트 알람 시험용):
 * adb shell am broadcast -a com.smartalarm.app.debug.SET_ALARM --el alarm_id 1 --ei in_minutes 25 --ei window 30 -n com.smartalarm.app/.debug.DebugSeedReceiver
 */
class DebugSeedReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action == ACTION_RING_NOW) {
            AlarmRingingService.start(context, intent.getLongExtra("alarm_id", -1), System.currentTimeMillis(), RingKind.LATE)
            return
        }
        if (intent.action == ACTION_SET_ALARM) {
            val pending = goAsync()
            CoroutineScope(Dispatchers.IO).launch {
                try {
                    val repo = AlarmRepository(context)
                    val alarm = AppDatabase.get(context).alarmDao().get(intent.getLongExtra("alarm_id", -1)) ?: return@launch
                    val at = LocalDateTime.now().plusMinutes(intent.getIntExtra("in_minutes", 25).toLong())
                    repo.save(
                        alarm.copy(
                            hour = at.hour,
                            minute = at.minute,
                            repeatDays = 0,
                            smartWindowMinutes = intent.getIntExtra("window", 30),
                            enabled = true,
                        ),
                    )
                    Log.i("DebugSeed", "알람 ${alarm.id} → ${at.hour}:${at.minute}")
                } finally {
                    pending.finish()
                }
            }
            return
        }
        if (intent.action != ACTION) return
        val pending = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try {
                seed(context)
            } finally {
                pending.finish()
            }
        }
    }

    private suspend fun seed(context: Context) {
        val dao = SleepDatabase.get(context).sleepDao()
        val zone = ZoneId.systemDefault()
        val random = Random(42)
        val today = LocalDate.now(zone)
        // 오늘 아침 포함 14번의 밤. 하루는 일부러 빼서 "기록 없음"도 보이게.
        for (daysAgo in 13 downTo 0) {
            if (daysAgo == 9) continue
            val wakeDate = today.minusDays(daysAgo.toLong())
            val bed = wakeDate.minusDays(1).atTime(23, 0).atZone(zone)
                .plusMinutes(random.nextLong(-40, 90))
            val sleepMinutes = random.nextInt(330, 510)
            val start = bed.toInstant().toEpochMilli()
            val end = start + sleepMinutes * 60_000L
            val id = dao.insertSession(SleepSession(startedAt = start, endedAt = end, spikeThreshold = 0.3f))
            val phoneMinutes = random.nextInt(5, 25) // 누워서 폰 보기
            val restlessMinutes = phoneMinutes + random.nextInt(5, 20) // 그다음 뒤척이며 잠 못 듦
            val epochs = (0 until sleepMinutes * 2).map { i ->
                val t = start + i * EpochAccumulator.EPOCH_MILLIS
                val minute = i / 2
                // (뒤척임 수, 폰 기울기): 내 움직임은 폰이 기울고(1도 안팎), 룸메이트 진동은 거의 안 기운다.
                val (spikes, tilt) = when {
                    minute < phoneMinutes -> random.nextInt(10, 60) to 25f
                    minute < restlessMinutes && random.nextInt(3) == 0 -> random.nextInt(5, 40) to 1.2f
                    minute % 90 in 80..89 && random.nextInt(4) == 0 -> random.nextInt(5, 25) to 0.8f // 주기 끝 얕은 잠
                    random.nextInt(200) == 0 -> random.nextInt(40, 70) to 2f // 가끔 깸
                    random.nextInt(15) == 0 -> random.nextInt(3, 30) to 0.05f // 룸메이트 진동
                    else -> 0 to 0.02f
                }
                MovementEpoch(
                    id, t, 600, spikes * 0.01f, if (spikes > 0) 1.5f else 0.02f, spikes,
                    tiltDeg = tilt, screenOn = minute < phoneMinutes, maxTiltDeg = tilt * 1.5f,
                )
            }
            dao.insertEpochs(epochs)
        }
        Log.i("DebugSeed", "가짜 수면 기록 넣음")
    }

    companion object {
        const val ACTION = "com.smartalarm.app.debug.SEED_SLEEP"
        const val ACTION_RING_NOW = "com.smartalarm.app.debug.RING_NOW"
        const val ACTION_SET_ALARM = "com.smartalarm.app.debug.SET_ALARM"
    }
}
