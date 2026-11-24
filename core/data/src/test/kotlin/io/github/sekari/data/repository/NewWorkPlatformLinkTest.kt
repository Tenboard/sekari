package io.github.sekari.data.repository

import io.github.sekari.data.model.NewWorkItem
import io.github.sekari.data.model.Platform
import io.github.sekari.data.model.ValueSource
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Test

class NewWorkPlatformLinkTest {
    @Test
    fun priorPlatformEvidenceSurvivesForAShortLinkOutsideCurrentLookupPaths() {
        val url = "https://naver.me/legacy/work"
        val evidence = mapOf(url to Platform.NAVER_SERIES)
        val item = NewWorkItem(platform = Platform.NAVER_SERIES, rawInput = url)
        assertEquals(ValueSource.HTML.name, item.toPlatformLink(1, evidence).platformSource)
        assertThrows(IllegalArgumentException::class.java) { item.copy(platform = Platform.RIDI).toPlatformLink(1, evidence) }
    }

    @Test
    fun aVerifiedShortUrlKeepsItsPlatformSourceWithoutAnOriginalMetadataResult() {
        val url = "https://naver.me/work?source=1"
        val evidence = mapOf(url to Platform.NAVER_SERIES)
        val item = NewWorkItem(platform = Platform.NAVER_SERIES, rawInput = "$url [카카오페이지] 작품")

        val confirmed = item.toPlatformLink(1, evidence)

        assertEquals(Platform.NAVER_SERIES.name, confirmed.platform)
        assertEquals(ValueSource.HTML.name, confirmed.platformSource)
        assertEquals(url, confirmed.url)
        assertNull(confirmed.finalUrl)
        assertNull(confirmed.externalId)
        assertThrows(IllegalArgumentException::class.java) { item.copy(platform = Platform.RIDI).toPlatformLink(1, evidence) }

        val other = item.copy(rawInput = "https://naver.me/work?source=2").toPlatformLink(1, evidence)
        assertEquals(ValueSource.USER.name, other.platformSource)
    }
}
