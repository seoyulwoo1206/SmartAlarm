package com.smartalarm.app.alarm

import com.smartalarm.app.data.Alarm
import java.time.Instant
import java.time.ZonedDateTime

// 안드로이드 API에 의존하지 않는 순수 Kotlin 로직.

/** 왜 울리는지. */
enum class RingKind {
    /** 정한 시각. */
    ON_TIME,

    /** 스마트 알람이 일찍 깨움. */
    EARLY,

    /** 다시 알림. */
    SNOOZE,

    /** 정시에 울렸는데 아무도 안 꺼서 한 번 더. */
    RETRY,

    /** 그 시각에 못 울려서(폰이 꺼져 있었음 등) 뒤늦게. */
    LATE,

    /** 기상 확인에 답이 없어서 한 번 더([WakeCheck]). 회차와는 상관없다. */
    WAKE_CHECK,
}

/** 알람 하나가 AlarmManager에 거는 예약 자리. 자리가 다르면 서로 덮어쓰지 않는다. */
enum class Slot(val path: String) {
    /** 정시. 회차가 끝나기 전에는 스마트 알람도 이 예약을 건드리지 않는다. */
    ON_TIME(""),

    /** 스마트 알람이 일찍 깨울 때. */
    EARLY("/early"),

    /** 다시 알림, 5분 뒤 한 번 더, 늦게라도 울리기. */
    AGAIN("/again"),

    /** 울리는 동안 계속 1분 뒤로 미뤄 두는 예비 예약. 앱이 죽으면 이것이 다시 깨운다. */
    GUARD("/guard"),
}

data class Reservation(val slot: Slot, val at: Long, val kind: RingKind, val target: Long)

/**
 * @property ringNow 놓친 지 얼마 안 돼서 지금 바로 울려야 함.
 * @property missedAt null이 아니면 이 시각의 알람을 놓친 채 끝냄 → "놓친 알람" 알림.
 */
data class Settled(val alarm: Alarm, val ringNow: Boolean = false, val missedAt: Long? = null)

/**
 * 알람의 "회차" 하나가 시작해서 끝날 때까지(2026-12-24, "알람이 안 울리는 길" 막기).
 *
 * 회차는 **사용자가 직접 끄거나**, 끝까지 아무도 안 꺼서 "놓친 알람"이 될 때만 끝난다([finish]).
 * 울렸다는 것만으로는 끝난 것으로 치지 않는다.
 *
 * 1. 스마트 알람이 일찍 울림 → 방치 → 정시에 다시 울림(정시 예약은 그대로 남아 있다)
 * 2. 정시에 울림 → 방치 → [RETRY_AFTER_MS] 뒤 한 번 더 → 방치 → 놓친 알람. 그 이상은 되풀이하지 않는다.
 * 3. 폰이 꺼져 있던 사이 지나감 → [MISSED_GRACE_MS] 안이면 켜지자마자 울림, 더 지났으면 놓친 알람
 */
object AlarmRound {
    /** 아무도 끄지 않으면 이만큼 울리고 멈춘다. */
    const val RING_MS = 10 * 60_000L

    /** 정시 알람을 방치했을 때 한 번 더 울리기까지. */
    const val RETRY_AFTER_MS = 5 * 60_000L

    /** 못 울린 지 이 시간 안이면 바로 울리고, 넘었으면 알림만 남긴다. */
    const val MISSED_GRACE_MS = 30 * 60_000L

    /** "바로 울림"을 예약할 때 두는 여유. */
    const val LATE_DELAY_MS = 5_000L

    /** 울리는 중에 앱이 죽으면 이 시간 안에 다시 울린다. */
    const val GUARD_MS = 60_000L

    /** 일찍 울린 회차로 볼 수 있는 가장 긴 앞당김(스마트 구간 최대 45분보다 넉넉히). 다음 날 회차까지 끝내 버리지 않게. */
    private const val MAX_EARLY_MS = 60 * 60_000L

    /** 이미 끝난 회차([Alarm.doneUntilMillis])는 건너뛰고 다음에 울릴 정한 시각. */
    fun nextRoundAt(a: Alarm, now: ZonedDateTime): Long {
        val nowMillis = now.toInstant().toEpochMilli()
        val from = a.doneUntilMillis?.takeIf { it > nowMillis }
            ?.let { ZonedDateTime.ofInstant(Instant.ofEpochMilli(it), now.zone) }
            ?: now
        return nextTriggerTime(a.hour, a.minute, a.repeatDays, from).toInstant().toEpochMilli()
    }

