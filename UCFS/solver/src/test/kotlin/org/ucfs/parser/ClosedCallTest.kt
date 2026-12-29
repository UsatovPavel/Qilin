package org.ucfs.parser

import org.junit.jupiter.api.Test
import org.ucfs.input.CallLoopInputGraph
import org.ucfs.input.InputGraph
import org.ucfs.input.TerminalInputLabel
import org.ucfs.rsm.RsmState
import org.ucfs.rsm.symbol.Nonterminal
import org.ucfs.rsm.symbol.Term
import java.util.BitSet
import kotlin.test.assertEquals

private typealias ClosedGraph = InputGraph<Int, TerminalInputLabel>

class ClosedCallTest {
    private fun ClosedGraph.arc(from: Int, label: String, to: Int) {
        addVertex(from)
        addVertex(to)
        addEdge(from, TerminalInputLabel(Term(label)), to)
    }

    private fun DeltaGll<Int, TerminalInputLabel>.selected(end: Int): Set<String> = buildSet {
        visit({ u, v ->
            if (v == end) add("pair $u $v")
            v == end
        }) { u, c, v -> add("$u $c $v") }
    }

    @Test
    fun acceptsOnlyTheDesignatedStateEvenIfEqualFinalArrivesFirst() {
        val root = Nonterminal("root")
        root.startState = RsmState(root, isStart = true)
        val accept = RsmState(root, isFinal = true)
        root.startState.addEdge(Term("yes"), accept)
        root.startState.addEdge(Term("other"), accept.copy())
        val graph = ClosedGraph().apply {
            addStartVertex(0)
            arc(0, "other", 1)
        }
        val session = DeltaGll<Int, TerminalInputLabel>(root.startState)
        session.update(graph)
        assertEquals(emptySet(), session.selected(1))
        graph.arc(0, "yes", 2)
        graph.arc(0, "yes", 3)
        session.update(graph)
        assertEquals(setOf("pair 0 2", "0 yes 2"), session.selected(2))
        assertEquals(setOf("pair 0 3", "0 yes 3"), session.selected(3))
        assertEquals(emptySet(), session.selected(1))
        session.update(graph)
        assertEquals(0, session.newCalls)
        assertEquals(setOf("pair 0 2", "0 yes 2"), session.selected(2))
    }

    @Test
    fun cachedChildBecomesARootAndServesANewParent() {
        val s = Nonterminal("recursive")
        s.startState = RsmState(s, isStart = true)
        val accept = RsmState(s, isFinal = true)
        val next = RsmState(s)
        s.startState.addEdge(Term("x"), accept)
        s.startState.addEdge(Term("a"), next)
        next.addEdge(s, accept)
        val graph = ClosedGraph().apply {
            addStartVertex(0)
            arc(0, "a", 1)
            arc(1, "x", 2)
        }
        val session = DeltaGll<Int, TerminalInputLabel>(s.startState)
        session.update(graph)
        assertEquals(setOf("pair 0 2", "0 a 1", "1 x 2"), session.selected(2))
        graph.startVertices.clear()
        graph.addStartVertex(1)
        session.update(graph)
        assertEquals(0, session.newCalls)
        assertEquals(setOf("pair 1 2", "1 x 2"), session.selected(2))
        graph.addStartVertex(3)
        graph.arc(3, "a", 1)
        session.update(graph)
        assertEquals(1, session.newCalls)
        assertEquals(setOf("pair 1 2", "pair 3 2", "3 a 1", "1 x 2"), session.selected(2))
        graph.removeEdge(1, TerminalInputLabel(Term("x")), 2)
        graph.arc(1, "x", 4)
        session.update(graph)
        assertEquals(emptySet(), session.selected(2))
        assertEquals(setOf("pair 1 4", "pair 3 4", "3 a 1", "1 x 4"), session.selected(4))
    }

    @Test
    fun changingOnlyVirtualCallSitesInvalidatesOldCompletions() {
        val root = Nonterminal("root")
        val sub = Nonterminal("sub")
        root.startState = RsmState(root, isStart = true)
        sub.startState = RsmState(sub, isStart = true)
        root.startState.addEdge(sub, RsmState(root, isFinal = true))
        val next = RsmState(sub)
        sub.startState.addEdge(Term("op--7"), next)
        next.addEdge(Term("x"), RsmState(sub, isFinal = true))

        val session = DeltaGll<Int, TerminalInputLabel>(root.startState)
        for (site in listOf(7, 9, 7)) {
            val graph = CallLoopInputGraph().apply {
                addStartVertex(0)
                arc(0, "x", 1)
                addCallLoops(0, true, BitSet().apply { set(site) })
            }
            session.update(graph)
            val expected = if (site == 7) setOf("pair 0 1", "0 op--7 0", "0 x 1") else emptySet()
            assertEquals(expected, session.selected(1))
        }
    }
}
