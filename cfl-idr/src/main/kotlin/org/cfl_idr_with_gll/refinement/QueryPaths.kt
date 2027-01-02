package org.cfl_idr_with_gll.refinement

import org.cfl_idr_with_gll.models.Path
import org.cfl_idr_with_gll.transposeRows
import org.ucfs.parser.DeltaGll
import java.util.BitSet
import java.util.stream.IntStream

/** Snapshot of one PAR phase. Allocate a Path only when a client iterates the answer. */
internal class QueryPaths(
    override val size: Int,
    storage: Lazy<Map<Int, IntArray>>,
    private val endPresent: ((Int) -> Boolean)? = null,
    private val masks: ((Map<Int, Int>) -> MutableMap<Int, BitSet>)? = null
) : AbstractSet<Path<Int>>() {
    private val rows by storage

    private constructor(rows: Map<Int, IntArray>) : this(
        rows.values.sumOf { it.size.toLong() }.coerceAtMost(Int.MAX_VALUE.toLong()).toInt(), lazyOf(rows)
    )

    fun hasEnd(end: Int): Boolean =
        endPresent?.invoke(end) ?: rows.values.any { it.binarySearch(end) >= 0 }

    fun sourceMasks(index: Map<Int, Int>): MutableMap<Int, BitSet> {
        if (masks != null) return masks.invoke(index)
        val columns = HashMap<Int, BitSet>()
        for ((source, ends) in rows) {
            val bit = index.getValue(source)
            for (end in ends) columns.getOrPut(end) { BitSet() }.set(bit)
        }
        return columns
    }

    fun transpose(): Map<Int, Set<Int>> = transposeRows(rows)

    override fun contains(element: Path<Int>): Boolean {
        // The JVM bridge can only check Path<*> at the Set boundary.
        val path: Path<*> = element
        val source = path.source as? Int ?: return false
        val end = path.target as? Int ?: return false
        val ends = rows[source] ?: return false
        return ends.binarySearch(end) >= 0
    }

    override fun iterator(): Iterator<Path<Int>> = iterator {
        for ((source, ends) in rows) for (end in ends) yield(Path(source, end))
    }

    // A row is immutable after build. Restore distinct source IDs without
    // copying a possibly large array of endpoints for every duplicate.
    fun withEquivalentStarts(groups: Map<Int, List<Int>>): QueryPaths {
        if (groups.isEmpty()) return this
        val expanded = HashMap(rows)
        for ((key, duplicates) in groups) {
            val ends = rows[key] ?: continue
            for (source in duplicates) expanded[source] = ends
        }
        return QueryPaths(expanded)
    }

    // Use beta's representatives to test membership, but retain alpha's
    // original query IDs even when the two phases collapsed different copies.
    fun commonPaths(accepted: Map<Int, DeltaGll.AcceptedRow<Int>>, roots: Map<Int, Int>): QueryPaths {
        val result = HashMap<Int, IntArray>()
        for ((source, left) in rows) {
            val row = accepted[source] ?: continue
            val common = IntArray(left.size)
            var n = 0
            for (end in left) if ((roots[end] ?: end) in row) common[n++] = end
            if (n > 0) result[source] = if (n == left.size) left else common.copyOf(n)
        }
        return QueryPaths(result)
    }

    fun commonPaths(other: QueryPaths): QueryPaths {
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

    class Builder(private val history: ColumnHistory? = null) {
        private val targets = HashMap<Int, IntStream.Builder>()

        fun add(source: Int, end: Int) {
            if (history != null) return history.add(source, end)
            targets.getOrPut(source) { IntStream.builder() }.accept(end)
        }

        fun addGroup(source: Int, ends: List<Int>) {
            if (history != null) return history.addGroup(source, ends)
            for (end in ends) add(source, end)
        }

        fun build(groups: Map<Int, List<Int>> = emptyMap()): QueryPaths {
            if (history != null) return history.build(groups)
            return ordinary().withEquivalentStarts(groups)
        }

        private fun ordinary() = QueryPaths(targets.mapValues { (_, builder) ->
            val values = builder.build().sorted().toArray()
            var n = 0
            for (end in values) if (n == 0 || values[n - 1] != end) values[n++] = end
            if (n == values.size) values else values.copyOf(n)
        })
    }

    companion object {
        fun fromColumns(ids: IntArray, columns: Map<Int, BitSet>): QueryPaths {
            val size = columns.values.sumOf { it.cardinality().toLong() }.coerceAtMost(Int.MAX_VALUE.toLong()).toInt()
            val rows = lazy {
                val builder = QueryPaths.Builder()
                for ((end, bits) in columns) {
                    var bit = bits.nextSetBit(0)
                    while (bit >= 0) {
                        builder.add(ids[bit], end)
                        bit = bits.nextSetBit(bit + 1)
                    }
                }
                builder.build().rows
            }
            return QueryPaths(size, rows) { index ->
                if (ids.indices.all { index[ids[it]] == it }) {
                    HashMap(columns)
                } else {
                    columns.mapValuesTo(HashMap()) { (_, original) ->
                        val remapped = BitSet()
                        var bit = original.nextSetBit(0)
                        while (bit >= 0) {
                            remapped.set(index.getValue(ids[bit]))
                            bit = original.nextSetBit(bit + 1)
                        }
                        remapped
                    }
                }
            }
        }
    }
}
