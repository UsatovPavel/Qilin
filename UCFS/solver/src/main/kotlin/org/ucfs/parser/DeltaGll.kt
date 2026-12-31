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
    private var tails: Set<RsmState> = emptySet()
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
        var tails: MutableList<Return>? = null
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
        // A root is seeded once. Collect dense selections in one batch, but
        // keep sparse rows sparse even if the vertex IDs are very high.
        fun seed(row: Row, seen: GllPositions, safe: () -> Boolean, select: (Int) -> Boolean): Boolean {
            val dense = row.known.bits != null
            var complete = true
            var self = false
            scratch.clear()
            row.known.each {
                if (select(it)) {
                    if (dense) scratch.set(it) else seen.addNew(it)
                } else if (it == row.call.origin) self = true
                else complete = false
            }
            if (complete && (!self || safe())) return true
            if (dense) {
                val n = scratch.cardinality()
                if (n != 0) {
                    seen.addDisjoint(scratch, n)
                    pending(row).addDisjoint(scratch, n)
                }
            } else if (!seen.isEmpty()) pending(row).include(seen, scratch)
            return false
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
                    val child = call(pos, entry)
                    val dest = row.call.row(e.destinationState)
                    val link = Return(row, child, dest)
                    if (entry in tails) {
                        val links = row.call.tails ?: ArrayList<Return>().also { row.call.tails = it }
                        links.add(link)
                        continue
                    }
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

    /** Nontrivial completions of one start. Vertex IDs are append-only and
     * an update replaces invalidated calls without mutating completed rows. */
    class AcceptedRow<V> internal constructor(
        private val ids: Map<V, Int>,
        private val origin: Int,
        private val ends: GllPositions
    ) {
        operator fun contains(vertex: V): Boolean {
            val end = ids[vertex] ?: return false
            return end != origin && ends.contains(end)
        }
    }

    /** Snapshot membership for the current roots without retaining the GSS.
     * A missing row has no accepted ends. Independent of witness selection. */
    fun acceptedRows(): Map<V, AcceptedRow<V>> = buildMap {
        for (root in roots) {
            val ends = root.rows[accept]?.known ?: continue
            put(vertices[root.origin], AcceptedRow(ids, root.origin, ends))
        }
    }

    /** Walk only selected roots. A return at v has a child for every final row
     * containing v and the prefix ending at the child's origin. */
    fun visit(select: (V, V) -> Boolean, emit: (V, ITerminal, V) -> Unit) {
        // An unselected origin can contribute only epsilon if no edge enters
        // a start. Unknown adjacency and actual loops keep exact selection.
        val isolated by lazy {
            if (wasOpaque) false else {
                val starts = roots.mapTo(HashSet()) { vertices[it.origin] }
                previous.values.none { list -> list.any { it.targetVertex in starts } }
            }
        }
        walk(emit) { work ->
            for (root in roots) {
                val row = root.rows[accept] ?: continue
                work.seed(row, { isolated }) { end -> select(vertices[root.origin], vertices[end]) }
            }
        }
    }

    /** Separate session for all nontrivial pairs and their combined support.
     * The ordinary selective visitor always retains its full completions. */
    class AllEnds<V, L : ILabel>(private val start: RsmState) {
        private val rules = tailRules(start)
        private var parser = DeltaGll<V, L>(start)
        internal var deferred = false
            private set

        fun parse(graph: InputGraph<V, L>, pair: (V, V) -> Unit, emit: (V, ITerminal, V) -> Unit) {
            val safe = rules.isNotEmpty() && graph.javaClass == InputGraph::class.java &&
                graph.edges.values.none { edges -> edges.any { it.targetVertex in graph.startVertices } }
            if (safe != deferred) {
                parser = DeltaGll(start)
                if (safe) parser.tails = rules
                deferred = safe
            }
            parser.update(graph)
            if (safe) parser.visitTails(pair, emit)
            else parser.visit({ u, v ->
                if (u != v) pair(u, v)
                u != v
            }, emit)
        }
    }

    private fun visitTails(pair: (V, V) -> Unit, emit: (V, ITerminal, V) -> Unit) {
        walk(emit) { work ->
            // Build the reverse graph only for tails reachable from current roots.
            val incoming = HashMap<Call, MutableList<Return>>()
            val productive = HashSet<Call>()
            val queue = ArrayDeque<Call>()
            val todo = ArrayDeque<Call>()
            for (root in roots) {
                incoming[root] = ArrayList()
                todo.add(root)
            }
            while (todo.isNotEmpty()) {
                val call = todo.removeFirst()
                for (row in call.finals) if (!row.known.isEmpty()) {
                    work.all(row)
                    if (productive.add(call)) queue.add(call)
                }
                for (link in call.tails.orEmpty()) {
                    incoming.getOrPut(link.child) {
                        todo.add(link.child)
                        ArrayList()
                    }.add(link)
                }
            }
            // Every prefix to a productive child contributes, even on a cycle.
            // A cycle without a finite completion never reaches this queue.
            while (queue.isNotEmpty()) {
                val child = queue.removeFirst()
                for (link in incoming.getValue(child)) {
                    work.one(link.prefix, child.origin)
                    if (productive.add(link.prefix.call)) queue.add(link.prefix.call)
                }
            }
            visitComponents(incoming, productive, pair)
        }
    }

    // A component only mutates its own group while receiving incoming links.
    // Once forwarded, its source IDs are frozen. A fork can share the entire
    // group and postpone enumerating pairs until all its branches contribute.
    private class SourceGroup {
        val ids = GllPositions()
        val ends = GllPositions()
    }

    private class Component {
        val members = ArrayList<Call>()
        private var inherited: SourceGroup? = null
        private var owned: SourceGroup? = null

        fun root(index: Int) {
            val group = owned ?: SourceGroup().also { owned = it }
            group.ids.add(index)
        }

        fun receive(parent: SourceGroup, scratch: BitSet) {
            if (inherited === parent) return
            if (owned == null && inherited == null) {
                inherited = parent
                return
            }
            val group = owned ?: SourceGroup().also {
                it.ids.include(checkNotNull(inherited).ids, scratch)
                owned = it
            }
            group.ids.include(parent.ids, scratch)
        }

        // All parents have already forwarded their sources in topological order.
        fun takeSources(): SourceGroup {
            val result = owned ?: checkNotNull(inherited)
            owned = null
            inherited = null
            return result
        }
    }

    /** Kosaraju on the productive GSS tail links. Calls in a cycle can all
     * reach the same direct bases. Propagate root IDs once in topological order. */
    private fun visitComponents(
        incoming: Map<Call, List<Return>>,
        productive: Set<Call>,
        pair: (V, V) -> Unit
    ) {
        class Frame(val call: Call, var next: Int = 0)
        val stack = ArrayDeque<Frame>()
        val seen = HashSet<Call>()
        val order = ArrayList<Call>()
        for (root in roots) {
            if (root !in productive || !seen.add(root)) continue
            stack.add(Frame(root))
            while (stack.isNotEmpty()) {
                val frame = stack.last()
                val tails = frame.call.tails.orEmpty()
                if (frame.next == tails.size) {
                    order.add(stack.removeLast().call)
                } else {
                    val child = tails[frame.next++].child
                    if (child in productive && seen.add(child)) stack.add(Frame(child))
                }
            }
        }

        val group = HashMap<Call, Component>()
        val components = ArrayList<Component>()
        for (call in order.asReversed()) {
            if (call in group) continue
            val component = Component()
            components.add(component)
            component.members.add(call)
            group[call] = component
            var i = 0
            while (i < component.members.size) {
                for (link in incoming.getValue(component.members[i++])) {
                    val parent = link.prefix.call
                    // A parent of a productive tail is itself productive.
                    if (group.putIfAbsent(parent, component) == null) component.members.add(parent)
                }
            }
        }
        val scratch = BitSet()
        val groups = HashSet<SourceGroup>()
        for ((i, root) in roots.withIndex()) group[root]?.root(i)
        for (component in components) {
            val sources = component.takeSources()
            for (call in component.members) {
                for (row in call.finals) if (!row.known.isEmpty()) {
                    sources.ends.include(row.known, scratch)
                    groups.add(sources)
                }
                for (link in call.tails.orEmpty()) {
                    val child = group[link.child] ?: continue
                    if (child !== component) child.receive(sources, scratch)
                }
            }
        }
        val answers = Array(roots.size) { GllPositions() }
        for (sources in groups) {
            sources.ids.each { answers[it].include(sources.ends, scratch) }
        }
        for ((i, root) in roots.withIndex()) answers[i].each {
            if (it != root.origin) pair(vertices[root.origin], vertices[it])
        }
    }

    // A full row is read directly from the forward pass. The marker belongs
    // to this walk only and is never passed to the mutable delta queue.
    private class Witnesses {
        val agenda = Agenda()
        val touched = ArrayList<Row>()
        val complete = ArrayDeque<Row>()
        private val marker = GllPositions()

        private fun demand(row: Row) = row.needed ?: GllPositions().also {
            row.needed = it
            touched.add(row)
        }

        fun seed(row: Row, safe: () -> Boolean, select: (Int) -> Boolean) {
            if (agenda.seed(row, demand(row), safe, select)) {
                row.needed = marker
                complete.addLast(row)
            }
        }

        fun all(row: Row) {
            if (row.needed === marker || row.known.isEmpty()) return
            if (row.needed != null) {
                // A prefix might already have requested a subset of this row.
                agenda.add(row, demand(row), row.known, null)
                return
            }
            row.needed = marker
            touched.add(row)
            complete.addLast(row)
        }

        fun one(row: Row, end: Int) {
            if (row.needed !== marker) agenda.add(row, demand(row), end)
        }

        fun subset(row: Row, ends: GllPositions) {
            if (row.needed !== marker) agenda.add(row, demand(row), ends, row.known)
        }
    }

    private fun walk(emit: (V, ITerminal, V) -> Unit, seed: (Witnesses) -> Unit) {
        val work = Witnesses()
        fun visitRow(row: Row, ends: GllPositions) {
            val full = ends === row.known
            for (step in row.terminals) if (full || ends.contains(step.to)) {
                emit(vertices[step.from], step.label, vertices[step.to])
                work.one(step.prefix, step.from)
            }
            // Only destinations with unconditional resume contain every
            // completion. A terminal lookahead can exclude a child's end.
            val unfiltered = full && (row.state.isFinal || row.state.nonterminalEdgesStorage.isNotEmpty())
            for (link in row.returns) for (final in link.child.finals) {
                if (unfiltered) {
                    if (final.known.isEmpty()) continue
                    work.all(final)
                } else {
                    if (!ends.intersects(final.known)) continue
                    work.subset(final, ends)
                }
                // A shared child may be complete, but each prefix still matters.
                work.one(link.prefix, link.child.origin)
            }
        }
        try {
            seed(work)
            while (work.complete.isNotEmpty()) {
                val row = work.complete.removeFirst()
                visitRow(row, row.known)
            }
            work.agenda.drain(::visitRow)
        } finally {
            for (row in work.touched) {
                row.needed = null
                row.pending = null
            }
        }
    }
}
