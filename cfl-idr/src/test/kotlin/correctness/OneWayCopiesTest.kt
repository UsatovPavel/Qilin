package correctness

import org.cfl_idr_with_gll.CallBoundary
import org.cfl_idr_with_gll.NeutralCopies
import org.cfl_idr_with_gll.QueryPhase
import org.cfl_idr_with_gll.models.Path
import org.ucfs.input.CallLoopInputGraph
import org.ucfs.input.InputGraph
import org.ucfs.input.TerminalInputLabel
import org.ucfs.rsm.symbol.Term
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

private typealias CopyInput = InputGraph<Int, TerminalInputLabel>

class OneWayCopiesTest {
    private val sources = setOf(0)
    private fun CopyInput.arc(a: Int, label: String, b: Int) {
        addVertex(a)
        addVertex(b)
        addEdge(a, TerminalInputLabel(Term(label)), b)
    }

    private fun path(vararg labels: String) = CopyInput().apply {
        arc(0, "normal", 1)
        labels.forEachIndexed { i, label -> arc(i + 1, label, i + 2) }
    }

    private fun reduced(g: CopyInput) =
        NeutralCopies.create(g, sources, false)?.graph?.vertices ?: g.vertices

    private fun edges(g: CopyInput) = g.vertices.flatMap { u ->
        g.getEdges(u).map { Triple(u, it.label.terminal, it.targetVertex) }
    }.groupingBy { it }.eachCount()

    private fun compare(g: CopyInput, session: QueryPhase, targets: Set<Int>) {
        val original = CallLoopInputGraph()
        g.vertices.forEach(original::addVertex)
        for (u in g.vertices) for (e in g.getEdges(u)) original.addEdge(u, e.label, e.targetVertex)
        val expected = QueryPhase(sources, targets, true, CallBoundary.PARTIAL, null).parse(original)
        val result = session.parse(g)
        assertEquals(expected.paths, result.paths)
        assertEquals(edges(expected.graph), edges(result.graph))
    }

    @Test
    fun freeReturnsAndCallsFoldOnlyOnTheirOwnSideOfReset() {
        val g = path("cp--1", "cp--2", "normal", "op--3", "reset", "cp--4", "op--5")
        assertEquals(setOf(0, 1, 6), reduced(g))
        val targets = setOf(2, 5, 8)
        compare(g, QueryPhase(sources, targets, true, CallBoundary.PARTIAL, null), targets)
    }

    @Test
    fun adjacentConflictsAndNestedCallsRemainVisible() {
        val g = path("op--a", "op--b", "cp--c", "cp--a")
        assertEquals(g.vertices, reduced(g))
        val session = QueryPhase(sources, setOf(5), true, CallBoundary.PARTIAL, null)
        assertFalse(Path(0, 5) in session.parse(g).paths)
        assertTrue(Path(0, 5) in session.parse(path("op--a", "op--b", "cp--b", "cp--a")).paths)
    }

    @Test
    fun transitOnlyCopyRestoresItsPhysicalLabel() {
        val g = path("ob--f", "op--x", "cb--f")
        assertEquals(setOf(0, 1, 2, 4), reduced(g))
        val session = QueryPhase(sources, setOf(4), true, CallBoundary.PARTIAL, null)
        compare(g, session, setOf(4))
        assertEquals(edges(g), edges(session.parse(g).graph))
    }

    @Test
    fun laterRemovalChangesEligibilityWithoutLosingWitnesses() {
        val targets = setOf(2, 3, 4)
        val session = QueryPhase(sources, targets, true, CallBoundary.PARTIAL, null)
        val full = path("op--x", "normal", "cp--y").apply { arc(3, "normal", 2) }
        compare(full, session, targets)
        val shorter = path("op--x", "normal")
        assertEquals(setOf(0, 1), reduced(shorter))
        compare(shorter, session, targets)
    }

    @Test
    fun deletingOnlyTheConflictingReturnRelocatesTheResetEdge() {
        val targets = setOf(3, 4)
        val session = QueryPhase(sources, targets, true, CallBoundary.PARTIAL, null)
        val full = path("op--x", "reset").apply { arc(2, "cp--y", 4) }
        assertEquals(full.vertices, reduced(full))
        compare(full, session, targets)
        val shorter = path("op--x", "reset")
        val folded = requireNotNull(NeutralCopies.create(shorter, sources, false))
        val expected = path().apply { arc(1, "reset", 3) }
        assertEquals(edges(expected), edges(folded.graph))
        compare(shorter, session, targets)
        assertEquals(edges(shorter), edges(session.parse(shorter).graph))
    }

    @Test
    fun unknownLabelsDisableExtraFolding() {
        val g = path("op--x", "other")
        assertEquals(g.vertices, reduced(g))
    }

    @Test
    fun fieldsDoNotBreakCallsAndMultipleInputsPreventFolding() {
        val g = path("op--x", "ob--f", "cb--f", "cp--y")
        assertEquals(g.vertices, reduced(g))
        val multi = path("op--x").apply { arc(1, "op--z", 2) }
        assertEquals(multi.vertices, reduced(multi))
        val cycle = path("normal").apply { arc(3, "op--x", 4); arc(4, "op--y", 3) }
        assertTrue(reduced(cycle).containsAll(setOf(3, 4)))
    }
}
