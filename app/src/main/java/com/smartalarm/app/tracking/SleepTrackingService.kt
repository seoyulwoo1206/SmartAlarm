package com.smartalarm.app.tracking

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ServiceInfo
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import android.os.Looper
import android.os.IBinder
import android.os.PowerManager
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import com.smartalarm.app.MainActivity
import com.smartalarm.app.R
import com.smartalarm.app.data.AlarmRepository
import com.smartalarm.app.data.SettingsRepository
import com.smartalarm.app.data.SleepRepository
import com.smartalarm.app.sleep.Epoch
import com.smartalarm.app.sleep.EpochAccumulator
import com.smartalarm.app.sleep.MovementFilter
import com.smartalarm.app.sleep.NightEpoch
import com.smartalarm.app.sleep.SmartWake
import com.smartalarm.app.widget.SleepWidget
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/** 지금 측정 중인 세션. null이면 측정 중이 아님. */
data class TrackingInfo(val sessionId: Long, val startedAt: Long)

/**
 * 밤새 가속도 센서로 뒤척임을 기록하는 포그라운드 서비스.
 * 마이크는 쓰지 않는다(룸메이트 소리 간섭 방지).
 */
class SleepTrackingService : Service(), SensorEventListener {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val writeLock = Mutex()
    private lateinit var repository: SleepRepository
    private lateinit var alarms: AlarmRepository
    private lateinit var sensorManager: SensorManager

    /** 스마트 알람 판단용 최근 5분의 30초 칸들(칸 시작 시각, 뒤척임 수). 시각을 같이 둬서 오래된 칸은 버린다. */
    private val recentSpikes = ArrayDeque<Pair<Long, Int>>()

    /** 시작 요청이 겹쳐도(두 번 누름, 위젯+알림) 한 번만 시작하도록 메인 스레드에서 바로 세우는 표시. */
    private var started = false
    private var trackingStartedAt = 0L
    private val mainHandler = Handler(Looper.getMainLooper())

    /** 끄는 걸 잊어도(알람을 안 끄고 나감 등) [MAX_TRACKING_MS] 뒤에는 측정을 끝낸다. */
    private val maxStop = Runnable {
        Log.w(TAG, "측정이 너무 길어 자동 종료")
        stopTracking()
    }

    /** 주변 진동 크기를 재는 데 쓰는 최근 1시간의 칸들. */
    private val recentEpochs = ArrayDeque<NightEpoch>()

