package com.tamamusic.data.image

/** One OCR text line with its bounding box in source-bitmap pixels. */
data class OcrLine(
    val text: String,
    val left: Int,
    val top: Int,
    val right: Int,
    val bottom: Int,
)

/** OCR output for one image. Coordinates are relative to this size. */
data class OcrPage(
    val width: Int,
    val height: Int,
    val lines: List<OcrLine>,
)

/** One song extracted from the image. Artist may be empty when OCR did not
 *  provide it; the search result fills in the real artist. */
data class ImageSongCandidate(
    val title: String,
    val artist: String = "",
) {
    val query: String
        get() = listOf(artist.trim(), title.trim())
            .filter { it.isNotEmpty() }
            .joinToString(" ")
}

/**
 * Pure coordinate-based OCR post-processing. Groups wrapped label lines,
 * filters headers/status-bar noise, orders grid cells row-major and extracts
 * editable title/artist candidates without any generative model.
 */
object ImageTextExtractor {
    private const val DEFAULT_MAX_RESULTS = 30

    private val TIME = Regex("""^\d{1,2}[:.]\d{2}$""")
    private val BATTERY = Regex("""^\d{1,3}\s*%$""")
    private val SPEED = Regex("""^\d+(?:[.,]\d+)?x$""", RegexOption.IGNORE_CASE)
    private val PUNCTUATION_ONLY = Regex("""^[\p{P}\p{S}\s]+$""")
    private val WHITESPACE = Regex("""\s+""")
    private val SEPARATOR = Regex("""\s+[-–—|•]\s+""")
    private val TITLE_BY_ARTIST = Regex("""^(.+?)\s+by\s+(.+)$""", RegexOption.IGNORE_CASE)

    fun extract(
        page: OcrPage,
        maxResults: Int = DEFAULT_MAX_RESULTS,
    ): List<ImageSongCandidate> {
        if (page.width <= 0 || page.height <= 0 || maxResults <= 0) return emptyList()

        val cleanedLines = page.lines.mapNotNull { line ->
            val text = normalize(line.text)
            if (text.isBlank() || isUiNoise(text) || !hasContent(text)) {
                null
            } else {
                line.copy(text = text)
            }
        }
        if (cleanedLines.isEmpty()) return emptyList()

        val blocks = mergeWrappedLines(cleanedLines)
        val contentBlocks = dropBanners(blocks, page)
        if (contentBlocks.isEmpty()) return emptyList()

        val ordered = orderReadingOrder(contentBlocks, page)
        val results = mutableListOf<ImageSongCandidate>()
        val seen = mutableSetOf<String>()
        for (block in ordered) {
            if (results.size >= maxResults) break
            val candidate = parseCandidate(block.text) ?: continue
            if (!hasContent(candidate.title)) continue
            val key = normalizationKey(candidate)
            if (!seen.add(key)) continue
            results += candidate
        }
        return results
    }

    private fun normalize(text: String): String =
        text.trim().replace(WHITESPACE, " ")

    private fun isUiNoise(text: String): Boolean =
        TIME.matches(text) ||
            BATTERY.matches(text) ||
            SPEED.matches(text) ||
            PUNCTUATION_ONLY.matches(text)

    private fun hasContent(text: String): Boolean =
        text.count { it.isLetterOrDigit() } >= 2

    private fun mergeWrappedLines(lines: List<OcrLine>): List<TextBlock> {
        val sorted = lines.sortedWith(compareBy<OcrLine> { it.top }.thenBy { it.left })
        val blocks = mutableListOf<TextBlock>()
        for (line in sorted) {
            var bestIndex = -1
            var bestGap = Float.MAX_VALUE
            blocks.forEachIndexed { index, block ->
                val previous = block.lastLine
                val lineHeight = maxOf(line.height, previous.height).coerceAtLeast(1)
                val gap = (line.top - block.bottom).toFloat()
                val verticallyAdjacent = gap >= -0.35f * lineHeight && gap <= 0.9f * lineHeight
                if (!verticallyAdjacent) return@forEachIndexed
                if (!horizontallyAligned(line, block)) return@forEachIndexed
                if (gap < bestGap) {
                    bestGap = gap
                    bestIndex = index
                }
            }
            if (bestIndex >= 0) {
                blocks[bestIndex].add(line)
            } else {
                blocks += TextBlock(mutableListOf(line))
            }
        }
        return blocks
    }

    private fun horizontallyAligned(line: OcrLine, block: TextBlock): Boolean {
        val minWidth = minOf(line.width, block.width).coerceAtLeast(1)
        val maxWidth = maxOf(line.width, block.width).coerceAtLeast(1)
        // A short label inside a wide banner is not a wrapped continuation.
        if (minWidth.toFloat() / maxWidth < 0.35f) return false
        val overlap = minOf(line.right, block.right) - maxOf(line.left, block.left)
        if (overlap.toFloat() / minWidth >= 0.3f) return true
        val centerDelta = kotlin.math.abs(line.centerX - block.centerX)
        return centerDelta <= 0.35f * maxWidth
    }

