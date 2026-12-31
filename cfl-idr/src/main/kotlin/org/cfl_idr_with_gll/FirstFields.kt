package org.cfl_idr_with_gll

import org.cfl_idr_with_gll.grammar.PartialLabels
import org.cfl_idr_with_gll.grammar.dyckBetaGrammar
import org.cfl_idr_with_gll.models.SppfEdge
import org.cfl_idr_with_gll.terminal.DefaultTerminalFormat
import org.ucfs.parser.DeltaGll
import org.ucfs.rsm.symbol.ITerminal
import org.ucfs.input.InputGraph
import org.ucfs.input.TerminalInputLabel
import org.ucfs.rsm.symbol.Term
import java.util.BitSet

private typealias FieldGraph = InputGraph<Int, TerminalInputLabel>
private typealias FieldEdge = SppfEdge<Int>
private typealias Emit = (Int, ITerminal, Int) -> Unit
private data class Opening(val label: String, val base: Int)

// A first field write is preceded only by neutral steps and complete
// transfers. Inside a put/take pair we may propagate, but never accept.
private class Prefixes {
    private val next = HashMap<Int, MutableList<Int>>()
    private val helpers = HashSet<Int>()
    private val neutral = ArrayList<FieldEdge>()
    private val reads = HashMap<String, MutableMap<Int, MutableList<Int>>>()
    private val calls = HashSet<String>()
    private val writes = HashMap<Opening, MutableList<Int>>()
    val low = HashMap<Int, BitSet>()

    fun read(graph: FieldGraph, starts: Set<Int>): Boolean {
        for ((u, edges) in graph.edges) for (edge in edges) {
            val v = edge.targetVertex
            if (v in starts) return false
            val term = edge.label.terminal
            val label = (term as? Term<*>)?.value as? String ?: return false
            when {
                label.startsWith("ob--") -> { writes.getOrPut(Opening(label, v)) { ArrayList() }.add(u) }
                label.startsWith("cb--") -> {
                    reads.getOrPut("ob--" + label.substringAfter("--")) { HashMap() }.getOrPut(u) { ArrayList() }.add(v)
                }
                else -> {
                    when (label) {
                        "put" -> { helpers.add(v) }
                        "take" -> { helpers.add(u) }
                        "pass", "normal", "reset" -> { Unit }
                        else -> {
                            if (!label.startsWith("op--") && !label.startsWith("cp--")) return false
                            calls.add(label.substringAfter("--"))
                        }
                    }
                    neutral.add(FieldEdge(u, term, v))
                    next.getOrPut(u) { ArrayList() }.add(v)
                }
            }
        }
        if (helpers.isEmpty()) return true
        for ((u, edges) in graph.edges) for (edge in edges) {
            if (u in helpers && edge.label.terminal != Term("take")) return false
            if (edge.targetVertex in helpers && edge.label.terminal != Term("put")) return false
        }
        return helpers.none { it in starts }
    }

    fun propagate(ids: IntArray) {
        val work = ArrayDeque<Int>()
        val queued = HashSet<Int>()
        for ((bit, id) in ids.withIndex()) {
            low[id] = BitSet().apply { set(bit) }
            work.addLast(id)
        }
        while (work.isNotEmpty()) {
            val u = work.removeFirst()
            queued.remove(u)
            val added = low.getValue(u)
            for (v in next[u].orEmpty()) {
                val dest = low.getOrPut(v) { BitSet() }
                val old = dest.cardinality()
                dest.or(added)
                if (old != dest.cardinality() && queued.add(v)) work.addLast(v)
            }
        }
    }

    fun recordFree(emit: Emit) {
        // Outer S accepts after take, never between put and take.
        val live = HashSet<Int>()
        for (e in neutral) if (e.from in low && e.to in helpers) live.add(e.to)
        for (e in neutral) {
            if (e.from !in low && e.from !in live) continue
            if (e.to in helpers && next[e.to].isNullOrEmpty()) continue
            emit(e.from, e.label, e.to)
        }
    }

