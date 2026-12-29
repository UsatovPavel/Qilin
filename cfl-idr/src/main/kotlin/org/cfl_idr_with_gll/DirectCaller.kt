package org.cfl_idr_with_gll

import org.cfl_idr_with_gll.models.SppfEdge
import org.ucfs.input.Edge
import org.ucfs.input.InputGraph
import org.ucfs.input.TerminalInputLabel
import org.ucfs.rsm.symbol.ITerminal
import org.ucfs.rsm.symbol.Term

private typealias DirectGraph = InputGraph<Int, TerminalInputLabel>
private typealias Arc = Edge<Int, TerminalInputLabel>
private typealias Original = SppfEdge<Int>

private const val MIN_OPENINGS = 64
private val assignment = TerminalInputLabel(Term("normal"))
private fun Arc.name() = (label.terminal as? Term<*>)?.value as? String

/**
 * In partial alpha, every return at a non-start reached only by openings must
 * match the immediately preceding edge. Bind those returns first. The remaining
 * continuations end here, reset the stack or push an unmatchable opening.
 * None can inspect the incoming call, so one assignment per predecessor suffices.
 * Restore every physical edge before expanding folded assignments.
 */
internal class DirectCaller private constructor(
    val graph: DirectGraph,
    private val origins: Map<Int, Map<Int, List<Original>>>
) {
    fun expand(
        parser: QueryParser,
        pair: (Int, Int) -> Unit,
        emit: (Int, ITerminal, Int) -> Unit
    ) {
        parser.parse(graph, pair) { from, label, to ->
            val alternatives = if (label == assignment.terminal) origins[from]?.get(to) else null
            if (alternatives == null) {
                emit(from, label, to)
            } else {
                for (e in alternatives) emit(e.from, e.label, e.to)
            }
        }
    }

    private class Middle {
        val arrivals = HashMap<String, MutableList<Original>>()
        val returns = ArrayList<Arc>()

        fun collect(edges: Iterable<Arc>, closed: Set<String>): Boolean {
            for (edge in edges) {
                val name = edge.name() ?: return false
                when {
                    name.startsWith("cp--") -> returns.add(edge)
                    name == "reset" -> Unit
                    name.startsWith("op--") && name.substringAfter("--") !in closed -> Unit
                    else -> return false
                }
            }
            return returns.isNotEmpty()
        }

        // Bound both the extra edges and the number of origins without
        // constructing the opening × closing product first.
        fun affordable(): Boolean {
            var budget = returns.size
            for (edge in returns) {
                budget -= matches(edge).size
                if (budget < 0) return false
            }
            return true
        }

        fun matches(edge: Arc) = arrivals[edge.label.toString().substringAfter("--")].orEmpty()
    }

    companion object {
        private fun candidates(input: DirectGraph): Map<Int, Middle> {
            // A later unmatchable opening hides the caller until reset or the end.
            // Recompute on every alpha phase: the last matching return may disappear.
            val closed = HashSet<String>()
            val counts = HashMap<Int, Int>()
            for (edges in input.edges.values) for (edge in edges) {
                val name = edge.name() ?: continue
                if (name.startsWith("cp--")) {
                    closed.add(name.substringAfter("--"))
                } else if (name.startsWith("op--")) {
                    counts.merge(edge.targetVertex, 1, Int::plus)
                }
            }
            val result = HashMap<Int, Middle>()
            for ((q, count) in counts) {
                if (count < MIN_OPENINGS || q in input.startVertices) continue
                val middle = Middle()
                if (middle.collect(input.getEdges(q), closed)) result[q] = middle
            }
            if (result.isEmpty()) return result
            for ((x, edges) in input.edges) for (edge in edges) {
                val q = edge.targetVertex
                val middle = result[q] ?: continue
                val name = edge.name()
                if (name != null && name.startsWith("op--")) {
                    middle.arrivals.getOrPut(name.substringAfter("--")) { ArrayList() }
                        .add(Original(x, edge.label.terminal, q))
                } else {
                    result.remove(q)
                }
            }
            result.entries.removeIf { !it.value.affordable() }
            return result
        }

        private fun shortcuts(via: Map<Int, Middle>): Map<Int, Map<Int, MutableList<Original>>> {
            val origins = HashMap<Int, MutableMap<Int, MutableList<Original>>>()
            fun alternatives(x: Int, y: Int) = origins.getOrPut(x) { HashMap() }.getOrPut(y) { ArrayList() }
            for ((q, middle) in via) {
                for (close in middle.returns) for (open in middle.matches(close)) {
                    val list = alternatives(open.from, close.targetVertex)
                    list.add(open)
                    list.add(Original(q, close.label.terminal, close.targetVertex))
                }
                for (group in middle.arrivals.values) for (open in group) {
                    alternatives(open.from, q).add(open)
                }
            }
            return origins
        }

        fun create(input: DirectGraph): DirectCaller? {
            if (input.javaClass != InputGraph::class.java) return null
            val via = candidates(input)
            if (via.isEmpty()) return null
            val projected = DirectGraph()
            projected.vertices.addAll(input.vertices)
            projected.startVertices.addAll(input.startVertices)
            val origins = shortcuts(via)
            for ((x, edges) in input.edges) {
                val add = origins[x]
                if (x !in via && add == null) {
                    projected.edges[x] = edges
                    continue
                }
                val out = ArrayList<Arc>()
                for (edge in edges) {
                    // Every edge into a selected vertex is an opening already in origins.
                    if (edge.targetVertex in via || x in via && edge.name()?.startsWith("cp--") == true) continue
                    val alternatives = add?.get(edge.targetVertex)
                    if (edge.label == assignment && alternatives != null) {
                        alternatives.add(Original(x, assignment.terminal, edge.targetVertex))
                    } else {
                        out.add(edge)
                    }
                }
                if (add != null) for (y in add.keys) out.add(Arc(assignment, y))
                if (out.isNotEmpty()) projected.edges[x] = out
            }
            return DirectCaller(projected, origins)
        }
    }
}
