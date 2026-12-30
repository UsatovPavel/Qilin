package correctness

import org.cfl_idr_with_gll.*
import org.cfl_idr_with_gll.graph.parseDyckComponent
import org.cfl_idr_with_gll.models.SppfEdge
import org.cfl_idr_with_gll.terminal.DefaultTerminalFormat
import org.ucfs.input.InputGraph
import org.ucfs.input.TerminalInputLabel
import org.ucfs.rsm.symbol.Term
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals

class BetaInputTest {
    private fun edge(a: Int, s: String, b: Int) = SppfEdge(a, Term(s), b)

    private fun compare(edges: List<SppfEdge<Int>>): BetaInput {
        val raw = createGraphFromEdges(edges.toSet())
        val (calls, fields, graph) = parseDyckComponent(raw, DefaultTerminalFormat, CallBoundary.PARTIAL)
        val actual = betaInput { emit -> for (e in edges) emit(e.from, e.label, e.to) }
        assertEquals(edges.distinct().size.toLong(), actual.rawSize)
        assertEquals(calls, actual.calls)
        assertEquals(fields, actual.fields)
        assertEquals(graph.vertices.toList(), actual.graph.vertices.toList())
        assertEquals(graph.edges.toList(), actual.graph.edges.toList())
        return actual
    }

    @Test
    fun lastMateRestoresBothDirectionsButNotTheOtherField() {
        val edges = listOf(
            edge(1, "ob--late", 2), edge(1, "ob--early", 2), edge(9, "cb--other", 17),
            edge(2, "op--9", 3), edge(3, "reset", 4), edge(4, "cp--01", 5),
            edge(5, "normal", 6), edge(1, "ob--late", 2), edge(6, "cb--late", 7)
        )
        val input = compare(edges)
        assertEquals(listOf("late"), input.fields)
        assertEquals(setOf(1, 2, 3, 4, 5, 6, 7), input.graph.vertices)
    }

    @Test
    fun noSourceSurvivesWhenItsOnlyEdgeIsUnmatched() {
        val input = compare(listOf(edge(0, "ob--x", 1), edge(1, "cb--y", 2)))
        assertEquals(2L, input.rawSize)
        assertEquals(emptySet(), input.graph.vertices)
    }

    @Test
    fun preservesTraversalAndAlphabetOrderIncludingHashCollisions() {
        val r = Random(165)
        val vertices = listOf(17, 1, 33, 65, 81, -2, 0, Int.MAX_VALUE)
        val labels = listOf("normal", "reset", "op--01", "cp--1", "cb--a", "ob--a", "ob--z", "cb--z")
        repeat(100) {
            compare(List(r.nextInt(1, 60)) { edge(vertices.random(r), labels.random(r), vertices.random(r)) })
        }
    }

    @Test
    fun nonstandardLabelsFollowTheExistingParser() {
        compare(listOf(edge(0, "obXXname", 1), edge(2, "cbXXname", 3), edge(3, "", 4)))
    }
}
