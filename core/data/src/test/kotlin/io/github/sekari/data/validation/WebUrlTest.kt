package io.github.sekari.data.validation

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class WebUrlTest {
    @Test
    fun validWebUrlsAllowQueryFragmentAndEncodedText() {
        listOf(
            "https://example.com/a?key=%ED%95%9C%EA%B8%80&keep=a+b#fragment",
            "http://example.com:8080/",
            "http://example.com:1/",
            "https://example.com:65535/",
            "HTTPS://LiNk.RiDi.CoM:8443/A?keep=a%2Fb+Z#Part",
            "https://example.com/a(b)",
        ).forEach {
            assertTrue(it, WebUrl.isValid(it))
            assertEquals(it, WebUrl.parseOrNull(it)?.toString())
        }
    }

    @Test
    fun unsafeOrMalformedUrlsCannotBeOpened() {
        listOf(
            "intent://example.com/#Intent;scheme=https;end",
            "javascript:alert(1)",
            "file:///sdcard/private",
            "content://private/data",
            "https://ridi.com@evil.example/",
            "https://user:password@example.com/",
            "https://example.com\\@evil.example/",
            "https://example.com/\nnext",
            "https://example.com/\u0000",
            "https://example.com/a b",
            "https://example.com/%GG",
            "https://example.com:99999/",
            "https://example.com:0/",
            "https://example.com:65536/",
            "https:///missing-host",
            "//example.com/",
            "",
        ).forEach {
            assertFalse(it, WebUrl.isValid(it))
            assertNull(it, WebUrl.parseOrNull(it))
        }
    }
}
