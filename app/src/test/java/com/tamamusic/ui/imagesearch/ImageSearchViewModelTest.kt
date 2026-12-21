package com.tamamusic.ui.imagesearch

import com.tamamusic.data.image.ImageTextRecognizer
import com.tamamusic.data.image.OcrLine
import com.tamamusic.data.image.OcrPage
import com.tamamusic.data.repository.MusicRepository
import com.tamamusic.domain.model.AlbumDetail
import com.tamamusic.domain.model.AppResult
import com.tamamusic.domain.model.ArtistDetail
import com.tamamusic.domain.model.HomeSection
import com.tamamusic.domain.model.Track
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.test.resetMain
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ImageSearchViewModelTest {

    private class FakeRecognizer(
        private val block: suspend (String) -> OcrPage,
    ) : ImageTextRecognizer {
        var closed = false
        override suspend fun recognize(imageUri: String): OcrPage = block(imageUri)
        override fun close() {
            closed = true
        }
    }

    private class FakeRepository(
        private val handler: suspend (String) -> AppResult<List<Track>>,
    ) : MusicRepository {
        val queries = mutableListOf<String>()
        var active = 0
        var maxActive = 0

        override suspend fun searchSongs(query: String): AppResult<List<Track>> {
            queries += query
            active++
            maxActive = maxOf(maxActive, active)
            try {
                return handler(query)
            } finally {
                active--
            }
        }

        override suspend fun homeSections(refreshEpoch: Int): AppResult<List<HomeSection>> =
            error("unused")

        override suspend fun albumDetail(albumId: String): AppResult<AlbumDetail> =
            error("unused")

        override suspend fun artistDetail(artistId: String): AppResult<ArtistDetail> =
            error("unused")

        override suspend fun lyricsForTrack(trackId: String): AppResult<String?> =
            error("unused")
    }

    private fun track(
        id: String,
        title: String,
        artist: String = "Artis",
    ) = Track(
        id = id,
        title = title,
        artist = artist,
        artistId = null,
        album = null,
        albumId = null,
        artworkUrl = "https://example.com/$id.jpg",
        durationSeconds = 200,
    )

    private fun page(vararg songs: Pair<String, String>) = OcrPage(
        width = 1080,
        height = 1920,
        lines = songs.mapIndexed { index, (artist, title) ->
            val y = 200 + index * 140
            OcrLine(
                text = "$artist - $title",
                left = 80,
                top = y,
                right = 760,
                bottom = y + 40,
            )
        },
    )

    private fun withMain(block: suspend kotlinx.coroutines.test.TestScope.() -> Unit) = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        Dispatchers.setMain(dispatcher)
        try {
            block()
        } finally {
            Dispatchers.resetMain()
        }
    }

    @Test
    fun selectingImageExtractsEditableSongs() = withMain {
        val viewModel = ImageSearchViewModel(
            recognizer = FakeRecognizer { page("Hindia" to "Evaluasi", "Tulus" to "Hati-Hati di Jalan") },
            repository = FakeRepository { AppResult.Success(emptyList()) },
        )

        viewModel.onImageSelected("content://photo/1")
        advanceUntilIdle()

        val state = viewModel.state.value
        assertEquals("content://photo/1", state.imageUri)
        assertFalse(state.isRecognizing)
        assertNull(state.ocrError)
        assertEquals(listOf("Evaluasi", "Hati-Hati di Jalan"), state.items.map { it.title })
        assertEquals(listOf("Hindia", "Tulus"), state.items.map { it.artist })
        assertTrue(state.items.all { it.status == SongSearchStatus.Idle })
    }

    @Test
    fun ocrFailureShowsErrorAndKeepsSelectedImage() = withMain {
        val viewModel = ImageSearchViewModel(
            recognizer = FakeRecognizer { error("ocr failed") },
            repository = FakeRepository { AppResult.Success(emptyList()) },
        )

        viewModel.onImageSelected("content://photo/2")
        advanceUntilIdle()

        val state = viewModel.state.value
        assertEquals("content://photo/2", state.imageUri)
        assertFalse(state.isRecognizing)
        assertNotNull(state.ocrError)
        assertTrue(state.items.isEmpty())
    }

    @Test
    fun emptyExtractionLeavesReadyStateWithoutError() = withMain {
        val viewModel = ImageSearchViewModel(
            recognizer = FakeRecognizer { OcrPage(1080, 1920, emptyList()) },
            repository = FakeRepository { AppResult.Success(emptyList()) },
        )

        viewModel.onImageSelected("content://photo/3")
        advanceUntilIdle()

        val state = viewModel.state.value
        assertFalse(state.isRecognizing)
        assertNull(state.ocrError)
        assertTrue(state.items.isEmpty())
    }

    @Test
    fun searchAllUsesTopMatchAndKeepsPerItemErrors() = withMain {
        val repository = FakeRepository { query ->
            when {
                query.startsWith("Alpha") -> AppResult.Success(
                    listOf(
                        track("first", "First Result", "Alpha"),
                        track("first-alt", "First Alt", "Alpha"),
                    ),
                )
                query.startsWith("Beta") -> AppResult.Failure("Tidak ada koneksi")
                else -> AppResult.Success(emptyList())
            }
        }
        val viewModel = ImageSearchViewModel(
            recognizer = FakeRecognizer {
                page("Alpha" to "First", "Beta" to "Second", "Gamma" to "Third")
            },
            repository = repository,
        )
        viewModel.onImageSelected("content://photo/4")
        advanceUntilIdle()

        viewModel.searchAll()
        advanceUntilIdle()

        val state = viewModel.state.value
        assertEquals(
            setOf("Alpha First", "Beta Second", "Gamma Third"),
            repository.queries.toSet(),
        )
        assertEquals(track("first", "First Result", "Alpha"), (state.items[0].status as SongSearchStatus.Found).track)
        assertEquals("Tidak ada koneksi", (state.items[1].status as SongSearchStatus.Failed).message)
        assertEquals(SongSearchStatus.NoMatch, state.items[2].status)
        assertFalse(state.isSearching)
        assertEquals(3, state.searchCompleted)
        assertEquals(3, state.searchTotal)
    }

    @Test
    fun searchAllRunsAtMostThreeRequestsAtOnce() = withMain {
        val repository = FakeRepository { query ->
            delay(100)
            AppResult.Success(listOf(track(query, query)))
        }
        val viewModel = ImageSearchViewModel(
            recognizer = FakeRecognizer {
                page(
                    "A" to "One",
                    "A" to "Two",
                    "A" to "Three",
                    "A" to "Four",
                    "A" to "Five",
                    "A" to "Six",
                )
            },
            repository = repository,
        )
        viewModel.onImageSelected("content://photo/5")
        advanceUntilIdle()

        viewModel.searchAll()
        advanceUntilIdle()

        assertEquals(6, repository.queries.size)
        assertEquals(3, repository.maxActive)
        assertTrue(viewModel.state.value.items.all { it.status is SongSearchStatus.Found })
    }

    @Test
    fun editingDuringSearchDropsStaleResult() = withMain {
        val started = CompletableDeferred<Unit>()
        val gate = CompletableDeferred<Unit>()
        val viewModel = ImageSearchViewModel(
            recognizer = FakeRecognizer { page("Alpha" to "First", "Beta" to "Second") },
            repository = FakeRepository { query ->
                if (query.startsWith("Alpha")) {
                    started.complete(Unit)
                    gate.await()
                    AppResult.Success(listOf(track("stale", "Stale", "Alpha")))
                } else {
                    AppResult.Success(listOf(track("beta", "Second Match", "Beta")))
                }
            },
        )
        viewModel.onImageSelected("content://photo/6")
        advanceUntilIdle()

        viewModel.searchAll()
        runCurrent()
        started.await()
        val firstId = viewModel.state.value.items.first { it.title == "First" }.id

        viewModel.onTitleChange(firstId, "Edited")
        gate.complete(Unit)
        advanceUntilIdle()

        val edited = viewModel.state.value.items.first { it.id == firstId }
        assertEquals("Edited", edited.title)
        assertEquals(SongSearchStatus.Idle, edited.status)
    }

    @Test
    fun deletingDuringSearchRemovesItemAndIgnoresResult() = withMain {
        val gate = CompletableDeferred<Unit>()
        val viewModel = ImageSearchViewModel(
            recognizer = FakeRecognizer { page("Alpha" to "First", "Beta" to "Second") },
            repository = FakeRepository { query ->
                if (query.startsWith("Alpha")) {
                    gate.await()
                    AppResult.Success(listOf(track("stale", "Stale", "Alpha")))
                } else {
                    AppResult.Success(listOf(track("beta", "Second Match", "Beta")))
                }
            },
        )
        viewModel.onImageSelected("content://photo/7")
        advanceUntilIdle()
        viewModel.searchAll()
        runCurrent()
        val firstId = viewModel.state.value.items.first { it.title == "First" }.id

        viewModel.onRemove(firstId)
        gate.complete(Unit)
        advanceUntilIdle()

        assertEquals(listOf("Second"), viewModel.state.value.items.map { it.title })
    }

    @Test
    fun retryItemSearchesJustThatSongAgain() = withMain {
        var attempts = 0
        val repository = FakeRepository { query ->
            attempts++
            if (query.startsWith("Alpha") && attempts == 1) {
                AppResult.Failure("Sementara gagal")
            } else {
                AppResult.Success(listOf(track("ok", "Success", "Alpha")))
            }
        }
        val viewModel = ImageSearchViewModel(
            recognizer = FakeRecognizer { page("Alpha" to "First") },
            repository = repository,
        )
        viewModel.onImageSelected("content://photo/8")
        advanceUntilIdle()
        viewModel.searchAll()
        advanceUntilIdle()
        val itemId = viewModel.state.value.items.single().id
        assertTrue(viewModel.state.value.items.single().status is SongSearchStatus.Failed)

        viewModel.retryItem(itemId)
        advanceUntilIdle()

        val item = viewModel.state.value.items.single()
        assertTrue(item.status is SongSearchStatus.Found)
        assertEquals(2, repository.queries.size)
    }

    @Test
    fun selectingAnotherImageDiscardsStaleOcrResult() = withMain {
        val oldStarted = CompletableDeferred<Unit>()
        val oldGate = CompletableDeferred<OcrPage>()
        val viewModel = ImageSearchViewModel(
            recognizer = FakeRecognizer { uri ->
                if (uri.endsWith("/old")) {
                    oldStarted.complete(Unit)
                    oldGate.await()
                } else {
                    page("New" to "Song")
                }
            },
            repository = FakeRepository { AppResult.Success(emptyList()) },
        )

        viewModel.onImageSelected("content://photo/old")
        runCurrent()
        oldStarted.await()

        viewModel.onImageSelected("content://photo/new")
        advanceUntilIdle()
        oldGate.complete(page("Old" to "Stale"))
        advanceUntilIdle()

        val state = viewModel.state.value
        assertEquals("content://photo/new", state.imageUri)
        assertEquals(listOf("Song"), state.items.map { it.title })
        assertFalse(state.isRecognizing)
    }

    @Test
    fun blankTitleIsNotSearched() = withMain {
        val repository = FakeRepository { AppResult.Success(emptyList()) }
        val viewModel = ImageSearchViewModel(
            recognizer = FakeRecognizer { page("Alpha" to "First", "Beta" to "Second") },
            repository = repository,
        )
        viewModel.onImageSelected("content://photo/9")
        advanceUntilIdle()
        val firstId = viewModel.state.value.items.first().id
        viewModel.onTitleChange(firstId, "   ")

        viewModel.searchAll()
        advanceUntilIdle()

        assertEquals(listOf("Beta Second"), repository.queries)
        assertEquals(SongSearchStatus.Idle, viewModel.state.value.items.first().status)
    }
}
