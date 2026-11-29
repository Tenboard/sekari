package io.github.sekari.data.repository

import io.github.sekari.data.Edition
import io.github.sekari.data.EditionUnit
import io.github.sekari.data.HoldingRange
import io.github.sekari.data.PlatformLink
import io.github.sekari.data.Work
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class WorkMergePlanTest {
    private val source = Work(1, "처음 작품", "COMIC", "작가 A", "a.jpg")
    private val target = Work(2, "상대 작품", "COMIC", "작가 B", "b.jpg")
    private val sourceVolume = Edition(11, 1, EditionUnit.VOLUME)
    private val targetVolume = Edition(12, 2, EditionUnit.VOLUME)
    private val sourceLink = PlatformLink(21, 11, "RIDI", "https://ridibooks.com/books/1", rawInput = "공유 A")
    private val targetLink = PlatformLink(22, 12, "RIDI", sourceLink.url, rawInput = "공유 B")
    private val original = MergeSnapshot(
        listOf(source, target),
        listOf(sourceVolume, targetVolume),
        listOf(sourceLink, targetLink),
        listOf(HoldingRange(31, 21, 1, 3), HoldingRange(32, 22, 3, 6), HoldingRange(33, 22, 8, 8)),
    )
    private val pair = MergePair(1, 2, original, emptySet())
    private val after = pair.merged(MergeChoice(keptWorkId = 2, authorWorkId = 1, coverWorkId = 2))

    @Test
    fun distinctAuthorAndCoverMustBeSelectedAndMissingValuesDoNotEraseConfirmedValues() {
        assertTrue(pair.authorOptions.requiresSelection)
        assertTrue(pair.coverOptions.requiresSelection)
        assertThrows(IllegalArgumentException::class.java) { pair.merged(MergeChoice(2)) }
        assertThrows(IllegalArgumentException::class.java) { pair.merged(MergeChoice(2, authorWorkId = 1)) }
        assertEquals(target.copy(authorDisplay = source.authorDisplay), after.works.single())
        assertEquals(listOf(targetVolume), after.editions)
        assertEquals(listOf(sourceLink.copy(editionId = 12), targetLink), after.links)
        assertEquals(original.ranges, after.ranges)

        val missing = pair.copy(
            snapshot = original.copy(works = listOf(source, target.copy(authorDisplay = "  "))),
            missingCovers = setOf("b.jpg"),
        )
        assertFalse(missing.authorOptions.requiresSelection)
        assertFalse(missing.coverOptions.requiresSelection)
        assertEquals(mapOf(source.id to "작가 A"), missing.authorOptions.values)
        assertEquals(mapOf(source.id to "a.jpg"), missing.coverOptions.values)
        assertEquals(target.copy(authorDisplay = "작가 A", coverFileName = "a.jpg"), missing.merged(MergeChoice(2)).works.single())
    }

    @Test
    fun differentOrUnspecifiedKindBlocksOnlyTheMerge() {
        for (kind in listOf("LIGHT_NOVEL", "UNKNOWN")) {
            val different = pair.copy(snapshot = original.copy(works = listOf(source, target.copy(kind = kind))))
            assertTrue(different.problem.orEmpty().contains("종류"))
            assertThrows(IllegalArgumentException::class.java) { different.merged(MergeChoice(1, 1, 1)) }
        }
        assertNull(pair.problem)
    }
}
