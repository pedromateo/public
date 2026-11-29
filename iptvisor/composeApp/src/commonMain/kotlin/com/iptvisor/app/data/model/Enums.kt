package com.iptvisor.app.data.model

import kotlinx.serialization.Serializable

/** Supported playlist source types. */
@Serializable
enum class PlaylistType {
    XTREAM,
    M3U_URL,
    M3U_FILE,
}

/** Supported IPTV content categories. */
@Serializable
enum class ContentType {
    LIVE,
    VOD,
    SERIES,
}
