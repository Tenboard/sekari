package io.github.sekari.data.metadata

import io.github.sekari.data.repository.NaverSeriesLinkRepository
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import mockwebserver3.QueueDispatcher
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.tls.HandshakeCertificates
import okhttp3.tls.HeldCertificate
import okio.Buffer
import java.io.Closeable
import java.io.File
import java.net.InetAddress
import java.net.Proxy
import java.net.UnknownHostException

class LocalMetadataServer : Closeable {
    private val server = MockWebServer()
    private val client: OkHttpClient
    val lookup: WorkMetadataLookup
    val naverSeriesLinks: NaverSeriesLinkRepository
    val requestCount: Int get() = server.requestCount

    init {
        val certificate = HeldCertificate.Builder().addSubjectAlternativeName("localhost").build()
        val trusted = HandshakeCertificates.Builder().addTrustedCertificate(certificate.certificate).build()
        server.useHttps(
            HandshakeCertificates
                .Builder()
                .heldCertificate(certificate)
                .build()
                .sslSocketFactory(),
        )
        server.protocols = listOf(Protocol.HTTP_1_1)
        server.dispatcher = QueueDispatcher().apply { setFailFast(MockResponse.Builder().code(500).build()) }
        server.start(InetAddress.getByAddress("localhost", byteArrayOf(127, 0, 0, 1)), 0)
        val destination = server.url("/")
        client = createMetadataHttpClient()
            .newBuilder()
            .proxy(Proxy.NO_PROXY)
            .sslSocketFactory(trusted.sslSocketFactory(), trusted.trustManager)
            .dns { host ->
                if (host != destination.host) throw UnknownHostException(host)
                listOf(server.socketAddress.address)
            }.addInterceptor { chain ->
                val request = chain.request()
                val localUrl = request.url
                    .newBuilder()
                    .host(destination.host)
                    .port(destination.port)
                    .build()
                chain
                    .proceed(request.newBuilder().url(localUrl).build())
                    .newBuilder()
                    .request(request)
                    .build()
            }.build()
        val fetcher = HtmlFetcher(client)
        lookup = WorkMetadataLookup(fetcher, RidiMetadataParser(), SeriesMetadataParser(), KakaoPageResolver(fetcher))
        naverSeriesLinks = NaverSeriesLinkRepository(fetcher)
    }

    fun coverLoader(cacheDirectory: File): CoverPreviewLoader = CoverPreviewLoader(client, cacheDirectory)

    fun enqueue(response: MockResponse) = server.enqueue(response)

    fun redirect(location: String) {
        server.enqueue(
            MockResponse
                .Builder()
                .code(302)
                .addHeader("Location", location)
                .build(),
        )
    }

    fun image(
        bytes: ByteArray,
        chunked: Boolean = false,
        contentType: String = "image/png",
    ) {
        val body = Buffer().write(bytes)
        val response = MockResponse.Builder().addHeader("Content-Type", contentType)
        if (chunked) response.chunkedBody(body, 8192) else response.body(body)
        server.enqueue(response.build())
    }

    fun html(body: String) {
        server.enqueue(
            MockResponse
                .Builder()
                .addHeader("Content-Type", "text/html; charset=utf-8")
                .body(body)
                .build(),
        )
    }

    override fun close() {
        try {
            client.dispatcher.cancelAll()
            client.connectionPool.evictAll()
            client.dispatcher.executorService.shutdown()
        } finally {
            server.close()
        }
    }
}
