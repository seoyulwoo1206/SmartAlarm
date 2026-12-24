package com.smartalarm.app.alarm

import com.smartalarm.app.data.Alarm
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/** 알람이 "안 울리는 길" 시험(2026-12-24): 가상 폰의 시계를 돌려서 언제 울리고 언제 안 울리는지 본다. */
class AlarmRoundTest {
    /**
     * 가상 폰. 예약(AlarmManager)·울림 서비스가 [AlarmRound]를 부르는 순서를 그대로 따라 한다.
     * [log]에는 울리기 시작한 시각("06:40 1"), [missed]에는 놓친 알람 알림이 쌓인다.
     */
    private class Phone(start: String, vararg list: Alarm) {
        private data class Ring(val id: Long, val kind: RingKind, val target: Long, val stopAt: Long)

        val zone: ZoneId = ZoneId.of("Asia/Seoul")
        var now = at(start)
        val alarms = sortedMapOf<Long, Alarm>()
        private val booked = mutableMapOf<Pair<Long, Slot>, Reservation>()
        private val guardStop = mutableMapOf<Long, Long>()
        private var ring: Ring? = null
        val log = mutableListOf<String>()
        val missed = mutableListOf<String>()
        val isRinging get() = ring != null

        init {
            list.forEach { alarms[it.id] = it }
            settleAll()
        }

        fun at(text: String): Long = LocalDateTime.parse(if (text.length > 5) text else "2026-10-20T$text")
            .atZone(zone).toInstant().toEpochMilli()

        fun clock(ms: Long): String = Instant.ofEpochMilli(ms).atZone(zone).format(DateTimeFormatter.ofPattern("HH:mm"))
        fun date(ms: Long): LocalDate = Instant.ofEpochMilli(ms).atZone(zone).toLocalDate()

        private fun apply(id: Long) {
            val a = alarms.getValue(id)
            AlarmRound.run {
                val s = if (a.enabled) settle(a, Instant.ofEpochMilli(now).atZone(zone), ring != null && a.ringingSince != null) else Settled(a)
                record(s)
                alarms[id] = s.alarm
                listOf(Slot.ON_TIME, Slot.AGAIN).forEach { booked.remove(id to it) }
                if (!s.alarm.enabled) Slot.entries.forEach { booked.remove(id to it) }
                if (s.alarm.ringingSince == null) booked.remove(id to Slot.GUARD)
                reservations(s.alarm, now, s.ringNow).forEach { booked[id to it.slot] = it }
            }
        }

        private fun record(s: Settled) {
            s.missedAt?.let { missed += "${clock(it)} ${s.alarm.id}" }
        }

        /** 앱 열기·부팅·앱 업데이트 때의 전체 재예약. */
        fun settleAll() = alarms.keys.toList().forEach(::apply)

        /** 시계를 [text]까지 돌린다. 그 사이 예약된 알람이 울리고, 아무도 안 끄면 10분 뒤 자동으로 멈춘다. */
        fun runTo(text: String) {
            val end = at(text)
            repeat(200) {
                val next = booked.entries.minByOrNull { it.value.at }
                val stop = ring?.stopAt ?: Long.MAX_VALUE
                val t = minOf(next?.value?.at ?: Long.MAX_VALUE, stop)
                if (t > end) {
                    now = end
                    return
                }
                now = maxOf(now, t)
                if (stop <= (next?.value?.at ?: Long.MAX_VALUE)) {
                    autoStop()
                } else {
                    val id = next!!.key.first
                    booked.remove(next.key)
                    fire(id, next.value)
                }
            }
            error("끝없이 울림: $log")
        }

        private fun fire(id: Long, r: Reservation) {
            val guard = r.slot == Slot.GUARD
            if (guard && ring != null) return // 잘 울리고 있으면 예비 예약은 할 일이 없다
            val stopAt = if (guard) guardStop.getValue(id) else now + AlarmRound.RING_MS
            if (guard && now >= stopAt) return autoStop()
            val a = alarms[id]
            if (a != null && AlarmRound.isStale(a, r.target)) return
            ring = Ring(id, r.kind, r.target, stopAt)
            log += "${clock(now)} $id"
            if (a != null) {
                alarms[id] = AlarmRound.onFire(a, r.kind, r.target, now)
                apply(id)
            }
        }

        private fun autoStop() {
            ring = null
            alarms.values.filter { it.ringingSince != null }.map { it.id }.forEach { id ->
                val s = AlarmRound.onAutoStop(alarms.getValue(id), Instant.ofEpochMilli(now).atZone(zone))
                record(s)
                alarms[id] = s.alarm
                apply(id)
            }
        }

