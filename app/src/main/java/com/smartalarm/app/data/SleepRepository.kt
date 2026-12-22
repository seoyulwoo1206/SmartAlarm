package com.smartalarm.app.data

import android.content.Context
import com.smartalarm.app.sleep.CycleEstimate
import com.smartalarm.app.sleep.CycleEstimator
import com.smartalarm.app.sleep.Epoch
import com.smartalarm.app.sleep.EpochAccumulator
import com.smartalarm.app.sleep.Mood
import com.smartalarm.app.sleep.MovementFilter
import com.smartalarm.app.sleep.SleepStages
import com.smartalarm.app.sleep.NightReport
import com.smartalarm.app.sleep.PostAlarm
import com.smartalarm.app.sleep.PostAlarmReport
import com.smartalarm.app.sleep.SleepQuality
import com.smartalarm.app.sleep.SmartWakeReport
import com.smartalarm.app.sleep.SmartWakeReports
import kotlinx.coroutines.flow.Flow

class SleepRepository(context: Context) {
    private val dao = SleepDatabase.get(context).sleepDao()

    fun observeSessions(): Flow<List<SleepSession>> = dao.observeSessions()

    fun observeEpochs(sessionId: Long): Flow<List<MovementEpoch>> = dao.observeEpochs(sessionId)

    suspend fun session(id: Long): SleepSession? = dao.session(id)

    /** 끝난 기록 하나의 분석 결과. 측정 중이거나 데이터가 없으면 null. */
    suspend fun report(session: SleepSession): NightReport? {
        val end = session.endedAt ?: return null
        val epochs = nightEpochs(session)
        if (epochs.isEmpty()) return null
        return SleepQuality.analyze(session.startedAt, end, SleepStages.analyze(epochs.map { it.toNightEpoch() }))
    }

    /** [from, to) 사이에 일어난 밤들의 분석 결과. */
    suspend fun reportsEndedBetween(from: Long, to: Long): List<NightReport> =
        dao.sessionsEndedBetween(from, to).mapNotNull { report(it) }

    /** 최근 밤들로 내 수면 주기를 추정한다. */
    suspend fun estimateCycle(): CycleEstimate {
        val nights = dao.recentLongSessions(CycleEstimator.MIN_NIGHT_MINUTES * 60_000L, CycleEstimator.MAX_NIGHTS)
        // 주변 진동을 뺀 내 움직임으로 주기를 찾는다.
        val perNight = nights.mapNotNull { s ->
            CycleEstimator.estimateNight(MovementFilter.ownSpikes(nightEpochs(s).map { it.toNightEpoch() }))
        }
        return CycleEstimator.combine(perNight, nights.size)
    }

    /** 추정한 주기를 설정에 저장해 기상 시각 추천에서 쓸 수 있게 한다. */
    suspend fun refreshPersonalCycle(settings: SettingsRepository): CycleEstimate =
        estimateCycle().also { settings.setPersonalCycle(it.minutes ?: 0) }

    /**
     * 그날 밤의 칸들. 알람을 끈 뒤 더 측정한 칸([SleepSession.endedAt] 뒤)은 잠이 아니라
     * "다시 잠들었는지 확인"용이라 뺀다([postAlarm]에서 따로 본다).
     */
    private suspend fun nightEpochs(session: SleepSession): List<MovementEpoch> {
        val end = session.endedAt ?: return dao.epochs(session.id)
        return dao.epochs(session.id).filter { it.start < end }
    }

    /** 알람을 끈 뒤 다시 잠들었는지(추정). 끈 뒤 측정한 것이 없으면 null. */
    suspend fun postAlarm(session: SleepSession): PostAlarmReport? {
        val end = session.endedAt ?: return null
        val epochs = dao.epochs(session.id).map { it.toNightEpoch() }
        val ambient = MovementFilter.ambientLevel(epochs.filter { it.start < end })
        return PostAlarm.evaluate(epochs.filter { it.start >= end }, end, ambient)
    }

    suspend fun startSession(spikeThreshold: Float): Long {
        closeOrphanedSessions()
        return dao.insertSession(SleepSession(startedAt = System.currentTimeMillis(), spikeThreshold = spikeThreshold))
    }

    suspend fun addEpoch(sessionId: Long, epoch: Epoch) = dao.insertEpoch(MovementEpoch.of(sessionId, epoch))

    suspend fun endSession(sessionId: Long, at: Long = System.currentTimeMillis()) = dao.endSession(sessionId, at)

