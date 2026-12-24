package com.smartalarm.app.alarm

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.media.AudioAttributes
import android.media.AudioManager
import android.media.MediaPlayer
import android.media.RingtoneManager
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import android.os.SystemClock
import android.view.KeyEvent
import android.os.VibrationAttributes
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import com.smartalarm.app.R
import com.smartalarm.app.data.Alarm
import com.smartalarm.app.data.AlarmRepository
import com.smartalarm.app.data.AppDatabase
import com.smartalarm.app.data.AppSettings
import com.smartalarm.app.data.SettingsRepository
import com.smartalarm.app.data.SleepRepository
import com.smartalarm.app.sleep.SmartWakeOutcome
import com.smartalarm.app.sleep.SmartWakeReport
import com.smartalarm.app.tracking.SleepTrackingService
import com.smartalarm.app.ui.AlarmActivity
import com.spotify.android.appremote.api.SpotifyAppRemote
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/**
 * 알람이 울리는 동안 실행되는 포그라운드 서비스.
 * 소리·진동을 내고, 잠금화면 위로 알람 화면(AlarmActivity)을 띄우는 알림을 올린다.
 */
class AlarmRingingService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate + keepRinging)
    private lateinit var repository: AlarmRepository

    private var player: MediaPlayer? = null
    private var vibrator: Vibrator? = null
    private var wakeLock: PowerManager.WakeLock? = null
    private var volumeStep = 0

    /** 지금 쓰는 알림 번호([NOTIFICATION_IDS] 중 하나). */
    private var notificationId = NOTIFICATION_IDS.first()

    /** 끝낼 때 이 번호로 stopSelf 한다: 끄는 순간 다른 알람의 시작 요청이 와 있으면 서비스가 꺼지지 않고 그 알람이 울린다. */
    private var lastStartId = 0

    /** 재생 중 오류로 기본 알람음으로 바꾼 적이 있는지(오류가 되풀이돼도 끝없이 다시 시도하지 않게). */
    private var recoveredFromError = false
    private var soundJob: Job? = null

    /** 음악 앱 이어 듣기 중이면 원래 미디어 볼륨(끌 때 되돌릴 값), 아니면 null. */
    private var musicVolumeBefore: Int? = null
    private var musicTarget = 1

    /** 잘 깨게 하기: [ESCALATE_MS] 동안 안 끄면 기본 알람음 큰 소리 + 강한 진동으로 바꾼다. 바꾸기 전 알람 볼륨(되돌릴 값). */
    private var alarmVolumeBefore: Int? = null
    private val escalate = Runnable {
        if (RingingState.current.value == null) return@Runnable
        Log.w(TAG, "${ESCALATE_MS / 1000}초 동안 안 꺼서 기본 알람음 큰 소리 + 강한 진동으로 바꿈")
        val audio = getSystemService(AudioManager::class.java)
        val max = audio.getStreamMaxVolume(AudioManager.STREAM_ALARM)
        val loud = Math.round(max * ESCALATE_VOLUME_RATIO).coerceAtLeast(1)
        val current = audio.getStreamVolume(AudioManager.STREAM_ALARM)
        if (current < loud) {
            alarmVolumeBefore = current
            audio.setStreamVolume(AudioManager.STREAM_ALARM, loud, 0)
        }
        // 잔잔한 음악·Spotify·음악 앱·내 파일 → 기본 알람음으로. 이미 알람음이면 그대로 최대로.
        soundJob?.cancel()
        stopMusicApp()
        handler.removeCallbacks(volumeRamp)
        if (gentleSound || player == null) {
            player?.let {
                runCatching { it.stop() }
                it.release()
            }
            player = null
            playAlarmSound(null)
        }
        handler.removeCallbacks(volumeRamp)
        player?.setVolume(1f, 1f)
        vibrator?.cancel()
        startVibration(strong = true)
    }

    /** 고른 소리가 잔잔한 것(기상 음악·Spotify·음악 앱·내 파일)인지. */
    private var gentleSound = false

    /** Spotify 플레이리스트를 트는 중이면 연결, 아니면 null. */
    private var spotify: SpotifyAppRemote? = null
    /** 연결 요청마다 올린다. 끈 뒤 늦게 도착한 연결을 알아보는 데 쓴다. */
    private var spotifyToken = 0

    /** 울리기 시작할 때 읽어 둔 설정(다시 알림 간격, 소리 커지는 시간). */
    private var settings = AppSettings()
    private val rampSteps: Int get() = (settings.rampSeconds * 1000L / RAMP_INTERVAL_MS).toInt()
    private val handler = Handler(Looper.getMainLooper())
    private val autoStop = Runnable {
        Log.w(TAG, "아무도 끄지 않아 자동으로 멈춤")
        endRinging(End.AUTO_STOP)
    }

    /** 울리기를 끝내는 방법. 회차가 정말 끝나는 것은 [DISMISS]뿐이다([AlarmRound]). */
    private enum class End { DISMISS, SNOOZE, AUTO_STOP }

    /** 울리는 동안 예비 예약을 계속 1분 뒤로 미룬다. 앱이 죽으면 못 미루므로 그때 다시 울린다. */
    private var stopAtMillis = 0L
    private val guardTick = object : Runnable {
        override fun run() {
            val ringing = RingingState.current.value ?: return
            AlarmScheduler.guard(applicationContext, ringing.alarmId, ringing.kind, ringing.targetAtMillis, stopAtMillis)
            handler.postDelayed(this, GUARD_TICK_MS)
        }
    }

    /** 끈 것을 저장하는 중인 수. 저장이 끝나기 전에 서비스를 끝내면 앱이 정리되면서 저장이 안 될 수 있다. */
    private var saving = 0

    /** 점점 커지는 소리: 15%에서 시작해 설정한 시간 동안 최대까지. 0초면 바로 최대. */
    private fun rampVolume(step: Int): Float =
        if (rampSteps <= 0) 1f else (RAMP_START + (1f - RAMP_START) * step / rampSteps).coerceAtMost(1f)

    private val volumeRamp = object : Runnable {
        override fun run() {
            val p = player ?: return
            volumeStep++
            val volume = rampVolume(volumeStep)
            p.setVolume(volume, volume)
            if (volume < 1f) handler.postDelayed(this, RAMP_INTERVAL_MS)
        }
    }

    override fun onCreate() {
        super.onCreate()
        repository = AlarmRepository(this)
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        lastStartId = startId
        when (intent?.action) {
            ACTION_START -> startRinging(
                intent.getLongExtra(EXTRA_ALARM_ID, -1L),
                intent.getLongExtra(EXTRA_TARGET_AT, System.currentTimeMillis()),
                RingKind.entries.firstOrNull { it.name == intent.getStringExtra(EXTRA_KIND) } ?: RingKind.ON_TIME,
                intent.getLongExtra(EXTRA_STOP_AT, System.currentTimeMillis() + AlarmRound.RING_MS),
                intent.getBooleanExtra(EXTRA_REVIVED, false),
            )
            ACTION_SNOOZE -> endRinging(End.SNOOZE)
            // 사용자가 "끄기"를 누르면 그날 밤 측정은 마무리하고, 다시 잠들지 않는지 잠깐 더 지켜본다.
            ACTION_DISMISS -> endRinging(End.DISMISS)
            else -> finishIfIdle()
        }
        // 울리다 죽으면 시스템이 언제 되살릴지 알 수 없으므로, 되살리기는 예비 예약([guardTick])이 맡는다.
        return START_NOT_STICKY
    }

    /** @param revived 울리다 죽은 앱을 예비 예약이 되살린 것. 고른 소리 때문에 죽었을 수 있으니 기본 알람음으로 울린다. */
    private fun startRinging(alarmId: Long, targetAtMillis: Long, kind: RingKind, stopAt: Long, revived: Boolean) {
        val fromWakeCheck = kind == RingKind.WAKE_CHECK
        val previous = RingingState.current.value
        // 뒤로 밀린 알람은 "울리는 중"으로 저장돼 있어서, 지금 알람을 끄거나 방치할 때 함께 처리된다.
        if (previous != null && previous.alarmId != alarmId) AlarmScheduler.cancel(this, previous.alarmId, Slot.GUARD)
        // 앞 알람이 아직 울리는 중이면 알림 번호를 바꿔 새 알림으로 올린다. 같은 번호로 고치기만 하면 안드로이드가
        // 전체 화면 알람을 다시 띄우지 않아서, 화면을 꺼 둔 경우 다음 알람이 소리만 나고 화면이 안 켜진다(2026-12-22).
        if (previous != null) notificationId = NOTIFICATION_IDS.first { it != notificationId }
        // 이미 울리는 중이면 이전 소리를 정리하고 새 알람으로 바꾼다.
        releaseSoundAndVibration()
        // 기상 확인을 기다리던 중이면 지금 울리는 것으로 충분하다.
        WakeCheck.cancel(this)

        // 소리는 기본값으로 바로 울리고, 설정은 읽히는 대로 반영한다(설정 때문에 알람이 늦어지지 않게).
        settings = AppSettings()

        val now = System.currentTimeMillis()
        // 스마트 알람이 일찍 깨운 경우 몇 분 일찍인지(반올림, 1분 미만은 정시로 본다).
        val earlyMinutes = if (kind != RingKind.EARLY) 0 else Math.round((targetAtMillis - now) / 60_000.0).toInt().coerceAtLeast(0)
        RingingState.set(
            RingingAlarm(
                alarmId,
                now,
                earlyMinutes = earlyMinutes,
                snoozeMinutes = settings.snoozeMinutes,
                fromWakeCheck = fromWakeCheck,
                kind = kind,
                targetAtMillis = targetAtMillis,
            ),
        )
        scope.launch { applySettings(alarmId) }
        ensureChannel(this)
        ServiceCompat.startForeground(
            this,
            notificationId,
            buildNotification(alarmId, label = ""),
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK
            } else {
                0
            },
        )
        stopAtMillis = stopAt
        acquireWakeLock(stopAt - now)
        handler.removeCallbacks(guardTick)
        guardTick.run()
        startVibration()
        // 알람마다 고른 소리를 DB에서 읽는다. 보통 수십 ms면 되지만, 혹시 막히면 1.5초 뒤 기본 알람음으로.
        soundJob = scope.launch {
            // 소리를 고르다 무슨 오류가 나도(DB·설정 읽기 실패 등) 알람은 기본 알람음으로 울려야 한다.
            try {
                if (revived) {
                    playAlarmSound(null)
                    return@launch
                }
                val alarm = withTimeoutOrNull(SOUND_LOOKUP_TIMEOUT_MS) {
                    withContext(Dispatchers.IO) { AppDatabase.get(this@AlarmRingingService).alarmDao().get(alarmId) }
                }
                if (RingingState.current.value?.startedAtMillis != now) return@launch
                startSound(alarm?.let { withDefaultSound(it) })
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "소리 준비 실패 → 기본 알람음", e)
                if (player == null) playAlarmSound(null)
            }
        }
        handler.removeCallbacks(autoStop)
        handler.postDelayed(autoStop, (stopAt - now).coerceAtLeast(0))
        handler.removeCallbacks(escalate)
        handler.postDelayed(escalate, ESCALATE_MS)
        Log.i(TAG, "울림 시작: id=$alarmId $kind")

        // 소리부터 낸 다음, 울리는 중이라고 저장하고 이름을 표시한다.
        // (UNDISPATCHED: 울림 → 끔 순서 그대로 저장소에 줄을 서게 한다. 뒤바뀌면 끈 알람이 다시 울린다)
        persistScope.launch(start = CoroutineStart.UNDISPATCHED) {
            // 기상 확인으로 한 번 더 울린 것은 회차가 이미 끝났다. 또 시작하면 그 사이 내일로 다시 켜 둔 알람이 꺼진다.
            val fired = if (fromWakeCheck) {
                repository.find(alarmId)?.let { AlarmRepository.Fired(it, stale = false) }
            } else {
                repository.onFired(alarmId, kind, targetAtMillis)
            } ?: return@launch
            if (fired.stale) {
                Log.w(TAG, "이미 끈 회차의 늦은 신호 → 멈춤: id=$alarmId")
                // 다른 알람이 울리던 중이었으면 멈추지 않는다(그 알람까지 조용해지므로).
                if (previous == null) withContext(Dispatchers.Main) { stopStale(alarmId, now) }
                return@launch
            }
            val alarm = fired.alarm
            // 스마트 알람인데 일찍 못 깨웠으면 왜 정시였는지 알려 준다(일찍 깨운 건 위에서 이미 표시).
            // 일찍 울렸다가 정시에 다시 울리는 것, 다시 알림 등은 설명할 것이 없다.
            val explain = kind == RingKind.ON_TIME && !revived && !alarm.earlyRung
            val note = if (explain) smartNote(alarm, now, targetAtMillis) else ""
            if (alarm.label.isBlank() && note.isBlank()) return@launch
            val shown = RingingState.update {
                if (it.alarmId == alarmId && it.startedAtMillis == now) it.copy(label = alarm.label, smartNote = note) else it
            }
            if (shown?.alarmId == alarmId && shown.startedAtMillis == now) {
                getSystemService(NotificationManager::class.java)
                    .notify(notificationId, buildNotification(alarmId, alarm.label))
            }
        }
    }

    /**
     * 스마트 알람(기상 구간이 있는 알람)이 정시에 울렸을 때 그 이유 한 줄. 스마트 알람이 아니면 빈 글자.
     * 수면 측정 중이었으면 밤별 기록에도 보이도록 저장한다.
     */
    private suspend fun smartNote(alarm: Alarm, ringAt: Long, targetAt: Long): String {
        // 낮잠은 스마트 알람 판단 대상이 아니다.
        if (alarm.smartWindowMinutes <= 0 || alarm.isNap) return ""
        val tracking = SleepTrackingService.state.value
        if (tracking == null) {
            // 켜지 않은 것과, 켰는데 밤사이 멈춘 것을 구분한다. (잠금 해제 전이면 기록을 못 읽으니 켜지 않은 것으로)
            val interrupted = runCatching {
                SleepRepository(applicationContext).wasInterruptedSince(ringAt - INTERRUPTED_LOOKBACK_MS)
            }.getOrDefault(false)
            val outcome = if (interrupted) SmartWakeOutcome.INTERRUPTED else SmartWakeOutcome.NOT_TRACKING
            return SmartWakeReport(outcome).alarmLine
        }
        // 앞 알람을 끈 뒤 "다시 잠드는지" 지켜보는 중이면 잠 측정은 이미 끝났다(스마트 알람 판단도 안 했다).
        if (tracking.alarmOffAt != null) return ""
        return runCatching {
            val level = SettingsRepository(applicationContext).getQuickly().smartWakeSpikes
            SleepRepository(applicationContext)
                .recordOnTimeWake(tracking.sessionId, tracking.startedAt, ringAt, targetAt, alarm.smartWindowMinutes, level)
                .alarmLine
        }.onFailure { Log.w(TAG, "스마트 알람 결과 기록 실패", it) }.getOrDefault("")
    }

    /** 설정을 읽어 다시 알림 간격(화면·알림 버튼)과 소리 커지는 속도에 반영한다. */
    private suspend fun applySettings(alarmId: Long) {
        val loaded = SettingsRepository(this).getQuickly(5_000)
        settings = loaded
        val current = RingingState.update {
            if (it.alarmId == alarmId) it.copy(snoozeMinutes = loaded.snoozeMinutes) else it
        } ?: return
        if (current.alarmId != alarmId) return
        getSystemService(NotificationManager::class.java)
            .notify(notificationId, buildNotification(alarmId, current.label))
        if (loaded.rampSeconds == 0) player?.setVolume(1f, 1f)
    }

    /** 소리를 바로 멈추고, 어떻게 끝났는지 저장한 뒤 서비스를 끝낸다. */
    private fun endRinging(end: End) {
        val ringing = RingingState.current.value
        if (ringing == null) {
            finishIfIdle()
            return
        }
        silence()
        // 기상 확인으로 다시 울린 알람을 끈 것은 깨어 있다는 뜻이므로 또 확인하지 않는다.
        // 알림을 띄울 수 없으면 "일어났어요?"를 물을 수 없으니 확인하지 않는다.
        // 아침마다 딱 1번: 다시 알림 뒤에 끄더라도 이미 확인했으면 또 하지 않는다.
        if (end == End.DISMISS &&
            !ringing.fromWakeCheck &&
            settings.wakeCheck &&
            WakeCheck.canAsk(this) &&
            !WakeCheck.alreadyCheckedToday(this)
        ) {
            WakeCheck.schedule(this, ringing.alarmId, SleepTrackingService.state.value?.sessionId ?: -1)
        }
        RingingState.set(null)
        // 직접 껐으면 다시 잠들지 않는지 잠깐 더 지켜본다.
        if (end == End.DISMISS && SleepTrackingService.state.value != null) SleepTrackingService.alarmDismissed(this)

        val minutes = settings.snoozeMinutes
        saving++
        persistScope.launch(start = CoroutineStart.UNDISPATCHED) {
            var waitingOnTime = false
            runCatching {
                when (end) {
                    End.DISMISS -> repository.dismissed(ringing.alarmId.takeIf { !ringing.fromWakeCheck }, ringing.targetAtMillis)
                    End.SNOOZE -> repository.snooze(ringing.alarmId, minutes)
                    End.AUTO_STOP -> waitingOnTime = repository.autoStopped()
                }
            }.onFailure {
                Log.e(TAG, "저장 실패($end)", it)
                bookWithoutSaving(ringing, end, minutes)
            }
            Log.i(TAG, "울림 종료($end): id=${ringing.alarmId}")
            withContext(Dispatchers.Main) {
                // 저장하는 사이 다른 알람이 울리기 시작했으면 그 알람은 건드리지 않는다.
                if (RingingState.current.value?.alarmId != ringing.alarmId) {
                    AlarmScheduler.cancel(applicationContext, ringing.alarmId, Slot.GUARD)
                }
                // 아무도 안 껐으면 측정을 끝낸다. 단, 일찍 울린 것이면 정시까지는 계속 잰다.
                if (end == End.AUTO_STOP && !waitingOnTime && SleepTrackingService.state.value != null) {
                    SleepTrackingService.stop(applicationContext)
                }
                saving--
                finishIfIdle()
            }
        }
    }

    /** 저장에 실패해도(DB 오류) 다시 울려야 하는 것은 예약만이라도 건다. */
    private fun bookWithoutSaving(ringing: RingingAlarm, end: End, snoozeMinutes: Int) {
        val now = System.currentTimeMillis()
        val again = when {
            end == End.SNOOZE -> Reservation(Slot.AGAIN, now + snoozeMinutes * 60_000L, RingKind.SNOOZE, ringing.targetAtMillis)
            end == End.AUTO_STOP && ringing.targetAtMillis <= now && ringing.kind != RingKind.RETRY && !ringing.fromWakeCheck ->
                Reservation(Slot.AGAIN, now + AlarmRound.RETRY_AFTER_MS, RingKind.RETRY, ringing.targetAtMillis)
            else -> return
        }
        AlarmScheduler.schedule(applicationContext, ringing.alarmId, again)
    }

    /** 이미 끈 회차의 신호가 늦게 와서 잘못 울린 것을 멈춘다. 저장된 것은 건드리지 않는다. */
    private fun stopStale(alarmId: Long, startedAt: Long) {
        if (RingingState.current.value?.startedAtMillis != startedAt) return
        silence()
        RingingState.set(null)
        AlarmScheduler.cancel(this, alarmId, Slot.GUARD)
        finishIfIdle()
    }

    private fun silence() {
        handler.removeCallbacks(autoStop)
        handler.removeCallbacks(guardTick)
        releaseSoundAndVibration()
    }

    /** 울리는 것도 저장하는 것도 없으면 서비스를 끝낸다. */
    private fun finishIfIdle() {
        if (RingingState.current.value != null || saving > 0) return
        wakeLock?.let { if (it.isHeld) it.release() }
        wakeLock = null
        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        stopSelf(lastStartId)
    }

    override fun onDestroy() {
        silence()
        wakeLock?.let { if (it.isHeld) it.release() }
        RingingState.set(null)
        scope.cancel()
        super.onDestroy()
    }

    /**
     * 소리를 "기본"으로 둔 알람은 설정의 기본 알람 소리로 바꿔서 울린다.
     * 설정을 금방 못 읽으면(1.5초) 폰 기본 알람음 그대로 — 소리가 늦어지지 않게.
     */
    private suspend fun withDefaultSound(alarm: Alarm): Alarm {
        if (alarm.soundType != AlarmSound.DEFAULT) return alarm
        val s = SettingsRepository(this).getQuickly(SOUND_LOOKUP_TIMEOUT_MS)
        return alarm.copy(soundType = s.defaultSoundType, soundUri = s.defaultSoundUri, soundName = s.defaultSoundName)
    }

    private suspend fun startSound(alarm: Alarm?) {
        gentleSound = alarm?.soundType in GENTLE_TYPES
        when (alarm?.soundType) {
            AlarmSound.MUSIC_APP -> startMusicApp()
            AlarmSound.RINGTONE, AlarmSound.FILE -> playAlarmSound(alarm.soundUri?.let { prepareInBackground(Uri.parse(it)) })
            AlarmSound.BUILTIN ->
                playAlarmSound(AlarmSound.builtin(alarm.soundUri)?.let { createPlayer(AlarmSound.resourceUri(this, it.resId)) })
            AlarmSound.SPOTIFY -> startSpotify(alarm.soundUri)
            else -> playAlarmSound(null)
        }
    }

    /**
     * 고른 파일을 뒤에서 준비한다. 다른 앱이 가진 파일(클라우드 등)은 여는 데 한참 걸리거나 멈출 수 있는데,
     * 메인 스레드에서 기다리면 안드로이드가 "응답 없음"으로 앱을 꺼서 알람까지 사라진다.
     * [PREPARE_TIMEOUT_MS] 안에 준비되지 않으면 null(= 기본 알람음).
     */
    private suspend fun prepareInBackground(uri: Uri): MediaPlayer? {
        val preparing = persistScope.async { createPlayer(uri) }
        var handedOver = false
        try {
            val ready = withTimeoutOrNull(PREPARE_TIMEOUT_MS) { preparing.await() }
            handedOver = ready != null
            if (ready == null) Log.w(TAG, "고른 소리를 준비하지 못함 → 기본 알람음")
            return ready
        } finally {
            // 늦게 준비됐거나 그 사이 알람을 껐으면 버린다.
            if (!handedOver) persistScope.launch { preparing.await()?.release() }
        }
    }

    /**
     * 준비된 [chosen] 소리를 알람 볼륨으로 반복 재생한다.
     * null이면(기본 소리거나, 파일을 지웠거나, 재부팅 직후 잠금을 풀기 전이라 파일에 접근할 수 없는 등)
     * 기본 알람음 → 앱에 내장된 소리 순서로 대신 울린다.
     */
    private fun playAlarmSound(chosen: MediaPlayer?) {
        runCatching { ensureAudibleVolume() }.onFailure { Log.w(TAG, "알람 볼륨 확인 실패", it) }
        val defaultUri = runCatching { RingtoneManager.getActualDefaultRingtoneUri(this, RingtoneManager.TYPE_ALARM) }.getOrNull()
        val fallbackUri = Uri.parse("android.resource://$packageName/${R.raw.alarm_fallback}")
        val p = chosen
            ?: defaultUri?.let { createPlayer(it) }
            ?: createPlayer(fallbackUri)
        if (p == null) {
            Log.e(TAG, "알람음을 재생할 수 없음 — 진동만 울림")
            return
        }
        // 작게 시작해서 점점 커진다.
        volumeStep = 0
        val start = rampVolume(0)
        p.setVolume(start, start)
        // 재생하다 끊기면(파일이 사라짐 등) 조용해지지 않게 기본 알람음으로 바꾼다.
        p.setOnErrorListener { broken, what, extra ->
            Log.w(TAG, "재생 중 오류($what, $extra)")
            if (player === broken) {
                player = null
                broken.release()
                if (!recoveredFromError) {
                    recoveredFromError = true
                    playAlarmSound(null)
                }
            }
            true
        }
        p.start()
        player = p
        handler.removeCallbacks(volumeRamp)
        handler.postDelayed(volumeRamp, RAMP_INTERVAL_MS)
    }

    /**
     * 음악 앱 이어 듣기: 이어폰의 "재생" 버튼과 같은 신호를 보내 마지막으로 쓰던 음악 앱이 재생하게 한다.
     * 음악은 알람 볼륨이 아니라 미디어 볼륨으로 나오므로, 미디어 볼륨을 잠깐 올렸다가 끌 때 되돌린다.
     * [MUSIC_CHECK_MS] 뒤에도 아무 음악이 안 나오면(앱이 없음, 인터넷 끊김, 잠금 해제 전 등) 기본 알람음으로 울린다.
     */
    private fun startMusicApp() {
        beginMediaVolume(MUSIC_CHECK_MS)
        sendMediaKey(KeyEvent.KEYCODE_MEDIA_PLAY)
        Log.i(TAG, "음악 앱에 재생 신호 보냄 (미디어 볼륨 $musicVolumeBefore → 최대 $musicTarget)")
    }

    /**
     * 음악 앱·Spotify용: 미디어 볼륨을 작게 해 두고 점점 키운다.
     * [checkAfterMs] 뒤에 음악이 안 나오고 있으면 기본 알람음으로 바꾼다.
     */
    private fun beginMediaVolume(checkAfterMs: Long) {
        val audio = getSystemService(AudioManager::class.java)
        val max = audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
        val alarmRatio = audio.getStreamVolume(AudioManager.STREAM_ALARM).toFloat() /
            audio.getStreamMaxVolume(AudioManager.STREAM_ALARM).coerceAtLeast(1)
        // 알람 볼륨과 같은 비율로, 그래도 최소 절반은 되게.
        musicTarget = maxOf(Math.round(max * alarmRatio), max / 2, 1)
        musicVolumeBefore = audio.getStreamVolume(AudioManager.STREAM_MUSIC)
        volumeStep = 0
        audio.setStreamVolume(AudioManager.STREAM_MUSIC, musicVolumeAt(0), 0)
        handler.postDelayed(musicRamp, RAMP_INTERVAL_MS)
        handler.postDelayed(musicCheck, checkAfterMs)
    }

    /**
     * Spotify 플레이리스트: Spotify 앱에 붙어서 고른 플레이리스트를 섞어 재생한다.
     * 연결이 안 되거나(앱 없음, 로그인 풀림, Premium 아님 등) [SPOTIFY_CHECK_MS] 안에 음악이 안 나오면 기본 알람음.
     */
    private fun startSpotify(uri: String?) {
        if (uri == null || !SpotifyRemote.isConfigured) {
            playAlarmSound(null)
            return
        }
        beginMediaVolume(SPOTIFY_CHECK_MS)
        val token = ++spotifyToken
        // 서비스가 먼저 끝나도 연결이 엉키지 않게 앱 전체 context로 붙는다.
        SpotifyRemote.connect(applicationContext, showAuth = false) { remote, error ->
            if (token != spotifyToken || musicVolumeBefore == null) {
                // 이미 껐거나 기본 알람음으로 넘어간 뒤 늦게 연결됨 → 틀지 않고 바로 끊는다.
                remote?.let(SpotifyRemote::disconnect)
                return@connect
            }
            if (remote == null) {
                Log.w(TAG, "Spotify 연결 실패 → 기본 알람음: ${SpotifyRemote.describe(error)}")
                stopMusicApp(pause = false)
                playAlarmSound(null)
                return@connect
            }
            spotify = remote
            SpotifyRemote.play(remote, uri)
            Log.i(TAG, "Spotify 재생 요청: $uri (미디어 볼륨 $musicVolumeBefore → 최대 $musicTarget)")
        }
    }

    private fun musicVolumeAt(step: Int): Int = Math.round(musicTarget * rampVolume(step)).coerceIn(1, musicTarget)

    private val musicRamp = object : Runnable {
        override fun run() {
            if (musicVolumeBefore == null) return
            volumeStep++
            getSystemService(AudioManager::class.java)
                .setStreamVolume(AudioManager.STREAM_MUSIC, musicVolumeAt(volumeStep), 0)
            if (rampVolume(volumeStep) < 1f) handler.postDelayed(this, RAMP_INTERVAL_MS)
        }
    }

    private val musicCheck = Runnable {
        if (musicVolumeBefore == null) return@Runnable
        if (getSystemService(AudioManager::class.java).isMusicActive) {
            Log.i(TAG, "음악 재생 확인")
        } else {
            Log.w(TAG, "음악이 안 나와서 기본 알람음으로 울림")
            stopMusicApp(pause = false)
            playAlarmSound(null)
        }
    }

    /** 음악 앱 재생을 멈추고 미디어 볼륨을 원래대로. */
    private fun stopMusicApp(pause: Boolean = true) {
        handler.removeCallbacks(musicRamp)
        handler.removeCallbacks(musicCheck)
        spotifyToken++ // 아직 연결 중인 Spotify가 나중에 붙어도 틀지 않게
        val remote = spotify
        spotify = null
        // Spotify는 이 폰에서 소리가 안 나도(다른 기기로 재생 등) 항상 멈춘다.
        remote?.let(SpotifyRemote::pauseAndDisconnect)
        val before = musicVolumeBefore ?: return
        musicVolumeBefore = null
        val audio = getSystemService(AudioManager::class.java)
        if (remote == null && pause && audio.isMusicActive) sendMediaKey(KeyEvent.KEYCODE_MEDIA_PAUSE)
        audio.setStreamVolume(AudioManager.STREAM_MUSIC, before, 0)
    }

    private fun sendMediaKey(code: Int) {
        val audio = getSystemService(AudioManager::class.java)
        val t = SystemClock.uptimeMillis()
        audio.dispatchMediaKeyEvent(KeyEvent(t, t, KeyEvent.ACTION_DOWN, code, 0))
        audio.dispatchMediaKeyEvent(KeyEvent(t, t, KeyEvent.ACTION_UP, code, 0))
    }

    private fun createPlayer(uri: Uri): MediaPlayer? {
        val p = MediaPlayer()
        return try {
            p.setAudioAttributes(ALARM_AUDIO_ATTRIBUTES)
            p.setDataSource(this, uri)
            p.isLooping = true
            p.prepare()
            p
        } catch (e: Exception) {
            Log.w(TAG, "재생 준비 실패: $uri", e)
            p.release()
            null
        }
    }

    /** 알람 볼륨이 0이면 알람이 무음으로 "울리는" 사고가 나므로 최소한의 볼륨을 보장한다. */
    private fun ensureAudibleVolume() {
        val audio = getSystemService(AudioManager::class.java)
        val current = audio.getStreamVolume(AudioManager.STREAM_ALARM)
        if (current == 0) {
            val target = (audio.getStreamMaxVolume(AudioManager.STREAM_ALARM) / 2).coerceAtLeast(1)
            audio.setStreamVolume(AudioManager.STREAM_ALARM, target, 0)
            Log.w(TAG, "알람 볼륨이 0이라 $target 으로 올림")
        }
    }

    private fun startVibration(strong: Boolean = false) {
        val v = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            getSystemService(VibratorManager::class.java).defaultVibrator
        } else {
            @Suppress("DEPRECATION")
            getSystemService(Vibrator::class.java)
        }
        if (!v.hasVibrator()) return
        val effect = if (strong) {
            if (v.hasAmplitudeControl()) {
                VibrationEffect.createWaveform(STRONG_VIBRATION_PATTERN, STRONG_VIBRATION_AMPLITUDES, 0)
            } else {
                VibrationEffect.createWaveform(STRONG_VIBRATION_PATTERN, 0)
            }
        } else {
            VibrationEffect.createWaveform(VIBRATION_PATTERN, 0)
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            v.vibrate(effect, VibrationAttributes.createForUsage(VibrationAttributes.USAGE_ALARM))
        } else {
            @Suppress("DEPRECATION")
            v.vibrate(effect, ALARM_AUDIO_ATTRIBUTES)
        }
        vibrator = v
    }

    private fun releaseSoundAndVibration() {
        handler.removeCallbacks(escalate)
        alarmVolumeBefore?.let {
            getSystemService(AudioManager::class.java).setStreamVolume(AudioManager.STREAM_ALARM, it, 0)
        }
        alarmVolumeBefore = null
        gentleSound = false
        recoveredFromError = false
        soundJob?.cancel()
        soundJob = null
        stopMusicApp()
        handler.removeCallbacks(volumeRamp)
        player?.let {
            try {
                it.stop()
            } catch (_: IllegalStateException) {
            }
            it.release()
        }
        player = null
        vibrator?.cancel()
        vibrator = null
    }

    private fun acquireWakeLock(ringMs: Long) {
        // 앞 알람이 울리는 중에 다음 알람이 울리면 시간을 새로 잰다(예전 것 그대로면 울리는 도중에 풀린다).
        val previous = wakeLock
        wakeLock = getSystemService(PowerManager::class.java)
            .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "SmartAlarm:ringing")
            .apply { acquire(ringMs.coerceAtLeast(0) + 60_000) }
        previous?.let { if (it.isHeld) it.release() }
    }

    private fun buildNotification(alarmId: Long, label: String): Notification {
        val fullScreen = PendingIntent.getActivity(
            this,
            0,
            Intent(this, AlarmActivity::class.java)
                .putExtra(EXTRA_ALARM_ID, alarmId)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_NO_USER_ACTION),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_alarm)
            .setContentTitle(label.ifBlank { getString(R.string.alarm_notification_title) })
            .setContentText(notificationText())
            .setCategory(NotificationCompat.CATEGORY_ALARM)
            .setPriority(NotificationCompat.PRIORITY_MAX)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setOngoing(true)
            .setFullScreenIntent(fullScreen, true)
            .setContentIntent(fullScreen)
            .addAction(0, getString(R.string.snooze_minutes, settings.snoozeMinutes), serviceIntent(ACTION_SNOOZE, 2))
            .addAction(0, getString(R.string.dismiss), serviceIntent(ACTION_DISMISS, 1))
            .build()
    }

    /** 알림 둘째 줄: 스마트 알람이 일찍 깨웠거나 정시에 울린 이유가 있으면 그것을 보여 준다. */
    private fun notificationText(): String {
        val ringing = RingingState.current.value
        return when {
            ringing == null || ringing.fromWakeCheck -> getString(R.string.alarm_notification_text)
            ringing.earlyMinutes > 0 -> SmartWakeReport(SmartWakeOutcome.EARLY, ringing.earlyMinutes).alarmLine
            ringing.smartNote.isNotBlank() -> ringing.smartNote
            else -> getString(R.string.alarm_notification_text)
        }
    }

    private fun serviceIntent(action: String, requestCode: Int): PendingIntent =
        PendingIntent.getService(
            this,
            requestCode,
            Intent(this, AlarmRingingService::class.java).setAction(action),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

    companion object {
        private const val TAG = "AlarmRingingService"
        private const val CHANNEL_ID = "alarm_ringing"
        /** 두 번호를 번갈아 쓴다([startRinging] 참고). */
        private val NOTIFICATION_IDS = listOf(1001, 1002)
        private const val ACTION_START = "com.smartalarm.app.action.START_RINGING"
        private const val ACTION_DISMISS = "com.smartalarm.app.action.DISMISS"
        private const val ACTION_SNOOZE = "com.smartalarm.app.action.SNOOZE"
        const val EXTRA_ALARM_ID = "alarm_id"
        private const val EXTRA_TARGET_AT = "target_at"
        private const val EXTRA_KIND = "kind"
        private const val EXTRA_STOP_AT = "stop_at"
        private const val EXTRA_REVIVED = "revived"


        /** 저장·설정 읽기에서 예상 못 한 오류가 나도 앱이 죽어 알람이 끊기지 않게, 기록만 남긴다. */
        private val keepRinging = CoroutineExceptionHandler { _, e -> Log.e(TAG, "울리는 중 오류(알람은 계속 울림)", e) }

        /** 서비스가 끝나도 마저 해야 하는 저장(회차 끝내기, 다시 알림). */
        private val persistScope = CoroutineScope(SupervisorJob() + Dispatchers.IO + keepRinging)

        /** 알람 소리 설정을 읽는 데 이보다 오래 걸리면 기본 알람음으로 울린다. */
        private const val SOUND_LOOKUP_TIMEOUT_MS = 1_500L

        /** 고른 음악 파일을 여는 데 이보다 오래 걸리면 기본 알람음으로. (그동안 진동은 울린다) */
        private const val PREPARE_TIMEOUT_MS = 4_000L

        /** 끝나지 않은 측정 기록이 이 시간 안에 시작됐으면 "밤사이 멈춘 측정"으로 본다. */
        private const val INTERRUPTED_LOOKBACK_MS = 14 * 60 * 60_000L

        /** 음악 앱에 재생 신호를 보낸 뒤 이 시간 안에 음악이 안 나오면 기본 알람음으로. */
        private const val MUSIC_CHECK_MS = 10_000L

        /** Spotify는 앱을 깨우고 연결하는 데 시간이 더 걸려서 조금 더 기다린다. */
        private const val SPOTIFY_CHECK_MS = 15_000L

        /** 예비 예약([AlarmRound.GUARD_MS] = 1분 뒤)을 이 간격으로 새로 미룬다. */
        private const val GUARD_TICK_MS = 30_000L

        /** 점점 커지는 소리: 15%에서 시작해 약 40초 동안 최대까지. */
        private const val RAMP_INTERVAL_MS = 2_000L
        private const val RAMP_START = 0.15f

        private val VIBRATION_PATTERN = longArrayOf(0, 800, 600)
        private val STRONG_VIBRATION_PATTERN = longArrayOf(0, 1_000, 250)
        private val STRONG_VIBRATION_AMPLITUDES = intArrayOf(0, 255, 0)

        /** 이 시간 동안 안 끄면 더 세게 울린다. */
        private const val ESCALATE_MS = 120_000L
        /** 더 세게 울릴 때 알람 볼륨을 적어도 최대의 이만큼으로(끄면 원래대로). */
        private const val ESCALATE_VOLUME_RATIO = 0.8f
        private val GENTLE_TYPES = setOf(AlarmSound.BUILTIN, AlarmSound.SPOTIFY, AlarmSound.MUSIC_APP, AlarmSound.FILE)
        private val ALARM_AUDIO_ATTRIBUTES: AudioAttributes = AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_ALARM)
            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
            .build()

        /**
         * @param targetAtMillis 이 회차의 정한 시각.
         * @param stopAtMillis 아무도 끄지 않으면 멈출 시각.
         */
        fun start(
            context: Context,
            alarmId: Long,
            targetAtMillis: Long,
            kind: RingKind,
            stopAtMillis: Long = System.currentTimeMillis() + AlarmRound.RING_MS,
            revived: Boolean = false,
        ) {
            val intent = Intent(context, AlarmRingingService::class.java)
                .setAction(ACTION_START)
                .putExtra(EXTRA_ALARM_ID, alarmId)
                .putExtra(EXTRA_TARGET_AT, targetAtMillis)
                .putExtra(EXTRA_KIND, kind.name)
                .putExtra(EXTRA_STOP_AT, stopAtMillis)
                .putExtra(EXTRA_REVIVED, revived)
            ContextCompat.startForegroundService(context, intent)
        }

        fun dismiss(context: Context) {
            context.startService(
                Intent(context, AlarmRingingService::class.java).setAction(ACTION_DISMISS),
            )
        }

        fun snooze(context: Context) {
            context.startService(
                Intent(context, AlarmRingingService::class.java).setAction(ACTION_SNOOZE),
            )
        }

        fun ensureChannel(context: Context) {
            val manager = context.getSystemService(NotificationManager::class.java)
            if (manager.getNotificationChannel(CHANNEL_ID) != null) return
            val channel = NotificationChannel(
                CHANNEL_ID,
                context.getString(R.string.alarm_channel_name),
                NotificationManager.IMPORTANCE_HIGH,
            ).apply {
                // 소리·진동은 서비스가 직접 내므로 알림 자체는 조용히.
                setSound(null, null)
                enableVibration(false)
                lockscreenVisibility = Notification.VISIBILITY_PUBLIC
            }
            manager.createNotificationChannel(channel)
        }
    }
}
