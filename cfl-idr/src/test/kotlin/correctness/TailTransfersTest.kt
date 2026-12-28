package correctness

import org.cfl_idr_with_gll.CallBoundary
import org.cfl_idr_with_gll.QueryPhase
import org.cfl_idr_with_gll.grammar.PartialLabels
import org.cfl_idr_with_gll.grammar.dyckAlphaGrammarKParity
import org.cfl_idr_with_gll.models.Path
import org.cfl_idr_with_gll.terminal.DefaultTerminalFormat
import org.ucfs.input.InputGraph
import org.ucfs.input.TerminalInputLabel
import org.ucfs.rsm.symbol.Nonterminal
import org.ucfs.rsm.symbol.Term
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class TailTransfersTest {
    @Test
    fun partialRulesReturnDirectlyToTheirCaller() {
        val root = dyckAlphaGrammarKParity(DefaultTerminalFormat, listOf("1"), listOf("f"), 1,
            CallBoundary.PARTIAL, PartialLabels(reset = true, transfer = true)).rsm
        val expected = setOf("P0", "P1", "Q0", "Q1")
        val visited = hashSetOf<Nonterminal>()
        val pending = ArrayDeque<Nonterminal>()
        pending.add(root.nonterminal)
        while (pending.isNotEmpty()) {
            val caller = pending.removeFirst()
            if (!visited.add(caller)) continue
            for (state in caller.getStates()) for (edge in state.outgoingEdges) {
                val called = edge.symbol as? Nonterminal ?: continue
                pending.addLast(called)
                if (called.name in expected) {
                    assertTrue(edge.destinationState.isFinal && edge.destinationState.outgoingEdges.isEmpty(),
                        "Continuation after ${called.name} in ${caller.name}")
                }
            }
        }
        assertTrue(visited.map { it.name }.containsAll(expected))
    }

    private fun chain(vararg steps: String) = InputGraph<Int, TerminalInputLabel>().apply {
        for (i in 0..steps.size) addVertex(i)
        for ((i, step) in steps.withIndex()) addEdge(i, TerminalInputLabel(Term(step)), i + 1)
    }

    @Test
    fun segmentParityEndsBeforeTheNextTransfer() {
        fun accepts(vararg steps: String) = Path(0, steps.size) in
            QueryPhase(setOf(0), setOf(steps.size), true, CallBoundary.PARTIAL, null).parse(chain(*steps)).paths
        assertTrue(accepts("ob--f", "op--1", "cb--f", "pass", "put", "take", "cp--2"))
        assertTrue(accepts("ob--f", "op--1", "reset", "cb--f", "pass"))
        assertEquals(false, accepts("ob--f", "op--1", "pass", "cb--f"))
        assertEquals(false, accepts("op--1", "put", "normal", "take", "cp--2"))
        assertEquals(false, accepts("op--1", "put"))
    }

    @Test
    fun losingTheTransferBreaksTheCycleAndKeepsTheOtherSupport() {
        val g = chain("op--1", "pass", "cp--2")
        g.addEdge(2, TerminalInputLabel(Term("normal")), 1)
        val p = QueryPhase(setOf(0), setOf(1, 3), true, CallBoundary.PARTIAL, null)
        val before = p.parse(g)
        assertEquals(setOf(Path(0, 1), Path(0, 3)), before.paths)
        assertEquals(4, before.graph.edges.values.sumOf { it.size })
        g.edges.remove(1)
        val after = p.parse(g)
        assertEquals(setOf(Path(0, 1)), after.paths)
        assertEquals(1, after.graph.edges.values.sumOf { it.size })
        assertEquals("op--1", after.graph.getEdges(0).single().label.toString())
    }
}
