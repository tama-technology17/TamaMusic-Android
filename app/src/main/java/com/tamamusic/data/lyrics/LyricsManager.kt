package com.tamamusic.data.lyrics

import com.tamamusic.data.local.LyricsMode
import com.tamamusic.data.local.LyricsStore
import com.tamamusic.domain.model.LyricsDocument
import com.tamamusic.domain.model.LyricsProviderDescriptor
import com.tamamusic.domain.model.LyricsRequest
import com.tamamusic.domain.model.LyricsValidator
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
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
 */
class LyricsManager(
    private val providers: LyricsProviders,
    private val store: LyricsStore,
) {

    private val cooldownUntilMs = ConcurrentHashMap<String, Long>()
    private val resolveLock = Mutex()

    val descriptors: List<LyricsProviderDescriptor> = LYRICS_PROVIDER_DESCRIPTORS

    suspend fun resolve(
        request: LyricsRequest,
        forceRefresh: Boolean = false,
        forceProviderId: String? = null,
    ): LyricsDocument = resolveLock.withLock {
        val preferences = store.preferences()
        val overrideProviderId = preferences.perTrackOverrides[request.trackId]
        val manualProviderId = forceProviderId
            ?: overrideProviderId
            ?: if (preferences.mode == LyricsMode.MANUAL) preferences.defaultProviderId else null

        if (!forceRefresh) {
            if (manualProviderId != null) {
                store.document(request.trackId, manualProviderId)?.let { cached ->
                    if (LyricsValidator.isValid(cached, request)) return@withLock cached
                }
            } else {
                for (providerId in orderedAvailableProviders(preferences)) {
                    store.document(request.trackId, providerId)?.let { cached ->
                        if (LyricsValidator.isValid(cached, request)) return@withLock cached
                    }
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
            attempt(manualProviderId, allowCooldownSkip = false)?.let { return@withLock it }
            if (!preferences.allowFallbackWhenManual && forceProviderId == null) {
                throw LyricsException(
                    "Sumber pilihan gagal. " + errors.joinToString("; "),
                )
            }
        }

        for (providerId in orderedAvailableProviders(preferences)) {
            if (providerId == manualProviderId) continue
            attempt(providerId, allowCooldownSkip = true)?.let { return@withLock it }
        }

        // InnerTubeX is normally last in the persisted order. If a custom order
        // somehow removed it, still use it as the final fallback.
        if (PROVIDER_INNERTUBEX !in orderedAvailableProviders(preferences)) {
            attempt(PROVIDER_INNERTUBEX, allowCooldownSkip = false)?.let { return@withLock it }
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
        preferences: com.tamamusic.data.local.LyricsPreferences,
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
