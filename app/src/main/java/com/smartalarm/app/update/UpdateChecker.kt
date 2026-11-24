package com.smartalarm.app.update

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.job.JobInfo
import android.app.job.JobParameters
import android.app.job.JobScheduler
import android.app.job.JobService
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.util.Log
import androidx.core.app.NotificationCompat
import com.smartalarm.app.BuildConfig
import com.smartalarm.app.R
import com.smartalarm.app.data.SettingsRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

/**
 * 새 버전 알림(2026-11-24 사용자 요청 "자동으로 업데이트 알림 뜨게").
 * APK를 올리는 공개 저장소의 최신 릴리스 태그를 하루 한 번(JobScheduler, 인터넷 연결 시)과 앱을 열 때 확인해서,
 * 지금 버전([BuildConfig.RELEASE_TAG])보다 새것이면 알림 + 알람 목록 맨 위 안내. 누르면 내려받기 페이지를 연다.
 * 보내는 것은 GitHub에 "최신 릴리스 정보" 요청 하나뿐(기록·설정은 보내지 않는다). 설정에서 끄면 확인 자체를 안 한다.
 */
object UpdateChecker {
    private const val TAG = "UpdateChecker"
    private const val API_URL = "https://api.github.com/repos/seoyulwoo1206/SmartAlarm-releases/releases/latest"
    const val DOWNLOAD_PAGE = "https://github.com/seoyulwoo1206/SmartAlarm-releases/releases/latest"

    private const val JOB_ID = 7101
    private const val DAY_MS = 24 * 60 * 60_000L
    private const val FLEX_MS = 6 * 60 * 60_000L

    /** 앱을 열 때는 이 시간이 지났을 때만 다시 확인한다(열 때마다 인터넷 요청하지 않게). */
    private const val OPEN_CHECK_INTERVAL_MS = 3 * 60 * 60_000L

    private const val PREFS = "update_check"
    private const val KEY_LATEST_TAG = "latest_tag"
    private const val KEY_LAST_CHECK = "last_check"
    private const val KEY_NOTIFIED_TAG = "notified_tag"

    private const val CHANNEL_ID = "app_update"
    private const val NOTIFICATION_ID = 7101

    private fun prefs(context: Context) =
        context.applicationContext.createDeviceProtectedStorageContext().getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    /** 마지막으로 확인한 최신 버전이 지금 버전보다 새것이면 그 태그, 아니면 null. */
    fun newerVersion(context: Context): String? =
        prefs(context).getString(KEY_LATEST_TAG, null)?.takeIf { VersionTag.isNewer(it, BuildConfig.RELEASE_TAG) }

