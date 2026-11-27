package com.smartalarm.app.update

/** 릴리스 노트(마크다운)에서 업데이트 창에 보여 줄 "바뀐 것"만 골라 읽기 쉬운 글로 바꾼다. */
object ReleaseNotes {
    fun forDisplay(body: String): String {
        val lines = body.lines()
        val start = lines.indexOfFirst { it.trim().startsWith("## 바뀐") }
        val section = if (start >= 0) {
            lines.drop(start + 1).takeWhile { !it.trim().startsWith("## ") }
        } else {
            lines.filterNot { it.trim().startsWith("#") }
        }
        return section
            .map { it.replace("**", "").replace(Regex("^\\s*[-*] "), "· ").trimEnd() }
            .joinToString("\n")
            .trim()
    }
}
