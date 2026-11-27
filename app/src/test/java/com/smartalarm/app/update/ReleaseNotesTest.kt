package com.smartalarm.app.update

import org.junit.Assert.assertEquals
import org.junit.Test

class ReleaseNotesTest {
    @Test
    fun keepsOnlyChangesSection() {
        val body = """
            ## 설치 방법
            1. 아래 **SmartAlarm.apk**를 눌러 내려받기

            ## 바뀐 것
            - **기본 알람 소리**: 설정에서 바꿀 수 있어요
              이어지는 줄
            - 버튼 크게
        """.trimIndent()
        assertEquals("· 기본 알람 소리: 설정에서 바꿀 수 있어요\n  이어지는 줄\n· 버튼 크게", ReleaseNotes.forDisplay(body))
    }

    @Test
    fun withoutSectionsShowsEverythingButHeadings() {
        assertEquals("· 하나\n· 둘", ReleaseNotes.forDisplay("# 제목\n- 하나\n- 둘\n"))
    }
}
