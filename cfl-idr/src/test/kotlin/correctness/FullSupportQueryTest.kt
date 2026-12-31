package correctness

import org.cfl_idr_with_gll.CallBoundary
import org.cfl_idr_with_gll.NeutralCopies
import org.cfl_idr_with_gll.QueryParser
import org.cfl_idr_with_gll.QueryPaths
import org.cfl_idr_with_gll.equivalentStarts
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

    private fun projected(starts: Set<Int>, accepted: Set<Int>, repeats: Int = 1): InputGraph<Int, TerminalInputLabel> {
        val copies = requireNotNull(NeutralCopies.create(g, starts, false, g.vertices))
        val groups = equivalentStarts(g, starts)
        groups.values.forEach { copies.graph.startVertices.removeAll(it) }
        var runs = 0
        val parser = QueryParser { input, pair, emit ->
            runs++
            for (end in accepted) pair(input.startVertices.first(), end)
            for ((x, edges) in input.edges) {
                if (x in starts && x !in input.startVertices) continue
                for (e in edges) repeat(repeats) { emit(x, e.label.terminal, e.targetVertex) }
            }
        }
        val support = copies.expand(parser, g.vertices, QueryPaths.Builder(), groups, g)
        assertEquals(1, runs)
        return support
    }

    @Test
    fun fullSupportThroughDuplicateStartsAndMultipleOrigins() {
        edge(0, "normal", 2)
        edge(1, "normal", 2)
        for (x in 3..40) {
            edge(2, "normal", x)
            edge(x, "ob--f", 41)
        }
        edge(41, "cb--f", 42)
        val support = projected(setOf(0, 1), setOf(2, 42), 2)
        assertSame(g, support)
        assertTrue(support.startVertices.isEmpty())
    }

    @Test
    fun allVisibleKeysCannotJustifyAHiddenLeaf() {
        edge(0, "normal", 1)
        edge(1, "ob--a", 2)
        edge(2, "cb--a", 3)
        edge(2, "normal", 4)
        val support = projected(setOf(0), setOf(1, 3))
        assertNotSame(g, support)
        assertFalse(4 in support.vertices)
        assertEquals(3, support.edges.values.sumOf { it.size })
    }

    @Test
    fun repeatedSiblingEdgeFallsBackAndRestoresOriginalSource() {
        edge(0, "normal", 1)
        edge(0, "normal", 2)
        repeat(2) { edge(2, "ob--a", 3) }
        edge(3, "cb--a", 4)
        val support = projected(setOf(0), setOf(1, 2, 4))
        assertNotSame(g, support)
        assertEquals(setOf(1, 2), support.getEdges(0).map { it.targetVertex }.toSet())
        assertEquals(1, support.getEdges(2).size)
        assertEquals(5, count())
    }
}