    private fun parser(graph: FieldGraph, starts: Set<Int>, transfer: Boolean): DeltaGll<Int, TerminalInputLabel> {
        val view = FieldGraph()
        view.vertices.addAll(graph.vertices)
        view.edges.putAll(graph.edges)
        starts.forEach(view::addStartVertex)
        val fields = writes.keys.mapTo(HashSet()) { it.label.substringAfter("--") }
        val rules = dyckBetaGrammar(DefaultTerminalFormat, calls.toList(), fields.toList(),
            PartialLabels(reset = true, transfer = transfer))
        return DeltaGll<Int, TerminalInputLabel>(rules.rsm).also { it.update(view) }
    }

    fun inside(graph: FieldGraph): DeltaGll<Int, TerminalInputLabel> {
        val bases = writes.keys.filter { it.label in reads }.mapTo(HashSet()) { it.base }
        return parser(graph, bases, false)
    }

    // Only B may occur inside a field. Its epsilon path is absent from
    // acceptedRows, which deliberately exposes non-diagonal answers only.
    fun blocks(inner: DeltaGll<Int, TerminalInputLabel>, visit: (Opening, List<Int>, Int, List<Int>) -> Unit) {
        val rows = inner.acceptedRows()
        for ((key, from) in writes) {
            val row = rows[key.base]
            for ((c, to) in reads[key.label].orEmpty()) {
                if (key.base == c || row?.contains(c) == true) visit(key, from, c, to)
            }
        }
    }

    fun extend(graph: FieldGraph, inner: DeltaGll<Int, TerminalInputLabel>) {
        // Freeze L until all first exits have been found. A source may
        // cross fields within L before it leaves L for the first time.
        val seeds = HashMap<Int, BitSet>()
        val masks = HashMap<Opening, BitSet>()
        blocks(inner) { key, from, _, to ->
            val mask = masks.getOrPut(key) {
                BitSet().apply { for (x in from) low[x]?.let(this::or) }
            }
            if (mask.isEmpty) return@blocks
            for (y in to) {
                val extra = mask.clone() as BitSet
                low[y]?.let(extra::andNot)
                if (!extra.isEmpty) seeds.getOrPut(y) { BitSet() }.or(extra)
            }
        }
        if (seeds.isEmpty()) return
        val outer = parser(graph, seeds.keys, true)
        outer.visit({ y, end ->
            low.getOrPut(end) { BitSet() }.or(seeds.getValue(y))
            false
        }, { _, _, _ -> })
    }

    fun recordFields(inner: DeltaGll<Int, TerminalInputLabel>, emit: Emit) {
        // Preserve every derivation, including fields that added no pair.
        val needed = HashMap<Int, MutableSet<Int>>()
        blocks(inner) { key, from, c, to ->
            if (from.any { it in low }) {
                for (x in from) if (x in low) emit(x, Term(key.label), key.base)
                for (y in to) emit(c, Term("cb--" + key.label.substringAfter("--")), y)
                needed.getOrPut(key.base) { HashSet() }.add(c)
            }
        }
        inner.visit({ b, c -> needed[b]?.contains(c) == true }, emit)
    }

    fun answers(ids: IntArray, targets: Set<Int>): QueryPaths {
        for (id in ids) low.remove(id)
        for (id in helpers) low.remove(id)
        low.keys.retainAll(targets)
        return QueryPaths.fromColumns(ids, low)
    }
}

internal fun firstFields(graph: FieldGraph, starts: Set<Int>, targets: Set<Int>): QuerySummary? {
    if (graph.javaClass != InputGraph::class.java) return null
    val original = Prefixes()
    if (!original.read(graph, starts)) return null
    val copies = NeutralCopies.create(graph, starts, true, graph.vertices)
    val input = copies?.graph ?: graph
    val prefixes = if (copies == null) original else Prefixes().also { check(it.read(input, starts)) }
    val ids = starts.toIntArray()
    prefixes.propagate(ids)
    val inner = prefixes.inside(input)
    prefixes.extend(input, inner)
    val support = witnessGraph(graph) { emit ->
        val lift = copies?.expandColumns(prefixes.low, emit) ?: emit
        prefixes.recordFree(lift)
        prefixes.recordFields(inner, lift)
    }
    return QuerySummary(prefixes.answers(ids, targets), support)
}
