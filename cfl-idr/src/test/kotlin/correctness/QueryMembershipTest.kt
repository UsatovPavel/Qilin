package correctness

import org.cfl_idr_with_gll.QueryPaths
import org.cfl_idr_with_gll.QuerySummary
import org.cfl_idr_with_gll.CallBoundary
import org.cfl_idr_with_gll.QueryPhase
import org.cfl_idr_with_gll.QueryPhaseStats
import org.cfl_idr_with_gll.getQueryMRWithPartialCalls
import org.cfl_idr_with_gll.models.Path
import org.ucfs.input.InputGraph
import org.ucfs.input.TerminalInputLabel
import org.ucfs.rsm.symbol.Term
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

private typealias RowsGraph = InputGraph<Int, TerminalInputLabel>

class QueryMembershipTest {
    private val sources = setOf(0, 1, 2)
    private fun graph() = RowsGraph().apply {
        for (v in 0..8) addVertex(v)
        for ((u, v) in listOf(0 to 3, 1 to 3, 3 to 4, 4 to 5, 2 to 6, 6 to 7, 8 to 8)) {
            addEdge(u, TerminalInputLabel(Term("normal")), v)
        }
    }

    private fun edges(g: RowsGraph) = g.edges.flatMap { (v, arcs) ->
        arcs.map { Triple(v, it.label.terminal, it.targetVertex) }
    }.toSet()

    @Test
    fun onlyARequestedCopySurvivesButBothChainsGiveEvidence() {
        val g = graph()
        val targets = setOf(5)
        val alpha = QueryPhase(sources, targets, true, CallBoundary.PARTIAL, null).parse(g)
        val beta = QueryPhase(sources, targets, false, CallBoundary.PARTIAL, null).round(g)
        assertTrue(beta.indexed)
        assertEquals(2, beta.size)
        assertEquals(edges(g) - Triple(8, Term("normal"), 8), edges(beta.graph))
        assertEquals(setOf(Path(0, 5), Path(1, 5)), beta.intersect(alpha.paths))
        assertEquals(alpha.paths, getQueryMRWithPartialCalls(g, sources, targets))
    }

    @Test
    fun distinctStartsCanHaveDisjointNonemptyAnswers() {
        val target = setOf(5)
        val alpha = QueryPhase(sources, target, true, CallBoundary.PARTIAL, null).parse(graph())
        val other = RowsGraph().apply {
            for (v in 5 downTo 0) addVertex(v)
            addEdge(2, TerminalInputLabel(Term("normal")), 5)
        }
        val beta = QueryPhase(sources, target, false, CallBoundary.PARTIAL, null).round(other)
        assertTrue(beta.indexed)
        assertEquals(1, beta.size)
        assertTrue(beta.intersect(alpha.paths).isEmpty())
    }

    @Test
    fun regroupedStartsAreTestedSeparatelyInBeta() {
        val target = setOf(5)
        val alpha = QueryPhase(sources, target, true, CallBoundary.PARTIAL, null).parse(graph())
        val changed = RowsGraph().apply {
            for (v in 5 downTo 0) addVertex(v)
            addEdge(1, TerminalInputLabel(Term("normal")), 5)
            addEdge(2, TerminalInputLabel(Term("normal")), 5)
        }
        val phase = QueryPhase(sources.reversed().toSet(), target, false, CallBoundary.PARTIAL, null)
        val beta = phase.round(changed)
        assertEquals(2, beta.size)
        assertEquals(setOf(Path(1, 5)), beta.intersect(alpha.paths))
    }

    @Test
    fun removedRootsAreNotUsedAndPriorAnswersRemainIndependent() {
        val phase = QueryPhase(sources, setOf(5, 7), false, CallBoundary.PARTIAL, null)
        val first = phase.parse(graph())
        val old = phase.round(graph())
        assertFalse(first.indexed)
        assertTrue(old.indexed)
        assertEquals(0, phase.round(RowsGraph()).size)
        val next = RowsGraph().apply {
            addVertex(2)
            addVertex(7)
            addEdge(2, TerminalInputLabel(Term("normal")), 7)
        }
        assertEquals(setOf(Path(2, 7)), phase.round(next).intersect(first.paths))
        assertEquals(setOf(Path(0, 5), Path(1, 5), Path(2, 7)), old.intersect(first.paths))
    }

    @Test
    fun unrequestedEndStillGivesWitnessesAndEmptyCount() {
        val g = graph()
        val beta = QueryPhase(sources, setOf(8), false, CallBoundary.PARTIAL, null).round(g)
        assertEquals(0, beta.size)
        assertEquals(edges(g) - Triple(8, Term("normal"), 8), edges(beta.graph))
    }

    @Test
    fun statsCountDistinctRequestedEndsAndNontrivialSources() {
        val g = graph().apply { addEdge(2, TerminalInputLabel(Term("normal")), 0) }
        val stats = mutableListOf<QueryPhaseStats>()
        val phase = QueryPhase(sources, g.vertices, false, CallBoundary.PARTIAL) { stats.add(it) }
        val view = phase.round(g)
        val exact = phase.parse(g)
        assertTrue(view.indexed)
        assertEquals(stats[1], stats[0])
        assertEquals(exact.paths.size, view.size)
        assertEquals(exact.paths, view.intersect(exact.paths))
        assertTrue(Path(2, 0) in exact.paths)
        assertFalse(Path(0, 0) in exact.paths)
    }
}
