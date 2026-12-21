package com.tamamusic.data.lyrics

import com.tamamusic.data.local.LyricsMissPolicy
import com.tamamusic.data.local.LyricsMode
import com.tamamusic.data.local.LyricsPreferences
import com.tamamusic.data.local.LyricsStore
import com.tamamusic.domain.model.LyricsDocument
import com.tamamusic.domain.model.LyricsProviderDescriptor
import com.tamamusic.domain.model.LyricsRequest
import com.tamamusic.domain.model.LyricsValidator
import com.tamamusic.domain.model.Track
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import java.util.concurrent.ConcurrentHashMap

class LyricsException(message: String) : Exception(message)

/**
 * Resolves synced lyrics with user-controlled provider selection:
 *
 * 1. per-track override,
 * 2. manual global default (with optional fallback),
 * 3. automatic waterfall in the user's order,
 * 4. InnerTubeX as the final fallback (unless the user moved it).
 *
 * Providers are attempted sequentially with per-provider timeouts and a short
 * in-memory cooldown after failures/rate limits.
 *
 * Resolution is deduplicated per track (concurrent open + prefetch share one
 * network run) instead of being serialized behind a single global lock, and
 * "not found" outcomes are negative-cached briefly so reopening a lyric-less
 * song fails fast instead of re-running the whole waterfall.
 */
