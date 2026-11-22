package io.github.sekari.data.metadata

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class PlatformAppUrlTest {
    @Test
    fun ridiKeepsTheShareUrlAndUsesTheBookIdFromDirectUrls() {
        val sharedUrl = "https://link.ridi.com/m2btumd?keep=a%2Fb+Z#section"
        assertEquals(sharedUrl, ridiAppUrl(sharedUrl))
        assertEquals(sharedUrl, ridiAppUrl("HTTPS://LINK.RIDI.COM/m2btumd?keep=a%2Fb+Z#section"))
        assertEquals(
            "ridi://ContentsHome/4766000001/share",
            ridiAppUrl("https://www.ridibooks.com:443/books/4766000001?source=share#detail"),
        )
        assertEquals("ridi://ContentsHome/1019109406/share", ridiAppUrl("http://ridibooks.com/books/1019109406"))
    }

    @Test
    fun ridiRejectsUntrustedOrUnsupportedAppTargets() {
        for (url in listOf(
            "https://link.ridi.com.example.test/m2btumd",
            "http://link.ridi.com/m2btumd",
            "https://link.ridi.com:8443/m2btumd",
            "https://link.ridi.com/",
            "https://link.ridi.com/redirect/m2btumd",
            "https://ridi.airbridge.io/ContentsHome/1019109406/share",
            "https://ridibooks.com/books/0",
            "https://ridibooks.com/books/９",
            "https://ridibooks.com/books/1/../../9",
            "https://user@ridibooks.com/books/1019109406",
            "ridi://ContentsHome/1019109406/share",
        )) {
            assertNull(url, ridiAppUrl(url))
        }
    }

    @Test
    fun kakaoUsesTheSameContentIdForDirectAndSharedUrls() {
        val appUrl = "kakaopage://open/content?series_id=52742170"
        assertEquals(appUrl, kakaoPageAppUrl("https://page.kakao.com/content/52742170/?keep=a%2Fb+Z#section"))
        assertEquals(appUrl, kakaoPageAppUrl("https://link-page.kakao.com/open/content?utm_source=sh_more&series_id=52742170"))
    }

    @Test
    fun kakaoRejectsInvalidHostsPathsAndContentIds() {
        for (url in listOf(
            "https://page.kakao.com.example.test/content/52742170",
            "https://page.kakao.com:8443/content/52742170",
            "http://page.kakao.com/content/52742170",
            "https://page.kakao.com/home/work/52742170",
            "https://page.kakao.com/content/52742170/extra",
            "https://link-page.kakao.com/open/content?series_id=52742170&series%5Fid=1",
            "https://link-page.kakao.com/open/content?series_id=0",
            "https://link-page.kakao.com/open/content?series_id=%2B52742170",
            "kakaopage://open/content?series_id=52742170",
        )) {
            assertNull(url, kakaoPageAppUrl(url))
        }
    }
}
