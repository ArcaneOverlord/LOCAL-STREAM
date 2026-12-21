package com.arcane.localstream.saf

import android.content.ContentResolver
import android.content.Context
import android.net.Uri
import android.os.ParcelFileDescriptor
import java.io.InputStream
import java.io.OutputStream

class SafStreamSource(private val context: Context) {

    private val resolver: ContentResolver
        get() = context.contentResolver

    fun openReadStream(documentUri: Uri): InputStream? =
        resolver.openInputStream(documentUri)

    fun openReadDescriptor(documentUri: Uri): ParcelFileDescriptor? =
        resolver.openFileDescriptor(documentUri, "r")

    /**
     * Streams [offset]..([offset] + [length] - 1) in bounded [bufferSize] chunks (default 64 KB).
     * Returns total bytes written.
     */
    fun streamRange(
        documentUri: Uri,
        offset: Long,
        length: Long,
        output: OutputStream,
        bufferSize: Int = 64 * 1024
    ): Long {
        if (offset < 0L || length <= 0L) return 0L

        val input = openReadStream(documentUri) ?: return 0L
        input.use { stream ->
            var remainingToSkip = offset
            while (remainingToSkip > 0L) {
                val skipped = stream.skip(remainingToSkip)
                if (skipped <= 0L) {
                    val buf = ByteArray(minOf(bufferSize.toLong(), remainingToSkip).toInt())
                    val read = stream.read(buf)
                    if (read <= 0) return 0L
                    remainingToSkip -= read.toLong()
                } else {
                    remainingToSkip -= skipped
                }
            }

            val buffer = ByteArray(bufferSize)
            var bytesRemaining = length
            var totalWritten = 0L

            while (bytesRemaining > 0L) {
                val toRead = minOf(buffer.size.toLong(), bytesRemaining).toInt()
                val read = stream.read(buffer, 0, toRead)
                if (read <= 0) break
                output.write(buffer, 0, read)
                bytesRemaining -= read.toLong()
                totalWritten += read.toLong()
            }
            output.flush()
            return totalWritten
        }
    }
}
