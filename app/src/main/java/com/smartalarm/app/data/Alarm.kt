package com.smartalarm.app.data

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.PrimaryKey
import com.smartalarm.app.alarm.AlarmSound
import com.smartalarm.app.alarm.RepeatDays

@Entity(tableName = "alarms")
data class Alarm(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val hour: Int,
    val minute: Int,
    /** [RepeatDays] 비트마스크. 0이면 한 번만 울리고 꺼진다. */
    val repeatDays: Int = RepeatDays.NONE,
    val enabled: Boolean = true,
    val label: String = "",
    /** 다시 알림(스누즈) 중이면 다음에 울릴 시각(epoch ms). 재부팅해도 이어지도록 저장한다. */
    val snoozedUntil: Long? = null,
    /** 스마트 알람 기상 구간(분). 0이면 꺼짐 = 정해진 시각에만 울린다. */
    @ColumnInfo(defaultValue = "0")
    val smartWindowMinutes: Int = 0,
    /**
     * 낮잠 알람이면 울릴 정확한 시각(epoch ms), 일반 알람이면 null.
     * 낮잠은 날짜까지 정해져 있어서, 놓쳤다고 다음 날 같은 시각에 울리면 안 된다.
     */
    val napAtMillis: Long? = null,
    /**
     * 이 시각 전에는 다시 울리지 않는다(epoch ms). 울린 회차를 기록해 두는 것:
     * 스마트 알람이 06:40에 일찍 깨운 뒤 앱을 열거나 재부팅해서 다시 예약해도 오늘 07:00에 또 울리지 않게.
     */
    val doneUntilMillis: Long? = null,
    /** 알람 소리 종류([AlarmSound]). */
    @ColumnInfo(defaultValue = "0")
    val soundType: Int = AlarmSound.DEFAULT,
    /** 고른 알람음이나 음악 파일의 주소(content://…). 기본 알람음·음악 앱이면 null. */
    val soundUri: String? = null,
    /** 화면에 보여 줄 소리 이름(고를 때 저장해 둔다). */
    val soundName: String? = null,
) {
    val isNap: Boolean get() = napAtMillis != null
}
