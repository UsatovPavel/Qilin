package org.ucfs.parser

import org.junit.jupiter.api.Test
import org.ucfs.input.InputGraph
import org.ucfs.input.TerminalInputLabel
import org.ucfs.rsm.RsmState
import org.ucfs.rsm.symbol.Nonterminal
import org.ucfs.rsm.symbol.Term
import kotlin.test.assertEquals

class FirstBatchTest {
    private val x = Term("x")
    private val y = Term("y")

    // S -> x y*. A single row receives two positions up front, then more in later rounds.
    private fun parser(viaCall: Boolean): DeltaGll<Int, TerminalInputLabel> {
        val root = Nonterminal("root")
        val s = Nonterminal("S")
        val loop = RsmState(s, isFinal = true)
        s.startState = RsmState(s, isStart = true)
        s.startState.addEdge(x, loop)
        if (viaCall) {
            val step = Nonterminal("Step")
            step.startState = RsmState(step, isStart = true)
            step.startState.addEdge(y, RsmState(step, isFinal = true))
            loop.addEdge(step, loop)
        } else {
            loop.addEdge(y, loop)
        }
        root.startState = RsmState(root, isStart = true)
        root.startState.addEdge(s, RsmState(root, isFinal = true))
        return DeltaGll(root.startState)
    }

    private fun checkLoop(viaCall: Boolean) {
        val parser = parser(viaCall)
        val input = InputGraph<Int, TerminalInputLabel>()
        input.addStartVertex(0)
        val first = listOf(0 to 1, 0 to 2)
        val later = listOf(1 to 3, 2 to 4, 3 to 5, 4 to 6)
        for ((u, v) in first + later) input.addEdge(u, TerminalInputLabel(if (u == 0) x else y), v)
        parser.update(input)

        fun check(select: Set<Int>, expected: List<Pair<Int, Int>>) {
            val ends = mutableListOf<Int>()
            val steps = mutableListOf<Pair<Int, Int>>()
            parser.visit({ _, end ->
                ends.add(end)
                end in select
            }) { from, _, end -> steps.add(from to end) }
            assertEquals(select.sorted(), ends.filter { it in select }.sorted())
            // A set comparison alone would hide processing a position twice.
            assertEquals(expected.sortedBy { it.second }, steps.sortedBy { it.second })
        }

        check(setOf(5, 6), first + later)
        check(setOf(1), listOf(0 to 1))
        // The new caller can resume immediately from cached Step results.
        input.startVertices.remove(0)
        input.addStartVertex(7)
        for (end in 1..2) input.addEdge(7, TerminalInputLabel(x), end)
        parser.update(input)
        check(setOf(5, 6), listOf(7 to 1, 7 to 2) + later)

        input.removeEdge(1, TerminalInputLabel(y), 3)
        parser.update(input)
        check(setOf(6), listOf(7 to 2, 2 to 4, 4 to 6))
        val remaining = mutableSetOf<Int>()
        parser.visit({ _, end -> remaining.add(end) }, { _, _, _ -> })
        assertEquals(setOf(1, 2, 4, 6), remaining)
    }

    @Test
    fun terminalLoopKeepsNewPositionsInTheNextBatch() = checkLoop(false)

    @Test
    fun nonterminalLoopKeepsLateReturnsSeparate() = checkLoop(true)
}
