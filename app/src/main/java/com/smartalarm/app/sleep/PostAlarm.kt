package com.smartalarm.app.sleep

// 안드로이드 API에 의존하지 않는 순수 Kotlin 로직. (나중에 iOS와 공유할 수 있게)

/** 알람을 끈 뒤 어떻게 됐는지(추정). */
enum class PostAlarmOutcome(val headline: String) {
    /** 폰을 쓰거나 들었음, 또는 측정을 직접 끝냄. */
    GOT_UP("일어난 것으로 보여요"),

    /** 폰이 그대로이고 뒤척임도 거의 없음. */
    BACK_ASLEEP("다시 잠들었을 수 있어요"),

    /** 끈 직후 크게 움직인 뒤로 폰이 그대로임(침대에서 내려간 것으로 추정). */
    LEFT_PHONE("폰을 두고 일어난 것 같아요"),

    /** 폰은 안 썼지만 뒤척임이 이어짐. */
    RESTLESS("누워서 깨어 있었던 것 같아요"),
}

/**
 * @property watchedMinutes 알람을 끈 뒤 지켜본 시간.
 * @property upAfterMinutes [PostAlarmOutcome.GOT_UP]일 때 끈 뒤 몇 분 만에 일어난 것으로 봤는지.
 * @property byStop 폰 사용이 아니라 측정을 직접 끝내서 일어난 것으로 본 경우.
 */
data class PostAlarmReport(
    val outcome: PostAlarmOutcome,
    val watchedMinutes: Int,
    val upAfterMinutes: Int = 0,
    val byStop: Boolean = false,
) {
    /** 밤별 기록에 보일 설명. 폰의 움직임만으로 본 것이라 단정하지 않는다. */
    val detail: String
        get() = when (outcome) {
            PostAlarmOutcome.GOT_UP -> when {
                byStop -> "알람을 끄고 ${upAfterMinutes}분 뒤 측정을 끝냈어요. 일어난 것으로 봤어요."
                upAfterMinutes <= 1 -> "알람을 끄고 바로 폰을 써서 일어난 것으로 봤어요."
                else -> "알람을 끄고 ${upAfterMinutes}분 뒤 폰을 써서 일어난 것으로 봤어요."
            }
            PostAlarmOutcome.BACK_ASLEEP ->
                "알람을 끈 뒤 ${watchedMinutes}분 동안 폰을 쓰지 않았고 뒤척임도 거의 없었어요. " +
                    "폰을 침대에 두고 일어나도 이렇게 보일 수 있어요."
            PostAlarmOutcome.LEFT_PHONE ->
                "알람을 끈 직후 크게 움직인 뒤로 ${watchedMinutes}분 동안 폰이 그대로였어요."
            PostAlarmOutcome.RESTLESS ->
                "알람을 끈 뒤 ${watchedMinutes}분 동안 폰은 쓰지 않았지만 뒤척임이 이어졌어요."
        }
}

/**
 * 알람을 끈 뒤에도 잠깐 더 측정해서 다시 잠들었는지 살핀다(2026-12-01, 사용자: "일어났다가 다시 자는 것도 분석").
 *
 * - 폰을 쓰거나(화면) 손에 들면(크게 기욺) 일어난 것 → 측정을 바로 끝낸다.
 * - [WATCH_MINUTES]분 동안 폰이 그대로이고 조용하면 다시 잠든 것으로 추정.
 * - 끈 직후에만 크게 움직이고 그 뒤로 조용하면 폰을 침대에 두고 내려간 것으로 추정(2층 침대에서 내려오면 크게 흔들린다).
 *
 * 기준 숫자는 모두 추정값이다. 실제 기록으로 맞출 것.
 */
object PostAlarm {
    /** 알람을 끈 뒤 지켜보는 시간. */
    const val WATCH_MINUTES = 20

    /** 끄는 동작(폰을 집었다 놓기, 화면이 꺼지기까지)은 판단에서 뺀다. */
    const val GRACE_MS = 60_000L

    /** 이보다 짧게 지켜봤으면(측정을 직접 끝냄) 다시 잠들었는지는 말하지 않는다. */
    const val MIN_WATCH_MINUTES = 10

    /** 끈 직후로 보는 시간: 침대에서 내려가는 움직임을 찾는다. */
    private const val LEAVING_MS = 4 * 60_000L
    private const val EPOCH_MS = EpochAccumulator.EPOCH_MILLIS

    /** 마지막 10분의 움직임 점수가 이 이하면 조용했다고 본다(잠든 시각 판단과 같은 정도). */
    private const val QUIET_EPOCHS = 20
    private const val QUIET_MAX_POINTS = 2

    /** 알람을 끈 뒤 이 칸에서 폰을 썼는지(= 일어남). 끄는 동작이 섞인 처음 1분은 보지 않는다. */
    fun isUp(e: NightEpoch, alarmOffAt: Long): Boolean =
        e.start >= alarmOffAt + GRACE_MS && MovementFilter.isUsingPhone(e)

    /**
     * @param after 알람을 끈 뒤의 30초 칸들(시각 순). 끄는 순간이 든 칸은 넣지 않는다.
     * @param ambient 그날 밤 주변 진동 크기([MovementFilter.ambientLevel]).
     * @return 끈 뒤 측정한 것이 없으면 null.
     */
    fun evaluate(after: List<NightEpoch>, alarmOffAt: Long, ambient: Int): PostAlarmReport? {
        val post = after.filter { it.start >= alarmOffAt }
        if (post.isEmpty()) return null
        val watchedMs = post.last().start + EPOCH_MS - alarmOffAt
        val watched = (watchedMs / 60_000).toInt()

        post.firstOrNull { isUp(it, alarmOffAt) }?.let { up ->
            return PostAlarmReport(PostAlarmOutcome.GOT_UP, watched, ((up.start - alarmOffAt) / 60_000).toInt())
        }
        // 다 지켜보기 전에 끝났다 = 사용자가 측정을 직접 끝냈다 = 깨어 있다.
        if (watched < MIN_WATCH_MINUTES) return PostAlarmReport(PostAlarmOutcome.GOT_UP, watched, watched, byStop = true)

        val judged = post.filter { it.start >= alarmOffAt + GRACE_MS }
        val own = judged.map { MovementFilter.own(it, ambient) }
        val leaving = judged.indices.filter { judged[it].start < alarmOffAt + LEAVING_MS }
        val bigAtFirst = leaving.count { own[it] >= SmartWake.BIG_SPIKES }
        val pointsAfterLeaving = own.drop(leaving.size).sumOf(SmartWake::points)
        val lastPoints = own.takeLast(QUIET_EPOCHS).sumOf(SmartWake::points)
        val outcome = when {
            bigAtFirst >= 2 && pointsAfterLeaving <= QUIET_MAX_POINTS -> PostAlarmOutcome.LEFT_PHONE
            lastPoints <= QUIET_MAX_POINTS -> PostAlarmOutcome.BACK_ASLEEP
            else -> PostAlarmOutcome.RESTLESS
        }
        return PostAlarmReport(outcome, watched)
    }
}
