package org.cfl_idr_with_gll

import org.ucfs.input.InputGraph
import org.ucfs.input.TerminalInputLabel
import org.ucfs.rsm.symbol.ITerminal

private typealias SinkGraph = InputGraph<Int, TerminalInputLabel>
private data class LastStep(val from: Int, val label: ITerminal)
private data class SinkKey(val requested: Boolean, val incoming: Set<LastStep>)

// A path cannot continue through a sink. Substituting its last edge preserves
// the label sequence in either grammar, including for unrequested ends.
private fun twins(graph: SinkGraph, targets: Set<Int>): Map<Int, List<Int>> {
    val incoming = HashMap<Int, MutableSet<LastStep>>()
    for ((from, edges) in graph.edges) for (edge in edges) {
        val v = edge.targetVertex
        if (v !in graph.startVertices && graph.edges[v].isNullOrEmpty()) {
            incoming.getOrPut(v) { HashSet(1) }.add(LastStep(from, edge.label.terminal))
        }
    }
    val first = HashMap<SinkKey, Int>()
    val duplicates = HashMap<Int, MutableList<Int>>()
    for ((v, steps) in incoming) {
        val representative = first.putIfAbsent(SinkKey(v in targets, steps), v) ?: continue
        duplicates.getOrPut(representative) { ArrayList(1) }.add(v)
    }
    return duplicates
}

internal fun QueryParser.equalSinks(targets: Set<Int>): QueryParser = QueryParser { graph, pair, emit ->
    val groups = twins(graph, targets)
    if (groups.isEmpty()) {
        parse(graph, pair, emit)
    } else {
        // This graph belongs to the current phase. Keep the physical graph
        // untouched for witness extraction and the next refinement.
        val reduced = SinkGraph()
        val omitted = groups.values.flatten().toHashSet()
        for (v in graph.vertices) if (v !in omitted) reduced.addVertex(v)
        graph.startVertices.forEach(reduced::addStartVertex)
        for ((u, edges) in graph.edges) for (edge in edges) {
            if (edge.targetVertex !in omitted) reduced.addEdge(u, edge.label, edge.targetVertex)
        }
        parse(reduced, { from, to ->
            pair(from, to)
            for (other in groups[to].orEmpty()) pair(from, other)
        }) { from, label, to ->
            // Report only the used predecessor and label, before copy expansion.
            emit(from, label, to)
            for (other in groups[to].orEmpty()) emit(from, label, other)
        }
    }
}
