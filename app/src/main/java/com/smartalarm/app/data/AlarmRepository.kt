package com.smartalarm.app.data

import android.content.Context
import android.util.Log
import com.smartalarm.app.alarm.AlarmRound
import com.smartalarm.app.alarm.AlarmScheduler
import com.smartalarm.app.alarm.MissedAlarm
import com.smartalarm.app.alarm.WakeCheck
import com.smartalarm.app.alarm.RepeatDays
import com.smartalarm.app.alarm.Reservation
import com.smartalarm.app.alarm.RingKind
import com.smartalarm.app.alarm.RingingState
import com.smartalarm.app.alarm.Slot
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
        // 시각·반복을 바꿨거나 껐으면 진행 중이던 회차(다시 알림, 한 번 더 울리기)는 의미가 없으므로 지운다.
        // 이름만 고쳤다면 지켜야 한다. 화면이 들고 있던 값은 오래됐을 수 있으니 저장된 값을 쓴다.
        val existing = if (alarm.id != 0L) dao.get(alarm.id) else null
        val sameTime = existing != null &&
            existing.hour == alarm.hour &&
            existing.minute == alarm.minute &&
            existing.repeatDays == alarm.repeatDays
        val cleared = if (sameTime && alarm.enabled && existing.enabled) {
            alarm.copy(
                roundAt = existing.roundAt,
                ringingSince = existing.ringingSince,
                snoozedUntil = existing.snoozedUntil,
                retryAt = existing.retryAt,
                retried = existing.retried,
                earlyRung = existing.earlyRung,
                doneUntilMillis = existing.doneUntilMillis,
            )
        } else {
            AlarmRound.clear(alarm).copy(doneUntilMillis = if (sameTime) existing.doneUntilMillis else null)
        }
        if (!alarm.enabled) WakeCheck.cancelFor(appContext, alarm.id)
        val newId = dao.upsert(cleared)
        val saved = if (newId == -1L) cleared else cleared.copy(id = newId)
        schedule(saved).also { changed() }
    }

    suspend fun setEnabled(alarm: Alarm, enabled: Boolean): Long? =
        save(alarm.copy(enabled = enabled))

    suspend fun delete(alarm: Alarm) = lock.withLock {
        AlarmScheduler.cancelAll(appContext, alarm.id)
        WakeCheck.cancelFor(appContext, alarm.id)
        dao.delete(alarm)
        changed()
    }

    /** 목록에서 여러 개를 골라 한 번에 지운다. 되돌리기용으로 지운 그대로를 돌려준다. */
    suspend fun deleteAll(alarms: Collection<Alarm>): List<Alarm> = lock.withLock {
        val removed = alarms.mapNotNull { dao.get(it.id) }
        removed.forEach {
            AlarmScheduler.cancelAll(appContext, it.id)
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
            val back = alarm.copy(
                snoozedUntil = alarm.snoozedUntil?.takeIf { it > now },
                retryAt = alarm.retryAt?.takeIf { it > now },
                ringingSince = null,
                roundAt = alarm.roundAt?.takeIf { it > now },
            )
            dao.upsert(back)
            schedule(back)
        }
        changed()
    }

    /** 재부팅·앱 업데이트·시간 변경 후 모든 알람을 다시 예약한다. 그 사이 놓친 알람은 바로 울리거나 알림을 남긴다. */
    suspend fun rescheduleAll() = lock.withLock {
        val alarms = dao.getAll()
        alarms.forEach { schedule(it) }
        Log.i(TAG, "전체 재예약: ${alarms.count { it.enabled }}개 켜짐 / 총 ${alarms.size}개")
        changed()
    }

    /**
     * 다음에 울릴 켜진 알람과 그 시각. 없으면 null.
     * @param includeRetry 방치해서 5분 뒤 한 번 더 울리기를 기다리는 알람도 넣을지(자기 전 측정 알림에는 넣지 않는다).
     */
    suspend fun nextAlarm(includeRetry: Boolean = true): Pair<Alarm, Long>? {
        val now = ZonedDateTime.now()
        val nowMillis = now.toInstant().toEpochMilli()
        return dao.getAll()
            .filter { it.enabled && !isStaleNap(it, nowMillis) }
            .filter { includeRetry || it.retryAt == null }
            // 지금 울리는 한 번짜리 알람은 끄면 끝이므로 "다음 알람"이 아니다.
            .filter { it.ringingSince == null || it.repeatDays != RepeatDays.NONE }
            .map { it to triggerTimeOf(it, now) }
            .minByOrNull { it.second }
    }

    /** [onFired]의 결과. [alarm]은 울리기 직전 값, [stale]이면 이미 끝낸 회차라 울리면 안 된다. */
    data class Fired(val alarm: Alarm, val stale: Boolean)

    /**
     * 알람이 울린 직후 호출. 울리는 중이라고 적어 두기만 하고, 회차는 끄거나 놓칠 때까지 끝내지 않는다([AlarmRound]).
     * @param targetAtMillis 이 회차의 정한 시각.
     * @return DB에 없는 알람이면 null.
     */
    suspend fun onFired(alarmId: Long, kind: RingKind, targetAtMillis: Long): Fired? = lock.withLock {
        val alarm = dao.get(alarmId) ?: return@withLock null
        if (AlarmRound.isStale(alarm, targetAtMillis)) return@withLock Fired(alarm, stale = true)
        val updated = AlarmRound.onFire(alarm, kind, targetAtMillis, System.currentTimeMillis())
        dao.upsert(updated)
        // 이 알람은 지금 정말 울리고 있다. 정시가 남았으면 그 예약은 그대로 둔다.
        apply(updated, ringing = true)
        changed()
        Fired(alarm, stale = false)
    }

    /**
     * 사용자가 직접 껐다: 울리던 회차를 끝낸다. 겹쳐 울려서 뒤로 밀린 알람도 함께 끝난다.
     * @param shownId 화면에 떠 있던 알람. 회차와 상관없이 울린 것(기상 확인)이면 null.
     */
    suspend fun dismissed(shownId: Long?, targetAtMillis: Long) = lock.withLock {
        val now = System.currentTimeMillis()
        dao.getAll()
            .filter { it.ringingSince != null || (it.id == shownId && it.roundAt == targetAtMillis) }
            .forEach {
                val done = AlarmRound.finish(it, now)
                dao.upsert(done)
                apply(done)
                Log.i(TAG, "직접 끔 → 회차 끝: id=${it.id}")
            }
        changed()
    }

    /**
     * 아무도 안 꺼서 자동으로 멈췄다. 정시가 남았으면 기다리고, 아니면 한 번 더 울리거나 놓친 알람으로 끝낸다.
     * @return 정시에 다시 울릴 알람이 있으면 true(그때까지 수면 측정을 끝내면 안 된다).
     */
    suspend fun autoStopped(): Boolean = lock.withLock {
        val now = ZonedDateTime.now()
        dao.getAll().filter { it.ringingSince != null }.forEach {
            val s = AlarmRound.onAutoStop(it, now)
            dao.upsert(s.alarm)
            s.missedAt?.let { at -> MissedAlarm.show(appContext, it, at, rang = true) }
            apply(s.alarm)
        }
        changed()
        dao.getAll().any { it.enabled && it.earlyRung && (it.roundAt ?: 0L) > now.toInstant().toEpochMilli() }
    }

    /** 울린 알람을 찾기만 한다(기상 확인으로 한 번 더 울릴 때: 회차는 이미 끝났다). */
    suspend fun find(alarmId: Long): Alarm? = dao.get(alarmId)

    /**
     * 다시 울리기를 기다리는 알람이 있는지: 다시 알림, 한 번 더 울리기, 일찍 울린 뒤 정시 기다리기.
     * 그동안에는 스마트 알람이 다른 알람을 앞당기지 않는다.
     */
    suspend fun isSnoozing(): Boolean {
        val now = System.currentTimeMillis()
        return dao.getAll().any {
            it.enabled && ((it.snoozedUntil ?: 0L) > now || (it.retryAt ?: 0L) > now || (it.earlyRung && (it.roundAt ?: 0L) > now))
        }
    }

    /** 스마트 알람이 켜진 알람과 그 기상 시각. 이미 울렸거나 다시 알림 중인 알람은 정해진 시각에 울려야 하므로 뺀다. */
    suspend fun smartTargets(): List<Pair<Alarm, Long>> {
        val now = ZonedDateTime.now()
        return dao.getAll()
            .filter {
                it.enabled && it.smartWindowMinutes > 0 && it.snoozedUntil == null &&
                    it.retryAt == null && it.ringingSince == null && !it.earlyRung
            }
            .map { it to triggerTimeOf(it, now) }
    }

    /** 뒤척임을 보고 지금 바로 울린다. 정시 예약은 그대로 두므로, 이걸 못 들어도 정시에 다시 울린다. */
    suspend fun wakeEarly(alarm: Alarm, targetAtMillis: Long) = lock.withLock {
        val now = System.currentTimeMillis()
        AlarmScheduler.schedule(appContext, alarm.id, Reservation(Slot.EARLY, now + 1_000, RingKind.EARLY, targetAtMillis))
        Log.i(TAG, "스마트 알람: id=${alarm.id} ${(targetAtMillis - now) / 60_000}분 일찍 깨움(정시 예약은 유지)")
    }

    /**
     * 낮잠: 지금부터 [minutes]분 뒤에 한 번 울린다. 낮잠은 하나만 두므로 전에 만든 낮잠은 지운다.
     * @return 울릴 시각, 예약 실패 시 null
     */
    suspend fun startNap(minutes: Int): Long? = lock.withLock {
        dao.getAll().filter { it.isNap }.forEach {
            AlarmScheduler.cancelAll(appContext, it.id)
            dao.delete(it)
        }
        val at = System.currentTimeMillis() + minutes * 60_000L
        val time = ZonedDateTime.ofInstant(Instant.ofEpochMilli(at), ZoneId.systemDefault())
        val nap = Alarm(hour = time.hour, minute = time.minute, label = "낮잠", napAtMillis = at)
        val saved = nap.copy(id = dao.upsert(nap))
        Log.i(TAG, "낮잠 ${minutes}분: id=${saved.id}")
        schedule(saved).also { changed() }
    }

    /** 다시 알림: 지금부터 [minutes]분 뒤에 같은 알람을 한 번 더 울린다. 겹쳐 울려서 뒤로 밀린 알람도 함께 미룬다. */
    suspend fun snooze(alarmId: Long, minutes: Int) = lock.withLock {
        val until = System.currentTimeMillis() + minutes * 60_000L
        val all = dao.getAll()
        if (all.none { it.id == alarmId }) {
            // DB에 없는 알람(울리는 사이 지웠거나 새 낮잠으로 바뀜)도 사용자는 다시 알림을 눌렀으니 울린다.
            AlarmScheduler.schedule(appContext, alarmId, Reservation(Slot.AGAIN, until, RingKind.SNOOZE, until))
        }
        all.filter { it.id == alarmId || it.ringingSince != null }.forEach {
            val updated = AlarmRound.onSnooze(it, until)
            dao.upsert(updated)
            apply(updated)
        }
        changed()
    }

    /** 다음 알람이 바뀌었을 수 있으니 홈 화면 위젯과 충전 알림 예약을 새로 맞춘다. */
    private fun changed() {
        SleepWidget.refresh(appContext)
        SleepReminder.schedule(appContext)
    }

    private suspend fun schedule(alarm: Alarm): Long? = apply(alarm)

    /**
     * 저장된 [alarm]에 맞게 예약을 새로 건다. 놓친 회차가 있으면 바로 울리게 하거나 놓친 알람 알림을 남긴다.
     * @param ringing 지금 이 앱이 이 알람을 정말 울리고 있는지.
     * @return 다음에 울릴 시각, 꺼져 있거나 예약에 실패하면 null
     */
    private suspend fun apply(
        alarm: Alarm,
        ringing: Boolean = alarm.ringingSince != null && RingingState.current.value != null,
    ): Long? {
        if (!alarm.enabled) {
            AlarmScheduler.cancelAll(appContext, alarm.id)
            return null
        }
        val now = ZonedDateTime.now()
        val nowMillis = now.toInstant().toEpochMilli()
        val settled = AlarmRound.settle(alarm, now, ringing)
        val a = settled.alarm
        if (a != alarm) dao.upsert(a)
        settled.missedAt?.let { MissedAlarm.show(appContext, a, it, rang = false) }
        if (settled.ringNow) Log.w(TAG, "울렸어야 할 알람 → 바로 울림: id=${a.id}")
        val booked = AlarmRound.reservations(a, nowMillis, settled.ringNow)
        for (slot in listOf(Slot.ON_TIME, Slot.AGAIN)) {
            if (booked.none { it.slot == slot }) AlarmScheduler.cancel(appContext, a.id, slot)
        }
        if (!a.enabled) AlarmScheduler.cancelAll(appContext, a.id)
        // 울리는 중이 아니면 되살릴 것도 없다.
        if (a.ringingSince == null) AlarmScheduler.cancel(appContext, a.id, Slot.GUARD)
        val ok = booked.map { AlarmScheduler.schedule(appContext, a.id, it) }.all { it }
        return if (ok) booked.minOfOrNull { it.at } else null
    }

    companion object {
        private const val TAG = "AlarmRepository"

        // 앱 전체에서 하나: 알람이 울리는 순간과 사용자의 수정이 겹쳐도 순서대로 처리.
        private val lock = Mutex()

        /** 폰이 꺼져 있는 동안 지나 버린 지 오래된 낮잠. 뒤늦게 울리면 오히려 방해가 된다. */
        internal fun isStaleNap(alarm: Alarm, nowMillis: Long): Boolean {
            val nap = alarm.napAtMillis ?: return false
            if (alarm.ringingSince != null) return false
            val at = alarm.snoozedUntil ?: alarm.retryAt ?: nap
            return nowMillis - at > AlarmRound.MISSED_GRACE_MS
        }

        /** 이 알람이 다음에 울릴 시각(epoch ms). 다시 알림 중이면 그 시각. 지금 울리는 중이면 그다음 회차. */
        fun triggerTimeOf(alarm: Alarm, now: ZonedDateTime): Long {
            val nowMillis = now.toInstant().toEpochMilli()
            val a = if (alarm.ringingSince != null) AlarmRound.finish(alarm, nowMillis) else alarm
            val settled = AlarmRound.settle(a.copy(enabled = true), now)
            return AlarmRound.reservations(settled.alarm, nowMillis, settled.ringNow).minOfOrNull { it.at }
                ?: AlarmRound.nextRoundAt(settled.alarm, now)
        }
    }
}