    /**
     * 화면 사용 감지: 잠금을 풀었거나 화면이 20초 넘게 켜져 있으면 그 칸을 "폰 쓰는 중(깨어 있음)"으로 표시.
     * 알림 때문에 화면이 잠깐 켜진 건 세지 않는다.
     */
    private var interactiveTicks = 0
    private val screenReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            if (intent.action == Intent.ACTION_USER_PRESENT) accumulator.markScreenOn()
        }
    }
    private val screenPoll = object : Runnable {
        override fun run() {
            val interactive = getSystemService(PowerManager::class.java).isInteractive
            interactiveTicks = if (interactive) interactiveTicks + 1 else 0
            if (interactiveTicks >= 2) accumulator.markScreenOn()
            mainHandler.postDelayed(this, SCREEN_POLL_MS)
        }
    }

    /** 이미 일찍 깨운 기상 시각(같은 알람을 두 번 앞당기지 않게). */
    private val wokenTargets = mutableSetOf<Long>()
    private val smartLock = Mutex()
    private var sensorThread: HandlerThread? = null
    private var wakeLock: PowerManager.WakeLock? = null
    /** 측정 시작 때 설정의 뒤척임 기준으로 새로 만든다. */
    @Volatile
    private var accumulator = EpochAccumulator()
    private var smartWakeLevel = SmartWake.LEVEL_NORMAL
    private var sessionId = -1L

    override fun onCreate() {
        super.onCreate()
        repository = SleepRepository(this)
        alarms = AlarmRepository(this)
        sensorManager = getSystemService(SensorManager::class.java)
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_START -> startTracking()
            else -> stopTracking()
        }
        return START_NOT_STICKY
    }

    private fun startTracking() {
        if (started || _state.value != null) return
        started = true
        trackingStartedAt = System.currentTimeMillis()
        ensureChannel()
        ServiceCompat.startForeground(
            this,
            NOTIFICATION_ID,
            buildNotification(),
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                ServiceInfo.FOREGROUND_SERVICE_TYPE_HEALTH
            } else {
                0
            },
        )
        val accelerometer = sensorManager.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)
        if (accelerometer == null) {
            Log.e(TAG, "가속도 센서 없음")
            stopTracking()
            return
        }
        ContextCompat.registerReceiver(
            this,
            screenReceiver,
            IntentFilter(Intent.ACTION_USER_PRESENT),
            ContextCompat.RECEIVER_NOT_EXPORTED,
        )
        mainHandler.removeCallbacks(screenPoll)
        mainHandler.postDelayed(screenPoll, SCREEN_POLL_MS)
        // 화면이 꺼져도 센서 값을 계속 받도록 CPU를 깨워 둔다.
        wakeLock?.let { if (it.isHeld) it.release() }
        mainHandler.removeCallbacks(maxStop)
        mainHandler.postDelayed(maxStop, MAX_TRACKING_MS)
        wakeLock = getSystemService(PowerManager::class.java)
            .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "SmartAlarm:sleepTracking")
            .apply { acquire(MAX_TRACKING_MS) }

        scope.launch {
            val settings = SettingsRepository(this@SleepTrackingService).getQuickly()
            accumulator = EpochAccumulator(spikeThreshold = settings.spikeThreshold)
            smartWakeLevel = settings.smartWakeSpikes
            sessionId = repository.startSession(accumulator.spikeThreshold)
            _state.value = TrackingInfo(sessionId, System.currentTimeMillis())
            SleepWidget.refresh(this@SleepTrackingService)
            SleepReminder.dismiss(this@SleepTrackingService)
            val thread = HandlerThread("SleepSensor").also { it.start() }
            sensorThread = thread
            sensorManager.registerListener(
                this@SleepTrackingService,
                accelerometer,
                SAMPLING_PERIOD_US,
                Handler(thread.looper),
            )
            Log.i(TAG, "측정 시작: session=$sessionId")
        }
    }

    override fun onSensorChanged(event: SensorEvent) {
        val epoch = accumulator.add(System.currentTimeMillis(), event.values[0], event.values[1], event.values[2])
        if (epoch != null) save(epoch)
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit

    private fun save(epoch: Epoch) {
        val id = sessionId
        if (id < 0) return
        scope.launch {
            writeLock.withLock {
                repository.addEpoch(id, epoch)
                // 스마트 알람은 주변 진동(기울기 없는 흔들림)을 뺀 내 움직임만 본다.
                val night = NightEpoch(epoch.start, epoch.spikeCount, epoch.tiltDeg, epoch.screenOn)
                recentEpochs.addLast(night)
                while (recentEpochs.size > AMBIENT_EPOCHS) recentEpochs.removeFirst()
                val own = if (MovementFilter.isUsingPhone(night)) {
                    SmartWake.BIG_SPIKES // 폰을 쓰는 중 = 이미 깨어 있음
                } else {
                    MovementFilter.own(night, MovementFilter.ambientLevel(recentEpochs))
                }
                recentSpikes.addLast(epoch.start to own)
                while (recentSpikes.size > SmartWake.RECENT_EPOCHS) recentSpikes.removeFirst()
            }
            checkSmartWake()
        }
    }

    /** 스마트 알람 구간 안에서 얕은 잠으로 보이면 그 알람을 지금 울린다. */
    private suspend fun checkSmartWake() = smartLock.withLock {
        val now = System.currentTimeMillis()
        // 센서가 한동안 멈췄다 돌아오면 몇 시간 전 칸이 섞일 수 있다. 최근 칸만 쓴다.
        val (latestStart, spikes) = writeLock.withLock {
            recentSpikes.lastOrNull()?.first to
                recentSpikes.filter { (start, _) -> now - start <= SmartWake.RECENT_MAX_AGE_MS }.map { it.second }
        }
        // 가장 최근 칸이 오래됐으면 센서가 멈췄던 것 → 판단하지 않는다(정시 알람은 그대로 울린다).
        if (latestStart == null || now - latestStart > SmartWake.LATEST_MAX_AGE_MS) return@withLock
        val trackedMinutes = ((now - trackingStartedAt) / 60_000).toInt()
        // 여러 알람이 구간 안이면 가장 이른 것 하나만 깨운다(나머지는 원래 시각에 울리게).
        for ((alarm, target) in alarms.smartTargets().sortedBy { it.second }) {
            if (target in wokenTargets) continue
            if (SmartWake.shouldWake(spikes, now, target, alarm.smartWindowMinutes, smartWakeLevel, trackedMinutes)) {
                wokenTargets += target
                alarms.wakeEarly(alarm, target)
                // 튜닝 근거: 왜 이때 깨웠는지 남긴다(기록 내보내기에 들어감).
                runCatching {
                    repository.addWakeEvent(sessionId, now, target, alarm.smartWindowMinutes, smartWakeLevel, spikes)
                }.onFailure { Log.w(TAG, "스마트 알람 기록 실패", it) }
                Log.i(TAG, "얕은 잠으로 보고 일찍 깨움: ${(target - now) / 60_000}분 전, 최근 뒤척임=$spikes")
                break
            }
        }
    }

    private fun stopTracking() {
        mainHandler.removeCallbacks(maxStop)
        stopScreenWatch()
        sensorManager.unregisterListener(this)
        val thread = sensorThread
        sensorThread = null
        val id = sessionId
        val last = accumulator.flush()
        scope.launch {
            writeLock.withLock {
                if (id >= 0) {
                    if (last != null) repository.addEpoch(id, last)
                    repository.endSession(id)
                    Log.i(TAG, "측정 종료: session=$id")
                    // 밤이 하나 늘었으니 내 수면 주기 추정을 새로 한다(실패해도 측정 종료에는 영향 없게).
                    runCatching { repository.refreshPersonalCycle(SettingsRepository(this@SleepTrackingService)) }
                        .onSuccess { Log.i(TAG, "수면 주기 추정: $it") }
                        .onFailure { Log.w(TAG, "수면 주기 추정 실패", it) }
                }
            }
            thread?.quitSafely()
            wakeLock?.let { if (it.isHeld) it.release() }
            wakeLock = null
            sessionId = -1L
            started = false
            _state.value = null
            SleepWidget.refresh(this@SleepTrackingService)
            ServiceCompat.stopForeground(this@SleepTrackingService, ServiceCompat.STOP_FOREGROUND_REMOVE)
            stopSelf()
        }
    }

    private fun stopScreenWatch() {
        mainHandler.removeCallbacks(screenPoll)
        runCatching { unregisterReceiver(screenReceiver) } // 등록 전이면 무시
    }

    override fun onDestroy() {
        mainHandler.removeCallbacks(maxStop)
        stopScreenWatch()
        sensorManager.unregisterListener(this)
        sensorThread?.quitSafely()
        wakeLock?.let { if (it.isHeld) it.release() }
        _state.value = null
        SleepWidget.refresh(this)
        scope.cancel()
        super.onDestroy()
    }

    private fun buildNotification(): Notification {
        val open = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val stop = PendingIntent.getService(
            this,
            1,
            Intent(this, SleepTrackingService::class.java).setAction(ACTION_STOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_alarm)
            .setContentTitle("수면 측정 중")
            .setContentText("폰을 베개 옆 매트리스 위에 두세요. 충전기를 꽂아 두면 좋아요.")
            .setOngoing(true)
            .setSilent(true)
            .setContentIntent(open)
            .addAction(0, "측정 끝내기", stop)
            .build()
    }

    private fun ensureChannel() {
        val manager = getSystemService(NotificationManager::class.java)
        if (manager.getNotificationChannel(CHANNEL_ID) != null) return
        manager.createNotificationChannel(
            NotificationChannel(CHANNEL_ID, "수면 측정", NotificationManager.IMPORTANCE_LOW),
        )
    }

    companion object {
        private const val TAG = "SleepTracking"
        private const val CHANNEL_ID = "sleep_tracking"
        private const val NOTIFICATION_ID = 2001
        private const val ACTION_START = "com.smartalarm.app.action.START_TRACKING"
        private const val ACTION_STOP = "com.smartalarm.app.action.STOP_TRACKING"

        /** 약 20번/초. 뒤척임을 잡기에 충분하고 배터리 부담이 적다. */
        private const val SAMPLING_PERIOD_US = 50_000

        /** 끄는 걸 잊어도 이 시간 뒤에는 CPU 깨우기를 놓는다. */
        private const val MAX_TRACKING_MS = 14 * 60 * 60_000L

        /** 주변 진동 크기를 잴 때 보는 최근 칸 수(1시간). */
        private const val AMBIENT_EPOCHS = 120
        private const val SCREEN_POLL_MS = 10_000L

        private val _state = MutableStateFlow<TrackingInfo?>(null)
        val state: StateFlow<TrackingInfo?> = _state.asStateFlow()

        fun start(context: Context) {
            ContextCompat.startForegroundService(
                context,
                Intent(context, SleepTrackingService::class.java).setAction(ACTION_START),
            )
        }

        fun stop(context: Context) {
            context.startService(Intent(context, SleepTrackingService::class.java).setAction(ACTION_STOP))
        }
    }
}
