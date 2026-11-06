package com.smartalarm.app.alarm

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SpotifyUriTest {
    private val id = "37i9dQZF1DX4sWSpwq3LiO"

    @Test
    fun shareLinkWithTrackingParameter() {
        assertEquals("spotify:playlist:$id", SpotifyUri.parse("https://open.spotify.com/playlist/$id?si=abc123"))
    }

    @Test
    fun localizedAndEmbedLinks() {
        assertEquals("spotify:playlist:$id", SpotifyUri.parse("https://open.spotify.com/intl-ko/playlist/$id"))
        assertEquals("spotify:album:$id", SpotifyUri.parse("https://open.spotify.com/embed/album/$id"))
    }

    @Test
    fun linkInsideSharedText() {
        // Spotify에서 "공유"하면 링크 앞에 설명이 붙을 때가 있다.
        assertEquals("spotify:artist:$id", SpotifyUri.parse("이 아티스트 들어 봐 https://open.spotify.com/artist/$id?si=x"))
    }

    @Test
    fun spotifyUriAsIs() {
        assertEquals("spotify:playlist:$id", SpotifyUri.parse("  spotify:playlist:$id "))
    }

    @Test
    fun unsupportedLinks() {
        assertNull(SpotifyUri.parse("https://open.spotify.com/track/$id")) // 한 곡만 반복되면 알람으로 별로라 뺌
        assertNull(SpotifyUri.parse("https://www.youtube.com/playlist?list=abc"))
        assertNull(SpotifyUri.parse("https://open.spotify.com/playlist/short"))
        assertNull(SpotifyUri.parse("https://spotify.link/AbCdEf"))
        assertTrue(SpotifyUri.isShortLink("https://spotify.link/AbCdEf"))
    }
}
