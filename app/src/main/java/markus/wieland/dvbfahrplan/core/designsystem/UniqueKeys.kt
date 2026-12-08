package markus.wieland.dvbfahrplan.core.designsystem

import androidx.compose.foundation.lazy.LazyItemScope
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.runtime.Composable

/**
 * Keys for lazy list rows that are guaranteed to be unique within [list].
 * Rows built from API data can share a key (e.g. two connections leaving at the same time with the
 * same lines, or the same stop listed twice), and a lazy list crashes on a duplicate key.
 * The first occurrence keeps its key; later ones get a counter appended.
 */
fun <T> uniqueKeys(list: List<T>, key: (T) -> Any): List<Any> {
    val seen = HashMap<Any, Int>()
    return list.map { element ->
        val base = key(element)
        val count = seen.getOrElse(base) { 0 }
        seen[base] = count + 1
        if (count == 0) base else "$base#$count"
    }
}

/** Like `itemsIndexed(list, key)`, but duplicate keys are made unique with [uniqueKeys]. */
inline fun <T> LazyListScope.uniqueItemsIndexed(
    list: List<T>,
    noinline key: (T) -> Any,
    crossinline content: @Composable LazyItemScope.(index: Int, T) -> Unit,
) {
    val keys = uniqueKeys(list, key)
    items(count = list.size, key = { keys[it] }) { index -> content(index, list[index]) }
}
