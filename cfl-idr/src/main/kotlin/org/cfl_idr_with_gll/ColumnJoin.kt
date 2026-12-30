package org.cfl_idr_with_gll

import java.util.Collections

// Prefix numbers are local to a single parse. Only the pair of numbers
// identifies a reusable intersection, and only during this final join.
internal fun joinColumns(left: ColumnHistory, right: ColumnHistory): QueryPaths {
    val a = HashMap<Int, IntArray>()
    val b = HashMap<Int, IntArray>()
    val cache = HashMap<Pair<Int, Int>, Set<Int>>()
    val columns = HashMap<Int, Set<Int>>()
    var count = 0L
    for (end in 0 until minOf(left.limit, right.limit)) {
        val x = left.prefix(end)
        val y = right.prefix(end)
        if (x == 0 || y == 0) continue
        val sources = cache.getOrPut(x to y) {
            val first = a.getOrPut(x) { left.sourceIds(x) }
            val second = b.getOrPut(y) { right.sourceIds(y) }
            SourceIds(intersectSorted(first, second))
        }
        if (sources.isNotEmpty()) {
            columns[end] = sources
            count += sources.size
        }
    }
    // The Qilin client reads columns directly. A caller requesting rows
    // later can still obtain the original sorted representation.
    return QueryPaths.joined(count.coerceAtMost(Int.MAX_VALUE.toLong()).toInt(), Collections.unmodifiableMap(columns))
}

private class SourceIds(private val ids: IntArray) : AbstractSet<Int>() {
    override val size get() = ids.size
    override fun contains(element: Int) = ids.binarySearch(element) >= 0
    override fun iterator() = ids.iterator()
}
