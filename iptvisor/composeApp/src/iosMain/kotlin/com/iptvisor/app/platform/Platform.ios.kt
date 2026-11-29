@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package com.iptvisor.app.platform

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.usePinned
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.withContext
import platform.CoreCrypto.CC_SHA256
import platform.CoreCrypto.CC_SHA256_DIGEST_LENGTH
import platform.Foundation.NSCharacterSet
import platform.Foundation.NSDate
import platform.Foundation.NSDateFormatter
import platform.Foundation.NSDateFormatterShortStyle
import platform.Foundation.NSDocumentDirectory
import platform.Foundation.NSFileManager
import platform.Foundation.NSString
import platform.Foundation.NSURL
import platform.Foundation.NSUTF8StringEncoding
import platform.Foundation.NSUserDomainMask
import platform.Foundation.URLByAppendingPathComponent
import platform.Foundation.create
import platform.Foundation.dateWithTimeIntervalSince1970
import platform.Foundation.stringByAddingPercentEncodingWithAllowedCharacters
import platform.Foundation.stringByRemovingPercentEncoding
import platform.Foundation.stringWithContentsOfURL
import platform.Foundation.timeIntervalSince1970
import platform.Foundation.writeToURL
import platform.UIKit.UIApplication
import platform.UIKit.UIDocumentPickerDelegateProtocol
import platform.UIKit.UIDocumentPickerViewController
import platform.UIKit.UIViewController
import platform.UniformTypeIdentifiers.UTTypeData
import platform.UniformTypeIdentifiers.UTTypeItem
import platform.UniformTypeIdentifiers.UTTypeJSON
import platform.darwin.NSObject

actual fun currentTimeMillis(): Long = (NSDate().timeIntervalSince1970 * 1000.0).toLong()

actual fun sha256Hex(input: String): String {
    val bytes = input.encodeToByteArray()
    val digest = UByteArray(CC_SHA256_DIGEST_LENGTH)
    bytes.usePinned { inputPinned ->
        digest.usePinned { digestPinned ->
            val ptr = if (bytes.isEmpty()) null else inputPinned.addressOf(0)
            CC_SHA256(ptr, bytes.size.toUInt(), digestPinned.addressOf(0))
        }
    }
    return digest.joinToString("") { byte ->
        val hex = byte.toInt().toString(16)
        if (hex.length == 1) "0$hex" else hex
    }
}

actual fun urlEncode(value: String): String {
    val allowed = NSCharacterSet.URLPathAllowedCharacterSet
    val ns = NSString.create(string = value)
    return ns.stringByAddingPercentEncodingWithAllowedCharacters(allowed) ?: value
}

actual fun urlDecode(value: String): String {
    val ns = NSString.create(string = value)
    return ns.stringByRemovingPercentEncoding ?: value
}

actual fun formatTimestamp(epochMillis: Long): String {
    val date = NSDate.dateWithTimeIntervalSince1970(epochMillis.toDouble() / 1000.0)
    val formatter = NSDateFormatter().apply {
        dateStyle = NSDateFormatterShortStyle
        timeStyle = NSDateFormatterShortStyle
    }
    return formatter.stringFromDate(date)
}

class IosFileIO : PlatformFileIO {

    override suspend fun readText(uri: String): String = withContext(Dispatchers.IO) {
        val url = NSURL.URLWithString(uri) ?: NSURL.fileURLWithPath(uri)
        val accessed = url.startAccessingSecurityScopedResource()
        try {
            NSString.stringWithContentsOfURL(url, NSUTF8StringEncoding, null)
                ?: error("No se pudo leer el archivo seleccionado.")
        } finally {
            if (accessed) url.stopAccessingSecurityScopedResource()
        }
    }

