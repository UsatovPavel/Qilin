package org.cfl_idr_with_gll

import org.cfl_idr_with_gll.models.Path
import java.util.BitSet

/** Immutable PAR snapshot. Each end retains its identity even when its sources are shared. */
internal class QueryPaths private constructor(
    private val slots: Map<Int, Int>,
    private val columns: Map<Int, Column>
) : AbstractSet<Path<Int>>() {
    // Canonical within one snapshot. Identity is sufficient only after full BitSet equality.
    private class Column(val bits: BitSet)

    private val sources = IntArray(slots.size).also { ids ->
        for ((source, index) in slots) ids[index] = source
    }
    override val size = columns.values.sumOf { it.bits.cardinality().toLong() }.coerceAtMost(Int.MAX_VALUE.toLong()).toInt()

    override fun contains(element: Path<Int>): Boolean {
        val path: Path<*> = element
        val source = path.source as? Int ?: return false
        val end = path.target as? Int ?: return false
        val slot = slots[source] ?: return false
        return columns[end]?.bits?.get(slot) == true
    }

    override fun iterator(): Iterator<Path<Int>> = iterator {
        for ((end, column) in columns) {
            var i = column.bits.nextSetBit(0)
            while (i >= 0) {
                yield(Path(sources[i], end))
                i = column.bits.nextSetBit(i + 1)
            }
        }
    }

    fun commonPaths(other: QueryPaths): QueryPaths {
        val sameOrder = sources.contentEquals(other.sources)
        val cache = HashMap<Pair<Column, Column>, Column>()
        val result = HashMap<Int, Column>()
        for ((end, left) in columns) {
            val right = other.columns[end] ?: continue
            val intersection = cache.getOrPut(left to right) {
                val common = left.bits.clone() as BitSet
                if (sameOrder) {
                    common.and(right.bits)
                } else {
                    // Independent snapshots may use different local indices for one physical source.
                    var i = common.nextSetBit(0)
                    while (i >= 0) {
                        val j = other.slots[sources[i]]
                        if (j == null || !right.bits[j]) common.clear(i)
                        i = common.nextSetBit(i + 1)
                    }
                }
                Column(common)
            }
            if (!intersection.bits.isEmpty) result[end] = intersection
        }
        return QueryPaths(slots, result)
    }

    class Builder(sources: Set<Int> = emptySet(), groups: Map<Int, List<Int>> = emptyMap()) {
        private val slots = HashMap<Int, Int>().apply {
            for (source in sources) put(source, size)
        }
        private val aliases = groups.mapValues { (_, others) ->
            IntArray(others.size) { i -> slot(others[i]) }
        }
        private val byEnd = HashMap<Int, BitSet>()
        private var built = false

        private fun slot(source: Int) = slots.getOrPut(source) { slots.size }

        fun add(source: Int, end: Int) {
            check(!built)
            val bits = byEnd.getOrPut(end) { BitSet() }
            bits.set(slot(source))
            // Each phase can choose different representatives. Restore physical IDs before sharing.
            val duplicates = aliases[source] ?: return
            for (index in duplicates) bits.set(index)
        }

        fun build(): QueryPaths {
            check(!built)
            built = true
            val unique = HashMap<BitSet, Column>()
            val columns = byEnd.mapValues { (_, bits) -> unique.getOrPut(bits) { Column(bits) } }
            byEnd.clear()
            return QueryPaths(slots, columns)
        }
    }
}
