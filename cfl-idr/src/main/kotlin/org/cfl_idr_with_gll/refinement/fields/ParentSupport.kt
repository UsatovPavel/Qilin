package org.cfl_idr_with_gll.refinement.fields

import org.cfl_idr_with_gll.grammar.isTransfer
import org.cfl_idr_with_gll.models.SppfEdge
import org.ucfs.input.InputGraph
import org.ucfs.input.TerminalInputLabel
import org.ucfs.rsm.symbol.ITerminal
import java.util.BitSet

internal typealias ParentGraph = InputGraph<Int, TerminalInputLabel>
private typealias Arc = SppfEdge<Int>
private typealias EmitEdge = (Int, ITerminal, Int) -> Unit
private const val BLOCK_LIMIT = 200_000

// Certified before alpha. After deletion these are only possible field matches.
// No old reachability rows, path objects or graph are kept.
internal class FieldBounds(
    val openings: Map<String, Map<Int, BitSet>>,
    val closings: Map<String, Map<Int, Int>>,
    val bits: Int
)

private class Step(val first: Arc, val last: Arc? = null, val bit: Int = -1) {
    val end get() = last?.to ?: first.to
}

// A bit identifies one (field, read base). Never join the left half of a
// parent ending at q with a suffix to some other read base.
private class Marks {
    val rows = HashMap<Int, BitSet>()
    private val todo = ArrayDeque<Int>()
    private val queued = HashSet<Int>()

    fun seed(u: Int, bit: Int) {
        val row = rows.getOrPut(u) { BitSet() }
        if (!row[bit]) {
            row.set(bit)
            if (queued.add(u)) todo.addLast(u)
        }
    }

    fun add(u: Int, bits: BitSet) {
        val row = rows.getOrPut(u) { BitSet() }
        val count = row.cardinality()
        row.or(bits)
        if (row.cardinality() > count && queued.add(u)) todo.addLast(u)
    }

    fun drain(visit: (Int, BitSet) -> Unit) {
        while (todo.isNotEmpty()) {
            val u = todo.removeFirst()
            queued.remove(u)
            visit(u, rows.getValue(u))
        }
    }
}

internal class ParentSupport {
    private val steps = HashMap<Int, MutableList<Step>>()
    private val previous = HashMap<Int, MutableList<Int>>()
    private val suffix = Marks()

    private fun link(step: Step) {
        val u = step.first.from
        steps.getOrPut(u) { ArrayList() }.add(step)
        previous.getOrPut(step.end) { ArrayList() }.add(u)
        suffix.rows[step.end]?.let { suffix.add(u, it) }
    }

    // Only physical brackets still present in alpha can form a candidate.
    private fun candidates(graph: ParentGraph, upper: FieldBounds): List<Step>? {
        val reads = HashMap<Int, MutableList<Arc>>()
        val writes = ArrayList<Arc>()
        for ((u, edges) in graph.edges) for (edge in edges) {
            val v = edge.targetVertex
            val label = edge.label.toString()
            val arc = Arc(u, edge.label.terminal, v)
            when {
                label.startsWith("ob--") -> { writes.add(arc) }
                label.startsWith("cb--") -> {
                    val bit = upper.closings[label.substringAfter("--")]?.get(u) ?: return null
                    reads.getOrPut(bit) { ArrayList() }.add(arc)
                    suffix.seed(u, bit)
                }
                !isTransfer(label) -> { link(Step(arc)) }
            }
        }
        val blocks = ArrayList<Step>()
        for (arc in writes) {
            val field = arc.label.toString().substringAfter("--")
            val possible = upper.openings[field]?.get(arc.to) ?: return null
            var i = possible.nextSetBit(0)
            while (i >= 0) {
                for (close in reads[i].orEmpty()) {
                    if (blocks.size >= BLOCK_LIMIT) return null
                    blocks.add(Step(arc, close, i))
                }
                i = possible.nextSetBit(i + 1)
            }
        }
        return blocks
    }

    // Rebuild finite proofs from neutral paths. A newly admitted block is a
    // balanced step. No transfer enters a field middle. Stop only at closure.
    fun certify(graph: ParentGraph, upper: FieldBounds, levels: Int): Boolean {
        var pending = candidates(graph, upper) ?: return false
        for (level in 0..levels) {
            suffix.drain { v, bits -> for (u in previous[v].orEmpty()) suffix.add(u, bits) }
            val (proved, unknown) = pending.partition { suffix.rows[it.first.to]?.get(it.bit) == true }
            if (proved.isEmpty()) return true
            if (level == levels) return false
            for (step in proved) link(step)
            pending = unknown
        }
        return false
    }

    fun addOuterLinks(next: MutableMap<Int, MutableList<Int>>) {
        for ((u, edges) in steps) for (step in edges) {
            if (step.last != null) next.getOrPut(u) { ArrayList() }.add(step.end)
        }
    }

    // Every reachable outer block is a witness. For an inner step require
    // both a reachable parent prefix and a balanced suffix to that same exit.
    fun record(reached: Set<Int>, emit: EmitEdge) {
        val parents = Marks()
        fun accept(step: Step) {
            val open = step.first
            emit(open.from, open.label, open.to)
            val close = step.last ?: return
            emit(close.from, close.label, close.to)
            parents.seed(open.to, step.bit)
        }
        for ((u, edges) in steps) if (u in reached) {
            for (step in edges) if (step.last != null) accept(step)
        }
        parents.drain { u, bits ->
            for (step in steps[u].orEmpty()) {
                val ends = suffix.rows[step.end] ?: continue
                if (!bits.intersects(ends)) continue
                val shared = bits.clone() as BitSet
                shared.and(ends)
                parents.add(step.end, shared)
                accept(step)
            }
        }
    }
}
