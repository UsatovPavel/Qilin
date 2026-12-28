package org.cfl_idr_with_gll

import org.cfl_idr_with_gll.models.Path
import java.util.stream.IntStream

/** Snapshot of one PAR phase. Allocate a Path only when a client iterates the answer. */
internal class QueryPaths private constructor(
    private val rows: Map<Int, IntArray>,
    private val groups: List<IntArray> = emptyList()
) : AbstractSet<Path<Int>>() {
    // Columns are local to one phase. A queried child can belong to a group
    // even when its root is not queried, or is a different root in beta.
    private val column by lazy {
        buildMap { groups.forEachIndexed { id, ends -> for (end in ends) put(end, id) } }
    }

    override val size: Int = run {
        val widths = HashMap<IntArray, Long>()
        rows.values.sumOf { row ->
            if (groups.isEmpty()) {
                row.size.toLong()
            } else {
                widths.getOrPut(row) { row.sumOf { groups[it].size.toLong() } }
            }
        }.coerceAtMost(Int.MAX_VALUE.toLong()).toInt()
    }

    override fun contains(element: Path<Int>): Boolean {
        // The JVM bridge can only check Path<*> at the Set boundary.
        val path: Path<*> = element
        val source = path.source as? Int ?: return false
        val end = path.target as? Int ?: return false
        val ends = rows[source] ?: return false
        val key = if (groups.isEmpty()) end else column[end] ?: return false
        return ends.binarySearch(key) >= 0
    }

    override fun iterator(): Iterator<Path<Int>> = iterator {
        for ((source, ends) in rows) for (end in ends) {
            if (groups.isEmpty()) {
                yield(Path(source, end))
            } else {
                for (target in groups[end]) yield(Path(source, target))
            }
        }
    }

    // A row is immutable after build. Restore distinct source IDs without
    // copying a possibly large array of endpoints for every duplicate.
    fun withEquivalentStarts(starts: Map<Int, List<Int>>): QueryPaths {
        if (starts.isEmpty()) return this
        val expanded = HashMap(rows)
        for ((key, duplicates) in starts) {
            val ends = rows[key] ?: continue
            for (source in duplicates) expanded[source] = ends
        }
        return QueryPaths(expanded, groups)
    }

    /**
     * Only for beta on the support of this alpha. Every successful alpha
     * group retains all its unique normal chains, including the unqueried
     * prefixes. Beta can append or remove those chains. Identical source
     * rows share a sole initial normal step, also restored by alpha.
     * Hence beta membership is constant on each successful alpha cell.
     */
    fun afterFields(beta: QueryPaths): QueryPaths {
        if (groups.isEmpty() && beta.groups.isEmpty()) return commonPaths(beta)
        val lookup = IntArray(groups.size) { i ->
            val requested = groups[i].first()
            if (beta.groups.isEmpty()) requested else beta.column[requested] ?: -1
        }
        val marked = BooleanArray(beta.groups.size)
        val selected = HashMap<IntArray, IntArray>()
        val result = HashMap<Int, IntArray>()
        for ((source, left) in rows) {
            val right = beta.rows[source] ?: continue
            val common = selected.getOrPut(left) {
                if (marked.isNotEmpty()) for (id in right) marked[id] = true
                val keep = IntArray(left.size)
                var n = 0
                for (id in left) {
                    val key = if (groups.isEmpty()) beta.column[id] ?: -1 else lookup[id]
                    val found = if (marked.isEmpty()) right.binarySearch(key) >= 0 else key >= 0 && marked[key]
                    if (found) keep[n++] = id
                }
                if (marked.isNotEmpty()) for (id in right) marked[id] = false
                if (n == left.size) left else keep.copyOf(n)
            }
            if (common.isNotEmpty()) result[source] = common
        }
        return QueryPaths(result, groups)
    }

    fun commonPaths(other: QueryPaths): QueryPaths {
        if (groups.isNotEmpty() || other.groups.isNotEmpty()) {
            val common = Builder()
            for (p in this) if (p in other) common.add(p.source, p.target)
            return common.build()
        }
        val result = HashMap<Int, IntArray>()
        for ((source, left) in rows) {
            val right = other.rows[source] ?: continue
            val common = IntArray(minOf(left.size, right.size))
            var i = 0
            var j = 0
            var n = 0
            while (i < left.size && j < right.size) {
                when {
                    left[i] < right[j] -> { i++ }
                    left[i] > right[j] -> { j++ }
                    else -> {
                        common[n++] = left[i++]
                        j++
                    }
                }
            }
            if (n > 0) result[source] = if (n == common.size) common else common.copyOf(n)
        }
        return QueryPaths(result)
    }

    class Builder {
        private val targets = HashMap<Int, IntStream.Builder>()
        private val groups = ArrayList<IntArray>()

        fun register(requested: IntArray): Int {
            if (requested.isEmpty()) return -1
            groups.add(requested)
            return groups.lastIndex
        }

        fun add(source: Int, end: Int) {
            targets.getOrPut(source) { IntStream.builder() }.accept(end)
        }

        fun build() = QueryPaths(targets.mapValues { (_, builder) ->
            val values = builder.build().sorted().toArray()
            var n = 0
            for (end in values) if (n == 0 || values[n - 1] != end) values[n++] = end
            if (n == values.size) values else values.copyOf(n)
        }, groups)
    }
}
