package org.ucfs.parser

import org.junit.jupiter.api.Test
import org.ucfs.input.Edge
import org.ucfs.input.InputGraph
import org.ucfs.input.TerminalInputLabel
import org.ucfs.rsm.RsmState
import org.ucfs.rsm.symbol.Nonterminal
import org.ucfs.rsm.symbol.Term
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

class FullWalkTest {
    // S -> a S b | p S | q S | x | y | epsilon
    private val start = Nonterminal("root").let { wrapper ->
        val s = Nonterminal("S")
        s.startState = RsmState(s, isStart = true, isFinal = true)
        val middle = RsmState(s)
        val close = RsmState(s)
        val end = RsmState(s, isFinal = true)
        s.startState.addEdge(Term("a"), middle)
        middle.addEdge(s, close)
        close.addEdge(Term("b"), end)
        for (c in listOf("p", "q")) {
            val prefix = RsmState(s)
            s.startState.addEdge(Term(c), prefix)
            prefix.addEdge(s, end)
        }
        for (c in listOf("x", "y")) s.startState.addEdge(Term(c), end)
        wrapper.startState = RsmState(wrapper, isStart = true)
        wrapper.startState.addEdge(s, RsmState(wrapper, isFinal = true))
        wrapper.startState
    }

    private val parser = DeltaGll<Int, TerminalInputLabel>(start)
    private val input = InputGraph<Int, TerminalInputLabel>().apply {
        addStartVertex(0)
        addStartVertex(1)
    }
    private fun edge(u: Int, c: String, v: Int) = input.addEdge(u, TerminalInputLabel(Term(c)), v)
    private fun support(select: (Int, Int) -> Boolean) = buildSet {
        parser.visit(select) { u, c, v -> add("$u$c$v") }
    }

    @Test
    fun fullChildDoesNotSuppressOtherPrefixesAndFilteredReturnDoesNotRequestAllEnds() {
        edge(0, "a", 3)
        edge(1, "p", 3)
        edge(1, "q", 3)
        edge(3, "x", 4)
        edge(3, "y", 5)
        edge(4, "b", 6)
        parser.update(input)
        val restricted = setOf("0a3", "3x4", "4b6")
        val both = restricted + setOf("1p3", "1q3", "3y5")
        assertEquals(both, support { _, _ -> true })
        assertEquals(restricted, support { u, _ -> u == 0 })
        assertEquals(both, support { u, v -> u == 1 || v == 6 })
        assertEquals(setOf("1p3", "1q3"), support { _, v -> v == 3 })
        assertEquals(emptySet(), support { _, _ -> false })
    }

    @Test
    fun originWithIncomingOrHiddenEdgeIsNotAnEmptyProof() {
        edge(0, "x", 0)
        edge(0, "y", 4)
        parser.update(input)
        assertEquals(setOf("0y4"), support { u, v -> u != v })
        assertEquals(setOf("0x0", "0y4"), support { _, _ -> true })
        val hidden = object : InputGraph<Int, TerminalInputLabel>() {
            override fun getEdges(from: Int): MutableList<Edge<Int, TerminalInputLabel>> =
                if (from != 0) mutableListOf() else input.getEdges(0)
        }
        hidden.addStartVertex(0)
        parser.update(hidden)
        assertEquals(setOf("0y4"), support { u, v -> u != v })
        assertEquals(setOf("0x0", "0y4"), support { _, _ -> true })
    }

    @Test
    fun lateAlternativesAndCyclesSurviveRepeatedVisitsAndExceptions() {
        edge(0, "p", 3)
        edge(3, "p", 3)
        for (i in 10..200) edge(3, "x", i)
        edge(3, "y", 71)
        parser.update(input)
        val row = parser.acceptedRows().getValue(0)
        assertFailsWith<IllegalStateException> {
            parser.visit({ _, _ -> true }) { _, _, _ -> error("stop") }
        }
        val wanted = setOf("0p3", "3p3", "3x71", "3y71")
        assertEquals(wanted, support { _, v -> v == 71 })
        val pairs = mutableSetOf<Pair<Int, Int>>()
        assertEquals(wanted + (10..200).map { "3x$it" }, support { u, v ->
            assertTrue(pairs.add(u to v))
            u != v
        })
        assertEquals((10..200).toSet() + 3, pairs.filter { it.first == 0 && it.second != 0 }.map { it.second }.toSet())
        assertEquals(wanted, support { _, v -> v == 71 })
        for (i in 10..200) assertTrue(i in row)
        input.removeEdge(3, TerminalInputLabel(Term("y")), 71)
        parser.update(input)
        assertEquals(wanted - "3y71", support { _, v -> v == 71 })
    }
}
