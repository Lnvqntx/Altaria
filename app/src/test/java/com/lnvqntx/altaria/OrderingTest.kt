package com.lnvqntx.altaria

import org.junit.Assert.assertEquals
import org.junit.Test

class OrderingTest {
    @Test
    fun reorderingKeepsHiddenSongsInPlace() {
        assertEquals(listOf(4L, 2L, 1L, 3L), mergeOrder(listOf(1, 2, 3, 4), listOf(4, 1, 3)))
    }

    @Test
    fun reorderingIgnoresSongsNoLongerInThePlaylist() {
        assertEquals(listOf(2L, 1L), mergeOrder(listOf(1, 2), listOf(9, 2, 1)))
    }

    @Test
    fun unshufflePutsAddedSongsBehindTheirNeighbour() {
        // Order was 0 1 2; shuffled to 2 0 1, with one song added after 2 and one at the end.
        assertEquals(listOf(2, 3, 0, 1, 4), unshuffledIndices(listOf(2, null, 0, 1, null)))
    }
}
