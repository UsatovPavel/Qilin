package correctness

import org.cfl_idr_with_gll.CallBoundary
import org.cfl_idr_with_gll.NeutralCopies
import org.cfl_idr_with_gll.QueryPhase
import org.cfl_idr_with_gll.QueryPhaseStats
import org.cfl_idr_with_gll.models.Path
import org.cfl_idr_with_gll.planStarts
import org.ucfs.input.CallLoopInputGraph
import org.ucfs.input.InputGraph
import org.ucfs.input.TerminalInputLabel
import org.ucfs.rsm.symbol.Term
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull

private typealias HeadGraph = InputGraph<Int, TerminalInputLabel>

class BetaHeadsTest {
    private val sources = setOf(0, 1, 2)
    private fun HeadGraph.arc(a: Int, b: Int, label: String = "normal") =
        addEdge(a, TerminalInputLabel(Term(label)), b)

    private fun graph(two: Boolean = true) = HeadGraph().apply {
        for (v in 0..10) addVertex(v)
        arc(0, 3)
        arc(1, 3)
        arc(2, 4)
        if (two) arc(2, 5)
        arc(4, 3)
        arc(3, 6, "ob--f")
        arc(6, 3, "cb--f")
        arc(6, 7, "cb--f")
        arc(3, 8)
        arc(8, 9)
        arc(7, 10, "reset")
    }

    private fun edges(g: HeadGraph) = buildSet {
        for (v in g.vertices) for (e in g.getEdges(v)) add("$v ${e.label} ${e.targetVertex}")
    }

    @Test
    fun onlyShiftUnambiguousPhysicalAssignments() {
        val plan = planStarts(graph(), sources, true)
        assertEquals(mapOf(0 to listOf(1)), plan.groups)
        assertEquals(mapOf(3 to 0), plan.heads)
        assertEquals(mapOf(3 to 0, 4 to 2), planStarts(graph(false), sources, true).heads)
        assertEquals(mapOf(3 to 0), planStarts(graph(), setOf(0), true).heads)
        assertEquals(emptyMap(), planStarts(graph(), sources, false).heads)
        assertEquals(emptyMap(), planStarts(graph(), sources + 3, true).heads)
        assertEquals(emptyMap(), planStarts(graph().apply { arc(7, 0) }, setOf(0), true).heads)
        assertEquals(emptyMap(), planStarts(HeadGraph().apply { arc(7, 8, "reset") }, setOf(7), true).heads)
        val opaque = CallLoopInputGraph().apply { arc(0, 1) }
        assertEquals(emptyMap(), planStarts(opaque, setOf(0), true).heads)
    }

    @Test
    fun onlyAReceiverSelfPairCanWitnessTheClosedFieldCycle() {
        val input = HeadGraph().apply {
            for (v in 0..2) addVertex(v)
            arc(0, 1)
            arc(1, 2, "ob--f")
            arc(2, 1, "cb--f")
        }
        val result = QueryPhase(setOf(0), setOf(1), false, CallBoundary.PARTIAL, null).parse(input)
        assertEquals(setOf(Path(0, 1)), result.paths)
        assertEquals(edges(input), edges(result.graph))
    }

    @Test
    fun aSingleProjectedAssignmentRestoresAllPhysicalSiblings() {
        val input = HeadGraph().apply {
            for (v in 0..5) addVertex(v)
            arc(0, 1)
            arc(0, 2)
            arc(1, 3, "ob--f")
            arc(2, 3, "ob--f")
            arc(3, 4, "cb--f")
            arc(2, 5)
        }
        val starts = setOf(0)
        val ends = (1..5).toSet()
        val copies = assertNotNull(NeutralCopies.create(input, starts, true, ends))
        val root = copies.graph.getEdges(0).single().targetVertex
        assertEquals(mapOf(root to 0), planStarts(copies.graph, starts, true).heads)
        val result = QueryPhase(starts, ends, false, CallBoundary.PARTIAL, null).parse(input)
        assertEquals(setOf(1, 2, 4, 5).map { Path(0, it) }.toSet(), result.paths)
        assertEquals(edges(input), edges(result.graph))
    }

    @Test
    fun fieldCycleAndHiddenEndsSurviveSingleTargetQueries() {
        for (v in listOf(3, 9, 5, 10)) {
            val input = graph()
            val stats = mutableListOf<QueryPhaseStats>()
            val result = QueryPhase(sources, setOf(v), false, CallBoundary.PARTIAL, stats::add).parse(input)
            val owners = if (v == 5) setOf(2) else sources
            assertEquals(owners.map { Path(it, v) }.toSet(), result.paths)
            assertEquals(sources, stats.single().starts)
            assertEquals(edges(input), edges(result.graph))
        }
    }

    @Test
    fun removingAnAlternativeRebuildsHeadsWithoutChangingSupport() {
        for (ends in listOf((3..10).toSet(), setOf(5), setOf(9))) {
            val session = QueryPhase(sources, ends, false, CallBoundary.PARTIAL, null)
            for (input in listOf(graph(), graph(false))) {
                val reference = CallLoopInputGraph()
                input.vertices.forEach(reference::addVertex)
                for (v in input.vertices) for (e in input.getEdges(v)) {
                    reference.addEdge(v, e.label, e.targetVertex)
                }
                val expected = QueryPhase(sources, ends, false, CallBoundary.PARTIAL, null).parse(reference)
                val actual = session.parse(input)
                assertEquals(expected.paths, actual.paths)
                assertEquals(edges(expected.graph), edges(actual.graph))
                assertEquals(expected.graph.vertices, actual.graph.vertices)
            }
        }
    }
}
