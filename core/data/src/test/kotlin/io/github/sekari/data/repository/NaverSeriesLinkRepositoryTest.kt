package io.github.sekari.data.repository

import io.github.sekari.data.metadata.LocalMetadataServer
import kotlinx.coroutines.runBlocking
import mockwebserver3.MockResponse
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class NaverSeriesLinkRepositoryTest {
    private val shortUrl = "https://naver.me/5FERtD2Z"
    private val mobileComic = "https://m.series.naver.com/comic/detail.series?productNo=13278059"
    private val desktopComic = "https://series.naver.com/comic/detail.series?productNo=13278059"
    private val mobileNovel = "https://m.series.naver.com/novel/detail.series?productNo=4130558"

    @Test
    fun shortLinkFollowsTheLegacyDetailRedirectAndUsesTheAppTitleId() =
        runBlocking {
            LocalMetadataServer().use { server ->
                server.enqueue(
                    MockResponse
                        .Builder()
                        .code(307)
                        .addHeader("Location", "https://m.series.naver.com/comic/detail.nhn?originalProductId=669235")
                        .build(),
                )
                server.redirect("https://m.series.naver.com/comic/detail.series?originalProductId=669235")
                server.redirect("/comic/detail.series?productNo=13278059&bannerChanged=false")
                server.html(detail(mobileComic, launcher("669235")))

                assertEquals("669235", server.naverSeriesLinks.appContentId(shortUrl))
                assertEquals(4, server.requestCount)
            }
        }

    @Test
    fun desktopAndOfficialOriginalProductIdLinksResolveThroughMobileDetails() =
        runBlocking {
            LocalMetadataServer().use { server ->
                server.html(detail(mobileComic, launcher("669235")))
                server.redirect("?productNo=4130558&bannerChanged=false")
                server.html(detail(mobileNovel, launcher("360163")))

                assertEquals("669235", server.naverSeriesLinks.appContentId(desktopComic))
                assertEquals(
                    "360163",
                    server.naverSeriesLinks.appContentId("http://series.naver.com/novel/detail.series?originalProductId=360163"),
                )
                assertEquals(3, server.requestCount)
            }
        }

    @Test
    fun unsupportedLinksAndRedirectsDoNotRequestOtherPages() =
        runBlocking {
            LocalMetadataServer().use { server ->
                val unsupported = listOf(
                    "https://naver.me.example.com/5FERtD2Z",
                    "https://ridibooks.com/books/10",
                    "https://m.series.naver.com/comic/detail.series?productNo=13278059&%70roductNo=5",
                    "https://m.series.naver.com/ebook/detail.series?productNo=1674101",
                    "https://m.series.naver.com/comic/detail.series?originalProductId=٠",
                    mobileComic.replace("m.series.naver.com", "m.series.naver.com:444"),
                )
                for (url in unsupported) assertNull(server.naverSeriesLinks.appContentId(url))
                assertEquals(0, server.requestCount)

                val redirects = listOf(
                    "https://ridibooks.com/books/10",
                    mobileComic.replace("https:", "http:"),
                    mobileComic.replace("m.series.naver.com", "m.series.naver.com.example.com"),
                )
                for (url in redirects) {
                    server.redirect(url)
                    assertNull(server.naverSeriesLinks.appContentId(shortUrl))
                }
                assertEquals(redirects.size, server.requestCount)
            }
        }

    @Test
    fun contradictoryIdentityMissingOrAmbiguousLauncherFallsBackToTheWeb() =
        runBlocking {
            LocalMetadataServer().use { server ->
                val valid = detail(mobileComic, launcher("669235"))
                val cases = listOf(
                    detail(mobileComic, launcher("669235") + launcher("669234")),
                    detail(mobileComic, launcher("669235", outsideBanner = true)),
                    detail(mobileComic, launcher("669235,title")),
                    detail(mobileComic, ""),
                    valid.replace("property=\"og:url\" content=\"$mobileComic\"", "property=\"og:url\" content=\"$mobileNovel\""),
                )
                for (html in cases) {
                    server.html(html)
                    assertNull(server.naverSeriesLinks.appContentId(mobileComic))
                }
                assertEquals(cases.size, server.requestCount)
            }
        }

    private fun detail(
        url: String,
        banner: String,
    ): String =
        """
        <html><head>
        <title>작품 상세</title>
        <link rel="canonical" href="${url.replace("m.series.naver.com", "series.naver.com")}">
        <meta property="og:url" content="$url">
        </head><body>$banner</body></html>
        """.trimIndent()

    private fun launcher(
        id: String,
        outsideBanner: Boolean = false,
    ): String {
        val link = """<a class="area_link_inner BookStoreAppLauncher.launchEndDetail($id,false)">앱으로 보기</a>"""
        return if (outsideBanner) link else """<div class="lego_banner_main">$link</div>"""
    }
}
