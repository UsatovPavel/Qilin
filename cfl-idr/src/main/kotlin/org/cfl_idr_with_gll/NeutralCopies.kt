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
 * In partial-call beta, several neutral branches may also share one entry.
 * Keep every incoming edge of a folded join for physical witness recovery.
 * Never collapse into a start: PAR discards trivial roots before taking support.
 */
internal class NeutralCopies private constructor(
    val graph: CopyGraph,
    val roots: Map<Int, Int>,
    private val incoming: Map<Int, Origin>,
    private val joins: Map<Int, List<Origin>>,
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
        val pending = ArrayDeque<Int>()
        fun restoreChain(vertex: Int) {
            var v = vertex
            while (true) {
                val edge = incoming[v]
                if (edge != null && restored.add(v)) {
                    emit(edge.from, edge.label, v)
                    v = edge.from
                    continue
                }
                if (joins.isEmpty()) return
                // A join may be inside an unclosed field. All branches can
                // reach the chosen exit even if v is not itself an answer.
                val branches = joins[v]
                if (branches != null && restored.add(v)) {
                    for (branch in branches) {
                        emit(branch.from, branch.label, v)
                        pending.addLast(branch.from)
                    }
                }
                if (pending.isEmpty()) return
                v = pending.removeLast()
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
            for (edge in originals.getValue(Origin(from, label, to))) {
                emit(edge.from, edge.label, edge.to)
                restoreChain(edge.from)
            }
        }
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

        /** Resolve dependencies between the roots of existing single-parent trees.
         * A candidate becomes ready only after every predecessor has a final root.
         * Unresolved cycles keep their old representatives. */
        private fun absorbJoins(
            joins: MutableMap<Int, MutableList<Origin>>,
            roots: MutableMap<Int, Int>,
            members: MutableMap<Int, MutableList<Int>>
        ) {
            val waiting = HashMap<Int, MutableList<Int>>()
            val remaining = HashMap<Int, Int>()
            val ready = ArrayDeque<Int>()
            for ((vertex, edges) in joins) {
                var count = 0
                for (edge in edges) {
                    val parent = roots[edge.from] ?: edge.from
                    if (parent in joins) {
                        waiting.getOrPut(parent) { ArrayList() }.add(vertex)
                        count++
                    }
                }
                if (count == 0) ready.addLast(vertex) else remaining[vertex] = count
            }
            while (ready.isNotEmpty()) {
                val v = ready.removeFirst()
                val branches = joins.getValue(v)
                val first = branches.first().from
                val root = roots[first] ?: first
                if (branches.all { (roots[it.from] ?: it.from) == root }) {
                    val group = members.getOrPut(root) { ArrayList() }
                    group.add(v)
                    roots[v] = root
                    for (child in members.remove(v).orEmpty()) {
                        roots[child] = root
                        group.add(child)
                    }
                }
                // A failed join is a distinct, final root for subsequent candidates.
                for (next in waiting[v].orEmpty()) {
                    val count = remaining.getValue(next) - 1
                    remaining[next] = count
                    if (count == 0) ready.addLast(next)
                }
            }
            joins.keys.retainAll(roots.keys)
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
            val joins = HashMap<Int, MutableList<Origin>>()
            val take = Term("take")
            for ((from, edges) in input.edges) for (edge in edges) {
                // A neutral predecessor of take cannot be erased: put and take
                // must be adjacent even if the intermediate edge is a copy.
                if (edge.label.terminal == take) {
                    seen.add(from)
                    incoming.remove(from)
                    joins.remove(from)
                }
                val to = edge.targetVertex
                if (!seen.add(to)) {
                    val previous = incoming.remove(to)
                    first.remove(to)
                    if (!callsNeutral) continue
                    val label = edge.label.terminal
                    if (from !in starts && from != to && neutral(label, callsNeutral)) {
                        // An earlier non-neutral or source edge permanently blocks v.
                        if (previous != null) joins[to] = ArrayList<Origin>(2).apply { add(previous) }
                        joins[to]?.add(Origin(from, label, to))
                    } else {
                        joins.remove(to)
                    }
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
            if (incoming.isEmpty() && joins.isEmpty()) return null
            // Grow only from roots. Candidate cycles and their descendants stay intact.
            val roots = HashMap<Int, Int>()
            val members = HashMap<Int, MutableList<Int>>()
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
            if (joins.isNotEmpty()) absorbJoins(joins, roots, members)
            if (roots.isEmpty()) return null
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
            return NeutralCopies(graph, roots, incoming, joins, members, originals)
        }
    }
}
