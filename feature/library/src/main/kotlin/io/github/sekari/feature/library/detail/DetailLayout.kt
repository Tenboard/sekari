package io.github.sekari.feature.library.detail

import androidx.compose.animation.SharedTransitionLayout
import androidx.compose.animation.SharedTransitionScope
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.unit.dp
import io.github.sekari.feature.library.SkeletonBlock
import io.github.sekari.feature.library.WorkDetailHeader
import io.github.sekari.feature.library.rememberSkeletonProgress
import io.github.sekari.ui.component.BOOK_COVER_ASPECT_RATIO

internal val DetailListContentPadding = 16.dp

@Composable
internal fun DetailViewport(content: @Composable SharedTransitionScope.(Boolean) -> Unit) {
    BoxWithConstraints(
        modifier = Modifier
            .fillMaxSize()
            .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal)),
    ) {
        val wide = maxWidth >= 700.dp
        SharedTransitionLayout(modifier = Modifier.fillMaxSize()) { content(wide) }
    }
}

@Composable
internal fun DetailListLayout(
    wide: Boolean,
    listState: LazyListState,
    header: @Composable () -> Unit,
    userScrollEnabled: Boolean = true,
    content: LazyListScope.() -> Unit,
) {
    Row(modifier = Modifier.fillMaxSize()) {
        if (wide) {
            Column(
                modifier = Modifier
                    .padding(start = DetailListContentPadding, top = DetailListContentPadding)
                    .width(224.dp)
                    .verticalScroll(rememberScrollState()),
            ) { header() }
        }
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .testTag("detailList"),
            state = listState,
            contentPadding = PaddingValues(DetailListContentPadding),
            userScrollEnabled = userScrollEnabled,
        ) {
            // Restored scroll indices must point to the same holding in both layouts.
            item(key = "header") {
                if (!wide) {
                    header()
                    Spacer(modifier = Modifier.height(DetailSectionSpacing))
                }
            }
            content()
        }
    }
}

@Composable
internal fun DetailLoading(wide: Boolean) {
    val shimmer = rememberSkeletonProgress()
    Box(modifier = Modifier.clearAndSetSemantics { contentDescription = "작품 정보 불러오는 중" }) {
        DetailListLayout(
            wide = wide,
            listState = rememberLazyListState(),
            userScrollEnabled = false,
            header = {
                WorkDetailHeader(
                    stacked = wide,
                    cover = { modifier ->
                        SkeletonBlock(
                            progress = shimmer,
                            modifier = modifier.aspectRatio(BOOK_COVER_ASPECT_RATIO),
                        )
                    },
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        SkeletonBlock(
                            progress = shimmer,
                            modifier = Modifier
                                .fillMaxWidth(0.8f)
                                .height(24.dp),
                        )
                        SkeletonBlock(
                            progress = shimmer,
                            modifier = Modifier
                                .fillMaxWidth(0.5f)
                                .height(16.dp),
                        )
                    }
                }
            },
        ) {
            item {
                SkeletonBlock(
                    progress = shimmer,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp),
                )
            }
            items(count = 10) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    SkeletonBlock(
                        progress = shimmer,
                        modifier = Modifier
                            .width(64.dp)
                            .height(18.dp),
                    )
                    SkeletonBlock(
                        progress = shimmer,
                        modifier = Modifier
                            .width(96.dp)
                            .height(14.dp),
                    )
                }
            }
        }
    }
}
