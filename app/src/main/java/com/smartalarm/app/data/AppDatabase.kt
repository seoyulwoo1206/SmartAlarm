package com.smartalarm.app.data

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase

@Database(entities = [Alarm::class], version = 1, exportSchema = false)
abstract class AppDatabase : RoomDatabase() {
    abstract fun alarmDao(): AlarmDao

    companion object {
        @Volatile
        private var instance: AppDatabase? = null

        fun get(context: Context): AppDatabase =
            instance ?: synchronized(this) {
                instance ?: Room.databaseBuilder(
                    // 기기 보호 저장소: 재부팅 후 잠금을 풀기 전에도 읽을 수 있어서
                    // 밤사이 폰이 재시작돼도 알람을 다시 예약할 수 있다. (알람 시각은 민감 정보가 아님)
                    context.applicationContext.createDeviceProtectedStorageContext(),
                    AppDatabase::class.java,
                    "smartalarm.db",
                ).build().also { instance = it }
            }
    }
}
