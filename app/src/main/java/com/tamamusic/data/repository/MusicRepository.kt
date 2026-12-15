package com.tamamusic.data.repository

import android.util.Log
import com.metrolist.innertubex.pages.AlbumItem
import com.metrolist.innertubex.pages.ArtistItem
import com.metrolist.innertubex.pages.PlaylistItem
import com.metrolist.innertubex.pages.SongItem
import com.tamamusic.data.local.DetailCacheStore
import com.tamamusic.data.local.HomeCacheStore
import com.tamamusic.data.local.ListeningHistoryStore
import com.tamamusic.data.local.PreferencesStore
import com.tamamusic.data.local.SearchCachePolicy
import com.tamamusic.data.local.SearchCacheStore
import com.tamamusic.data.local.TrackCacheStore
import com.tamamusic.data.remote.InnerTubeClient
import com.tamamusic.domain.model.AlbumDetail
import com.tamamusic.domain.model.AlbumPreview
import com.tamamusic.domain.model.AppResult
import com.tamamusic.domain.model.ArtistDetail
import com.tamamusic.domain.model.ArtistDetailSection
import com.tamamusic.domain.model.ArtistPreview
import com.tamamusic.domain.model.ArtistSeed
import com.tamamusic.domain.model.ChartRegion
import com.tamamusic.domain.model.ErrorText
import com.tamamusic.domain.model.HomeSection
import com.tamamusic.domain.model.HomeSectionKind
import com.tamamusic.domain.model.OriginalityFilter
import com.tamamusic.domain.model.RecommendationGrouping
import com.tamamusic.domain.model.SearchCandidate
import com.tamamusic.domain.model.SearchRanker
import com.tamamusic.domain.model.StreamPlaybackException
import com.tamamusic.domain.model.TasteEngine
import com.tamamusic.domain.model.TasteProfile
import com.tamamusic.domain.model.Track
import com.tamamusic.domain.model.artistKey
import com.tamamusic.domain.model.runCatchingApp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

interface MusicRepository {
    suspend fun homeSections(refreshEpoch: Int = 0): AppResult<List<HomeSection>>
    suspend fun searchSongs(query: String): AppResult<List<Track>>
    suspend fun albumDetail(albumId: String): AppResult<AlbumDetail>
    suspend fun artistDetail(artistId: String): AppResult<ArtistDetail>
    suspend fun lyricsForTrack(trackId: String): AppResult<String?>

    /** Last saved home payload, for instant first paint while refreshing. */
    suspend fun cachedHomeSections(): List<HomeSection> = emptyList()

    /** Last ranked results for [query] if still usable, else null. */
    suspend fun cachedSearchResults(query: String): List<Track>? = null
}

