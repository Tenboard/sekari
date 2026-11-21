package io.github.sekari.data.metadata

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.URLEncoder

class KakaoPageUrlTest {
    private val sharedUrl = "https://link-page.kakao.com/open/content?series_id=52742170&keep=a%2Fb+Z"
    private val pageUrl = "https://page.kakao.com/content/52742170?keep=a%2Fb+Z#section"

    @Test
    fun onlyObservedHttpsDetailPathsAreAccepted() {
        assertEquals("52742170", kakaoDetailContentId(pageUrl))
        assertEquals("52742170", kakaoDetailContentId("HTTPS://PAGE.KAKAO.COM:443/content/52742170/"))
        for (url in listOf(
            "http://page.kakao.com/content/52742170",
            "https://page.kakao.com:8443/content/52742170",
            "https://page.kakao.com.evil.test/content/52742170",
            "https://user@page.kakao.com/content/52742170",
            "https://page.kakao.com/content%2F52742170",
            "https://page.kakao.com/content/52742170/../999",
            "https://page.kakao.com/content/５２７４２１７０",
            "https://page.kakao.com/content/52742170/extra",
        )) {
            assertNull(url, kakaoDetailContentId(url))
        }
    }

    @Test
    fun queryValuesAreDecodedOnceAndDuplicateIdentityIsRejected() {
        assertEquals("52742170", kakaoSharedContentId(sharedUrl))
        assertEquals("52742170", kakaoSharedContentId("https://link-page.kakao.com/open/content?series_id=%35%32%37%34%32%31%37%30"))
        for (query in listOf("series_id=", "series_id=+52742170", "series_id=%2535", "series_id=52742170&series%5Fid=52742170")) {
            assertNull(query, kakaoSharedContentId("https://link-page.kakao.com/open/content?$query"))
        }
    }

    @Test
    fun bridgeDecodingKeepsNestedQueryAndNeverUsesTheAppScheme() {
        val nested = "$pageUrl&original=https%3A%2F%2Flink-page.kakao.com%2Fopen%2Fcontent%3Fseries_id%3D52742170"
        val encoded = URLEncoder.encode(nested, "UTF-8")
        val bridge = "https://page.kakao.com/bridge/applink?prurl=$encoded&pscme=kakaopage%3A%2F%2Fopen"
        assertEquals(nested, kakaoBridgeTarget(bridge))
        assertNull(kakaoBridgeTarget("$bridge&pr%75rl=$encoded"))
        assertNull(kakaoBridgeTarget("https://page.kakao.com/bridge/applink?prurl=${URLEncoder.encode(encoded, "UTF-8")}"))
        assertNull(kakaoBridgeTarget("https://page.kakao.com/bridge/applink?pscme=kakaopage%3A%2F%2Fopen"))
    }

    @Test
    fun targetRequiresAgreementBetweenOriginalRequestedAndCurrentPage() {
        val target = KakaoPageTarget(sharedUrl, pageUrl, "52742170")
        assertTrue(target.acceptsPage("https://page.kakao.com/content/52742170/?new=query"))
        assertFalse(target.acceptsPage("https://page.kakao.com/content/999"))
        assertFalse(target.copy(originalUrl = sharedUrl.replace("52742170", "999")).acceptsPage(pageUrl))
        assertFalse(target.copy(pageUrl = pageUrl.replace("52742170", "999")).acceptsPage(pageUrl))
        assertFalse(target.copy(contentId = "999").acceptsPage(pageUrl))
        assertFalse(target.copy(originalUrl = "https://naver.me/52742170").acceptsPage(pageUrl))
    }

    @Test
    fun observedHomeOgIsIdentityEvidenceButNotAnExecutableDetailTarget() {
        val ogUrl = "https://page.kakao.com/home/%EB%8A%91%EB%8C%80%EC%99%80-%ED%96%A5%EC%8B%A0%EB%A3%8C/52742170"
        assertEquals("52742170", kakaoOgContentId(ogUrl))
        assertEquals("52742170", kakaoOgContentId(pageUrl))
        assertNull(kakaoDetailContentId(ogUrl))
        assertNull(kakaoOgContentId("https://page.kakao.com/home/52742170"))
        assertNull(kakaoOgContentId("https://other.test/home/work/52742170"))
    }
}
