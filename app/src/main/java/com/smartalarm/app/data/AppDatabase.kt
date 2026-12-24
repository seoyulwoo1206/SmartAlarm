package com.smartalarm.app.data

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

@Database(entities = [Alarm::class], version = 6, exportSchema = false)
abstract class AppDatabase : RoomDatabase() {
    abstract fun alarmDao(): AlarmDao

    companion object {
        @Volatile
        private var instance: AppDatabase? = null

        /** 1 → 2: 스마트 알람 구간 칸 추가. 기존 알람은 그대로, 스마트 알람은 꺼진 상태로. */
        private val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE alarms ADD COLUMN smartWindowMinutes INTEGER NOT NULL DEFAULT 0")
            }
        }

        /** 2 → 3: 낮잠 시각 칸 추가. 기존 알람은 모두 일반 알람(null). */
        private val MIGRATION_2_3 = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE alarms ADD COLUMN napAtMillis INTEGER")
            }
        }

        /** 3 → 4: 울린 회차 기록 칸. 기존 알람은 기록 없음(null). */
        private val MIGRATION_3_4 = object : Migration(3, 4) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE alarms ADD COLUMN doneUntilMillis INTEGER")
            }
        }

        /** 4 → 5: 알람 소리 칸. 기존 알람은 기본 알람음(0) 그대로. */
        private val MIGRATION_4_5 = object : Migration(4, 5) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE alarms ADD COLUMN soundType INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE alarms ADD COLUMN soundUri TEXT")
                db.execSQL("ALTER TABLE alarms ADD COLUMN soundName TEXT")
            }
        }

        /** 5 → 6: 끝나지 않은 회차 기록. 기존 알람은 비워 두면 다음 예약 때 채워진다. */
        private val MIGRATION_5_6 = object : Migration(5, 6) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE alarms ADD COLUMN roundAt INTEGER")
                db.execSQL("ALTER TABLE alarms ADD COLUMN ringingSince INTEGER")
                db.execSQL("ALTER TABLE alarms ADD COLUMN retryAt INTEGER")
                db.execSQL("ALTER TABLE alarms ADD COLUMN retried INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE alarms ADD COLUMN earlyRung INTEGER NOT NULL DEFAULT 0")
            }
        }

        fun get(context: Context): AppDatabase =
            instance ?: synchronized(this) {
                instance ?: Room.databaseBuilder(
                    // 기기 보호 저장소: 재부팅 후 잠금을 풀기 전에도 읽을 수 있어서
                    // 밤사이 폰이 재시작돼도 알람을 다시 예약할 수 있다. (알람 시각은 민감 정보가 아님)
                    context.applicationContext.createDeviceProtectedStorageContext(),
                    AppDatabase::class.java,
                    "smartalarm.db",
                )
                    .addMigrations(MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4, MIGRATION_4_5, MIGRATION_5_6)
                    .build()
                    .also { instance = it }
            }
    }
}
