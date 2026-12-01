package com.smartalarm.app.data

import android.content.Context
import androidx.room.ColumnInfo
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.Index
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import com.smartalarm.app.sleep.Epoch
import com.smartalarm.app.sleep.NightEpoch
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
    /** 아침 기분([com.smartalarm.app.sleep.Mood.code]). 답하지 않았으면 null. */
    val mood: Int? = null,
)

/**
 * 스마트 알람 결과 기록. 일찍 깨운 순간([at] < [targetAt])뿐 아니라, 2026-12-01부터는 측정 중인데
 * 일찍 못 깨우고 정시에 울린 것([at] ≈ [targetAt])도 남긴다 → 밤별 기록에 이유를 보여 주고 기준을 맞추는 데 쓴다.
 * @property recentSpikes 판단에 쓴 최근 30초 칸들의 뒤척임 수(쉼표로 구분, 오래된 것부터). 정시 기록은 기상 구간 전체.
 */
@Entity(tableName = "smart_wake_events", indices = [Index("sessionId")])
data class SmartWakeEvent(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val sessionId: Long,
    val at: Long,
    val targetAt: Long,
    val windowMinutes: Int,
    val level: Int,
    val recentSpikes: String,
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
    /** 폰이 기운 최대 각도(도). DB v4 전 기록은 -1(모름). */
    @ColumnInfo(defaultValue = "-1") val tiltDeg: Float = Epoch.UNKNOWN_TILT,
    /** 화면을 쓰고 있었는지(깨어 있음). */
    @ColumnInfo(defaultValue = "0") val screenOn: Boolean = false,
    /** 칸 안에서 가장 많이 기운 순간의 각도(도). DB v5 전 기록은 -1(모름). */
    @ColumnInfo(defaultValue = "-1") val maxTiltDeg: Float = Epoch.UNKNOWN_TILT,
) {
    fun toNightEpoch() = NightEpoch(start, spikeCount, tiltDeg, screenOn, maxTiltDeg)

    companion object {
        fun of(sessionId: Long, e: Epoch) =
            MovementEpoch(
                sessionId, e.start, e.sampleCount, e.meanDelta, e.maxDelta, e.spikeCount, e.tiltDeg, e.screenOn, e.maxTiltDeg,
            )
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

    /** 측정을 끝내는 순간 같은 칸이 두 번 들어와도 앱이 죽지 않게 무시한다. */
    @Insert(onConflict = OnConflictStrategy.IGNORE)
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

    /** 끝난 기록 중 최근 것부터 [minMillis] 이상 측정한 것. */
    @Query(
        "SELECT * FROM sleep_sessions WHERE endedAt IS NOT NULL AND endedAt - startedAt >= :minMillis " +
            "ORDER BY endedAt DESC LIMIT :limit",
    )
    suspend fun recentLongSessions(minMillis: Long, limit: Int): List<SleepSession>

    @Query("SELECT MAX(start) FROM movement_epochs WHERE sessionId = :sessionId")
    suspend fun lastEpochStart(sessionId: Long): Long?

    @Query("UPDATE sleep_sessions SET mood = :mood WHERE id = :id")
    suspend fun setMood(id: Long, mood: Int)

    @Query("SELECT id FROM sleep_sessions WHERE endedAt >= :since ORDER BY endedAt DESC LIMIT 1")
    suspend fun latestEndedSince(since: Long): Long?

    @Insert
    suspend fun insertWakeEvent(event: SmartWakeEvent)

    @Query("SELECT * FROM smart_wake_events ORDER BY at")
    suspend fun allWakeEvents(): List<SmartWakeEvent>

    @Query("SELECT * FROM smart_wake_events WHERE sessionId = :sessionId ORDER BY at")
    suspend fun wakeEvents(sessionId: Long): List<SmartWakeEvent>

    @Query("SELECT * FROM sleep_sessions ORDER BY startedAt")
    suspend fun allSessions(): List<SleepSession>

    @Query("SELECT * FROM movement_epochs ORDER BY sessionId, start")
    suspend fun allEpochs(): List<MovementEpoch>

    @Query("DELETE FROM smart_wake_events WHERE sessionId = :id")
    suspend fun deleteWakeEvents(id: Long)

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
@Database(entities = [SleepSession::class, MovementEpoch::class, SmartWakeEvent::class], version = 5, exportSchema = false)
abstract class SleepDatabase : RoomDatabase() {
    abstract fun sleepDao(): SleepDao

    companion object {
        @Volatile
        private var instance: SleepDatabase? = null

        /** 1 → 2: 아침 기분 칸 추가. 기존 기록은 답 없음(null). */
        private val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE sleep_sessions ADD COLUMN mood INTEGER")
            }
        }

        /** 2 → 3: 스마트 알람이 일찍 깨운 기록 표 추가. */
        private val MIGRATION_2_3 = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `smart_wake_events` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                        "`sessionId` INTEGER NOT NULL, `at` INTEGER NOT NULL, `targetAt` INTEGER NOT NULL, " +
                        "`windowMinutes` INTEGER NOT NULL, `level` INTEGER NOT NULL, `recentSpikes` TEXT NOT NULL)",
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_smart_wake_events_sessionId` ON `smart_wake_events` (`sessionId`)")
            }
        }

        /** 3 → 4: 30초 칸마다 폰 기울기·화면 사용 칸 추가. 예전 기록은 기울기 모름(-1). */
        private val MIGRATION_3_4 = object : Migration(3, 4) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE movement_epochs ADD COLUMN tiltDeg REAL NOT NULL DEFAULT -1")
                db.execSQL("ALTER TABLE movement_epochs ADD COLUMN screenOn INTEGER NOT NULL DEFAULT 0")
            }
        }

        /** 4 → 5: 30초 칸 안에서 가장 많이 기운 각도 칸 추가. 예전 기록은 모름(-1). */
        private val MIGRATION_4_5 = object : Migration(4, 5) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE movement_epochs ADD COLUMN maxTiltDeg REAL NOT NULL DEFAULT -1")
            }
        }

        fun get(context: Context): SleepDatabase =
            instance ?: synchronized(this) {
                instance ?: Room.databaseBuilder(
                    context.applicationContext,
                    SleepDatabase::class.java,
                    "sleep.db",
                )
                    .addMigrations(MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4, MIGRATION_4_5)
                    .build()
                    .also { instance = it }
            }
    }
}
