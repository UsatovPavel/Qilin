package org.ucfs.parser

import org.junit.jupiter.api.Test
import org.ucfs.input.CallLoopInputGraph
import org.ucfs.input.InputGraph
import org.ucfs.input.TerminalInputLabel
import org.ucfs.rsm.RsmState
import org.ucfs.rsm.symbol.Nonterminal
import org.ucfs.rsm.symbol.Term
import java.util.IdentityHashMap
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull

class ReturnProfilesTest {
    private fun state(name: String, vararg labels: String): RsmState {
        val box = Nonterminal(name)
        val state = RsmState(box)
        val end = RsmState(box, isFinal = true)
        for (label in labels) state.addEdge(Term(label), end)
        return state
    }

    @Test fun exactMembershipUsesStateIdentityAndAllLabels() {
        val a = state("one", "a", "a", "b")
        val b = state("two", "b", "c")
        val c = state("one", "c")
        val states = listOf(a, b, c)
        val ids = IdentityHashMap<RsmState, Int>()
        states.forEachIndexed { id, s -> ids[s] = id }
        val graph = InputGraph<Int, TerminalInputLabel>()
        graph.addVertex(0)
        val labels = listOf("a", "b", "c", "extra")
        for (mask in 1..15) for ((i, label) in labels.withIndex()) {
            if (mask and (1 shl i) == 0) continue
            for (end in listOf(70, 71, 71)) graph.addEdge(mask, TerminalInputLabel(Term(label)), end)
        }
        val index = assertNotNull(ReturnProfiles.build(graph, ids))
        for (s in states) for (pos in 0..16) {
            val expected = graph.getEdges(pos).any { e -> s.terminalEdgesStorage.any { it.symbol == e.label.terminal } }
            assertEquals(expected, index.allows(s, pos))
        }
        assertNull(index.allows(state("one", "a"), 1))
    }

    @Test fun indexedAndNonStringLabelsKeepTheirOwnMatchingRules() {
        val ids = IdentityHashMap<RsmState, Int>()
        ids[state("guard", "a")] = 0
        assertNull(ReturnProfiles.build(CallLoopInputGraph(), ids))
        val graph = InputGraph<Int, TerminalInputLabel>()
        graph.addEdge(0, TerminalInputLabel(Term(1)), 1)
        assertNull(ReturnProfiles.build(graph, ids))
    }
}
