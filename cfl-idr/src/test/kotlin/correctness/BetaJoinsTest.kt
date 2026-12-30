package correctness

import org.cfl_idr_with_gll.CallBoundary
import org.cfl_idr_with_gll.NeutralCopies
import org.cfl_idr_with_gll.QueryPhase
import org.cfl_idr_with_gll.models.Path
import org.ucfs.input.InputGraph
import org.ucfs.input.TerminalInputLabel
import org.ucfs.rsm.symbol.Term
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

private typealias JoinGraph = InputGraph<Int, TerminalInputLabel>

class BetaJoinsTest {
    private fun JoinGraph.link(u: Int, label: String, v: Int) {
        addVertex(u)
        addVertex(v)
        addEdge(u, TerminalInputLabel(Term(label)), v)
    }

    private fun diamond() = JoinGraph().apply {
        link(0, "ob--f", 1)
        link(1, "op--a", 2)
        link(1, "normal", 3)
        link(2, "normal", 4)
        link(3, "cp--b", 4)
        link(4, "cb--f", 5)
    }

    @Test
    fun bothBranchesSupportAnExitEvenWhenTheJoinIsNotAnAnswer() {
        val g = diamond()
        val targets = (1..5).toSet()
        val beta = QueryPhase(setOf(0), targets, false, CallBoundary.PARTIAL, null).parse(g)
        assertTrue(Path(0, 5) in beta.paths)
        assertFalse(Path(0, 4) in beta.paths)
        assertEquals(g.edges.mapValues { it.value.toSet() }, beta.graph.edges.mapValues { it.value.toSet() })
        val copies = NeutralCopies.create(g, setOf(0), true, targets)
        assertEquals(1, copies?.roots?.get(4))
    }

    @Test
    fun otherEntriesAndFieldEdgesBlockTheMerge() {
        val g = diamond()
        g.link(6, "normal", 4)
        assertFalse(4 in NeutralCopies.create(g, setOf(0, 6), true)?.roots.orEmpty())
        val field = diamond()
        field.link(2, "ob--g", 4)
        assertFalse(4 in NeutralCopies.create(field, setOf(0), true)?.roots.orEmpty())
        assertFalse(4 in NeutralCopies.create(diamond(), setOf(0), false)?.roots.orEmpty())
    }

    private fun compare(g: JoinGraph, sources: Set<Int>, targets: Set<Int>, phase: QueryPhase) {
        // A graph subclass selects the original path without neutral-copy folding.
        val raw = object : JoinGraph() {}
        for (v in g.vertices) raw.addVertex(v)
        for ((u, edges) in g.edges) for (edge in edges) raw.addEdge(u, edge.label, edge.targetVertex)
        val expected = QueryPhase(sources, targets, false, CallBoundary.PARTIAL, null).parse(raw)
        val actual = phase.parse(g)
        assertEquals(expected.paths, actual.paths)
        assertEquals(expected.graph.vertices, actual.graph.vertices)
        assertEquals(expected.graph.edges.mapValues { it.value.toSet() }, actual.graph.edges.mapValues { it.value.toSet() })
    }

    @Test
    fun parallelCallsAreRestoredEvenWithoutSingleParentTrees() {
        val g = JoinGraph().apply {
            link(0, "ob--f", 1)
            link(1, "op--a", 2)
            link(1, "op--b", 2)
            link(1, "op--b", 2)
            link(2, "cb--f", 3)
        }
        val sources = setOf(0)
        val ends = setOf(3)
        assertEquals(1, NeutralCopies.create(g, sources, true, ends)?.roots?.get(2))
        compare(g, sources, ends, QueryPhase(sources, ends, false, CallBoundary.PARTIAL, null))
    }

    @Test
    fun nestedJoinsRebindExistingDescendantsAfterAnExternalInputDisappears() {
        val g = diamond().apply {
            link(4, "normal", 6)
            link(2, "op--b", 7)
            link(6, "normal", 7)
            link(7, "cp--c", 8)
            link(8, "cb--f", 9)
            link(10, "normal", 4)
        }
        val sources = setOf(0, 10)
        val targets = setOf(5, 9)
        val phase = QueryPhase(sources, targets, false, CallBoundary.PARTIAL, null)
        compare(g, sources, targets, phase)
        assertFalse(7 in NeutralCopies.create(g, sources, true, targets)?.roots.orEmpty())
        g.edges.remove(10)
        val copies = NeutralCopies.create(g, sources, true, targets)
        for (v in listOf(4, 6, 7, 8)) assertEquals(1, copies?.roots?.get(v))
        compare(g, sources, targets, phase)
    }