class LyricsManager(
    private val providers: LyricsFetcher,
    private val store: LyricsStore,
    private val offlineLyrics: suspend (String) -> LyricsDocument? = { null },
) {

    private val cooldownUntilMs = ConcurrentHashMap<String, Long>()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val inFlight = ConcurrentHashMap<String, Deferred<LyricsDocument>>()

    val descriptors: List<LyricsProviderDescriptor> = LYRICS_PROVIDER_DESCRIPTORS

    /** Valid cached document for [request] under current preferences, if any. */
    suspend fun cached(request: LyricsRequest): LyricsDocument? {
        val preferences = store.preferences()
        val manualProviderId = LyricsSyncSelector.availableManualProviderId(
            preferences.perTrackOverrides[request.trackId]
                ?: if (preferences.mode == LyricsMode.MANUAL) preferences.defaultProviderId else null,
            forced = false,
        )
        return cachedWith(preferences, request, manualProviderId)
    }

    suspend fun resolve(
        request: LyricsRequest,
        forceRefresh: Boolean = false,
        forceProviderId: String? = null,
    ): LyricsDocument {
        if (!forceRefresh) {
            cached(request)?.let { return it }
        }
        val key = request.trackId + "|" + (forceProviderId ?: "auto")
        if (forceRefresh) {
            // Supersede any in-flight run for the same key instead of letting
            // two waterfalls race the same cache file.
            inFlight.remove(key)?.cancel()
            return resolveInternal(request, forceProviderId, forceRefresh = true)
        }
        val deferred = inFlight.computeIfAbsent(key) {
            scope.async { resolveInternal(request, forceProviderId, forceRefresh = false) }
                .also { created ->
                    // Only the deferred's own completion frees the slot: if an
                    // awaiter is cancelled (screen closed), the background run
                    // keeps its dedupe entry instead of forking a second one.
                    created.invokeOnCompletion { inFlight.remove(key, created) }
                }
        }
        return deferred.await()
    }

    /**
     * Warms the lyrics cache for [track] in the background so opening the
     * lyrics view later is instant. Safe to call on every track change:
     * cached and negative-cached tracks return immediately, and concurrent
     * calls for the same track share one resolution.
     */
    fun prefetch(track: Track) {
        val request = LyricsRequest(
            trackId = track.id,
            title = track.title,
            artist = track.artist,
            album = track.album,
            durationMs = track.durationMs ?: 0L,
        )
        scope.launch {
            try {
                resolve(request)
            } catch (_: CancellationException) {
                // Prefetch must never disturb playback.
            } catch (_: Throwable) {
                // Missing lyrics during prefetch are cached as a negative
                // result inside resolveInternal; nothing else to do here.
            }
        }
    }

    private suspend fun cachedWith(
        preferences: LyricsPreferences,
        request: LyricsRequest,
        manualProviderId: String?,
    ): LyricsDocument? {
        if (manualProviderId != null) {
            store.document(request.trackId, manualProviderId)?.let { cached ->
                if (LyricsValidator.isValid(cached, request)) return cached
            }
        } else {
            var best: LyricsDocument? = null
            for (providerId in orderedAvailableProviders(preferences)) {
                val cached = store.document(request.trackId, providerId) ?: continue
                if (!LyricsValidator.isValid(cached, request)) continue
                val chosen = LyricsSyncSelector.choose(best, cached)
                best = chosen
                if (LyricsSyncSelector.isWordOrBetter(chosen)) break
            }
            if (best != null) return best
        }
        // Lyrics saved with a download are the user's own copy: they survive
        // cache eviction and remain valid in manual mode.
        offlineDocument(request.trackId)?.let { document ->
            if (LyricsValidator.isValid(document, request)) return document
        }
        return null
    }

    private suspend fun offlineDocument(trackId: String): LyricsDocument? =
        try {
            offlineLyrics(trackId)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Throwable) {
            null
        }

    private suspend fun resolveInternal(
        request: LyricsRequest,
        forceProviderId: String?,
        forceRefresh: Boolean,
    ): LyricsDocument {
        val preferences = store.preferences()
        val overrideProviderId = preferences.perTrackOverrides[request.trackId]
        val configurManualProviderId = overrideProviderId
            ?: if (preferences.mode == LyricsMode.MANUAL) preferences.defaultProviderId else null
        val manualProviderId = forceProviderId
            ?: LyricsSyncSelector.availableManualProviderId(configurManualProviderId, forced = false)

        if (!forceRefresh) {
            cachedWith(preferences, request, manualProviderId)?.let { return it }
            if (manualProviderId == null) {
                val markedAt = store.negativeMark(request.trackId)
                if (LyricsMissPolicy.isFresh(markedAt, System.currentTimeMillis(), LyricsStore.NEGATIVE_TTL_MS)) {
                    throw LyricsException("Lirik tidak ditemukan dari semua sumber.")
                }
            }
        }

        val errors = mutableListOf<String>()

        suspend fun attempt(providerId: String, allowCooldownSkip: Boolean): LyricsDocument? {
            val descriptor = descriptors.firstOrNull { it.id == providerId } ?: return null
            if (!descriptor.available) {
                errors += "${descriptor.displayName}: tidak tersedia"
                return null
            }
            if (allowCooldownSkip && isCoolingDown(providerId)) {
                errors += "${descriptor.displayName}: cooldown"
                return null
            }

            val document = try {
                withTimeoutOrNull(PROVIDER_TIMEOUT_MS) { providers.fetch(providerId, request) }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Throwable) {
                markCooldown(providerId, error)
                errors += "${descriptor.displayName}: ${error.message ?: error::class.simpleName}"
                return null
            } ?: run {
                errors += "${descriptor.displayName}: tidak ditemukan"
                return null
            }

            if (!LyricsValidator.isValid(document, request)) {
                errors += "${descriptor.displayName}: hasil tidak cocok/tidak valid"
                return null
            }

            store.saveDocument(document)
            cooldownUntilMs.remove(providerId)
            return document
        }

        if (manualProviderId != null) {
            attempt(manualProviderId, allowCooldownSkip = false)?.let { return it }
            if (!preferences.allowFallbackWhenManual && forceProviderId == null) {
                throw LyricsException(
                    "Sumber pilihan gagal. " + errors.joinToString("; "),
                )
            }
        }

        var best: LyricsDocument? = null

        for (providerId in orderedAvailableProviders(preferences)) {
            if (providerId == manualProviderId) continue
            val document = attempt(providerId, allowCooldownSkip = true) ?: continue
            val chosen = LyricsSyncSelector.choose(best, document)
            best = chosen
            if (LyricsSyncSelector.isWordOrBetter(chosen)) return chosen
        }

        // InnerTubeX is normally last in the persisted order. If a custom order
        // somehow removed it, still use it as the final fallback.
        if (PROVIDER_INNERTUBEX !in orderedAvailableProviders(preferences)) {
            attempt(PROVIDER_INNERTUBEX, allowCooldownSkip = false)?.let { document ->
                val chosen = LyricsSyncSelector.choose(best, document)
                best = chosen
                if (LyricsSyncSelector.isWordOrBetter(chosen)) return chosen
            }
        }
        best?.let { return it }

        // Last resort when every provider fails (or the device is offline): a
        // document saved with the download is still the right lyrics.
        offlineDocument(request.trackId)?.let { document ->
            if (LyricsValidator.isValid(document, request)) return document
        }

        // Remember the miss (auto mode only) so the next open fails fast
        // instead of paying the full waterfall timeout again. An explicit
        // manual refresh that fails must not poison the negative cache.
        if (manualProviderId == null && forceProviderId == null && !forceRefresh) {
            runCatching { store.saveNegative(request.trackId) }
        }

        throw LyricsException(
            if (errors.isEmpty()) {
                "Lirik tidak ditemukan dari semua sumber."
            } else {
                errors.joinToString("; ")
            },
        )
    }

    private fun orderedAvailableProviders(
        preferences: LyricsPreferences,
    ): List<String> {
        val availableIds = descriptors.filter { it.available }.map { it.id }.toSet()
        val ordered = mutableListOf<String>()
        preferences.providerOrder.forEach { providerId ->
            if (providerId in availableIds &&
                providerId !in preferences.disabledProviders &&
                providerId !in ordered
            ) {
                ordered += providerId
            }
        }
        DEFAULT_LYRICS_ORDER.forEach { providerId ->
            if (providerId in availableIds &&
                providerId !in preferences.disabledProviders &&
                providerId !in ordered
            ) {
                ordered += providerId
            }
        }
        return ordered
    }

    private fun isCoolingDown(providerId: String): Boolean {
        val until = cooldownUntilMs[providerId] ?: return false
        return System.currentTimeMillis() < until
    }

    private fun markCooldown(providerId: String, error: Throwable) {
        val delayMs = if ((error as? LyricsProviderException)?.httpCode == 429) {
            120_000L
        } else {
            30_000L
        }
        cooldownUntilMs[providerId] = System.currentTimeMillis() + delayMs
    }

    private companion object {
        const val PROVIDER_TIMEOUT_MS = 10_000L
    }
}
