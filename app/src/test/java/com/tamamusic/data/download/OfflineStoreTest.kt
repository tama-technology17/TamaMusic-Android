package com.tamamusic.data.download

import com.tamamusic.data.local.LyricsDocumentCodec
import com.tamamusic.domain.model.LyricsDocument
import com.tamamusic.domain.model.LyricsLine
import com.tamamusic.domain.model.LyricsSyncLevel
import com.tamamusic.domain.model.ResolvedStream
import com.tamamusic.domain.model.Track
import java.io.File
import java.io.IOException
import java.util.UUID
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class OfflineStoreTest {

    private val directory = File(
        System.getProperty("java.io.tmpdir"),
        "tamamusic-offline-test-" + UUID.randomUUID(),
    )
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)

    private val track = Track(
        id = "v1",
        title = "Lagu",
        artist = "Artis",
        artistId = null,
        album = "Album",
        albumId = null,
        artworkUrl = null,
        durationSeconds = 200,
    )

    private val stream = ResolvedStream.Direct(
        url = "https://example.invalid/audio",
        headers = emptyMap(),
        contentLengthBytes = 8L,
        durationMs = 200_000L,
        mimeType = "audio/mp4",
    )

    private val lyricsDocument = LyricsDocument(
        trackId = "v1",
        providerId = "lrclib",
        providerName = "LRCLIB",
        syncLevel = LyricsSyncLevel.LINE,
        lines = listOf(LyricsLine("halo", 0, 1_000)),
    )

    @After
    fun tearDown() {
        scope.cancel()
        directory.deleteRecursively()
    }

    private fun store(
        download: suspend (ResolvedStream, File, (Long, Long?) -> Unit) -> Long = { _, dest, progress ->
            dest.writeBytes(ByteArray(8))
            progress(8L, 8L)
            8L
        },
        lyrics: suspend (Track) -> LyricsDocument? = { null },
        onQueueActiveChanged: (Boolean) -> Unit = {},
    ) = OfflineStore(
        directory = directory,
        resolveAudio = { stream },
        downloadAudio = download,
        fetchLyrics = lyrics,
        failureMessage = { "Gagal mengunduh ${it.title}." },
        scope = scope,
        onQueueActiveChanged = onQueueActiveChanged,
    )

    @Test
    fun downloadWritesFileIndexAndLyrics() = runBlocking {
        val store = store(lyrics = { lyricsDocument })
        store.enqueue(listOf(track))
        store.awaitIdle()

        val entry = store.entries.value.single()
        assertEquals("v1", entry.track.id)
        assertEquals("v1.m4a", entry.fileName)
        assertEquals("audio/mp4", entry.mimeType)
        assertEquals(8L, entry.sizeBytes)
        assertTrue(entry.hasLyrics)
        assertEquals(8, store.audioFileFor("v1")!!.readBytes().size)
        assertEquals(
            lyricsDocument,
            LyricsDocumentCodec.decode(File(directory, "lyrics/v1.json").readText()),
        )
        assertEquals(lyricsDocument, store.lyricsDocument("v1"))
        assertTrue(OfflineIndexCodec.decodeQueue(File(directory, "queue.json").readText()).isEmpty())
        assertEquals(1, OfflineIndexCodec.decodeEntries(File(directory, "index.json").readText()).size)
    }

    @Test
    fun downloadSucceedsWithoutLyrics() = runBlocking {
        val store = store(lyrics = { null })
        store.enqueue(listOf(track))
        store.awaitIdle()

        val entry = store.entries.value.single()
        assertFalse(entry.hasLyrics)
        assertFalse(File(directory, "lyrics/v1.json").exists())
    }

    @Test
    fun lyricsFailureKeepsTheAudioDownload() = runBlocking {
        val store = store(lyrics = { throw IOException("lyrics down") })
        store.enqueue(listOf(track))
        store.awaitIdle()

        assertFalse(store.entries.value.single().hasLyrics)
        assertEquals(8, store.audioFileFor("v1")!!.readBytes().size)
    }

    @Test
    fun failedDownloadLeavesNoEntryAndCleansPart() = runBlocking {
        val store = store(download = { _, dest, _ ->
            dest.writeBytes(ByteArray(8))
            throw IOException("network down")
        })
        store.enqueue(listOf(track))
        store.awaitIdle()

        assertTrue(store.entries.value.isEmpty())
        assertNull(store.audioFileFor("v1"))
        assertTrue(store.statuses.value["v1"] is DownloadStatus.Failed)
        assertTrue(File(directory, "audio").listFiles().orEmpty().none { it.name.endsWith(".part") })
        val indexPath = File(directory, "index.json")
        assertTrue(OfflineIndexCodec.decodeEntries(indexPath.takeIf { it.isFile }?.readText()).isEmpty())
    }

    @Test
    fun removeDeletesAudioLyricsAndEntry() = runBlocking {
        val store = store(lyrics = { lyricsDocument })
        store.enqueue(listOf(track))
        store.awaitIdle()
        store.remove("v1")

        assertTrue(store.entries.value.isEmpty())
        assertNull(store.audioFileFor("v1"))
        assertFalse(File(directory, "audio/v1.m4a").exists())
        assertFalse(File(directory, "lyrics/v1.json").exists())
        assertNull(store.lyricsDocument("v1"))
        assertTrue(OfflineIndexCodec.decodeEntries(File(directory, "index.json").readText()).isEmpty())
    }

    @Test
    fun enqueueWhileRunningDoesNotStartASecondDownload() = runBlocking {
        var starts = 0
        val gate = CompletableDeferred<Unit>()
        val store = store(download = { _, dest, _ ->
            starts++
            gate.await()
            dest.writeBytes(ByteArray(8))
            8L
        })
        store.enqueue(listOf(track))
        while (starts == 0) delay(5)
        // Same track again while it runs: the active one counts as queued.
        store.enqueue(listOf(track))
        gate.complete(Unit)
        store.awaitIdle()

        assertEquals(1, starts)
        assertEquals(listOf("v1"), store.entries.value.map { it.track.id })
    }

    @Test
    fun lyricsWithoutADownloadEntryAreNotServed() = runBlocking {
        val store = store()
        // A copy left behind by a failed or removed attempt.
        File(directory, "lyrics").mkdirs()
        File(directory, "lyrics/v1.json").writeText(LyricsDocumentCodec.encode(lyricsDocument))

        assertNull(store.lyricsDocument("v1"))
    }

    @Test
    fun removeWhileRunningCancelsAndLeavesNoEntry() = runBlocking {
        val started = CompletableDeferred<Unit>()
        val store = store(download = { _, _, _ ->
            started.complete(Unit)
            suspendCancellableCoroutine { }
        })
        store.enqueue(listOf(track))
        started.await()
        store.remove("v1")

        assertTrue(store.entries.value.isEmpty())
        assertFalse(store.statuses.value.containsKey("v1"))
        assertTrue(File(directory, "audio").listFiles().orEmpty().none { it.name.endsWith(".part") })
        assertTrue(OfflineIndexCodec.decodeEntries(File(directory, "index.json").readText()).isEmpty())
    }

    @Test
    fun warmUpDeletesStalePartsAndKeepsIndex() = runBlocking {
        val store = store()
        store.enqueue(listOf(track))
        store.awaitIdle()
        File(directory, "audio/stale.m4a.part").writeBytes(ByteArray(4))

        val reopened = store()
        reopened.warmUp()

        assertEquals(listOf("v1"), reopened.entries.value.map { it.track.id })
        assertFalse(File(directory, "audio/stale.m4a.part").exists())
        assertEquals(8, reopened.audioFileFor("v1")!!.readBytes().size)
    }

    @Test
    fun warmUpResumesPersistedQueue() = runBlocking {
        val store = store()
        directory.mkdirs()
        File(directory, "queue.json").writeText(OfflineIndexCodec.encodeQueue(listOf(track)))

        store.warmUp()
        store.awaitIdle()

        assertEquals(listOf("v1"), store.entries.value.map { it.track.id })
    }

    @Test
    fun queueStateReportsActiveProgressPendingAndCompletion() = runBlocking {
        val second = track.copy(id = "v2", title = "Lagu Dua")
        val firstStarted = CompletableDeferred<Unit>()
        val release = CompletableDeferred<Unit>()
        var calls = 0
        val transitions = mutableListOf<Boolean>()
        val store = store(
            download = { _, dest, progress ->
                val call = ++calls
                if (call == 1) {
                    progress(4L, 8L)
                    firstStarted.complete(Unit)
                    release.await()
                }
                dest.writeBytes(ByteArray(8))
                progress(8L, 8L)
                8L
            },
            onQueueActiveChanged = { transitions += it },
        )

        store.enqueue(listOf(track, second))
        firstStarted.await()

        val running = store.queueState.value
        assertEquals("v1", running.activeTrack?.id)
        assertEquals(DownloadStatus.Running(4L, 8L), running.activeStatus)
        assertEquals(1, running.pendingCount)
        assertTrue(running.isActive)
        assertEquals(listOf(true), transitions)

        release.complete(Unit)
        store.awaitIdle()

        val idle = store.queueState.value
        assertNull(idle.activeTrack)
        assertNull(idle.activeStatus)
        assertEquals(0, idle.pendingCount)
        assertFalse(idle.isActive)
        assertEquals(2, idle.completedCount)
        assertEquals(0, idle.failedCount)
        assertEquals(listOf(true, false), transitions)
    }

    @Test
    fun queueStateSummarizesFailuresAndResetsForTheNextRun() = runBlocking {
        val transitions = mutableListOf<Boolean>()
        var fail = true
        val store = store(
            download = { _, dest, progress ->
                if (fail) throw IOException("network down")
                dest.writeBytes(ByteArray(8))
                progress(8L, 8L)
                8L
            },
            onQueueActiveChanged = { transitions += it },
        )

        store.enqueue(listOf(track))
        store.awaitIdle()

        val failed = store.queueState.value
        assertFalse(failed.isActive)
        assertEquals(0, failed.completedCount)
        assertEquals(1, failed.failedCount)
        assertEquals("Lagu", failed.lastFailedTrackTitle)

        fail = false
        store.enqueue(listOf(track.copy(id = "v2", title = "Lagu Dua")))
        store.awaitIdle()

        val done = store.queueState.value
        assertEquals(1, done.completedCount)
        assertEquals(0, done.failedCount)
        assertNull(done.lastFailedTrackTitle)
        assertEquals(listOf(true, false, true, false), transitions)
    }

    @Test
    fun videoLookupNeverReturnsLocalFile() {
        val file = File(directory, "v1.m4a")
        assertNull(localAudioFile(video = true, file = file))
        assertEquals(file, localAudioFile(video = false, file = file))
    }
}