        fun dismiss() {
            assertTrue("울리고 있어야 끌 수 있다", isRinging)
            ring = null
            alarms.values.filter { it.ringingSince != null }.map { it.id }.forEach { id ->
                alarms[id] = AlarmRound.finish(alarms.getValue(id), now)
                apply(id)
            }
        }

        fun snooze(minutes: Int) {
            val shown = ring!!.id
            ring = null
            alarms.values.filter { it.ringingSince != null || it.id == shown }.map { it.id }.forEach { id ->
                alarms[id] = AlarmRound.onSnooze(alarms.getValue(id), now + minutes * 60_000L)
                apply(id)
            }
        }

        fun wakeEarly(id: Long) {
            val target = alarms.getValue(id).roundAt!!
            booked[id to Slot.EARLY] = Reservation(Slot.EARLY, now, RingKind.EARLY, target)
            runTo(Instant.ofEpochMilli(now).atZone(zone).toLocalDateTime().toString())
        }

        /** 울리는 중에 앱이 죽음. 예비 예약이 있으면 1분 안에 다시 깨운다. */
        fun crash() {
            val r = ring!!
            ring = null
            guardStop[r.id] = r.stopAt
            booked[r.id to Slot.GUARD] = Reservation(Slot.GUARD, now + AlarmRound.GUARD_MS, r.kind, r.target)
        }

        /** 폰이 꺼졌다가 [text]에 켜짐: 예약이 모두 사라지고, 켜지면 전체 재예약(잠금 해제 전·후 두 번). */
        fun offUntil(text: String) {
            ring = null
            booked.clear()
            now = at(text)
            settleAll()
            settleAll()
        }
    }

    private fun daily(id: Long = 1, h: Int = 7, m: Int = 0, window: Int = 30) =
        Alarm(id = id, hour = h, minute = m, repeatDays = RepeatDays.EVERY_DAY, smartWindowMinutes = window)

    private fun once(id: Long = 1, h: Int = 7, m: Int = 0) = daily(id, h, m).copy(repeatDays = RepeatDays.NONE)

    private val nextDay = "2026-10-21T06:30"

    // ── 일찍 울림 ──

    @Test
    fun `일찍 울린 걸 방치하면 정시에 다시 울린다`() = with(Phone("06:00", daily())) {
        runTo("06:40"); wakeEarly(1); runTo("07:01")
        assertEquals(listOf("06:40 1", "07:00 1"), log)
        dismiss(); runTo(nextDay)
        assertEquals(2, log.size)
        assertEquals(emptyList<String>(), missed)
    }

    @Test
    fun `한 번짜리 알람도 일찍 울린 걸 방치하면 정시에 다시 울린다`() = with(Phone("06:00", once())) {
        runTo("06:40"); wakeEarly(1); runTo("07:01")
        assertEquals(listOf("06:40 1", "07:00 1"), log)
        dismiss(); runTo("2026-10-22T09:00")
        assertEquals(2, log.size)
        assertFalse(alarms.getValue(1).enabled)
    }

    @Test
    fun `일찍 울린 걸 직접 끄면 정시에 안 울리고 다음 날 울린다`() = with(Phone("06:00", daily())) {
        runTo("06:40"); wakeEarly(1); runTo("06:41"); dismiss()
        settleAll() // 앱을 다시 열어도
        runTo(nextDay)
        assertEquals(listOf("06:40 1"), log)
        runTo("2026-10-21T07:01")
        assertEquals(listOf("06:40 1", "07:00 1"), log)
    }

    @Test
    fun `정시 5분 전에 일찍 울려 아직 울리는 중이면 정시부터 10분 더 울린다`() = with(Phone("06:00", daily())) {
        runTo("06:55"); wakeEarly(1); runTo("07:09")
        assertTrue(isRinging)
        runTo("07:11")
        assertFalse(isRinging)
    }

    // ── 정시에 방치 ──

    @Test
    fun `정시 알람을 방치하면 5분 뒤 한 번만 더 울리고 놓친 알람을 남긴다`() = with(Phone("06:00", daily())) {
        runTo(nextDay)
        assertEquals(listOf("07:00 1", "07:15 1"), log)
        assertEquals(listOf("07:00 1"), missed)
        runTo("2026-10-21T07:01")
        assertEquals(3, log.size) // 다음 날은 정상
    }

    @Test
    fun `일찍 울림부터 끝까지 방치해도 세 번에서 멈춘다`() = with(Phone("06:00", daily())) {
        runTo("06:40"); wakeEarly(1); runTo(nextDay)
        assertEquals(listOf("06:40 1", "07:00 1", "07:15 1"), log)
        assertEquals(listOf("07:00 1"), missed)
    }

