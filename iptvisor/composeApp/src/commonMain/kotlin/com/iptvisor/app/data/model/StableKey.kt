package com.iptvisor.app.data.model

import com.iptvisor.app.platform.sha256Hex

/** Generates deterministic keys for streams across playlist refreshes. */
object StableKey {

    fun forXtream(type: ContentType, streamId: String): String =
        "xtream:${type.name}:$streamId"

    fun forM3u(name: String, url: String): String =
        "m3u:" + sha256Hex("$name|$url")
}
