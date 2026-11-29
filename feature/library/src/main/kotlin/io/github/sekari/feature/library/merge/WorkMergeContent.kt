package io.github.sekari.feature.library.merge

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import io.github.sekari.data.Edition
import io.github.sekari.data.EditionUnit
import io.github.sekari.data.HoldingRange
import io.github.sekari.data.PlatformLink
import io.github.sekari.data.Work
import io.github.sekari.data.repository.MergeChoice
import io.github.sekari.data.repository.MergePair
import io.github.sekari.data.repository.MergeSnapshot
import io.github.sekari.data.repository.merged
import io.github.sekari.domain.model.countDistinctOwnedNumbers
import io.github.sekari.domain.model.summarizeOwnedRanges
import io.github.sekari.feature.library.DisplayedLinkAddress
import io.github.sekari.feature.library.kindLabel
import io.github.sekari.feature.library.numberedSourceRows
import io.github.sekari.feature.library.platformLabel
import io.github.sekari.feature.library.platformLinkLabel
import io.github.sekari.feature.library.rangeLabel
import io.github.sekari.feature.library.workIdLabel
import io.github.sekari.ui.component.BookCover
import java.io.File

@Composable
internal fun CompareWorks(
    pair: MergePair,
    enabled: Boolean,
    savedCoverFile: (String) -> File?,
    choice: MergeChoice,
    onChoice: (MergeChoice) -> Unit,
    onMerge: () -> Unit,
) {
    val works = pair.snapshot.works.sortedBy { it.id != pair.firstId }
    val numberedLinkIds = remember(pair.snapshot) { pair.snapshot.numberedLinkIds() }
    val problem = pair.problem
    val plan = remember(pair, choice) {
        try {
            Result.success(pair.merged(choice))
        } catch (failure: IllegalArgumentException) {
            Result.failure(failure)
        }
    }
    val preview = plan.getOrNull()
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        problem?.let { MergeNotice(text = it) }
        for (work in works) {
            MergeHeading(text = if (work.id == pair.firstId) "현재 작품" else "상대 작품")
            MergeSnapshotView(
                snapshot = pair.snapshot.forWork(work.id),
                missingCovers = pair.missingCovers,
                savedCoverFile = savedCoverFile,
                numberedLinkIds = numberedLinkIds,
            )
        }
        if (problem == null) {
            MergeHeading(text = "남길 작품 정보")
            Column(modifier = Modifier.selectableGroup()) {
                for (work in works) {
                    MergeOption(
                        label = work.identifiedTitle(),
                        selected = choice.keptWorkId == work.id,
                        enabled = enabled,
                        onClick = { onChoice(choice.copy(keptWorkId = work.id)) },
                    )
                }
            }
            if (pair.authorOptions.requiresSelection) {
                MergeHeading(text = "사용할 작가 표시")
                Column(modifier = Modifier.selectableGroup()) {
                    for (work in works) {
                        MergeOption(
                            label = "${pair.authorOptions.values.getValue(work.id)} · ${work.identifiedTitle()}",
                            selected = choice.authorWorkId == work.id,
                            enabled = enabled,
                            onClick = { onChoice(choice.copy(authorWorkId = work.id)) },
                        )
                    }
                }
            }
            if (pair.coverOptions.requiresSelection) {
                MergeHeading(text = "사용할 표지")
                Column(modifier = Modifier.selectableGroup()) {
                    for (work in works) {
                        MergeOption(
                            label = "${work.identifiedTitle()}의 표지",
                            selected = choice.coverWorkId == work.id,
                            enabled = enabled,
                            onClick = { onChoice(choice.copy(coverWorkId = work.id)) },
                            cover = {
                                MergeCover(
                                    work = work,
                                    file = savedCoverFile(pair.coverOptions.values.getValue(work.id)),
                                )
                            },
                        )
                    }
                }
            }
            MergeHeading(text = "합친 결과 미리보기")
            if (preview == null) {
                plan.exceptionOrNull()?.message?.let { Text(text = it) }
            } else {
                val kept = preview.works.single()
                Text(text = "「${kept.title}」 한 작품에 두 작품의 링크와 보유 범위가 남아요.")
                MergeSnapshotView(
                    snapshot = preview,
                    missingCovers = pair.missingCovers,
                    savedCoverFile = savedCoverFile,
                    numberedLinkIds = numberedLinkIds,
                )
            }
            Text(text = "합치면 두 작품을 다시 분리할 수 없어요.")
            Button(
                onClick = onMerge,
                enabled = enabled && preview != null,
            ) { Text(text = "이 내용으로 합치기") }
        }
    }
}