    @Test
    fun cyclesAndLateNonNeutralInputsKeepTheOriginalBranchPoint() {
        for (label in listOf("normal", "reset", "ob--f", "cb--f")) {
            val g = diamond().apply { link(4, label, 2) }
            val sources = setOf(0)
            val targets = setOf(5)
            val roots = NeutralCopies.create(g, sources, true, targets)?.roots.orEmpty()
            assertFalse(2 in roots)
            assertFalse(4 in roots)
            compare(g, sources, targets, QueryPhase(sources, targets, false, CallBoundary.PARTIAL, null))
        }
        val loop = diamond().apply { link(4, "normal", 4) }
        assertFalse(4 in NeutralCopies.create(loop, setOf(0), true)?.roots.orEmpty())
    }

    @Test
    fun onlyBranchesReachingTheUsedExitAreRestored() {
        val g = diamond().apply {
            link(1, "normal", 6)
            link(2, "normal", 7)
            link(6, "cp--q", 7)
        }
        val beta = QueryPhase(setOf(0), setOf(5), false, CallBoundary.PARTIAL, null)
        val result = beta.parse(g)
        assertEquals(setOf(Path(0, 5)), result.paths)
        assertFalse(6 in result.graph.vertices)
        assertFalse(7 in result.graph.vertices)
        assertEquals(diamond().edges.mapValues { it.value.toSet() }, result.graph.edges.mapValues { it.value.toSet() })
    }

    @Test
    fun firstAssignmentsCanShareAJoinOnlyWithFullCoverage() {
        val g = JoinGraph().apply {
            link(0, "normal", 1)
            link(0, "normal", 2)
            link(1, "op--a", 3)
            link(2, "cp--b", 3)
            link(3, "normal", 4)
        }
        val sources = setOf(0)
        val targets = (1..4).toSet()
        val copies = NeutralCopies.create(g, sources, true, targets)
        assertTrue((copies?.roots?.get(3) ?: -1) in setOf(1, 2))
        assertFalse(3 in NeutralCopies.create(g, sources, true, setOf(4))?.roots.orEmpty())
        for (ends in listOf(targets, setOf(4))) {
            compare(g, sources, ends, QueryPhase(sources, ends, false, CallBoundary.PARTIAL, null))
        }
    }

    @Test
    fun acceptedRootRestoresUnrequestedJoinWithNoOutgoingEdges() {
        val g = JoinGraph().apply {
            link(0, "normal", 1)
            link(1, "normal", 2)
            link(1, "op--a", 2)
        }
        val sources = setOf(0)
        val ends = setOf(1)
        assertEquals(1, NeutralCopies.create(g, sources, true, ends)?.roots?.get(2))
        val beta = QueryPhase(sources, ends, false, CallBoundary.PARTIAL, null)
        val result = beta.parse(g)
        assertEquals(setOf(Path(0, 1)), result.paths)
        assertEquals(g.edges.mapValues { it.value.toSet() }, result.graph.edges.mapValues { it.value.toSet() })
    }

    @Test
    fun aBlockedJoinCanItselfBeTheOnlyEntryToAnotherJoin() {
        val g = JoinGraph().apply {
            link(0, "normal", 1)
            link(6, "normal", 2)
            link(1, "op--a", 3)
            link(2, "cp--b", 3)
            link(3, "normal", 4)
            link(3, "op--c", 5)
            link(4, "normal", 5)
        }
        val sources = setOf(0, 6)
        val ends = setOf(3, 5)
        val roots = NeutralCopies.create(g, sources, true, ends)?.roots.orEmpty()
        assertFalse(3 in roots)
        assertEquals(3, roots[5])
        val beta = QueryPhase(sources, ends, false, CallBoundary.PARTIAL, null)
        compare(g, sources, ends, beta)
        assertEquals(setOf(Path(0, 3), Path(0, 5), Path(6, 3), Path(6, 5)), beta.parse(g).paths)
    }

    @Test
    fun aJoinMayNotBringPutAndTakeTogether() {
        for (middle in listOf(2, 8)) {
            val g = JoinGraph().apply {
                link(0, "put", 4)
                link(4, "normal", middle)
                link(4, "op--a", middle)
                link(middle, "take", 9)
            }
            val sources = setOf(0)
            val ends = setOf(9)
            assertFalse(middle in NeutralCopies.create(g, sources, true, ends)?.roots.orEmpty())
            val beta = QueryPhase(sources, ends, false, CallBoundary.PARTIAL, null)
            compare(g, sources, ends, beta)
            assertFalse(Path(0, 9) in beta.parse(g).paths)
        }
    }

    @Test
    fun randomDiamondsAndShrinkingInputsMatchUnfoldedBeta() {
        val labels = listOf("normal", "reset", "op--a", "cp--b", "ob--f", "cb--f")
        repeat(100) { seed ->
            val r = Random(seed)
            val g = diamond()
            repeat(8) { g.link(r.nextInt(8), labels.random(r), r.nextInt(8)) }
            val sources = setOf(0, 6)
            val ends = if (seed % 2 == 0) setOf(5) else (1..7).toSet()
            val beta = QueryPhase(sources, ends, false, CallBoundary.PARTIAL, null)
            compare(g, sources, ends, beta)
            g.edges.remove(6)
            compare(g, sources, ends, beta)
        }
    }
}
