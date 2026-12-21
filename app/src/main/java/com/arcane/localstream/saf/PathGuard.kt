package com.arcane.localstream.saf

import java.net.URLDecoder
import java.nio.charset.StandardCharsets

sealed interface PathGuardResult {
    data class Valid(val normalizedPath: String, val segments: List<String>) : PathGuardResult
    data class Rejected(val reason: String) : PathGuardResult
}

object PathGuard {

    private val traversalTokens = listOf("..", "%2e%2e", "%2e.", ".%2e")

    /**
     * Normalizes a client-supplied relative path (e.g. "videos/clip.mp4" or "" for root).
     * Rejects traversal sequences, null bytes, backslashes, encoded slashes, and drive prefixes.
     */
    fun normalizeRelativePath(rawPath: String?): PathGuardResult {
        if (rawPath == null) {
            return PathGuardResult.Valid(normalizedPath = "", segments = emptyList())
        }

        val trimmed = rawPath.trim()
        if (trimmed.isEmpty() || trimmed == "/") {
            return PathGuardResult.Valid(normalizedPath = "", segments = emptyList())
        }

        if (trimmed.contains('\u0000') || trimmed.contains('\\')) {
            return PathGuardResult.Rejected("Null byte or backslash forbidden")
        }

        val lower = trimmed.lowercase()
        if (traversalTokens.any { lower.contains(it) }) {
            return PathGuardResult.Rejected("Traversal sequence detected")
        }

        val decoded = try {
            URLDecoder.decode(trimmed, StandardCharsets.UTF_8.name())
        } catch (_: IllegalArgumentException) {
            return PathGuardResult.Rejected("Malformed percent-encoding")
        }

        if (decoded.contains('\u0000') || decoded.contains('\\') || decoded.contains("..")) {
            return PathGuardResult.Rejected("Decoded path contains forbidden token")
        }

        // Reject Windows/URI scheme-like prefixes
        if (decoded.contains("://") || Regex("^[A-Za-z]:").containsMatchIn(decoded)) {
            return PathGuardResult.Rejected("Scheme or drive prefix forbidden")
        }

        val rawSegments = decoded.split('/')
        val cleanSegments = ArrayList<String>(rawSegments.size)

        for (segment in rawSegments) {
            if (segment.isEmpty() || segment == ".") {
                continue
            }
            if (segment == ".." || segment.contains('\u0000')) {
                return PathGuardResult.Rejected("Invalid path segment")
            }
            cleanSegments.add(segment)
        }

        val normalized = cleanSegments.joinToString("/")
        return PathGuardResult.Valid(normalizedPath = normalized, segments = cleanSegments)
    }

    /**
     * Returns the nearest ancestor folder paths from most-specific to root (""),
     * used by PolicyEngine for rule precedence.
     */
    fun ancestorPaths(normalizedPath: String): List<String> {
        if (normalizedPath.isEmpty()) return listOf("")
        val parts = normalizedPath.split('/')
        val result = ArrayList<String>(parts.size)
        for (i in (parts.size - 1) downTo 1) {
            result.add(parts.subList(0, i).joinToString("/"))
        }
        result.add("")
        return result
    }
}
