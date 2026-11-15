package io.github.sekari.ui.icon

import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.unit.dp

enum class AppSymbol(
    val path: String,
) {
    LIBRARY("M3,4H7V20H3Z M9,4H13V20H9Z M15,5L19,4L23,19L19,20Z"),
    HISTORY("M13,3A9,9 0,1 1,4.5 15H6.7A7,7 0,1 0,6.2 8H10V10H3V3H5V6A9,9 0,0 1,13 3 M12,7H14V12L18,14L17,16L12,13Z"),
    MORE("M4,10A2,2 0,1 1,4 14A2,2 0,1 1,4 10 M12,10A2,2 0,1 1,12 14A2,2 0,1 1,12 10 M20,10A2,2 0,1 1,20 14A2,2 0,1 1,20 10"),
    MORE_VERTICAL("M10,4A2,2 0,1 1,14 4A2,2 0,1 1,10 4 M10,12A2,2 0,1 1,14 12A2,2 0,1 1,10 12 M10,20A2,2 0,1 1,14 20A2,2 0,1 1,10 20"),
    ADD("M11,4H13V11H20V13H13V20H11V13H4V11H11Z"),
    BACK("M20,11H7.8L13.4,5.4L12,4L4,12L12,20L13.4,18.6L7.8,13H20Z"),
    SEARCH("M10,3A7,7 0,1 0,14.9 15.9L20,21L21.4,19.6L16.3,14.5A7,7 0,0 0,10 3 M10,5A5,5 0,1 1,10 15A5,5 0,1 1,10 5"),
    CLOSE("M6,4.6L12,10.6L18,4.6L19.4,6L13.4,12L19.4,18L18,19.4L12,13.4L6,19.4L4.6,18L10.6,12L4.6,6Z"),
    SETTINGS(
        "M10,2H14L14.6,4.3L16.2,5.2L18.5,4.6L20.5,8L18.8,9.7V11.5L20.5,13.2L18.5,16.6L16.2,16L14.6,16.9L14,19.2H10L9.4,16.9L7.8,16L5.5,16.6L3.5,13.2L5.2,11.5V9.7L3.5,8L5.5,4.6L7.8,5.2L9.4,4.3Z M12,7A3.6,3.6 0,1 0,12 14.2A3.6,3.6 0,1 0,12 7",
    ),
    NEXT("M9,5L16,12L9,19L7.6,17.6L13.2,12L7.6,6.4Z"),
    ;

    val image: ImageVector by lazy {
        ImageVector
            .Builder(name, 24.dp, 24.dp, 24f, 24f)
            .addPath(PathParser().parsePathString(path).toNodes(), fill = SolidColor(Color.Black))
            .build()
    }
}

@Composable
fun AppIcon(
    symbol: AppSymbol,
    modifier: Modifier = Modifier,
    description: String? = null,
) {
    Icon(symbol.image, description, modifier)
}
