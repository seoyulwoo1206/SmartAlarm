package com.smartalarm.app.update

/**
 * 릴리스 태그(= 앱 버전) 비교. 태그는 날짜 "2026-11-24", 같은 날 두 번째부터 "2026-11-24-2".
 * 숫자 묶음으로 나눠 앞에서부터 비교한다(없는 자리는 1번째 = 1로 본다).
 */
object VersionTag {
    fun parse(tag: String): List<Int>? {
        val parts = tag.trim().removePrefix("v").split("-")
        if (parts.size !in 3..4) return null
        val numbers = parts.map { it.toIntOrNull() ?: return null }
        return if (numbers.size == 3) numbers + 1 else numbers
    }

    /** [latest]가 [current]보다 새 버전이면 true. 둘 중 하나라도 알아볼 수 없으면 false(괜히 알리지 않게). */
    fun isNewer(latest: String, current: String): Boolean {
        val a = parse(latest) ?: return false
        val b = parse(current) ?: return false
        for (i in a.indices) {
            if (a[i] != b[i]) return a[i] > b[i]
        }
        return false
    }
}
