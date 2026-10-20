package com.smartalarm.app.data

import android.content.Context
import android.util.Log
import com.smartalarm.app.alarm.AlarmScheduler
import com.smartalarm.app.alarm.RepeatDays
import com.smartalarm.app.alarm.nextTriggerTime
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.time.Instant
import java.time.ZoneId
import java.time.ZonedDateTime

/**
 * 알람 저장(Room)과 예약(AlarmManager)을 항상 함께 처리한다.
 * DB만 바뀌고 예약이 안 바뀌는 일이 없도록, 알람 변경은 반드시 여기를 거친다.
 */
class AlarmRepository(context: Context) {
    private val appContext = context.applicationContext
    private val dao = AppDatabase.get(appContext).alarmDao()

    fun observeAll(): Flow<List<Alarm>> = dao.observeAll()

    /** 새로 만들거나 수정한 알람을 저장하고 예약한다. @return 다음 울릴 시각, 예약 실패 시 null */
    suspend fun save(alarm: Alarm): Long? = lock.withLock {
        // 시각을 바꿨으면 진행 중이던 다시 알림은 의미가 없으므로 지운다.
        val cleared = alarm.copy(snoozedUntil = null)
        val newId = dao.upsert(cleared)
        val saved = if (newId == -1L) cleared else cleared.copy(id = newId)
        schedule(saved)
    }

    suspend fun setEnabled(alarm: Alarm, enabled: Boolean): Long? =
        save(alarm.copy(enabled = enabled))

    suspend fun delete(alarm: Alarm) = lock.withLock {
        AlarmScheduler.cancel(appContext, alarm.id)
        dao.delete(alarm)
    }

    /** 재부팅·앱 업데이트·시간 변경 후 모든 알람을 다시 예약한다. */
    suspend fun rescheduleAll() = lock.withLock {
        val alarms = dao.getAll()
        alarms.forEach { schedule(it) }
        Log.i(TAG, "전체 재예약: ${alarms.count { it.enabled }}개 켜짐 / 총 ${alarms.size}개")
    }

    /**
     * 알람이 울린 직후 호출. 반복 알람은 다음 회차를 예약하고, 한 번짜리 알람은 끈다.
     * @param targetAtMillis 원래 울릴 예정이던 시각. 스마트 알람이 일찍 깨웠을 때
     *   다음 회차를 그 시각 "이후"로 잡아야 같은 날 정시에 또 울리지 않는다.
     * @return 울린 알람(이름 표시용). 테스트 알람처럼 DB에 없으면 null.
     */
    suspend fun onFired(alarmId: Long, targetAtMillis: Long): Alarm? = lock.withLock {
        val alarm = dao.get(alarmId) ?: return@withLock null
        val updated = alarm.copy(
            snoozedUntil = null,
            enabled = alarm.enabled && alarm.repeatDays != RepeatDays.NONE,
        )
        dao.upsert(updated)
        val after = maxOf(System.currentTimeMillis(), targetAtMillis)
        schedule(updated, ZonedDateTime.ofInstant(Instant.ofEpochMilli(after), ZoneId.systemDefault()))
        alarm
    }

    /** 스마트 알람이 켜진 알람과 그 기상 시각. 다시 알림 중인 알람은 정확히 그 시각에 울려야 하므로 뺀다. */
    suspend fun smartTargets(): List<Pair<Alarm, Long>> {
        val now = ZonedDateTime.now()
        return dao.getAll()
            .filter { it.enabled && it.smartWindowMinutes > 0 && it.snoozedUntil == null }
            .map { it to triggerTimeOf(it, now) }
    }

    /** 얕은 잠으로 판단해 지금 바로 울린다. 정시 예약을 이 예약으로 바꿔치기하므로 두 번 울리지 않는다. */
    suspend fun wakeEarly(alarm: Alarm, targetAtMillis: Long) = lock.withLock {
        val now = System.currentTimeMillis()
        AlarmScheduler.schedule(appContext, alarm.id, now + 1_000, targetAtMillis)
        Log.i(TAG, "스마트 알람: id=${alarm.id} ${(targetAtMillis - now) / 60_000}분 일찍 깨움")
    }

    /** 다시 알림: 지금부터 [minutes]분 뒤에 같은 알람을 한 번 더 울린다. */
    suspend fun snooze(alarmId: Long, minutes: Int): Long? = lock.withLock {
        val alarm = dao.get(alarmId) ?: return@withLock null
        val until = System.currentTimeMillis() + minutes * 60_000L
        val updated = alarm.copy(enabled = true, snoozedUntil = until)
        dao.upsert(updated)
        schedule(updated)
    }

    private fun schedule(alarm: Alarm, now: ZonedDateTime = ZonedDateTime.now()): Long? {
        if (!alarm.enabled) {
            AlarmScheduler.cancel(appContext, alarm.id)
            return null
        }
        val at = triggerTimeOf(alarm, now)
        return if (AlarmScheduler.schedule(appContext, alarm.id, at)) at else null
    }

    companion object {
        private const val TAG = "AlarmRepository"

        // 앱 전체에서 하나: 알람이 울리는 순간과 사용자의 수정이 겹쳐도 순서대로 처리.
        private val lock = Mutex()

        /** 폰이 꺼져 있어서 놓친 다시 알림을, 켜진 뒤 이 시간 안이면 바로 울린다. */
        private const val MISSED_SNOOZE_GRACE_MS = 60 * 60_000L
        private const val MISSED_SNOOZE_DELAY_MS = 5_000L

        /** 이 알람이 다음에 울릴 시각(epoch ms). 다시 알림 중이면 그 시각. */
        fun triggerTimeOf(alarm: Alarm, now: ZonedDateTime): Long {
            val nowMillis = now.toInstant().toEpochMilli()
            alarm.snoozedUntil?.let { snooze ->
                if (snooze > nowMillis) return snooze
                // 울렸다면 onFired()가 지웠을 것이므로, 지난 값이 남아 있다면 놓친 것이다.
                if (nowMillis - snooze < MISSED_SNOOZE_GRACE_MS) return nowMillis + MISSED_SNOOZE_DELAY_MS
            }
            return nextTriggerTime(alarm.hour, alarm.minute, alarm.repeatDays, now)
                .toInstant()
                .toEpochMilli()
        }
    }
}
