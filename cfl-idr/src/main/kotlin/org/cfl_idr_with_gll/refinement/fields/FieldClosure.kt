package org.cfl_idr_with_gll.refinement.fields

import org.cfl_idr_with_gll.grammar.isTransfer
import org.ucfs.input.InputGraph
import org.ucfs.input.TerminalInputLabel
import org.ucfs.rsm.symbol.Term
import java.util.BitSet

private typealias Interior = InputGraph<Int, TerminalInputLabel>
internal const val PROPOSALS = 3
internal const val MAX_MASK_BITS = 1_000_000_000L

private class Middle {
    val previous = ArrayList<Middle>()
    val reads = BitSet()
    var size = 0
    var pending = false
}

private class OpeningSite(val start: Middle) {
    val writers = ArrayList<Middle>()
    var matches = BitSet()
}

private class FieldSites {
    val opens = HashMap<Int, OpeningSite>()
    val closes = HashMap<Int, Int>()
    val allowed = BitSet()
}

// Reachability here only proposes deletions. Synthetic links never enter GLL.
private class Middles {
    private val nodes = HashMap<Int, Middle>()
    private val fields = HashMap<String, FieldSites>()
    private val exits = ArrayList<Middle>()
    private val work = ArrayDeque<Middle>()
    private val accepted = BitSet()

    private fun at(id: Int) = nodes.getOrPut(id) { Middle() }

    fun scan(graph: Interior): Boolean {
        for ((u, edges) in graph.edges) for (edge in edges) {
            val label = (edge.label.terminal as? Term<*>)?.value as? String ?: return false
            val v = edge.targetVertex
            when {
                isTransfer(label) -> { Unit }
                label == "normal" || label == "reset" ||
                    label.startsWith("op--") || label.startsWith("cp--") -> { at(v).previous.add(at(u)) }
                label.startsWith("ob--") -> {
                    val sites = fields.getOrPut(label.substringAfter("--")) { FieldSites() }
                    sites.opens.getOrPut(v) { OpeningSite(at(v)) }.writers.add(at(u))
                }
                label.startsWith("cb--") -> {
                    at(u)
                    val sites = fields.getOrPut(label.substringAfter("--")) { FieldSites() }
                    val index = sites.closes.getOrPut(u) {
                        exits.add(Middle())
                        exits.lastIndex
                    }
                    at(v).previous.add(exits[index])
                }
                else -> { return false }
            }
        }
        return true
    }

    private fun enqueue(node: Middle) {
        if (!node.pending) {
            node.pending = true
            work.addLast(node)
        }
    }

    private fun propagate() {
        while (work.isNotEmpty()) {
            val current = work.removeFirst()
            current.pending = false
            for (p in current.previous) {
                p.reads.or(current.reads)
                val size = p.reads.cardinality()
                if (size > p.size) {
                    p.size = size
                    enqueue(p)
                }
            }
        }
    }

    // Share a row of possible reads across all writes having that row.
    // The exits in turn share all physical destinations for a single read.
    private fun link(row: BitSet): Middle {
        val hub = Middle()
        var i = row.nextSetBit(0)
        while (i >= 0) {
            exits[i].previous.add(hub)
            enqueue(exits[i])
            i = row.nextSetBit(i + 1)
        }
        return hub
    }

    private fun extend(checkOnly: Boolean): Boolean {
        val hubs = HashMap<BitSet, Middle>()
        for (field in fields.values) for (opening in field.opens.values) {
            val row = opening.start.reads.clone() as BitSet
            row.and(field.allowed)
            if (row == opening.matches) continue
            if (checkOnly) return false
            opening.matches = row
            accepted.or(row)
            hubs.getOrPut(row) { link(row) }.previous.addAll(opening.writers)
        }
        return hubs.isEmpty()
    }

    fun certify(levels: Int, maxBits: Long): Boolean {
        val openings = fields.values.sumOf { it.opens.size.toLong() }
        val masks = nodes.size + exits.size.toLong() + fields.size + openings * (levels + 1)
        if (exits.size * masks > maxBits) return false
        for (field in fields.values) for ((q, index) in field.closes) {
            field.allowed.set(index)
            // The empty middle at q must be admitted too.
            val start = at(q)
            start.reads.set(index)
            enqueue(start)
        }
        for (level in 0..levels) {
            propagate()
            if (extend(level == levels)) return true
        }
        return false
    }

    fun bounds() = FieldBounds(
        fields.mapValues { (_, sites) -> sites.opens.mapValues { it.value.matches } },
        fields.mapValues { it.value.closes },
        exits.size
    )

    private fun keep(u: Int, label: String, v: Int): Boolean = when {
        label.startsWith("ob--") -> !fields.getValue(label.substringAfter("--")).opens.getValue(v).matches.isEmpty
        label.startsWith("cb--") -> accepted[fields.getValue(label.substringAfter("--")).closes.getValue(u)]
        else -> true
    }

    // Unlike a field middle, an outer prefix can include transfers.
    fun restrict(graph: Interior, sources: Set<Int>): Interior {
        val result = Interior()
        result.vertices.addAll(graph.vertices)
        result.startVertices.addAll(graph.startVertices)
        val seen = sources.toHashSet()
        val todo = ArrayDeque(seen)
        while (todo.isNotEmpty()) {
            val u = todo.removeFirst()
            for (edge in graph.edges[u].orEmpty()) {
                val v = edge.targetVertex
                if (keep(u, edge.label.toString(), v)) {
                    result.addEdge(u, edge.label, v)
                    if (seen.add(v)) todo.addLast(v)
                }
            }
        }
        return result
    }
}

/**
 * If adding all nested write-to-read links justifies no new match, every
 * finite beta derivation is covered by induction on nesting depth. Edges
 * outside that support cannot belong to a common fixed point of PAR.
 * A depth limit alone proves nothing. Fall back on any incomplete proposal.
 */
internal fun pruneFieldMiddles(
    graph: Interior,
    sources: Set<Int>,
    levels: Int = PROPOSALS,
    maxBits: Long = MAX_MASK_BITS
): Interior = prepareFields(graph, sources, levels, maxBits).first

internal fun prepareFields(
    graph: Interior,
    sources: Set<Int>,
    levels: Int = PROPOSALS,
    maxBits: Long = MAX_MASK_BITS
): Pair<Interior, FieldBounds?> {
    if (graph.javaClass != InputGraph::class.java || levels !in 0..PROPOSALS) return graph to null
    val proof = Middles()
    if (!proof.scan(graph) || !proof.certify(levels, maxBits)) return graph to null
    return proof.restrict(graph, sources) to proof.bounds()
}