@Composable
internal fun MergeSnapshotView(
    snapshot: MergeSnapshot,
    missingCovers: Set<String>,
    savedCoverFile: (String) -> File?,
    numberedLinkIds: Set<Long> = remember(snapshot) { snapshot.numberedLinkIds() },
) {
    for (work in snapshot.works) {
        androidx.compose.runtime.key(work.id) {
            val graph = remember(snapshot, work.id) { snapshot.forWork(work.id) }
            val rangesByLink = remember(graph) { graph.ranges.groupBy(HoldingRange::platformLinkId, HoldingRange::numbers) }
            val linksByEdition = remember(graph) { graph.links.groupBy(PlatformLink::editionId) }
            Card(modifier = Modifier.fillMaxWidth()) {
                Column(
                    modifier = Modifier.padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    val hasMissingCover = work.coverFileName in missingCovers
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        MergeCover(
                            work = work,
                            file = work.coverFileName?.let(savedCoverFile)?.takeUnless { hasMissingCover },
                        )
                        Column {
                            MergeHeading(text = work.identifiedTitle())
                            Text(text = kindLabel(work.kind))
                            Text(text = work.authorDisplay ?: "작가 미입력")
                        }
                    }
                    if (hasMissingCover) MergeNotice(text = "표지 파일을 찾을 수 없어요.")
                    if (graph.editions.isEmpty()) Text(text = "등록된 단위가 없어요.")
                    for (edition in graph.editions.sortedBy { it.unit?.ordinal ?: Int.MAX_VALUE }) {
                        UnitOverview(
                            edition = edition,
                            links = linksByEdition[edition.id].orEmpty(),
                            rangesByLink = rangesByLink,
                            numberedLinkIds = numberedLinkIds,
                        )
                    }
                }
            }
        }
    }
}

private val PlatformLink.displayedAddress: DisplayedLinkAddress
    get() = DisplayedLinkAddress(originalUrl = url, finalUrl = finalUrl)

private fun MergeSnapshot.numberedLinkIds(): Set<Long> {
    val units = editions.associate { it.id to it.unit }
    val rangesByLink = ranges.groupBy(HoldingRange::platformLinkId, HoldingRange::numbers)
    val numbered = links.numberedSourceRows(
        linkId = PlatformLink::id,
        platform = PlatformLink::platform,
        address = PlatformLink::displayedAddress,
        ranges = { rangesByLink[it.id].orEmpty() },
        unit = { units.getValue(it.editionId)?.name },
    )
    return numbered.mapTo(mutableSetOf(), PlatformLink::id)
}