    @Test
    fun `한 번 더 울린 것을 끄면 놓친 알람이 아니다`() = with(Phone("06:00", daily())) {
        runTo("07:16"); dismiss(); runTo(nextDay)
        assertEquals(listOf("07:00 1", "07:15 1"), log)
        assertEquals(emptyList<String>(), missed)
    }

    @Test
    fun `직접 끈 정시 알람은 더 울리지 않는다`() = with(Phone("06:00", daily())) {
        runTo("07:01"); dismiss(); settleAll(); runTo(nextDay)
        assertEquals(listOf("07:00 1"), log)
        assertEquals(emptyList<String>(), missed)
    }

    // ── 다시 알림 ──

    @Test
    fun `정시 뒤 다시 알림을 방치하면 5분 뒤 한 번 더 울린다`() = with(Phone("06:00", daily())) {
        runTo("07:01"); snooze(5); runTo(nextDay)
        assertEquals(listOf("07:00 1", "07:06 1", "07:21 1"), log)
        assertEquals(listOf("07:00 1"), missed)
    }

    @Test
    fun `일찍 울려서 다시 알림을 누르고 방치하면 정시에 울린다`() = with(Phone("06:00", daily())) {
        runTo("06:35"); wakeEarly(1); runTo("06:36"); snooze(5); runTo("07:01")
        assertEquals(listOf("06:35 1", "06:41 1", "07:00 1"), log)
    }

    @Test
    fun `일찍 울려서 다시 알림을 누르고 그걸 끄면 정시에 안 울린다`() = with(Phone("06:00", daily())) {
        runTo("06:35"); wakeEarly(1); runTo("06:36"); snooze(5); runTo("06:42"); dismiss(); runTo(nextDay)
        assertEquals(listOf("06:35 1", "06:41 1"), log)
    }

    @Test
    fun `다시 알림이 정시보다 늦으면 정시에는 울리지 않는다`() = with(Phone("06:00", daily())) {
        runTo("06:57"); wakeEarly(1); snooze(5); runTo("07:03"); dismiss(); runTo(nextDay)
        assertEquals(listOf("06:57 1", "07:02 1"), log)
    }

    // ── 낮잠 ──

    @Test
    fun `낮잠도 방치하면 한 번 더 울리고 놓친 알람을 남긴 뒤 꺼진다`() {
        val p = Phone("14:00", Alarm(id = 1, hour = 14, minute = 20, napAtMillis = Phone("14:00").at("14:20")))
        p.runTo("2026-10-22T09:00")
        assertEquals(listOf("14:20 1", "14:35 1"), p.log)
        assertEquals(listOf("14:20 1"), p.missed)
        assertFalse(p.alarms.getValue(1).enabled)
    }

    // ── 겹친 알람 ──

    @Test
    fun `겹친 알람은 끄기 한 번이면 둘 다 끝난다`() = with(Phone("06:00", daily(1), daily(2, 7, 5))) {
        runTo("07:06"); dismiss(); runTo(nextDay)
        assertEquals(listOf("07:00 1", "07:05 2"), log)
        assertEquals(emptyList<String>(), missed)
    }

    @Test
    fun `겹친 알람을 방치하면 둘 다 끝난 것으로 치지 않는다`() = with(Phone("06:00", daily(1), daily(2, 7, 5))) {
        runTo(nextDay)
        assertEquals(listOf("07:00 1", "07:05 2", "07:20 1", "07:20 2"), log.sorted())
        assertEquals(listOf("07:00 1", "07:05 2"), missed.sorted())
    }

    @Test
    fun `기다리는 다른 알람은 끄기에 휩쓸리지 않는다`() = with(Phone("06:00", daily(1), daily(2, 7, 30))) {
        runTo("07:01"); dismiss(); runTo("07:31")
        assertEquals(listOf("07:00 1", "07:30 2"), log)
    }

    // ── 폰이 꺼져 있었음 ──

    @Test
    fun `꺼져 있던 사이 지난 지 30분 안이면 켜지자마자 울린다`() = with(Phone("06:00", daily())) {
        offUntil("07:29"); runTo("07:30")
        assertEquals(listOf("07:29 1"), log)
        dismiss(); runTo(nextDay)
        assertEquals(1, log.size)
        assertEquals(emptyList<String>(), missed)
    }

    @Test
    fun `30분 넘게 지났으면 울리지 않고 놓친 알람만 한 번 남긴다`() = with(Phone("06:00", daily())) {
        offUntil("07:31"); settleAll(); runTo(nextDay)
        assertEquals(emptyList<String>(), log)
        assertEquals(listOf("07:00 1"), missed)
        runTo("2026-10-21T07:01")
        assertEquals(listOf("07:00 1"), log)
    }

