package correctness

import org.cfl_idr_with_gll.NeutralCopies
import org.cfl_idr_with_gll.CallBoundary
import org.cfl_idr_with_gll.PhaseAlphabet
import org.cfl_idr_with_gll.QueryPhase
import org.cfl_idr_with_gll.models.Path
import org.ucfs.input.CallLoopInputGraph
import java.util.BitSet
import org.ucfs.input.InputGraph
import org.ucfs.input.TerminalInputLabel
import org.ucfs.rsm.symbol.Term
import kotlin.test.Test
import kotlin.test.assertEquals

private typealias PhaseInput = InputGraph<Int, TerminalInputLabel>

class PhaseAlphabetTest {
    private fun PhaseInput.arc(a: Int, label: String, b: Int) {
        addVertex(a)
        addVertex(b)
        addEdge(a, TerminalInputLabel(Term(label)), b)
    }

    @Test
    fun betaSharesParallelCallsAndAssignmentsButKeepsReset() {
        val g = PhaseInput().apply {
            arc(0, "op--a", 1)
            arc(0, "cp--b", 1)
            arc(0, "normal", 1)
            arc(0, "reset", 1)
        }
        val mapped = NeutralCopies.create(g, setOf(0), true, setOf(1), PhaseAlphabet.calls())?.graph ?: g
        assertEquals(listOf("normal", "reset"), mapped.getEdges(0).map { it.label.toString() }.sorted())
    }

    private val sources = setOf(0, 1)
    private val targets = setOf(2, 3, 4)
    private fun phase(alpha: Boolean) = QueryPhase(sources, targets, alpha, CallBoundary.PARTIAL, null)

    private fun support(graph: PhaseInput) = buildSet {
        for ((u, edges) in graph.edges) for (edge in edges) add(Triple(u, edge.label, edge.targetVertex))
    }

    @Test
    fun betaRestoresOnlyRemainingCallSitesWhenProjectedGraphDoesNotChange() {
        val session = phase(false)
        val g = PhaseInput().apply {
            for (s in sources) arc(s, "normal", 2)
            arc(2, "op--a", 3)
            arc(2, "cp--b", 3)
            arc(2, "normal", 3)
            arc(3, "normal", 4)
        }
        for (remove in listOf("op--a", "cp--b", "normal")) {
            val result = session.parse(g)
            assertEquals(sources.flatMap { u -> targets.map { v -> Path(u, v) } }.toSet(), result.paths)
            assertEquals(support(g), support(result.graph))
            g.removeEdge(2, TerminalInputLabel(Term(remove)), 3)
        }
    }

    @Test
    fun alphaKeepsCurrentFieldOriginsAfterLosingTheFirstFieldId() {
        val g = PhaseInput().apply {
            for (f in listOf("x", "y")) {
                arc(0, "ob--$f", 2)
                arc(2, "cb--$f", 3)
            }
        }
        val mapped = NeutralCopies.create(g, setOf(0), false, targets, PhaseAlphabet.fields(listOf("x", "y")))
        assertEquals(2, support(checkNotNull(mapped).graph).size)
        val session = phase(true)
        for (f in listOf("x", "y")) {
            val result = session.parse(g)
            assertEquals(setOf(Path(0, 3)), result.paths)
            assertEquals(support(g), support(result.graph))
            g.removeEdge(0, TerminalInputLabel(Term("ob--$f")), 2)
            g.removeEdge(2, TerminalInputLabel(Term("cb--$f")), 3)
        }
    }

    @Test
    fun unpairedFieldsAreRemovedBeforeProjectionAndCallsStillMatchInAlpha() {
        val g = PhaseInput().apply {
            arc(0, "op--a", 2)
            arc(1, "op--b", 2)
            arc(2, "cp--a", 3)
            arc(3, "ob--missing", 4)
        }
        val left = phase(true).parse(g)
        assertEquals(setOf(Path(0, 2), Path(1, 2), Path(0, 3)), left.paths)
        val right = phase(false).parse(g)
        assertEquals(left.paths.toSet() + Path(1, 3), right.paths)
        g.removeEdge(3, TerminalInputLabel(Term("ob--missing")), 4)
        assertEquals(support(g), support(left.graph))
        assertEquals(support(g), support(right.graph))
    }

    @Test
    fun packedInputsRebuildTheGrammarAndRetainBothMasks() {
        val g = PhaseInput().apply {
            arc(0, "op--1", 2)
            arc(2, "cp--1", 3)
        }
        val packed = CallLoopInputGraph().apply {
            arc(0, "op--2", 2)
            arc(2, "cp--2", 3)
            addCallLoops(0, true, BitSet().apply { set(2) })
            addCallLoops(3, false, BitSet().apply { set(2) })
        }
        for (alpha in listOf(true, false)) {
            val session = phase(alpha)
            for (input in listOf(g, packed, g)) {
                val expected = phase(alpha).parse(input)
                val result = session.parse(input)
                assertEquals(expected.paths, result.paths)
                assertEquals(support(expected.graph), support(result.graph))
                if (input === packed) {
                    val ref = expected.graph as CallLoopInputGraph
                    val actual = result.graph as CallLoopInputGraph
                    for (v in input.vertices) for (open in listOf(true, false)) {
                        assertEquals(ref.callSites(v, open), actual.callSites(v, open))
                    }
                }
            }
        }
    }

    @Test
    fun aNarrowerPackedPassDoesNotForgetTheInitialAlphabet() {
        val full = PhaseInput().apply {
            arc(0, "normal", 2)
            arc(2, "op--1", 3)
        }
        val narrow = CallLoopInputGraph().apply { arc(0, "normal", 2) }
        val restored = CallLoopInputGraph().apply {
            arc(0, "normal", 2)
            arc(2, "op--1", 3)
        }
        for (alpha in listOf(true, false)) {
            val session = phase(alpha)
            for (g in listOf(full, narrow, restored, full)) {
                val expected = phase(alpha).parse(g)
                val result = session.parse(g)
                assertEquals(expected.paths, result.paths)
                assertEquals(support(expected.graph), support(result.graph))
            }
        }
    }
}
