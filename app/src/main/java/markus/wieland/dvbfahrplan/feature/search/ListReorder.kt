package markus.wieland.dvbfahrplan.feature.search

import androidx.compose.animation.core.animate
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyListItemInfo
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import markus.wieland.dvbfahrplan.R
import markus.wieland.dvbfahrplan.core.designsystem.FahrplanTheme
import markus.wieland.dvbfahrplan.core.designsystem.Icon

/** Moves [id] directly before or [after] [targetId]. Unknown ids change nothing. */
internal fun List<String>.moved(id: String, targetId: String, after: Boolean): List<String> {
    if (id !in this) return this
    val others = this - id
    val target = others.indexOf(targetId)
    if (target < 0) return this
    return others.toMutableList().apply { add(if (after) target + 1 else target, id) }
}

/** The elements in the order of [ids]; elements missing there go to the end. */
internal fun <T> List<T>.inOrderOf(ids: List<String>, idOf: (T) -> String): List<T> {
    val positions = ids.withIndex().associate { (index, id) -> id to index }
    return sortedBy { positions[idOf(it)] ?: Int.MAX_VALUE }
}

/** @param keyPrefix see [ListReorder] */
@Composable
internal fun rememberListReorder(listState: LazyListState, viewModel: SearchViewModel, keyPrefix: String): ListReorder {
    val scope = rememberCoroutineScope()
    return remember(listState, viewModel, keyPrefix) {
        ListReorder(
            listState = listState,
            scope = scope,
            keyPrefix = keyPrefix,
            ids = { viewModel.state.value.sorting?.ids.orEmpty() },
            onMove = viewModel::onMove,
        )
    }
}

/**
 * Drag and drop of one section inside the search screen's list. Positions are pixels in the list's viewport.
 * The section's rows have the list key [keyPrefix] + id.
 */
internal class ListReorder(
    private val listState: LazyListState,
    private val scope: CoroutineScope,
    private val keyPrefix: String,
    private val ids: () -> List<String>,
    private val onMove: (id: String, targetId: String, after: Boolean) -> Unit,
) {
    private var draggedId by mutableStateOf<String?>(null)

    /** Where the finger holds the top edge of the dragged row. */
    private var dragTop by mutableFloatStateOf(0f)

    /** Scrolls at the edges during a drag, then lets the dropped row settle. */
    private var job: Job? = null

    /** How far the dragged row is away from its place in the list. */
    val translation: Float get() = draggedId?.let(::itemOf)?.let { dragTop - it.offset } ?: 0f

    fun isDragged(id: String) = draggedId == id

    fun start(id: String) {
        val item = itemOf(id) ?: return
        job?.cancel()
        draggedId = id
        dragTop = item.offset.toFloat()
        job = scope.launch {
            while (true) {
                withFrameNanos { }
                scrollAtEdge()
            }
        }
    }

    fun drag(id: String, delta: Float) {
        if (draggedId != id) return
        dragTop += delta
        swapIfNeeded()
    }

    fun drop(id: String) {
        if (draggedId != id) return
        job?.cancel()
        job = scope.launch {
            // The last swap may not be laid out yet.
            withFrameNanos { }
            itemOf(id)?.let { item -> animate(dragTop, item.offset.toFloat()) { value, _ -> dragTop = value } }
            draggedId = null
        }
    }

    /** The row left the screen, e.g. because sorting ended while a finger was still down. */
    fun abandon(id: String) {
        if (draggedId != id) return
        job?.cancel()
        draggedId = null
    }

    /** Moves by one place without dragging, for screen readers. */
    fun step(id: String, targetId: String, after: Boolean) {
        onMove(id, targetId, after)
    }

    fun keyOf(id: String) = keyPrefix + id

    private fun itemOf(id: String): LazyListItemInfo? {
        val key = keyOf(id)
        return listState.layoutInfo.visibleItemsInfo.find { it.key == key }
    }

    /** A row gives way as soon as the dragged one covers half of it. */
    private fun swapIfNeeded() {
        val id = draggedId ?: return
        val dragged = itemOf(id) ?: return
        val dragBottom = dragTop + dragged.size
        val others = ids().mapNotNull { other ->
            if (other == id) null else itemOf(other)?.let { other to it }
        }
        val below = others.filter { (_, item) -> item.index > dragged.index && dragBottom > item.offset + item.size / 2f }
            .maxByOrNull { (_, item) -> item.index }
        val above = others.filter { (_, item) -> item.index < dragged.index && dragTop < item.offset + item.size / 2f }
            .minByOrNull { (_, item) -> item.index }
        val (targetId, target) = below ?: above ?: return
        // The list keeps its first visible row in place. If that row moves, hold the scroll position instead.
        if (minOf(dragged.index, target.index) <= listState.firstVisibleItemIndex) {
            listState.requestScrollToItem(listState.firstVisibleItemIndex, listState.firstVisibleItemScrollOffset)
        }
        onMove(id, targetId, below != null)
    }

    private fun scrollAtEdge() {
        val id = draggedId ?: return
        val dragged = itemOf(id) ?: return
        val layout = listState.layoutInfo
        val ids = ids()
        val overTop = layout.viewportStartOffset - dragTop
        val overBottom = dragTop + dragged.size - layout.viewportEndOffset
        // Only while there are rows left to pass or the row's own place is cut off, so it cannot scroll out of view.
        val moreAbove = ids.firstOrNull() != id || dragged.offset < layout.viewportStartOffset
        val moreBelow = ids.lastOrNull() != id || dragged.offset + dragged.size > layout.viewportEndOffset
        val delta = when {
            overTop > 0 && moreAbove -> -overTop
            overBottom > 0 && moreBelow -> overBottom
            else -> return
        }
        val maxStep = dragged.size / 5f
        listState.dispatchRawDelta(delta.coerceIn(-maxStep, maxStep))
        swapIfNeeded()
    }
}

