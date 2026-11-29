package com.iptvisor.app.platform

import android.annotation.SuppressLint
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.RequiresApi
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.security.MessageDigest
import java.text.DateFormat
import java.util.Date

actual fun currentTimeMillis(): Long = System.currentTimeMillis()

actual fun sha256Hex(input: String): String {
    val digest = MessageDigest.getInstance("SHA-256")
        .digest(input.toByteArray(Charsets.UTF_8))
    return digest.joinToString("") { "%02x".format(it) }
}

actual fun urlEncode(value: String): String = Uri.encode(value)

actual fun urlDecode(value: String): String = Uri.decode(value)

actual fun formatTimestamp(epochMillis: Long): String =
    DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT)
        .format(Date(epochMillis))

class AndroidFileIO(private val context: Context) : PlatformFileIO {

    override suspend fun readText(uri: String): String = withContext(Dispatchers.IO) {
        val parsed = Uri.parse(uri)
        context.contentResolver.openInputStream(parsed)?.bufferedReader(Charsets.UTF_8)?.use {
            it.readText()
        } ?: error("No se pudo leer el archivo seleccionado.")
    }

    override suspend fun writeText(uri: String, content: String) {
        withContext(Dispatchers.IO) {
            val parsed = Uri.parse(uri)
            context.contentResolver.openOutputStream(parsed)?.use { out ->
                out.write(content.toByteArray(Charsets.UTF_8))
                out.flush()
            } ?: error("No se pudo abrir el archivo de destino.")
        }
    }

    override suspend fun autoSaveBackup(filename: String, json: String) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return
        autoSaveToDownloadsQ(filename, json)
    }

    @RequiresApi(Build.VERSION_CODES.Q)
    @SuppressLint("NewApi")
    private suspend fun autoSaveToDownloadsQ(filename: String, json: String) {
        withContext(Dispatchers.IO) {
            runCatching {
                val resolver = context.contentResolver
                val collection = MediaStore.Downloads.EXTERNAL_CONTENT_URI
                val relativePath = "${Environment.DIRECTORY_DOWNLOADS}/IPTVisor"

                resolver.delete(
                    collection,
                    "${MediaStore.Downloads.DISPLAY_NAME} = ? AND ${MediaStore.Downloads.RELATIVE_PATH} LIKE ?",
                    arrayOf(filename, "%IPTVisor%"),
                )

                val values = ContentValues().apply {
                    put(MediaStore.Downloads.DISPLAY_NAME, filename)
                    put(MediaStore.Downloads.MIME_TYPE, "application/json")
                    put(MediaStore.Downloads.RELATIVE_PATH, relativePath)
                    put(MediaStore.Downloads.IS_PENDING, 1)
                }

                val itemUri = resolver.insert(collection, values) ?: return@runCatching
                resolver.openOutputStream(itemUri)?.use { out ->
                    out.write(json.toByteArray(Charsets.UTF_8))
                    out.flush()
                }
                values.clear()
                values.put(MediaStore.Downloads.IS_PENDING, 0)
                resolver.update(itemUri, values, null, null)
            }
        }
    }
}

@Composable
actual fun rememberOpenFileLauncher(
    mimeTypes: List<String>,
    onFileSelected: (String?) -> Unit,
): () -> Unit {
    val context = LocalContext.current
    val launcher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument(),
    ) { uri ->
        if (uri != null) {
            try {
                context.contentResolver.takePersistableUriPermission(
                    uri,
                    Intent.FLAG_GRANT_READ_URI_PERMISSION,
                )
            } catch (_: SecurityException) {
                // Provider may not grant persistable permission.
            }
            onFileSelected(uri.toString())
        } else {
            onFileSelected(null)
        }
    }
    return { launcher.launch(mimeTypes.toTypedArray()) }
}

@Composable
actual fun rememberCreateFileLauncher(
    suggestedFilename: String,
    mimeType: String,
    onDestinationSelected: (String?) -> Unit,
): () -> Unit {
    val launcher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument(mimeType),
    ) { uri ->
        onDestinationSelected(uri?.toString())
    }
    return { launcher.launch(suggestedFilename) }
}
