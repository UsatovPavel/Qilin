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
import kotlin.test.assertTrue

private typealias OrderGraph = InputGraph<Int, TerminalInputLabel>

class AdjacencyOrderTest {
    private val start = Nonterminal("root").let { root ->
        val s = Nonterminal("S")
        s.startState = RsmState(s, isStart = true)
        val next = RsmState(s)
        val end = RsmState(s, isFinal = true)
        s.startState.addEdge(Term("a"), next)
        s.startState.addEdge(Term("op--7"), next)
        next.addEdge(s, end)
        for (c in listOf("Aa", "BB")) s.startState.addEdge(Term(c), end)
        root.startState = RsmState(root, isStart = true)
        root.startState.addEdge(s, RsmState(root, isFinal = true))
        root.startState
    }

    private fun OrderGraph.arc(u: Int, label: String, v: Int) {
        addVertex(u)
        addVertex(v)
        addEdge(u, TerminalInputLabel(Term(label)), v)
    }

    private fun DeltaGll.AllEnds<Int, TerminalInputLabel>.results(graph: OrderGraph) = buildSet {
        parse(graph, { u, v -> add("pair $u $v") }, { u, label, v -> add("$u $label $v") })
    }

    @Test
    fun permutationsAndChangesBehindACycleHaveDifferentCosts() {
        val session = DeltaGll.AllEnds<Int, TerminalInputLabel>(start)
        val graph = OrderGraph().apply {
            addStartVertex(0)
            arc(0, "a", 1)
            arc(1, "a", 1)
            arc(1, "Aa", 2)
            arc(1, "Aa", 2)
            arc(1, "BB", 3)
        }
        fun check(reuse: Boolean) {
            assertEquals(DeltaGll.AllEnds<Int, TerminalInputLabel>(start).results(graph), session.results(graph))
            assertEquals(reuse, session.newCalls == 0)
        }
        check(false)
        val row = graph.edges.getValue(1)
        row.reverse()
        check(true)
        assertEquals(Term("Aa").hashCode(), Term("BB").hashCode())
        graph.removeEdge(1, TerminalInputLabel(Term("Aa")), 2)
        graph.arc(1, "BB", 3)
        check(false) // same set, different multiplicities
        graph.removeEdge(1, TerminalInputLabel(Term("Aa")), 2)
        graph.arc(1, "BB", 2)
        check(false) // equal edge hashes, different labels
        row.reverse()
        graph.arc(1, "Aa", 4)
        check(false)
        graph.edges[4] = arrayListOf()
        check(false)
        graph.edges.remove(4)
        check(false)
    }

    @Test
    fun selectiveVisitStillInvalidatesOnReorder() {
        val session = DeltaGll<Int, TerminalInputLabel>(start)
        val graph = OrderGraph().apply {
            addStartVertex(0)
            arc(0, "Aa", 1)
            arc(0, "BB", 2)
        }
        session.update(graph)
        graph.edges.getValue(0).reverse()
        session.update(graph)
        assertTrue(session.newCalls > 0)
    }

    @Test
    fun maskUpdatesRemainOpaqueEvenWithUnchangedPhysicalEdges() {
        val session = DeltaGll.AllEnds<Int, TerminalInputLabel>(start)
        for (site in listOf(7, 8, 7)) {
            val graph = CallLoopInputGraph().apply {
                addStartVertex(0)
                arc(0, "Aa", 1)
                addCallLoops(0, true, BitSet().apply { set(site) })
            }
            val support = session.results(graph)
            assertTrue(session.newCalls > 0)
            assertEquals(site == 7, "0 op--7 0" in support)
        }
    }
}
