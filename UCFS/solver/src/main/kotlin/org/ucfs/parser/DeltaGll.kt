package org.ucfs.parser

import org.ucfs.input.CallLoopInputGraph
import org.ucfs.input.Edge
import org.ucfs.input.ILabel
import org.ucfs.input.ITerminalIndexedInputGraph
import org.ucfs.input.InputGraph
import org.ucfs.intersection.IndexedTerminalEdges
import org.ucfs.rsm.RsmState
import org.ucfs.rsm.symbol.ITerminal
import org.ucfs.rsm.symbol.Nonterminal
import java.util.BitSet
import java.util.IdentityHashMap

/**
 * GLL for a fixed RSM with UCFS's fictitious start. A row is a set of descriptors
 * with the same GSS node and RSM state. A return alternative in the packed forest
 * is one continuation shared by all ends of the child. No per-end binary nodes.
 *
 * The input must remain stable during update. Edges and starts may change between
 * updates. A session is single threaded. The visitor reports the union of terminal
 * witnesses, including alternatives added after a descriptor was first processed.
 */
class DeltaGll<V, L : ILabel>(private val start: RsmState) {
    private val accept = start.outgoingEdges.first().destinationState
    private val ids = HashMap<V, Int>()
    private val vertices = ArrayList<V>()
    private val calls = ArrayList<IdentityHashMap<RsmState, Call>>()
    private var previous = emptyMap<V, List<Edge<V, L>>>()
    private var wasOpaque = false
    internal var newCalls = 0
        private set
    private var roots = emptyList<Call>()
    private val transitions = IdentityHashMap<RsmState, Map<ITerminal, RsmState>>()

    private fun id(vertex: V) = ids.getOrPut(vertex) {
        vertices.add(vertex)
        calls.add(IdentityHashMap(2))
        vertices.lastIndex
    }

    private class Call(val origin: Int) {
        val rows = IdentityHashMap<RsmState, Row>(4)
        val finals = ArrayList<Row>()
        var waiting: MutableList<Return>? = ArrayList()
        fun row(state: RsmState): Row = rows.getOrPut(state) {
            Row(this, state).also { if (state.isFinal) finals.add(it) }
        }
    }

    private class Row(val call: Call, val state: RsmState) {
        val known = GllPositions()
        var pending: GllPositions? = null
        var needed: GllPositions? = null
        val terminals = ArrayList<Step>()
        val returns = ArrayList<Return>()
    }

    private class Step(val prefix: Row, val from: Int, val label: ITerminal, val to: Int)
    private class Return(val prefix: Row, val child: Call, val destination: Row)

    // Only the difference is queued. A self-edge can append a new delta while
    // the previous delta for the same row is being drained.
    private class Agenda {
        private val queue = ArrayDeque<Row>()
        private val scratch = BitSet()
        private fun pending(row: Row) = row.pending ?: GllPositions().also {
            row.pending = it
            queue.addLast(row)
        }
        fun add(row: Row, seen: GllPositions, v: Int) {
            if (!seen.contains(v)) {
                seen.addNew(v)
                pending(row).addNew(v)
            }
        }
        fun add(row: Row, seen: GllPositions, values: GllPositions, allowed: GllPositions?) {
            val bits = values.bits
            val mask = allowed?.bits
            if (bits == null) {
                values.each { if (allowed == null || allowed.contains(it)) add(row, seen, it) }
                return
            }
            if (allowed != null && mask == null) {
                allowed.each { if (bits[it]) add(row, seen, it) }
                return
            }
            scratch.clear()
            scratch.or(bits)
            if (mask != null) scratch.and(mask)
            val old = seen.bits
            if (old == null) seen.each(scratch::clear) else scratch.andNot(old)
            if (scratch.isEmpty) return
            val n = scratch.cardinality()
            seen.addDisjoint(scratch, n)
            pending(row).addDisjoint(scratch, n)
        }
        fun drain(process: (Row, GllPositions) -> Unit) {
            while (queue.isNotEmpty()) {
                val row = queue.removeFirst()
                val delta = checkNotNull(row.pending)
                row.pending = null
                process(row, delta)
            }
        }
    }

    /**
     * Any changed path must reach the source of a changed edge. Drop exactly the
     * reverse-reachable region as a conservative unit, including unsupported
     * recursive cycles. Outside it no old path can change and no new one can
     * appear (consider the first changed edge). Virtual adjacency is opaque.
     */
    private fun invalidate(graph: InputGraph<V, L>, opaque: Boolean) {
        if (opaque || wasOpaque) {
            calls.forEach { it.clear() }
        } else if (calls.isNotEmpty()) {
            val dirty = HashSet<V>()
            for ((u, edges) in previous) if (edges != graph.edges[u]) dirty.add(u)
            for (u in graph.edges.keys) if (u !in previous) dirty.add(u)
            if (dirty.isNotEmpty()) {
                val incoming = HashMap<V, MutableList<V>>()
                for ((u, edges) in previous) for (edge in edges) {
                    incoming.getOrPut(edge.targetVertex) { ArrayList() }.add(u)
                }
                val queue = ArrayDeque(dirty)
                while (queue.isNotEmpty()) {
                    val u = queue.removeFirst()
                    ids[u]?.let { calls[it].clear() }
                    for (v in incoming[u].orEmpty()) if (dirty.add(v)) queue.addLast(v)
                }
            }
        }
        wasOpaque = opaque
        previous = if (opaque) emptyMap() else graph.edges.mapValues { it.value.toList() }
    }

