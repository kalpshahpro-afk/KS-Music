package com.example

import com.example.update.AppVersionComparator
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class Phase7AppUpdateTest {

    @Test
    fun versionComparisonHandlesNumericMultiDigitSegmentsAndVPrefix() {
        assertTrue("1.0.10 must be newer than 1.0.9", AppVersionComparator.isNewer("1.0.10", "1.0.9"))
        assertTrue("v1.0.10 must be newer than 1.0.9", AppVersionComparator.isNewer("v1.0.10", "1.0.9"))
        assertTrue("1.1.0 must be newer than 1.0.10", AppVersionComparator.isNewer("1.1.0", "1.0.10"))
        assertTrue("V2.0.0 must be newer than v1.9.99", AppVersionComparator.isNewer("V2.0.0", "v1.9.99"))
        assertTrue("1.0.1 must be newer than 2-part 1.0", AppVersionComparator.isNewer("v1.0.1", "1.0"))
        assertTrue("1.1.0 must be newer than 1.0", AppVersionComparator.isNewer("v1.1.0", "1.0"))
    }

    @Test
    fun versionComparisonRejectsEqualOrOlderVersions() {
        assertFalse("Equal versions must not be newer", AppVersionComparator.isNewer("v1.0.0", "1.0"))
        assertFalse("Equal versions with v prefix must not be newer", AppVersionComparator.isNewer("v1.0.10", "1.0.10"))
        assertFalse("Older patch must not be newer", AppVersionComparator.isNewer("v1.0.9", "1.0.10"))
        assertFalse("Older minor must not be newer", AppVersionComparator.isNewer("v1.0.99", "1.1.0"))
        assertEquals(0, AppVersionComparator.compare("v1.2.0", "1.2"))
        assertNull(AppVersionComparator.compare("not-a-version", "1.0.0"))
    }

    @Test
    fun sha256DigestVerificationHandlesPrefixedRawAndAbsentDigests() {
        val sampleHash = "a".repeat(64)
        assertTrue(AppVersionComparator.verifySha256Digest(sampleHash, "sha256:$sampleHash"))
        assertTrue(AppVersionComparator.verifySha256Digest(sampleHash.uppercase(), "sha256:$sampleHash"))
        assertFalse(AppVersionComparator.verifySha256Digest("b".repeat(64), "sha256:$sampleHash"))
        // When GitHub release asset omits digest, verification passes gracefully
        assertTrue(AppVersionComparator.verifySha256Digest(sampleHash, null))
        assertTrue(AppVersionComparator.verifySha256Digest(sampleHash, ""))
    }
}
