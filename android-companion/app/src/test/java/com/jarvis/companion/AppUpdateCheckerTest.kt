package com.jarvis.companion

import com.jarvis.companion.update.VersionComparator
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AppUpdateCheckerTest {

    @Test
    fun parseVersion_handlesVPrefixAndInvalidTags() {
        assertEquals(listOf(1, 0, 45), VersionComparator.parseVersion("v1.0.45"))
        assertEquals(listOf(1, 0, 46), VersionComparator.parseVersion("1.0.46"))
        assertEquals(listOf(1, 0, 46), VersionComparator.parseVersion("v1.0.46-abc1234"))
        assertNull(VersionComparator.parseVersion("latest"))
        assertNull(VersionComparator.parseVersion(""))
    }

    @Test
    fun isNewer_comparesVersionsAccurately() {
        assertTrue(VersionComparator.isNewer("v1.0.46", "1.0.45"))
        assertTrue(VersionComparator.isNewer("v1.1.0", "1.0.99"))
        assertTrue(VersionComparator.isNewer("2.0.0", "1.99.99"))
        assertFalse(VersionComparator.isNewer("v1.0.45", "1.0.45"))
        assertFalse(VersionComparator.isNewer("v1.0.44", "1.0.45"))
        assertFalse(VersionComparator.isNewer("latest", "1.0.45"))
    }
}
