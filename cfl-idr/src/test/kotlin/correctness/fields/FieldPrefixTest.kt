package correctness.fields

import org.cfl_idr_with_gll.CallBoundary
import org.cfl_idr_with_gll.QueryPhase
import org.cfl_idr_with_gll.getQueryMRWithPartialCalls
import org.cfl_idr_with_gll.refineQueries
import org.cfl_idr_with_gll.refinement.fields.fieldPrefixes
import org.ucfs.input.InputGraph
import org.ucfs.input.TerminalInputLabel
import org.ucfs.rsm.symbol.Term
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertSame
import kotlin.test.assertTrue

private typealias PrefixGraph = InputGraph<Int, TerminalInputLabel>

class FieldPrefixTest {
    private fun PrefixGraph.link(u: Int, label: String, v: Int) {
        addVertex(u)
        addVertex(v)
        addEdge(u, TerminalInputLabel(Term(label)), v)
    }

    private fun edges(g: PrefixGraph) = g.edges.flatMap { (u, es) ->
        es.map { Triple(u, it.label.toString(), it.targetVertex) }
    }.groupingBy { it }.eachCount()

    private fun compare(g: PrefixGraph, sources: Set<Int> = setOf(0)): PrefixGraph {
        val targets = g.vertices.toSet()
        val before = edges(g)
        val filtered = fieldPrefixes(g, sources)
        assertEquals(targets, filtered.vertices)
        fun beta(input: PrefixGraph) = QueryPhase(sources, targets, false, CallBoundary.PARTIAL, null).parse(input)
        val expected = beta(g)
        val result = beta(filtered)
        assertEquals(expected.paths, result.paths)
        assertEquals(edges(expected.graph), edges(result.graph))
        assertEquals(expected.graph.vertices, result.graph.vertices)
        val base = refineQueries(g, sources, targets, null, CallBoundary.PARTIAL)
        assertEquals(base, getQueryMRWithPartialCalls(g, sources, targets))
        assertEquals(before, edges(g))
        return filtered
    }

    @Test
    fun skipEmptyAdjacencyOfRemovedVertex() {
        val g = PrefixGraph()
        g.link(0, "ob--f", 1)
        g.link(1, "cb--f", 2)
        g.link(3, "normal", 2)
        g.removeEdge(3, TerminalInputLabel(Term("normal")), 2)
        g.removeVertex(3)
        assertEquals(edges(g), edges(compare(g)))
    }

    @Test
    fun reachableBothEndsButNoPathInsideTheField() {
        val g = PrefixGraph()
        g.link(0, "ob--f", 1)
        g.link(0, "normal", 2)
        g.link(0, "normal", 3)
        g.link(2, "cb--f", 3)
        g.link(3, "normal", 4)
        g.link(1, "normal", 1)
        val result = compare(g)
        assertTrue(edges(result).keys.none { "--f" in it.second })
    }

    @Test
    fun keepNestedPrefixesCyclesAndAllSources() {
        val g = PrefixGraph()
        g.link(0, "ob--f", 1)
        g.link(1, "ob--g", 2)
        g.link(2, "reset", 3)
        g.link(3, "normal", 2)
        g.link(3, "cb--g", 4)
        g.link(4, "cb--f", 5)
        g.link(7, "op--x", 2)
        g.link(7, "normal", 8)
        assertEquals(edges(g), edges(compare(g, setOf(0, 7))))
    }

    @Test
    fun wholeFieldFallsBackAfterBudgetExhaustion() {
        val g = PrefixGraph()
        g.link(0, "ob--x", 1)
        for (i in 1..40) g.link(i, "normal", i + 1)
        g.link(41, "cb--x", 42)
        g.link(0, "normal", 77)
        g.link(77, "cb--x", 78)
        assertEquals(edges(g), edges(compare(g)))
    }

    @Test
    fun keepTransfersOutOfNeutralSegmentsAndLeaveOpaqueInputsAlone() {
        val g = PrefixGraph()
        g.link(0, "put", 1)
        g.link(1, "take", 2)
        g.link(2, "pass", 3)
        g.link(3, "ob--x", 4)
        g.link(4, "cb--x", 5)
        assertEquals(edges(g), edges(fieldPrefixes(g, setOf(0))))
        val opaque = object : PrefixGraph() {}
        opaque.link(0, "cb--x", 1)
        assertSame(opaque, fieldPrefixes(opaque, setOf(0)))
    }

    @Test
    fun seededMixedGraphs() {
        val r = Random(115)
        val labels = listOf("normal", "reset", "op--1", "cp--2", "ob--x", "cb--x", "ob--y", "cb--y")
        repeat(150) {
            val g = PrefixGraph()
            for (v in 0..7) g.addVertex(v)
            repeat(18) { g.link(r.nextInt(8), labels.random(r), r.nextInt(8)) }
            compare(g, setOf(0, 1))
        }
    }
}
