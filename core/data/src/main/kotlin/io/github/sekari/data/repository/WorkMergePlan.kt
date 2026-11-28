package io.github.sekari.data.repository

import io.github.sekari.data.Edition
import io.github.sekari.data.HoldingRange
import io.github.sekari.data.PlatformLink
import io.github.sekari.data.Work

data class MergeSnapshot(
    val works: List<Work>,
    val editions: List<Edition>,
    val links: List<PlatformLink>,
    val ranges: List<HoldingRange>,
) {
    fun forWork(workId: Long): MergeSnapshot {
        val workEditions = editions.filter { it.workId == workId }
        val editionIds = workEditions.mapTo(hashSetOf(), Edition::id)
        val workLinks = links.filter { it.editionId in editionIds }
        val linkIds = workLinks.mapTo(hashSetOf(), PlatformLink::id)
        return MergeSnapshot(works.filter { it.id == workId }, workEditions, workLinks, ranges.filter { it.platformLinkId in linkIds })
    }
}

data class MergePair(
    val firstId: Long,
    val secondId: Long,
    val snapshot: MergeSnapshot,
    val missingCovers: Set<String>,
) {
    val authorOptions by lazy { fieldOptions("사용할 작가 표시를 선택해 주세요.", Work::authorDisplay) }
    val coverOptions by lazy {
        fieldOptions("사용할 표지를 선택해 주세요.") { work -> work.coverFileName?.takeUnless(missingCovers::contains) }
    }

    val problem: String?
        get() = when {
            firstId == secondId || snapshot.works.size != 2 -> "합칠 두 작품을 다시 선택해 주세요."
            snapshot.works.any { it.kind !in setOf("COMIC", "LIGHT_NOVEL") } -> "작품 종류가 미지정이에요. 작품 정보에서 종류를 먼저 확인해 주세요."
            snapshot.works[0].kind != snapshot.works[1].kind -> "두 작품의 종류가 달라요. 작품 정보에서 종류를 먼저 확인해 주세요."
            else -> null
        }

    private fun fieldOptions(
        message: String,
        value: (Work) -> String?,
    ): MergeFieldOptions =
        MergeFieldOptions(
            snapshot.works.mapNotNull { work -> value(work)?.takeIf(String::isNotBlank)?.let { work.id to it } }.toMap(),
            message,
        )
}

class MergeFieldOptions internal constructor(
    val values: Map<Long, String>,
    private val missingSelectionMessage: String,
) {
    val requiresSelection = values.values.toSet().size > 1

    internal fun selectedValue(workId: Long?): String? {
        if (!requiresSelection) return values.values.firstOrNull()
        return requireNotNull(workId?.let(values::get)) { missingSelectionMessage }
    }
}

data class MergeChoice(
    val keptWorkId: Long,
    val authorWorkId: Long? = null,
    val coverWorkId: Long? = null,
)

fun MergePair.merged(choice: MergeChoice): MergeSnapshot {
    problem?.let { throw IllegalArgumentException(it) }
    val kept = requireNotNull(snapshot.works.find { it.id == choice.keptWorkId }) { "남길 작품을 다시 선택해 주세요." }
    return snapshot.mergedInto(
        kept.copy(
            authorDisplay = authorOptions.selectedValue(choice.authorWorkId),
            coverFileName = coverOptions.selectedValue(choice.coverWorkId),
        ),
    )
}

private fun MergeSnapshot.mergedInto(kept: Work): MergeSnapshot {
    val keptUnits = editions.filter { it.workId == kept.id }.associateBy(Edition::unitCode)
    val folded = editions
        .filter { it.workId != kept.id }
        .mapNotNull { edition -> keptUnits[edition.unitCode]?.let { edition.id to it.id } }
        .toMap()
    return copy(
        works = listOf(kept),
        editions = editions.filter { it.id !in folded }.map { it.copy(workId = kept.id) },
        links = links.map { link -> folded[link.editionId]?.let { link.copy(editionId = it) } ?: link },
    )
}
