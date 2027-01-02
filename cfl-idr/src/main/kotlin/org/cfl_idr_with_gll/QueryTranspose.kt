package org.cfl_idr_with_gll

import org.cfl_idr_with_gll.models.Path
import org.cfl_idr_with_gll.refinement.OuterPaths
import org.cfl_idr_with_gll.refinement.QueryPaths
import java.util.Collections

/** Invert a completed answer, omitting unreachable targets. */
fun Set<Path<Int>>.sourcesByTarget(): Map<Int, Set<Int>> {
    if (this is OuterPaths) return columns
    if (this is QueryPaths) return transpose()
    val result = HashMap<Int, MutableSet<Int>>()
    for ((source, target) in this) result.getOrPut(target) { HashSet() }.add(source)
    return result
}

// Rows are sorted and unique. Only the private scratch copy may be overwritten.
private fun commonTargets(rows: Collection<IntArray>): IntArray {
    val counts = rows.groupingBy { it.size }.eachCount()
    val length = counts.maxWithOrNull(compareBy<Map.Entry<Int, Int>> { it.key.toLong() * it.value }
        .thenBy { it.key })?.key ?: return IntArray(0)
    val cohort = rows.asSequence().filter { it.size == length }.iterator()
    val common = cohort.next().copyOf()
    var n = length
    while (n > 0 && cohort.hasNext()) {
        val row = cohort.next()
        var j = 0
        var kept = 0
        for (i in 0 until n) {
            while (j < row.size && row[j] < common[i]) j++
            if (j < row.size && row[j] == common[i]) common[kept++] = common[i]
        }
        n = kept
    }
    return common.copyOf(n)
}

private fun IntArray.includesAll(common: IntArray): Boolean {
    if (size < common.size) return false
    var i = 0
    for (target in common) {
        while (i < size && this[i] < target) i++
        if (i == size || this[i] != target) return false
        i++
    }
    return true
}

internal fun transposeRows(rows: Map<Int, IntArray>): Map<Int, Set<Int>> {
    val common = commonTargets(rows.values)
    val sources = HashSet<Int>()
    if (common.size > 1) {
        for ((source, row) in rows) if (row.includesAll(common)) sources.add(source)
    }
    // Heuristic: share only when the block covers at least half the pairs.
    if (sources.size < 2 || common.size.toLong() * sources.size * 2 < rows.values.sumOf { it.size.toLong() }) {
        sources.clear()
    }
    val tails = HashMap<Int, MutableSet<Int>>()
    for ((source, row) in rows) {
        val limit = if (source in sources) common.size else 0
        var i = 0
        for (target in row) {
            if (i < limit && common[i] == target) {
                i++
            } else {
                tails.getOrPut(target) { HashSet() }.add(source)
            }
        }
    }
    if (sources.isEmpty()) return tails
    val shared = Collections.unmodifiableSet(sources)
    val result = HashMap<Int, Set<Int>>(tails)
    for (target in common) {
        val tail = tails[target]
        result[target] = if (tail == null) shared else DisjointSources(shared, tail)
    }
    return result
}

// A source in the shared set cannot occur in the tail of a common target.
private class DisjointSources(
    private val shared: Set<Int>,
    private val tail: Set<Int>
) : AbstractSet<Int>() {
    override val size = shared.size + tail.size
    override fun contains(element: Int) = element in shared || element in tail
    override fun iterator() = iterator {
        yieldAll(shared)
        yieldAll(tail)
    }
}
