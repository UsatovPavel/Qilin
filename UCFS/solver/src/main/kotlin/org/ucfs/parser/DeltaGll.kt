package org.ucfs.parser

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
    private var wasIndexed = false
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
        val known = Positions()
        var pending: Positions? = null
        var needed: Positions? = null
        val terminals = ArrayList<Step>()
        val returns = ArrayList<Return>()
    }

    private class Step(val prefix: Row, val from: Int, val label: ITerminal, val to: Int)
    private class Return(val prefix: Row, val child: Call, val destination: Row)

    // Most start rows and most call-site-specific states contain just one position.
    private class Positions {
        var single = -1
        var bits: BitSet? = null
        fun contains(v: Int) = bits?.get(v) ?: (single == v)
        fun add(v: Int) {
            if (single < 0) single = v
            else if (single != v) dense().set(v)
        }
        fun dense(): BitSet = bits ?: BitSet().also {
            if (single >= 0) it.set(single)
            bits = it
        }
        inline fun each(action: (Int) -> Unit) {
            val set = bits
            if (set == null) {
                if (single >= 0) action(single)
            } else {
                var i = set.nextSetBit(0)
                while (i >= 0) {
                    action(i)
                    i = set.nextSetBit(i + 1)
                }
            }
        }
    }

    // Only the difference is queued. A self-edge can append a new delta while
    // the previous delta for the same row is being drained.
    private class Agenda {
        private val queue = ArrayDeque<Row>()
        private val scratch = BitSet()
        private fun pending(row: Row) = row.pending ?: Positions().also {
            row.pending = it
            queue.addLast(row)
        }
        fun add(row: Row, seen: Positions, v: Int) {
            if (!seen.contains(v)) {
                seen.add(v)
                pending(row).add(v)
            }
        }
        fun add(row: Row, seen: Positions, values: Positions, allowed: BitSet?) {
            val bits = values.bits
            if (bits == null) {
                val v = values.single
                if (v >= 0 && allowed?.get(v) != false) add(row, seen, v)
                return
            }
            scratch.clear()
            scratch.or(bits)
            if (allowed != null) scratch.and(allowed)
            if (seen.single >= 0) {
                val old = seen.bits
                if (old == null) scratch.clear(seen.single) else scratch.andNot(old)
            }
            val first = scratch.nextSetBit(0)
            if (first < 0) return
            add(row, seen, first)
            if (scratch.nextSetBit(first + 1) >= 0) {
                seen.dense().or(scratch)
                pending(row).dense().or(scratch)
            }
        }
        fun drain(process: (Row, Positions) -> Unit) {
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
    private fun invalidate(graph: InputGraph<V, L>, indexed: Boolean) {
        if (indexed || wasIndexed) {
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
        wasIndexed = indexed
        previous = if (indexed) emptyMap() else graph.edges.mapValues { it.value.toList() }
    }

    fun update(graph: InputGraph<V, L>) {
        val indexed = (graph as? ITerminalIndexedInputGraph<V, L>)?.let { IndexedTerminalEdges(it) }
        invalidate(graph, indexed != null)
        Pass(graph, indexed).run()
    }

    private inner class Pass(
        val graph: InputGraph<V, L>,
        val indexed: IndexedTerminalEdges<V, L>?
    ) {
        private val agenda = Agenda()
        private val created = ArrayList<Call>()
        private val lookahead = IdentityHashMap<RsmState, BitSet>()
        private val byLabel by lazy {
            val positions = HashMap<ITerminal, BitSet>()
            for ((u, edges) in graph.edges) for (edge in edges) {
                val label = edge.label.terminal ?: continue
                positions.getOrPut(label) { BitSet() }.set(id(u))
            }
            positions
        }

        fun run() {
            roots = graph.getInputStartVertices().map { call(id(it), start) }
            agenda.drain(::process)
            // Closed calls need no GSS subscribers across updates. A later caller
            // can read all their completions directly.
            for (call in created) call.waiting = null
        }

        private fun call(origin: Int, entry: RsmState) = calls[origin].getOrPut(entry) {
            Call(origin).also {
                created.add(it)
                val seed = it.row(entry)
                agenda.add(seed, seed.known, origin)
            }
        }

        private fun allowed(state: RsmState): BitSet? {
            if (state.isFinal || state.nonterminalEdgesStorage.isNotEmpty()) return null
            return lookahead.getOrPut(state) {
                val result = BitSet()
                for (edge in state.terminalEdgesStorage) {
                    byLabel[edge.symbol as ITerminal]?.let(result::or)
                }
                if (indexed != null) for (v in graph.vertices) {
                    if (indexed.hasMatch(v, state)) result.set(id(v))
                }
                result
            }
        }

        private fun resume(link: Return, ends: Positions) {
            val row = link.destination
            agenda.add(row, row.known, ends, allowed(row.state))
        }

        private fun process(row: Row, delta: Positions) {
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
                    val child = call(pos, (e.symbol as Nonterminal).startState)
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
        fun demand(row: Row) = row.needed ?: Positions().also {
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
                    val v = final.known.single
                    if (v < 0) continue
                    val set = final.known.bits
                    if (set == null) {
                        if (!ends.contains(v)) continue
                        agenda.add(final, demand(final), v)
                    } else {
                        if (ends.bits?.intersects(set) ?: set[ends.single]) {
                            agenda.add(final, demand(final), ends, set)
                        } else continue
                    }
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
