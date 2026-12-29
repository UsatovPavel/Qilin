package correctness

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

private typealias UnionGraph = InputGraph<Int, TerminalInputLabel>

class QueryUnionTest {
    private val sources = setOf(0, 1, 2)
    private fun graph() = UnionGraph().apply {
        for (v in 0..8) addVertex(v)
        for ((u, v) in listOf(0 to 3, 1 to 3, 3 to 4, 4 to 5, 2 to 6, 6 to 7, 8 to 8)) {
            addEdge(u, TerminalInputLabel(Term("normal")), v)
        }
    }

    private fun edges(g: UnionGraph) = g.edges.flatMap { (v, arcs) ->
        arcs.map { Triple(v, it.label.terminal, it.targetVertex) }
    }.toSet()

    @Test
    fun onlyRequestedCopySurvivesButBothChainsGiveEvidence() {
        val g = graph()
        val targets = setOf(5)
        val alpha = QueryPhase(sources, targets, true, CallBoundary.PARTIAL, null)
        val result = alpha.round(g)
        assertTrue(result.pending)
        assertTrue(result.hasPaths)
        assertEquals(edges(g) - Triple(8, Term("normal"), 8), edges(result.graph))
        val beta = QueryPhase(sources, targets, false, CallBoundary.PARTIAL, null).round(result.graph)
        assertFalse(beta.pending)
        assertEquals(setOf(Path(0, 5), Path(1, 5)), result.paths)
        assertFalse(result.pending)
        assertEquals(beta.paths, result.paths)
        assertEquals(result.paths, getQueryMRWithPartialCalls(g, sources, targets))
    }

    @Test
    fun noTargetStillRestoresUnqueriedChains() {
        val g = graph()
        val result = QueryPhase(sources, setOf(8), true, CallBoundary.PARTIAL, null).round(g)
        assertFalse(result.hasPaths)
        assertEquals(edges(g) - Triple(8, Term("normal"), 8), edges(result.graph))
        assertTrue(result.paths.isEmpty())
        assertTrue(getQueryMRWithPartialCalls(g, sources, setOf(8)).isEmpty())
    }

    @Test
    fun matchingEndsNeverCombineDifferentSources() {
        val g = graph()
        val alpha = QueryPhase(sources, setOf(5), true, CallBoundary.PARTIAL, null).round(g)
        val other = UnionGraph().apply {
            for (v in 0..5) addVertex(v)
            addEdge(2, TerminalInputLabel(Term("normal")), 5)
        }
        val beta = QueryPhase(sources, setOf(5), false, CallBoundary.PARTIAL, null).round(other)
        assertTrue(alpha.hasPaths && beta.hasPaths)
        assertTrue(alpha.paths.commonPaths(beta.paths).isEmpty())
    }

    @Test
    fun earlyExitStillInvalidatesThePreviousRound() {
        val phase = QueryPhase(sources, setOf(5), true, CallBoundary.PARTIAL, null)
        val first = phase.round(graph())
        assertTrue(first.pending)
        assertFalse(phase.round(UnionGraph()).hasPaths)
        kotlin.test.assertFailsWith<IllegalStateException> { first.paths }
    }

    @Test
    fun exactObserverAndIncomingEdgesKeepImmediateRows() {
        val g = graph()
        val stats = mutableListOf<QueryPhaseStats>()
        val observed = QueryPhase(sources, setOf(5), true, CallBoundary.PARTIAL) { stats.add(it) }
        assertFalse(observed.round(g).pending)
        assertEquals(2, stats.single().roots)
        g.addEdge(2, TerminalInputLabel(Term("normal")), 0)
        val result = QueryPhase(sources, setOf(0, 5), true, CallBoundary.PARTIAL, null).round(g)
        assertFalse(result.pending)
        assertTrue(Path(2, 0) in result.paths)
    }
}
