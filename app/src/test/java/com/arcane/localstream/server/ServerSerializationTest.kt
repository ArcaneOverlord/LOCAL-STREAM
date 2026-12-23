package com.arcane.localstream.server

import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Test

class ServerSerializationTest {
    private val json = Json { ignoreUnknownKeys = true }

    @Test fun treeResponseRoundTripsThroughKtorJsonModel() {
        val original = TreeResponseDto(
            shareId = "share_test",
            alias = "Test share",
            items = listOf(
                TreeItemDto(
                    relativePath = "folder/photo one.jpg",
                    name = "photo one.jpg",
                    mimeType = "image/jpeg",
                    isDirectory = false,
                    sizeBytes = 1234L,
                    lastModifiedEpochMs = 5678L
                )
            ),
            totalItems = 1,
            nextOffset = null,
            scanTruncated = false,
            truncationReason = null
        )
        val encoded = json.encodeToString(original)
        val decoded = json.decodeFromString<TreeResponseDto>(encoded)
        assertEquals(original, decoded)
    }

    @Test fun errorResponsesHaveGeneratedSerializers() {
        val original = ErrorResponseDto("DENY_AUTH", "Authentication required")
        assertEquals(original, json.decodeFromString<ErrorResponseDto>(json.encodeToString(original)))
    }
}
