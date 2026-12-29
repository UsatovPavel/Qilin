package org.cfl_idr_with_gll

import org.ucfs.input.InputGraph
import org.ucfs.input.TerminalInputLabel
import org.ucfs.rsm.symbol.ITerminal
import org.ucfs.rsm.symbol.Term

private typealias HeadGraph = InputGraph<Int, TerminalInputLabel>
private data class Action(val label: ITerminal, val target: Int)
private class Head(val source: Int, val vertex: Int) {
    val steps = HashMap<Action, MutableList<ITerminal>>()
}

private val normal = Term("normal")

// The field stack is empty after the first normal step. A read cannot
// start a field word. Calls, returns and reset all leave this stack alone.
private fun action(label: ITerminal, to: Int): Action? {
    val s = (label as? Term<*>)?.value as? String ?: return Action(label, to)
    return when {
        s.startsWith("cb--") -> null
        s == "reset" || s.startsWith("op--") || s.startsWith("cp--") -> Action(normal, to)
        else -> Action(label, to)
    }
}

private fun isolatedHeads(
    graph: HeadGraph,
    starts: Set<Int>,
    duplicates: Map<Int, List<Int>>
): Collection<Head> {
    val heads = HashMap<Int, Head>()
    for (source in graph.startVertices) {
        val edge = graph.edges[source]?.singleOrNull() ?: continue
        if (edge.label.terminal == normal && edge.targetVertex !in starts) {
            heads[edge.targetVertex] = Head(source, edge.targetVertex)
        }
    }
    if (heads.size < 2) return emptyList()
    val owners = HashMap<Int, Int>()
    for ((root, aliases) in duplicates) for (alias in aliases) owners[alias] = root
    val roots = HashSet(graph.startVertices)
    for ((u, edges) in graph.edges) for (edge in edges) {
        val v = edge.targetVertex
        roots.remove(v)
        val head = heads[v] ?: continue
        if (u != head.source && owners[u] != head.source) heads.remove(v)
    }
    return heads.values.filter { it.source in roots }
}

/**
 * Share only the suffix starting at the same second destination. No path
 * from the suffix can enter a private head or its source. Restore the first
 * step and the supported actions before unfolding copies and start aliases.
 */
internal fun shareFieldHeads(
    graph: HeadGraph,
    starts: Set<Int>,
    duplicates: Map<Int, List<Int>>,
    parser: QueryParser
): QueryParser {
    val first = HashMap<Set<Action>, Head>()
    val members = HashMap<Int, MutableList<Head>>()
    val representatives = HashMap<Int, Head>()
    for (head in isolatedHeads(graph, starts, duplicates)) {
        for (edge in graph.getEdges(head.vertex)) {
            val label = edge.label.terminal
            val key = action(label, edge.targetVertex) ?: continue
            head.steps.getOrPut(key) { ArrayList() }.add(label)
        }
        if (head.steps.isEmpty()) continue
        val root = first.putIfAbsent(head.steps.keys, head) ?: continue
        representatives[root.source] = root
        members.getOrPut(root.vertex) { ArrayList() }.add(head)
        graph.startVertices.remove(head.source)
    }
    if (members.isEmpty()) return parser
    return QueryParser { input, pair, emit ->
        val restored = HashSet<Pair<Int, Action>>()
        parser.parse(input, { from, to ->
            pair(from, to)
            val root = representatives[from]
            if (root != null) {
                for (other in members.getValue(root.vertex)) {
                    pair(other.source, if (to == root.vertex) other.vertex else to)
                }
            }
        }) { from, label, to ->
            emit(from, label, to)
            val root = representatives[from]
            if (root != null) {
                for (other in members.getValue(root.vertex)) emit(other.source, normal, other.vertex)
            }
            val others = members[from]
            if (others != null) {
                val key = checkNotNull(action(label, to))
                if (restored.add(from to key)) {
                    for (other in others) {
                        for (original in other.steps.getValue(key)) emit(other.vertex, original, to)
                    }
                }
            }
        }
    }
}
