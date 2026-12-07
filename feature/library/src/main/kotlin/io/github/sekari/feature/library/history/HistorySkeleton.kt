package io.github.sekari.feature.library.history

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import io.github.sekari.feature.library.SkeletonBlock
import io.github.sekari.feature.library.rememberSkeletonProgress
import io.github.sekari.ui.component.BOOK_COVER_ASPECT_RATIO

@Composable
internal fun HistorySkeleton() {
    val progress = rememberSkeletonProgress()
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("historySkeleton")
            .semantics {
                contentDescription = "기록 불러오는 중"
                progressBarRangeInfo = ProgressBarRangeInfo.Indeterminate
            },
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        repeat(4) {
            HistoryDateHeader {
                SkeletonBlock(
                    progress = progress,
                    modifier = Modifier
                        .width(58.dp)
                        .height(13.dp),
                )
            }
            HistorySkeletonRow(
                progress = progress,
                twoLineTitle = true,
            )
            HistorySkeletonRow(
                progress = progress,
                twoLineTitle = false,
            )
        }
    }
}

@Composable
private fun HistorySkeletonRow(
    progress: State<Float>,
    twoLineTitle: Boolean,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 6.dp, bottom = 6.dp, end = 48.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        SkeletonBlock(
            progress = progress,
            modifier = Modifier
                .width(52.dp)
                .aspectRatio(BOOK_COVER_ASPECT_RATIO),
        )
        Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
            SkeletonBlock(
                progress = progress,
                modifier = Modifier
                    .fillMaxWidth(if (twoLineTitle) 0.91f else 0.72f)
                    .height(14.dp),
            )
            if (twoLineTitle) {
                SkeletonBlock(
                    progress = progress,
                    modifier = Modifier
                        .fillMaxWidth(0.61f)
                        .height(14.dp),
                )
            }
            SkeletonBlock(
                progress = progress,
                modifier = Modifier
                    .fillMaxWidth(if (twoLineTitle) 0.52f else 0.44f)
                    .height(11.dp),
            )
            SkeletonBlock(
                progress = progress,
                modifier = Modifier
                    .fillMaxWidth(0.29f)
                    .height(10.dp),
            )
        }
    }
}
