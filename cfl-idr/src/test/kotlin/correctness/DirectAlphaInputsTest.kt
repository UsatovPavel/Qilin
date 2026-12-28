package correctness

import org.cfl_idr_with_gll.*
import org.ucfs.input.InputGraph
import org.ucfs.input.TerminalInputLabel
import org.ucfs.rsm.symbol.Term
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

private typealias AlphaGraph = InputGraph<Int, TerminalInputLabel>

class DirectAlphaInputsTest {
    private data class Arc(val from: Int, val label: String, val to: Int)
    private val sources = setOf(0, 1)
    private val targets = (2..12).toSet()
    private val common = listOf(
        Arc(0, "normal", 2), Arc(0, "ob--f", 3), Arc(1, "normal", 2),
        Arc(2, "op--7", 4), Arc(2, "op--7", 5),
        Arc(3, "op--7", 4), Arc(3, "op--7", 5),
        Arc(5, "op--8", 6), Arc(6, "cb--f", 7)
    )

    private fun graph(edges: List<Arc>, opaque: Boolean = false): AlphaGraph {
        val g = if (opaque) object : AlphaGraph() {} else AlphaGraph()
        for (v in 0..12) g.addVertex(v)
        sources.forEach(g::addStartVertex)
        for ((u, l, v) in edges) g.addEdge(u, TerminalInputLabel(Term(l)), v)
        return g
    }

    private fun arcs(g: AlphaGraph) = g.edges.flatMap { (u, es) ->
        es.map { Arc(u, it.label.toString(), it.targetVertex) }
    }.toSet()

    private fun reference(edges: List<Arc>) =
        QueryPhase(sources, targets, true, CallBoundary.PARTIAL, null).parse(graph(edges, true))

    @Test
    fun identicalAnswersStillNeedDifferentSupportAcrossAMismatchedReturn() {
        val edges = common + listOf(Arc(4, "cp--9", 8), Arc(8, "cb--f", 9))
        val ref = reference(edges)
        val answers = ref.paths.groupBy({ it.target }, { it.source }).mapValues { it.value.toSet() }
        assertEquals(sources, answers[4])
        assertEquals(sources, answers[5])
        assertTrue(Arc(3, "op--7", 5) in arcs(ref.graph))
        assertFalse(Arc(3, "op--7", 4) in arcs(ref.graph))
        QueryParser { core, _, _ -> assertTrue(core.vertices.containsAll(setOf(4, 5))) }
            .directAlphaInputs(targets).parse(graph(edges), { _, _ -> }, { _, _, _ -> })
    }

    @Test
    fun oneFieldSuffixFromBothMembersRestoresEveryOriginalIncomingEdge() {
        val edges = common + listOf(Arc(4, "reset", 8), Arc(8, "cb--f", 9))
        val answers = mutableSetOf<Pair<Int, Int>>()
        val support = mutableSetOf<Arc>()
        val parser = QueryParser { core, pair, emit ->
            assertEquals(1, core.vertices.intersect(setOf(4, 5)).size)
            val ref = reference(arcs(core).toList())
            for (p in ref.paths) pair(p.source, p.target)
            for ((u, es) in ref.graph.edges) for (edge in es) emit(u, edge.label.terminal, edge.targetVertex)
        }
        parser.directAlphaInputs(targets).parse(graph(edges), { u, v -> assertTrue(answers.add(u to v)) },
            { u, label, v -> assertTrue(support.add(Arc(u, label.toString(), v))) })
        val ref = reference(edges)
        assertTrue(Arc(3, "op--7", 4) in arcs(ref.graph))
        assertTrue(Arc(3, "op--7", 5) in arcs(ref.graph))
        assertEquals(ref.paths.map { it.source to it.target }.toSet(), answers)
        assertEquals(arcs(ref.graph), support)
    }

    @Test
    fun matchingDisplayTextIsNotAFieldCertificate() {
        val g = graph(common)
        g.addEdge(4, TerminalInputLabel(Term(StringBuilder("cb--f"))), 9)
        QueryParser { core, _, _ -> assertTrue(core.vertices.containsAll(setOf(4, 5))) }
            .directAlphaInputs(targets).parse(g, { _, _ -> }, { _, _, _ -> })
    }

    @Test
    fun representativeChangesAcrossPhasesWithEquivalentStartsAndCopies() {
        val entries = listOf(Arc(0, "normal", 2), Arc(1, "normal", 2), Arc(2, "normal", 3))
        val twins = (4..6).flatMap { v ->
            listOf(Arc(3, "op--7", v), Arc(3, "op--8", v), Arc(v, "ob--f", 9))
        }
        val edges = entries + twins + Arc(9, "cb--f", 10)
        val parser = QueryPhase(sources, targets, true, CallBoundary.PARTIAL, null)
        for ((i, current) in listOf(edges, edges - Arc(3, "op--8", 4), edges).withIndex()) {
            val raw = graph(current)
            val groups = equivalentStarts(raw, sources)
            assertEquals(1, groups.size)
            val projection = requireNotNull(NeutralCopies.create(raw, sources, false)).graph
            assertFalse(3 in projection.vertices)
            for (others in groups.values) projection.startVertices.removeAll(others)
            QueryParser { core, _, _ ->
                val expected = if (i == 1) setOf(4, 5) else setOf(4)
                assertEquals(expected, core.vertices.intersect(setOf(4, 5, 6)))
            }.directAlphaInputs(targets).parse(projection, { _, _ -> }, { _, _, _ -> })
            val got = parser.parse(graph(current))
            val ref = reference(current)
            assertEquals(ref.paths, got.paths)
            assertEquals(arcs(ref.graph), arcs(got.graph))
        }
    }

