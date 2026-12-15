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

    private val BUCKETS = intArrayOf(96, 192, 384, 512, 1024)

    /**
     * Rounds a requested pixel size up to the next cache bucket. Keeping the
     * number of distinct artwork sizes tiny means one image maps to one cache
     * entry no matter which screen asked for it.
     */
    fun bucketFor(sizePx: Int): Int {
        if (sizePx <= 0) return 384
        for (bucket in BUCKETS) {
            if (sizePx <= bucket) return bucket
        }
        return BUCKETS.last()
    }

    /** [upgraded] with the size snapped to a cache bucket. */
    fun sized(url: String?, sizePx: Int): String? = upgraded(url, bucketFor(sizePx))
}
