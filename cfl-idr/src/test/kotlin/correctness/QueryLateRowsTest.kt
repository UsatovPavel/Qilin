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

private typealias RowsGraph = InputGraph<Int, TerminalInputLabel>

class QueryLateRowsTest {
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
    fun onlyRequestedCopySurvivesButBothChainsGiveEvidence() {
        val g = graph()
        val targets = setOf(5)
        val alpha = QueryPhase(sources, targets, true, CallBoundary.PARTIAL, null)
        val result = alpha.round(g)
        assertTrue(result.pending)
        assertTrue(result.hasPaths)
        assertEquals(edges(g) - Triple(8, Term("normal"), 8), edges(result.graph))
        val beta = QueryPhase(sources, targets, false, CallBoundary.PARTIAL, null).round(result.graph)
        assertTrue(beta.pending)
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
        val other = RowsGraph().apply {
            for (v in 0..5) addVertex(v)
            addEdge(2, TerminalInputLabel(Term("normal")), 5)
        }
        val beta = QueryPhase(sources, setOf(5), false, CallBoundary.PARTIAL, null).round(other)
        assertTrue(alpha.hasPaths && beta.hasPaths)
        assertTrue(alpha.paths.commonPaths(beta.paths).isEmpty())
    }

    @Test
    fun emptyRoundHasNoStaleRootsAndOldRowsRemainIndependent() {
        val phase = QueryPhase(sources, setOf(5), true, CallBoundary.PARTIAL, null)
        val first = phase.round(graph())
        assertTrue(first.pending)
        assertFalse(phase.round(RowsGraph()).hasPaths)
        assertEquals(setOf(Path(0, 5), Path(1, 5)), first.paths)
    }

    @Test
    fun exactObserverKeepsImmediateRowsAndIncomingEdgesRemainValid() {
        val g = graph()
        val stats = mutableListOf<QueryPhaseStats>()
        val observed = QueryPhase(sources, setOf(5), true, CallBoundary.PARTIAL) { stats.add(it) }
        assertFalse(observed.round(g).pending)
        assertEquals(2, stats.single().roots)
        g.addEdge(2, TerminalInputLabel(Term("normal")), 0)
        val result = QueryPhase(sources, setOf(0, 5), true, CallBoundary.PARTIAL, null).round(g)
        assertTrue(result.pending)
        assertTrue(Path(2, 0) in result.paths)
        assertFalse(Path(0, 0) in result.paths)
    }

    @Test
    fun betaWithoutAFiniteFieldMatchDiscardsPendingAlpha() {
        val g = RowsGraph().apply {
            for (v in 0..6) addVertex(v)
            addEdge(0, TerminalInputLabel(Term("ob--a")), 3)
            addEdge(3, TerminalInputLabel(Term("cb--b")), 4)
            addEdge(0, TerminalInputLabel(Term("ob--b")), 5)
            addEdge(5, TerminalInputLabel(Term("cb--a")), 6)
        }
        val targets = setOf(4, 6)
        val a = QueryPhase(sources, targets, true, CallBoundary.PARTIAL, null).round(g)
        assertTrue(a.hasPaths)
        val b = QueryPhase(sources, targets, false, CallBoundary.PARTIAL, null).round(a.graph)
        assertFalse(b.hasPaths)
        assertTrue(b.paths.isEmpty())
        assertTrue(a.pending)
    }

    @Test
    fun betaRowsSurviveUpdatesAndDirectParseReturnsAnImmediateSnapshot() {
        val phase = QueryPhase(sources, setOf(5, 7), false, CallBoundary.PARTIAL, null)
        val first = phase.round(graph())
        assertTrue(first.pending)
        assertFalse(phase.round(RowsGraph()).hasPaths)
        val changed = graph().apply { addEdge(2, TerminalInputLabel(Term("normal")), 5) }
        val second = phase.parse(changed)
        assertFalse(second.pending)
        assertEquals(setOf(Path(0, 5), Path(1, 5), Path(2, 7)), first.paths)
        assertEquals(first.paths + Path(2, 5), second.paths)
    }
}