    @Test
    fun transferDoesNotCompleteAnOddFieldPrefix() {
        for (split in listOf(
            listOf(Arc(4, "pass", 8)),
            listOf(Arc(4, "put", 11), Arc(11, "take", 8))
        )) {
            val edges = common + split + Arc(8, "cb--f", 9)
            val ref = reference(edges)
            assertFalse(Arc(3, "op--7", 4) in arcs(ref.graph))
            assertTrue(Arc(3, "op--7", 5) in arcs(ref.graph))
            QueryParser { core, _, _ -> assertTrue(core.vertices.containsAll(setOf(4, 5))) }
                .directAlphaInputs(targets).parse(graph(edges), { _, _ -> }, { _, _, _ -> })
        }
    }

    @Test
    fun privateHubOutsideTargetsRetainsBothTransferEdgesAndRealGroups() {
        val real = targets - 11
        val put = Arc(2, "put", 11)
        val take = Arc(11, "take", 3)
        val edges = common + listOf(Arc(4, "cb--f", 8), put, take)
        val g = graph(edges)
        assertTrue(completeAlphaTargets(g, real))
        assertFalse(completeAlphaTargets(graph(edges + Arc(11, "normal", 5)), real))
        QueryParser { core, _, _ ->
            assertTrue(11 in core.vertices)
            assertEquals(1, core.vertices.intersect(setOf(4, 5)).size)
            assertTrue(arcs(core).containsAll(setOf(put, take)))
        }.directAlphaInputs(real).parse(g, { _, _ -> }, { _, _, _ -> })
        val got = QueryPhase(sources, real, true, CallBoundary.PARTIAL, null).parse(g)
        val ref = QueryPhase(sources, real, true, CallBoundary.PARTIAL, null).parse(graph(edges, true))
        assertEquals(ref.paths, got.paths)
        assertTrue(arcs(got.graph).containsAll(setOf(put, take)))
        assertEquals(arcs(ref.graph), arcs(got.graph))
        assertFalse(got.paths.any { it.target == 11 })
    }

    @Test
    fun neverMergeTechnicalPositionsEvenWithAFieldSuffix() {
        val real = (2..10).toSet()
        val edges = common + listOf(
            Arc(4, "cb--f", 8), Arc(2, "cp--9", 11), Arc(2, "cp--9", 12),
            Arc(11, "op--7", 6), Arc(12, "op--8", 6)
        )
        val g = graph(edges)
        val parser = QueryParser { core, _, _ ->
            assertTrue(core.vertices.containsAll(setOf(11, 12)))
            assertEquals(1, core.vertices.intersect(setOf(4, 5)).size)
        }
        assertTrue(completeAlphaTargets(g, real))
        assertFalse(completeAlphaTargets(g, real - 6))
        parser.directAlphaInputs(real).parse(g, { _, _ -> }, { _, _, _ -> })
        val result = QueryPhase(sources, real, true, CallBoundary.PARTIAL, null).parse(g)
        val ref = QueryPhase(sources, real, true, CallBoundary.PARTIAL, null).parse(graph(edges, true))
        assertEquals(ref.paths, result.paths)
        assertEquals(arcs(ref.graph), arcs(result.graph))
    }

    @Test
    fun parallelLabelsCyclesAndChangingRepresentatives() {
        val rng = Random(97)
        val labels = listOf("op--7", "cp--7", "normal", "ob--f", "cb--f", "reset")
        val parallel = listOf(Arc(2, "op--8", 4), Arc(2, "op--8", 5))
        val cycle = listOf(Arc(5, "normal", 4), Arc(5, "normal", 5))
        val base = common + parallel + cycle + Arc(4, "cb--f", 9)
        repeat(72) {
            val more = List(12) {
                val v = rng.nextInt(2, 11)
                Arc(rng.nextInt(13), labels.random(rng), if (v >= 4) v + 2 else v)
            }
            val parser = QueryPhase(sources, targets, true, CallBoundary.PARTIAL, null)
            for (edges in listOf(base + more, base - parallel.first(), common, base)) {
                val got = parser.parse(graph(edges))
                val ref = reference(edges)
                assertEquals(ref.paths, got.paths)
                assertEquals(ref.graph.vertices, got.graph.vertices)
                assertEquals(arcs(ref.graph), arcs(got.graph))
            }
        }
    }
}
