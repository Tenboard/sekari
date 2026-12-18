package io.github.sekari.ui.icon

import androidx.annotation.DrawableRes
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import io.github.sekari.ui.R

enum class AppSymbol(
    @DrawableRes val drawable: Int,
    @DrawableRes val filledDrawable: Int? = null,
) {
    LIBRARY(R.drawable.ms_library_books_24, filledDrawable = R.drawable.ms_library_books_filled_24),
    HISTORY(R.drawable.ms_history_24),
    MORE(R.drawable.ms_more_horiz_24),
    MORE_VERTICAL(R.drawable.ms_more_vert_24),
    ADD(R.drawable.ms_add_24),
    BACK(R.drawable.ms_arrow_back_24),
    SEARCH(R.drawable.ms_search_24),
    CLOSE(R.drawable.ms_close_24),
    DELETE(R.drawable.ms_delete_24),
    SETTINGS(R.drawable.ms_settings_24),
    NEXT(R.drawable.ms_chevron_right_24),
    CHECK_CIRCLE(R.drawable.ms_check_circle_24),
    BOOK(R.drawable.ms_book_24),
    DRAG_HANDLE(R.drawable.ms_drag_handle_24),
}

@Composable
fun AppIcon(
    symbol: AppSymbol,
    modifier: Modifier = Modifier,
    description: String? = null,
    tint: Color = LocalContentColor.current,
    filled: Boolean = false,
) {
    val drawable = if (filled) symbol.filledDrawable ?: symbol.drawable else symbol.drawable
    Icon(
        painter = painterResource(id = drawable),
        contentDescription = description,
        modifier = modifier,
        tint = tint,
    )
}
