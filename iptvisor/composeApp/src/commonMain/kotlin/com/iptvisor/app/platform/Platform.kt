package com.iptvisor.app.platform

import androidx.compose.runtime.Composable

/** Returns current epoch time in milliseconds. */
expect fun currentTimeMillis(): Long

/** Returns lowercase hex SHA-256 digest of the UTF-8 bytes of [input]. */
expect fun sha256Hex(input: String): String

/** Percent-encodes [value] for safe inclusion in a navigation route segment. */
expect fun urlEncode(value: String): String

/** Decodes a percent-encoded navigation route segment. */
expect fun urlDecode(value: String): String

/** Formats an epoch millisecond timestamp as a short localized date/time string. */
expect fun formatTimestamp(epochMillis: Long): String

/** Platform-specific file/URI text I/O and automatic backup storage. */
interface PlatformFileIO {
    suspend fun readText(uri: String): String
    suspend fun writeText(uri: String, content: String)
    suspend fun autoSaveBackup(filename: String, json: String)
}

/**
 * Remembers a launcher that opens a system file picker for reading a file
 * and invokes [onFileSelected] with the chosen URI/path string, or `null` if cancelled.
 */
@Composable
expect fun rememberOpenFileLauncher(
    mimeTypes: List<String>,
    onFileSelected: (String?) -> Unit,
): () -> Unit

/**
 * Remembers a launcher that opens a system save-file dialog (or share/export sheet on iOS)
 * for writing [suggestedFilename] and invokes [onDestinationSelected] with the target URI/path.
 */
@Composable
expect fun rememberCreateFileLauncher(
    suggestedFilename: String,
    mimeType: String,
    onDestinationSelected: (String?) -> Unit,
): () -> Unit
