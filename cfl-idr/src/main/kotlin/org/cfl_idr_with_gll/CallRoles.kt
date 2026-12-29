package org.cfl_idr_with_gll

import org.ucfs.input.InputGraph
import org.ucfs.input.TerminalInputLabel
import org.ucfs.rsm.symbol.Term

private typealias RoleGraph = InputGraph<Int, TerminalInputLabel>

/**
 * A call site with just one direction cannot occur inside a balanced
 * production. Keep one real name for each direction in the partial grammar.
 * The names are distinct, so a call can never match an unrelated return.
 */
internal class CallRoles private constructor(
    private val alphabet: Set<TerminalInputLabel>,
    val calls: List<String>,
    val replacements: Map<TerminalInputLabel, TerminalInputLabel>
) {
    // Deletions can remove the representative itself. The grammar still
    // accepts its name and NeutralCopies restores only the current origins.
    fun covers(graph: RoleGraph) = graph.edges.values.all { edges ->
        edges.all { it.label in alphabet }
    }

    companion object {
        fun create(graph: RoleGraph, calls: List<String>): CallRoles? {
            if (graph.javaClass != InputGraph::class.java) return null
            val alphabet = HashSet<TerminalInputLabel>()
            for (edges in graph.edges.values) for (edge in edges) {
                val label = edge.label
                if (alphabet.add(label) && (label.terminal as? Term<*>)?.value !is String) return null
            }
            val representatives = HashMap<Boolean, TerminalInputLabel>()
            val replacements = HashMap<TerminalInputLabel, TerminalInputLabel>()
            val keep = ArrayList<String>()
            for (id in calls) {
                val open = TerminalInputLabel(Term("op--$id"))
                val close = TerminalInputLabel(Term("cp--$id"))
                val hasOpen = open in alphabet
                val hasClose = close in alphabet
                if (!hasOpen && !hasClose) return null
                if (hasOpen && hasClose) {
                    keep.add(id)
                } else {
                    val label = if (hasOpen) open else close
                    val first = representatives.putIfAbsent(hasOpen, label)
                    if (first == null) keep.add(id) else replacements[label] = first
                }
            }
            return CallRoles(alphabet, keep, replacements)
        }
    }
}
