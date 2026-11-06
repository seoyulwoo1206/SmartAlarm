package com.smartalarm.app.alarm

import android.content.Context
import android.util.Log
import com.smartalarm.app.BuildConfig
import com.spotify.android.appremote.api.ConnectionParams
import com.spotify.android.appremote.api.Connector
import com.spotify.android.appremote.api.SpotifyAppRemote
import com.spotify.android.appremote.api.error.AuthenticationFailedException
import com.spotify.android.appremote.api.error.CouldNotFindSpotifyApp
import com.spotify.android.appremote.api.error.NotLoggedInException
import com.spotify.android.appremote.api.error.OfflineModeException
import com.spotify.android.appremote.api.error.UnsupportedFeatureVersionException
import com.spotify.android.appremote.api.error.UserNotAuthorizedException

/**
 * Spotify 앱에 붙어서(App Remote SDK) 원하는 플레이리스트를 트는 도우미.
 * 폰에 설치된 Spotify 앱을 조종하는 방식이라 인터넷 권한·로그인 정보가 이 앱에 필요 없다.
 *
 * 쓰려면 Spotify 개발자 대시보드에 이 앱을 등록하고 받은 Client ID를
 * gradle.properties의 spotifyClientId에 넣어야 한다. 비어 있으면 이 기능은 꺼진 것으로 본다.
 * Spotify 규칙상 원하는 곡을 골라 트는 건 Premium 계정만 된다.
 */
object SpotifyRemote {
    private const val TAG = "SpotifyRemote"

    /** 대시보드에 똑같이 적어 둬야 하는 주소. 실제로 열리는 페이지는 없다. */
    const val REDIRECT_URI = "smartalarm://spotify-callback"

    val isConfigured: Boolean get() = BuildConfig.SPOTIFY_CLIENT_ID.isNotBlank()

    fun isInstalled(context: Context): Boolean = SpotifyAppRemote.isSpotifyInstalled(context)

    /**
     * Spotify 앱에 연결한다. 결과는 메인 스레드로 온다.
     * @param showAuth 처음 한 번 "연결할까요?" 창을 띄울지. 알람이 울릴 때(잠금화면)는 false.
     */
    fun connect(context: Context, showAuth: Boolean, onResult: (SpotifyAppRemote?, Throwable?) -> Unit) {
        if (!isConfigured) {
            onResult(null, IllegalStateException("Client ID 없음"))
            return
        }
        val params = ConnectionParams.Builder(BuildConfig.SPOTIFY_CLIENT_ID)
            .setRedirectUri(REDIRECT_URI)
            .showAuthView(showAuth)
            .build()
        SpotifyAppRemote.connect(
            context,
            params,
            object : Connector.ConnectionListener {
                override fun onConnected(remote: SpotifyAppRemote) = onResult(remote, null)
                override fun onFailure(error: Throwable) {
                    Log.w(TAG, "Spotify 연결 실패", error)
                    onResult(null, error)
                }
            },
        )
    }

    /** 이 폰에서(다른 기기로 보내지 않고) 섞어서 처음부터 재생. */
    fun play(remote: SpotifyAppRemote, uri: String) {
        remote.connectApi.connectSwitchToLocalDevice()
            .setErrorCallback { Log.w(TAG, "이 폰으로 전환 실패(이미 이 폰일 수 있음)", it) }
        remote.playerApi.setShuffle(true)
        remote.playerApi.play(uri).setErrorCallback { Log.w(TAG, "재생 요청 실패: $uri", it) }
    }

    /** 멈춘 뒤 연결을 끊는다. 멈춤 신호가 전달될 시간을 조금 둔다. */
    fun pauseAndDisconnect(remote: SpotifyAppRemote) {
        if (!remote.isConnected) return
        remote.playerApi.pause()
            .setResultCallback { SpotifyAppRemote.disconnect(remote) }
            .setErrorCallback { SpotifyAppRemote.disconnect(remote) }
    }

    fun disconnect(remote: SpotifyAppRemote) = SpotifyAppRemote.disconnect(remote)

    /** 연결 실패를 사용자에게 보여 줄 말. */
    fun describe(error: Throwable?): String = when (error) {
        is CouldNotFindSpotifyApp -> "Spotify 앱이 설치되어 있지 않아요."
        is NotLoggedInException -> "Spotify 앱에 먼저 로그인해 주세요."
        is UserNotAuthorizedException, is AuthenticationFailedException ->
            "Spotify가 연결을 허락하지 않았어요. 연결 창에서 동의했는지, 개발자 대시보드에 " +
                "패키지 이름·서명 지문·내 이메일이 맞게 들어갔는지 확인해 주세요."
        is OfflineModeException -> "Spotify가 오프라인 모드예요. 인터넷에 연결해 주세요."
        is UnsupportedFeatureVersionException -> "Spotify 앱을 최신 버전으로 업데이트해 주세요."
        else -> "Spotify에 연결하지 못했어요." + (error?.javaClass?.simpleName?.let { " ($it)" } ?: "")
    }
}
