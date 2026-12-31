package correctness

import org.cfl_idr_with_gll.CallBoundary
import org.cfl_idr_with_gll.QueryPhase
import org.cfl_idr_with_gll.firstFields
import org.ucfs.input.InputGraph
import org.ucfs.input.TerminalInputLabel
import org.ucfs.rsm.symbol.Term
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotSame
import kotlin.test.assertSame
import kotlin.test.assertTrue

class FullSupportQueryTest {
    private val g = InputGraph<Int, TerminalInputLabel>()

    private fun edge(x: Int, label: String, y: Int) {
        g.addVertex(x)
        g.addVertex(y)
        g.addEdge(x, TerminalInputLabel(Term(label)), y)
    }

    private fun count() = g.edges.values.sumOf { it.size }

    @Test
    fun fullGroupedBetaReusesOnlyOwnedGraph() {
        edge(0, "normal", 1)
        edge(0, "normal", 2)
        edge(1, "ob--f", 3)
        edge(2, "ob--f", 3)
        edge(3, "cb--f", 4)
        val starts = setOf(0)
        val caller = firstFields(g, starts, g.vertices)!!
        assertNotSame(g, caller.graph)
        val owned = firstFields(g, starts, g.vertices, true)!!
        assertEquals(caller.paths, owned.paths)
        assertSame(g, owned.graph)
    }

    @Test
    fun duplicateInputIsDeduplicated() {
        repeat(2) { edge(0, "normal", 1) }
        val result = firstFields(g, setOf(0), g.vertices, true)!!
        assertNotSame(g, result.graph)
        assertEquals(1, result.graph.getEdges(0).size)
        assertEquals(2, count())
    }

    @Test
    fun unsupportedLeafInsideFieldIsNotAnAcceptedEnd() {
        edge(0, "normal", 1)
        edge(1, "ob--f", 2)
        edge(2, "cb--f", 3)
        edge(2, "normal", 4)
        val result = QueryPhase(setOf(0), g.vertices, true, CallBoundary.PARTIAL, null).parse(g)
        assertFalse(4 in result.graph.vertices)
        assertTrue(3 in result.graph.vertices)
        assertEquals(4, count())
    }

    @Test
    fun filterUnpairedEdgeAndIsolatedVertexBeforeReusingSupport() {
        edge(0, "normal", 1)
        edge(1, "normal", 2)
        edge(2, "ob--missing", 3)
        g.addVertex(99)
        g.addStartVertex(99)
        val phase = QueryPhase(setOf(0), g.vertices, false, CallBoundary.PARTIAL, null)
        val result = phase.parse(g)
        assertEquals(setOf(0, 1, 2), result.graph.vertices)
        assertTrue(result.graph.startVertices.isEmpty())
        result.graph.edges.clear()
        assertEquals(3, count())
        assertEquals(setOf(99), g.startVertices)
    }
}
