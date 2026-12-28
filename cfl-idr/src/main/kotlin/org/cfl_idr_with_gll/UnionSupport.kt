package org.cfl_idr_with_gll

import org.ucfs.input.InputGraph
import org.ucfs.input.TerminalInputLabel
import org.ucfs.rsm.symbol.Term

internal fun unionStart(
    graph: InputGraph<Int, TerminalInputLabel>, sources: Set<Int>, targets: Set<Int>
): Int? {
    if (sources.size < 2 || graph.javaClass != InputGraph::class.java || sources.any { it in targets }) return null
    val normal = Term("normal")
    for ((v, edges) in graph.edges) {
        val start = v in sources
        for (edge in edges) {
            if (edge.targetVertex in sources || start && edge.label.terminal != normal) return null
        }
    }
    return sources.first()
}

/**
 * Used only on the private phase graph after copy contraction. Every accepted
 * suffix lifts to each original first edge to that vertex. Expand origins
 * before NeutralCopies looks up the original edges of a contracted path.
 */
internal fun QueryParser.withUnionStart(pivot: Int) = QueryParser { graph, pair, emit ->
    val first = HashMap<Int, MutableSet<Int>>()
    for (source in graph.startVertices) {
        for (edge in graph.edges.remove(source).orEmpty()) {
            first.getOrPut(edge.targetVertex) { HashSet() }.add(source)
        }
    }
    graph.startVertices.clear()
    graph.addStartVertex(pivot)
    val normal = TerminalInputLabel(Term("normal"))
    for (to in first.keys) graph.addEdge(pivot, normal, to)
    parse(graph, pair) { from, label, to ->
        if (from != pivot) {
            emit(from, label, to)
        } else {
            for (source in first.getValue(to)) emit(source, label, to)
        }
    }
}
