package com.tamamusic.data.remote

import com.metrolist.innertubex.InnerTube
import com.metrolist.innertubex.cipher.PlayerConfigRepository
import com.metrolist.innertubex.cipher.RemotePlayerConfigStore
import com.metrolist.innertubex.cipher.YouTubeCipherService
import com.metrolist.innertubex.extraction.InnerTubeExtractor
import com.metrolist.innertubex.extraction.YtConfigParserImpl
import com.metrolist.innertubex.pages.PageContinuation
import com.metrolist.innertubex.pages.SearchFilter
import com.metrolist.innertubex.pages.albumPage
import com.metrolist.innertubex.pages.artistPage
import com.metrolist.innertubex.pages.browsePage
import com.metrolist.innertubex.pages.charts
import com.metrolist.innertubex.pages.home
import com.metrolist.innertubex.pages.lyrics
import com.metrolist.innertubex.pages.moreItems
import com.metrolist.innertubex.pages.moreSearchResults
import com.metrolist.innertubex.pages.playlistPage
import com.metrolist.innertubex.pages.searchPage
import com.metrolist.innertubex.pages.syncedLyricsForVideo
import com.metrolist.innertubex.pages.watchQueue
import io.ktor.client.HttpClient
import io.ktor.client.engine.okhttp.OkHttp
import io.ktor.client.plugins.HttpTimeout
import io.ktor.client.statement.bodyAsText
import io.ktor.http.isSuccess

/**
 * Owns the single InnerTubeX/Ktor stack for the process.
 */
class InnerTubeClient {
    // Bounded per-request timeouts so a hung/slow-drip response can never
    // spin callers forever (cache fallbacks only trigger on exceptions).
    // SABR chunk requests are individual short requests, unaffected in
    // practice by the 30 s request cap.
    val httpClient: HttpClient = HttpClient(OkHttp) {
        install(HttpTimeout) {
            requestTimeoutMillis = 30_000L
            connectTimeoutMillis = 20_000L
            socketTimeoutMillis = 30_000L
        }
    }

    private val innerTube: InnerTube = InnerTube(httpClient = httpClient)
    private val configStore = RemotePlayerConfigStore(httpClient, PlayerConfigRepository.disabled())
    private val cipherService = YouTubeCipherService(httpClient, configStore)
    private val configParser = YtConfigParserImpl(
        httpClient = httpClient,
        innerTube = innerTube,
        remotePlayerConfigStore = configStore,
        cipherService = cipherService,
    )

    val extractor: InnerTubeExtractor = InnerTubeExtractor(configParser, cipherService, innerTube)

    /** Raw /next response for [videoId] (music-video counterpart lookup). */
    data class NextResponse(val status: Int, val body: String?)

    suspend fun nextResponse(videoId: String): NextResponse {
        val response = innerTube.next(
            com.metrolist.innertubex.models.YouTubeClient.WEB_REMIX,
            videoId,
            null,
            params = null,
            continuation = null,
        )
        val status = response.status.value
        return NextResponse(status, if (response.status.isSuccess()) response.bodyAsText() else null)
    }

    /** Video search results mapped to music-video candidates. */
    suspend fun searchVideoCandidates(query: String): List<VideoSearchCandidate> {
        val page = innerTube.searchPage(query, SearchFilter.VIDEOS)
        return page.items.filterIsInstance<com.metrolist.innertubex.pages.SongItem>().map { item ->
            VideoSearchCandidate(
                videoId = item.id,
                title = item.title,
                artists = item.artists.map { it.name },
                durationSeconds = item.durationSeconds,
                musicVideoType = item.musicVideoType,
            )
        }
    }

    suspend fun browseHome(params: String? = null) = innerTube.home(params)

    suspend fun browsePage(browseId: String) = innerTube.browsePage(browseId)

    suspend fun charts() = innerTube.charts()

    suspend fun artistPage(browseId: String) = innerTube.artistPage(browseId)

    suspend fun albumPage(browseId: String) = innerTube.albumPage(browseId)

    suspend fun playlistPage(playlistId: String) = innerTube.playlistPage(playlistId)

    suspend fun moreItems(continuation: PageContinuation) = innerTube.moreItems(continuation)

    suspend fun watchQueue(videoId: String) = innerTube.watchQueue(videoId = videoId)

    suspend fun moreSearchResults(continuation: PageContinuation) =
        innerTube.moreSearchResults(continuation)

    suspend fun lyrics(browseId: String) = innerTube.lyrics(browseId)

    suspend fun syncedLyricsForVideo(videoId: String) = innerTube.syncedLyricsForVideo(videoId)

    suspend fun search(query: String) = innerTube.searchPage(query, SearchFilter.SONGS)

    suspend fun searchPlaylists(query: String) =
        innerTube.searchPage(query, SearchFilter.FEATURED_PLAYLISTS)

    fun close() {
        innerTube.close()
        httpClient.close()
    }
}
