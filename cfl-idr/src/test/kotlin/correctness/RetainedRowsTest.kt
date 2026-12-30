package correctness

import org.cfl_idr_with_gll.CallBoundary
import org.cfl_idr_with_gll.QueryPhase
import org.cfl_idr_with_gll.phaseSupport
import org.cfl_idr_with_gll.graph.parseDyckComponent
import org.cfl_idr_with_gll.terminal.DefaultTerminalFormat
import org.ucfs.input.Edge
import org.ucfs.input.InputGraph
import org.ucfs.input.TerminalInputLabel
import org.ucfs.rsm.symbol.Term
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotSame
import kotlin.test.assertSame
import kotlin.test.assertTrue

private typealias RowsGraph = InputGraph<Int, TerminalInputLabel>

class RetainedRowsTest {
    private val normal = TerminalInputLabel(Term("normal"))

    private fun graph() = RowsGraph().apply {
        for (i in 0..5) addVertex(i)
        addEdge(0, normal, 1)
        addEdge(1, normal, 2)
        addEdge(1, normal, 3)
        addEdge(3, normal, 4)
    }

    private fun phase(alpha: Boolean) =
        QueryPhase(setOf(0), setOf(2, 4), alpha, CallBoundary.PARTIAL, null)

    @Test
    fun twoPhasesRetainAnUnchangedEdgeWithoutAliasingTheClientList() {
        val input = graph()
        val a = phase(true).parse(input)
        val b = phase(false).parse(a.graph)
        assertEquals(a.paths, b.paths)
        assertNotSame(input.edges.getValue(0), a.graph.edges.getValue(0))
        assertSame(a.graph.edges.getValue(0).single(), b.graph.edges.getValue(0).single())
    }

    @Test
    fun allSnapshotsDetachOnWritesInEitherDirection() {
        val input = graph()
        val a = phase(true).parse(input).graph
        val b = phase(false).parse(a).graph
        val c = parseDyckComponent(a, DefaultTerminalFormat, CallBoundary.PARTIAL).third
        val old = a.edges.getValue(1).toList()
        assertEquals(2, old.size)
        input.edges.getValue(1).clear()
        a.edges.getValue(1)[0] = Edge(normal, 5)
        assertEquals(old, b.edges.getValue(1))
        assertEquals(old, c.edges.getValue(1))
        b.edges.getValue(1).iterator().run { next(); remove() }
        c.addEdge(1, normal, 5)
        c.edges.getValue(1).removeAt(1)
        assertEquals(old.drop(1), b.edges.getValue(1))
        assertEquals(listOf(Edge(normal, 5), old.last()), a.edges.getValue(1))
        assertEquals(listOf(old.first(), Edge(normal, 5)), c.edges.getValue(1))
    }

    @Test
    fun duplicateInputAndDanglingMateDoNotCreateWitnesses() {
        val input = graph()
        input.addEdge(0, normal, 1)
        input.addEdge(1, normal, 2)
        input.addEdge(4, TerminalInputLabel(Term("ob--lost")), 5)
        val summary = phase(true).parse(input)
        assertEquals(1, summary.graph.edges.getValue(0).size)
        assertEquals(2, summary.graph.edges.getValue(1).size)
        assertTrue(4 !in summary.graph.edges && 5 !in summary.graph.vertices)
        assertTrue(summary.graph.startVertices.isEmpty())
        assertEquals(2, input.edges.getValue(0).size)
    }

    @Test
    fun aChangedRowUsesEmissionOrderAndDropsTheTail() {
        val input = graph()
        input.addEdge(1, normal, 5)
        val out = phaseSupport(input) { emit ->
            emit(1, normal.terminal, 3)
            emit(1, normal.terminal, 3)
            emit(1, normal.terminal, 2)
        }
        assertEquals(listOf(3, 2), out.getEdges(1).map { it.targetVertex })
        assertEquals(setOf(1, 2, 3), out.vertices)
        val shorter = phaseSupport(graph()) { emit -> emit(1, normal.terminal, 2) }
        assertEquals(listOf(2), shorter.getEdges(1).map { it.targetVertex })
    }

    @Test
    fun mateFilteringKeepsBothSidesOfARejectedEdge() {
        val f = TerminalInputLabel(Term("ob--lost"))
        val input = graph()
        input.edges.getValue(1).add(1, Edge(f, 5))
        val old = phaseSupport(input) { emit ->
            for (edge in input.getEdges(1)) emit(1, edge.label.terminal, edge.targetVertex)
        }
        val newer = parseDyckComponent(old, DefaultTerminalFormat, CallBoundary.PARTIAL).third
        assertEquals(listOf(2, 3), newer.getEdges(1).map { it.targetVertex })
        newer.getEdges(1).clear()
        assertEquals(listOf(2, 5, 3), old.getEdges(1).map { it.targetVertex })
    }
}