    private fun dropBanners(blocks: List<TextBlock>, page: OcrPage): List<TextBlock> {
        if (blocks.isEmpty()) return emptyList()
        val narrow = blocks.filter { it.width <= page.width * 0.5f }
        val hasGridColumns = narrow.any { a ->
            narrow.any { b ->
                a !== b &&
                    kotlin.math.abs(a.centerY - b.centerY) <=
                    maxOf(a.height, b.height).coerceAtLeast(1) * 2f &&
                    kotlin.math.abs(a.centerX - b.centerX) > page.width * 0.2f
            }
        }
        return blocks.filterNot { block ->
            if (hasGridColumns && block.width > page.width * 0.55f) return@filterNot true
            val topmost = blocks.minByOrNull { it.top } === block
            val words = block.text.split(' ').filter { it.isNotBlank() }
            val allCaps = words.count { it.any(Char::isLetter) } >= 2 &&
                words.all { word -> word.none(Char::isLowerCase) }
            topmost &&
                allCaps &&
                words.size >= 7 &&
                block.width > page.width * 0.45f &&
                block.bottom <= page.height * 0.35f
        }
    }

    private fun orderReadingOrder(blocks: List<TextBlock>, page: OcrPage): List<TextBlock> {
        val heights = blocks.map { it.height }.sorted()
        val medianHeight = heights[heights.size / 2].coerceAtLeast(1)
        val rowTolerance = maxOf(medianHeight * 1.5f, page.height * 0.02f)
        val rows = mutableListOf<MutableList<TextBlock>>()
        for (block in blocks.sortedBy { it.centerY }) {
            val row = rows.lastOrNull()
            if (row != null) {
                val rowCenter = row.sumOf { it.centerY.toDouble() }.toFloat() / row.size
                if (kotlin.math.abs(block.centerY - rowCenter) <= rowTolerance) {
                    row += block
                    continue
                }
            }
            rows += mutableListOf(block)
        }
        return rows.flatMap { row -> row.sortedBy { it.left } }
    }

    private fun parseCandidate(raw: String): ImageSongCandidate? {
        val text = raw.trim().trim('"', '\'', '“', '”', '‘', '’')
        if (text.isBlank()) return null

        TITLE_BY_ARTIST.matchEntire(text)?.let { match ->
            val title = cleanPart(match.groupValues[1])
            val artist = cleanPart(match.groupValues[2])
            if (title.isNotEmpty() && artist.isNotEmpty()) {
                return ImageSongCandidate(title = title, artist = artist)
            }
        }

        SEPARATOR.find(text)?.let { separator ->
            val left = cleanPart(text.substring(0, separator.range.first))
            val right = cleanPart(text.substring(separator.range.last + 1))
            if (left.isNotEmpty() && right.isNotEmpty()) {
                return ImageSongCandidate(title = right, artist = left)
            }
        }

        val title = cleanPart(text)
        return if (title.isNotEmpty()) ImageSongCandidate(title = title) else null
    }

    private fun cleanPart(value: String): String =
        value.trim().replace(WHITESPACE, " ").trim('-', '–', '—', '|', '•', ' ')

    private fun normalizationKey(candidate: ImageSongCandidate): String {
        val raw = "${candidate.artist}|${candidate.title}".lowercase()
        return raw.map { ch -> if (ch.isLetterOrDigit()) ch else ' ' }
            .joinToString("")
            .replace(WHITESPACE, " ")
            .trim()
    }

    private data class TextBlock(val lines: MutableList<OcrLine>) {
        val lastLine: OcrLine get() = lines.last()
        val left: Int get() = lines.minOf { it.left }
        val top: Int get() = lines.minOf { it.top }
        val right: Int get() = lines.maxOf { it.right }
        val bottom: Int get() = lines.maxOf { it.bottom }
        val width: Int get() = (right - left).coerceAtLeast(1)
        val height: Int get() = (bottom - top).coerceAtLeast(1)
        val centerX: Float get() = (left + right) / 2f
        val centerY: Float get() = (top + bottom) / 2f
        val text: String get() = lines.joinToString(" ") { it.text }

        fun add(line: OcrLine) {
            lines += line
        }
    }
}

private val OcrLine.width: Int get() = (right - left).coerceAtLeast(1)
private val OcrLine.height: Int get() = (bottom - top).coerceAtLeast(1)
private val OcrLine.centerX: Float get() = (left + right) / 2f