class InnerTubeMusicRepository(
    private val client: InnerTubeClient,
    private val historyStore: ListeningHistoryStore? = null,
    private val preferencesStore: PreferencesStore? = null,
    private val homeCacheStore: HomeCacheStore? = null,
    private val trackCacheStore: TrackCacheStore? = null,
    private val searchCacheStore: SearchCacheStore? = null,
    private val detailCacheStore: DetailCacheStore? = null,
    private val hiddenArtistsStore: com.tamamusic.data.local.HiddenArtistsStore? = null,
) : MusicRepository {

    override suspend fun homeSections(refreshEpoch: Int): AppResult<List<HomeSection>> = runCatchingApp {
        withContext(Dispatchers.IO) {
            val personalize = preferencesStore?.let { safeCall { it.personalizationEnabled() } } ?: true
            val preferOriginals = preferencesStore?.let { safeCall { it.preferOriginals() } } ?: true
            val profile = activeProfile(personalize)
            try {
                val exploration = if (personalize) preferencesStore?.let { safeCall { it.explorationLevel() } } ?: 0.3f else 0f
                val fresh = fetchHomeSections(
                    profile = profile,
                    refreshEpoch = refreshEpoch,
                    personalize = personalize,
                    exploration = exploration,
                    preferOriginals = preferOriginals,
                )
                if (fresh.isNotEmpty()) {
                    homeCacheStore?.let { store -> safeCall { store.save(fresh) } }
                    trackCacheStore?.upsertAll(fresh.flatMap { it.tracks })
                }
                fresh
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Throwable) {
                val cached = homeCacheStore?.let { safeCall { it.load() } }.orEmpty()
                if (cached.isNotEmpty()) cached else throw error
            }
        }
    }

    override suspend fun cachedHomeSections(): List<HomeSection> =
        withContext(Dispatchers.IO) {
            homeCacheStore?.let { safeCall { it.load() } }.orEmpty()
        }

    private suspend fun activeProfile(personalize: Boolean): TasteProfile {
        if (!personalize) return TasteProfile()
        val events = historyStore?.let { safeCall { it.events() } }.orEmpty()
        val profile = TasteEngine.profile(events)
        val hiddenKeys = hiddenArtistsStore?.let { safeCall { it.hiddenKeys() } }
            ?: emptySet()
        return if (hiddenKeys.isEmpty()) {
            profile
        } else {
            profile.copy(dislikedArtistKeys = profile.dislikedArtistKeys + hiddenKeys)
        }
    }

    /** Filters out tracks by hidden artists; used for search results so a
     *  hidden artist disappears from discovery but never from the user's
     *  own playlists/favorites. */
    private suspend fun filterHiddenArtists(tracks: List<Track>): List<Track> {
        val store = hiddenArtistsStore ?: return tracks
        val keys = safeCall { store.hiddenKeys() } ?: return tracks
        if (keys.isEmpty()) return tracks
        return tracks.filterNot { track -> store.isHidden(track, keys) }
    }

    private suspend fun fetchHomeSections(
        profile: TasteProfile,
        refreshEpoch: Int,
        personalize: Boolean,
        exploration: Float = 0.3f,
        preferOriginals: Boolean = true,
    ): List<HomeSection> {
        val homePage = client.browseHome()
        val pool = LinkedHashMap<String, Track>()

        fun addToPool(tracks: List<Track>) {
            tracks.forEach { pool.putIfAbsent(it.id, it) }
        }

        val homeSections = homePage.sections.mapNotNull { section ->
            val tracks = section.items
                .filterIsInstance<SongItem>()
                .map { it.toTrack() }
                .distinctBy { it.id }
                .take(40)
            if (tracks.isEmpty()) {
                null
            } else {
                HomeSection(
                    title = section.title?.takeIf { it.isNotBlank() } ?: "Untukmu",
                    tracks = diversify(tracks, maxPerArtist = 4),
                )
            }
        }
        homeSections.forEach { addToPool(it.tracks) }

        val seedArtists = if (!personalize) {
            emptyList()
        } else {
            profile.topArtists.ifEmpty {
                pool.values
                    .groupBy { it.artistKey() }
                    .entries
                    .sortedByDescending { it.value.size }
                    .take(5)
                    .map { (_, tracks) ->
                        val first = tracks.first()
                        ArtistSeed(name = first.primaryArtist, id = first.artistId, score = 0.0)
                    }
            }.take(5)
        }

        val fetched = coroutineScope {
            val moodCandidates = homePage.chips
                .filter { it.params != null && !it.title.equals("Podcasts", ignoreCase = true) }
            val rotatedMoods = if (moodCandidates.isEmpty() || refreshEpoch == 0) {
                moodCandidates
            } else {
                val start = refreshEpoch % moodCandidates.size
                moodCandidates.drop(start) + moodCandidates.take(start)
            }.take(3)

            val moodDeferred = rotatedMoods.map { chip ->
                async { moodSection(chip.title, chip.params.orEmpty(), profile) }
            }
            val artistDeferred = seedArtists.map { seed ->
                async { artistSectionForSeed(seed, profile.hasHistory) }
            }
            val relatedDeferred = profile.lastTrackIds.map { trackId ->
                async { relatedTracks(trackId) }
            }
            val similarDeferred = if (personalize && profile.hasHistory && exploration > 0.05f) {
                profile.topArtists.take(2).map { seed ->
                    async { similarTracksForSeed(seed) }
                }
            } else {
                emptyList()
            }
            val chartDeferred = async { runCatching { chartSections() }.getOrDefault(emptyList()) }

            FetchedHomeExtras(
                moodSections = moodDeferred.awaitAll().filterNotNull(),
                personalizedSections = artistDeferred.awaitAll().filterNotNull(),
                chartSections = chartDeferred.await(),
                relatedTracks = demoteOverplayed(
                    diversify(relatedDeferred.awaitAll().flatten().distinctBy { it.id }.take(24), 3),
                    profile,
                ),
                similarTracks = demoteOverplayed(
                    diversify(similarDeferred.awaitAll().flatten().distinctBy { it.id }.take(20), 3),
                    profile,
                ),
            )
        }

        val sections = mutableListOf<HomeSection>()
        sections += fetched.chartSections
        if (profile.hasHistory) {
            sections += fetched.personalizedSections
            if (fetched.relatedTracks.isNotEmpty()) {
                sections += HomeSection(
                    title = "Lagu terkait untukmu",
                    tracks = fetched.relatedTracks.take(20),
                    kind = HomeSectionKind.PERSONALIZED,
                )
            }
            if (fetched.similarTracks.isNotEmpty()) {
                sections += HomeSection(
                    title = "Artis serupa untukmu",
                    tracks = fetched.similarTracks.take(16),
                    kind = HomeSectionKind.PERSONALIZED,
                )
            }
            sections += homeSections
        } else {
            sections += homeSections
            sections += fetched.personalizedSections
        }
        sections += fetched.moodSections

        val cleanedSections = sections
            .map { section ->
                val visible = if (section.kind == HomeSectionKind.CHART) {
                    // Official rankings stay in order; only duplicate uploads
                    // of the same work are collapsed.
                    section.tracks
                } else {
                    section.tracks.filterNot { profile.isDisliked(it) }
                }
                section.copy(
                    tracks = if (preferOriginals) {
                        OriginalityFilter.preferOriginals(visible)
                    } else {
                        visible
                    },
                )
            }
            .filter { it.tracks.isNotEmpty() }
            .toMutableList()
        cleanedSections.forEach { addToPool(it.tracks) }

        if (pool.size < MIN_HOME_TRACKS || exploration >= 0.7f) {
            val chartTracks = clean(
                demoteOverplayed(diversify(chartTopTracks(seedArtists.map { it.id }.toSet()), 3), profile),
                profile,
            )
            if (chartTracks.isNotEmpty()) {
                cleanedSections += HomeSection(
                    title = "Artis populer saat ini",
                    tracks = chartTracks.take(20),
                    kind = HomeSectionKind.RECOMMENDATIONS,
                )
                addToPool(chartTracks)
            }
        }

        if (pool.size < MIN_HOME_TRACKS) {
            for (seed in seedArtists) {
                if (pool.size >= MIN_HOME_TRACKS) break
                val fresh = clean(searchTracks(seed.name), profile)
                    .filter { it.id !in pool }
                    .take(14)
                if (fresh.size >= 3) {
                    cleanedSections += HomeSection(
                        title = seed.name,
                        tracks = fresh,
                        kind = HomeSectionKind.PERSONALIZED,
                        artistId = seed.id,
                        subtitle = "${fresh.size} lagu",
                    )
                    addToPool(fresh)
                }
            }
        }

        val allTracks = pool.values.toList()
        val albumSections = RecommendationGrouping.albumSections(allTracks, profile.albumScores)
        val artistSections = RecommendationGrouping.artistSections(
            tracks = allTracks,
            artistScores = profile.artistScores,
            excludedArtistIds = seedArtists.map { it.id }.toSet(),
        )
        cleanedSections += albumSections
        cleanedSections += artistSections

        return cleanedSections.filter { it.tracks.isNotEmpty() }
    }

    override suspend fun searchSongs(query: String): AppResult<List<Track>> = runCatchingApp {
        withContext(Dispatchers.IO) {
            filterHiddenArtists(searchSongsWithCache(query))
        }
    }

    override suspend fun cachedSearchResults(query: String): List<Track>? =
        withContext(Dispatchers.IO) {
            val preferOriginals =
                preferencesStore?.let { safeCall { it.preferOriginals() } } ?: true
            val entry = searchCacheStore?.get(SearchCachePolicy.key(query, preferOriginals))
                ?: return@withContext null
            if (!SearchCachePolicy.isUsable(entry.savedAtMs, System.currentTimeMillis(), SEARCH_MAX_AGE_MS)) {
                return@withContext null
            }
            filterHiddenArtists(entry.tracks.map { trackCacheStore?.mergeInto(it) ?: it })
        }

    private suspend fun searchSongsWithCache(query: String): List<Track> {
        val preferOriginals = preferencesStore?.let { safeCall { it.preferOriginals() } } ?: true
        val key = SearchCachePolicy.key(query, preferOriginals)
        val cached = searchCacheStore?.get(key)
        if (cached != null &&
            SearchCachePolicy.isFresh(cached.savedAtMs, System.currentTimeMillis(), SEARCH_FRESH_MS)
        ) {
            return cached.tracks.map { trackCacheStore?.mergeInto(it) ?: it }
        }
        val ranked = try {
            searchSongsNetwork(query)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Throwable) {
            if (cached != null &&
                SearchCachePolicy.isUsable(cached.savedAtMs, System.currentTimeMillis(), SEARCH_MAX_AGE_MS)
            ) {
                return cached.tracks.map { trackCacheStore?.mergeInto(it) ?: it }
            }
            throw error
        }
        trackCacheStore?.upsertAll(ranked)
        searchCacheStore?.put(key, ranked)
        return ranked
    }

    private suspend fun searchSongsNetwork(query: String): List<Track> {
            val personalize = preferencesStore?.let { safeCall { it.personalizationEnabled() } } ?: true
            val preferOriginals = preferencesStore?.let { safeCall { it.preferOriginals() } } ?: true
            val profile = activeProfile(personalize)
            val candidatesById = LinkedHashMap<String, SearchCandidate>()

            fun addTracks(tracks: List<Track>) {
                tracks.forEach { track ->
                    val existing = candidatesById[track.id]
                    if (existing != null) {
                        candidatesById[track.id] = existing.copy(sourceCount = existing.sourceCount + 1)
                    } else {
                        candidatesById[track.id] = SearchCandidate(
                            track = track,
                            apiPosition = candidatesById.size,
                            sourceCount = 1,
                        )
                    }
                }
            }

            val firstPage = client.search(query)
            addTracks(
                firstPage.items
                    .filterIsInstance<SongItem>()
                    .map { it.toTrack() }
                    .distinctBy { it.id },
            )

            var continuation = firstPage.continuation
            val seenTokens = mutableSetOf<String>()
            var pages = 0
            while (continuation != null && pages < 2 && candidatesById.size < 70) {
                val currentContinuation = continuation
                if (!seenTokens.add(currentContinuation.token)) break
                val more = safeCall { client.moreSearchResults(currentContinuation) } ?: break
                addTracks(
                    more.items
                        .filterIsInstance<SongItem>()
                        .map { it.toTrack() }
                        .distinctBy { it.id },
                )
                continuation = more.continuation
                pages++
            }

            val tokens = query.lowercase()
                .split(Regex("[^\\p{L}\\p{N}]+"))
                .filter { it.length > 1 }
                .distinct()

            if (personalize && tokens.isNotEmpty()) {
                val seedIds = profile.topArtists
                    .filter { seed -> tokens.any { token -> token in seed.name.lowercase() } }
                    .mapNotNull { it.id }
                val exactArtistIds = candidatesById.values
                    .filter { candidate ->
                        val artistTokens = candidate.track.primaryArtist.lowercase()
                            .split(Regex("[^\\p{L}\\p{N}]+"))
                            .filter { it.length > 1 }
                        artistTokens.isNotEmpty() && artistTokens.all { it in tokens }
                    }
                    .mapNotNull { it.track.artistId }
                (seedIds + exactArtistIds).distinct().take(2).forEach { artistId ->
                    val page = safeCall { client.artistPage(artistId) }
                    val topSection = page?.sections?.firstOrNull { section ->
                        section.title?.contains("top", ignoreCase = true) == true &&
                            section.items.any { it is SongItem }
                    }
                    topSection?.items
                        ?.filterIsInstance<SongItem>()
                        ?.map { it.toTrack() }
                        ?.let { addTracks(it) }
                }

                profile.lastTrackId?.let { lastTrackId ->
                    val related = relatedTracks(lastTrackId).filter { track ->
                        val haystack = "${track.title} ${track.artist} ${track.album.orEmpty()}".lowercase()
                        tokens.any { token -> token in haystack }
                    }
                    addTracks(related.take(5))
                }
            }

            return SearchRanker.rank(
                query = query,
                candidates = candidatesById.values.toList(),
                profile = profile,
                preferOriginals = preferOriginals,
            )
    }

    override suspend fun albumDetail(albumId: String): AppResult<AlbumDetail> = runCatchingApp {
        withContext(Dispatchers.IO) {
            albumDetailWithCache(albumId)
        }
    }

    private suspend fun albumDetailWithCache(albumId: String): AlbumDetail {
        val cached = detailCacheStore?.getAlbum(albumId)
        if (cached != null &&
            SearchCachePolicy.isFresh(cached.second, System.currentTimeMillis(), DETAIL_FRESH_MS)
        ) {
            return cached.first.copy(
                tracks = cached.first.tracks.map { trackCacheStore?.mergeInto(it) ?: it },
            )
        }
        val detail = try {
            albumDetailNetwork(albumId)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Throwable) {
            if (cached != null &&
                SearchCachePolicy.isUsable(cached.second, System.currentTimeMillis(), DETAIL_MAX_AGE_MS)
            ) {
                return cached.first.copy(
                    tracks = cached.first.tracks.map { trackCacheStore?.mergeInto(it) ?: it },
                )
            }
            throw error
        }
        detailCacheStore?.putAlbum(detail)
        trackCacheStore?.upsertAll(detail.tracks)
        return detail
    }

    private suspend fun albumDetailNetwork(albumId: String): AlbumDetail {
            val page = client.albumPage(albumId)
                ?: throw StreamPlaybackException(ErrorText.UNAVAILABLE)

            val tracksById = LinkedHashMap<String, Track>()
            page.songs.forEach {
                val track = it.toTrack()
                tracksById.putIfAbsent(track.id, track)
            }

            var continuation = page.songsContinuation
            val seenTokens = mutableSetOf<String>()
            var pages = 0
            while (continuation != null && tracksById.size < 120 && pages < 5) {
                val currentContinuation = continuation
                if (!seenTokens.add(currentContinuation.token)) break
                val more = safeCall { client.moreItems(currentContinuation) } ?: break
                val songs = more.items.filterIsInstance<SongItem>()
                if (songs.isEmpty()) break
                songs.forEach {
                    val track = it.toTrack()
                    tracksById.putIfAbsent(track.id, track)
                }
                continuation = more.continuation
                pages++
            }

            val related = page.sections
                .flatMap { it.items.filterIsInstance<AlbumItem>() }
                .distinctBy { it.id }
                .filter { it.id != page.album.id }
                .take(12)
                .map { it.toAlbumPreview() }

            return AlbumDetail(
                album = page.album.toAlbumPreview(),
                artistId = page.album.artists.firstOrNull()?.id,
                type = page.type,
                description = page.description,
                tracks = tracksById.values.take(120),
                relatedAlbums = related,
            )
    }

    override suspend fun artistDetail(artistId: String): AppResult<ArtistDetail> = runCatchingApp {
        withContext(Dispatchers.IO) {
            artistDetailWithCache(artistId)
        }
    }

    private suspend fun artistDetailWithCache(artistId: String): ArtistDetail {
        val cached = detailCacheStore?.getArtist(artistId)
        if (cached != null &&
            SearchCachePolicy.isFresh(cached.second, System.currentTimeMillis(), DETAIL_FRESH_MS)
        ) {
            return cached.first.enrichArtistTracks()
        }
        val detail = try {
            artistDetailNetwork(artistId)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Throwable) {
            if (cached != null &&
                SearchCachePolicy.isUsable(cached.second, System.currentTimeMillis(), DETAIL_MAX_AGE_MS)
            ) {
                return cached.first.enrichArtistTracks()
            }
            throw error
        }
        detailCacheStore?.putArtist(detail)
        trackCacheStore?.upsertAll(detail.sections.flatMap { it.tracks })
        return detail
    }

    private fun ArtistDetail.enrichArtistTracks(): ArtistDetail {
        val store = trackCacheStore ?: return this
        return copy(
            sections = sections.map { section ->
                section.copy(tracks = section.tracks.map { store.mergeInto(it) })
            },
        )
    }

    private suspend fun artistDetailNetwork(artistId: String): ArtistDetail {
            val page = client.artistPage(artistId)
                ?: throw StreamPlaybackException(ErrorText.UNAVAILABLE)

            val sections = page.sections.map { section ->
                ArtistDetailSection(
                    title = section.title?.takeIf { it.isNotBlank() },
                    tracks = section.items
                        .filterIsInstance<SongItem>()
                        .map { it.toTrack() }
                        .distinctBy { it.id }
                        .take(15),
                    albums = section.items
                        .filterIsInstance<AlbumItem>()
                        .map { it.toAlbumPreview() }
                        .distinctBy { it.id }
                        .take(12),
                    artists = section.items
                        .filterIsInstance<ArtistItem>()
                        .map { it.toArtistPreview() }
                        .distinctBy { it.id }
                        .take(12),
                )
            }.filter { it.tracks.isNotEmpty() || it.albums.isNotEmpty() || it.artists.isNotEmpty() }

            return ArtistDetail(
                artist = page.artist.toArtistPreview(),
                description = page.description,
                subscriberCountText = page.subscriberCountText,
                sections = sections,
            )
    }

    override suspend fun lyricsForTrack(trackId: String): AppResult<String?> = runCatchingApp {
        withContext(Dispatchers.IO) {
            val queue = client.watchQueue(trackId)
            val browseId = queue.lyricsBrowseId ?: return@withContext null
            client.lyrics(browseId)?.text?.takeIf { it.isNotBlank() }
        }
    }

    private data class FetchedHomeExtras(
        val moodSections: List<HomeSection>,
        val personalizedSections: List<HomeSection>,
        val chartSections: List<HomeSection>,
        val relatedTracks: List<Track>,
        val similarTracks: List<Track>,
    )

    /**
     * Official YouTube Charts playlists. Resolved through search on every
     * refresh so we never hardcode songs, then expanded with the real playlist
     * page. If search is blocked/rate-limited on the device we fall back to the
     * known official playlist ids (containers only, never song data), so the
     * chart sections stay available. Failure is non-fatal either way.
     */
    private suspend fun chartSections(): List<HomeSection> = coroutineScope {
        CHART_REQUESTS.map { (region, query, title) ->
            async { chartSection(region, query, title) }
        }.awaitAll().filterNotNull()
    }

    private suspend fun chartSection(
        region: ChartRegion,
        query: String,
        title: String,
    ): HomeSection? {
        val searched = runCatching { client.searchPlaylists(query) }
            .onFailure { Log.w(TAG, "Chart search failed for $region", it) }
            .getOrNull()
            ?.items
            ?.filterIsInstance<PlaylistItem>()
            ?.let { playlists ->
                playlists.firstOrNull { item ->
                    item.title.contains(query, ignoreCase = true) &&
                        item.author?.name?.contains("YouTube Charts", ignoreCase = true) == true
                } ?: playlists.firstOrNull { it.title.contains(query, ignoreCase = true) }
            }

        val candidates = listOfNotNull(searched?.playlistId, FALLBACK_CHART_PLAYLISTS[region])
            .distinct()
        for (playlistId in candidates) {
            val page = runCatching { client.playlistPage(playlistId) }
                .onFailure { Log.w(TAG, "Chart page failed for $region", it) }
                .getOrNull()
                ?: continue
            val tracks = page.items.items
                .filterIsInstance<SongItem>()
                .map { it.toTrack() }
                .distinctBy { it.id }
                .take(100)
            if (tracks.size < MIN_CHART_TRACKS) continue

            return HomeSection(
                title = title,
                tracks = tracks,
                kind = HomeSectionKind.CHART,
                eyebrow = "YouTube Charts",
                subtitle = "${tracks.size} lagu",
                artworkUrl = page.playlist.thumbnail?.takeIf { it.isNotBlank() }
                    ?: tracks.first().artworkUrl,
                chartRegion = region,
            )
        }
        Log.w(TAG, "No chart data available for $region")
        return null
    }

    private suspend fun moodSection(title: String, params: String, profile: TasteProfile): HomeSection? {
        if (params.isBlank()) return null
        val page = safeCall { client.browseHome(params) } ?: return null
        val tracks = clean(
            diversify(
                page.sections
                    .flatMap { it.items.filterIsInstance<SongItem>() }
                    .map { it.toTrack() }
                    .distinctBy { it.id }
                    .take(20),
                maxPerArtist = 4,
            ),
            profile,
        )
        if (tracks.size < 3) return null
        return HomeSection(title = title, tracks = tracks)
    }

    private suspend fun artistSectionForSeed(seed: ArtistSeed, personalized: Boolean): HomeSection? {
        val tracksById = LinkedHashMap<String, Track>()

        fun add(tracks: List<Track>) {
            tracks.forEach { tracksById.putIfAbsent(it.id, it) }
        }

        val artistId = seed.id
        if (artistId != null) {
            val page = safeCall { client.artistPage(artistId) }
            if (page != null) {
                val topSection = page.sections.firstOrNull { section ->
                    section.title?.contains("top", ignoreCase = true) == true &&
                        section.items.any { it is SongItem }
                } ?: page.sections.firstOrNull { section -> section.items.any { it is SongItem } }

                topSection?.items
                    ?.filterIsInstance<SongItem>()
                    ?.map { it.toTrack() }
                    ?.take(12)
                    ?.let { add(it) }

                val albumIds = page.sections
                    .flatMap { it.items.filterIsInstance<AlbumItem>() }
                    .distinctBy { it.id }
                    .take(2)
                    .map { it.id }
                albumIds.forEach { albumId ->
                    safeCall { client.albumPage(albumId) }?.songs
                        ?.map { it.toTrack() }
                        ?.take(10)
                        ?.let { add(it) }
                }
            }
        }

        if (tracksById.isEmpty()) {
            add(searchTracks(seed.name).take(12))
        }
        if (tracksById.isEmpty()) return null

        val tracks = tracksById.values.take(16)
        return HomeSection(
            title = if (personalized) {
                "Karena kamu mendengarkan ${seed.name}"
            } else {
                "Dari ${seed.name}"
            },
            tracks = tracks,
            kind = HomeSectionKind.PERSONALIZED,
            artistId = artistId,
            artworkUrl = tracks.firstOrNull()?.artworkUrl,
        )
    }

    private suspend fun similarTracksForSeed(seed: ArtistSeed): List<Track> {
        val artistId = seed.id ?: return emptyList()
        val page = safeCall { client.artistPage(artistId) } ?: return emptyList()
        val similarArtists = page.sections
            .flatMap { it.items.filterIsInstance<ArtistItem>() }
            .distinctBy { it.id }
            .take(2)

        val result = mutableListOf<Track>()
        similarArtists.forEach { similar ->
            val similarPage = safeCall { client.artistPage(similar.id) } ?: return@forEach
            val topSection = similarPage.sections.firstOrNull { section ->
                section.title?.contains("top", ignoreCase = true) == true &&
                    section.items.any { it is SongItem }
            } ?: similarPage.sections.firstOrNull { section -> section.items.any { it is SongItem } }
            topSection?.items
                ?.filterIsInstance<SongItem>()
                ?.map { it.toTrack() }
                ?.take(5)
                ?.let { result += it }
        }
        return result
    }

    private suspend fun relatedTracks(videoId: String): List<Track> {
        val queue = safeCall { client.watchQueue(videoId) } ?: return emptyList()
        val relatedId = queue.relatedBrowseId
        if (relatedId == null) {
            return queue.items.items
                .map { it.toTrack() }
                .filter { it.id != videoId }
                .distinctBy { it.id }
                .take(20)
        }
        val page = safeCall { client.browsePage(relatedId) } ?: return emptyList()
        return page.sections
            .flatMap { it.items.filterIsInstance<SongItem>() }
            .map { it.toTrack() }
            .filter { it.id != videoId }
            .distinctBy { it.id }
            .take(20)
    }

    private suspend fun chartTopTracks(excludedArtistIds: Set<String?>): List<Track> = coroutineScope {
        val page = safeCall { client.charts() } ?: return@coroutineScope emptyList()
        val artists = page.sections
            .flatMap { it.items.filterIsInstance<ArtistItem>() }
            .distinctBy { it.id }
            .filter { it.id !in excludedArtistIds }
            .take(6)

        artists.map { artist ->
            async {
                val artistPage = safeCall { client.artistPage(artist.id) } ?: return@async emptyList()
                val topSection = artistPage.sections.firstOrNull { section ->
                    section.title?.contains("top", ignoreCase = true) == true &&
                        section.items.any { it is SongItem }
                } ?: artistPage.sections.firstOrNull { section -> section.items.any { it is SongItem } }
                topSection?.items
                    ?.filterIsInstance<SongItem>()
                    ?.map { it.toTrack() }
                    ?.take(5)
                    .orEmpty()
            }
        }.awaitAll().flatten().distinctBy { it.id }
    }

    private suspend fun searchTracks(query: String): List<Track> {
        val page = safeCall { client.search(query) } ?: return emptyList()
        return page.items
            .filterIsInstance<SongItem>()
            .map { it.toTrack() }
            .distinctBy { it.id }
    }

    private fun clean(tracks: List<Track>, profile: TasteProfile): List<Track> =
        tracks.filterNot { profile.isDisliked(it) }

    private fun diversify(tracks: List<Track>, maxPerArtist: Int): List<Track> {
        if (maxPerArtist <= 0) return tracks
        val counts = mutableMapOf<String, Int>()
        val firstPass = mutableListOf<Track>()
        val deferred = mutableListOf<Track>()
        tracks.distinctBy { it.id }.forEach { track ->
            val key = track.artistKey()
            val count = counts[key] ?: 0
            if (count < maxPerArtist) {
                counts[key] = count + 1
                firstPass += track
            } else {
                deferred += track
            }
        }
        return firstPass + deferred
    }

    private fun demoteOverplayed(tracks: List<Track>, profile: TasteProfile): List<Track> {
        fun isOverplayed(track: Track): Boolean =
            (profile.recentTrackCounts[track.id] ?: 0) >= 3 && track.id !in profile.favoriteTrackIds

        return tracks.filterNot { isOverplayed(it) } + tracks.filter { isOverplayed(it) }
    }
}

