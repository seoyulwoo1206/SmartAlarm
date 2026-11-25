package com.smartalarm.app.alarm

import android.content.Context
import android.media.RingtoneManager
import android.net.Uri
import android.provider.OpenableColumns
import android.util.Log
import androidx.annotation.RawRes
import com.smartalarm.app.R

/**
 * 알람마다 고르는 소리 종류. DB에 숫자로 저장하므로 값을 바꾸면 안 된다.
 *
 * - [DEFAULT]: "기본 소리" — 설정의 기본 알람 소리(AppSettings.defaultSoundType)를 따른다. 설정에서 이 값이면 폰 기본 알람음.
 * - [RINGTONE]: 폰에 있는 알람음 중 하나를 골라 둔 것
 * - [FILE]: 사용자가 고른 음악 파일(MP3 등). 인터넷이 필요 없어 가장 확실하다.
 * - [MUSIC_APP]: 음악 앱(Spotify·유튜브 뮤직·멜론 등)에서 마지막으로 듣던 음악을 이어 재생.
 *   앱마다 연동할 필요 없이 "재생" 버튼 신호만 보낸다. 재생이 안 되면 기본 알람음으로 대신 울린다.
 * - [BUILTIN]: 앱에 들어 있는 잔잔한 기상 음악([BUILTIN_TRACKS]). soundUri에 곡 key를 저장한다.
 * - [SPOTIFY]: Spotify Premium으로 고른 플레이리스트를 재생([SpotifyRemote]). soundUri에 spotify: 주소.
 */
object AlarmSound {
    const val DEFAULT = 0
    const val RINGTONE = 1
    const val FILE = 2
    const val MUSIC_APP = 3
    const val BUILTIN = 4
    const val SPOTIFY = 5

    private const val TAG = "AlarmSound"

    /**
     * 앱에 넣은 기상 음악. 직접 합성한 곡이라 저작권 걱정이 없다(tools/music/make_music.py).
     * key는 DB에 저장되므로 바꾸면 안 된다(리소스 번호는 빌드마다 바뀔 수 있어 저장하지 않는다).
     */
    data class BuiltinTrack(val key: String, val title: String, val description: String, @param:RawRes val resId: Int)

    val BUILTIN_TRACKS = listOf(
        BuiltinTrack("calm_bells", "새벽 종소리", "맑은 종소리가 천천히 화음을 짚어요", R.raw.alarm_calm_bells),
        BuiltinTrack("calm_morning", "따뜻한 아침", "포근한 전자 피아노 선율", R.raw.alarm_calm_morning),
        BuiltinTrack("calm_waves", "잔잔한 물결", "은은한 화음 위로 물결 소리", R.raw.alarm_calm_waves),
    )

    fun builtin(key: String?): BuiltinTrack? = BUILTIN_TRACKS.firstOrNull { it.key == key }

    fun resourceUri(context: Context, @RawRes resId: Int): Uri =
        Uri.parse("android.resource://${context.packageName}/$resId")

    /** 목록·편집 창에 보여 줄 이름. */
    fun label(type: Int, savedName: String?): String = when (type) {
        RINGTONE -> savedName ?: "고른 알람음"
        FILE -> savedName?.let { "음악 파일 · $it" } ?: "음악 파일"
        MUSIC_APP -> "음악 앱에서 이어 듣기"
        BUILTIN -> savedName?.let { "기상 음악 · $it" } ?: "기상 음악"
        SPOTIFY -> savedName?.let { "Spotify · $it" } ?: "Spotify 플레이리스트"
        else -> "폰 기본 알람음"
    }

    /** 알람 편집 창에 보여 줄 이름: "기본"으로 둔 알람은 지금 기본 소리가 무엇인지 함께 보여 준다. */
    fun alarmLabel(type: Int, savedName: String?, defaultType: Int, defaultName: String?): String =
        if (type == DEFAULT) "기본 소리 · ${label(defaultType, defaultName)}" else label(type, savedName)

    /** 알람음 고르기 창에서 받은 주소의 이름. 기본 알람음 주소면 null(= 기본). */
    fun ringtoneTitle(context: Context, uri: Uri): String? = try {
        RingtoneManager.getRingtone(context, uri)?.getTitle(context)
    } catch (e: Exception) {
        Log.w(TAG, "알람음 이름 읽기 실패: $uri", e)
        null
    }

    /** 고른 음악 파일의 이름(확장자 뺌). */
    fun fileTitle(context: Context, uri: Uri): String? = try {
        context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
            if (c.moveToFirst()) c.getString(0)?.substringBeforeLast('.') else null
        }
    } catch (e: Exception) {
        Log.w(TAG, "파일 이름 읽기 실패: $uri", e)
        null
    }
}
