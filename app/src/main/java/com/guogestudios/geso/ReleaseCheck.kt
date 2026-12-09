package com.guogestudios.geso

import com.google.gson.JsonParser
import java.io.IOException
import java.net.URL
import javax.net.ssl.HttpsURLConnection

internal const val RELEASES_URL = "https://github.com/Guoge-Studios/GeSo/releases/latest"

internal fun releaseMessage(current: String, latest: String): String {
    val pattern = Regex("""v?(\d+)\.(\d+)\.(\d+)""")
    fun parts(version: String) = pattern.matchEntire(version)?.groupValues?.drop(1)
        ?.map { it.toLongOrNull() ?: throw IOException("Invalid version") } ?: throw IOException("Invalid version")
    val installed = parts(current)
    val published = parts(latest)
    val firstDifference = installed.zip(published).firstOrNull { (a, b) -> a != b }
    return if (firstDifference != null && firstDifference.second > firstDifference.first)
        "发现新版本 ${latest.removePrefix("v")}" else "当前版本已是最新"
}

internal fun checkRelease(current: String): String {
    val connection = URL("https://api.github.com/repos/Guoge-Studios/GeSo/releases/latest")
        .openConnection() as HttpsURLConnection
    connection.connectTimeout = 8000
    connection.readTimeout = 8000
    connection.setRequestProperty("Accept", "application/vnd.github+json")
    try {
        if (connection.responseCode == 404) return "暂无可检查的版本"
        val tag = connection.inputStream.bufferedReader().use {
            JsonParser.parseReader(it).asJsonObject.get("tag_name").asString
        }
        return releaseMessage(current, tag)
    } finally {
        connection.disconnect()
    }
}
