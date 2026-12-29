package correctness

import org.cfl_idr_with_gll.CallBoundary
import org.cfl_idr_with_gll.QueryPhase
import org.cfl_idr_with_gll.OddRows
import org.ucfs.input.CallLoopInputGraph
import kotlin.test.assertNull
import org.cfl_idr_with_gll.graph.parseDyckComponent
import org.cfl_idr_with_gll.models.Path
import org.cfl_idr_with_gll.terminal.DefaultTerminalFormat
import org.ucfs.input.InputGraph
import org.ucfs.input.TerminalInputLabel
import org.ucfs.rsm.symbol.Term
import kotlin.test.Test
import kotlin.test.assertEquals

private typealias RowGraph = InputGraph<Int, TerminalInputLabel>

class OddRowTest {
    private fun RowGraph.arc(a: Int, label: String, b: Int) {
        addVertex(a)
        addVertex(b)
        addEdge(a, TerminalInputLabel(Term(label)), b)
    }

    @Test
    fun agapiOpeningIsValidInTheOuterRuleButCannotStartAnOddBalancedSegment() {
        val g = RowGraph().apply {
            arc(4, "normal", 5)
            arc(5, "op--14063", 508)
        }
        val result = QueryPhase(setOf(4), setOf(5, 508), true, CallBoundary.PARTIAL, null).parse(g)
        assertEquals(setOf(Path(4, 5), Path(4, 508)), result.paths)
        assertEquals(g.edges, result.graph.edges)
        val rows = OddRows()
        val (calls, _, parsed) = parseDyckComponent(g, DefaultTerminalFormat, CallBoundary.PARTIAL, rows)
        assertEquals(listOf("14063"), calls)
        assertEquals(setOf(4), rows.possible(parsed))
        assertEquals(setOf(4), rows.possible(parsed, true))
    }

    private fun collect(g: RowGraph) = OddRows().also {
        parseDyckComponent(g, DefaultTerminalFormat, CallBoundary.PARTIAL, it)
    }

    @Test
    fun onlyARealReturnAllowsAnOpeningAndLongRowsCanBeSkipped() {
        val g = RowGraph().apply {
            arc(-5, "op--9", 1)
            arc(1, "normal", 2)
            arc(2, "ob--f", 3)
            arc(3, "cp--9", 4)
            arc(4, "cb--f", 5)
            arc(5, "reset", 6)
            arc(7, "cp--8", 6)
            arc(7, "op--09", 6)
        }
        val rows = collect(g)
        assertEquals(setOf(-5, 1, 2, 4), rows.possible(g))
        assertEquals(setOf(-5, 1, 2, 4, 7), rows.possible(g, true))
        g.removeEdge(3, TerminalInputLabel(Term("cp--9")), 4)
        assertEquals(setOf(1, 2, 4), collect(g).possible(g))
    }

    @Test
    fun transfersPackedEdgesAndNoCallsDisableFiltering() {
        val g = RowGraph().apply { arc(0, "reset", 1) }
        assertNull(collect(g).possible(g))
        g.arc(0, "cp--3", 1)
        assertNull(collect(g).possible(CallLoopInputGraph()))
        // Transfer labels are outside this parser dialect. Test the filter in isolation.
        val rows = collect(g)
        rows.record("put")
        assertNull(rows.possible(g))
    }

    @Test
    fun movedOpeningsAndDisappearingReturnsKeepTheOriginalSupport() {
        val sources = setOf(0)
        val targets = (1..8).toSet()
        val session = QueryPhase(sources, targets, true, CallBoundary.PARTIAL, null)
        for (low in 1..3) {
            val g = RowGraph().apply {
                for (i in low..3) {
                    arc(0, "normal", i)
                    arc(i, "op--s", 4)
                }
                arc(4, "normal", 5)
                arc(5, "ob--f", 6)
                if (low < 3) arc(6, "cp--s", 7)
                arc(7, "cb--f", 8)
                arc(6, "reset", 7)
            }
            val ref = CallLoopInputGraph()
            g.vertices.forEach(ref::addVertex)
            for ((u, edges) in g.edges) for (edge in edges) ref.addEdge(u, edge.label, edge.targetVertex)
            val expected = QueryPhase(sources, targets, true, CallBoundary.PARTIAL, null).parse(ref)
            val result = session.parse(g)
            assertEquals(expected.paths, result.paths)
            assertEquals(expected.graph.vertices, result.graph.vertices)
            assertEquals(expected.graph.edges.mapValues { it.value.toSet() }, result.graph.edges.mapValues { it.value.toSet() })
        }
    }
}
