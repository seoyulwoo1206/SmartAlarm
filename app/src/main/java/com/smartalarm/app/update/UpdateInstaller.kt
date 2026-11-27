package com.smartalarm.app.update

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.net.Uri
import android.provider.Settings
import android.util.Log
import androidx.core.content.IntentCompat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest

/**
 * 앱 안에서 바로 업데이트(2026-11-27 사용자 요청): 새 APK를 내려받아 GitHub에 적힌 sha256 지문과 맞는지 확인하고,
 * 안드로이드 설치 화면(PackageInstaller)을 띄운다. 같은 서명 키로 서명된 APK만 덮어 설치되므로 기록은 그대로 남는다.
 * 처음 한 번은 사용자가 "이 출처 허용"을 켜야 한다([canInstall], [permissionIntent]).
 */
object UpdateInstaller {
    private const val TAG = "UpdateInstaller"

    sealed interface Status {
        data object Idle : Status

        /** 설치 화면을 띄웠다(사용자가 "업데이트"를 누르면 앱이 새 버전으로 다시 시작된다). */
        data object WaitingForUser : Status
        data class Failed(val message: String) : Status
    }

    private val _status = MutableStateFlow<Status>(Status.Idle)
    val status: StateFlow<Status> = _status

    fun resetStatus() {
        _status.value = Status.Idle
    }

    fun canInstall(context: Context): Boolean = context.packageManager.canRequestPackageInstalls()

    /** "이 출처 허용" 설정 화면(이 앱만). */
    fun permissionIntent(context: Context): Intent =
        Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${context.packageName}"))

    /**
     * APK를 앱 캐시에 내려받고 크기·sha256을 확인한다. [onProgress]는 0~1.
     * @throws IOException 실패 이유를 사용자에게 보여 줄 한국어 메시지와 함께
     */
    suspend fun download(context: Context, release: ReleaseInfo, onProgress: (Float) -> Unit): File =
        withContext(Dispatchers.IO) {
            val url = release.apkUrl ?: throw IOException("내려받을 파일 주소가 없어요")
            val dir = File(context.cacheDir, "updates").apply { deleteRecursively(); mkdirs() }
            val file = File(dir, "SmartAlarm-${release.tag}.apk")
            val connection = URL(url).openConnection() as HttpURLConnection
            try {
                connection.connectTimeout = 15_000
                connection.readTimeout = 30_000
                connection.setRequestProperty("User-Agent", "SmartAlarm-update-check")
                if (connection.responseCode != HttpURLConnection.HTTP_OK) {
                    throw IOException("내려받기 실패 (HTTP ${connection.responseCode})")
                }
                val total = connection.contentLengthLong.takeIf { it > 0 } ?: release.apkSize
                val digest = MessageDigest.getInstance("SHA-256")
                var done = 0L
                connection.inputStream.use { input ->
                    file.outputStream().use { output ->
                        val buffer = ByteArray(64 * 1024)
                        while (true) {
                            ensureActive()
                            val n = input.read(buffer)
                            if (n < 0) break
                            output.write(buffer, 0, n)
                            digest.update(buffer, 0, n)
                            done += n
                            if (total > 0) onProgress((done.toFloat() / total).coerceIn(0f, 1f))
                        }
                    }
                }
                if (release.apkSize > 0 && done != release.apkSize) {
                    throw IOException("내려받은 파일 크기가 달라요. 다시 시도해 주세요")
                }
                val sha = digest.digest().joinToString("") { "%02x".format(it) }
                if (release.apkSha256 != null && !sha.equals(release.apkSha256, ignoreCase = true)) {
                    throw IOException("내려받은 파일이 올린 파일과 달라요(지문 불일치). 다시 시도해 주세요")
                }
                Log.i(TAG, "내려받기 완료 ${release.tag}: $done 바이트, sha256 확인 ${release.apkSha256 != null}")
                file
            } catch (e: Exception) {
                file.delete()
                throw e
            } finally {
                connection.disconnect()
            }
        }

    /** 내려받은 APK로 설치 화면을 띄운다. 결과는 [UpdateInstallReceiver]가 [status]로 알려 준다. */
    fun install(context: Context, apk: File) {
        val installer = context.packageManager.packageInstaller
        val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL)
            .apply { setAppPackageName(context.packageName) }
        val sessionId = installer.createSession(params)
        try {
            installer.openSession(sessionId).use { session ->
                session.openWrite("SmartAlarm.apk", 0, apk.length()).use { out ->
                    apk.inputStream().use { it.copyTo(out) }
                    session.fsync(out)
                }
                // 설치 결과(사용자 확인 필요·성공·실패)를 받을 곳. 시스템이 결과를 채워 넣으므로 MUTABLE.
                val callback = PendingIntent.getBroadcast(
                    context,
                    sessionId,
                    Intent(context, UpdateInstallReceiver::class.java),
                    PendingIntent.FLAG_MUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
                )
                session.commit(callback.intentSender)
            }
            Log.i(TAG, "설치 세션 $sessionId 제출")
        } catch (e: Exception) {
            installer.abandonSession(sessionId)
            throw e
        }
    }

    internal fun onResult(context: Context, intent: Intent) {
        val status = intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)
        val message = intent.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE)
        Log.i(TAG, "설치 결과 $status $message")
        when (status) {
            PackageInstaller.STATUS_PENDING_USER_ACTION -> {
                val confirm = IntentCompat.getParcelableExtra(intent, Intent.EXTRA_INTENT, Intent::class.java)
                if (confirm == null) {
                    _status.value = Status.Failed("설치 화면을 열 수 없어요")
                    return
                }
                try {
                    context.startActivity(confirm.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                    _status.value = Status.WaitingForUser
                } catch (e: Exception) {
                    Log.w(TAG, "설치 화면 열기 실패", e)
                    _status.value = Status.Failed("설치 화면을 열 수 없어요. 브라우저로 받아 주세요")
                }
            }
            PackageInstaller.STATUS_SUCCESS -> _status.value = Status.Idle
            PackageInstaller.STATUS_FAILURE_ABORTED -> _status.value = Status.Failed(
                if (message?.contains("VERIFICATION") == true) {
                    "Play 프로텍트 창에서 설치가 멈췄어요. 다시 시도해서 그 창이 뜨면 \"자세히\"를 누르고 " +
                        "\"무시하고 설치하기\"를 고르세요"
                } else {
                    "설치를 취소했어요"
                },
            )
            PackageInstaller.STATUS_FAILURE_BLOCKED ->
                _status.value = Status.Failed("기기 설정(패밀리 링크 등)이 설치를 막았어요. 브라우저로 받아 주세요")
            PackageInstaller.STATUS_FAILURE_CONFLICT, PackageInstaller.STATUS_FAILURE_INCOMPATIBLE ->
                _status.value = Status.Failed("지금 앱과 서명이 달라 덮어 설치할 수 없어요")
            PackageInstaller.STATUS_FAILURE_STORAGE -> _status.value = Status.Failed("저장 공간이 부족해요")
            else -> _status.value = Status.Failed("설치에 실패했어요" + (message?.let { " ($it)" } ?: ""))
        }
    }
}

class UpdateInstallReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) = UpdateInstaller.onResult(context, intent)
}
