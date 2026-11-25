package com.smartalarm.app.data

import android.content.Context
import android.util.Log
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStoreFile
import com.smartalarm.app.alarm.AlarmSound
import com.smartalarm.app.sleep.EpochAccumulator
import com.smartalarm.app.sleep.SleepCycle
import com.smartalarm.app.sleep.SmartWake
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withTimeoutOrNull

/** 사용자가 조절하는 값들. 기본값은 처음 정한 값이고, 실제 침대에서 써 보며 맞춘다. */
data class AppSettings(
    /** 뒤척임으로 셀 최소 흔들림(m/s²). 클수록 둔감 = 옆 침대 진동을 더 많이 무시. */
    val spikeThreshold: Float = EpochAccumulator.DEFAULT_SPIKE_THRESHOLD,
    /** 스마트 알람: 최근 1분 뒤척임이 이 이상이면 얕은 잠으로 본다. */
    val smartWakeSpikes: Int = SmartWake.LIGHT_SLEEP_SPIKES,
    val snoozeMinutes: Int = 5,
    /** 소리가 최대까지 커지는 데 걸리는 시간(초). 0이면 바로 최대. */
    val rampSeconds: Int = 30,
    val fallAsleepMinutes: Int = SleepCycle.FALL_ASLEEP_MINUTES,
    /** 자기 전(충전기를 꽂을 때 / 추천 취침 시각)에 "측정 시작할까요?" 알림. */
    val sleepReminder: Boolean = true,
    /** 알람을 끈 뒤 "일어났어요?" 확인, 답이 없으면 다시 울림. */
    val wakeCheck: Boolean = false,
    /** 기상 시각 추천에 90분 대신 측정으로 추정한 내 수면 주기를 쓸지. */
    val usePersonalCycle: Boolean = false,
    /**
     * 측정 기록으로 추정한 내 수면 주기(분), 아직 없으면 0.
     * 사용자가 고르는 값이 아니라 앱이 계산해 저장한다([SettingsRepository.setPersonalCycle]).
     */
    val personalCycleMinutes: Int = 0,
    /** 하루 한 번 GitHub에서 새 버전을 확인해 알림(update/UpdateChecker). 끄면 인터넷 요청도 안 한다. */
    val updateNotice: Boolean = true,
    /**
     * 기본 알람 소리(2026-11-25 사용자 요청). 소리를 "기본"으로 둔 알람([AlarmSound.DEFAULT])은 울릴 때 이 소리를 쓴다.
     * 종류·주소·이름은 알람의 soundType/soundUri/soundName과 같은 뜻. 처음엔 폰 기본 알람음.
     * [SettingsRepository.setDefaultSound]로만 바꾼다("처음 값으로 되돌리기"로 지워지지 않게).
     */
    val defaultSoundType: Int = AlarmSound.DEFAULT,
    val defaultSoundUri: String? = null,
    val defaultSoundName: String? = null,
) {
    /** 기상 시각 계산에 실제로 쓸 주기(분). */
    val cycleMinutes: Int
        get() = if (usePersonalCycle && personalCycleMinutes > 0) personalCycleMinutes else SleepCycle.CYCLE_MINUTES
}

/**
 * 설정 저장(DataStore). 알람이 재부팅 직후 잠금 상태에서도 읽을 수 있도록 기기 보호 저장소에 둔다.
 * 읽기에 실패하면 기본값을 쓴다 — 설정 때문에 알람이 안 울리는 일이 없도록.
 */
class SettingsRepository(context: Context) {
    private val store = storeFor(context)

    val settings: Flow<AppSettings> = store.data
        .catch { e ->
            Log.e(TAG, "설정 읽기 실패, 기본값 사용", e)
            emit(emptyPreferences())
        }
        .map { it.toSettings() }

    suspend fun get(): AppSettings = settings.first()

    /** 알람이 울리는 순간처럼 오래 기다리면 안 될 때: 잠깐만 기다리고 안 되면 기본값. */
    suspend fun getQuickly(timeoutMillis: Long = 500): AppSettings =
        withTimeoutOrNull(timeoutMillis) { get() } ?: AppSettings()

    /**
     * 첫 실행 사용법 안내를 봤는지. "처음 값으로 되돌리기"에 휩쓸리지 않게 [AppSettings]와 따로 둔다.
     * 읽기에 실패하면 본 것으로 친다(안내가 계속 뜨는 것보다 낫다).
     */
    val onboardingDone: Flow<Boolean> = store.data
        .catch { emit(emptyPreferences()) }
        .map { it[ONBOARDING_DONE] ?: false }

    suspend fun setOnboardingDone(done: Boolean) {
        store.edit { it[ONBOARDING_DONE] = done }
    }

