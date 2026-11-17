package io.github.sekari.data.metadata

import io.github.sekari.data.model.Platform
import io.github.sekari.data.model.ValueSource
import io.github.sekari.data.share.parseShareInput
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Test

// HTML 출처 값과 최종 URL은 모델 검증용 합성 자료이며 실제 조회 결과가 아닙니다.
class WorkMetadataTest {
    @Test
    fun blankCandidatesAreRejectedForEverySource() {
        for (source in ValueSource.entries) {
            for (value in listOf("", " ", "\t\n")) {
                assertThrows(IllegalArgumentException::class.java) {
                    MetadataCandidate(value = value, source = source)
                }
            }
        }
    }

    @Test
    fun htmlResultsKeepResolvedUrlsAndSourcesSeparateFromSharedCandidates() {
        val originalUrl = "https://naver.me/5FERtD2Z"
        val share = parseShareInput("공유된 제목\n출처 : 시리즈\n$originalUrl")
        val finalUrl = "https://series.naver.com/comic/detail.series?productNo=1234567"
        val result = WorkMetadataResult(
            originalUrl = originalUrl,
            finalUrl = finalUrl,
            resolvedPlatform = Platform.NAVER_SERIES,
            metadata = WorkMetadata(
                title = MetadataCandidate("HTML에 표시된 제목", ValueSource.HTML),
                authorDisplay = MetadataCandidate("작가 A,작가 B", ValueSource.HTML),
                coverImageUrl = MetadataCandidate("https://example.com/cover.jpg", ValueSource.HTML),
                contentId = MetadataCandidate("1234567", ValueSource.HTML),
            ),
        )

        assertEquals(originalUrl, share.originalUrl)
        assertEquals(Platform.UNKNOWN, share.urlPlatform)
        assertEquals(MetadataCandidate("공유된 제목", ValueSource.SHARED_TEXT), share.candidates.title)
        assertNull(share.candidates.authorDisplay)
        assertNull(share.candidates.coverImageUrl)
        assertNull(share.candidates.contentId)
        assertEquals(originalUrl, result.originalUrl)
        assertEquals(finalUrl, result.finalUrl)
        assertEquals(Platform.NAVER_SERIES, result.resolvedPlatform)
        assertEquals(MetadataCandidate("HTML에 표시된 제목", ValueSource.HTML), result.metadata.title)
        assertEquals(MetadataCandidate("작가 A,작가 B", ValueSource.HTML), result.metadata.authorDisplay)
        assertEquals(MetadataCandidate("https://example.com/cover.jpg", ValueSource.HTML), result.metadata.coverImageUrl)
        assertEquals(MetadataCandidate("1234567", ValueSource.HTML), result.metadata.contentId)
    }
}