    @Test
    fun `꺼져 있던 한 번짜리 알람이 다음 날 울리지 않는다`() = with(Phone("06:00", once())) {
        offUntil("09:00"); runTo("2026-10-22T09:00")
        assertEquals(emptyList<String>(), log)
        assertEquals(listOf("07:00 1"), missed)
        assertFalse(alarms.getValue(1).enabled)
    }

    @Test
    fun `놓친 낮잠과 다시 알림도 30분 기준을 따른다`() {
        val nap = Alarm(id = 1, hour = 14, minute = 20, napAtMillis = Phone("14:00").at("14:20"))
        val a = Phone("14:00", nap).apply { offUntil("14:45"); runTo("14:46") }
        assertEquals(listOf("14:45 1"), a.log)
        val b = Phone("14:00", nap).apply { offUntil("14:55"); runTo("15:30") }
        assertEquals(emptyList<String>(), b.log)
        assertEquals(listOf("14:20 1"), b.missed)
        val c = Phone("06:00", daily()).apply { runTo("07:01"); snooze(5); offUntil("07:40"); runTo(nextDay) }
        assertEquals(listOf("07:00 1"), c.log)
        assertEquals(listOf("07:00 1"), c.missed)
    }

    @Test
    fun `일찍 울리다 폰이 꺼졌다 정시 전에 켜지면 정시에도 울린다`() = with(Phone("06:00", daily(window = 45))) {
        runTo("06:16"); wakeEarly(1); runTo("06:17"); offUntil("06:50"); runTo("07:01")
        assertEquals(listOf("06:16 1", "07:00 1"), log)
        assertEquals(emptyList<String>(), missed)
    }

    @Test
    fun `울리는 중 재부팅해도 다시 울리고 끄면 끝난다`() = with(Phone("06:00", daily())) {
        runTo("07:02"); offUntil("07:04"); runTo("07:05")
        assertEquals(listOf("07:00 1", "07:04 1"), log)
        dismiss(); settleAll(); runTo(nextDay)
        assertEquals(2, log.size)
    }

    // ── 앱이 죽음 ──

    @Test
    fun `울리는 중 앱이 죽으면 1분 안에 다시 울리고 직접 끄면 끝난다`() = with(Phone("06:00", daily())) {
        runTo("07:02"); crash(); runTo("07:03")
        assertEquals(listOf("07:00 1", "07:03 1"), log)
        dismiss(); runTo(nextDay)
        assertEquals(2, log.size)
        assertEquals(emptyList<String>(), missed)
    }

    @Test
    fun `울릴 때마다 앱이 죽어도 처음 울린 때부터 10분까지만 되살아난다`() = with(Phone("06:00", daily())) {
        var minute = 1
        runTo("07:01")
        repeat(40) { if (isRinging) crash(); minute++; runTo("%02d:%02d".format(7 + minute / 60, minute % 60)) }
        runTo(nextDay)
        assertTrue("울린 횟수 ${log.size}", log.size in 5..25)
        assertEquals(listOf("07:00 1"), missed)
    }

    @Test
    fun `앱이 죽은 뒤 바로 앱을 열어도 한 번만 울린다`() = with(Phone("06:00", daily())) {
        runTo("07:02"); crash(); settleAll(); runTo("07:08")
        assertEquals(2, log.size)
        assertTrue(isRinging)
    }

    // ── 그 밖 ──

    @Test
    fun `끈 직후 늦게 도착한 정시 신호는 무시한다`() {
        val p = Phone("06:00", daily())
        p.runTo("06:40"); p.wakeEarly(1)
        val target = p.at("07:00")
        assertFalse(AlarmRound.isStale(p.alarms.getValue(1), target))
        p.dismiss()
        assertTrue(AlarmRound.isStale(p.alarms.getValue(1), target))
    }

    @Test
    fun `예전 버전에서 넘어온 알람은 놓친 것으로 치지 않는다`() = with(Phone("08:00", daily())) {
        assertEquals(emptyList<String>(), missed)
        runTo(nextDay)
        assertEquals(emptyList<String>(), log)
    }

    @Test
    fun `밤늦게 처리한 놓친 알람 때문에 내일 새벽 알람을 건너뛰지 않는다`() = with(Phone("06:00", daily(1, 0, 10, 45))) {
        offUntil("2026-10-21T23:50"); runTo("2026-10-22T00:11")
        assertEquals(listOf("00:10 1"), log)
    }
}