    suspend fun update(change: (AppSettings) -> AppSettings) {
        store.edit { prefs ->
            val next = change(prefs.toSettings())
            prefs[SPIKE_THRESHOLD] = next.spikeThreshold
            prefs[SMART_WAKE_SPIKES] = next.smartWakeSpikes
            prefs[SNOOZE_MINUTES] = next.snoozeMinutes
            prefs[RAMP_SECONDS] = next.rampSeconds
            prefs[FALL_ASLEEP_MINUTES] = next.fallAsleepMinutes
            prefs[SLEEP_REMINDER] = next.sleepReminder
            prefs[WAKE_CHECK] = next.wakeCheck
            prefs[USE_PERSONAL_CYCLE] = next.usePersonalCycle
            prefs[UPDATE_NOTICE] = next.updateNotice
            // personalCycleMinutes는 여기서 쓰지 않는다: "처음 값으로 되돌리기"로 계산해 둔 값이 지워지지 않게.
        }
    }

    /** 기본 알람 소리를 바꾼다. [type]이 [AlarmSound.DEFAULT]면 폰 기본 알람음으로 되돌린다. */
    suspend fun setDefaultSound(type: Int, uri: String?, name: String?) {
        store.edit { prefs ->
            prefs[DEFAULT_SOUND_TYPE] = type
            if (uri != null) prefs[DEFAULT_SOUND_URI] = uri else prefs.remove(DEFAULT_SOUND_URI)
            if (name != null) prefs[DEFAULT_SOUND_NAME] = name else prefs.remove(DEFAULT_SOUND_NAME)
        }
    }

    /** 측정 기록으로 추정한 주기를 저장한다. 0이면 아직 없음. */
    suspend fun setPersonalCycle(minutes: Int) {
        store.edit { it[PERSONAL_CYCLE_MINUTES] = minutes }
    }

    private fun Preferences.toSettings(): AppSettings {
        val d = AppSettings()
        return AppSettings(
            spikeThreshold = this[SPIKE_THRESHOLD] ?: d.spikeThreshold,
            smartWakeSpikes = this[SMART_WAKE_SPIKES] ?: d.smartWakeSpikes,
            snoozeMinutes = this[SNOOZE_MINUTES] ?: d.snoozeMinutes,
            rampSeconds = this[RAMP_SECONDS] ?: d.rampSeconds,
            fallAsleepMinutes = this[FALL_ASLEEP_MINUTES] ?: d.fallAsleepMinutes,
            sleepReminder = this[SLEEP_REMINDER] ?: d.sleepReminder,
            wakeCheck = this[WAKE_CHECK] ?: d.wakeCheck,
            usePersonalCycle = this[USE_PERSONAL_CYCLE] ?: d.usePersonalCycle,
            personalCycleMinutes = this[PERSONAL_CYCLE_MINUTES] ?: d.personalCycleMinutes,
            updateNotice = this[UPDATE_NOTICE] ?: d.updateNotice,
            defaultSoundType = this[DEFAULT_SOUND_TYPE] ?: d.defaultSoundType,
            defaultSoundUri = this[DEFAULT_SOUND_URI],
            defaultSoundName = this[DEFAULT_SOUND_NAME],
        )
    }

    companion object {
        private const val TAG = "Settings"
        private val SPIKE_THRESHOLD = floatPreferencesKey("spike_threshold")
        private val SMART_WAKE_SPIKES = intPreferencesKey("smart_wake_spikes")
        private val SNOOZE_MINUTES = intPreferencesKey("snooze_minutes")
        private val RAMP_SECONDS = intPreferencesKey("ramp_seconds")
        private val FALL_ASLEEP_MINUTES = intPreferencesKey("fall_asleep_minutes")
        private val SLEEP_REMINDER = booleanPreferencesKey("charge_reminder")
        private val WAKE_CHECK = booleanPreferencesKey("wake_check")
        private val ONBOARDING_DONE = booleanPreferencesKey("onboarding_done")
        private val USE_PERSONAL_CYCLE = booleanPreferencesKey("use_personal_cycle")
        private val PERSONAL_CYCLE_MINUTES = intPreferencesKey("personal_cycle_minutes")
        private val UPDATE_NOTICE = booleanPreferencesKey("update_notice")
        private val DEFAULT_SOUND_TYPE = intPreferencesKey("default_sound_type")
        private val DEFAULT_SOUND_URI = stringPreferencesKey("default_sound_uri")
        private val DEFAULT_SOUND_NAME = stringPreferencesKey("default_sound_name")

        // DataStore는 파일 하나당 앱 전체에서 하나만 만들어야 한다.
        @Volatile
        private var instance: DataStore<Preferences>? = null

        private fun storeFor(context: Context): DataStore<Preferences> =
            instance ?: synchronized(this) {
                instance ?: PreferenceDataStoreFactory.create {
                    context.applicationContext.createDeviceProtectedStorageContext()
                        .preferencesDataStoreFile("settings")
                }.also { instance = it }
            }
    }
}
