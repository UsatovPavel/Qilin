package org.cfl_idr_with_gll

import org.ucfs.input.InputGraph
import org.ucfs.input.TerminalInputLabel
import org.ucfs.rsm.symbol.Term

private typealias HeadGraph = InputGraph<Int, TerminalInputLabel>

internal class StartPlan(val groups: Map<Int, List<Int>>, val heads: Map<Int, Int>) {
    fun prepare(parsed: HeadGraph, parser: QueryParser): QueryParser {
        for (duplicates in groups.values) parsed.startVertices.removeAll(duplicates)
        if (heads.isEmpty()) return parser
        // The parser sees one step even if copy folding grouped several assignments.
        for ((receiver, source) in heads) {
            parsed.startVertices.remove(source)
            parsed.addStartVertex(receiver)
        }
        return QueryParser { graph, pair, emit ->
            // The empty suffix is successful even for an unrequested receiver.
            // Emit before copy expansion so every physical first step is restored.
            for ((receiver, source) in heads) emit(source, Term("normal"), receiver)
            parser.parse(graph, { u, v -> pair(heads[u] ?: u, v) }, emit)
        }
    }
}

/**
 * A source without predecessors can only begin a path. Group sole assignments
 * to the same receiver. For partial beta, S -> normal S | ... | epsilon also
 * lets the representative query start at that receiver unless already a root.
 */
internal fun planStarts(graph: HeadGraph, starts: Set<Int>, shift: Boolean): StartPlan {
    if (graph.javaClass != InputGraph::class.java || (!shift && starts.size < 2)) {
        return StartPlan(emptyMap(), emptyMap())
    }
    val candidates = HashSet(starts)
    for (edges in graph.edges.values) {
        for (edge in edges) candidates.remove(edge.targetVertex)
    }
    val first = HashMap<Int, Int>()
    val groups = HashMap<Int, MutableList<Int>>()
    for (start in starts) {
        if (start !in candidates) continue
        val edge = graph.edges[start]?.singleOrNull() ?: continue
        if (edge.label.terminal != Term("normal")) continue
        val representative = first.putIfAbsent(edge.targetVertex, start)
        if (representative != null) groups.getOrPut(representative) { ArrayList() }.add(start)
    }
    if (!shift) return StartPlan(groups, emptyMap())
    for (start in starts) first.remove(start)
    return StartPlan(groups, first)
}
