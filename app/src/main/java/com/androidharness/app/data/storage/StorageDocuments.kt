package com.androidharness.app.data.storage

import android.content.ContentResolver
import android.net.Uri
import android.provider.OpenableColumns
import java.io.ByteArrayOutputStream

/** Bounded reads for files chosen through Android's Storage Access Framework. */
object StorageDocuments {
    const val MAX_TEXT_BYTES = 512L * 1024

    fun displayName(resolver: ContentResolver, uri: Uri): String? =
        runCatching {
            resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
                if (cursor.moveToFirst()) cursor.getString(0) else null
            }
        }.getOrNull()?.take(180)

    fun readBytes(resolver: ContentResolver, uri: Uri, maxBytes: Long): ByteArray {
        require(maxBytes > 0) { "The file size limit must be positive." }
        val input = resolver.openInputStream(uri) ?: error("Could not open the selected file.")
        return input.use { stream ->
            val output = ByteArrayOutputStream()
            val buffer = ByteArray(8_192)
            var total = 0L
            while (true) {
                val read = stream.read(buffer)
                if (read < 0) break
                total += read
                require(total <= maxBytes) { "The selected file is too large." }
                output.write(buffer, 0, read)
            }
            output.toByteArray()
        }
    }

    fun readText(resolver: ContentResolver, uri: Uri, maxBytes: Long = MAX_TEXT_BYTES): String =
        String(readBytes(resolver, uri, maxBytes), Charsets.UTF_8).removePrefix("\uFEFF")
}
