package com.tamamusic.data.lyrics

import com.tamamusic.domain.model.LyricsDocument
import com.tamamusic.domain.model.LyricsSyncLevel

/**
 * Auto-mode selection policy: provider order decides ties, but a lower-sync
 * fallback (line/plain) must not hide a later word/syllable-synced result.
 */
object LyricsSyncSelector {

    fun choose(current: LyricsDocument?, candidate: LyricsDocument): LyricsDocument =
        if (current == null || candidate.syncLevel.rank > current.syncLevel.rank) {
            candidate
        } else {
            current
        }

    fun isWordOrBetter(document: LyricsDocument?): Boolean =
        document != null && document.syncLevel.rank >= LyricsSyncLevel.WORD.rank

    fun availableManualProviderId(providerId: String?, forced: Boolean): String? {
        if (providerId == null) return null
        if (forced) return providerId
        return providerId.takeIf { id ->
            LYRICS_PROVIDER_DESCRIPTORS.any { it.id == id && it.available }
        }
    }
}
