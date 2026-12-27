package app.cruise.drivelog

import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp

/**
 * A row that scrolls sideways and keeps its picked item in full view. Unlike bringIntoView it
 * moves only the row, never the page around it, so opening a page doesn't jump to the row.
 */
class SideRow(val scroll: ScrollState) {
    internal var view: LayoutCoordinates? = null
}

@Composable
fun rememberSideRow(): SideRow {
    val scroll = rememberScrollState()
    return remember(scroll) { SideRow(scroll) }
}

/** Use in place of horizontalScroll: notes the visible part of the row, then scrolls. */
fun Modifier.sideRow(row: SideRow): Modifier = onGloballyPositioned { row.view = it }.horizontalScroll(row.scroll)

/**
 * Scrolls [row] so this item sits fully in view, [margin] from its edges, whenever it becomes
 * the picked one. The margin lines it up with the page when the row runs edge to edge.
 */
@Composable
fun Modifier.keptInView(row: SideRow, picked: Boolean, margin: Dp): Modifier {
    val item = remember { arrayOfNulls<LayoutCoordinates>(1) }
    var placed by remember { mutableStateOf(false) }
    val edge = with(LocalDensity.current) { margin.toPx() }
    val reduce = LocalReduceMotion.current
    LaunchedEffect(picked, placed) {
        if (!picked || !placed) return@LaunchedEffect
        val view = row.view?.takeIf { it.isAttached } ?: return@LaunchedEffect
        val it = item[0]?.takeIf { it.isAttached } ?: return@LaunchedEffect
        val left = view.localPositionOf(it, Offset.Zero).x
        val right = left + it.size.width
        val width = view.size.width
        val by = when {
            left < edge -> left - edge
            right > width - edge -> right - (width - edge)
            else -> 0f
        }
        if (by != 0f) if (reduce) row.scroll.scrollBy(by) else row.scroll.animateScrollBy(by)
    }
    return onGloballyPositioned { item[0] = it; placed = true }
}
