package io.github.sekari.data.metadata

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.URLEncoder

class KakaoPageUrlTest {
    private val sharedUrl = "https://link-page.kakao.com/open/content?series_id=30000001&keep=a%2Fb+Z"
    private val pageUrl = "https://page.kakao.com/content/30000001?keep=a%2Fb+Z#section"

    @Test
    fun onlySupportedHttpsDetailPathsAreAccepted() {
        assertEquals("30000001", kakaoDetailContentId(pageUrl))
        assertEquals("30000001", kakaoDetailContentId("HTTPS://PAGE.KAKAO.COM:443/content/30000001/"))
        for (url in listOf(
            "http://page.kakao.com/content/30000001",
            "https://page.kakao.com:8443/content/30000001",
            "https://page.kakao.com.evil.test/content/30000001",
            "https://user@page.kakao.com/content/30000001",
            "https://page.kakao.com/content%2F30000001",
            "https://page.kakao.com/content/30000001/../999",
            "https://page.kakao.com/content/５２７４２１７０",
            "https://page.kakao.com/content/30000001/extra",
        )) {
            assertNull(url, kakaoDetailContentId(url))
        }
    }

    @Test
    fun queryValuesAreDecodedOnceAndDuplicateIdentityIsRejected() {
        assertEquals("30000001", kakaoSharedContentId(sharedUrl))
        assertEquals("30000001", kakaoSharedContentId("https://link-page.kakao.com/open/content?series_id=%33%30%30%30%30%30%30%31"))
        for (query in listOf("series_id=", "series_id=+30000001", "series_id=%2535", "series_id=30000001&series%5Fid=30000001")) {
            assertNull(query, kakaoSharedContentId("https://link-page.kakao.com/open/content?$query"))
        }
    }

    @Test
    fun bridgeDecodingKeepsNestedQueryAndNeverUsesTheAppScheme() {
        val nested = "$pageUrl&original=https%3A%2F%2Flink-page.kakao.com%2Fopen%2Fcontent%3Fseries_id%3D30000001"
        val encoded = URLEncoder.encode(nested, "UTF-8")
        val bridge = "https://page.kakao.com/bridge/applink?prurl=$encoded&pscme=kakaopage%3A%2F%2Fopen"
        assertEquals(nested, kakaoBridgeTarget(bridge))
        assertNull(kakaoBridgeTarget("$bridge&pr%75rl=$encoded"))
        assertNull(kakaoBridgeTarget("https://page.kakao.com/bridge/applink?prurl=${URLEncoder.encode(encoded, "UTF-8")}"))
        assertNull(kakaoBridgeTarget("https://page.kakao.com/bridge/applink?pscme=kakaopage%3A%2F%2Fopen"))
    }

    @Test
    fun targetRequiresAgreementBetweenOriginalRequestedAndCurrentPage() {
        val target = KakaoPageTarget(sharedUrl, pageUrl, "30000001")
        assertTrue(target.acceptsPage("https://page.kakao.com/content/30000001/?new=query"))
        assertFalse(target.acceptsPage("https://page.kakao.com/content/999"))
        assertFalse(target.copy(originalUrl = sharedUrl.replace("30000001", "999")).acceptsPage(pageUrl))
        assertFalse(target.copy(pageUrl = pageUrl.replace("30000001", "999")).acceptsPage(pageUrl))
        assertFalse(target.copy(contentId = "999").acceptsPage(pageUrl))
        assertFalse(target.copy(originalUrl = "https://naver.me/30000001").acceptsPage(pageUrl))
    }

    @Test
    fun homeOgIsIdentityEvidenceButNotAnExecutableDetailTarget() {
        val ogUrl = "https://page.kakao.com/home/%ED%8C%8C%EB%8F%84%EC%99%80-%EC%A2%85%EC%9D%B4%EB%B3%84/30000001"
        assertEquals("30000001", kakaoOgContentId(ogUrl))
        assertEquals("30000001", kakaoOgContentId(pageUrl))
        assertNull(kakaoDetailContentId(ogUrl))
        assertNull(kakaoOgContentId("https://page.kakao.com/home/30000001"))
        assertNull(kakaoOgContentId("https://other.test/home/work/30000001"))
    }
}
