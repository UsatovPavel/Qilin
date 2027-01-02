package org.cfl_idr_with_gll.refinement.fields

import org.ucfs.input.InputGraph
import org.ucfs.input.TerminalInputLabel

private typealias PrefixInput = InputGraph<Int, TerminalInputLabel>
private const val WORK_PER_BRACKET = 4L

private class Position {
    val next = ArrayList<Position>()
    val neutral = ArrayList<Position>()
    val reverse = ArrayList<Position>()
    var reachable = false
    var exits = false
}

private fun visit(seeds: List<Position>, backwards: Boolean = false) {
    val work = ArrayDeque<Position>()
    fun discover(p: Position) {
        if (if (backwards) p.exits else p.reachable) return
        if (backwards) p.exits = true else p.reachable = true
        work.addLast(p)
    }
    seeds.forEach(::discover)
    while (work.isNotEmpty()) {
        val p = work.removeFirst()
        (if (backwards) p.reverse else p.next).forEach(::discover)
    }
}

private class Field {
    val writes = ArrayList<Pair<Position, Position>>()
    val reads = ArrayList<Pair<Position, Position>>()
    var layer: Map<Position, Position>? = null

    // A matched block with a nested field has a first write reachable
    // by neutral steps, and a last read followed only by neutral steps.
    fun connect(toWrite: Set<Position>, fromRead: Set<Position>) {
        if (writes.isEmpty() || reads.isEmpty()) return
        val forward = writes.none { it.second in toWrite }
        if (forward || reads.none { it.first in fromRead }) {
            layer = copyLayer(forward)
        }
        val copy = layer
        if (copy == null) {
            // If nesting is possible or the whole layer exceeds its budget,
            // overapproximate every matching pair for this name by one hub.
            val hub = Position()
            for ((x, _) in writes) x.next.add(hub)
            for ((_, y) in reads) hub.next.add(y)
        } else {
            for ((x, p) in writes) copy[p]?.let(x.next::add)
            for ((q, y) in reads) copy[q]?.next?.add(y)
            visit(reads.mapNotNull { copy[it.first] }, backwards = true)
        }
    }

    private fun copyLayer(forward: Boolean): Map<Position, Position>? {
        var budget = WORK_PER_BRACKET * (writes.size.toLong() + reads.size)
        val copy = HashMap<Position, Position>()
        val work = ArrayDeque<Position>()
        fun at(v: Position) = copy.getOrPut(v) {
            work.addLast(v)
            Position()
        }
        if (forward) writes.forEach { at(it.second) } else reads.forEach { at(it.first) }
        while (work.isNotEmpty()) {
            val p = work.removeFirst()
            val edges = if (forward) p.neutral else p.reverse
            budget -= 1L + edges.size
            if (budget < 0) return null
            for (q in edges) {
                val a = at(if (forward) p else q)
                val b = at(if (forward) q else p)
                a.next.add(b)
                b.reverse.add(a)
            }
        }
        return copy
    }
}

private fun closure(seeds: List<Position>, backwards: Boolean): Set<Position> {
    val result = seeds.toHashSet()
    val work = ArrayDeque(result)
    while (work.isNotEmpty()) {
        val p = work.removeFirst()
        for (q in if (backwards) p.reverse else p.neutral) {
            if (result.add(q)) work.addLast(q)
        }
    }
    return result
}

/**
 * Necessary prefix condition for the first PARTIAL PAR input. A prefix of a
 * successful beta path consists of neutral steps, complete field blocks and
 * pending writes. A free read is impossible. Keep pending writes in the search
 * even if their own mate is later ruled out, so interior vertices stay visible.
 * Every common fixed point is contained in the original beta support.
 */
internal fun fieldPrefixes(input: PrefixInput, sources: Set<Int>): PrefixInput {
    if (input.javaClass != InputGraph::class.java || sources.isEmpty()) return input
    val pos = input.vertices.associateWith { Position() }
    val fields = HashMap<String, Field>()
    for ((u, edges) in input.edges) for (edge in edges) {
        val a = pos[u] ?: return input
        val b = pos[edge.targetVertex] ?: return input
        val label = edge.label.toString()
        when {
            label.startsWith("ob--") -> {
                fields.getOrPut(label) { Field() }.writes.add(a to b)
                a.next.add(b)
            }
            label.startsWith("cb--") -> { fields.getOrPut("o" + label.drop(1)) { Field() }.reads.add(a to b) }
            label == "put" || label == "take" || label == "pass" -> { a.next.add(b) }
            label == "normal" || label == "reset" || label.startsWith("op--") || label.startsWith("cp--") -> {
                a.next.add(b)
                a.neutral.add(b)
                b.reverse.add(a)
            }
            else -> { return input }
        }
    }
    if (fields.isEmpty()) return input
    val toWrite = closure(fields.values.flatMap { f -> f.writes.map { it.first } }, true)
    val fromRead = closure(fields.values.flatMap { f -> f.reads.map { it.second } }, false)
    fields.values.forEach { it.connect(toWrite, fromRead) }
    visit(sources.mapNotNull(pos::get))
    val out = PrefixInput()
    out.vertices.addAll(input.vertices)
    out.startVertices.addAll(input.startVertices)
    for ((u, edges) in input.edges) {
        if (edges.isEmpty()) continue
        val a = pos.getValue(u)
        if (!a.reachable) continue
        for (edge in edges) {
            val b = pos.getValue(edge.targetVertex)
            if (!b.reachable) continue
            val label = edge.label.toString()
            if (label.startsWith("ob--")) {
                val f = fields.getValue(label)
                if (f.reads.isEmpty() || f.layer?.let { it[b]?.exits != true } == true) continue
            } else if (label.startsWith("cb--")) {
                val f = fields.getValue("o" + label.drop(1))
                if (f.writes.isEmpty() || f.layer?.let { it[a]?.reachable != true } == true) continue
            }
            out.addEdge(u, edge.label, edge.targetVertex)
        }
    }
    return out
}
