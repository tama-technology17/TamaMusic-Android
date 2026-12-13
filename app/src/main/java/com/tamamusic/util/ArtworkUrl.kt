package com.tamamusic.util

/**
 * Returns a higher-resolution variant of a Google image URL when the URL uses
 * the usual `=w…-h…` / `=s…` sizing suffix (lh3 artwork). Other URLs are
 * returned unchanged so we never invent a broken variant.
 */
object ArtworkUrl {

    fun upgraded(url: String?, sizePx: Int = 1024): String? {
        if (url.isNullOrBlank()) return url
        if (!url.contains("googleusercontent.com")) return url

        var result = url
        result = Regex("([?&]w=)\\d+").replace(result) { match -> match.groupValues[1] + sizePx }
        result = Regex("([?&]h=)\\d+").replace(result) { match -> match.groupValues[1] + sizePx }
        result = Regex("([=,&-]w)\\d+").replace(result) { match -> match.groupValues[1] + sizePx }
        result = Regex("([=,&-]h)\\d+").replace(result) { match -> match.groupValues[1] + sizePx }
        result = Regex("=s\\d+").replace(result, "=s$sizePx")
        return result
    }
}
