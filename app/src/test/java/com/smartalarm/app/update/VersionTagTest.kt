package com.smartalarm.app.update

import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class VersionTagTest {
    @Test
    fun laterDateIsNewer() {
        assertTrue(VersionTag.isNewer("2026-11-25", "2026-11-24-2"))
        assertTrue(VersionTag.isNewer("2026-12-01", "2026-11-30"))
        assertTrue(VersionTag.isNewer("2027-01-01", "2026-12-31-3"))
    }

    @Test
    fun secondReleaseOfSameDayIsNewer() {
        assertTrue(VersionTag.isNewer("2026-11-24-2", "2026-11-24"))
        assertTrue(VersionTag.isNewer("2026-11-24-10", "2026-11-24-9"))
    }

    @Test
    fun sameOrOlderIsNotNewer() {
        assertFalse(VersionTag.isNewer("2026-11-24", "2026-11-24"))
        assertFalse(VersionTag.isNewer("2026-11-24", "2026-11-24-2"))
        assertFalse(VersionTag.isNewer("2026-11-21", "2026-11-24-2"))
    }

    @Test
    fun unknownTagsNeverNotify() {
        assertNull(VersionTag.parse("latest"))
        assertFalse(VersionTag.isNewer("beta", "2026-11-24"))
        assertFalse(VersionTag.isNewer("2026-11-25", "0.1"))
    }
}
