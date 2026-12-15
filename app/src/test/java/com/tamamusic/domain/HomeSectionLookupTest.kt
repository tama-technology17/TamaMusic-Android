package com.tamamusic.domain

import com.tamamusic.domain.model.ChartRegion
import com.tamamusic.domain.model.HomeSection
import com.tamamusic.domain.model.HomeSectionKind
import com.tamamusic.domain.model.HomeSectionLookup
import com.tamamusic.domain.model.Track
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class HomeSectionLookupTest {

    private fun track(id: String) = Track(
        id = id,
        title = "Lagu $id",
        artist = "Artis",
        artistId = null,
        album = null,
        albumId = null,
        artworkUrl = null,
        durationSeconds = 100,
    )

    private fun chart(region: ChartRegion, vararg ids: String) = HomeSection(
        title = "Chart $region",
        tracks = ids.map { track(it) },
        kind = HomeSectionKind.CHART,
        chartRegion = region,
    )

    private fun recommendation() = HomeSection(
        title = "Untukmu",
        tracks = listOf(track("r1")),
        kind = HomeSectionKind.RECOMMENDATIONS,
    )

    @Test
    fun findsChartByRegion() {
        val sections = listOf(recommendation(), chart(ChartRegion.GLOBAL, "g1"), chart(ChartRegion.INDONESIA, "i1"))
        assertEquals("i1", HomeSectionLookup.findChart(sections, ChartRegion.INDONESIA)?.tracks?.first()?.id)
        assertEquals("g1", HomeSectionLookup.findChart(sections, ChartRegion.GLOBAL)?.tracks?.first()?.id)
    }

    @Test
    fun nullRegionReturnsFirstNonEmptyChart() {
        val sections = listOf(recommendation(), chart(ChartRegion.GLOBAL), chart(ChartRegion.INDONESIA, "i1"))
        assertEquals(
            ChartRegion.INDONESIA,
            HomeSectionLookup.findChart(sections, null)?.chartRegion,
        )
    }

    @Test
    fun missingOrEmptyRegionReturnsNull() {
        val sections = listOf(recommendation(), chart(ChartRegion.GLOBAL, "g1"))
        assertNull(HomeSectionLookup.findChart(sections, ChartRegion.INDONESIA))
        assertNull(HomeSectionLookup.findChart(emptyList(), ChartRegion.GLOBAL))
    }
}
