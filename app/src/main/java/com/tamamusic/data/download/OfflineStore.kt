package com.tamamusic.data.download

import android.content.Context
import android.util.Log
import com.tamamusic.data.local.LyricsDocumentCodec
import com.tamamusic.data.lyrics.LyricsManager
import com.tamamusic.data.remote.StreamProvider
import com.tamamusic.domain.model.LyricsDocument
import com.tamamusic.domain.model.LyricsRequest
import com.tamamusic.domain.model.ResolvedStream
import com.tamamusic.domain.model.Track
import io.ktor.client.HttpClient
import java.io.File
import java.util.UUID
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Owns offline audio and lyrics: the downloads folder, the JSON index, and the
 * persisted queue.
 *
 * Audio is resolved exactly like playback (audio-only SABR or direct) and only
 * becomes visible in [entries] after the downloader validated it. Removing or
 * cancelling never leaves a playable fragment behind. The queue runs while the
 * process lives; a queue interrupted by a process death resumes on next launch.
 */
class OfflineStore internal constructor(
    directory: File,
    private val resolveAudio: suspend (String) -> ResolvedStream,
    private val downloadAudio: suspend (ResolvedStream, File, (Long, Long?) -> Unit) -> Long,
    private val fetchLyrics: suspend (Track) -> LyricsDocument?,
    private val scope: CoroutineScope,
) {
    constructor(
        context: Context,
        streamProvider: StreamProvider,
        httpClient: HttpClient,
        lyricsManager: LyricsManager,
        scope: CoroutineScope,
    ) : this(
        directory = File(context.filesDir, DIRECTORY_NAME),
        resolveAudio = { id -> streamProvider.resolve(id, wantVideo = false) },
        downloadAudio = { stream, destination, onProgress ->
            AudioDownloader(httpClient).download(stream, destination, onProgress)
        },
        fetchLyrics = { track ->
            withTimeoutOrNull(LYRICS_TIMEOUT_MS) {
                lyricsManager.resolve(
                    LyricsRequest(
                        trackId = track.id,
                        title = track.title,
                        artist = track.artist,
                        album = track.album,
                        durationMs = track.durationMs ?: 0L,
                    ),
                )
            }
        },
        scope = scope,
    )

    private val directory = directory
    private val audioDir = File(directory, AUDIO_DIR_NAME)
    private val lyricsDir = File(directory, LYRICS_DIR_NAME)
    private val indexFile = File(directory, INDEX_FILE_NAME)
    private val queueFile = File(directory, QUEUE_FILE_NAME)

    private val lock = Any()
    private val pending = ArrayDeque<Track>()
    private val lyricsCache = HashMap<String, LyricsDocument>()
    private var workerJob: Job? = null

    @Volatile
    private var activeId: String? = null

    private val _entries = MutableStateFlow<List<OfflineTrack>>(emptyList())
    val entries: StateFlow<List<OfflineTrack>> = _entries.asStateFlow()

    private val _statuses = MutableStateFlow<Map<String, DownloadStatus>>(emptyMap())
    val statuses: StateFlow<Map<String, DownloadStatus>> = _statuses.asStateFlow()

    private val _message = MutableStateFlow<String?>(null)
    val message: StateFlow<String?> = _message.asStateFlow()

    // -- Lookup -------------------------------------------------------------

    /** Local audio for [trackId], or null when it is not downloaded. */
    fun audioFileFor(trackId: String): File? {
        val entry = _entries.value.firstOrNull { it.track.id == trackId } ?: return null
        val file = File(audioDir, entry.fileName)
        return file.takeIf { it.isFile && it.length() > 0L }
    }

    /** Lyrics copy saved with the download; null when absent or unreadable. */
    suspend fun lyricsDocument(trackId: String): LyricsDocument? {
        synchronized(lock) { lyricsCache[trackId] }?.let { return it }
        val file = lyricsFile(trackId)
        if (!file.isFile) return null
        val document = withContext(Dispatchers.IO) {
            runCatching { LyricsDocumentCodec.decode(file.readText()) }.getOrNull()
        } ?: return null
        synchronized(lock) { lyricsCache[trackId] = document }
        return document
    }

    // -- Queue --------------------------------------------------------------

    /** Queues [tracks] for download, skipping what is already saved or queued. */
    fun enqueue(tracks: List<Track>) {
        if (tracks.isEmpty()) return
        scope.launch { enqueueInternal(tracks) }
    }

    /** Drops a queued track and aborts it if it is the one downloading now. */
    fun cancel(trackId: String) {
        scope.launch {
            stopActive(trackId)
            setStatus(trackId, null)
            persistQueue()
        }
    }

    /** Deletes the downloaded audio (and lyrics) for one track. */
    suspend fun remove(trackId: String) {
        stopActive(trackId)
        withContext(Dispatchers.IO) {
            partFile(trackId).delete()
            val entry = _entries.value.firstOrNull { it.track.id == trackId }
            if (entry != null) File(audioDir, entry.fileName).delete()
            lyricsFile(trackId).delete()
        }
        _entries.update { list -> list.filterNot { it.track.id == trackId } }
        synchronized(lock) { lyricsCache.remove(trackId) }
        setStatus(trackId, null)
        persistIndex()
        persistQueue()
    }

    /** Deletes every download. */
    suspend fun clearAll() {
        val job = synchronized(lock) {
            pending.clear()
            workerJob
        }
        job?.cancelAndJoin()
        withContext(Dispatchers.IO) {
            audioDir.listFiles()?.forEach { it.delete() }
            lyricsDir.listFiles()?.forEach { it.delete() }
        }
        _entries.value = emptyList()
        _statuses.value = emptyMap()
        synchronized(lock) { lyricsCache.clear() }
        persistIndex()
        persistQueue()
    }

    fun dismissMessage() {
        _message.value = null
    }

    // -- Startup ------------------------------------------------------------

    /** Restores the index, removes stale partial files, resumes the queue. */
    suspend fun warmUp() {
        val restoredQueue = withContext(Dispatchers.IO) {
            directory.mkdirs()
            audioDir.mkdirs()
            lyricsDir.mkdirs()
            directory.walkTopDown()
                .filter { it.isFile && it.name.endsWith(PART_SUFFIX) }
                .forEach { it.delete() }
            val decoded = if (indexFile.isFile) {
                OfflineIndexCodec.decodeEntries(indexFile.readText())
            } else {
                emptyList()
            }
            val valid = decoded.filter { entry ->
                val file = File(audioDir, entry.fileName)
                file.isFile && file.length() > 0L
            }
            _entries.value = valid
            if (valid.size != decoded.size) persistIndex()
            if (queueFile.isFile) OfflineIndexCodec.decodeQueue(queueFile.readText()) else emptyList()
        }
        if (restoredQueue.isNotEmpty()) enqueueInternal(restoredQueue)
    }

    // -- Worker -------------------------------------------------------------

    private suspend fun enqueueInternal(tracks: List<Track>) {
        val added = synchronized(lock) {
            val downloaded = _entries.value.mapTo(HashSet()) { it.track.id }
            val queued = pending.mapTo(HashSet()) { it.id }
            val accepted = pendingDownloads(tracks, downloaded, queued)
            pending.addAll(accepted)
            accepted
        }
        if (added.isEmpty()) return
        _statuses.update { current ->
            current + added.associate { it.id to DownloadStatus.Queued }
        }
        persistQueue()
        startWorker()
    }

    private fun startWorker() {
        synchronized(lock) {
            if (workerJob?.isActive == true) return
            workerJob = scope.launch { runWorker() }
        }
    }

    private suspend fun runWorker() {
        try {
            while (true) {
                val next = synchronized(lock) { pending.removeFirstOrNull() } ?: break
                activeId = next.id
                try {
                    downloadOne(next)
                } catch (cancelled: CancellationException) {
                    withContext(Dispatchers.IO) { partFile(next.id).delete() }
                    throw cancelled
                } catch (error: Throwable) {
                    handleFailure(next, error)
                } finally {
                    activeId = null
                }
                persistQueue()
            }
        } finally {
            synchronized(lock) { workerJob = null }
            val more = synchronized(lock) { pending.isNotEmpty() }
            if (more) startWorker()
        }
    }

    private suspend fun downloadOne(track: Track) {
        val id = track.id
        val part = partFile(id)
        withContext(Dispatchers.IO) {
            audioDir.mkdirs()
            part.delete()
        }
        setStatus(id, DownloadStatus.Running(0L, null))
        log("download start id=$id")
        val stream = resolveAudio(id)
        val bytes = downloadAudio(stream, part) { written, total ->
            setStatus(id, DownloadStatus.Running(written, total))
        }
        val lyrics = fetchOfflineLyrics(track)
        val hasLyrics = lyrics != null && runCatching { writeLyrics(id, lyrics) }.getOrDefault(false)
        val fileName = "${safeId(id)}.${audioExtensionFor(stream.mimeType)}"
        withContext(Dispatchers.IO) { moveFile(part, File(audioDir, fileName)) }
        val entry = OfflineTrack(
            track = track,
            fileName = fileName,
            mimeType = stream.mimeType,
            sizeBytes = bytes,
            downloadedAtMs = System.currentTimeMillis(),
            hasLyrics = hasLyrics,
        )
        _entries.update { list -> list.filterNot { it.track.id == id } + entry }
        persistIndex()
        setStatus(id, null)
        log("download done id=$id bytes=$bytes lyrics=$hasLyrics")
    }

    private suspend fun handleFailure(track: Track, error: Throwable) {
        withContext(Dispatchers.IO) { partFile(track.id).delete() }
        setStatus(track.id, DownloadStatus.Failed(FAILURE_REASON))
        _message.value = "Gagal mengunduh ${track.title}."
        log("download failed id=${track.id} error=${error::class.simpleName}")
    }

    private suspend fun stopActive(trackId: String) {
        val job = synchronized(lock) {
            pending.removeAll { it.id == trackId }
            if (activeId == trackId) workerJob else null
        }
        job?.cancelAndJoin()
    }

    private suspend fun fetchOfflineLyrics(track: Track): LyricsDocument? =
        try {
            fetchLyrics(track)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Throwable) {
            log("lyrics failed id=${track.id} error=${error::class.simpleName}")
            null
        }

    // -- Persistence --------------------------------------------------------

    private suspend fun persistIndex() {
        val text = OfflineIndexCodec.encodeEntries(_entries.value)
        withContext(Dispatchers.IO) { writeAtomically(indexFile, text) }
    }

    private suspend fun persistQueue() {
        val text = synchronized(lock) { OfflineIndexCodec.encodeQueue(pending.toList()) }
        withContext(Dispatchers.IO) { writeAtomically(queueFile, text) }
    }

    private fun writeAtomically(file: File, text: String) {
        file.parentFile?.mkdirs()
        val tmp = File(file.parentFile, file.name + "." + UUID.randomUUID() + ".tmp")
        try {
            tmp.writeText(text)
            if (!tmp.renameTo(file)) {
                tmp.copyTo(file, overwrite = true)
                tmp.delete()
            }
        } catch (error: Throwable) {
            tmp.delete()
            throw error
        }
    }

    private fun writeLyrics(trackId: String, document: LyricsDocument): Boolean {
        lyricsDir.mkdirs()
        writeAtomically(lyricsFile(trackId), LyricsDocumentCodec.encode(document))
        synchronized(lock) { lyricsCache[trackId] = document }
        return true
    }

    private fun moveFile(source: File, destination: File) {
        destination.parentFile?.mkdirs()
        if (source.renameTo(destination)) return
        source.copyTo(destination, overwrite = true)
        source.delete()
    }

    /** Logcat only; `android.util.Log` is a stub under JVM unit tests. */
    private fun log(message: String) {
        runCatching { Log.d(TAG, message) }
    }

    private fun setStatus(trackId: String, status: DownloadStatus?) {
        _statuses.update { current ->
            if (status == null) current - trackId else current + (trackId to status)
        }
    }

    // -- Files --------------------------------------------------------------

    private fun partFile(trackId: String): File = File(audioDir, safeId(trackId) + PART_SUFFIX)

    private fun lyricsFile(trackId: String): File = File(lyricsDir, safeId(trackId) + ".json")

    private fun safeId(trackId: String): String =
        trackId.replace(Regex("[^A-Za-z0-9_-]"), "_")

    /** Test hook: waits until the queue is drained and the worker stopped. */
    internal suspend fun awaitIdle() {
        while (true) {
            val busy = synchronized(lock) { pending.isNotEmpty() || workerJob?.isActive == true }
            if (!busy) return
            delay(5)
        }
    }

    private companion object {
        const val TAG = "TamaDownload"
        const val DIRECTORY_NAME = "downloads"
        const val AUDIO_DIR_NAME = "audio"
        const val LYRICS_DIR_NAME = "lyrics"
        const val INDEX_FILE_NAME = "index.json"
        const val QUEUE_FILE_NAME = "queue.json"
        const val PART_SUFFIX = ".part"
        const val FAILURE_REASON = "Unduhan gagal."
        const val LYRICS_TIMEOUT_MS = 20_000L
    }
}

/** Local downloads are audio only: video mode must always hit the network. */
internal fun localAudioFile(video: Boolean, file: File?): File? = if (video) null else file
