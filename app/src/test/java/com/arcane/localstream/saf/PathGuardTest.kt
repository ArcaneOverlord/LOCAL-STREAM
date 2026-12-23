package com.arcane.localstream.saf

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PathGuardTest {
    @Test fun acceptsRootAndOrdinaryRelativePaths() {
        assertEquals("", (PathGuard.normalizeRelativePath(null) as PathGuardResult.Valid).normalizedPath)
        assertEquals("", (PathGuard.normalizeRelativePath("") as PathGuardResult.Valid).normalizedPath)
        val result = PathGuard.normalizeRelativePath("Music/live set/track 01.mp3")
        assertTrue(result is PathGuardResult.Valid)
        assertEquals(listOf("Music", "live set", "track 01.mp3"), (result as PathGuardResult.Valid).segments)
    }

    @Test fun preservesLiteralPlusAndUnicode() {
        val result = PathGuard.normalizeRelativePath("Café/rock+roll/東京.mp3")
        assertTrue(result is PathGuardResult.Valid)
        assertEquals("Café/rock+roll/東京.mp3", (result as PathGuardResult.Valid).normalizedPath)
    }

    @Test fun rejectsTraversalAndDotSegments() {
        listOf("../secret", "a/../secret", ".", "a/./b", "%2e%2e/secret", "%2E./secret")
            .forEach { assertTrue("$it should be rejected", PathGuard.normalizeRelativePath(it) is PathGuardResult.Rejected) }
    }

    @Test fun rejectsAbsoluteAndAmbiguousSeparators() {
        listOf("/etc/passwd", "a//b", "a/", "a%2fb", "a%5Cb", "%252e%252e/secret", "a%252fb")
            .forEach { assertTrue("$it should be rejected", PathGuard.normalizeRelativePath(it) is PathGuardResult.Rejected) }
    }

    @Test fun rejectsNullBytesBackslashesAndForeignPrefixes() {
        listOf("a\u0000b", "a\\b", "C:/secret", "file://host/path")
            .forEach { assertTrue("$it should be rejected", PathGuard.normalizeRelativePath(it) is PathGuardResult.Rejected) }
    }

    @Test fun rejectsExcessivePathAndSegmentLengths() {
        assertTrue(PathGuard.normalizeRelativePath("a".repeat(4097)) is PathGuardResult.Rejected)
        assertTrue(PathGuard.normalizeRelativePath("a".repeat(256)) is PathGuardResult.Rejected)
    }

    @Test fun ancestorPathsRemainMostSpecificFirst() {
        assertEquals(listOf("a/b", "a", ""), PathGuard.ancestorPaths("a/b/c.txt"))
    }
}
