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
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/**
 * 알람이 울리는 동안 실행되는 포그라운드 서비스.
 * 소리·진동을 내고, 잠금화면 위로 알람 화면(AlarmActivity)을 띄우는 알림을 올린다.
 */
class AlarmRingingService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private lateinit var repository: AlarmRepository

    private var player: MediaPlayer? = null
    private var vibrator: Vibrator? = null
    private var wakeLock: PowerManager.WakeLock? = null
    private var volumeStep = 0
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
        Log.w(TAG, "${AUTO_STOP_MS / 60_000}분 동안 끄지 않아 자동으로 멈춤")
        stopRinging(endSleepTracking = true)
    }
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
        when (intent?.action) {
            ACTION_START -> startRinging(
                intent.getLongExtra(EXTRA_ALARM_ID, -1L),
                intent.getLongExtra(EXTRA_TARGET_AT, System.currentTimeMillis()),
                intent.getBooleanExtra(EXTRA_FROM_WAKE_CHECK, false),
            )
            ACTION_SNOOZE -> snooze()
            // 사용자가 "끄기"를 누르면 그날 밤 측정은 마무리하고, 다시 잠들지 않는지 잠깐 더 지켜본다.
            ACTION_DISMISS -> stopRinging(endSleepTracking = true, checkAwake = true)
            else -> stopRinging()
        }
        // 시스템이 서비스를 죽였다가 다시 살릴 때 알람이 엉뚱하게 다시 울리지 않도록.
        return START_NOT_STICKY
    }

    private fun startRinging(alarmId: Long, targetAtMillis: Long, fromWakeCheck: Boolean) {
        // 이미 울리는 중이면 이전 소리를 정리하고 새 알람으로 바꾼다.
        releaseSoundAndVibration()
        // 기상 확인을 기다리던 중이면 지금 울리는 것으로 충분하다.
        WakeCheck.cancel(this)

        // 소리는 기본값으로 바로 울리고, 설정은 읽히는 대로 반영한다(설정 때문에 알람이 늦어지지 않게).
        settings = AppSettings()

        val now = System.currentTimeMillis()
        // 스마트 알람이 일찍 깨운 경우 몇 분 일찍인지(반올림, 1분 미만은 정시로 본다).
        val earlyMinutes = Math.round((targetAtMillis - now) / 60_000.0).toInt().coerceAtLeast(0)
        RingingState.set(
            RingingAlarm(
                alarmId,
                now,
                earlyMinutes = earlyMinutes,
                snoozeMinutes = settings.snoozeMinutes,
                fromWakeCheck = fromWakeCheck,
            ),
        )
        scope.launch { applySettings(alarmId) }
        ensureChannel(this)
        ServiceCompat.startForeground(
            this,
            NOTIFICATION_ID,
            buildNotification(alarmId, label = ""),
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK
            } else {
                0
            },
        )
        acquireWakeLock()
        startVibration()
        // 알람마다 고른 소리를 DB에서 읽는다. 보통 수십 ms면 되지만, 혹시 막히면 1.5초 뒤 기본 알람음으로.
        soundJob = scope.launch {
            val alarm = withTimeoutOrNull(SOUND_LOOKUP_TIMEOUT_MS) {
                withContext(Dispatchers.IO) { AppDatabase.get(this@AlarmRingingService).alarmDao().get(alarmId) }
            }
            if (RingingState.current.value?.startedAtMillis != now) return@launch
            startSound(alarm?.let { withDefaultSound(it) })
        }
        handler.removeCallbacks(autoStop)
        handler.postDelayed(autoStop, AUTO_STOP_MS)
        handler.removeCallbacks(escalate)
        handler.postDelayed(escalate, ESCALATE_MS)
        Log.i(TAG, "울림 시작: id=$alarmId")

        // 소리부터 낸 다음, 다음 회차 예약과 이름 표시를 처리한다.
        persistScope.launch {
            val alarm = repository.onFired(alarmId, targetAtMillis) ?: return@launch
            // 스마트 알람인데 일찍 못 깨웠으면 왜 정시였는지 알려 준다(일찍 깨운 건 위에서 이미 표시).
            val note = if (fromWakeCheck || earlyMinutes > 0) "" else smartNote(alarm, now, targetAtMillis)
            if (alarm.label.isBlank() && note.isBlank()) return@launch
            val shown = RingingState.update {
                if (it.alarmId == alarmId && it.startedAtMillis == now) it.copy(label = alarm.label, smartNote = note) else it
            }
            if (shown?.alarmId == alarmId && shown.startedAtMillis == now) {
                getSystemService(NotificationManager::class.java)
                    .notify(NOTIFICATION_ID, buildNotification(alarmId, alarm.label))
            }
        }
    }

    /**
     * 스마트 알람(기상 구간이 있는 알람)이 정시에 울렸을 때 그 이유 한 줄. 스마트 알람이 아니면 빈 글자.
     * 수면 측정 중이었으면 밤별 기록에도 보이도록 저장한다.
     */
    private suspend fun smartNote(alarm: Alarm, ringAt: Long, targetAt: Long): String {
        // 다시 알림으로 울린 것과 낮잠은 스마트 알람 판단 대상이 아니다.
        if (alarm.smartWindowMinutes <= 0 || alarm.snoozedUntil != null || alarm.isNap) return ""
        val tracking = SleepTrackingService.state.value
            ?: return SmartWakeReport(SmartWakeOutcome.NOT_TRACKING).alarmLine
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
            .notify(NOTIFICATION_ID, buildNotification(alarmId, current.label))
        if (loaded.rampSeconds == 0) player?.setVolume(1f, 1f)
    }

    private fun snooze() {
        val ringing = RingingState.current.value
        if (ringing == null) {
            stopRinging()
            return
        }
        // 소리는 바로 끄고, 저장이 끝난 뒤 서비스를 종료한다.
        releaseSoundAndVibration()
        val minutes = settings.snoozeMinutes
        persistScope.launch {
            repository.snooze(ringing.alarmId, minutes)
            Log.i(TAG, "다시 알림: ${minutes}분 뒤 id=${ringing.alarmId}")
            // 저장하는 사이 다른 알람이 울리기 시작했으면 그 알람은 끄지 않는다.
            launch(Dispatchers.Main) {
                if (RingingState.current.value?.startedAtMillis == ringing.startedAtMillis) stopRinging()
            }
        }
    }

    /** @param checkAwake 사용자가 직접 끈 경우: 다시 잠들지 않았는지 잠시 뒤 확인한다. */
    private fun stopRinging(endSleepTracking: Boolean = false, checkAwake: Boolean = false) {
        handler.removeCallbacks(autoStop)
        releaseSoundAndVibration()
        wakeLock?.let { if (it.isHeld) it.release() }
        wakeLock = null
        val ringing = RingingState.current.value
        val wasRinging = ringing != null
        // 기상 확인으로 다시 울린 알람을 끈 것은 깨어 있다는 뜻이므로 또 확인하지 않는다.
        // 알림을 띄울 수 없으면 "일어났어요?"를 물을 수 없으니 확인하지 않는다.
        // 아침마다 딱 1번: 다시 알림 뒤에 끄더라도 이미 확인했으면 또 하지 않는다.
        if (checkAwake &&
            ringing != null &&
            !ringing.fromWakeCheck &&
            settings.wakeCheck &&
            WakeCheck.canAsk(this) &&
            !WakeCheck.alreadyCheckedToday(this)
        ) {
            WakeCheck.schedule(this, ringing.alarmId, SleepTrackingService.state.value?.sessionId ?: -1)
        }
        RingingState.set(null)
        if (endSleepTracking && wasRinging && SleepTrackingService.state.value != null) {
            // 직접 "끄기"를 눌렀으면 다시 잠들지 않는지 잠깐 더 지켜보고, 아무도 안 꺼서 자동으로 멈췄으면 그냥 끝낸다.
            if (checkAwake) SleepTrackingService.alarmDismissed(this) else SleepTrackingService.stop(this)
        }
        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        stopSelf()
        Log.i(TAG, "울림 종료")
    }

    override fun onDestroy() {
        handler.removeCallbacks(autoStop)
        releaseSoundAndVibration()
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

    private fun startSound(alarm: Alarm?) {
        gentleSound = alarm?.soundType in GENTLE_TYPES
        when (alarm?.soundType) {
            AlarmSound.MUSIC_APP -> startMusicApp()
            AlarmSound.RINGTONE, AlarmSound.FILE -> playAlarmSound(alarm.soundUri?.let(Uri::parse))
            AlarmSound.BUILTIN -> playAlarmSound(AlarmSound.builtin(alarm.soundUri)?.let { AlarmSound.resourceUri(this, it.resId) })
            AlarmSound.SPOTIFY -> startSpotify(alarm.soundUri)
            else -> playAlarmSound(null)
        }
    }

    /**
     * [chosen] 소리를 알람 볼륨으로 반복 재생한다.
     * 못 읽으면(파일을 지웠거나, 재부팅 직후 잠금을 풀기 전이라 파일에 접근할 수 없는 등)
     * 기본 알람음 → 앱에 내장된 소리 순서로 대신 울린다.
     */
    private fun playAlarmSound(chosen: Uri?) {
        ensureAudibleVolume()
        val defaultUri = RingtoneManager.getActualDefaultRingtoneUri(this, RingtoneManager.TYPE_ALARM)
        val fallbackUri = Uri.parse("android.resource://$packageName/${R.raw.alarm_fallback}")
        val p = chosen?.let { createPlayer(it) }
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

    private fun acquireWakeLock() {
        if (wakeLock?.isHeld == true) return
        wakeLock = getSystemService(PowerManager::class.java)
            .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "SmartAlarm:ringing")
            .apply { acquire(AUTO_STOP_MS + 60_000) }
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
        private const val NOTIFICATION_ID = 1001
        private const val ACTION_START = "com.smartalarm.app.action.START_RINGING"
        private const val ACTION_DISMISS = "com.smartalarm.app.action.DISMISS"
        private const val ACTION_SNOOZE = "com.smartalarm.app.action.SNOOZE"
        const val EXTRA_ALARM_ID = "alarm_id"
        private const val EXTRA_TARGET_AT = "target_at"
        private const val EXTRA_FROM_WAKE_CHECK = "from_wake_check"


        /** 서비스가 끝나도 마저 해야 하는 저장(다음 회차 예약, 다시 알림). */
        private val persistScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

        /** 알람 소리 설정을 읽는 데 이보다 오래 걸리면 기본 알람음으로 울린다. */
        private const val SOUND_LOOKUP_TIMEOUT_MS = 1_500L

        /** 음악 앱에 재생 신호를 보낸 뒤 이 시간 안에 음악이 안 나오면 기본 알람음으로. */
        private const val MUSIC_CHECK_MS = 10_000L

        /** Spotify는 앱을 깨우고 연결하는 데 시간이 더 걸려서 조금 더 기다린다. */
        private const val SPOTIFY_CHECK_MS = 15_000L

        /** 아무도 끄지 않으면 이 시간 뒤 자동으로 멈춘다. */
        private const val AUTO_STOP_MS = 10 * 60_000L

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

        fun start(context: Context, alarmId: Long, targetAtMillis: Long, fromWakeCheck: Boolean = false) {
            val intent = Intent(context, AlarmRingingService::class.java)
                .setAction(ACTION_START)
                .putExtra(EXTRA_ALARM_ID, alarmId)
                .putExtra(EXTRA_TARGET_AT, targetAtMillis)
                .putExtra(EXTRA_FROM_WAKE_CHECK, fromWakeCheck)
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
