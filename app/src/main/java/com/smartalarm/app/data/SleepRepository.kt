package com.smartalarm.app.data

import android.content.Context
import com.smartalarm.app.sleep.Epoch
import com.smartalarm.app.sleep.EpochAccumulator
import kotlinx.coroutines.flow.Flow

class SleepRepository(context: Context) {
    private val dao = SleepDatabase.get(context).sleepDao()

    fun observeSessions(): Flow<List<SleepSession>> = dao.observeSessions()

    fun observeEpochs(sessionId: Long): Flow<List<MovementEpoch>> = dao.observeEpochs(sessionId)

    suspend fun session(id: Long): SleepSession? = dao.session(id)

    suspend fun startSession(spikeThreshold: Float): Long {
        closeOrphanedSessions()
        return dao.insertSession(SleepSession(startedAt = System.currentTimeMillis(), spikeThreshold = spikeThreshold))
    }

    suspend fun addEpoch(sessionId: Long, epoch: Epoch) = dao.insertEpoch(MovementEpoch.of(sessionId, epoch))

    suspend fun endSession(sessionId: Long) = dao.endSession(sessionId, System.currentTimeMillis())

    suspend fun delete(sessionId: Long) {
        dao.deleteEpochs(sessionId)
        dao.deleteSessionRow(sessionId)
    }

    /**
     * 측정 중에 앱이 강제로 종료되면 끝 시각 없이 남는다.
     * 마지막으로 기록된 시각을 끝 시각으로 정리한다.
     */
    suspend fun closeOrphanedSessions() {
        dao.openSessions().forEach { s ->
            val last = dao.lastEpochStart(s.id)
            dao.endSession(s.id, last?.plus(EpochAccumulator.EPOCH_MILLIS) ?: s.startedAt)
        }
    }
}
