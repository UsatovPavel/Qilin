package correctness

import org.cfl_idr_with_gll.*
import org.ucfs.input.InputGraph
import org.ucfs.input.TerminalInputLabel
import org.ucfs.rsm.symbol.Term
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals

private typealias MateGraph = InputGraph<Int, TerminalInputLabel>

class FieldMatesTest {
    private data class Arc(val u: Int, val label: String, val v: Int)

    private fun graph(edges: List<Arc>, opaque: Boolean = false): MateGraph {
        val g = if (opaque) object : MateGraph() {} else MateGraph()
        for ((u, label, v) in edges) {
            g.addVertex(u)
            g.addVertex(v)
            g.addEdge(u, TerminalInputLabel(Term(label)), v)
        }
        return g
    }

    private fun arcs(g: MateGraph) = g.edges.flatMap { (u, edges) ->
        edges.map { Arc(u, it.label.toString(), it.targetVertex) }
    }.toSet()

    @Test
    fun onlyAReadAfterTheWriteSurvives() {
        val good = listOf(Arc(-8, "ob--A.f", 100), Arc(100, "reset", 300), Arc(300, "cb--A.f", 5))
        val bad = listOf(Arc(7, "cb--A.f", -8), Arc(100, "cb--B.f", 4), Arc(5, "ob--B.f", 8))
        val g = graph(good + bad)
        assertEquals(3, pruneFieldMates(g))
        assertEquals(good.toSet(), arcs(g))
    }

    @Test
    fun noPathBetweenSameLabelAndOppositeOrder() {
        val bad = listOf(Arc(1, "cb--1", 2), Arc(2, "ob--1", 3))
        val calls = listOf(Arc(1, "cp--1", 2), Arc(2, "op--1", 3))
        val g = graph(bad + calls)
        assertEquals(2, pruneFieldMates(g))
        assertEquals(calls.toSet(), arcs(g))
        assertEquals(0, pruneFieldMates(graph(bad + calls, true)))
    }

    @Test
    fun adjacentAndCyclicPairsRemain() {
        val good = listOf(Arc(0, "ob--1", 1), Arc(1, "cb--1", 2), Arc(1, "op--4", 3),
            Arc(3, "normal", 1), Arc(3, "cb--1", 4))
        val g = graph(good)
        assertEquals(0, pruneFieldMates(g))
        assertEquals(good.toSet(), arcs(g))
    }

    @Test
    fun betaMatchesUnfilteredSupportAfterDeletions() {
        val rng = Random(20)
        val labels = listOf("op--1", "cp--2", "normal", "normal", "reset", "ob--A", "cb--A", "ob--B", "cb--B")
        val sources = setOf(0, 1)
        val targets = setOf(2, 4, 7, 9)
        repeat(80) {
            val input = List(22) { Arc(rng.nextInt(10), labels.random(rng), rng.nextInt(2, 10)) } +
                listOf(Arc(0, "normal", 2), Arc(1, "normal", 2))
            val beta = QueryPhase(sources, targets, false, CallBoundary.PARTIAL, null)
            for (edges in listOf(input, input.filter { rng.nextBoolean() })) {
                val ref = QueryPhase(sources, targets, false, CallBoundary.PARTIAL, null)
                    .parse(graph(edges, true))
                val g = graph(edges)
                val result = beta.parse(g)
                assertEquals(ref.paths, result.paths)
                assertEquals(arcs(ref.graph), arcs(result.graph))
                assertEquals(edges.toSet(), arcs(g))
            }
        }
    }
}
