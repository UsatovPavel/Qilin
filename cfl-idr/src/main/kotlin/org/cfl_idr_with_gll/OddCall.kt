package org.cfl_idr_with_gll

import org.ucfs.input.InputGraph
import org.ucfs.input.TerminalInputLabel
import org.ucfs.rsm.symbol.Term

private typealias OddGraph = InputGraph<Int, TerminalInputLabel>

private class Predecessors {
    val incoming = ArrayList<Predecessors>()
    var seen = false
}

/**
 * D1 must consume a first field operation. The ordinary reverse search requires a real
 * path. The balanced search skips complete calls by site, and enters a call containing
 * the first field only if its return exists. A shared site can bridge disconnected
 * components, so neither condition subsumes the other. Reset is neutral in D when
 * the grammar has no call sites. Keeping it in both searches is always conservative.
 */
internal fun fieldPredecessors(graph: OddGraph, balanced: Boolean): MutableSet<Int>? {
    if (graph.javaClass != InputGraph::class.java) return null
    val nodes = graph.vertices.associateWith { Predecessors() }
    val sites = HashMap<String, Predecessors>()
    val work = ArrayDeque<Predecessors>()
    fun visit(node: Predecessors) {
        if (!node.seen) {
            node.seen = true
            work.addLast(node)
        }
    }

    if (balanced) {
        for (edges in graph.edges.values) for (edge in edges) {
            val label = edge.label.toString()
            if (label.startsWith("cp--")) {
                val hub = sites.getOrPut(label.substringAfter("--")) { Predecessors() }
                val end = nodes[edge.targetVertex] ?: return null
                end.incoming.add(hub)
            }
        }
    }
    for ((from, edges) in graph.edges) {
        val source = nodes[from] ?: return null
        for (edge in edges) {
            val label = (edge.label.terminal as? Term<*>)?.value as? String ?: return null
            val end = nodes[edge.targetVertex] ?: return null
            when {
                label.startsWith("ob--") || label.startsWith("cb--") -> { visit(source) }
                !balanced || label == "normal" || label == "reset" -> { end.incoming.add(source) }
                label.startsWith("op--") -> {
                    val hub = sites[label.substringAfter("--")] ?: continue
                    hub.incoming.add(source)
                    end.incoming.add(source)
                }
                label.startsWith("cp--") -> { continue }
                else -> { return null }
            }
        }
    }
    while (work.isNotEmpty()) work.removeFirst().incoming.forEach(::visit)
    val result = HashSet<Int>()
    for ((id, node) in nodes) if (node.seen) result.add(id)
    return result
}

internal fun oddCandidates(graph: OddGraph): Set<Int>? {
    val possible = fieldPredecessors(graph, true) ?: return null
    possible.retainAll(fieldPredecessors(graph, false) ?: return null)
    return possible
}
