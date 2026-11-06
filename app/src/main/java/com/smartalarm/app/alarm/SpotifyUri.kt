package com.smartalarm.app.alarm

/**
 * Spotify 공유 링크를 Spotify 앱이 알아듣는 주소(spotify:playlist:…)로 바꾼다.
 * 안드로이드 API를 쓰지 않는 순수 Kotlin이라 단위 테스트할 수 있다.
 */
object SpotifyUri {
    /** 알람으로 틀 수 있는 종류: 플레이리스트, 앨범, 아티스트(인기곡). */
    private val pattern = Regex(
        """(?:open\.spotify\.com/(?:intl-[a-zA-Z-]+/)?(?:embed/)?|spotify:)(playlist|album|artist)[/:]([A-Za-z0-9]{22})""",
    )

    /** 공유 링크나 spotify: 주소에서 찾은 주소. 못 찾으면 null. */
    fun parse(text: String): String? {
        val m = pattern.find(text.trim()) ?: return null
        return "spotify:${m.groupValues[1]}:${m.groupValues[2]}"
    }

    /** spotify.link 같은 짧은 링크인지(인터넷으로 열어 봐야 알 수 있어서 지원하지 않는다). */
    fun isShortLink(text: String): Boolean = text.contains("spotify.link/") || text.contains("spoti.fi/")
}
