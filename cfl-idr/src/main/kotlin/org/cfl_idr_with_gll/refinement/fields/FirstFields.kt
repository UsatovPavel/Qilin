package org.cfl_idr_with_gll.refinement.fields

import org.cfl_idr_with_gll.CallBoundary
import org.cfl_idr_with_gll.QueryPhase
import org.cfl_idr_with_gll.QuerySummary
import org.cfl_idr_with_gll.models.SppfEdge
import org.cfl_idr_with_gll.refinement.QueryPaths
import org.cfl_idr_with_gll.refinement.witnessGraph
import org.ucfs.input.InputGraph
import org.ucfs.input.TerminalInputLabel
import org.ucfs.rsm.symbol.Term
import java.util.BitSet

private typealias FieldGraph = InputGraph<Int, TerminalInputLabel>
private typealias FieldEdge = SppfEdge<Int>
private data class Opening(val label: String, val base: Int)

// A first field write is preceded only by neutral steps and complete
// transfers. Inside a put/take pair we may propagate, but never accept.
private class Prefixes {
    private val next = HashMap<Int, MutableList<Int>>()
    private val helpers = HashSet<Int>()
    private val neutral = ArrayList<FieldEdge>()
    val writes = HashMap<Opening, MutableList<Int>>()
    val low = HashMap<Int, BitSet>()

    fun read(graph: FieldGraph, starts: Set<Int>): Boolean {
        for ((u, edges) in graph.edges) for (edge in edges) {
            val v = edge.targetVertex
            if (v in starts) return false
            val term = edge.label.terminal
            val label = (term as? Term<*>)?.value as? String ?: return false
            when {
                label.startsWith("ob--") -> { writes.getOrPut(Opening(label, v)) { ArrayList() }.add(u) }
                label.startsWith("cb--") -> { Unit }
                else -> {
                    when (label) {
                        "put" -> helpers.add(v)
                        "take" -> helpers.add(u)
                        "pass", "normal", "reset" -> Unit
                        else -> if (!label.startsWith("op--") && !label.startsWith("cp--")) return false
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

    fun propagate(ids: IntArray, parents: ParentSupport? = null) {
        parents?.addOuterLinks(next)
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

    fun recordFree(emit: (Int, org.ucfs.rsm.symbol.ITerminal, Int) -> Unit) {
        for (e in neutral) {
            if (e.from !in low) continue
            if (e.to in helpers && next[e.to].isNullOrEmpty()) continue
            emit(e.from, e.label, e.to)
        }
    }

    fun collect(graph: FieldGraph): Map<Int, BitSet> {
        val groups = HashMap<BitSet, Int>()
        var candidate = -1
        for ((key, from) in writes) {
            val bits = BitSet()
            for (x in from) low[x]?.let(bits::or)
            if (bits.isEmpty) continue
            val start = groups.getOrPut(bits) {
                while (candidate in graph.vertices) candidate--
                graph.addVertex(candidate)
                candidate--
            }
            graph.addEdge(start, TerminalInputLabel(Term(key.label)), key.base)
        }
        return groups.entries.associate { it.value to it.key }
    }

    fun answers(
        ids: IntArray,
        targets: Set<Int>,
        seeds: Map<Int, BitSet> = emptyMap(),
        paths: Iterable<org.cfl_idr_with_gll.models.Path<Int>> = emptyList()
    ): QueryPaths {
        // Freeze the groups before adding any paths through fields. A path
        // through a field is not a free prefix for another first write.
        for (id in ids) low.remove(id)
        for (id in helpers) low.remove(id)
        low.keys.retainAll(targets)
        for ((source, end) in paths) {
            val bits = seeds.getValue(source)
            if (!bits.isEmpty) low.getOrPut(end) { BitSet() }.or(bits)
        }
        return QueryPaths.fromColumns(ids, low)
    }
}

// GLL must still visit every original continuation, including nested
// writes. Only the initial edges out of private group starts are new.
internal fun firstFields(graph: FieldGraph, starts: Set<Int>, targets: Set<Int>): QuerySummary? {
    if (graph.javaClass != InputGraph::class.java) return null
    val prefixes = Prefixes()
    if (!prefixes.read(graph, starts)) return null
    val ids = starts.toIntArray()
    prefixes.propagate(ids)
    val grouped = FieldGraph()
    grouped.vertices.addAll(graph.vertices)
    grouped.edges.putAll(graph.edges)
    val seeds = prefixes.collect(grouped)
    val result = QueryPhase(seeds.keys, targets, false, CallBoundary.PARTIAL, null).parsePlain(grouped)
    val support = witnessGraph(graph) { emit ->
        prefixes.recordFree(emit)
        for ((u, edges) in result.graph.edges) for (e in edges) {
            val v = e.targetVertex
            if (u !in seeds) {
                emit(u, e.label.terminal, v)
            } else {
                // A matched suffix can be prefixed by every free path to
                // this opening, even if its endpoint was not queried.
                val key = Opening(e.label.toString(), v)
                for (x in prefixes.writes.getValue(key)) if (x in prefixes.low) emit(x, e.label.terminal, v)
            }
        }
    }
    return QuerySummary(prefixes.answers(ids, targets, seeds, result.paths), support)
}

// Only for the first physical beta on a subgraph of the certified input.
// Every complete block is now an outer step. Never expose a shortcut in
// the support passed back to alpha, or accept a half-completed transfer.
internal fun firstParentBeta(
    graph: FieldGraph, sources: Set<Int>, targets: Set<Int>, upper: FieldBounds
): QuerySummary? {
    if (graph.javaClass != InputGraph::class.java) return null
    val width = sources.size + 2L * upper.bits
    if (width > MAX_MASK_BITS / graph.vertices.size.coerceAtLeast(1)) return null
    val prefixes = Prefixes()
    if (!prefixes.read(graph, sources)) return null
    val parents = ParentSupport()
    if (!parents.certify(graph, upper, PROPOSALS)) return null
    val ids = sources.filter { it in graph.vertices }.toIntArray()
    prefixes.propagate(ids, parents)
    val support = witnessGraph(graph) { emit ->
        prefixes.recordFree(emit)
        parents.record(prefixes.low.keys, emit)
    }
    val paths = prefixes.answers(ids, targets)
    return QuerySummary(paths, support)
}
