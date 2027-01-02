package org.cfl_idr_with_gll.refinement

import org.cfl_idr_with_gll.models.Path
import org.cfl_idr_with_gll.refineInterior
import org.ucfs.input.InputGraph
import org.ucfs.input.TerminalInputLabel
import org.ucfs.rsm.symbol.Term
import java.util.BitSet
import java.util.Collections

private typealias OuterGraph = InputGraph<Int, TerminalInputLabel>
private typealias Masks = MutableMap<Int, BitSet>

// Keep the destination of every close and every transfer, including both
// halves of put/take. No suffix outside this ancestor set can return to it.
internal fun outerCore(graph: OuterGraph, sources: Set<Int>): Set<Int>? {
    if (graph.javaClass != InputGraph::class.java) return null
    val core = HashSet(sources)
    val back = HashMap<Int, MutableList<Int>>()
    for ((u, edges) in graph.edges) {
        if (u !in graph.vertices) return null
        for (edge in edges) {
            val v = edge.targetVertex
            if (v in sources || v !in graph.vertices) return null
            val label = (edge.label.terminal as? Term<*>)?.value as? String ?: return null
            when {
                label.startsWith("cp--") || label.startsWith("cb--") ||
                    label == "put" || label == "take" || label == "pass" -> core.add(v)
                label.startsWith("op--") || label.startsWith("ob--") ||
                    label == "reset" || label == "normal" -> Unit
                else -> return null
            }
            back.getOrPut(v) { ArrayList() }.add(u)
        }
    }
    val todo = ArrayDeque(core)
    while (todo.isNotEmpty()) {
        for (parent in back[todo.removeLast()].orEmpty()) {
            if (core.add(parent)) todo.addLast(parent)
        }
    }
    return core
}

internal class OuterPlan(graph: OuterGraph, core: Set<Int>) {
    val inner = OuterGraph()
    val suffix = OuterGraph()

    init {
        inner.vertices.addAll(core)
        for ((u, edges) in graph.edges) for (edge in edges) {
            val v = edge.targetVertex
            if (v in core) {
                inner.addEdge(u, edge.label, v)
            } else if (!edge.label.toString().startsWith("ob--")) {
                // A field write without any later read cannot survive beta.
                suffix.addEdge(u, edge.label, v)
            }
        }
    }

    fun solve(sources: Set<Int>, targets: Set<Int>): Set<Path<Int>> =
        refineInterior(inner, sources) { _, alpha, beta ->
            recover(sources, alpha, beta).answers(targets)
        }

    fun recover(sources: Set<Int>, alpha: QueryPaths, beta: QueryPaths): OuterColumns {
        val index = sources.withIndex().associate { it.value to it.index }
        val left = alpha.sourceMasks(index)
        val right = beta.sourceMasks(index)
        // These empty prefixes seed only outward propagation. The client
        // never gets a trivial pair, including when a start is a target.
        for ((obj, bit) in index) {
            val self = BitSet().apply { set(bit) }
            left[obj] = self
            right[obj] = self
        }
        propagate(left, right)
        return OuterColumns(index, left, right)
    }

    // Each grammar has its own witnesses. Different sources can meet later,
    // so intersect only at query targets, never on a boundary edge.
    private fun propagate(left: Masks, right: Masks) {
        val work = ArrayDeque<Int>()
        val queued = HashSet<Int>()
        for (u in suffix.edges.keys) if (u in inner.vertices) work.addLast(u)
        while (work.isNotEmpty()) {
            val u = work.removeFirst()
            queued.remove(u)
            val a = left[u] ?: continue
            val b = right[u] ?: continue
            for (edge in suffix.edges[u].orEmpty()) {
                val v = edge.targetVertex
                val changedA = merge(left, v, a)
                val changedB = merge(right, v, b)
                if ((changedA || changedB) && queued.add(v)) work.addLast(v)
            }
        }
    }

    private fun merge(columns: Masks, end: Int, added: BitSet): Boolean {
        val current = columns[end]
        if (current == null) {
            columns[end] = added.clone() as BitSet
            return true
        }
        val before = current.cardinality()
        current.or(added)
        return current.cardinality() != before
    }
}

internal class OuterColumns(
    private val index: Map<Int, Int>,
    val left: Map<Int, BitSet>,
    val right: Map<Int, BitSet>
) {
    fun answers(targets: Set<Int>): OuterPaths {
        val ids = IntArray(index.size)
        for ((source, bit) in index) ids[bit] = source
        val result = HashMap<Int, Set<Int>>()
        var size = 0L
        for (end in targets) {
            if (end in index) continue
            val a = left[end] ?: continue
            val b = right[end] ?: continue
            val common = a.clone() as BitSet
            common.and(b)
            if (!common.isEmpty) {
                result[end] = SourceSet(common, ids, index)
                size += common.cardinality()
            }
        }
        return OuterPaths(Collections.unmodifiableMap(result), size.coerceAtMost(Int.MAX_VALUE.toLong()).toInt())
    }
}

private class SourceSet(
    private val bits: BitSet,
    private val ids: IntArray,
    private val index: Map<Int, Int>
) : AbstractSet<Int>() {
    override val size = bits.cardinality()
    override fun contains(element: Int) = index[element]?.let { bits[it] } == true
    override fun iterator() = iterator {
        var i = bits.nextSetBit(0)
        while (i >= 0) {
            yield(ids[i])
            i = bits.nextSetBit(i + 1)
        }
    }
}

internal class OuterPaths(
    val columns: Map<Int, Set<Int>>,
    override val size: Int
) : AbstractSet<Path<Int>>() {
    override fun iterator() = iterator {
        for ((end, sources) in columns) for (source in sources) yield(Path(source, end))
    }

    override fun contains(element: Path<Int>): Boolean {
        val path: Path<*> = element
        val end = path.target as? Int ?: return false
        val source = path.source as? Int ?: return false
        return columns[end]?.contains(source) == true
    }
}
