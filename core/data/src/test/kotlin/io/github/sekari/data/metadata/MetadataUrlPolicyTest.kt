package io.github.sekari.data.metadata

import io.github.sekari.data.validation.MAX_SHARE_LENGTH
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class MetadataUrlPolicyTest {
    @Test
    fun exactSupportedHostsAllowOnlyTheDefaultPortForEachWebScheme() {
        val hosts = listOf(
            "link.ridi.com",
            "ridibooks.com",
            "www.ridibooks.com",
            "series.naver.com",
            "m.series.naver.com",
            "link-page.kakao.com",
            "page.kakao.com",
            "naver.me",
        )
        val schemeAndPort = listOf("http" to "", "http" to ":80", "https" to "", "https" to ":443")
        for (host in hosts) {
            for ((scheme, port) in schemeAndPort) {
                val url = "$scheme://$host$port/path?keep=a%2Fb+Z#fragment"
                assertNull(url, MetadataUrlPolicy.validate(url))
            }
        }
        assertNull(MetadataUrlPolicy.validate("HTTPS://LiNk.RiDi.CoM:443/Book?Keep=A%2fb#Part"))
        assertNull(MetadataUrlPolicy.validate("HTTP://NAVER.ME:80/Short"))
    }

    @Test
    fun validUnsupportedHostsAreRejectedIncludingLookalikesAndLocalAddresses() {
        val urls = listOf(
            "https://example.com/",
            "https://link.ridi.com.example.com/",
            "https://fake-link.ridi.com/",
            "https://ridibooks.com./",
            "https://www.naver.me/",
            "https://example.com/series.naver.com?next=https://page.kakao.com/",
            "https://localhost/",
            "http://127.0.0.1/",
            "http://192.168.0.1/",
            "https://[::1]/",
        )
        for (url in urls) {
            assertEquals(url, HtmlFetchFailureReason.UNSUPPORTED_URL, MetadataUrlPolicy.validate(url))
        }
    }

    @Test
    fun validNonDefaultPortsAreUnsupportedEvenOnAllowedHosts() {
        val urls = listOf(
            "http://ridibooks.com:443/book",
            "https://ridibooks.com:80/book",
            "http://link.ridi.com:8080/book",
            "https://series.naver.com:8443/book",
            "https://page.kakao.com:1/content",
            "https://naver.me:65535/short",
        )
        for (url in urls) {
            assertEquals(url, HtmlFetchFailureReason.UNSUPPORTED_URL, MetadataUrlPolicy.validate(url))
        }
    }

    @Test
    fun malformedOrUnsafeUrlsAreInvalidBeforeHostAndPortPolicy() {
        val urls = listOf(
            "",
            "/relative/path",
            "//ridibooks.com/book",
            "file:///ridibooks.com/book",
            "intent://ridibooks.com/#Intent;scheme=https;end",
            "https://%72idibooks.com/book",
            "https:///missing-host",
            "https://user:password@ridibooks.com/book",
            "https://ridibooks.com@example.com/book",
            "https://ridibooks.com\\@example.com/book",
            "https://ridibooks.com:0/book",
            "https://ridibooks.com:65536/book",
            "https://ridibooks.com:invalid/book",
            "https://ridibooks.com/%GG",
            "https://ridibooks.com/a b",
            "https://ridibooks.com/book\n",
            "https://ridibooks.com/book\u0000",
        )
        for (url in urls) {
            assertEquals(url, HtmlFetchFailureReason.INVALID_URL, MetadataUrlPolicy.validate(url))
        }
    }

    @Test
    fun requestUrlsUseTheExistingLengthLimit() {
        val prefix = "https://ridibooks.com/"
        val url = prefix + "a".repeat(MAX_SHARE_LENGTH - prefix.length)

        assertNull(MetadataUrlPolicy.validate(url))
        assertEquals(HtmlFetchFailureReason.INVALID_URL, MetadataUrlPolicy.validate(url + "a"))
    }
}
