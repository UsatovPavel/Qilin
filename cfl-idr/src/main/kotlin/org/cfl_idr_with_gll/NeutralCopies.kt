package org.cfl_idr_with_gll

import org.cfl_idr_with_gll.models.SppfEdge
import org.ucfs.input.InputGraph
import org.ucfs.input.TerminalInputLabel
import org.ucfs.parser.DeltaGll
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
        parser: DeltaGll<Int, TerminalInputLabel>,
        targets: Set<Int>,
        answers: QueryPaths.Builder,
        emit: (Int, ITerminal, Int) -> Unit
    ) {
        val accepted = HashSet<Int>()
        val restored = HashSet<Int>()
        fun restoreChain(vertex: Int) {
            var v = vertex
            while (true) {
                val edge = incoming[v] ?: return
                if (!restored.add(v)) return
                emit(edge.from, edge.label, v)
                v = edge.from
            }
        }

        parser.visit({ from, to ->
            if (from != to) {
                if (to in targets) answers.add(from, to)
                val copies = members[to]
                if (copies != null) {
                    accepted.add(to)
                    for (copy in copies) if (copy in targets) answers.add(from, copy)
                }
            }
            from != to
        }) { from, label, to ->
            // Multiple edges can project to one terminal. Each has a valid lift.
            for (edge in originals.getValue(Origin(from, label, to))) {
                emit(edge.from, edge.label, edge.to)
                restoreChain(edge.from)
            }
        }
        // A successful intermediate end needs all its neutral extensions even
        // if none of their outgoing edges were traversed or queried.
        for (root in accepted) for (child in members.getValue(root)) restoreChain(child)
    }

    companion object {
        fun create(input: CopyGraph, starts: Set<Int>, callsNeutral: Boolean): NeutralCopies? {
            if (input.javaClass != InputGraph::class.java) return null
            val seen = HashSet<Int>()
            val incoming = HashMap<Int, Origin>()
            for ((from, edges) in input.edges) for (edge in edges) {
                val to = edge.targetVertex
                if (!seen.add(to)) {
                    incoming.remove(to)
                    continue
                }
                if (to in starts || from in starts || to == from) continue
                val label = edge.label.terminal as? Term<*> ?: continue
                val s = label.value as? String ?: continue
                if (s == "normal" || callsNeutral && (s.startsWith("op--") || s.startsWith("cp--"))) {
                    incoming[to] = Origin(from, label, to)
                }
            }
            if (incoming.isEmpty()) return null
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
            if (roots.isEmpty()) return null
            incoming.keys.retainAll(roots.keys)
            val graph = CopyGraph()
            val originals = HashMap<Origin, MutableList<Origin>>()
            for (v in input.vertices) if (v !in roots) graph.addVertex(v)
            starts.forEach(graph::addStartVertex)
            for ((from, edges) in input.edges) {
                val root = roots[from] ?: from
                for (e in edges) {
                    val to = e.targetVertex
                    if (to in roots) continue
                    val key = Origin(root, e.label.terminal, to)
                    originals.getOrPut(key) {
                        graph.addEdge(root, e.label, to)
                        ArrayList(1)
                    }.add(Origin(from, e.label.terminal, to))
                }
            }
            return NeutralCopies(graph, incoming, members, originals)
        }
    }
}
