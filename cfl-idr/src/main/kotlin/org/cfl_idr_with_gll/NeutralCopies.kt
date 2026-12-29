package org.cfl_idr_with_gll

import org.cfl_idr_with_gll.models.SppfEdge
import org.ucfs.input.InputGraph
import org.ucfs.input.TerminalInputLabel
import org.ucfs.rsm.symbol.ITerminal
import org.ucfs.rsm.symbol.Term
import java.util.BitSet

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
    private val ids: Map<Origin, Int>,
    private val input: CopyGraph,
    private val order: IntArray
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
        fun restoreChain(vertex: Int) {
            var v = vertex
            while (true) {
                val edge = incoming[v] ?: return
                if (!restored.add(v)) return
                emit(edge.from, edge.label, v)
                v = edge.from
            }
        }

        val used = BitSet(ids.size)
        parser.parse(graph, { from, to ->
            if (to in targets) answers.add(from, to)
            val copies = members[to]
            if (copies != null) {
                val requested = accepted.getOrPut(to) { copies.filter { it in targets } }
                for (copy in requested) answers.add(from, copy)
            }
        }) { from, label, to ->
            used.set(ids.getValue(Origin(from, label, to)))
        }
        // The parser sees only the folded graph. The original adjacency is
        // unchanged during this phase, so the two traversals have the same order.
        var index = 0
        for ((from, edges) in input.edges) for (edge in edges) {
            val to = edge.targetVertex
            if (to in incoming) continue
            if (used[order[index++]]) {
                emit(from, edge.label.terminal, to)
                restoreChain(from)
            }
        }
        check(index == order.size)
        // A successful intermediate end needs all its neutral extensions even
        // if none of their outgoing edges were traversed or queried.
        for (root in accepted.keys) for (child in members.getValue(root)) restoreChain(child)
    }

    companion object {
        private fun neutral(label: ITerminal, callsNeutral: Boolean): Boolean {
            val s = (label as? Term<*>)?.value as? String ?: return false
            return s == "normal" || callsNeutral && (s.startsWith("op--") || s.startsWith("cp--"))
        }

        // A source with no predecessors can only begin a path. Receivers of
        // its unique normal assignments share the same prefix. Keep one
        // receiver (never the source) and attach the others as siblings.
        // Retain their physical parent in incoming for witness restoration.
        private fun groupAssignments(
            first: Map<Int, Origin>,
            seen: Set<Int>,
            incoming: MutableMap<Int, Origin>,
            children: MutableMap<Int, MutableList<Int>>
        ) {
            val representatives = HashMap<Int, Int>()
            for ((to, edge) in first) {
                if (edge.from in seen) continue
                val root = representatives.putIfAbsent(edge.from, to) ?: continue
                incoming[to] = edge
                children.getOrPut(root) { ArrayList() }.add(to)
            }
        }

        fun create(
            input: CopyGraph,
            starts: Set<Int>,
            callsNeutral: Boolean,
            targets: Set<Int> = emptySet()
        ): NeutralCopies? {
            if (input.javaClass != InputGraph::class.java) return null
            val full = input.vertices.all { it in starts || it in targets }
            val first = HashMap<Int, Origin>()
            val seen = HashSet<Int>()
            val incoming = HashMap<Int, Origin>()
            for ((from, edges) in input.edges) for (edge in edges) {
                val to = edge.targetVertex
                if (!seen.add(to)) {
                    incoming.remove(to)
                    first.remove(to)
                } else if (to !in starts && from != to) {
                    val label = edge.label.terminal
                    if (from in starts) {
                        if (full && label == Term("normal")) first[to] = Origin(from, label, to)
                    } else if (neutral(label, callsNeutral)) {
                        incoming[to] = Origin(from, label, to)
                    }
                }
            }
            val children = incoming.values.groupByTo(HashMap(), { it.from }, { it.to })
            groupAssignments(first, seen, incoming, children)
            if (incoming.isEmpty()) return null
            // Grow only from roots. Candidate cycles and their descendants stay intact.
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
            val ids = HashMap<Origin, Int>()
            // Each folded vertex has exactly one physical incoming edge.
            val order = IntArray(input.edges.values.sumOf { it.size } - incoming.size)
            var index = 0
            for (v in input.vertices) if (v !in roots) graph.addVertex(v)
            starts.forEach(graph::addStartVertex)
            for ((from, edges) in input.edges) {
                val root = roots[from] ?: from
                for (e in edges) {
                    val to = e.targetVertex
                    if (to in roots) continue
                    val key = Origin(root, e.label.terminal, to)
                    order[index++] = ids.getOrPut(key) {
                        graph.addEdge(root, e.label, to)
                        ids.size
                    }
                }
            }
            return NeutralCopies(graph, incoming, members, ids, input, order)
        }
    }
}
