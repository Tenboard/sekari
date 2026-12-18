package io.github.sekari.data.update

import okhttp3.HttpUrl
import okhttp3.Interceptor
import okhttp3.OkHttpClient
import okhttp3.Response
import java.net.ProtocolException
import kotlin.time.Duration.Companion.seconds

private const val RELEASE_PATH = "/Tenboard/sekari/releases"
internal const val LATEST_UPDATE_URL = "https://github.com$RELEASE_PATH/latest/download/update.json"
private const val MAX_REDIRECTS = 5
private val assetHosts = setOf("release-assets.githubusercontent.com", "objects.githubusercontent.com")

internal fun releaseApkUrl(versionName: String) = "https://github.com$RELEASE_PATH/download/v$versionName/sekari.apk"

internal fun createAppUpdateHttpClient(): OkHttpClient =
    OkHttpClient
        .Builder()
        .connectTimeout(5.seconds)
        .readTimeout(10.seconds)
        .callTimeout(15.seconds)
        .followRedirects(false)
        .addInterceptor(::followReleaseRedirects)
        .build()

// 최신 릴리스 주소에서 버전별 주소와 서명된 파일 주소로 이동할 수 있습니다.
private fun followReleaseRedirects(chain: Interceptor.Chain): Response {
    var request = chain.request()
    val original = request.url
    var redirects = 0
    while (true) {
        val response = chain.proceed(request)
        if (!response.isRedirect) return response

        val next = response.use {
            it.headers
                .values("Location")
                .singleOrNull()
                ?.let(request.url::resolve)
        }
        if (redirects >= MAX_REDIRECTS || next == null || !next.isReleaseUrl(original)) {
            throw ProtocolException("Invalid update redirect")
        }
        request = request.newBuilder().url(next).build()
        redirects++
    }
}

private fun HttpUrl.isReleaseUrl(original: HttpUrl): Boolean {
    if (!isHttps || port != 443 || username.isNotEmpty() || password.isNotEmpty()) return false
    if (host in assetHosts) return true
    if (original.encodedPath.endsWith("/sekari.apk")) {
        return host == original.host && encodedPath == original.encodedPath
    }
    return host == "github.com" &&
        encodedPath.startsWith("$RELEASE_PATH/download/", ignoreCase = true) &&
        encodedPath.endsWith("/update.json")
}
