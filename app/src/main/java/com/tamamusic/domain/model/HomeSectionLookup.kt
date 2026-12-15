package com.tamamusic.domain.model

/**
 * Pure lookup helpers used when a section route is restored (process death or
 * back-stack recreation) and the live section object is no longer in memory.
 */
object HomeSectionLookup {

    /**
     * Finds the chart section for [region]. When [region] is null the first
     * non-empty chart section is returned, so a restored route still shows
     * useful content instead of an empty screen.
     */
    fun findChart(sections: List<HomeSection>, region: ChartRegion?): HomeSection? {
        if (region == null) {
            return sections.firstOrNull {
                it.kind == HomeSectionKind.CHART && it.tracks.isNotEmpty()
            }
        }
        return sections.firstOrNull {
            it.kind == HomeSectionKind.CHART &&
                it.chartRegion == region &&
                it.tracks.isNotEmpty()
        }
    }
}