private const val MIN_HOME_TRACKS = 34
private const val MIN_CHART_TRACKS = 20
private const val SEARCH_FRESH_MS = 6L * 60L * 60L * 1_000L
private const val SEARCH_MAX_AGE_MS = 7L * 24L * 60L * 60L * 1_000L
private const val DETAIL_FRESH_MS = 24L * 60L * 60L * 1_000L
private const val DETAIL_MAX_AGE_MS = 30L * 24L * 60L * 60L * 1_000L
private const val DEFAULT_CALL_TIMEOUT_MS = 12_000L
private const val TAG = "TamaMusicHome"

private val CHART_REQUESTS = listOf(
    Triple(ChartRegion.GLOBAL, "Top 100 Songs Global", "Top Global"),
    Triple(ChartRegion.INDONESIA, "Top 100 Songs Indonesia", "Top Indonesia"),
)

/** Official YouTube Charts containers; used only if search fails. */
private val FALLBACK_CHART_PLAYLISTS = mapOf(
    ChartRegion.GLOBAL to "PL4fGSI1pDJn6puJdseH2Rt9sMvt9E2M4i",
    ChartRegion.INDONESIA to "PL4fGSI1pDJn5ObxTlEPlkkornHXUiKX1z",
)

private suspend fun <T> safeCall(block: suspend () -> T): T? =
    try {
        withTimeoutOrNull(DEFAULT_CALL_TIMEOUT_MS) { block() }
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (_: Throwable) {
        null
    }

private fun SongItem.toTrack(): Track {
    val artistNames = artists
        .mapNotNull { it.name.takeIf(String::isNotBlank) }
        .joinToString(", ")
    return Track(
        id = id,
        title = title.takeIf { it.isNotBlank() } ?: "Tanpa judul",
        artist = artistNames.ifBlank { "Artis tidak dikenal" },
        artistId = artists.firstOrNull()?.id?.takeIf { it.isNotBlank() },
        album = album?.name?.takeIf { it.isNotBlank() },
        albumId = album?.id?.takeIf { it.isNotBlank() },
        artworkUrl = thumbnail?.takeIf { it.isNotBlank() },
        durationSeconds = durationSeconds?.takeIf { it > 0 },
        explicit = explicit,
    )
}

private fun AlbumItem.toAlbumPreview(): AlbumPreview = AlbumPreview(
    id = id,
    title = title.takeIf { it.isNotBlank() } ?: "Tanpa judul",
    artist = artists
        .mapNotNull { it.name.takeIf(String::isNotBlank) }
        .joinToString(", ")
        .ifBlank { "Artis tidak dikenal" },
    artworkUrl = thumbnail?.takeIf { it.isNotBlank() },
    year = year,
    explicit = explicit,
)

private fun ArtistItem.toArtistPreview(): ArtistPreview = ArtistPreview(
    id = id,
    title = title.takeIf { it.isNotBlank() } ?: "Tanpa nama",
    artworkUrl = thumbnail?.takeIf { it.isNotBlank() },
    subtitle = subtitle?.takeIf { it.isNotBlank() },
)
