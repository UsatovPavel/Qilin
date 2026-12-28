package correctness

import org.cfl_idr_with_gll.*
import org.ucfs.input.InputGraph
import org.ucfs.input.TerminalInputLabel
import org.ucfs.rsm.symbol.Term
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

private typealias SinkGraph = InputGraph<Int, TerminalInputLabel>

class EqualSinksTest {
    private data class Arc(val from: Int, val label: String, val to: Int)

    private fun graph(edges: List<Arc>, opaque: Boolean = false): SinkGraph {
        val g = if (opaque) object : SinkGraph() {} else SinkGraph()
        for (v in 0..12) g.addVertex(v)
        g.addStartVertex(0)
        g.addStartVertex(1)
        for ((u, label, v) in edges) g.addEdge(u, TerminalInputLabel(Term(label)), v)
        return g
    }

    private fun arcs(g: SinkGraph) = g.edges.flatMap { (u, es) ->
        es.map { Arc(u, it.label.toString(), it.targetVertex) }
    }.toSet()

    @Test
    fun onlyExpandUsedLastEdgesAndSeparateTargetRoles() {
        val ends = (4..7).toSet()
        val edges = (ends + setOf(0, 1, 8, 9)).flatMap {
            listOf(Arc(2, "normal", it), Arc(3, "cp--1", it))
        } + listOf(Arc(8, "normal", 8), Arc(9, "normal", 10),
            Arc(2, "normal", 11), Arc(3, "cp--2", 11))
        val g = graph(edges)
        val pairs = mutableListOf<Int>()
        val support = mutableListOf<Arc>()
        val parser = QueryParser { core, pair, emit ->
            val left = ends.intersect(core.vertices)
            assertEquals(1, left.count { it <= 5 })
            assertEquals(1, left.count { it >= 6 })
            assertTrue(core.vertices.containsAll(listOf(0, 1, 8, 9, 10, 11)))
            assertEquals(edges.filter { it.to !in ends || it.to in left }.toSet(), arcs(core))
            for (v in left) {
                pair(0, v)
                emit(2, Term("normal"), v)
            }
        }
        parser.equalSinks(setOf(4, 5)).parse(g, { _, v -> pairs.add(v) },
            { u, label, v -> support.add(Arc(u, label.toString(), v)) })
        assertEquals(ends.sorted(), pairs.sorted())
        assertEquals(ends.map { Arc(2, "normal", it) }, support.sortedBy { it.to })
    }

    @Test
    fun rebuildGroupsForEveryPhaseAfterCopyProjectionAndDeletion() {
        val rng = Random(6)
        val labels = listOf("op--1", "cp--1", "cp--2", "normal", "reset", "cb--1", "ob--1")
        repeat(64) {
            val starts = setOf(0, 1)
            val targets = if (it % 2 == 0) setOf(5, 6, 8) else setOf(7, 9)
            val base = List(12) { Arc(rng.nextInt(2, 5), labels.random(rng), rng.nextInt(2, 5)) } +
                listOf(Arc(0, "normal", 2), Arc(1, "normal", 2), Arc(5, "normal", 8),
                    Arc(6, "normal", 9))
            val twins = (5..7).flatMap { v -> listOf(Arc(2, "normal", v), Arc(3, "cp--1", v)) }
            for (alpha in listOf(true, false)) {
                val phase = QueryPhase(starts, targets, alpha, CallBoundary.PARTIAL, null)
                for (edges in listOf(base + twins, base + twins.dropLast(1))) {
                    val ref = QueryPhase(starts, targets, alpha, CallBoundary.PARTIAL, null)
                        .parse(graph(edges, true))
                    val result = phase.parse(graph(edges))
                    assertEquals(ref.paths, result.paths)
                    assertEquals(ref.graph.vertices, result.graph.vertices)
                    assertEquals(arcs(ref.graph), arcs(result.graph))
                }
            }
        }
    }
}