    /** 하루 한 번 확인 작업을 켜거나 끈다. 이미 예약돼 있으면 그대로 둔다(다시 예약하면 주기가 처음부터 시작). */
    fun schedule(context: Context, enabled: Boolean) {
        runCatching {
            val jobs = context.getSystemService(JobScheduler::class.java)
            if (!enabled) {
                jobs.cancel(JOB_ID)
                context.getSystemService(NotificationManager::class.java).cancel(NOTIFICATION_ID)
                return
            }
            if (jobs.getPendingJob(JOB_ID) != null) return
            jobs.schedule(
                JobInfo.Builder(JOB_ID, ComponentName(context, UpdateCheckJob::class.java))
                    .setPeriodic(DAY_MS, FLEX_MS)
                    .setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY)
                    .setPersisted(true)
                    .build(),
            )
        }.onFailure { Log.w(TAG, "업데이트 확인 예약 실패", it) }
    }

    /** 앱을 열 때: 설정에 맞춰 예약을 맞추고, 오래됐으면 조용히 확인한다(알림 없이 목록 안내만). */
    suspend fun onAppOpened(context: Context): String? {
        val enabled = SettingsRepository(context).get().updateNotice
        schedule(context, enabled)
        if (!enabled) return null
        val last = prefs(context).getLong(KEY_LAST_CHECK, 0)
        if (System.currentTimeMillis() - last > OPEN_CHECK_INTERVAL_MS) check(context, notify = false)
        // 새 버전을 이미 설치했으면 남아 있던 알림을 지운다.
        if (newerVersion(context) == null) {
            context.getSystemService(NotificationManager::class.java).cancel(NOTIFICATION_ID)
        }
        return newerVersion(context)
    }

    /** GitHub에서 최신 태그를 받아 저장하고, [notify]면 새 버전마다 한 번 알림을 띄운다. */
    suspend fun check(context: Context, notify: Boolean) {
        if (!SettingsRepository(context).get().updateNotice) return
        val latest = fetchLatestTag() ?: return
        val prefs = prefs(context)
        prefs.edit()
            .putString(KEY_LATEST_TAG, latest)
            .putLong(KEY_LAST_CHECK, System.currentTimeMillis())
            .apply()
        val newer = VersionTag.isNewer(latest, BuildConfig.RELEASE_TAG)
        Log.i(TAG, "최신 $latest / 지금 ${BuildConfig.RELEASE_TAG} → ${if (newer) "새 버전 있음" else "최신"}")
        if (newer && notify && prefs.getString(KEY_NOTIFIED_TAG, null) != latest) {
            show(context, latest)
            prefs.edit().putString(KEY_NOTIFIED_TAG, latest).apply()
        }
    }

    private suspend fun fetchLatestTag(): String? = withContext(Dispatchers.IO) {
        runCatching {
            val connection = URL(API_URL).openConnection() as HttpURLConnection
            try {
                connection.connectTimeout = 10_000
                connection.readTimeout = 10_000
                connection.setRequestProperty("Accept", "application/vnd.github+json")
                connection.setRequestProperty("User-Agent", "SmartAlarm-update-check")
                if (connection.responseCode != HttpURLConnection.HTTP_OK) {
                    Log.w(TAG, "최신 버전 확인 실패: HTTP ${connection.responseCode}")
                    return@runCatching null
                }
                val body = connection.inputStream.bufferedReader().use { it.readText() }
                JSONObject(body).optString("tag_name").takeIf { it.isNotBlank() }
            } finally {
                connection.disconnect()
            }
        }.onFailure { Log.w(TAG, "최신 버전 확인 실패", it) }.getOrNull()
    }

    /** 내려받기 페이지(브라우저)로 가는 인텐트. */
    fun downloadIntent(): Intent =
        Intent(Intent.ACTION_VIEW, Uri.parse(DOWNLOAD_PAGE)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)

    private fun show(context: Context, tag: String) {
        val manager = context.getSystemService(NotificationManager::class.java)
        if (manager.getNotificationChannel(CHANNEL_ID) == null) {
            manager.createNotificationChannel(
                NotificationChannel(CHANNEL_ID, "새 버전 알림", NotificationManager.IMPORTANCE_DEFAULT).apply {
                    description = "SmartAlarm 새 버전이 올라오면 알려 줘요"
                    setSound(null, null)
                    enableVibration(false)
                },
            )
        }
        val open = PendingIntent.getActivity(
            context,
            NOTIFICATION_ID,
            downloadIntent(),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val notification = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_alarm)
            .setContentTitle("SmartAlarm 새 버전이 있어요")
            .setContentText("$tag 버전 · 눌러서 내려받기 페이지 열기")
            .setSilent(true)
            .setAutoCancel(true)
            .setContentIntent(open)
            .build()
        runCatching { manager.notify(NOTIFICATION_ID, notification) }
            .onFailure { Log.w(TAG, "업데이트 알림 실패", it) }
    }
}

class UpdateCheckJob : JobService() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override fun onStartJob(params: JobParameters): Boolean {
        scope.launch {
            var retry = false
            try {
                UpdateChecker.check(applicationContext, notify = true)
            } catch (e: Exception) {
                Log.w("UpdateChecker", "확인 작업 실패", e)
                retry = true
            } finally {
                jobFinished(params, retry)
            }
        }
        return true
    }

    override fun onStopJob(params: JobParameters): Boolean = true
}