    /**
     * 아침 기분을 기록한다. [sessionId]가 없으면(-1) 최근 3시간 안에 끝난 기록에 남긴다.
     * 측정하지 않은 날이면 남길 곳이 없으니 버린다.
     */
    suspend fun setMood(sessionId: Long, mood: Mood) {
        if (sessionId < 0) closeOrphanedSessions() // 밤사이 앱이 죽어 끝 시각 없이 남은 기록도 찾을 수 있게
        val id = sessionId.takeIf { it >= 0 }
            ?: dao.latestEndedSince(System.currentTimeMillis() - 3 * 60 * 60_000L)
            ?: return
        dao.setMood(id, mood.code)
    }

    /** 측정이 끝나지 않은 채 멈춘 기록이 [since] 뒤에 있는지(폰이 앱을 강제로 끈 경우). 측정 중이 아닐 때만 부른다. */
    suspend fun wasInterruptedSince(since: Long): Boolean = dao.openSessions().any { it.startedAt >= since }

    suspend fun addWakeEvent(sessionId: Long, at: Long, targetAt: Long, windowMinutes: Int, level: Int, spikes: List<Int>) {
        if (sessionId < 0) return
        dao.insertWakeEvent(SmartWakeEvent(0, sessionId, at, targetAt, windowMinutes, level, spikes.joinToString(",")))
    }

    /**
     * 측정 중에 스마트 알람이 일찍 못 깨우고 정시에 울렸을 때: 왜 그랬는지 따져 보고 기록으로 남긴다.
     * @return 알람 화면에 보여 줄 결과.
     */
    suspend fun recordOnTimeWake(
        sessionId: Long,
        trackingStartedAt: Long,
        ringAt: Long,
        targetAt: Long,
        windowMinutes: Int,
        level: Int,
    ): SmartWakeReport {
        val epochs = dao.epochs(sessionId).map { it.toNightEpoch() }
        val report = SmartWakeReports.evaluate(epochs, trackingStartedAt, ringAt, targetAt, windowMinutes)
        val from = targetAt - windowMinutes * 60_000L
        val inWindow = epochs.filter { it.start >= from && it.start < targetAt }
        val ambient = MovementFilter.ambientLevel(epochs.filter { it.start >= targetAt - 60 * 60_000L })
        addWakeEvent(sessionId, ringAt, targetAt, windowMinutes, level, inWindow.map { MovementFilter.own(it, ambient) })
        return report
    }

    /** 이 밤에 스마트 알람이 한 일(여러 번이면 처음 것). 스마트 알람이 울리지 않았으면 null. */
    suspend fun smartWake(session: SleepSession): Pair<SmartWakeEvent, SmartWakeReport>? {
        val events = dao.wakeEvents(session.id)
        // 일찍 깨운 기록이 있으면 그것을, 없으면 정시에 울린 기록을 보여 준다.
        val event = events.firstOrNull { SmartWakeReports.minutesEarly(it.at, it.targetAt) > 0 } ?: events.firstOrNull()
            ?: return null
        val epochs = nightEpochs(session).map { it.toNightEpoch() }
        return event to SmartWakeReports.evaluate(epochs, session.startedAt, event.at, event.targetAt, event.windowMinutes)
    }

    suspend fun delete(sessionId: Long) {
        dao.deleteWakeEvents(sessionId)
        dao.deleteEpochs(sessionId)
        dao.deleteSessionRow(sessionId)
    }

    /**
     * 측정 중에 앱이 강제로 종료되면 끝 시각 없이 남는다.
     * 마지막으로 기록된 시각을 끝 시각으로 정리한다.
     */
    suspend fun closeOrphanedSessions() {
        val now = System.currentTimeMillis()
        dao.openSessions().forEach { s ->
            val last = dao.lastEpochStart(s.id)
            // 막 시작했거나 지금 기록 중인 측정(최근에 칸이 저장됨)은 건드리지 않는다.
            if (now - (last ?: s.startedAt) < ORPHAN_AFTER_MS) return@forEach
            dao.endSession(s.id, last?.plus(EpochAccumulator.EPOCH_MILLIS) ?: s.startedAt)
        }
    }

    private companion object {
        /** 이만큼 아무것도 저장되지 않은 열린 기록만 "앱이 죽어 남은 것"으로 본다. */
        const val ORPHAN_AFTER_MS = 5 * 60_000L
    }
}
