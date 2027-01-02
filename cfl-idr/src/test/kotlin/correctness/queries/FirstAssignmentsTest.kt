package correctness.queries

import org.cfl_idr_with_gll.CallBoundary
import org.cfl_idr_with_gll.QueryPhase
import org.cfl_idr_with_gll.models.Path
import org.cfl_idr_with_gll.refinement.NeutralCopies
import org.ucfs.input.CallLoopInputGraph
import org.ucfs.input.InputGraph
import org.ucfs.input.TerminalInputLabel
import org.ucfs.rsm.symbol.Term
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull

private typealias AssignmentGraph = InputGraph<Int, TerminalInputLabel>

class FirstAssignmentsTest {
    private val sources = setOf(0, 1)
    private val targets = (2..10).toSet()
    private fun AssignmentGraph.arc(a: Int, b: Int, label: String = "normal") =
        addEdge(a, TerminalInputLabel(Term(label)), b)

    private fun graph() = AssignmentGraph().apply {
        (sources + targets).forEach(::addVertex)
        for (v in 2..5) arc(0, v)
        arc(2, 6)
        arc(3, 7)
        arc(6, 8, "ob--f")
        arc(7, 8, "ob--f")
        arc(7, 8, "ob--g")
        arc(8, 8)
        arc(8, 9, "cb--f")
        arc(4, 10, "reset")
        arc(1, 10)
    }

    private fun edges(g: AssignmentGraph) = buildSet {
        for (v in g.vertices) for (e in g.getEdges(v)) add("$v ${e.label} ${e.targetVertex}")
    }

    @Test
    fun firstStepsShareOneReceiverAndPreserveDifferentLabels() {
        val reduced = assertNotNull(NeutralCopies.create(graph(), sources, false, targets)).graph
        val first = reduced.getEdges(0).single().targetVertex
        val projected = edges(reduced).filter { it.startsWith("$first ") }.toSet()
        assertEquals(setOf("$first ob--f 8", "$first ob--g 8", "$first reset 10"), projected)
    }

    @Test
    fun eachPhysicalWriteAndItsOwnPrefixReturnToBeta() {
        val input = graph()
        input.arc(9, 9, "cb--g")
        val beta = QueryPhase(sources, targets, false, CallBoundary.PARTIAL, null).parse(input)
        val paths = (listOf(2, 3, 4, 5, 6, 7, 9, 10).map { Path(0, it) } + Path(1, 10)).toSet()
        assertEquals(paths, beta.paths)
        assertEquals(edges(input) - setOf("7 ob--g 8", "9 cb--g 9"), edges(beta.graph))
    }

    @Test
    fun incomingEdgesAndPartialQueriesPreventSharing() {
        fun count(g: AssignmentGraph, ends: Set<Int> = targets): Int =
            assertNotNull(NeutralCopies.create(g, sources, false, ends)).graph.getEdges(0).size
        assertEquals(4, count(graph(), targets - 5))
        assertEquals(4, count(graph().apply { arc(9, 0) }))
        assertEquals(2, count(graph().apply { arc(1, 2) }))
        assertEquals(4, count(graph().apply { for (v in 2..4) arc(1, v) }))
    }

    @Test
    fun shrinkingGroupsKeepSeparateObjectsAndAllWitnesses() {
        val starts = sources + 11
        for (alpha in listOf(true, false)) {
            val session = QueryPhase(starts, targets, alpha, CallBoundary.PARTIAL, null)
            for (low in 2..5) {
                val input = AssignmentGraph().apply {
                    (starts + targets).forEach(::addVertex)
                    for (v in low..5) arc(0, v)
                    arc(1, 10)
                    arc(11, 10)
                    arc(2, 6)
                    arc(3, 7)
                    arc(6, 8, "ob--f")
                    arc(7, 8, "ob--f")
                    arc(8, 8)
                    arc(8, 9, "cb--f")
                    arc(4, 10, "reset")
                }
                // Opaque adjacency disables both copy folding and start sharing.
                val original = CallLoopInputGraph()
                input.vertices.forEach(original::addVertex)
                for (v in input.vertices) for (e in input.getEdges(v)) {
                    original.addEdge(v, e.label, e.targetVertex)
                }
                val expected = QueryPhase(starts, targets, alpha, CallBoundary.PARTIAL, null).parse(original)
                val result = session.parse(input)
                assertEquals(expected.paths, result.paths)
                assertEquals(expected.graph.vertices, result.graph.vertices)
                assertEquals(edges(expected.graph), edges(result.graph))
            }
        }
    }
}
