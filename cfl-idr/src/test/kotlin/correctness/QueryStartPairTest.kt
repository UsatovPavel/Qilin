package correctness

import org.cfl_idr_with_gll.CallBoundary
import org.cfl_idr_with_gll.QueryPhase
import org.cfl_idr_with_gll.equivalentStarts
import org.cfl_idr_with_gll.models.Path
import org.ucfs.input.CallLoopInputGraph
import org.ucfs.input.InputGraph
import org.ucfs.input.TerminalInputLabel
import org.ucfs.rsm.symbol.Term
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

private typealias PairGraph = InputGraph<Int, TerminalInputLabel>

class QueryStartPairTest {
    private val normal = TerminalInputLabel(Term("normal"))
    private val sources = setOf(0, 1)
    private fun PairGraph.assign(start: Int, vararg ends: Int) {
        addVertex(start)
        for (end in ends) {
            addVertex(end)
            addEdge(start, normal, end)
        }
    }

    private fun graph() = PairGraph().apply {
        assign(0, 2, 3)
        assign(1, 3, 2)
        assign(2, 4)
        assign(4, 5)
        assign(3, 6)
        assign(9, 7)
    }

    @Test
    fun compareBothFullIdsAndKeepSingleAssignmentsSeparate() {
        val input = PairGraph().apply {
            assign(0, Int.MAX_VALUE, Int.MIN_VALUE)
            assign(1, Int.MIN_VALUE, Int.MAX_VALUE)
            assign(2, Int.MAX_VALUE, -1)
            assign(3, Int.MIN_VALUE)
            assign(4, Int.MIN_VALUE)
            assign(5, 65, 34)
            assign(6, 34, 65)
            assign(7, 33, 96) // same Pair hash as (34, 65)
        }
        assertEquals(
            mapOf(0 to listOf(1), 3 to listOf(4), 5 to listOf(6)),
            equivalentStarts(input, (0..7).toSet())
        )
    }

    @Test
    fun requireExactlyTwoDistinctNormalEdgesAndNoPredecessors() {
        val input = graph()
        assertEquals(mapOf(0 to listOf(1)), equivalentStarts(input, sources))
        input.assign(7, 1)
        assertTrue(equivalentStarts(input, sources).isEmpty())
        input.removeEdge(7, normal, 1)
        input.assign(1, 2)
        assertTrue(equivalentStarts(input, sources).isEmpty())
        input.removeEdge(1, normal, 3)
        input.removeEdge(0, normal, 3)
        input.assign(0, 2)
        assertTrue(equivalentStarts(input, sources).isEmpty())
        for (start in sources) {
            input.removeEdge(start, normal, 2)
            input.addEdge(start, TerminalInputLabel(Term("op--9")), 3)
        }
        assertTrue(equivalentStarts(input, sources).isEmpty())
    }

    private fun edges(g: PairGraph) = g.edges.flatMap { (from, list) ->
        list.map { Triple(from, it.label, it.targetVertex) }
    }.groupingBy { it }.eachCount()

    @Test
    fun restoreQueriesAndPhysicalWitnessesAcrossChanges() {
        for (alpha in listOf(true, false)) for (targets in listOf(setOf(5), setOf(7), (2..7).toSet())) {
            val input = graph()
            val phase = QueryPhase(sources, targets, alpha, CallBoundary.PARTIAL, null)
            fun compare() {
                val separate = CallLoopInputGraph()
                input.vertices.forEach(separate::addVertex)
                for ((v, list) in input.edges) for (edge in list) separate.addEdge(v, edge.label, edge.targetVertex)
                val expected = QueryPhase(sources, targets, alpha, CallBoundary.PARTIAL, null).parse(separate)
                val actual = phase.parse(input)
                assertEquals(expected.paths, actual.paths)
                assertEquals(expected.graph.vertices, actual.graph.vertices)
                assertEquals(edges(expected.graph), edges(actual.graph))
                if (targets == setOf(7)) {
                    assertTrue(actual.paths.isEmpty())
                    assertTrue(actual.graph.getEdges(0).isNotEmpty())
                }
            }
            compare()
            input.removeEdge(1, normal, 3)
            compare()
            input.removeEdge(0, normal, 3)
            compare()
        }
    }

    @Test
    fun restoreAnswersForRequestedObjectsOnly() {
        val input = graph()
        input.assign(8, 2, 3)
        val result = QueryPhase(sources, setOf(5), true, CallBoundary.PARTIAL, null).parse(input)
        assertEquals(setOf(Path(0, 5), Path(1, 5)), result.paths)
        assertTrue(8 !in result.graph.edges)
        for (start in sources) {
            assertEquals(setOf(2, 3), result.graph.getEdges(start).map { it.targetVertex }.toSet())
        }
    }
}