    override suspend fun writeText(uri: String, content: String) {
        withContext(Dispatchers.IO) {
            val url = NSURL.URLWithString(uri) ?: NSURL.fileURLWithPath(uri)
            val accessed = url.startAccessingSecurityScopedResource()
            try {
                val ns = NSString.create(string = content)
                val ok = ns.writeToURL(url, atomically = true, encoding = NSUTF8StringEncoding, error = null)
                if (!ok) error("No se pudo escribir el archivo de destino.")
            } finally {
                if (accessed) url.stopAccessingSecurityScopedResource()
            }
        }
    }

    override suspend fun autoSaveBackup(filename: String, json: String) {
        withContext(Dispatchers.IO) {
            runCatching {
                val fm = NSFileManager.defaultManager
                val docs = fm.URLsForDirectory(NSDocumentDirectory, NSUserDomainMask).firstOrNull() as? NSURL
                    ?: return@runCatching
                val folder = docs.URLByAppendingPathComponent("IPTVisor") ?: return@runCatching
                fm.createDirectoryAtURL(folder, withIntermediateDirectories = true, attributes = null, error = null)
                val fileUrl = folder.URLByAppendingPathComponent(filename) ?: return@runCatching
                val ns = NSString.create(string = json)
                ns.writeToURL(fileUrl, atomically = true, encoding = NSUTF8StringEncoding, error = null)
            }
        }
    }
}

private class PickerDelegate(
    private val onResult: (String?) -> Unit,
) : NSObject(), UIDocumentPickerDelegateProtocol {
    override fun documentPicker(
        controller: UIDocumentPickerViewController,
        didPickDocumentsAtURLs: List<*>,
    ) {
        val url = didPickDocumentsAtURLs.firstOrNull() as? NSURL
        onResult(url?.absoluteString)
    }

    override fun documentPickerWasCancelled(controller: UIDocumentPickerViewController) {
        onResult(null)
    }
}

private var activePickerDelegate: PickerDelegate? = null

private fun topViewController(): UIViewController? {
    val root = UIApplication.sharedApplication.keyWindow?.rootViewController ?: return null
    var current: UIViewController = root
    while (current.presentedViewController != null) {
        current = current.presentedViewController!!
    }
    return current
}

@Composable
actual fun rememberOpenFileLauncher(
    mimeTypes: List<String>,
    onFileSelected: (String?) -> Unit,
): () -> Unit {
    return remember(mimeTypes) {
        {
            val types = if (mimeTypes.any { it.contains("json") }) {
                listOf(UTTypeJSON, UTTypeItem)
            } else {
                listOf(UTTypeItem, UTTypeData)
            }
            val picker = UIDocumentPickerViewController(forOpeningContentTypes = types, asCopy = true)
            val delegate = PickerDelegate { uri ->
                activePickerDelegate = null
                onFileSelected(uri)
            }
            activePickerDelegate = delegate
            picker.delegate = delegate
            topViewController()?.presentViewController(picker, animated = true, completion = null)
        }
    }
}

@Composable
actual fun rememberCreateFileLauncher(
    suggestedFilename: String,
    mimeType: String,
    onDestinationSelected: (String?) -> Unit,
): () -> Unit {
    return remember(suggestedFilename) {
        {
            val fm = NSFileManager.defaultManager
            val tempUrl = fm.temporaryDirectory.URLByAppendingPathComponent(suggestedFilename)
            if (tempUrl != null) {
                NSString.create(string = "{}").writeToURL(
                    tempUrl,
                    atomically = true,
                    encoding = NSUTF8StringEncoding,
                    error = null,
                )
                val picker = UIDocumentPickerViewController(forExportingURLs = listOf(tempUrl), asCopy = true)
                val delegate = PickerDelegate { uri ->
                    activePickerDelegate = null
                    onDestinationSelected(uri)
                }
                activePickerDelegate = delegate
                picker.delegate = delegate
                topViewController()?.presentViewController(picker, animated = true, completion = null)
            } else {
                onDestinationSelected(null)
            }
        }
    }
}
