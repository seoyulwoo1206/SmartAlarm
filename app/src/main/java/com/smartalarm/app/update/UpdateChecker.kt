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
import com.smartalarm.app.MainActivity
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

/** 공개 저장소의 릴리스 하나: 태그(= 버전), APK 주소·크기·지문(sha256), 노트(바뀐 것). */
data class ReleaseInfo(
    val tag: String,
    val apkUrl: String?,
    val apkSize: Long,
    val apkSha256: String?,
    val notes: String,
)

/**
 * 새 버전 알림(2026-11-24 사용자 요청 "자동으로 업데이트 알림 뜨게", 2026-11-27 "앱 안에서 바로 설치까지").
 * APK를 올리는 공개 저장소의 최신 릴리스를 하루 한 번(JobScheduler, 인터넷 연결 시)과 앱을 열 때 확인해서,
 * 지금 버전([BuildConfig.RELEASE_TAG])보다 새것이면 알림 + 앱 안 업데이트 창([com.smartalarm.app.ui.UpdateDialog]).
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
    private const val KEY_APK_URL = "apk_url"
    private const val KEY_APK_SIZE = "apk_size"
    private const val KEY_APK_SHA256 = "apk_sha256"
    private const val KEY_NOTES = "notes"
    private const val KEY_LAST_CHECK = "last_check"
    private const val KEY_NOTIFIED_TAG = "notified_tag"
    private const val KEY_LATER_TAG = "later_tag"

    private const val CHANNEL_ID = "app_update"
    const val NOTIFICATION_ID = 7101

    private fun prefs(context: Context) =
        context.applicationContext.createDeviceProtectedStorageContext().getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    /** 마지막으로 확인한 최신 릴리스가 지금 버전보다 새것이면 그 정보, 아니면 null. */
    fun newerRelease(context: Context): ReleaseInfo? {
        val p = prefs(context)
        val tag = p.getString(KEY_LATEST_TAG, null) ?: return null
        if (!VersionTag.isNewer(tag, BuildConfig.RELEASE_TAG)) return null
        return ReleaseInfo(
            tag = tag,
            apkUrl = p.getString(KEY_APK_URL, null),
            apkSize = p.getLong(KEY_APK_SIZE, 0),
            apkSha256 = p.getString(KEY_APK_SHA256, null),
            notes = p.getString(KEY_NOTES, "").orEmpty(),
        )
    }

    /** 앱을 열 때 업데이트 창을 저절로 띄울지: 새 버전이 있고, 그 버전에 "나중에"를 누르지 않았으면. */
    fun shouldPrompt(context: Context): Boolean {
        val release = newerRelease(context) ?: return false
        return prefs(context).getString(KEY_LATER_TAG, null) != release.tag
    }

    /** "나중에": 이 버전으로는 창을 다시 띄우지 않는다(목록 위 안내 줄과 알림은 남는다). */
    fun remindLater(context: Context, tag: String) {
        prefs(context).edit().putString(KEY_LATER_TAG, tag).apply()
    }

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

    /** 앱을 열 때: 설정에 맞춰 예약을 맞추고, 오래됐으면 조용히 확인한다(알림 없이 앱 안 안내만). */
    suspend fun onAppOpened(context: Context): ReleaseInfo? {
        val enabled = SettingsRepository(context).get().updateNotice
        schedule(context, enabled)
        if (!enabled) return null
        val last = prefs(context).getLong(KEY_LAST_CHECK, 0)
        val known = newerRelease(context)
        // 예전 버전이 저장한 정보에는 APK 주소가 없으니 그때도 다시 받는다.
        if (System.currentTimeMillis() - last > OPEN_CHECK_INTERVAL_MS || (known != null && known.apkUrl == null)) {
            check(context, notify = false)
        }
        // 새 버전을 이미 설치했으면 남아 있던 알림을 지운다.
        val newer = newerRelease(context)
        if (newer == null) context.getSystemService(NotificationManager::class.java).cancel(NOTIFICATION_ID)
        return newer
    }

    /** GitHub에서 최신 릴리스를 받아 저장하고, [notify]면 새 버전마다 한 번 알림을 띄운다. */
    suspend fun check(context: Context, notify: Boolean) {
        if (!SettingsRepository(context).get().updateNotice) return
        val latest = fetchLatest() ?: return
        val prefs = prefs(context)
        prefs.edit()
            .putString(KEY_LATEST_TAG, latest.tag)
            .putString(KEY_APK_URL, latest.apkUrl)
            .putLong(KEY_APK_SIZE, latest.apkSize)
            .putString(KEY_APK_SHA256, latest.apkSha256)
            .putString(KEY_NOTES, latest.notes)
            .putLong(KEY_LAST_CHECK, System.currentTimeMillis())
            .apply()
        val newer = VersionTag.isNewer(latest.tag, BuildConfig.RELEASE_TAG)
        Log.i(TAG, "최신 ${latest.tag} / 지금 ${BuildConfig.RELEASE_TAG} → ${if (newer) "새 버전 있음" else "최신"}")
        if (newer && notify && prefs.getString(KEY_NOTIFIED_TAG, null) != latest.tag) {
            show(context, latest.tag)
            prefs.edit().putString(KEY_NOTIFIED_TAG, latest.tag).apply()
        }
    }

    private suspend fun fetchLatest(): ReleaseInfo? = withContext(Dispatchers.IO) {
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
                parseRelease(JSONObject(body))
            } finally {
                connection.disconnect()
            }
        }.onFailure { Log.w(TAG, "최신 버전 확인 실패", it) }.getOrNull()
    }

    private fun parseRelease(json: JSONObject): ReleaseInfo? {
        val tag = json.optString("tag_name").takeIf { it.isNotBlank() } ?: return null
        val assets = json.optJSONArray("assets")
        val apk = (0 until (assets?.length() ?: 0))
            .map { assets!!.getJSONObject(it) }
            .firstOrNull { it.optString("name").endsWith(".apk") }
        return ReleaseInfo(
            tag = tag,
            apkUrl = apk?.optString("browser_download_url")?.takeIf { it.startsWith("https://github.com/") },
            apkSize = apk?.optLong("size") ?: 0,
            apkSha256 = apk?.optString("digest")?.removePrefix("sha256:")?.takeIf { it.length == 64 },
            notes = json.optString("body"),
        )
    }

    /** 내려받기 페이지(브라우저)로 가는 인텐트. 앱 안 설치가 막혔을 때 대신 쓴다. */
    fun downloadPageIntent(): Intent =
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
        // 누르면 앱이 열리고 업데이트 창이 뜬다("나중에"를 눌렀던 버전이어도).
        val open = PendingIntent.getActivity(
            context,
            NOTIFICATION_ID,
            Intent(context, MainActivity::class.java)
                .putExtra(MainActivity.EXTRA_SHOW_UPDATE, true)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val notification = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_alarm)
            .setContentTitle("SmartAlarm 새 버전이 있어요")
            .setContentText("$tag 버전 · 눌러서 업데이트")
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
