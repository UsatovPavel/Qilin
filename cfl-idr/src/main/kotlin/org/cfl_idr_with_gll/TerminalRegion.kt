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
    var emitted = false
    var seenFrom: Position? = null
    var seeds: MutableList<Position>? = null
}

private class Step(val label: ITerminal, val end: Position)

// In PARTIAL alpha an unmatched open at the end is harmless, but a close
// might mismatch an earlier open. Beta checks only field balance.
private fun free(label: ITerminal, alpha: Boolean): Boolean {
    val s = (label as? Term<*>)?.value as? String ?: return false
    return s == "normal" || s.startsWith("op--") || (!alpha && s.startsWith("cp--"))
}

private class TerminalRegion(val input: RegionGraph, val alpha: Boolean) {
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
            p.predecessors = null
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

    // Traverse per source, marking all its GLL ends before visiting any
    // successor. Edge support is a union even when several sources meet.
    fun restore(pair: (Int, Int) -> Unit, emit: (Int, ITerminal, Int) -> Unit) {
        for (start in input.startVertices) {
            val s = positions.getValue(start)
            s.seenFrom = s
            if (s.outgoing != null) queue.addLast(s)
            for (p in s.seeds.orEmpty()) {
                p.seenFrom = s
                if (p.outgoing != null) queue.addLast(p)
            }
            s.seeds = null
            while (queue.isNotEmpty()) {
                val p = queue.removeFirst()
                for (step in p.outgoing.orEmpty()) {
                    val q = step.end
                    if (!p.emitted) emit(p.id, step.label, q.id)
                    if (q.seenFrom === s) continue
                    q.seenFrom = s
                    pair(start, q.id)
                    if (q.outgoing != null) queue.addLast(q)
                }
                p.emitted = true
            }
        }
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
