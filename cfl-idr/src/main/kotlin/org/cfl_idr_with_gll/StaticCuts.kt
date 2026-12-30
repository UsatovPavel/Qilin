package org.cfl_idr_with_gll

import org.ucfs.input.Edge
import org.ucfs.input.InputGraph
import org.ucfs.input.TerminalInputLabel
import org.ucfs.rsm.symbol.Term

private typealias CutsInput = InputGraph<Int, TerminalInputLabel>

private fun reachable(seeds: Set<Int>, visit: (Int, (Int) -> Unit) -> Unit): Set<Int> {
    val result = HashSet<Int>()
    val pending = ArrayDeque<Int>()
    fun add(vertex: Int) {
        if (result.add(vertex)) pending.addLast(vertex)
    }
    seeds.forEach(::add)
    while (pending.isNotEmpty()) visit(pending.removeFirst(), ::add)
    return result
}

/**
 * On any path from a call to a later return with a reset between them, the last
 * reset has a reachable call before it and a reset-free suffix to a return.
 * Keep such resets. Gluing any remaining segments cannot create a new call /
 * return mismatch. Field parity never restarts at a reset.
 *
 * Only mutate the phase's private graph. The returned endpoints recover the
 * physical labels when handing the supporting edges to the next phase.
 */
internal fun simplifyResets(graph: CutsInput): Map<Int, Set<Int>> {
    val reset = TerminalInputLabel(Term("reset"))
    val transfers = HashMap<Int, HashSet<Int>>()
    for ((u, row) in graph.edges) for (edge in row) {
        if (edge.label == reset) transfers.getOrPut(u) { HashSet() }.add(edge.targetVertex)
    }
    if (transfers.isEmpty()) return emptyMap()

    val starts = reachable(graph.startVertices) { u, add ->
        for (arc in graph.edges[u].orEmpty()) add(arc.targetVertex)
    }
    val calls = HashSet<Int>()
    val returns = HashSet<Int>()
    val back = HashMap<Int, MutableList<Int>>()
    val normal = TerminalInputLabel(Term("normal"))
    for ((u, row) in graph.edges) for (edge in row) {
        if (edge.label == reset) continue
        val v = edge.targetVertex
        val s = (edge.label.terminal as? Term<*>)?.value as? String ?: return emptyMap()
        when {
            edge.label == normal -> {
                // Collapsing parallel labels would make the inverse ambiguous.
                if (v in transfers[u].orEmpty()) transfers.remove(u)
            }
            s.startsWith("op--") -> { if (u in starts) calls.add(v) }
            s.startsWith("cp--") -> { returns.add(u) }
            !s.startsWith("ob--") && !s.startsWith("cb--") -> { return emptyMap() }
        }
        back.getOrPut(v) { ArrayList() }.add(u)
    }
    val afterCall = reachable(calls) { u, add ->
        for (edge in graph.edges[u].orEmpty()) add(edge.targetVertex)
    }
    val beforeReturn = reachable(returns) { v, add -> back[v]?.forEach(add) }
    transfers.entries.removeIf { (u, ends) -> u in afterCall && ends.any { it in beforeReturn } }
    for (u in transfers.keys) {
        val row = graph.edges.getValue(u)
        for (i in row.indices) {
            val edge = row[i]
            if (edge.label == reset) row[i] = Edge(normal, edge.targetVertex)
        }
    }
    return transfers
}
