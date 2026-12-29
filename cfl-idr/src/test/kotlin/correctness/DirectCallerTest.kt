package correctness

import org.cfl_idr_with_gll.CallBoundary
import org.cfl_idr_with_gll.DirectCaller
import org.cfl_idr_with_gll.QueryPhase
import org.ucfs.input.CallLoopInputGraph
import org.ucfs.input.InputGraph
import org.ucfs.input.TerminalInputLabel
import org.ucfs.rsm.symbol.Term
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull

private typealias DirectGraph = InputGraph<Int, TerminalInputLabel>

class DirectCallerTest {
    private fun DirectGraph.arc(a: Int, label: String, b: Int) {
        addVertex(a)
        addVertex(b)
        addEdge(a, TerminalInputLabel(Term(label)), b)
    }

    private fun triples(g: DirectGraph) = buildSet {
        for (u in g.vertices) for (edge in g.getEdges(u)) add("$u ${edge.label} ${edge.targetVertex}")
    }

    @Test
    fun onlyMatchedOpeningsBecomeDirectSteps() {
        val g = DirectGraph().apply {
            addStartVertex(0)
            arc(0, "op--a", 1)
            arc(2, "op--b", 1)
            arc(1, "cp--a", 3)
            arc(1, "cp--c", 4)
        }
        val parsed = assertNotNull(DirectCaller.create(g)).graph
        assertEquals(setOf("0 op--a 1", "2 op--b 1", "0 normal 3"), triples(parsed))
    }

    @Test
    fun startsExtraIncomingEdgesAndLargeProductsPreventRewriting() {
        for (incoming in listOf("normal", "reset", "put", "take", "pass", "ob--f", "cb--f", "op--a")) {
            val g = DirectGraph().apply {
                addStartVertex(0)
                arc(0, "op--a", 1)
                arc(2, incoming, 1)
                arc(1, "cp--a", 3)
            }
            assertNull(DirectCaller.create(g))
        }
        val start = DirectGraph().apply {
            addStartVertex(1)
            arc(0, "op--a", 1)
            arc(1, "cp--a", 3)
        }
        assertNull(DirectCaller.create(start))
        assertNull(DirectCaller.create(CallLoopInputGraph()))
    }

    private fun compare(g: DirectGraph, session: QueryPhase, sources: Set<Int>, targets: Set<Int>) {
        val original = CallLoopInputGraph()
        g.vertices.forEach(original::addVertex)
        for ((u, edges) in g.edges) for (e in edges) original.addEdge(u, e.label, e.targetVertex)
        val expected = QueryPhase(sources, targets, true, CallBoundary.PARTIAL, null).parse(original)
        val actual = session.parse(g)
        assertEquals(expected.paths, actual.paths)
        assertEquals(expected.graph.vertices, actual.graph.vertices)
        assertEquals(triples(expected.graph), triples(actual.graph))
    }

    @Test
    fun existingAssignmentAndChangingOriginsKeepTheirOwnWitnesses() {
        val sources = setOf(0, 1)
        val targets = (2..7).toSet()
        val session = QueryPhase(sources, targets, true, CallBoundary.PARTIAL, null)
        for (last in 4 downTo 2) {
            val g = DirectGraph().apply {
                (sources + targets).forEach(::addVertex)
                for (s in sources) arc(s, "ob--x", 2)
                for (q in 3..4) {
                    arc(2, "op--a", q)
                    if (q <= last) arc(q, "cp--a", 5)
                }
                arc(2, "normal", 5)
                arc(5, "cb--x", 6)
                arc(6, "normal", 7)
            }
            if (last > 2) {
                val projected = assertNotNull(DirectCaller.create(g)).graph
                assertEquals(1, projected.getEdges(2).count { it.targetVertex == 5 })
            }
            compare(g, session, sources, targets)
        }
    }

    @Test
    fun restoreFirstAssignmentsAndIntermediateTargets() {
        val sources = setOf(0)
        val targets = (1..6).toSet()
        val session = QueryPhase(sources, targets, true, CallBoundary.PARTIAL, null)
        for (last in 3 downTo 1) {
            val g = DirectGraph().apply {
                (sources + targets).forEach(::addVertex)
                for (v in 1..last) {
                    arc(0, "normal", v)
                    arc(v, "op--a", 4)
                }
                arc(4, "cp--a", 5)
                arc(5, "normal", 6)
            }
            compare(g, session, sources, targets)
        }
    }

    @Test
    fun returnToTheSourceCreatesThenLosesASelfLoop() {
        val sources = setOf(0)
        val targets = setOf(1)
        val session = QueryPhase(sources, targets, true, CallBoundary.PARTIAL, null)
        val g = DirectGraph().apply {
            addStartVertex(0)
            arc(0, "op--a", 1)
            arc(1, "cp--a", 0)
        }
        assertEquals(setOf("0 op--a 1", "0 normal 0"), triples(assertNotNull(DirectCaller.create(g)).graph))
        compare(g, session, sources, targets)
        assertEquals(triples(g), triples(session.parse(g).graph))
        g.removeEdge(1, TerminalInputLabel(Term("cp--a")), 0)
        compare(g, session, sources, targets)
        assertEquals(setOf("0 op--a 1"), triples(session.parse(g).graph))
    }
}
