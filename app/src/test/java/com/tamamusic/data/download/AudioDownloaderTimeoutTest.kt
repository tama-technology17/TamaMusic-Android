package com.tamamusic.data.download

import com.sun.net.httpserver.HttpServer
import com.tamamusic.domain.model.ResolvedStream
import io.ktor.client.HttpClient
import io.ktor.client.engine.okhttp.OkHttp
import io.ktor.client.plugins.HttpTimeout
import java.io.File
import java.net.InetSocketAddress
import java.util.UUID
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * A full track transfer is not a metadata request: a slow but healthy body
 * must be allowed to finish even when it takes longer than the shared
 * metadata request timeout.
 */
class AudioDownloaderTimeoutTest {

    @Test
    fun slowDirectBodyOutlivesMetadataRequestTimeout() = runBlocking {
        val totalBytes = 4_096
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.createContext("/audio") { exchange ->
            exchange.sendResponseHeaders(200, totalBytes.toLong())
            exchange.responseBody.use { out ->
                repeat(8) { chunk ->
                    out.write(ByteArray(512) { chunk.toByte() })
                    out.flush()
                    Thread.sleep(100)
                }
            }
        }
        server.start()

        val directory = File(
            System.getProperty("java.io.tmpdir"),
            "tamamusic-download-timeout-" + UUID.randomUUID(),
        )
        val destination = File(directory, "audio.part")
        val client = HttpClient(OkHttp) {
            install(HttpTimeout) {
                // Mirrors the production metadata cap, shortened for the test.
                requestTimeoutMillis = 250L
                connectTimeoutMillis = 2_000L
                socketTimeoutMillis = 2_000L
            }
        }
        try {
            val stream = ResolvedStream.Direct(
                url = "http://127.0.0.1:${server.address.port}/audio",
                headers = emptyMap(),
                contentLengthBytes = totalBytes.toLong(),
                durationMs = 10_000L,
                mimeType = "audio/mp4",
            )

            val written = AudioDownloader(client).download(stream, destination)

            assertEquals(totalBytes.toLong(), written)
            assertEquals(totalBytes.toLong(), destination.length())
        } finally {
            client.close()
            server.stop(0)
            directory.deleteRecursively()
        }
    }
}