    fun update(graph: InputGraph<V, L>) {
        @Suppress("UNCHECKED_CAST")
        val lookup = graph as? ITerminalIndexedInputGraph<V, L>
        // A subclass can override getEdges without touching graph.edges.
        invalidate(graph, graph.javaClass != InputGraph::class.java)
        Pass(graph, lookup).run()
    }

    private inner class Pass(
        val graph: InputGraph<V, L>,
        lookup: ITerminalIndexedInputGraph<V, L>?
    ) {
        private val indexed = lookup?.let { IndexedTerminalEdges(it) }
        private val agenda = Agenda()
        private val created = ArrayList<Call>()
        private val lookahead = IdentityHashMap<RsmState, GllPositions>()
        private val masked by lazy {
            if (lookup == null) emptyList() else graph.vertices.filter(lookup::preferIndexedLookup)
        }
        private val byLabel by lazy {
            val positions = HashMap<ITerminal, GllPositions>()
            for ((u, edges) in graph.edges) for (edge in edges) {
                val label = edge.label.terminal ?: continue
                positions.getOrPut(label) { GllPositions() }.add(id(u))
            }
            positions
        }

        fun run() {
            roots = graph.getInputStartVertices().map { call(id(it), start) }
            agenda.drain(::process)
            // Closed calls need no GSS subscribers across updates. A later caller
            // can read all their completions directly.
            newCalls = created.size
            for (call in created) call.waiting = null
        }

        private fun call(origin: Int, entry: RsmState) = calls[origin].getOrPut(entry) {
            Call(origin).also {
                created.add(it)
                val seed = it.row(entry)
                agenda.add(seed, seed.known, origin)
            }
        }

        private fun allowed(state: RsmState): GllPositions? {
            if (graph.javaClass != InputGraph::class.java && graph !is CallLoopInputGraph) return null
            if (state.isFinal || state.nonterminalEdgesStorage.isNotEmpty()) return null
            return lookahead.getOrPut(state) {
                val result = GllPositions()
                for (edge in state.terminalEdgesStorage) {
                    byLabel[edge.symbol as ITerminal]?.each(result::add)
                }
                if (indexed != null) for (v in masked) {
                    if (indexed.hasMatch(v, state)) result.add(id(v))
                }
                result
            }
        }

        private fun resume(link: Return, ends: GllPositions) {
            val row = link.destination
            agenda.add(row, row.known, ends, allowed(row.state))
        }

        private fun process(row: Row, delta: GllPositions) {
            val state = row.state
            if (state.isFinal) {
                for (link in row.call.waiting.orEmpty()) resume(link, delta)
            }
            if (state.terminalEdgesStorage.isEmpty() && state.nonterminalEdgesStorage.isEmpty()) return
            val index = transitions.getOrPut(state) {
                val map = HashMap<ITerminal, RsmState>()
                for (e in state.terminalEdgesStorage) map.putIfAbsent(e.symbol as ITerminal, e.destinationState)
                map
            }
            delta.each { pos ->
                if (index.isNotEmpty()) {
                    val u = vertices[pos]
                    val physical = graph.getEdges(u)
                    indexed?.forEachAdditional(u, state, physical) { edge, transition, label ->
                        step(row, pos, label, id(edge.targetVertex), transition.destinationState)
                    }
                    for (edge in physical) {
                        val label = edge.label.terminal ?: continue
                        val next = index[label] ?: continue
                        step(row, pos, label, id(edge.targetVertex), next)
                    }
                }
                for (e in state.nonterminalEdgesStorage) {
                    val entry = (e.symbol as Nonterminal).startState
                    // A non-final terminal-only entry must take a matching edge
                    // here. Changing this vertex invalidates its callers, even
                    // if the child's first call was skipped in this pass.
                    if (graph.javaClass == InputGraph::class.java && allowed(entry)?.contains(pos) == false) continue
                    val child = call(pos, entry)
                    val dest = row.call.row(e.destinationState)
                    val link = Return(row, child, dest)
                    dest.returns.add(link)
                    child.waiting?.add(link)
                    for (final in child.finals) resume(link, final.known)
                }
            }
        }

        private fun step(row: Row, u: Int, label: ITerminal, v: Int, next: RsmState) {
            val dest = row.call.row(next)
            dest.terminals.add(Step(row, u, label, v))
            agenda.add(dest, dest.known, v)
        }
    }

    /** Walk only selected roots. A return at v has a child for every final row
     * containing v and the prefix ending at the child's origin. */
    fun visit(select: (V, V) -> Boolean, emit: (V, ITerminal, V) -> Unit) {
        val agenda = Agenda()
        val touched = ArrayList<Row>()
        fun demand(row: Row) = row.needed ?: GllPositions().also {
            row.needed = it
            touched.add(row)
        }
        try {
            for (root in roots) {
                val row = root.rows[accept] ?: continue
                row.known.each { end ->
                    if (select(vertices[root.origin], vertices[end])) {
                        agenda.add(row, demand(row), end)
                    }
                }
            }
            agenda.drain { row, ends ->
                for (step in row.terminals) if (ends.contains(step.to)) {
                    emit(vertices[step.from], step.label, vertices[step.to])
                    agenda.add(step.prefix, demand(step.prefix), step.from)
                }
                for (link in row.returns) for (final in link.child.finals) {
                    if (!ends.intersects(final.known)) continue
                    agenda.add(final, demand(final), ends, final.known)
                    agenda.add(link.prefix, demand(link.prefix), link.child.origin)
                }
            }
        } finally {
            for (row in touched) {
                row.needed = null
                row.pending = null
            }
        }
    }
}
