package com.smartalarm.app.data

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.PrimaryKey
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
) {
    val isNap: Boolean get() = napAtMillis != null
}
