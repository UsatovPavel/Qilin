package org.cfl_idr_with_gll

import org.ucfs.input.InputGraph
import org.ucfs.input.TerminalInputLabel
import org.ucfs.rsm.symbol.ITerminal
import org.ucfs.rsm.symbol.Term

private typealias RegionGraph = InputGraph<Int, TerminalInputLabel>

private class Position(val id: Int) {
    var required = false
    var predecessors: MutableList<Position>? = null
    var outgoing: MutableList<Step>? = null
    var entered = false
    var next = -1
    var group: RegionComponent? = null
    var known = 0L
    var seeds: MutableList<Position>? = null

    fun include(bit: Long) {
        val component = checkNotNull(group)
        component.mask = component.mask or bit
        known = known or bit
    }
}

private class RegionComponent {
    val members = ArrayList<Position>(1)
    var mask = 0L
    var emitted = false
}

private class Step(val label: ITerminal, val end: Position)

// In PARTIAL alpha an unmatched open at the end is harmless, but a close
// might mismatch an earlier open. Beta checks only field balance.
private fun free(label: ITerminal, alpha: Boolean): Boolean {
    val s = (label as? Term<*>)?.value as? String ?: return false
    return s == "normal" || s.startsWith("op--") || (!alpha && s.startsWith("cp--"))
}

internal class TerminalRegion(val input: RegionGraph, val alpha: Boolean) {
    val core = RegionGraph()
    private val positions = HashMap<Int, Position>()
    private val queue = ArrayDeque<Position>()

    private fun mark(p: Position) {
        if (!p.required) {
            p.required = true
            queue.addLast(p)
        }
    }

    // Mark starts of mandatory steps and everything that can reach them.
    // Once a path takes a deferred edge it cannot return to a mandatory one.
    fun split(): Boolean {
        for (v in input.vertices) positions[v] = Position(v)
        for ((u, edges) in input.edges) {
            val p = positions.getValue(u)
            for (edge in edges) {
                if (edge.targetVertex in input.startVertices) return false
                if (free(edge.label.terminal, alpha)) {
                    val q = positions.getValue(edge.targetVertex)
                    (q.predecessors ?: ArrayList<Position>(1).also { q.predecessors = it }).add(p)
                } else {
                    mark(p)
                }
            }
        }
        while (queue.isNotEmpty()) for (p in queue.removeFirst().predecessors.orEmpty()) mark(p)
        var deferred = false
        for ((u, edges) in input.edges) {
            val p = positions.getValue(u)
            // The reverse list contains exactly the free incoming edges.
            // These are all deferred iff their destination is unmarked.
            if (p.required) p.predecessors = null
            for (edge in edges) {
                val q = positions.getValue(edge.targetVertex)
                if (q.required || !free(edge.label.terminal, alpha)) {
                    core.addVertex(u)
                    core.addVertex(q.id)
                    core.addEdge(u, edge.label, q.id)
                } else {
                    deferred = true
                    q.entered = true
                    (p.outgoing ?: ArrayList<Step>(1).also { p.outgoing = it }).add(Step(edge.label.terminal, q))
                }
            }
        }
        for (s in input.startVertices) if (s in core.vertices) core.addStartVertex(s)
        return deferred
    }

    fun seed(start: Int, end: Int) {
        val p = positions.getValue(end)
        if (!p.entered && p.outgoing == null) return
        val s = positions.getValue(start)
        (s.seeds ?: ArrayList<Position>().also { s.seeds = it }).add(p)
    }

    // Reverse finish order followed by a walk of the reverse edges yields
    // the components in topological order, without recursion on long chains.
    private fun components(): List<RegionComponent> {
        val finished = ArrayList<Position>()
        for (root in positions.values) {
            if (root.next >= 0 || (root.outgoing == null && !root.entered)) continue
            root.next = 0
            queue.addLast(root)
            while (queue.isNotEmpty()) {
                val p = queue.last()
                val steps = p.outgoing.orEmpty()
                if (p.next == steps.size) {
                    finished.add(queue.removeLast())
                } else {
                    val q = steps[p.next++].end
                    if (q.next < 0) {
                        q.next = 0
                        queue.addLast(q)
                    }
                }
            }
        }
        val ordered = ArrayList<RegionComponent>()
        for (root in finished.asReversed()) {
            if (root.group != null) continue
            val group = RegionComponent()
            ordered.add(group)
            root.group = group
            queue.addLast(root)
            while (queue.isNotEmpty()) {
                val p = queue.removeLast()
                group.members.add(p)
                for (q in p.predecessors.orEmpty()) {
                    if (q.group == null) {
                        q.group = group
                        queue.addLast(q)
                    }
                }
                p.predecessors = null
            }
        }
        return ordered
    }

    // One bit per source, even when the same object enters at many ends.
    // The mask for a component is complete when we visit it. Suppress only
    // pairs already reported at this particular position by GLL.
    fun restore(pair: (Int, Int) -> Unit, emit: (Int, ITerminal, Int) -> Unit): Int {
        val ordered = components()
        val sources = input.startVertices.toIntArray()
        var passes = 0
        for (offset in sources.indices step Long.SIZE_BITS) {
            passes++
            for (i in offset until minOf(offset + Long.SIZE_BITS, sources.size)) {
                val s = positions.getValue(sources[i])
                val bit = 1L shl (i - offset)
                if (s.outgoing != null) s.include(bit)
                for (p in s.seeds.orEmpty()) p.include(bit)
                s.seeds = null
            }
            for (group in ordered) {
                val mask = group.mask
                if (mask == 0L) continue
                for (p in group.members) {
                    var added = mask and p.known.inv()
                    p.known = 0L
                    while (added != 0L) {
                        pair(sources[offset + added.countTrailingZeroBits()], p.id)
                        added = added and (added - 1)
                    }
                    for (step in p.outgoing.orEmpty()) {
                        val dest = checkNotNull(step.end.group)
                        if (dest !== group) dest.mask = dest.mask or mask
                        if (!group.emitted) emit(p.id, step.label, step.end.id)
                    }
                }
                group.emitted = true
                group.mask = 0L
            }
        }
        return passes
    }
}

internal fun QueryParser.terminalRegion(alpha: Boolean): QueryParser = QueryParser { graph, pair, emit ->
    val region = TerminalRegion(graph, alpha)
    if (graph.javaClass != InputGraph::class.java || !region.split()) {
        parse(graph, pair, emit)
    } else {
        if (region.core.startVertices.isNotEmpty()) {
            parse(region.core, { from, to ->
                pair(from, to)
                region.seed(from, to)
            }, emit)
        }
        region.restore(pair, emit)
    }
}