/** Lifts the dragged row above the others and lets it follow the finger. */
@Composable
internal fun Modifier.draggedRow(reorder: ListReorder): Modifier = this
    .zIndex(1f)
    .graphicsLayer { translationY = reorder.translation }
    .shadow(if (FahrplanTheme.colors.isDark) 0.dp else 6.dp)
    .background(FahrplanTheme.colors.surface)

/** A row while sorting: a drag handle at the end, and no click. */
@Composable
internal fun SortableRow(
    id: String,
    reorder: ListReorder,
    previousId: String?,
    nextId: String?,
    verticalPadding: Dp,
    content: @Composable RowScope.() -> Unit,
) {
    val haptics = LocalHapticFeedback.current
    val moveUp = stringResource(R.string.action_move_up)
    val moveDown = stringResource(R.string.action_move_down)
    DisposableEffect(reorder, id) { onDispose { reorder.abandon(id) } }
    Row(
        Modifier
            .fillMaxWidth()
            .semantics(mergeDescendants = true) {
                customActions = listOfNotNull(
                    previousId?.let { CustomAccessibilityAction(moveUp) { reorder.step(id, it, after = false); true } },
                    nextId?.let { CustomAccessibilityAction(moveDown) { reorder.step(id, it, after = true); true } },
                )
            }
            .padding(start = 20.dp, end = 6.dp, top = verticalPadding, bottom = verticalPadding),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        content()
        Box(
            Modifier
                .size(44.dp)
                .pointerInput(reorder, id) {
                    detectVerticalDragGestures(
                        onDragStart = {
                            haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                            reorder.start(id)
                        },
                        onDragEnd = { reorder.drop(id) },
                        onDragCancel = { reorder.drop(id) },
                        onVerticalDrag = { change, delta ->
                            change.consume()
                            reorder.drag(id, delta)
                        },
                    )
                },
            contentAlignment = Alignment.Center,
        ) {
            Icon(R.drawable.ic_drag_handle, stringResource(R.string.action_drag), tint = FahrplanTheme.colors.inkMuted)
        }
    }
}
