package org.cfl_idr_with_gll

import org.cfl_idr_with_gll.models.Path
import org.ucfs.input.Edge
import org.ucfs.input.InputGraph
import org.ucfs.input.TerminalInputLabel
import org.ucfs.rsm.symbol.ITerminal

private typealias Graph = InputGraph<Int, TerminalInputLabel>
private typealias Arc = Edge<Int, TerminalInputLabel>

/** One bit per deletion. A and B denote the two possible field parities before the edge. */
private class Columns {
    var leftA = 0L
    var rightA = 0L
    var leftB = 0L
    var rightB = 0L

    fun include(other: Columns) {
        leftA = leftA or other.leftA
        rightA = rightA or other.rightA
        leftB = leftB or other.leftB
        rightB = rightB or other.rightB
    }

    fun affected() = (leftA and rightA) != 0L || (leftB and rightB) != 0L
}

private fun Arc.field(): Boolean {
    val label = this.label.toString()
    return label.startsWith("ob--") || label.startsWith("cb--")
}

/** Walk only to the nearest field boundaries. Propagate newly arriving bits even on cycles. */
private class Frontier {
    private val pending = LinkedHashMap<Int, Long>()
    private val reached = HashMap<Int, Long>()

    fun add(vertex: Int, mask: Long) {
        val known = reached[vertex] ?: 0L
        val delta = mask and known.inv()
        if (delta == 0L) return
        reached[vertex] = known or delta
        pending[vertex] = (pending[vertex] ?: 0L) or delta
    }

    fun visit(edges: Map<Int, List<Arc>>, boundary: (Int, Long) -> Unit) {
        while (pending.isNotEmpty()) {
            val (vertex, bits) = pending.entries.first()
            pending.remove(vertex)
            for (arc in edges[vertex].orEmpty()) {
                if (arc.field()) boundary(arc.targetVertex, bits) else add(arc.targetVertex, bits)
            }
        }
    }
}

internal fun canTrackOwners(graph: Graph, starts: Set<Int>): Boolean =
    graph.edges.values.none { row ->
        row.any { edge ->
            val s = edge.label.toString()
            edge.targetVertex in starts || !(s == "normal" || s == "reset" ||
                s.startsWith("op--") || s.startsWith("cp--") || edge.field())
        }
    }

private data class Removed(val from: Int, val arc: Arc)

/** The old support is a set. Decline growth, virtual inputs and changes wider than a mask. */
private fun deletions(old: Map<Int, List<Arc>>, current: Graph): List<Removed>? {
    if (!old.keys.containsAll(current.edges.keys)) return null
    val removed = ArrayList<Removed>()
    for ((from, before) in old) {
        val after = current.edges[from].orEmpty()
        if (before == after) continue
        val remaining = before.toHashSet()
        for (arc in after) if (!remaining.remove(arc)) return null
        if (remaining.size > Long.SIZE_BITS - removed.size) return null
        for (arc in remaining) removed.add(Removed(from, arc))
    }
    return removed
}

// Every even prefix of a PARTIAL alpha path is accepted. An odd prefix lies between two
// field edges. Take the even columns just outside them, allowing zero intervening steps.
private fun boundaries(old: Map<Int, List<Arc>>, removed: List<Removed>): Map<Int, Columns> {
    val columns = HashMap<Int, Columns>()
    fun at(v: Int) = columns.getOrPut(v) { Columns() }
    val left = Frontier()
    val right = Frontier()
    var fields = 0L
    for ((i, deletion) in removed.withIndex()) {
        val bit = 1L shl i
        val from = deletion.from
        val to = deletion.arc.targetVertex
        at(from).leftA = at(from).leftA or bit
        if (deletion.arc.field()) {
            fields = fields or bit
            at(to).rightB = at(to).rightB or bit
        } else {
            at(to).rightA = at(to).rightA or bit
        }
        left.add(from, bit)
        right.add(to, bit)
    }
    val back = HashMap<Int, MutableList<Arc>>()
    for ((from, row) in old) for (edge in row) {
        back.getOrPut(edge.targetVertex) { ArrayList() }.add(Edge(edge.label, from))
    }
    left.visit(back) { v, bits -> at(v).leftB = at(v).leftB or bits }
    right.visit(old) { v, bits ->
        at(v).rightA = at(v).rightA or (bits and fields)
        at(v).rightB = at(v).rightB or (bits and fields.inv())
    }
    return columns
}

private fun MutableSet<Int>.includeGroups(groups: Map<Int, List<Int>>) {
    for ((key, others) in groups) if (key in this || others.any { it in this }) {
        add(key)
        addAll(others)
    }
}

internal class AlphaOwners(
    private val starts: Set<Int>,
    private val parsed: Graph,
    private val copies: NeutralCopies?,
    private val groups: Map<Int, List<Int>>,
    support: Graph,
    val paths: QueryPaths
) {
    // Snapshot the edges because the returned phase graph is mutable.
    private val old = support.edges.mapValues { it.value.toList() }

    fun affected(
        graph: Graph,
        sources: Set<Int>,
        targets: Set<Int>,
        nextGroups: Map<Int, List<Int>>
    ): Set<Int>? {
        if (starts != sources || graph.javaClass != InputGraph::class.java) return null
        val drop = deletions(old, graph) ?: return null
        if (drop.isEmpty()) return null
        val columns = boundaries(old, drop)
        val universal = Columns()
        for ((v, mask) in columns) if (v !in targets && v !in starts) universal.include(mask)
        val dirty = HashSet<Int>()
        for (source in starts) {
            val hits = Columns()
            hits.include(universal)
            for ((v, mask) in columns) {
                if (source == v || (v in targets && Path(source, v) in paths)) hits.include(mask)
                if (hits.affected()) {
                    dirty.add(source)
                    break
                }
            }
        }
        do {
            val before = dirty.size
            dirty.includeGroups(groups)
            dirty.includeGroups(nextGroups)
        } while (dirty.size != before)
        return dirty.takeIf { it.size < starts.size }
    }

    /** Replay the old forest before the parser sees deletions. The ordinary update
     * still invalidates shared internal calls when parsing the changed roots. */
    fun replay(parser: QueryParser, dirty: Set<Int>, record: (Int, ITerminal, Int) -> Unit) {
        parsed.startVertices.removeAll(dirty)
        val emit: (Int, ITerminal, Int) -> Unit = { from, label, to ->
            record(from, label, to)
            for (other in groups[from].orEmpty()) record(other, label, to)
        }
        if (copies == null) {
            parser.parse(parsed, { _, _ -> }, emit)
        } else {
            // expand still visits unrequested ends for neutral extensions.
            copies.expand(parser, emptySet(), QueryPaths.Builder(), emit)
        }
    }
}
