package correctness

import org.cfl_idr_with_gll.CallBoundary
import org.cfl_idr_with_gll.QueryPhase
import org.cfl_idr_with_gll.QueryPhaseStats
import org.cfl_idr_with_gll.losesField
import org.cfl_idr_with_gll.models.Path
import org.cfl_idr_with_gll.refineQueries
import org.ucfs.input.CallLoopInputGraph
import org.ucfs.input.InputGraph
import org.ucfs.input.TerminalInputLabel
import org.ucfs.rsm.symbol.Term
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

private typealias StrictGraph = InputGraph<Int, TerminalInputLabel>

class StrictAlphaQueryTest {
    private val sources = setOf(0, 1)
    private fun StrictGraph.edge(u: Int, label: String, v: Int) {
        addVertex(u)
        addVertex(v)
        addEdge(u, TerminalInputLabel(Term(label)), v)
    }

    private fun graph() = StrictGraph().apply {
        edge(0, "normal", 2)
        edge(1, "normal", 2)
        edge(2, "ob--f", 3)
        edge(3, "cb--g", 4)
        edge(4, "normal", 5)
        edge(5, "normal", 6)
        edge(6, "reset", 4)
        // The matching signs are in the input but unreachable from either source.
        edge(7, "ob--g", 8)
        edge(8, "cb--f", 7)
    }

    private fun arcs(g: StrictGraph) = g.edges.flatMap { (u, edges) ->
        edges.map { Triple(u, it.label.terminal, it.targetVertex) }
    }.toSet()

    @Test
    fun skipOnlyAfterRestoringCopiesAndStillRunBeta() {
        val input = graph()
        val targets = setOf(6)
        val phase = QueryPhase(sources, targets, true, CallBoundary.PARTIAL, null)
        val ref = phase.parse(input)
        assertEquals(setOf(Path(0, 6), Path(1, 6)), ref.paths)
        val round = phase.round(input)
        assertEquals(arcs(ref.graph), arcs(round.graph))
        assertTrue(round.hasPaths)
        assertTrue(round.skipped)
        assertFailsWith<IllegalStateException> { round.paths }
        assertTrue(refineQueries(input, sources, targets, null, CallBoundary.PARTIAL).isEmpty())
    }

    @Test
    fun laterMateRestoresRowsOnTheSameSession() {
        val input = graph()
        val phase = QueryPhase(sources, setOf(6), true, CallBoundary.PARTIAL, null)
        assertTrue(phase.round(input).skipped)
        input.edge(3, "cb--f", 4)
        input.edge(2, "ob--g", 3)
        val next = phase.round(input)
        assertFalse(next.skipped)
        assertEquals(setOf(Path(0, 6), Path(1, 6)), next.paths)
        assertEquals(next.paths, refineQueries(input, sources, setOf(6), null, CallBoundary.PARTIAL))
        assertTrue(phase.round(graph()).skipped)
    }

    @Test
    fun noTrivialOrUnrequestedPairAndNoHiddenObserver() {
        val input = graph()
        val absent = QueryPhase(sources, setOf(0, 1, 7), true, CallBoundary.PARTIAL, null).round(input)
        assertFalse(absent.hasPaths)
        assertTrue(absent.paths.isEmpty())
        val events = mutableListOf<QueryPhaseStats>()
        val observed = QueryPhase(sources, setOf(6), true, CallBoundary.PARTIAL) { events.add(it) }
        assertEquals(2, observed.round(input).paths.size)
        assertEquals(2, events.single().roots)
        input.edge(7, "normal", 1)
        assertFalse(QueryPhase(sources, setOf(6), true, CallBoundary.PARTIAL, null).round(input).skipped)
    }

    @Test
    fun requireKnownPhysicalFieldsAndScanThroughLastEdge() {
        val g = StrictGraph()
        g.edge(0, "op--p", 1)
        assertFalse(losesField(g))
        g.edge(1, "ob--01", 2)
        g.edge(2, "cb--1", 3)
        assertTrue(losesField(g))
        g.edge(3, "cb--01", 4)
        g.edge(4, "ob--1", 5)
        assertFalse(losesField(g))
        g.edge(5, "cb--z", 6)
        g.edge(6, "unknown", 7)
        assertFalse(losesField(g))
        val packed = CallLoopInputGraph()
        packed.edge(0, "ob--f", 1)
        assertFalse(losesField(packed))
    }
}
