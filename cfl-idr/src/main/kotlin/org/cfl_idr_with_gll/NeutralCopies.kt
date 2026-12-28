package org.cfl_idr_with_gll

import org.cfl_idr_with_gll.models.SppfEdge
import org.ucfs.input.InputGraph
import org.ucfs.input.TerminalInputLabel
import org.ucfs.rsm.symbol.ITerminal
import org.ucfs.rsm.symbol.Term

private typealias CopyGraph = InputGraph<Int, TerminalInputLabel>
private typealias Origin = SppfEdge<Int>

/**
 * A non-source with one incoming neutral edge has exactly the same accepted
 * prefixes as its parent, up to appending that edge. Any path using an outgoing
 * edge of the child can be lifted by inserting its unique chain from the root.
 * Never collapse into a start: PAR discards trivial roots before taking support.
 */
internal class NeutralCopies private constructor(
    val graph: CopyGraph,
    private val incoming: Map<Int, Origin>,
    private val members: Map<Int, List<Int>>,
    private val originals: Map<Origin, List<Origin>>
) {
    fun expand(
        parser: QueryParser,
        targets: Set<Int>,
        answers: QueryPaths.Builder,
        emit: (Int, ITerminal, Int) -> Unit
    ) {
        // Even an unrequested copy can be a valid witness. Filter once per
        // accepted root for the query, and retain all members for support.
        val accepted = HashMap<Int, List<Int>>()
        val restored = HashSet<Int>()
        val expanded = HashSet<Origin>()
        fun restoreChain(vertex: Int) {
            var v = vertex
            while (true) {
                val edge = incoming[v] ?: return
                if (!restored.add(v)) return
                emit(edge.from, edge.label, v)
                v = edge.from
            }
        }

        parser.parse(graph, { from, to ->
            if (to in targets) answers.add(from, to)
            val copies = members[to]
            if (copies != null) {
                val requested = accepted.getOrPut(to) { copies.filter { it in targets } }
                for (copy in requested) answers.add(from, copy)
            }
        }) { from, label, to ->
            // Multiple edges can project to one terminal. Each has a valid lift.
            val projected = Origin(from, label, to)
            val edges = originals.getValue(projected)
            // Different GLL contexts can visit the same projected loop. The
            // witness union needs its whole group only once per expansion.
            if (edges.size > 1 && !expanded.add(projected)) return@parse
            for (edge in edges) {
                emit(edge.from, edge.label, edge.to)
                restoreChain(edge.from)
            }
        }
        // A successful intermediate end needs all its neutral extensions even
        // if none of their outgoing edges were traversed or queried.
        for (root in accepted.keys) for (child in members.getValue(root)) restoreChain(child)
    }

    companion object {
        internal fun neutral(label: ITerminal, callsNeutral: Boolean): Boolean {
            val s = (label as? Term<*>)?.value as? String ?: return false
            return s == "normal" || callsNeutral && (s.startsWith("op--") || s.startsWith("cp--"))
        }

        fun create(input: CopyGraph, starts: Set<Int>, callsNeutral: Boolean): NeutralCopies? {
            if (input.javaClass != InputGraph::class.java) return null
            val seen = HashSet<Int>()
            val incoming = HashMap<Int, Origin>()
            for ((from, edges) in input.edges) for (edge in edges) {
                val to = edge.targetVertex
                if (!seen.add(to)) {
                    incoming.remove(to)
                } else if (to !in starts && from !in starts && from != to && neutral(edge.label.terminal, callsNeutral)) {
                    incoming[to] = Origin(from, edge.label.terminal, to)
                }
            }
            if (incoming.isEmpty() && !callsNeutral) return null
            // Grow only from roots. Candidate cycles and their descendants stay intact.
            val children = incoming.values.groupBy({ it.from }, { it.to })
            val roots = HashMap<Int, Int>()
            val members = HashMap<Int, List<Int>>()
            for ((root, kids) in children) {
                if (root in incoming) continue
                val all = ArrayList(kids)
                var i = 0
                while (i < all.size) {
                    val child = all[i++]
                    roots[child] = root
                    children[child]?.let { all.addAll(it) }
                }
                members[root] = all
            }
            incoming.keys.retainAll(roots.keys)
            if (callsNeutral) {
                val components = neutralComponents(input, starts, roots, incoming.keys)
                for ((v, representative) in components) {
                    roots[v] = representative
                    for (child in members[v].orEmpty()) roots[child] = representative
                }
                if (components.isNotEmpty()) {
                    members.clear()
                    members.putAll(roots.keys.groupBy { roots.getValue(it) })
                }
            }
            if (roots.isEmpty()) return null
            val graph = CopyGraph()
            val originals = HashMap<Origin, MutableList<Origin>>()
            for (v in input.vertices) if (v !in roots) graph.addVertex(v)
            starts.forEach(graph::addStartVertex)
            for ((from, edges) in input.edges) {
                val root = roots[from] ?: from
                for (e in edges) {
                    // Only unique incoming copies disappear. Internal SCC
                    // edges stay as labelled loops with all original witnesses.
                    if (e.targetVertex in incoming) continue
                    val to = roots[e.targetVertex] ?: e.targetVertex
                    val key = Origin(root, e.label.terminal, to)
                    originals.getOrPut(key) {
                        graph.addEdge(root, e.label, to)
                        ArrayList(1)
                    }.add(Origin(from, e.label.terminal, e.targetVertex))
                }
            }
            return NeutralCopies(graph, incoming, members, originals)
        }
    }
}
