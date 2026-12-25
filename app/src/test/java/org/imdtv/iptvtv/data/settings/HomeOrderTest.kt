package org.imdtv.iptvtv.data.settings

import org.junit.Assert.assertEquals
import org.junit.Test

class HomeOrderTest {
    @Test fun defaultPutsSportThenFavouritesFirst() =
        assertEquals(listOf("sport", "favourites", "soon", "tonight", "recent", "newep", "movies", "series", "watchlist"), homeRowOrder(emptyList()))

    @Test fun savedOrderKeepsUnknownOutAndNewRowsAtTheEnd() =
        assertEquals(listOf("recent", "movies", "sport", "favourites", "soon", "tonight", "newep", "series", "watchlist"), homeRowOrder(listOf("recent", "gone", "movies")))

    @Test fun moveSwapsWithTheRowAtThatPosition() {
        assertEquals(listOf("recent", "favourites", "soon", "tonight", "sport", "newep", "movies", "series", "watchlist"), moveHomeRow(emptyList(), "recent", 0))
        assertEquals(homeRowOrder(emptyList()), moveHomeRow(emptyList(), "sport", 9))
    }
}
