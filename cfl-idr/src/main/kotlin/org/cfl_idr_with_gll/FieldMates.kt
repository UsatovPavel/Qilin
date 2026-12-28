package org.cfl_idr_with_gll

import org.cfl_idr_with_gll.terminal.DefaultTerminalFormat
import org.ucfs.input.InputGraph
import org.ucfs.input.TerminalInputLabel

private typealias FieldGraph = InputGraph<Int, TerminalInputLabel>

private class Block {
    var depth = 0
    var height = 0
}

private class Point {
    val after = ArrayList<Point>(1)
    val before = ArrayList<Point>(1)
    var next = 0
    var visited = false
    var assigned = false
    lateinit var block: Block
}

// Iterative Kosaraju. The second pass groups points in topological order.
// No transitive closure or enumeration of store/load combinations is needed.
private fun levels(graph: FieldGraph): Map<Int, Point> {
    val points = graph.vertices.associateWith { Point() }
    for ((id, edges) in graph.edges) {
        val p = points.getValue(id)
        for (edge in edges) {
            val q = points.getValue(edge.targetVertex)
            p.after.add(q)
            q.before.add(p)
        }
    }
    val stack = ArrayDeque<Point>()
    val order = ArrayList<Point>(points.size)
    for (start in points.values) {
        if (start.visited) continue
        start.visited = true
        stack.addLast(start)
        while (stack.isNotEmpty()) {
            val p = stack.last()
            if (p.next == p.after.size) {
                order.add(stack.removeLast())
            } else {
                val q = p.after[p.next++]
                if (!q.visited) {
                    q.visited = true
                    stack.addLast(q)
                }
            }
        }
    }
    val sorted = ArrayList<Point>(points.size)
    for (start in order.asReversed()) {
        if (start.assigned) continue
        val block = Block()
        start.assigned = true
        start.block = block
        stack.addLast(start)
        while (stack.isNotEmpty()) {
            val p = stack.removeLast()
            sorted.add(p)
            for (q in p.before) {
                if (!q.assigned) {
                    q.assigned = true
                    q.block = block
                    stack.addLast(q)
                } else if (q.block !== block) {
                    block.depth = maxOf(block.depth, q.block.depth + 1)
                }
            }
        }
    }
    for (p in sorted.asReversed()) for (q in p.before) {
        if (q.block !== p.block) q.block.height = maxOf(q.block.height, p.block.height + 1)
    }
    return points
}

private class Mates {
    val opens = HashSet<Block>()
    val closes = HashSet<Block>()
    var minOpenDepth = Int.MAX_VALUE
    var maxOpenHeight = -1
    var maxCloseDepth = -1
    var minCloseHeight = Int.MAX_VALUE

    fun add(open: Boolean, b: Block) {
        if (open) {
            opens.add(b)
            minOpenDepth = minOf(minOpenDepth, b.depth)
            maxOpenHeight = maxOf(maxOpenHeight, b.height)
        } else {
            closes.add(b)
            maxCloseDepth = maxOf(maxCloseDepth, b.depth)
            minCloseHeight = minOf(minCloseHeight, b.height)
        }
    }

    // A nonempty path across blocks must strictly increase depth and
    // decrease height. Keep a possible local match, even for an empty path.
    fun possible(open: Boolean, b: Block): Boolean = if (open) {
        b in closes || (b.depth < maxCloseDepth && b.height > minCloseHeight)
    } else {
        b in opens || (b.depth > minOpenDepth && b.height < maxOpenHeight)
    }
}

/** Mutates only the private, materialized first beta input. */
internal fun pruneFieldMates(graph: FieldGraph): Int {
    if (graph.javaClass != InputGraph::class.java) return 0
    val points = levels(graph)
    val byField = HashMap<String, Mates>()
    for ((u, edges) in graph.edges) for (edge in edges) {
        val label = edge.label.toString()
        val open = label.startsWith("ob--")
        if (!open && !label.startsWith("cb--")) continue
        val block = points.getValue(if (open) edge.targetVertex else u).block
        byField.getOrPut(DefaultTerminalFormat.extractId(label)) { Mates() }.add(open, block)
    }
    var removed = 0
    for ((u, edges) in graph.edges) {
        val count = edges.size
        edges.removeAll { edge ->
            val label = edge.label.toString()
            val open = label.startsWith("ob--")
            if (!open && !label.startsWith("cb--")) return@removeAll false
            val block = points.getValue(if (open) edge.targetVertex else u).block
            !byField.getValue(DefaultTerminalFormat.extractId(label)).possible(open, block)
        }
        removed += count - edges.size
    }
    return removed
}
