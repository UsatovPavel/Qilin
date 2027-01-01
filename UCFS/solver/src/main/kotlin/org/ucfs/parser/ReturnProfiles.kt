package org.ucfs.parser

import org.ucfs.input.IInputGraph
import org.ucfs.input.ILabel
import org.ucfs.input.InputGraph
import org.ucfs.input.TerminalInputLabel
import org.ucfs.rsm.RsmState
import org.ucfs.rsm.symbol.Term
import java.util.BitSet
import java.util.IdentityHashMap

/** Eligibility only. The parser still follows every physical edge at the original position. */
internal class ReturnProfiles<V> private constructor(
    private val ids: IdentityHashMap<RsmState, Int>,
    private val rows: Map<V, IntArray>
) {
    // Null leaves states outside the index to the ordinary lookahead.
    fun allows(state: RsmState, position: V): Boolean? {
        val id = ids[state] ?: return null
        val row = rows[position] ?: return false
        return row.binarySearch(id) >= 0
    }

    companion object {
        fun <V, L : ILabel> build(
            input: IInputGraph<V, L>,
            ids: IdentityHashMap<RsmState, Int>
        ): ReturnProfiles<V>? {
            if (ids.isEmpty() || input.javaClass != InputGraph::class.java) return null
            val graph = input as InputGraph<V, L>
            val byLabel = HashMap<String, MutableList<Int>>()
            for ((state, id) in ids) {
                for (edge in state.terminalEdgesStorage) {
                    val label = (edge.symbol as? Term<*>)?.value as? String ?: return null
                    byLabel.getOrPut(label) { ArrayList() }.add(id)
                }
            }

            // Union the states that can read any one of the outgoing labels.
            // Sorting by state ID makes the row independent of edge order and multiplicity.
            val rows = HashMap<V, IntArray>()
            val unique = HashMap<List<Int>, IntArray>()
            val matches = BitSet()
            for ((position, edges) in graph.edges) {
                matches.clear()
                for (edge in edges) {
                    val physical = edge.label as? TerminalInputLabel ?: return null
                    val label = (physical.terminal as? Term<*>)?.value as? String ?: return null
                    for (id in byLabel[label] ?: continue) matches.set(id)
                }
                if (!matches.isEmpty) {
                    val row = IntArray(matches.cardinality())
                    var next = 0
                    for (i in row.indices) {
                        row[i] = matches.nextSetBit(next)
                        next = row[i] + 1
                    }
                    rows[position] = unique.getOrPut(row.asList()) { row }
                }
            }
            return ReturnProfiles(ids, rows)
        }
    }
}
