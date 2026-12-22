package com.smartalarm.app.data

import android.content.Context
import android.util.Log
import com.smartalarm.app.alarm.AlarmScheduler
import com.smartalarm.app.alarm.WakeCheck
import com.smartalarm.app.alarm.RepeatDays
import com.smartalarm.app.alarm.nextTriggerTime
import com.smartalarm.app.tracking.SleepReminder
import com.smartalarm.app.widget.SleepWidget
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
        // 시각·반복을 바꿨거나 껐으면 진행 중이던 다시 알림은 의미가 없으므로 지운다.
        // 이름만 고쳤다면 다시 알림을 지키지 않으면 그 시각에 안 울린다.
        val existing = if (alarm.id != 0L) dao.get(alarm.id) else null
        val keepSnooze = existing != null &&
            alarm.enabled &&
            existing.hour == alarm.hour &&
            existing.minute == alarm.minute &&
            existing.repeatDays == alarm.repeatDays
        val sameTime = existing != null &&
            existing.hour == alarm.hour &&
            existing.minute == alarm.minute &&
            existing.repeatDays == alarm.repeatDays
        val cleared = alarm.copy(
            snoozedUntil = if (keepSnooze) existing?.snoozedUntil else null,
            doneUntilMillis = if (sameTime) existing?.doneUntilMillis else null,
        )
        if (!alarm.enabled) WakeCheck.cancelFor(appContext, alarm.id)
        val newId = dao.upsert(cleared)
        val saved = if (newId == -1L) cleared else cleared.copy(id = newId)
        schedule(saved).also { changed() }
    }

    suspend fun setEnabled(alarm: Alarm, enabled: Boolean): Long? =
        save(alarm.copy(enabled = enabled))

    suspend fun delete(alarm: Alarm) = lock.withLock {
        AlarmScheduler.cancel(appContext, alarm.id)
        WakeCheck.cancelFor(appContext, alarm.id)
        dao.delete(alarm)
        changed()
    }

    /** 목록에서 여러 개를 골라 한 번에 지운다. 되돌리기용으로 지운 그대로를 돌려준다. */
    suspend fun deleteAll(alarms: Collection<Alarm>): List<Alarm> = lock.withLock {
        val removed = alarms.mapNotNull { dao.get(it.id) }
        removed.forEach {
            AlarmScheduler.cancel(appContext, it.id)
            WakeCheck.cancelFor(appContext, it.id)
            dao.delete(it)
        }
        changed()
        removed
    }

    /**
     * "되돌리기": 지운 알람을 같은 번호·같은 값으로 다시 넣고 예약한다.
     * 지운 사이 다시 알림 시각이 지났으면 그 다시 알림은 버린다(되돌리자마자 울리지 않게).
     */
    suspend fun restore(alarms: Collection<Alarm>) = lock.withLock {
        val now = System.currentTimeMillis()
        alarms.forEach { alarm ->
            val back = alarm.copy(snoozedUntil = alarm.snoozedUntil?.takeIf { it > now })
            dao.upsert(back)
            schedule(back)
        }
        changed()
    }

    /** 재부팅·앱 업데이트·시간 변경 후 모든 알람을 다시 예약한다. */
    suspend fun rescheduleAll() = lock.withLock {
        val nowMillis = System.currentTimeMillis()
        dao.getAll().filter { it.enabled && isStaleNap(it, nowMillis) }.forEach { dao.upsert(it.copy(enabled = false)) }
        val alarms = dao.getAll()
        alarms.forEach { schedule(it) }
        Log.i(TAG, "전체 재예약: ${alarms.count { it.enabled }}개 켜짐 / 총 ${alarms.size}개")
        changed()
    }

    /** 다음에 울릴 켜진 알람과 그 시각. 없으면 null. */
    suspend fun nextAlarm(): Pair<Alarm, Long>? {
        val now = ZonedDateTime.now()
        val nowMillis = now.toInstant().toEpochMilli()
        return dao.getAll()
            .filter { it.enabled && !isStaleNap(it, nowMillis) }
            .map { it to triggerTimeOf(it, now) }
            .minByOrNull { it.second }
    }

    /**
     * 알람이 울린 직후 호출. 반복 알람은 다음 회차를 예약하고, 한 번짜리 알람은 끈다.
     * @param targetAtMillis 원래 울릴 예정이던 시각. 스마트 알람이 일찍 깨웠을 때
     *   다음 회차를 그 시각 "이후"로 잡아야 같은 날 정시에 또 울리지 않는다.
     * @return 울린 알람(이름 표시용). 테스트 알람처럼 DB에 없으면 null.
     */
    suspend fun onFired(alarmId: Long, targetAtMillis: Long): Alarm? = lock.withLock {
        val alarm = dao.get(alarmId) ?: return@withLock null
        // 스마트 알람은 정한 시각보다 최대 [smartWindowMinutes]분 일찍 울릴 수 있다. 그 뒤 다시 알림·기상 확인으로
        // 같은 회차가 다시 울리면 targetAt이 정한 시각보다 이르게 들어오므로, 구간만큼 더 뒤에서 찾아야
        // 오늘 정한 시각에 한 번 더 울리지 않는다. (반복 알람의 다음 회차는 최소 하루 뒤라 건너뛸 일이 없다)
        val after = maxOf(System.currentTimeMillis(), targetAtMillis) + alarm.smartWindowMinutes * 60_000L
        // 다시 예약(앱 열기·재부팅)해도 같은 회차가 또 울리지 않게 저장해 둔다.
        val doneUntil = maxOf(after, alarm.doneUntilMillis ?: 0L)
        val updated = alarm.copy(
            snoozedUntil = null,
            enabled = alarm.enabled && alarm.repeatDays != RepeatDays.NONE,
            doneUntilMillis = doneUntil,
        )
        dao.upsert(updated)
        schedule(updated, ZonedDateTime.ofInstant(Instant.ofEpochMilli(after), ZoneId.systemDefault()))
        changed()
        alarm
    }

    /** 울린 알람을 찾기만 한다(기상 확인으로 한 번 더 울릴 때: 회차 처리는 처음 울릴 때 이미 했다). */
    suspend fun find(alarmId: Long): Alarm? = dao.get(alarmId)

    /** 다시 알림을 누르고 기다리는 알람이 있는지. */
    suspend fun isSnoozing(): Boolean {
        val now = System.currentTimeMillis()
        return dao.getAll().any { it.enabled && (it.snoozedUntil ?: 0L) > now }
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

    /**
     * 낮잠: 지금부터 [minutes]분 뒤에 한 번 울린다. 낮잠은 하나만 두므로 전에 만든 낮잠은 지운다.
     * @return 울릴 시각, 예약 실패 시 null
     */
    suspend fun startNap(minutes: Int): Long? = lock.withLock {
        dao.getAll().filter { it.isNap }.forEach {
            AlarmScheduler.cancel(appContext, it.id)
            dao.delete(it)
        }
        val at = System.currentTimeMillis() + minutes * 60_000L
        val time = ZonedDateTime.ofInstant(Instant.ofEpochMilli(at), ZoneId.systemDefault())
        val nap = Alarm(hour = time.hour, minute = time.minute, label = "낮잠", napAtMillis = at)
        val saved = nap.copy(id = dao.upsert(nap))
        Log.i(TAG, "낮잠 ${minutes}분: id=${saved.id}")
        schedule(saved).also { changed() }
    }

    /** 다시 알림: 지금부터 [minutes]분 뒤에 같은 알람을 한 번 더 울린다. */
    suspend fun snooze(alarmId: Long, minutes: Int): Long? = lock.withLock {
        val until = System.currentTimeMillis() + minutes * 60_000L
        val alarm = dao.get(alarmId)
        if (alarm == null) {
            // DB에 없는 알람(울리는 사이 지웠거나 새 낮잠으로 바뀜)도 사용자는 다시 알림을 눌렀으니 울린다.
            return@withLock if (AlarmScheduler.schedule(appContext, alarmId, until)) until else null
        }
        val updated = alarm.copy(enabled = true, snoozedUntil = until)
        dao.upsert(updated)
        schedule(updated).also { changed() }
    }

    /** 다음 알람이 바뀌었을 수 있으니 홈 화면 위젯과 충전 알림 예약을 새로 맞춘다. */
    private fun changed() {
        SleepWidget.refresh(appContext)
        SleepReminder.schedule(appContext)
    }

    private fun schedule(alarm: Alarm, now: ZonedDateTime = ZonedDateTime.now()): Long? {
        if (!alarm.enabled || isStaleNap(alarm, now.toInstant().toEpochMilli())) {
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

        /** 폰이 꺼져 있는 동안 지나 버린 지 오래된 낮잠. 뒤늦게 울리면 오히려 방해가 된다. */
        internal fun isStaleNap(alarm: Alarm, nowMillis: Long): Boolean {
            val nap = alarm.napAtMillis ?: return false
            val at = alarm.snoozedUntil ?: nap
            return nowMillis - at >= MISSED_SNOOZE_GRACE_MS
        }

        /** 이 알람이 다음에 울릴 시각(epoch ms). 다시 알림 중이면 그 시각. */
        fun triggerTimeOf(alarm: Alarm, now: ZonedDateTime): Long {
            val nowMillis = now.toInstant().toEpochMilli()
            alarm.snoozedUntil?.let { snooze ->
                if (snooze > nowMillis) return snooze
                // 울렸다면 onFired()가 지웠을 것이므로, 지난 값이 남아 있다면 놓친 것이다.
                if (nowMillis - snooze < MISSED_SNOOZE_GRACE_MS) return nowMillis + MISSED_SNOOZE_DELAY_MS
            }
            alarm.napAtMillis?.let { nap ->
                return if (nap > nowMillis) nap else nowMillis + MISSED_SNOOZE_DELAY_MS
            }
            // 이미 울린 회차(일찍 깨운 경우 포함)는 건너뛴다.
            val from = alarm.doneUntilMillis?.takeIf { it > nowMillis }
                ?.let { ZonedDateTime.ofInstant(Instant.ofEpochMilli(it), now.zone) }
                ?: now
            return nextTriggerTime(alarm.hour, alarm.minute, alarm.repeatDays, from)
                .toInstant()
                .toEpochMilli()
        }
    }
}
