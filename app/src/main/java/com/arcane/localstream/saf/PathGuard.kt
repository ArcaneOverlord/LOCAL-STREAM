package com.arcane.localstream.saf

sealed interface PathGuardResult {
    data class Valid(val normalizedPath: String, val segments: List<String>) : PathGuardResult
    data class Rejected(val reason: String) : PathGuardResult
}

/** Validates paths already URL-decoded by Ktor; never decodes or silently rewrites SAF names. */
object PathGuard {
    private val encodedDangerousOctet = Regex("(?i)%(?:2e|2f|5c|00|25)")
    private val drivePrefix = Regex("^[A-Za-z]:")

    fun normalizeRelativePath(rawPath: String?): PathGuardResult {
        if (rawPath == null || rawPath.isEmpty()) return PathGuardResult.Valid("", emptyList())
        if (rawPath.length > 4096) return PathGuardResult.Rejected("Path exceeds maximum length")
        if (rawPath.startsWith('/')) return PathGuardResult.Rejected("Absolute paths are forbidden")
        if (rawPath.contains('\u0000') || rawPath.contains('\\')) return PathGuardResult.Rejected("Null bytes and backslashes are forbidden")
        if (encodedDangerousOctet.containsMatchIn(rawPath)) return PathGuardResult.Rejected("Ambiguous encoded path octet")
        if (rawPath.contains("://") || drivePrefix.containsMatchIn(rawPath)) return PathGuardResult.Rejected("Scheme or drive prefix is forbidden")
        val segments = rawPath.split('/')
        if (segments.any { it.isEmpty() }) return PathGuardResult.Rejected("Empty path segments are forbidden")
        if (segments.any { it == "." || it == ".." }) return PathGuardResult.Rejected("Dot segments are forbidden")
        if (segments.any { it.length > 255 }) return PathGuardResult.Rejected("Path segment exceeds maximum length")
        return PathGuardResult.Valid(rawPath, segments)
    }

    /** Returns nearest ancestor folder paths, most-specific first, ending at root. */
    fun ancestorPaths(normalizedPath: String): List<String> {
        if (normalizedPath.isEmpty()) return listOf("")
        val parts = normalizedPath.split('/')
        val result = ArrayList<String>(parts.size)
        for (i in (parts.size - 1) downTo 1) result.add(parts.subList(0, i).joinToString("/"))
        result.add("")
        return result
    }
}