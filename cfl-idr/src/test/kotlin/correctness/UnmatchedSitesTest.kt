package correctness

import org.cfl_idr_with_gll.CallBoundary
import org.cfl_idr_with_gll.CallRoles
import org.cfl_idr_with_gll.NeutralCopies
import org.cfl_idr_with_gll.QueryPhase
import org.cfl_idr_with_gll.models.Path
import org.ucfs.input.CallLoopInputGraph
import org.ucfs.input.InputGraph
import org.ucfs.input.TerminalInputLabel
import org.ucfs.rsm.symbol.Term
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

private typealias SiteGraph = InputGraph<Int, TerminalInputLabel>

class UnmatchedSitesTest {
    private val sources = setOf(0)
    private val ends = (1..8).toSet()
    private fun SiteGraph.arc(a: Int, s: String, b: Int) = addEdge(a, TerminalInputLabel(Term(s)), b)
    private fun graph() = SiteGraph().apply { for (v in 0..8) addVertex(v) }
    private fun phase() = QueryPhase(sources, ends, true, CallBoundary.PARTIAL, null)
    private fun edges(g: SiteGraph) = buildSet {
        for (u in g.vertices) for (e in g.getEdges(u)) add("$u ${e.label} ${e.targetVertex}")
    }

    @Test
    fun parallelUnmatchedSitesShareOneTransitionPerSign() {
        val g = graph().apply {
            arc(0, "cp--a", 1)
            arc(0, "cp--b", 1)
            arc(1, "op--c", 2)
            arc(1, "op--d", 2)
            arc(2, "normal", 3)
        }
        val roles = assertNotNull(CallRoles.create(g, listOf("a", "b", "c", "d")))
        assertEquals(listOf("a", "c"), roles.calls)
        val projection = assertNotNull(NeutralCopies.create(g, sources, false, ends, roles.replacements)).graph
        assertEquals(2, edges(projection).size)
        assertEquals(edges(g), edges(phase().parse(g).graph))
    }

    @Test
    fun arrivalsAndDeparturesStayDistinctEvenAroundRealPairs() {
        val g = graph().apply {
            arc(0, "op--a", 1)
            arc(0, "op--b", 1)
            arc(1, "op--p", 2)
            arc(2, "cp--p", 3)
            arc(3, "cp--c", 4)
            arc(3, "cp--d", 4)
            arc(3, "reset", 5)
            arc(5, "cp--d", 6)
        }
        val r = phase().parse(g)
        assertTrue(Path(0, 4) !in r.paths)
        assertTrue(Path(0, 6) in r.paths)
        assertEquals(edges(g) - setOf("3 cp--c 4", "3 cp--d 4"), edges(r.graph))
    }

    @Test
    fun deletingOriginsAndAddingAMateUpdatesTheSession() {
        val session = phase()
        fun input(vararg names: String) = graph().apply {
            for (name in names) arc(0, "op--$name", 1)
            arc(1, "cp--z", 2)
        }
        for (g in listOf(input("a", "b"), input("b"), input("a"))) {
            assertEquals(setOf(Path(0, 1)), session.parse(g).paths)
            assertEquals(edges(g) - "1 cp--z 2", edges(session.parse(g).graph))
        }
        val paired = input("b").apply { arc(1, "cp--b", 3) }
        val result = session.parse(paired)
        assertEquals(setOf(Path(0, 1), Path(0, 3)), result.paths)
        assertEquals(setOf("0 op--b 1", "1 cp--b 3"), edges(result.graph))
    }

    @Test
    fun sharedArgumentsAndLateDerivationsRestoreEveryOrigin() {
        val g = graph().apply {
            arc(0, "cp--x", 1)
            arc(0, "cp--y", 1)
            arc(0, "cp--x", 2)
            arc(1, "normal", 3)
            arc(2, "normal", 3)
            arc(3, "op--a", 4)
            arc(3, "op--b", 4)
            arc(4, "op--p", 5)
            arc(5, "cp--p", 6)
        }
        val result = phase().parse(g)
        assertEquals(edges(g), edges(result.graph))
        assertEquals((1..6).map { Path(0, it) }.toSet(), result.paths)
    }

    @Test
    fun virtualMatesKeepTheirNames() {
        val g = CallLoopInputGraph()
        for (v in 0..2) g.addVertex(v)
        g.arc(0, "op--1", 1)
        g.arc(0, "op--2", 1)
        g.addCallLoops(1, false, java.util.BitSet().apply { set(2) })
        g.arc(1, "cp--3", 2)
        assertEquals(null, CallRoles.create(g, listOf("1", "2", "3")))
        assertTrue(Path(0, 2) in phase().parse(g).paths)
    }

    @Test
    fun switchingToOpaqueInputCanRestoreAnEarlierSite() {
        val session = phase()
        fun input(g: SiteGraph, call: Boolean) = g.apply {
            for (v in 0..2) addVertex(v)
            arc(0, "normal", 1)
            if (call) arc(1, "op--a", 2)
        }
        val original = session.parse(input(SiteGraph(), true))
        assertEquals(setOf(Path(0, 1)), session.parse(input(CallLoopInputGraph(), false)).paths)
        val again = session.parse(input(CallLoopInputGraph(), true))
        assertEquals(original.paths, again.paths)
        assertEquals(edges(original.graph), edges(again.graph))
    }
}
