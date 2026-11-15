package io.github.sekari.data.validation

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class WebUrlTest {
    @Test
    fun validWebUrlsAllowQueryFragmentAndEncodedText() {
        listOf(
            "https://example.com/a?key=%ED%95%9C%EA%B8%80&keep=a+b#fragment",
            "http://example.com:8080/",
            "https://example.com/a(b)",
        ).forEach { assertTrue(it, WebUrl.isValid(it)) }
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
            "https:///missing-host",
            "//example.com/",
            "",
        ).forEach { assertFalse(it, WebUrl.isValid(it)) }
    }
}