    /**
     * 켜진 알람의 회차를 지금 시각에 맞춘다: 다음 회차 정하기, 놓친 회차 찾기.
     * 앱 열기·부팅·앱 업데이트·시계 변경 때마다 부르며, 여러 번 불러도 결과가 같다.
     * @param ringing 지금 이 앱이 이 알람을 정말 울리고 있는지. 그러면 건드리지 않는다.
     */
    fun settle(alarm: Alarm, now: ZonedDateTime, ringing: Boolean = false): Settled {
        if (ringing) return Settled(alarm)
        val nowMillis = now.toInstant().toEpochMilli()
        val roundAt = alarm.roundAt ?: alarm.snoozedUntil ?: alarm.retryAt ?: alarm.napAtMillis ?: nextRoundAt(alarm, now)
        val a = alarm.copy(roundAt = roundAt)
        // 이 회차에서 울렸어야 하는(또는 울릴) 시각.
        val due = when {
            a.ringingSince != null -> maxOf(a.ringingSince, roundAt.takeIf { it <= nowMillis } ?: 0L).coerceAtMost(nowMillis)
            a.snoozedUntil != null -> a.snoozedUntil
            a.retryAt != null -> a.retryAt
            else -> roundAt
        }
        if (due > nowMillis) {
            // 아직 멀었다. 시계나 시간대가 바뀌었을 수 있으니 정한 시각은 새로 계산한다(낮잠은 정확한 시각이라 그대로).
            val fresh = if (!a.isNap && a.roundAt == alarm.roundAt && roundAt > nowMillis) nextRoundAt(a, now) else roundAt
            return Settled(a.copy(roundAt = fresh))
        }
        if (nowMillis - due <= MISSED_GRACE_MS) return Settled(a, ringNow = true)
        // 일찍 울린 것이나 그 다시 알림을 놓쳤지만 정시가 아직 남았다 → 정시에 울리면 된다.
        if (roundAt > nowMillis) return Settled(a.copy(ringingSince = null, snoozedUntil = null, retryAt = null))
        return missed(a, now)
    }

    /** 이 알람이 AlarmManager에 걸어 둘 예약. [settle]한 알람으로 부른다. */
    fun reservations(a: Alarm, nowMillis: Long, ringNow: Boolean = false): List<Reservation> {
        if (!a.enabled) return emptyList()
        val target = a.roundAt ?: return emptyList()
        return listOfNotNull(
            when {
                ringNow -> Reservation(Slot.AGAIN, nowMillis + LATE_DELAY_MS, RingKind.LATE, target)
                a.snoozedUntil != null -> Reservation(Slot.AGAIN, a.snoozedUntil, RingKind.SNOOZE, target)
                a.retryAt != null -> Reservation(Slot.AGAIN, a.retryAt, RingKind.RETRY, target)
                else -> null
            },
            // 다시 알림이 정시보다 늦으면 정시에는 울리지 않는다(사용자가 고른 시각에만).
            Reservation(Slot.ON_TIME, target, RingKind.ON_TIME, target)
                .takeIf { target > nowMillis && (a.snoozedUntil == null || a.snoozedUntil < target) },
        )
    }

    /** 이미 끝낸 회차의 신호가 뒤늦게 도착했는지. 직접 끈 알람이 정시에 또 울리지 않게 한다. */
    fun isStale(a: Alarm, target: Long): Boolean =
        a.ringingSince == null && a.roundAt != target && (a.doneUntilMillis ?: 0L) >= target

    /** 울리기 시작함. 회차는 아직 끝나지 않았다. */
    fun onFire(a: Alarm, kind: RingKind, target: Long, nowMillis: Long): Alarm = a.copy(
        roundAt = target,
        ringingSince = a.ringingSince ?: nowMillis,
        retried = a.retried || a.retryAt != null,
        earlyRung = a.earlyRung || kind == RingKind.EARLY,
        snoozedUntil = null,
        retryAt = null,
    )

    /** 아무도 안 꺼서 자동으로 멈춤. */
    fun onAutoStop(a: Alarm, now: ZonedDateTime): Settled {
        val nowMillis = now.toInstant().toEpochMilli()
        val quiet = a.copy(ringingSince = null)
        return when {
            (a.roundAt ?: 0L) > nowMillis -> Settled(quiet) // 정시가 남아 있다
            !a.retried -> Settled(quiet.copy(retryAt = nowMillis + RETRY_AFTER_MS))
            else -> missed(quiet, now)
        }
    }

    /** 다시 알림을 누름 = 사람이 반응했으므로 "한 번 더" 기회도 새로 준다. */
    fun onSnooze(a: Alarm, until: Long): Alarm = a.copy(
        enabled = true,
        // 기상 확인으로 울린 알람은 회차가 이미 끝나 있다 → 이 다시 알림을 새 회차로 본다(내일 회차와 섞이지 않게).
        roundAt = if (a.ringingSince == null) until else a.roundAt,
        ringingSince = null,
        snoozedUntil = until,
        retryAt = null,
        retried = false,
    )

    /** 회차를 끝낸다(직접 끔 또는 놓침). 한 번짜리와 낮잠은 꺼지고, 반복 알람은 다음 회차를 기다린다. */
    fun finish(a: Alarm, nowMillis: Long): Alarm {
        val round = a.roundAt?.takeIf { it - nowMillis <= MAX_EARLY_MS } ?: nowMillis
        return clear(a).copy(
            enabled = a.enabled && a.repeatDays != RepeatDays.NONE,
            // 다시 예약(앱 열기·재부팅)해도 이 회차가 또 울리지 않게 남겨 둔다.
            doneUntilMillis = maxOf(nowMillis, round, a.doneUntilMillis ?: 0L),
        )
    }

    /** 진행 중이던 회차를 없던 것으로(알람을 끄거나 시각을 바꿨을 때). */
    fun clear(a: Alarm): Alarm =
        a.copy(roundAt = null, ringingSince = null, snoozedUntil = null, retryAt = null, retried = false, earlyRung = false)

    private fun missed(a: Alarm, now: ZonedDateTime): Settled {
        val done = finish(a, now.toInstant().toEpochMilli())
        return Settled(if (done.enabled) done.copy(roundAt = nextRoundAt(done, now)) else done, missedAt = a.roundAt)
    }
}
