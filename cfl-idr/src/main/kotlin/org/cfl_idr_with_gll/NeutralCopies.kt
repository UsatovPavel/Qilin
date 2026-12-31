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
    val roots: Map<Int, Int>,
    private val incoming: Map<Int, Origin>,
    private val members: Map<Int, List<Int>>,
    private val originals: Map<Origin, List<Origin>>
) {
    private inner class Lift(private val emit: (Int, ITerminal, Int) -> Unit) {
        private val restored = HashSet<Int>()

        fun restoreChain(vertex: Int) {
            var v = vertex
            while (true) {
                val edge = incoming[v] ?: return
                if (!restored.add(v)) return
                emit(edge.from, edge.label, v)
                v = edge.from
            }
        }

        fun edge(from: Int, label: ITerminal, to: Int) {
            // Multiple edges can project to one terminal. Each has a valid lift.
            for (origin in originals.getValue(Origin(from, label, to))) {
                emit(origin.from, origin.label, origin.to)
                restoreChain(origin.from)
            }
        }
    }

    fun expandColumns(
        columns: MutableMap<Int, BitSet>,
        emit: (Int, ITerminal, Int) -> Unit
    ): (Int, ITerminal, Int) -> Unit {
        val lift = Lift(emit)
        // Masks are final. Every reachable copy shares the root's column.
        for ((root, copies) in members) {
            val mask = columns[root] ?: continue
            for (child in copies) {
                columns[child] = mask
                lift.restoreChain(child)
            }
        }
        // Inside a field, lifted edges may need chains with no outer answer.
        return lift::edge
    }

    fun expand(
        parser: QueryParser,
        targets: Set<Int>,
        answers: QueryPaths.Builder,
        emit: (Int, ITerminal, Int) -> Unit
    ) {
        // Even an unrequested copy can be a valid witness. Filter once per
        // accepted root for the query, and retain all members for support.
        val accepted = HashMap<Int, List<Int>>()
        val lift = Lift(emit)
        parser.parse(graph, { from, to ->
            val copies = members[to]
            if (copies == null) {
                if (to in targets) answers.add(from, to)
            } else {
                val requested = accepted.getOrPut(to) {
                    buildList {
                        if (to in targets) add(to)
                        copies.filterTo(this) { it in targets }
                    }
                }
                answers.addGroup(from, requested)
            }
        }, lift::edge)
        // A successful intermediate end needs all its neutral extensions even
        // if none of their outgoing edges were traversed or queried.
        for (root in accepted.keys) for (child in members.getValue(root)) lift.restoreChain(child)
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
            val take = Term("take")
            for ((from, edges) in input.edges) for (edge in edges) {
                // A neutral predecessor of take cannot be erased: put and take
                // must be adjacent even if the intermediate edge is a copy.
                if (edge.label.terminal == take) {
                    seen.add(from)
                    incoming.remove(from)
                }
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
            return NeutralCopies(graph, roots, incoming, members, originals)
        }
    }
}
