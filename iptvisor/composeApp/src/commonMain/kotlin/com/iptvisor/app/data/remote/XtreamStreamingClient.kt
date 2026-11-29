package com.iptvisor.app.data.remote

import com.iptvisor.app.data.local.CategoryEntity
import com.iptvisor.app.data.local.PlaylistEntity
import com.iptvisor.app.data.local.StreamEntity
import com.iptvisor.app.data.model.ContentType
import com.iptvisor.app.data.model.SeriesEpisode
import com.iptvisor.app.data.model.SeriesInfo
import com.iptvisor.app.data.model.SeriesSeason
import com.iptvisor.app.data.model.StableKey
import com.iptvisor.app.platform.currentTimeMillis
import io.ktor.client.request.get
import io.ktor.client.request.parameter
import io.ktor.client.statement.bodyAsText
import io.ktor.http.isSuccess
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull

/**
 * Multiplatform Xtream Codes API client using Ktor and lenient `kotlinx.serialization` JSON parsing.
 */
class XtreamStreamingClient(
    private val httpClientFactory: HttpClientFactory,
) {

    private val json = Json {
        isLenient = true
        ignoreUnknownKeys = true
    }

    /**
     * Fetches categories for [playlist] and [type].
     */
    suspend fun fetchCategories(
        playlist: PlaylistEntity,
        type: ContentType,
    ): List<CategoryEntity> = withContext(Dispatchers.IO) {
        val action = when (type) {
            ContentType.LIVE -> "get_live_categories"
            ContentType.VOD -> "get_vod_categories"
            ContentType.SERIES -> "get_series_categories"
        }
        val root = executeJson(playlist, action)
        val array = root as? JsonArray ?: return@withContext emptyList()
        val now = currentTimeMillis()
        val result = ArrayList<CategoryEntity>(array.size)

        for (element in array) {
            val obj = element as? JsonObject ?: continue
            val categoryId = obj.str("category_id")
            val name = obj.str("category_name")
            if (categoryId.isNotEmpty()) {
                result.add(
                    CategoryEntity(
                        playlistId = playlist.id,
                        categoryId = categoryId,
                        name = name.ifBlank { categoryId },
                        type = type,
                        isFavorite = false,
                        isLoaded = false,
                        lastUpdated = now,
                    ),
                )
            }
        }
        result
    }

    /**
     * Streams items for [playlist] and [type] (optionally filtered by [categoryId])
     * and invokes [onBatch] for every [batchSize] parsed [StreamEntity] items.
     */
    suspend fun streamStreams(
        playlist: PlaylistEntity,
        type: ContentType,
        categoryId: String?,
        batchSize: Int = 1000,
        onBatch: suspend (List<StreamEntity>) -> Unit,
    ) = withContext(Dispatchers.IO) {
        val action = when (type) {
            ContentType.LIVE -> "get_live_streams"
            ContentType.VOD -> "get_vod_streams"
            ContentType.SERIES -> "get_series"
        }
        val extra = if (categoryId != null) mapOf("category_id" to categoryId) else emptyMap()
        val root = executeJson(playlist, action, extra)
        val array = root as? JsonArray ?: return@withContext
        val batch = ArrayList<StreamEntity>(batchSize)

        for (element in array) {
            val obj = element as? JsonObject ?: continue
            val streamId = obj.str("stream_id").ifEmpty { obj.str("series_id") }
            if (streamId.isEmpty()) continue

            val name = obj.str("name")
            val logoUrl = obj.str("stream_icon").ifEmpty { obj.str("cover") }
            val parsedCategoryId = obj.str("category_id")
            val containerExt = obj.str("container_extension")

            batch.add(
                StreamEntity(
                    playlistId = playlist.id,
                    categoryId = parsedCategoryId.ifBlank { categoryId.orEmpty() },
                    streamId = streamId,
                    stableKey = StableKey.forXtream(type, streamId),
                    name = name,
                    streamUrl = "",
                    logoUrl = logoUrl,
                    containerExtension = containerExt,
                    type = type,
                ),
            )

            if (batch.size >= batchSize) {
                onBatch(batch.toList())
                batch.clear()
            }
        }

        if (batch.isNotEmpty()) {
            onBatch(batch.toList())
        }
    }

    /**
     * Fetches series metadata and season/episode breakdown for [seriesId].
     */
    suspend fun fetchSeriesInfo(
        playlist: PlaylistEntity,
        seriesId: String,
    ): SeriesInfo = withContext(Dispatchers.IO) {
        val root = executeJson(playlist, "get_series_info", mapOf("series_id" to seriesId))
        val obj = root as? JsonObject
        val infoObj = obj?.get("info") as? JsonObject
        val title = infoObj?.str("name").orEmpty()
        val coverUrl = infoObj?.str("cover").orEmpty()
        val plot = infoObj?.str("plot").orEmpty()

        val seasonsMap = LinkedHashMap<Int, MutableList<SeriesEpisode>>()
        val episodesObj = obj?.get("episodes") as? JsonObject
        episodesObj?.forEach { (seasonKeyRaw, seasonElement) ->
            val seasonKey = seasonKeyRaw.toIntOrNull()
            val epsArray = seasonElement as? JsonArray ?: return@forEach
            for (epElement in epsArray) {
                val epObj = epElement as? JsonObject ?: continue
                val id = epObj.str("id")
                if (id.isEmpty()) continue
                val episodeNum = epObj.int("episode_num", 0)
                val epTitle = epObj.str("title")
                val containerExt = epObj.str("container_extension")
                val season = epObj.int("season", seasonKey ?: 1)

                seasonsMap.getOrPut(season) { ArrayList() }.add(
                    SeriesEpisode(
                        id = id,
                        episodeNum = episodeNum,
                        title = epTitle,
                        containerExtension = containerExt,
                        season = season,
                    ),
                )
            }
        }

        val seasons = seasonsMap.entries
            .sortedBy { it.key }
            .map { (seasonNum, eps) ->
                SeriesSeason(
                    seasonNumber = seasonNum,
                    name = "Season $seasonNum",
                    episodes = eps.sortedBy { it.episodeNum },
                )
            }

        SeriesInfo(
            title = title,
            coverUrl = coverUrl,
            plot = plot,
            seasons = seasons,
        )
    }

    private suspend fun executeJson(
        playlist: PlaylistEntity,
        action: String,
        extraParams: Map<String, String> = emptyMap(),
    ): JsonElement {
        val base = StreamUrlBuilder.normalizeBaseUrl(playlist.serverUrl)
        val client = httpClientFactory.clientWithUserAgent(playlist.userAgent)
        val response = client.get("$base/player_api.php") {
            parameter("username", playlist.username)
            parameter("password", playlist.password)
            parameter("action", action)
            extraParams.forEach { (key, value) ->
                parameter(key, value)
            }
        }
        if (!response.status.isSuccess()) {
            throw IllegalStateException("Xtream API request failed: HTTP ${response.status.value}")
        }
        val bodyText = response.bodyAsText()
        if (bodyText.isBlank()) {
            throw IllegalStateException("Empty Xtream API response body")
        }
        return json.parseToJsonElement(bodyText)
    }

    private fun JsonObject.str(key: String): String {
        val element = this[key] ?: return ""
        if (element is JsonNull) return ""
        val primitive = element as? JsonPrimitive ?: return ""
        return primitive.contentOrNull ?: primitive.booleanOrNull?.toString() ?: ""
    }

    private fun JsonObject.int(key: String, fallback: Int): Int {
        val element = this[key] ?: return fallback
        if (element is JsonNull) return fallback
        val primitive = element as? JsonPrimitive ?: return fallback
        return primitive.intOrNull
            ?: primitive.doubleOrNull?.toInt()
            ?: primitive.contentOrNull?.trim()?.toIntOrNull()
            ?: fallback
    }
}
