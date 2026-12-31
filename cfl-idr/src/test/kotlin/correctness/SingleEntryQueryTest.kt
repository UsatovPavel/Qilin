package correctness

import org.cfl_idr_with_gll.CallBoundary
import org.cfl_idr_with_gll.QueryPhase
import org.cfl_idr_with_gll.QuerySummary
import org.cfl_idr_with_gll.SingleEntries
import org.cfl_idr_with_gll.models.Path
import org.ucfs.input.InputGraph
import org.ucfs.input.TerminalInputLabel
import org.ucfs.rsm.symbol.Term
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

private typealias EntryGraph = InputGraph<Int, TerminalInputLabel>

class SingleEntryQueryTest {
    private val g = EntryGraph().apply { addStartVertex(0) }

    private fun edge(x: Int, label: String, y: Int) {
        g.addVertex(x)
        g.addVertex(y)
        g.addEdge(x, TerminalInputLabel(Term(label)), y)
    }

    private fun edges(graph: EntryGraph) = graph.edges.flatMap { (u, list) ->
        list.map { Triple(u, it.label.toString(), it.targetVertex) }
    }.toSet()

    private fun phase(targets: Set<Int> = g.vertices) =
        QueryPhase(g.startVertices, targets, true, CallBoundary.PARTIAL, null)

    private fun compare(candidate: QueryPhase = phase(), targets: Set<Int> = g.vertices): QuerySummary {
        val before = edges(g)
        val plain = phase(targets).parsePlain(g)
        val result = candidate.parse(g)
        assertEquals(plain.paths.toSet(), result.paths.toSet())
        assertEquals(edges(plain.graph), edges(result.graph))
        assertEquals(before, edges(g))
        return result
    }

    @Test
    fun onlyOneOfTwoUnacceptedReceiversCanContinue() {
        edge(0, "ob--f", 1)
        edge(1, "op--5233", 2)
        edge(1, "op--5233", 3)
        edge(2, "cb--f", 4)
        assertEquals(4, assertNotNull(SingleEntries.create(g)).graph.vertices.size)
        val got = compare()
        assertEquals(setOf(Path(0, 4)), got.paths)
        assertEquals(edges(g) - Triple(1, "op--5233", 3), edges(got.graph))
        val hidden = compare(phase(setOf(1)), setOf(1))
        assertTrue(hidden.paths.isEmpty())
        assertEquals(edges(got.graph), edges(hidden.graph))
    }

    @Test
    fun finalMembersAndSharedContinuationsKeepEveryOriginal() {
        edge(0, "normal", 1)
        edge(1, "op--1", 2)
        edge(1, "op--1", 3)
        edge(1, "op--1", 4)
        edge(2, "cp--1", 5)
        edge(3, "cp--1", 5)
        assertEquals(4, assertNotNull(SingleEntries.create(g)).graph.vertices.size)
        val got = compare(phase(setOf(5)), setOf(5))
        assertEquals(setOf(Path(0, 5)), got.paths)
        assertEquals(edges(g), edges(got.graph))
    }

    @Test
    fun contextsAreDistinctAndDeletingAnExitChangesSupport() {
        g.addStartVertex(-1)
        edge(-1, "op--09", 1)
        edge(0, "op--9", 1)
        edge(1, "cp--9", 2)
        edge(1, "cp--9", 3)
        edge(2, "ob--x", 4)
        edge(3, "ob--x", 5)
        edge(4, "cb--x", 6)
        assertNotNull(SingleEntries.create(g))
        val active = phase()
        val first = compare(active)
        assertTrue(Path(0, 6) in first.paths)
        assertFalse(Path(-1, 6) in first.paths)
        g.removeEdge(4, TerminalInputLabel(Term("cb--x")), 6)
        assertFalse(Path(0, 6) in compare(active).paths)
        edge(5, "cb--x", 6)
        assertTrue(Path(0, 6) in compare(active).paths)
        edge(1, "cp--09", 3)
        assertNull(SingleEntries.create(g))
        assertTrue(Path(-1, 6) in compare(active).paths)
    }

    @Test
    fun adjacentGroupsCannotSpliceTheirPrefixes() {
        edge(0, "ob--f", 1)
        edge(1, "op--3", 2)
        edge(1, "op--3", 3)
        edge(2, "op--4", 4)
        edge(2, "op--4", 5)
        edge(5, "cb--f", 6)
        assertEquals(6, assertNotNull(SingleEntries.create(g)).graph.vertices.size)
        val got = compare()
        assertFalse(Triple(1, "op--3", 3) in edges(got.graph))
        assertFalse(Triple(2, "op--4", 4) in edges(got.graph))
    }

    @Test
    fun excludeStartsIncomingCyclesDirectionAndSiteChanges() {
        edge(0, "op--1", 1)
        edge(0, "op--1", 2)
        edge(1, "op--1", 3)
        edge(1, "op--01", 4)
        edge(1, "cp--1", 5)
        edge(1, "op--1", 6)
        edge(2, "op--1", 6)
        assertNull(SingleEntries.create(g))
        edge(1, "op--1", 7)
        assertNotNull(SingleEntries.create(g))
        edge(3, "normal", 0)
        assertNull(SingleEntries.create(g))
        assertNull(SingleEntries.create(object : EntryGraph() {}))
    }

    @Test
    fun parityCombinesDifferentFieldSignsButOnlyProductiveMembersContribute() {
        edge(0, "normal", 1)
        edge(1, "ob--f", 2)
        edge(1, "cb--g", 2)
        edge(1, "cb--g", 3)
        edge(1, "ob--g", 4)
        edge(2, "cb--f", 5)
        edge(3, "ob--g", 6)
        assertEquals(5, assertNotNull(SingleEntries.create(g)).graph.vertices.size)
        val got = compare()
        assertTrue(Path(0, 5) in got.paths && Path(0, 6) in got.paths)
        assertEquals(edges(g) - Triple(1, "ob--g", 4), edges(got.graph))
    }
}
