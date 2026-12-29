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

    private fun DirectGraph.arrivals(x: Int, q: Int, count: Int = 64) {
        repeat(count) { arc(x, "op--$it", q) }
    }

    private fun candidate(count: Int = 64) = DirectGraph().apply {
        addStartVertex(0)
        arrivals(0, 1, count)
        arc(1, "cp--0", 2)
        arc(1, "cp--missing", 3)
    }

    @Test
    fun guardRequiresLargeGroupAndNoObservableCaller() {
        assertNull(DirectCaller.create(candidate(63)))
        assertNull(DirectCaller.create(CallLoopInputGraph()))
        assertNull(DirectCaller.create(candidate().apply { addStartVertex(1) }))
        for (incoming in listOf("normal", "reset", "ob--f", "cb--f")) {
            assertNull(DirectCaller.create(candidate().apply { arc(4, incoming, 1) }))
        }
        for (exit in listOf("normal", "put", "take", "pass", "ob--f", "cb--f")) {
            assertNull(DirectCaller.create(candidate().apply { arc(1, exit, 4) }))
        }
        val tail = candidate().apply {
            arc(1, "op--09", 4)
            arc(5, "cp--09", 6)
        }
        assertNull(DirectCaller.create(tail))
        tail.removeEdge(5, TerminalInputLabel(Term("cp--09")), 6)
        tail.arc(5, "cp--9", 6)
        assertNotNull(DirectCaller.create(tail))
        assertNull(DirectCaller.create(candidate().apply { repeat(3) { arc(it + 10, "op--0", 1) } }))
    }

    @Test
    fun returnSiteIsBoundBeforeCombiningArrivals() {
        val g = candidate().apply {
            arc(4, "op--else", 1)
            arc(1, "cp--else", 3)
            arc(0, "normal", 2)
            arc(1, "reset", 5)
        }
        val projected = assertNotNull(DirectCaller.create(g)).graph
        assertEquals(1, projected.getEdges(0).count { it.targetVertex == 2 })
        assertEquals(false, "4 normal 2" in triples(projected))
        assertEquals(false, "0 normal 3" in triples(projected))
        assertEquals(true, "4 normal 3" in triples(projected))
        assertEquals(setOf("1 reset 5"), triples(projected).filter { it.startsWith("1 ") }.toSet())
    }

    @Test
    fun compareSupportWhenLastMateDisappears() {
        val sources = setOf(0, 7)
        val targets = (1..6).toSet()
        val session = QueryPhase(sources, targets, true, CallBoundary.PARTIAL, null)
        val g = candidate().apply {
            arc(7, "op--other", 1)
            arc(1, "cp--other", 2)
            arc(1, "op--tail", 4)
            arc(4, "cp--tail", 5)
            arc(1, "reset", 6)
            arc(6, "cp--x", 5)
            arc(0, "normal", 2)
        }
        compare(g, session, sources, targets)
        g.removeEdge(4, TerminalInputLabel(Term("cp--tail")), 5)
        compare(g, session, sources, targets)
        g.removeEdge(0, TerminalInputLabel(Term("op--0")), 1)
        compare(g, session, sources, targets)
    }

    @Test
    fun parallelArrivalsCollapsePerPredecessor() {
        val g = candidate().apply { arc(4, "op--9", 1) }
        val projected = assertNotNull(DirectCaller.create(g)).graph
        assertEquals(setOf("0 normal 1", "4 normal 1", "0 normal 2"), triples(projected))
        assertEquals(1, projected.getEdges(0).count { it.targetVertex == 1 })
    }

    @Test
    fun nestedGroupsAndCyclesRestoreEvenUnrequestedOpenings() {
        val sources = setOf(0)
        val g = DirectGraph().apply {
            addStartVertex(0)
            arc(0, "ob--f", 1)
            arrivals(1, 2)
            repeat(64) { arc(2, "op--orphan$it", 3) }
            arc(3, "op--back", 2)
            arc(2, "cp--0", 4)
            arc(3, "cp--unmatched", 5)
            arc(3, "reset", 6)
            arc(6, "cb--f", 7)
        }
        val result = assertNotNull(DirectCaller.create(g)).graph
        assertEquals(setOf("1 normal 2", "2 normal 3", "3 normal 2", "1 normal 4",
            "0 ob--f 1", "3 reset 6", "6 cb--f 7"), triples(result))
        for (targets in listOf(setOf(7), (1..7).toSet())) {
            val session = QueryPhase(sources, targets, true, CallBoundary.PARTIAL, null)
            compare(g, session, sources, targets)
            val support = triples(session.parse(g).graph)
            assertEquals(64, support.count { it.startsWith("1 op--") })
            assertEquals(64, support.count { it.startsWith("2 op--") })
        }
    }

    @Test
    fun equivalentStartsAndNeutralChainRetainBothSourcesAndEveryOpening() {
        val sources = setOf(0, 1)
        val targets = (2..6).toSet()
        val g = DirectGraph().apply {
            for (s in sources) arc(s, "normal", 2)
            arc(2, "normal", 3)
            arc(3, "normal", 4)
            arrivals(4, 5)
            arc(5, "cp--0", 6)
        }
        val session = QueryPhase(sources, targets, true, CallBoundary.PARTIAL, null)
        compare(g, session, sources, targets)
        val answer = session.parse(g)
        assertEquals(10, answer.paths.size)
        assertEquals(triples(g), triples(answer.graph))
    }
}
