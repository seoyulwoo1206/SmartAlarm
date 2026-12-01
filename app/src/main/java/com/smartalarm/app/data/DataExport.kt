package com.smartalarm.app.data

import android.content.Context
import android.net.Uri
import java.io.OutputStream
import java.io.OutputStreamWriter
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/**
 * 수면 기록 내보내기: 측정한 원시 통계(30초 칸), 스마트 알람이 깨운 기록, 알람·설정을 zip 하나로 묶는다.
 * 폰의 다운로드 폴더 등에 저장해서 컴퓨터로 옮겨 기준값을 맞추는 데 쓴다. 인터넷으로 보내지 않는다.
 */
object DataExport {
    private val timeFormat = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss").withZone(ZoneId.systemDefault())

    fun fileName(): String =
        "smartalarm_data_" + DateTimeFormatter.ofPattern("yyyyMMdd_HHmm").withZone(ZoneId.systemDefault())
            .format(Instant.now()) + ".zip"

    /** @return 내보낸 밤 수. */
    suspend fun write(context: Context, target: Uri): Int {
        val sleep = SleepDatabase.get(context).sleepDao()
        val sessions = sleep.allSessions()
        val epochs = sleep.allEpochs()
        val events = sleep.allWakeEvents()
        val alarms = AppDatabase.get(context).alarmDao().getAll()
        val settings = SettingsRepository(context).get()
        val out: OutputStream = context.contentResolver.openOutputStream(target, "w")
            ?: error("저장할 파일을 열 수 없음")
        ZipOutputStream(out).use { zip ->
            fun entry(name: String, body: (Appendable) -> Unit) {
                zip.putNextEntry(ZipEntry(name))
                val w = OutputStreamWriter(zip, Charsets.UTF_8)
                body(w)
                w.flush()
                zip.closeEntry()
            }
            fun t(millis: Long?) = millis?.let { timeFormat.format(Instant.ofEpochMilli(it)) }.orEmpty()

            entry("README.txt") {
                it.appendLine("SmartAlarm 기록 내보내기 (${t(System.currentTimeMillis())}, 시간대 ${ZoneId.systemDefault()})")
                it.appendLine("sessions.csv: 측정 한 번 = 한 줄. epochs.csv: 30초 칸마다 움직임 통계.")
                it.appendLine("spikeCount = 그 30초 동안 센서 값(약 20번/초)이 뒤척임 기준 이상 튄 횟수.")
                it.appendLine("wake_events.csv: 스마트 알람이 일찍 깨운 순간과 그때 본 최근 뒤척임. minutesEarly가 0이면 일찍 못 깨우고 정시에 울린 기록(recentSpikes = 기상 구간 전체의 내 뒤척임).")
            }
            entry("sessions.csv") { w ->
                w.appendLine("id,started,ended,startedMillis,endedMillis,spikeThreshold,mood")
                sessions.forEach { s ->
                    w.appendLine("${s.id},${t(s.startedAt)},${t(s.endedAt)},${s.startedAt},${s.endedAt ?: ""},${s.spikeThreshold},${s.mood ?: ""}")
                }
            }
            entry("epochs.csv") { w ->
                w.appendLine("sessionId,start,startMillis,sampleCount,meanDelta,maxDelta,spikeCount,tiltDeg,screenOn,maxTiltDeg")
                epochs.forEach { e ->
                    w.appendLine("${e.sessionId},${t(e.start)},${e.start},${e.sampleCount},${e.meanDelta},${e.maxDelta},${e.spikeCount},${e.tiltDeg},${if (e.screenOn) 1 else 0},${e.maxTiltDeg}")
                }
            }
            entry("wake_events.csv") { w ->
                w.appendLine("sessionId,at,target,minutesEarly,windowMinutes,level,recentSpikes")
                events.forEach { e ->
                    w.appendLine("${e.sessionId},${t(e.at)},${t(e.targetAt)},${(e.targetAt - e.at) / 60_000},${e.windowMinutes},${e.level},\"${e.recentSpikes}\"")
                }
            }
            entry("alarms.csv") { w ->
                w.appendLine("id,hour,minute,repeatDays,enabled,smartWindowMinutes,soundType")
                alarms.forEach { a ->
                    w.appendLine("${a.id},${a.hour},${a.minute},${a.repeatDays},${a.enabled},${a.smartWindowMinutes},${a.soundType}")
                }
            }
            entry("settings.txt") { w -> w.appendLine(settings.toString()) }
        }
        return sessions.size
    }
}
