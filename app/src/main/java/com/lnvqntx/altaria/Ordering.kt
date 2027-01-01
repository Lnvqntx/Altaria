package com.lnvqntx.altaria

fun <T> List<T>.moved(from: Int, to: Int): List<T> =
    toMutableList().apply { add(to, removeAt(from)) }

/** Puts [visible] in its new order into [full], leaving every other id where it was. */
fun mergeOrder(full: List<Long>, visible: List<Long>): List<Long> {
    val visibleSet = visible.toSet()
    val next = visible.filter(full.toSet()::contains).iterator()
    return full.map { if (it in visibleSet) next.next() else it }
}

/**
 * The indices that undo a shuffle, given each queue item's place before it. Songs added while
 * shuffled have no such place: they stay behind the song they follow now, or at the end of the
 * queue if they are at the end now.
 */
fun unshuffledIndices(originalOrders: List<Int?>): List<Int> {
    val lastKnown = originalOrders.indexOfLast { it != null }
    var previous = -1
    val keys = originalOrders.mapIndexed { index, order ->
        if (index > lastKnown) return@mapIndexed Int.MAX_VALUE
        if (order != null) previous = order
        previous
    }
    // sortedBy is stable, so songs sharing a key keep their current order.
    return keys.indices.sortedBy { keys[it] }
}

/**
 * The next song to try after the one at [current] failed, or null to stop. [phoneOnly] leaves out
 * Audius songs, for when the internet is the problem.
 */
fun nextToTry(songIds: List<Long>, current: Int, wrap: Boolean, phoneOnly: Boolean): Int? {
    val after = (current + 1..songIds.lastIndex).toList()
    val before = if (wrap) (0 until current).toList() else emptyList()
    return (after + before).firstOrNull { !phoneOnly || !isAudius(songIds[it]) }
}
