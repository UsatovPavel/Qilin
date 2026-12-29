package org.cfl_idr_with_gll

import org.cfl_idr_with_gll.models.Path
import java.util.BitSet
import java.util.stream.IntStream

/** Snapshot of one PAR phase. Allocate a Path only when a client iterates the answer. */
internal class QueryPaths private constructor(private val rows: Map<Int, IntArray>) : AbstractSet<Path<Int>>() {
    override val size = rows.values.sumOf { it.size.toLong() }.coerceAtMost(Int.MAX_VALUE.toLong()).toInt()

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

    class Builder(grouped: Boolean = false) {
        private val rows = HashMap<Int, IntArray>()
        private var pending = if (grouped) null else HashMap<Int, IntStream.Builder>()
        private var current: IntStream.Builder? = null
        private var currentSource = 0
        private var built = false

        fun add(source: Int, end: Int) {
            check(!built)
            if (source != currentSource || current == null) {
                finishCurrent()
                currentSource = source
                // A visitor that revisits a source needs unordered accumulation from here on.
                if (pending == null && source in rows) pending = HashMap()
                current = pending?.getOrPut(source) {
                    val builder = IntStream.builder()
                    rows.remove(source)?.forEach { builder.accept(it) }
                    builder
                } ?: IntStream.builder()
            }
            checkNotNull(current).accept(end)
        }

        private fun finishCurrent() {
            if (pending == null) current?.let { rows[currentSource] = sortedEnds(it) }
            current = null
        }

        fun build(): QueryPaths {
            check(!built)
            built = true
            finishCurrent()
            pending?.forEach { (source, builder) -> rows[source] = sortedEnds(builder) }
            pending = null
            return QueryPaths(rows)
        }

        private val scratch = BitSet()

        private fun sortedEnds(builder: IntStream.Builder): IntArray {
            val values = builder.build().toArray()
            // Bound the scan by one machine word per input. Keep signed and sparse IDs on the array path.
            if (values.size >= Long.SIZE_BITS && values.all { fits(it, values.size) }) {
                for (end in values) scratch.set(end)
                var n = 0
                var bit = scratch.nextSetBit(0)
                while (bit >= 0) {
                    values[n++] = bit
                    bit = scratch.nextSetBit(bit + 1)
                }
                scratch.clear()
                return if (n == values.size) values else values.copyOf(n)
            }
            values.sort()
            var n = 0
            for (end in values) if (n == 0 || values[n - 1] != end) values[n++] = end
            return if (n == values.size) values else values.copyOf(n)
        }

        private fun fits(end: Int, length: Int): Boolean =
            end >= 0 && end < Int.MAX_VALUE && end / Long.SIZE_BITS < length
    }
}
