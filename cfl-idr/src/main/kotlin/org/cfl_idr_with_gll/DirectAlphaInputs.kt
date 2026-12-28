package org.cfl_idr_with_gll

import org.cfl_idr_with_gll.models.SppfEdge
import org.ucfs.input.InputGraph
import org.ucfs.input.TerminalInputLabel
import org.ucfs.rsm.symbol.ITerminal
import org.ucfs.rsm.symbol.Term

private typealias AlphaGraph = InputGraph<Int, TerminalInputLabel>
private data class Incoming(val from: Int, val label: ITerminal)

// A viable prefix with even field parity may end immediately. With odd parity
// it may follow this suffix to one field and stop. A return could mismatch
// the pending call, so never propagate backwards across a return.
private fun oneFieldAway(graph: AlphaGraph): Set<Int> {
    val live = HashSet<Int>()
    val parents = HashMap<Int, MutableList<Int>>()
    for ((u, edges) in graph.edges) for (edge in edges) {
        val v = edge.targetVertex
        if (v in graph.startVertices) return emptySet()
        val label = (edge.label.terminal as? Term<*>)?.value as? String ?: return emptySet()
        when {
            label.startsWith("ob--") || label.startsWith("cb--") -> live.add(u)
            label == "normal" || label.startsWith("op--") || label == "reset" ->
                parents.getOrPut(v) { ArrayList(1) }.add(u)
        }
    }
    val queue = ArrayDeque(live)
    while (queue.isNotEmpty()) {
        for (u in parents[queue.removeFirst()].orEmpty()) {
            if (live.add(u)) queue.addLast(u)
        }
    }
    return live
}

private fun alphaGroups(graph: AlphaGraph): Map<Int, List<Int>> {
    val live = oneFieldAway(graph)
    if (live.isEmpty()) return emptyMap()
    val incoming = HashMap<Int, MutableSet<Incoming>>()
    val excluded = HashSet(graph.startVertices)
    for (s in graph.startVertices) for (e in graph.edges[s].orEmpty()) excluded.add(e.targetVertex)
    for ((u, edges) in graph.edges) for (edge in edges) {
        val v = edge.targetVertex
        if (v in live && v !in excluded) {
            incoming.getOrPut(v) { HashSet(2) }.add(Incoming(u, edge.label.terminal))
        }
    }
    val groups = HashMap<Set<Incoming>, MutableList<Int>>()
    for ((v, entries) in incoming) groups.getOrPut(entries) { ArrayList(1) }.add(v)
    val result = HashMap<Int, List<Int>>()
    for (members in groups.values) if (members.size > 1) result[members.min()] = members
    return result
}

// Only the all-ends PARTIAL alpha parser with one field parity bit can use
// this projection. Equal incoming signatures let us lift a prefix backwards
// to any member. The suffix certificate applies to the union of all supports.
internal fun QueryParser.directAlphaInputs(): QueryParser = QueryParser { graph, pair, emit ->
    val groups = alphaGroups(graph)
    if (groups.isEmpty()) {
        parse(graph, pair, emit)
    } else {
        val rep = HashMap<Int, Int>()
        for ((key, members) in groups) for (v in members) rep[v] = key
        val reduced = AlphaGraph()
        for (v in graph.vertices) if (v !in rep || rep[v] == v) reduced.addVertex(v)
        graph.startVertices.forEach(reduced::addStartVertex)
        val originals = HashMap<SppfEdge<Int>, MutableSet<SppfEdge<Int>>>()
        for ((u, edges) in graph.edges) for (edge in edges) {
            val v = edge.targetVertex
            if (u !in rep && v !in rep) {
                reduced.addEdge(u, edge.label, v)
            } else {
                val key = SppfEdge(rep[u] ?: u, edge.label.terminal, rep[v] ?: v)
                val lifts = originals.getOrPut(key) {
                    reduced.addEdge(key.from, edge.label, key.to)
                    HashSet(2)
                }
                lifts.add(SppfEdge(u, key.label, v))
            }
        }
        parse(reduced, { from, to ->
            val members = groups[to]
            if (members == null) pair(from, to) else for (v in members) pair(from, v)
        }) { from, label, to ->
            if (from in groups || to in groups) {
                for (e in originals.getValue(SppfEdge(from, label, to))) emit(e.from, e.label, e.to)
            } else {
                emit(from, label, to)
            }
        }
    }
}
