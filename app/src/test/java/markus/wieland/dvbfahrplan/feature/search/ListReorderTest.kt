package markus.wieland.dvbfahrplan.feature.search

import markus.wieland.dvbfahrplan.core.model.Stop
import org.junit.Assert.assertEquals
import org.junit.Test

class ListReorderTest {

    private fun ids(ids: String) = ids.map { it.toString() }
    private fun stops(ids: String) = ids(ids).map { Stop(it, "Stop $it", "Dresden", null) }

    @Test
    fun `moves an entry down and up`() {
        assertEquals(ids("bcad"), ids("abcd").moved("a", "c", after = true))
        assertEquals(ids("adbc"), ids("abcd").moved("d", "b", after = false))
    }

    @Test
    fun `repeating a move changes nothing`() {
        // Drag events can arrive before the list has laid out the previous move.
        val once = ids("abcd").moved("a", "b", after = true)
        assertEquals(ids("bacd"), once)
        assertEquals(ids("bacd"), once.moved("a", "b", after = true))
    }

    @Test
    fun `unknown ids are ignored`() {
        assertEquals(ids("abc"), ids("abc").moved("x", "a", after = true))
        assertEquals(ids("abc"), ids("abc").moved("a", "x", after = true))
        assertEquals(ids("abc"), ids("abc").moved("a", "a", after = true))
    }

    @Test
    fun `keeps the new order, drops removed and appends new stops`() {
        assertEquals(stops("cabe"), stops("abce").inOrderOf(ids("cdab")) { it.id })
    }

    @Test
    fun `sorting changes only what is shown until it is saved`() {
        val state = SearchUiState(favorites = stops("abc"), sorting = Sorting(SortableList.FAVORITES, ids("cab")))
        assertEquals(stops("cab"), state.shownFavorites)
        assertEquals(stops("abc"), state.favorites)
        assertEquals(stops("abc"), state.copy(sorting = null).shownFavorites)
    }
}
