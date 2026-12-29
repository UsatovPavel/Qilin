package correctness

import org.cfl_idr_with_gll.CallBoundary
import org.cfl_idr_with_gll.QueryParser
import org.cfl_idr_with_gll.QueryPhase
import org.cfl_idr_with_gll.shareFieldHeads
import org.cfl_idr_with_gll.models.Path
import org.ucfs.input.CallLoopInputGraph
import org.ucfs.input.InputGraph
import org.ucfs.input.TerminalInputLabel
import org.ucfs.rsm.symbol.Term
import kotlin.test.Test
import kotlin.test.assertEquals

private typealias HeadGraph = InputGraph<Int, TerminalInputLabel>

class PrivateHeadsTest {
    private val sources = setOf(0, 1, 2)
    private val targets = (3..12).toSet()
    private fun beta() = QueryPhase(sources, targets, false, CallBoundary.PARTIAL, null)
    private fun HeadGraph.arc(a: Int, s: String, b: Int) = addEdge(a, TerminalInputLabel(Term(s)), b)
    private fun graph() = HeadGraph().apply {
        for (v in 0..12) addVertex(v)
        arc(0, "normal", 3)
        arc(1, "normal", 4)
        arc(2, "normal", 3)
        arc(3, "op--a", 5)
        arc(3, "op--c", 5)
        arc(4, "op--b", 5)
        arc(5, "normal", 5)
        arc(5, "normal", 6)
    }

    private fun snapshot(g: HeadGraph) = buildSet {
        for (u in g.vertices) for (e in g.getEdges(u)) add("$u ${e.label} ${e.targetVertex}")
    }

    @Test
    fun distinctHeadsKeepOwnAnswersAndShareTail() {
        val g = graph()
        val r = beta().parse(g)
        val expected = sources.flatMap { u ->
            listOf(if (u == 1) 4 else 3, 5, 6).map { Path(u, it) }
        }.toSet()
        assertEquals(expected, r.paths)
        assertEquals(snapshot(g), snapshot(r.graph))
        sources.forEach(g::addStartVertex)
        g.startVertices.remove(2)
        shareFieldHeads(g, sources, mapOf(0 to listOf(2)), QueryParser { _, _, _ -> })
        assertEquals(1, g.startVertices.size)
    }

    private fun check(g: HeadGraph, session: QueryPhase = beta()) {
        val original = CallLoopInputGraph()
        g.vertices.forEach(original::addVertex)
        for (v in g.vertices) for (e in g.getEdges(v)) original.addEdge(v, e.label, e.targetVertex)
        val expected = beta().parse(original)
        val got = session.parse(g)
        assertEquals(expected.paths, got.paths)
        assertEquals(expected.graph.vertices, got.graph.vertices)
        assertEquals(snapshot(expected.graph), snapshot(got.graph))
    }

    @Test
    fun twoPrivateCopyChainsAndAReset() {
        check(graph().apply {
            arc(3, "normal", 7)
            arc(4, "normal", 8)
            arc(7, "cp--a", 5)
            arc(8, "reset", 5)
        })
    }

    @Test
    fun firstReadCannotReplaceAWriteOrBorrowItsSupport() {
        check(graph().apply {
            arc(3, "cb--f", 8)
            arc(4, "cb--g", 8)
            arc(3, "ob--f", 9)
            arc(4, "ob--f", 9)
            arc(9, "cb--f", 10)
            arc(10, "ob--g", 11)
        })
        check(graph().apply {
            arc(3, "ob--f", 8)
            arc(4, "ob--g", 8)
            arc(8, "cb--f", 9)
            arc(8, "cb--g", 10)
        })
    }

    @Test
    fun incomingEdgesCanDisappearBetweenPhases() {
        val session = beta()
        check(graph().apply { arc(6, "normal", 4) }, session)
        check(graph(), session)
        check(graph().apply { arc(6, "normal", 0) }, session)
    }

    @Test
    fun firstAssignmentGroupsRestoreOnlyTheirOwnReceivers() {
        val g = graph().apply {
            arc(1, "normal", 7)
            arc(7, "cp--d", 5)
            arc(7, "normal", 8)
        }
        check(g)
        val r = beta().parse(g)
        assertEquals(setOf(4, 5, 6, 7, 8), r.paths.filter { it.source == 1 }.map { it.target }.toSet())
        assertEquals(setOf(3, 5, 6), r.paths.filter { it.source == 2 }.map { it.target }.toSet())
        assertEquals(snapshot(g), snapshot(r.graph))
    }
}
