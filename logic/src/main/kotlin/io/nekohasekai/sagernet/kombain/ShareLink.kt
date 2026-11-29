package io.nekohasekai.sagernet.kombain

import java.net.URLDecoder

/** Query fields of a share link (`vless://`, `hysteria2://`, …) without Android. */
object ShareLink {
    data class Parsed(
        val scheme: String,
        val user: String,
        val host: String,
        val port: Int,
        val query: Map<String, String>,
    )

    fun parse(link: String): Parsed {
        val noFrag = link.substringBefore("#")
        val scheme = noFrag.substringBefore("://")
        val rest = noFrag.substringAfter("://")
        val user = rest.substringBefore("@", "")
        val afterUser = if (rest.contains("@")) rest.substringAfter("@") else rest
        val hostPort = afterUser.substringBefore("?")
        val rawQuery = afterUser.substringAfter("?", "")
        val host: String
        val port: Int
        if (hostPort.startsWith("[")) {
            host = hostPort.substringAfter("[").substringBefore("]")
            port = hostPort.substringAfter("]:", "0").toInt()
        } else {
            host = hostPort.substringBefore(":")
            port = hostPort.substringAfter(":", "0").substringBefore("/").toInt()
        }
        val query = rawQuery.split("&").mapNotNull { part ->
            if (part.isBlank()) return@mapNotNull null
            val key = part.substringBefore("=")
            val value = URLDecoder.decode(part.substringAfter("=", ""), Charsets.UTF_8)
            key to value
        }.toMap()
        return Parsed(scheme, user, host, port, query)
    }
}
