package com.smartalarm.app.sleep

// 안드로이드 API에 의존하지 않는 순수 Kotlin 로직. (나중에 iOS와 공유할 수 있게)

/**
 * 아침에 일어났을 때 기분. 스마트 알람이 정말 얕은 잠에서 깨웠는지 확인하는 근거로 쓴다.
 * [code]는 DB에 저장하는 값(클수록 개운함).
 */
enum class Mood(val code: Int, val label: String) {
    FRESH(3, "개운함"),
    OKAY(2, "보통"),
    TIRED(1, "피곤함"),
    ;

    companion object {
        fun of(code: Int?): Mood? = entries.firstOrNull { it.code == code }
    }
}
