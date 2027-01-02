package correctness.fields

import org.cfl_idr_with_gll.CallBoundary
import org.cfl_idr_with_gll.QueryPhase
import org.cfl_idr_with_gll.refinement.fields.pruneFieldMiddles
import org.ucfs.input.CallLoopInputGraph
import org.ucfs.input.InputGraph
import org.ucfs.input.TerminalInputLabel
import org.ucfs.rsm.symbol.Term
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertSame
import kotlin.test.assertTrue

private typealias MiddleGraph = InputGraph<Int, TerminalInputLabel>

class FieldClosureTest {
    private val sources = setOf(0)
    private fun MiddleGraph.arc(x: Int, label: String, y: Int) {
        addVertex(x)
        addVertex(y)
        addEdge(x, TerminalInputLabel(Term(label)), y)
    }

    private fun arcs(g: MiddleGraph) = g.edges.flatMap { (u, edges) ->
        edges.map { Triple(u, it.label.toString(), it.targetVertex) }
    }.toSet()

    private fun checked(g: MiddleGraph): MiddleGraph {
        val old = arcs(g)
        val filtered = pruneFieldMiddles(g, sources)
        assertEquals(old, arcs(g))
        assertEquals(g.vertices, filtered.vertices)
        fun beta(input: MiddleGraph) =
            QueryPhase(sources, g.vertices, false, CallBoundary.PARTIAL, null).parsePlain(input)
        val before = beta(g)
        val after = beta(filtered)
        assertEquals(before.paths, after.paths)
        assertEquals(arcs(before.graph), arcs(after.graph))
        return filtered
    }

    @Test
    fun onlyMatchingBasesKeepBothReadsAndAllWriters() {
        val g = MiddleGraph().apply {
            arc(0, "ob--f", 1)
            arc(0, "normal", 2)
            arc(2, "ob--f", 1)
            arc(1, "cb--f", 3)
            arc(1, "reset", 4)
            arc(4, "op--p", 5)
            arc(5, "cp--q", 6)
            arc(6, "cb--f", 7)
            arc(6, "cb--f", 8)
            arc(0, "ob--f", 9)
            arc(9, "cp--q", 10)
            arc(0, "cb--other", 11)
        }
        val kept = arcs(checked(g))
        assertEquals(arcs(g).filter { it.third !in 9..11 }.toSet(), kept)
    }

    @Test
    fun cyclicAssumptionDoesNotProveItsOwnMiddle() {
        val g = MiddleGraph().apply {
            arc(0, "ob--f", 1)
            arc(1, "normal", 2)
            arc(2, "ob--f", 1)
            arc(3, "cb--f", 4)
            arc(4, "normal", 3)
        }
        assertTrue(arcs(checked(g)).isEmpty())
    }

    @Test
    fun transfersOnlyCrossCompletedFieldBlocks() {
        val g = MiddleGraph().apply {
            arc(0, "ob--a", 1)
            arc(1, "pass", 2)
            arc(2, "cb--a", 3)
            arc(0, "ob--b", 4)
            arc(4, "put", 5)
            arc(5, "take", 6)
            arc(6, "cb--b", 7)
            arc(0, "pass", 8)
            arc(8, "put", 9)
            arc(9, "take", 10)
            arc(10, "ob--c", 11)
            arc(11, "cb--c", 12)
        }
        assertEquals(arcs(g).filter { it.third >= 8 }.toSet(), arcs(checked(g)))
    }

    private fun nested(depth: Int) = MiddleGraph().apply {
        for (i in 0 until depth) {
            arc(i, "ob--$i", i + 1)
            arc(2 * depth - i - 1, "cb--$i", 2 * depth - i)
        }
        arc(0, "ob--absent", 100)
    }

    @Test
    fun missingOneRequiredPairRejectsTheEntireProposal() {
        val g = nested(3)
        assertSame(g, pruneFieldMiddles(g, sources, 2))
        assertEquals(6, arcs(checked(g)).size)
        val deep = nested(4)
        assertSame(deep, checked(deep))
    }

    @Test
    fun noPartialResultOnUnsupportedGraphOrBudgetExhaustion() {
        val g = nested(2)
        assertSame(g, pruneFieldMiddles(g, sources, maxBits = 0))
        val packed = CallLoopInputGraph()
        packed.arc(0, "ob--f", 1)
        assertSame(packed, pruneFieldMiddles(packed, sources))
        g.arc(1, "unknown", 2)
        assertSame(g, pruneFieldMiddles(g, sources))
    }
}
