package correctness

import org.cfl_idr_with_gll.*
import org.cfl_idr_with_gll.models.Path
import org.ucfs.input.CallLoopInputGraph
import org.ucfs.input.InputGraph
import org.ucfs.input.TerminalInputLabel
import org.ucfs.rsm.symbol.Term
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertIs

private typealias OuterGraph = InputGraph<Int, TerminalInputLabel>

class OuterQueryTest {
    private fun OuterGraph.link(u: Int, label: String, v: Int) {
        addVertex(u)
        addVertex(v)
        addEdge(u, TerminalInputLabel(Term(label)), v)
    }

    private fun check(g: OuterGraph, s: Set<Int>, t: Set<Int>, want: Set<Path<Int>>) {
        val actual = getQueryMRWithPartialCalls(g, s, t)
        assertEquals(want, actual)
        assertEquals(actual, want)
        assertEquals(want.hashCode(), actual.hashCode())
        assertEquals(want.sourcesByTarget(), actual.sourcesByTarget())
        assertEquals(want, getQueryMRWithPartialCalls(g, s, t) { })
    }

    @Test
    fun onlyTheStartIsInsideAndAllTargetsAreOutside() {
        val g = OuterGraph()
        g.link(-4, "op--9", 1)
        g.link(1, "reset", 2)
        g.link(2, "normal", 1)
        g.link(2, "ob--f", 3)
        g.link(4, "normal", 5)
        g.link(5, "normal", 4)
        assertEquals(setOf(-4), outerCore(g, setOf(-4)))
        check(g, setOf(-4), setOf(1, 2, 3, 5), setOf(Path(-4, 1), Path(-4, 2)))
    }

    @Test
    fun packedTransferAndClosingDestinationStayInside() {
        val g = OuterGraph()
        g.link(0, "op--9", 1)
        g.link(1, "put", 2)
        g.link(2, "take", 3)
        g.link(3, "cp--1", 4)
        g.link(4, "pass", 5)
        g.link(5, "normal", 6)
        g.link(6, "normal", 7)
        g.link(7, "normal", 7)
        assertEquals((0..5).toSet(), outerCore(g, setOf(0)))
        check(g, setOf(0), setOf(6, 7), setOf(Path(0, 6), Path(0, 7)))
    }

    @Test
    fun noInteriorAnswersStillKeepsIsolatedSources() {
        val g = OuterGraph()
        g.link(0, "op--1", 1)
        g.link(1, "cp--2", 2)
        g.link(2, "normal", 3)
        g.link(8, "normal", 3)
        assertEquals(setOf(0, 1, 2, 8), outerCore(g, setOf(0, 8)))
        check(g, setOf(0, 8), setOf(0, 3, 8), setOf(Path(8, 3)))
    }

    @Test
    fun querySelectionDoesNotLimitWhichPrefixesSurvive() {
        val g = OuterGraph()
        g.link(0, "ob--f", 1)
        g.link(1, "cb--f", 2)
        g.link(2, "normal", Int.MAX_VALUE)
        g.link(5, "normal", 2)
        assertEquals(setOf(0, 1, 2, 5), outerCore(g, setOf(0, 5)))
        check(g, setOf(0, 5), setOf(Int.MAX_VALUE), setOf(Path(0, Int.MAX_VALUE), Path(5, Int.MAX_VALUE)))
    }

    @Test
    fun mergeBeforeIntersectionPreservesIndependentWitnesses() {
        val graph = OuterGraph()
        graph.link(3, "normal", 5)
        graph.link(4, "op--9", 5)
        val plan = OuterPlan(graph, setOf(1, 2, 3, 4))
        val alpha = QueryPaths.Builder().apply { add(1, 3); add(2, 4) }.build()
        val beta = QueryPaths.Builder().apply { add(2, 3); add(1, 4) }.build()
        val answers = plan.recover(linkedSetOf(1, 2), alpha, beta).answers(setOf(3, 4, 5))
        assertEquals(setOf(Path(1, 5), Path(2, 5)), answers)
    }

    @Test
    fun doNotSplitAnAlreadyStableGraph() {
        val graph = OuterGraph()
        graph.link(0, "normal", 1)
        val paths = getQueryMRWithPartialCalls(graph, setOf(0), setOf(1))
        assertIs<QueryPaths>(paths)
        assertEquals(setOf(Path(0, 1)), paths)
    }

    @Test
    fun retargetBothSessionsWhenBetaDropsAnUnmatchedWrite() {
        val g = OuterGraph()
        g.link(0, "op--1", 4)
        g.link(4, "ob--f", 4)
        g.link(2, "cb--f", 2)
        g.link(4, "cp--1", 7)
        g.link(7, "normal", 5)
        g.link(8, "normal", 6)
        g.link(6, "op--9", 5)
        val starts = setOf(0, 8)
        val ends = setOf(5)
        val paths = getQueryMRWithPartialCalls(g, starts, ends)
        assertIs<OuterPaths>(paths)
        check(g, starts, ends, setOf(Path(0, 5), Path(8, 5)))
    }

    @Test
    fun rejectImplicitAdjacencyIncomingStartsAndUnknownLabels() {
        val g = OuterGraph()
        g.link(0, "normal", 1)
        assertNull(outerCore(g, setOf(1)))
        g.link(1, "future", 2)
        assertNull(outerCore(g, setOf(0)))
        val packed = CallLoopInputGraph()
        packed.link(0, "normal", 1)
        assertNull(outerCore(packed, setOf(0)))
    }
}
