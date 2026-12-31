package org.cfl_idr_with_gll

import org.cfl_idr_with_gll.grammar.FirstCall
import org.cfl_idr_with_gll.grammar.PartialLabels
import org.cfl_idr_with_gll.grammar.dyckAlphaGrammarKParity
import org.cfl_idr_with_gll.terminal.DefaultTerminalFormat
import org.ucfs.input.InputGraph
import org.ucfs.input.TerminalInputLabel
import org.ucfs.parser.DeltaGll
import org.ucfs.rsm.symbol.ITerminal
import org.ucfs.rsm.symbol.Term
import java.util.BitSet

private typealias CallGraph = InputGraph<Int, TerminalInputLabel>
private typealias EmitCall = (Int, ITerminal, Int) -> Unit
private const val PENDING = 2
private const val TRANSFER = 4
private data class StateAt(val vertex: Int, val state: Int)
private data class Before(val at: StateAt, val label: ITerminal)
private data class Head(val call: FirstCall, val to: Int)

// Bit 0 counts field signs modulo two. Bit 1 forbids unmatched returns.
// Between put and take there is no valid endpoint and no other legal step.
private fun freeStep(state: Int, name: String): Int? = when {
    state == TRANSFER -> if (name == "take") 0 else null
    name == "normal" -> state
    name.startsWith("ob--") || name.startsWith("cb--") -> state xor 1
    name.startsWith("op--") -> state or PENDING
    name.startsWith("cp--") -> if (state < PENDING) state else null
    name == "reset" -> state and 1
    state and 1 != 0 -> null
    name == "pass" -> 0
    name == "put" -> TRANSFER
    else -> null
}

private class CallPrefixes(val input: CallGraph) {
    val low = HashMap<StateAt, BitSet>()
    val heads = HashMap<Head, MutableList<Before>>()
    private val incoming = HashMap<StateAt, MutableList<Before>>()
    private val productive = HashSet<StateAt>()
    private val work = ArrayDeque<StateAt>()

    fun eligible(): Boolean {
        val helpers = HashSet<Int>()
        for ((u, edges) in input.edges) for (edge in edges) {
            val v = edge.targetVertex
            if (v in input.startVertices) return false
            val name = (edge.label.terminal as? Term<*>)?.value as? String ?: return false
            if (name == "put") helpers.add(v)
            if (name == "take") helpers.add(u)
        }
        if (helpers.isEmpty()) return true
        for ((u, edges) in input.edges) for (edge in edges) {
            if (u in helpers && edge.label.terminal != Term("take")) return false
            if (edge.targetVertex in helpers && edge.label.terminal != Term("put")) return false
        }
        return helpers.none { it in input.startVertices }
    }

    fun propagate(ids: IntArray) {
        val queued = HashSet<StateAt>()
        for ((index, id) in ids.withIndex()) {
            val start = StateAt(id, 0)
            low[start] = BitSet().apply { set(index) }
            work.addLast(start)
        }
        val expanded = HashSet<StateAt>()
        while (work.isNotEmpty()) {
            val x = work.removeFirst()
            queued.remove(x)
            val first = expanded.add(x)
            val bits = low.getValue(x)
            for (edge in input.edges[x.vertex].orEmpty()) {
                val name = edge.label.toString()
                val v = edge.targetVertex
                if (first && name.startsWith("op--")) {
                    val key = Head(FirstCall(name.removePrefix("op--"), x.state), v)
                    heads.getOrPut(key) { ArrayList() }.add(Before(x, edge.label.terminal))
                }
                val next = StateAt(v, freeStep(x.state, name) ?: continue)
                if (first) incoming.getOrPut(next) { ArrayList() }.add(Before(x, edge.label.terminal))
                val target = low.getOrPut(next) { BitSet() }
                val size = target.cardinality()
                target.or(bits)
                if (target.cardinality() != size && queued.add(next)) work.addLast(next)
            }
        }
    }

    fun starts(grouped: CallGraph): Map<Int, BitSet> {
        val groups = HashMap<BitSet, Int>()
        var candidate = -1
        for ((key, before) in heads) {
            val ids = BitSet()
            for (step in before) ids.or(low.getValue(step.at))
            val start = groups.getOrPut(ids) {
                while (candidate in grouped.vertices) candidate--
                grouped.addStartVertex(candidate)
                candidate--
            }
            grouped.addEdge(start, TerminalInputLabel(key.call.marker), key.to)
        }
        return groups.entries.associate { it.value to it.key }
    }

    private fun mark(at: StateAt) {
        if (productive.add(at)) work.addLast(at)
    }

    fun direct(answers: MutableMap<Int, BitSet>) {
        for ((at, bits) in low) {
            if (at.state == TRANSFER || at.state and 1 != 0 || at.vertex in input.startVertices) continue
            answers.getOrPut(at.vertex) { BitSet() }.or(bits)
            mark(at)
        }
    }

    fun opening(call: FirstCall, to: Int, emit: EmitCall) {
        for ((at, label) in heads.getValue(Head(call, to))) {
            emit(at.vertex, label, to)
            mark(at)
        }
    }

    fun restore(emit: EmitCall) {
        while (work.isNotEmpty()) {
            val end = work.removeFirst()
            for ((at, label) in incoming[end].orEmpty()) {
                emit(at.vertex, label, end.vertex)
                mark(at)
            }
        }
    }
}

internal fun firstCalls(
    graph: CallGraph,
    calls: List<String>,
    fields: List<String>,
    labels: PartialLabels,
    pair: (Int, Int) -> Unit,
    emit: EmitCall
): Boolean {
    if (graph.javaClass != InputGraph::class.java) return false
    val prefixes = CallPrefixes(graph)
    if (!prefixes.eligible()) return false
    val ids = graph.startVertices.toIntArray()
    prefixes.propagate(ids)
    val answers = HashMap<Int, BitSet>()
    prefixes.direct(answers)
    if (prefixes.heads.isNotEmpty()) {
        val grouped = CallGraph()
        grouped.vertices.addAll(graph.vertices)
        grouped.edges.putAll(graph.edges)
        val groups = prefixes.starts(grouped)
        val markers = prefixes.heads.keys.map { it.call }.associateBy<FirstCall, ITerminal> { it.marker }
        val grammar = dyckAlphaGrammarKParity(
            DefaultTerminalFormat, calls, fields, 1, CallBoundary.PARTIAL, labels, markers.values
        )
        val session = DeltaGll.AllEnds<Int, TerminalInputLabel>(grammar.rsm)
        session.parse(grouped, { start, end ->
            answers.getOrPut(end) { BitSet() }.or(groups.getValue(start))
        }) { from, label, to ->
            if (from in groups) {
                prefixes.opening(markers.getValue(label), to, emit)
            } else {
                emit(from, label, to)
            }
        }
    }
    prefixes.restore(emit)
    // ColumnHistory consumes a row at a time. Number endpoints locally
    // because physical IDs can be sparse or negative.
    val ends = answers.keys.toIntArray()
    val rows = Array(ids.size) { BitSet() }
    for ((j, end) in ends.withIndex()) {
        val bits = answers.getValue(end)
        var i = bits.nextSetBit(0)
        while (i >= 0) {
            rows[i].set(j)
            i = bits.nextSetBit(i + 1)
        }
    }
    for ((i, row) in rows.withIndex()) {
        var j = row.nextSetBit(0)
        while (j >= 0) {
            pair(ids[i], ends[j])
            j = row.nextSetBit(j + 1)
        }
    }
    return true
}
