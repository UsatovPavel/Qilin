package org.ucfs.parser

import org.junit.jupiter.api.Test
import org.ucfs.input.InputGraph
import org.ucfs.input.TerminalInputLabel
import org.ucfs.rsm.RsmState
import org.ucfs.rsm.symbol.Nonterminal
import org.ucfs.rsm.symbol.Term
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class RowPredecessorsTest {
    // The same row receives both a direct step and a later child return.
    // The second predecessor must survive even if the end is already known.
    private val start = Nonterminal("root").let { root ->
        val child = Nonterminal("child")
        child.startState = RsmState(child, isStart = true)
        child.startState.addEdge(Term("y"), RsmState(child, isFinal = true))

        val outer = Nonterminal("outer")
        outer.startState = RsmState(outer, isStart = true, isFinal = true)
        outer.startState.addEdge(Term("x"), outer.startState)
        outer.startState.addEdge(child, outer.startState)

        root.startState = RsmState(root, isStart = true)
        root.startState.addEdge(outer, RsmState(root, isFinal = true))
        root.startState
    }

    @Test
    fun entryLoopRetainsBothCausesAcrossVisitsAndPartialUpdates() {
        val parser = DeltaGll<Int, TerminalInputLabel>(start)
        fun check(labels: List<String>) {
            val graph = InputGraph<Int, TerminalInputLabel>()
            graph.addStartVertex(0)
            graph.addStartVertex(2)
            for (label in labels) graph.addEdge(0, TerminalInputLabel(Term(label)), 1)
            graph.addEdge(2, TerminalInputLabel(Term("y")), 3)
            parser.update(graph)
            repeat(2) {
                val roots = mutableSetOf<Pair<Int, Int>>()
                val causes = mutableListOf<String>()
                parser.visit({ u, v ->
                    roots.add(u to v)
                    u == 0 && v == 1
                }) { u, label, v ->
                    assertEquals(0 to 1, u to v)
                    causes.add(label.toString())
                }
                val expected = mutableSetOf(0 to 0, 2 to 2, 2 to 3)
                if (labels.isNotEmpty()) expected.add(0 to 1)
                assertEquals(expected, roots)
                assertEquals(labels.sorted(), causes.sorted())
            }
        }

        check(listOf("x", "y"))
        val initial = parser.newCalls
        check(listOf("x", "y"))
        assertEquals(0, parser.newCalls)
        for (next in listOf(listOf("y"), emptyList(), listOf("x"), listOf("x", "y"))) {
            check(next)
            assertTrue(parser.newCalls in 1 until initial)
        }
    }
}