@Composable
private fun UnitOverview(
    edition: Edition,
    links: List<PlatformLink>,
    rangesByLink: Map<Long, List<LongRange>>,
    numberedLinkIds: Set<Long>,
) {
    var expanded by rememberSaveable(edition.id) { mutableStateOf(false) }
    val unit = edition.unit
    val unitLabel = unit.counter()
    val ownershipByPlatform = remember(links, rangesByLink) {
        links.groupBy(PlatformLink::platform).mapValues { (_, platformLinks) ->
            platformLinks.flatMap { link -> rangesByLink[link.id].orEmpty() }.summarizeOwnedRanges()
        }
    }
    val ownedCount = remember(ownershipByPlatform) {
        ownershipByPlatform.values.flatMap { it.ranges }.countDistinctOwnedNumbers()
    }
    val ownership = if (ownedCount == 0L) "보유 범위 미입력" else "$ownedCount$unitLabel"
    MergeHeading(text = "${unit.mergeLabel()} · $ownership")
    if (links.isEmpty()) Text(text = "등록된 플랫폼 항목이 없어요.")
    for ((platform, summary) in ownershipByPlatform) {
        val label = "${platformLabel(platform)} · ${summary.ranges.rangeLabel(unitLabel)}"
        val count = if (summary.count == 0L) "" else " · ${summary.count}개"
        Text(text = label + count)
    }
    if (links.isNotEmpty()) {
        TextButton(onClick = { expanded = !expanded }) {
            Text(text = if (expanded) "원래 링크·범위 접기" else "원래 링크·범위 보기")
        }
    }
    if (expanded) {
        SelectionContainer {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                for (link in links) {
                    Column {
                        Text(
                            text = platformLinkLabel(link.platform, link.id, link.id in numberedLinkIds),
                            style = MaterialTheme.typography.titleSmall,
                        )
                        val address = link.displayedAddress
                        Text(text = address.originalUrl ?: "원본 링크 없음")
                        address.finalUrl?.let { Text(text = "최종 주소 · $it") }
                        link.urlSource?.let { Text(text = "링크 출처 · ${it.sourceLabel()}") }
                        link.platformSource?.let { Text(text = "플랫폼 출처 · ${it.sourceLabel()}") }
                        link.rawInput?.let { Text(text = "공유 원문\n$it") }
                        val originals = rangesByLink[link.id].orEmpty().sortedBy(LongRange::first)
                        Text(text = originals.rangeLabel(unitLabel))
                    }
                }
            }
        }
    }
}

@Composable
internal fun MergeCandidate(
    work: Work,
    file: File?,
    enabled: Boolean,
    onClick: () -> Unit,
) {
    ListItem(
        modifier = Modifier
            .clickable(
                enabled = enabled,
                role = Role.Button,
                onClick = onClick,
            ),
        leadingContent = {
            MergeCover(
                work = work,
                file = file,
            )
        },
        supportingContent = {
            Text(text = listOfNotNull(kindLabel(work.kind), work.authorDisplay, workIdLabel(work.id)).joinToString(" · "))
        },
    ) { Text(text = work.title) }
}

@Composable
private fun MergeOption(
    label: String,
    selected: Boolean,
    enabled: Boolean,
    onClick: () -> Unit,
    cover: (@Composable () -> Unit)? = null,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .selectable(
                selected = selected,
                enabled = enabled,
                role = Role.RadioButton,
                onClick = onClick,
            ),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        RadioButton(
            selected = selected,
            onClick = null,
            enabled = enabled,
        )
        cover?.invoke()
        Text(text = label)
    }
}

@Composable
private fun MergeCover(
    work: Work,
    file: File?,
) {
    BookCover(
        file = file,
        title = work.title,
        modifier = Modifier.width(48.dp),
    )
}

@Composable
internal fun MergeHeading(text: String) {
    Text(
        text = text,
        modifier = Modifier.semantics { heading() },
        style = MaterialTheme.typography.titleMedium,
    )
}

private fun Work.identifiedTitle(): String = "$title · ${workIdLabel(id)}"

private fun EditionUnit?.mergeLabel(): String =
    when (this) {
        EditionUnit.VOLUME -> "단행본(권)"
        EditionUnit.EPISODE -> "연재(화)"
        null -> "미지정 단위"
    }

private fun EditionUnit?.counter(): String =
    when (this) {
        EditionUnit.VOLUME -> "권"
        EditionUnit.EPISODE -> "화"
        null -> "개"
    }

private fun HoldingRange.numbers(): LongRange = startNumber..endNumber

private fun String.sourceLabel(): String =
    when (this) {
        "USER" -> "직접 입력"
        "SHARED_TEXT" -> "공유 원문"
        "HTML" -> "작품 페이지"
        "URL" -> "주소"
        else -> this
    }
