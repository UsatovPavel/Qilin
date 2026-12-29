package org.cfl_idr_with_gll

import org.cfl_idr_with_gll.models.Path
import java.util.BitSet

private const val MAX_BITS_PER_SOURCE = 128L

/** Immutable PAR snapshot. Each end retains its identity even when its sources are shared. */
internal class QueryPaths private constructor(
    private val slots: Map<Int, Int>,
    private val columns: Map<Int, Column>
) : AbstractSet<Path<Int>>() {
    private val sources = IntArray(slots.size).also { ids ->
        for ((source, index) in slots) ids[index] = source
    }
    override val size = columns.values.sumOf { it.size.toLong() }.coerceAtMost(Int.MAX_VALUE.toLong()).toInt()

    override fun contains(element: Path<Int>): Boolean {
        val path: Path<*> = element
        val source = path.source as? Int ?: return false
        val end = path.target as? Int ?: return false
        val slot = slots[source] ?: return false
        return columns[end]?.contains(slot) == true
    }

    override fun iterator(): Iterator<Path<Int>> = iterator {
        for ((end, column) in columns) {
            column.each { yield(Path(sources[it], end)) }
        }
    }

    fun commonPaths(other: QueryPaths): QueryPaths {
        val sameOrder = sources.contentEquals(other.sources)
        val cache = HashMap<Pair<Column, Column>, Column>()
        val result = HashMap<Int, Column>()
        for ((end, left) in columns) {
            val right = other.columns[end] ?: continue
            val intersection = cache.getOrPut(left to right) {
                if (sameOrder && left is Dense && right is Dense) {
                    val common = left.bits.clone() as BitSet
                    common.and(right.bits)
                    if (common.isEmpty) Sparse(emptySet()) else Dense(common)
                } else {
                    intersectSlots(left, right, other, sameOrder)
                }
            }
            if (intersection.size > 0) result[end] = intersection
        }
        return QueryPaths(slots, result)
    }

    // Work in this snapshot's indices even if the other phase numbered sources differently.
    private fun intersectSlots(left: Column, right: Column, other: QueryPaths, sameOrder: Boolean): Column {
        val common = Buffer()
        if (left.size <= right.size) {
            left.each { i ->
                val j = if (sameOrder) i else other.slots[sources[i]]
                if (j != null && right.contains(j)) common.add(i, slots.size)
            }
        } else {
            right.each { j ->
                val i = if (sameOrder) j else slots[other.sources[j]]
                if (i != null && left.contains(i)) common.add(i, slots.size)
            }
        }
        return common.freeze()
    }

    // Identity keys are valid only after comparing the full contents in Builder.build.
    private sealed class Column(val size: Int) {
        abstract fun contains(index: Int): Boolean

        inline fun each(visit: (Int) -> Unit) {
            when (this) {
                is Sparse -> {
                    for (i in indices) visit(i)
                }
                is Dense -> {
                    var i = bits.nextSetBit(0)
                    while (i >= 0) {
                        visit(i)
                        i = bits.nextSetBit(i + 1)
                    }
                }
            }
        }
    }

    private class Sparse(val indices: Set<Int>) : Column(indices.size) {
        override fun contains(index: Int) = index in indices
    }

    private class Dense(val bits: BitSet) : Column(bits.cardinality()) {
        override fun contains(index: Int) = bits[index]
    }

    private class Buffer {
        private var sparse: MutableSet<Int>? = HashSet()
        private var dense: BitSet? = null

        fun add(index: Int, universe: Int) {
            val indices = sparse
            if (indices == null) {
                checkNotNull(dense).set(index)
                return
            }
            indices.add(index)
            // Bound bitmap payload by 16 bytes per stored source, as in GllPositions.
            if (universe > 0 && indices.size * MAX_BITS_PER_SOURCE >= universe) {
                val bits = BitSet(universe)
                for (i in indices) bits.set(i)
                dense = bits
                sparse = null
            }
        }

        fun freeze(): Column = dense?.let { Dense(it) } ?: Sparse(checkNotNull(sparse))
    }

    class Builder(sources: Set<Int> = emptySet(), groups: Map<Int, List<Int>> = emptyMap()) {
        private val universe = sources.size
        private val slots = HashMap<Int, Int>().apply {
            for (source in sources) put(source, size)
        }
        private val aliases = groups.mapValues { (_, others) ->
            IntArray(others.size) { i -> slot(others[i]) }
        }
        private val byEnd = HashMap<Int, Buffer>()
        private var built = false

        private fun slot(source: Int) = slots.getOrPut(source) {
            require(universe == 0) { "Source outside the declared domain" }
            slots.size
        }

        fun add(source: Int, end: Int) {
            check(!built)
            val index = slot(source)
            val column = byEnd.getOrPut(end) { Buffer() }
            column.add(index, universe)
            // Each phase can choose different representatives. Restore physical IDs before sharing.
            val duplicates = aliases[source] ?: return
            for (alias in duplicates) column.add(alias, universe)
        }

        fun build(): QueryPaths {
            check(!built)
            built = true
            val masks = HashMap<BitSet, Dense>()
            val sets = HashMap<Set<Int>, Sparse>()
            val columns = byEnd.mapValues { (_, buffer) ->
                when (val column = buffer.freeze()) {
                    is Dense -> masks.getOrPut(column.bits) { column }
                    is Sparse -> sets.getOrPut(column.indices) { column }
                }
            }
            byEnd.clear()
            return QueryPaths(slots, columns)
        }
    }
}
