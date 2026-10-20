package com.smartalarm.app.data

import android.content.Context
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.Index
import androidx.room.Insert
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Room
import androidx.room.RoomDatabase
import com.smartalarm.app.sleep.Epoch
import kotlinx.coroutines.flow.Flow

/** 하룻밤 수면 측정 한 번. */
@Entity(tableName = "sleep_sessions")
data class SleepSession(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val startedAt: Long,
    /** 측정 중이면 null. */
    val endedAt: Long? = null,
    /** 측정에 쓴 뒤척임 기준값. 나중에 기준을 바꿔도 예전 기록을 해석할 수 있게 함께 저장. */
    val spikeThreshold: Float,
)

/** 30초마다의 움직임 통계. 기준값 튜닝을 위해 원시 통계를 그대로 남긴다. */
@Entity(
    tableName = "movement_epochs",
    primaryKeys = ["sessionId", "start"],
    indices = [Index("sessionId")],
)
data class MovementEpoch(
    val sessionId: Long,
    val start: Long,
    val sampleCount: Int,
    val meanDelta: Float,
    val maxDelta: Float,
    val spikeCount: Int,
) {
    companion object {
        fun of(sessionId: Long, e: Epoch) =
            MovementEpoch(sessionId, e.start, e.sampleCount, e.meanDelta, e.maxDelta, e.spikeCount)
    }
}

@Dao
interface SleepDao {
    @Insert
    suspend fun insertSession(session: SleepSession): Long

    @Query("UPDATE sleep_sessions SET endedAt = :endedAt WHERE id = :id")
    suspend fun endSession(id: Long, endedAt: Long)

    @Query("SELECT * FROM sleep_sessions WHERE endedAt IS NULL")
    suspend fun openSessions(): List<SleepSession>

    @Query("SELECT * FROM sleep_sessions ORDER BY startedAt DESC")
    fun observeSessions(): Flow<List<SleepSession>>

    @Query("SELECT * FROM sleep_sessions WHERE id = :id")
    suspend fun session(id: Long): SleepSession?

    @Insert
    suspend fun insertEpoch(epoch: MovementEpoch)

    @Insert
    suspend fun insertEpochs(epochs: List<MovementEpoch>)

    @Query("SELECT * FROM movement_epochs WHERE sessionId = :sessionId ORDER BY start")
    fun observeEpochs(sessionId: Long): Flow<List<MovementEpoch>>

    @Query("SELECT * FROM movement_epochs WHERE sessionId = :sessionId ORDER BY start")
    suspend fun epochs(sessionId: Long): List<MovementEpoch>

    /** [from, to) 사이에 끝난(일어난) 기록. */
    @Query("SELECT * FROM sleep_sessions WHERE endedAt >= :from AND endedAt < :to ORDER BY startedAt")
    suspend fun sessionsEndedBetween(from: Long, to: Long): List<SleepSession>

    @Query("SELECT MAX(start) FROM movement_epochs WHERE sessionId = :sessionId")
    suspend fun lastEpochStart(sessionId: Long): Long?

    @Query("DELETE FROM movement_epochs WHERE sessionId = :id")
    suspend fun deleteEpochs(id: Long)

    @Query("DELETE FROM sleep_sessions WHERE id = :id")
    suspend fun deleteSessionRow(id: Long)
}

/**
 * 수면 기록은 알람과 다른 DB에 둔다.
 * - 알람 DB를 건드리지 않아 기존 알람이 안전하다.
 * - 수면 기록은 개인적인 정보라 잠금을 풀어야 읽을 수 있는 일반 저장소에 둔다.
 */
@Database(entities = [SleepSession::class, MovementEpoch::class], version = 1, exportSchema = false)
abstract class SleepDatabase : RoomDatabase() {
    abstract fun sleepDao(): SleepDao

    companion object {
        @Volatile
        private var instance: SleepDatabase? = null

        fun get(context: Context): SleepDatabase =
            instance ?: synchronized(this) {
                instance ?: Room.databaseBuilder(
                    context.applicationContext,
                    SleepDatabase::class.java,
                    "sleep.db",
                ).build().also { instance = it }
            }
    }
}
