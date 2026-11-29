package com.iptvisor.app.data.backup

import com.iptvisor.app.data.model.ContentType
import com.iptvisor.app.data.model.PlaylistType
import com.iptvisor.app.platform.currentTimeMillis
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

@Serializable
data class BackupCategoryFav(
    val type: ContentType,
    val categoryId: String,
)

@Serializable
data class BackupFavoriteStream(
    val stableKey: String,
    val streamId: String,
    val name: String,
    val logoUrl: String = "",
    val streamUrl: String,
    val containerExtension: String = "",
    val type: ContentType,
)

@Serializable
data class BackupPlaylist(
    val name: String,
    val type: PlaylistType,
    val serverUrl: String = "",
    val username: String = "",
    val password: String = "",
    val m3uUri: String = "",
    val userAgent: String = "",
    val favoriteCategories: List<BackupCategoryFav> = emptyList(),
    val favoriteStreams: List<BackupFavoriteStream> = emptyList(),
)

@Serializable
data class BackupPayload(
    val version: Int = 1,
    val exportedAt: Long = currentTimeMillis(),
    val playlists: List<BackupPlaylist> = emptyList(),
)

/**
 * Handles JSON serialization of playlist configurations and favorites
 * so backups are interoperable between Android and iOS.
 */
object ConfigBackupManager {

    const val BACKUP_FILENAME = "iptvisor-backup.json"

    private val json = Json {
        prettyPrint = true
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    fun serialize(playlists: List<BackupPlaylist>): String =
        json.encodeToString(BackupPayload.serializer(), BackupPayload(playlists = playlists))

    fun deserialize(rawJson: String): BackupPayload =
        json.decodeFromString(BackupPayload.serializer(), rawJson)
}
