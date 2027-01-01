package org.ucfs.parser

import org.junit.jupiter.api.Test
import org.ucfs.input.InputGraph
import org.ucfs.input.TerminalInputLabel
import org.ucfs.rsm.RsmState
import org.ucfs.rsm.symbol.Nonterminal
import org.ucfs.rsm.symbol.Term
import kotlin.test.assertEquals

class GuardedReturnsTest {
    private fun solve(starts: Set<Int>, extra: Boolean = false): Set<Pair<Int, Int>> {
        val root = Nonterminal("root")
        val item = Nonterminal("item")
        val first = RsmState(root, isStart = true).also { root.startState = it }
        first.addEdge(item, RsmState(root, isFinal = true))
        val entry = RsmState(item, isStart = true).also { item.startState = it }
        val done = RsmState(item, isFinal = true)
        val g = InputGraph<Int, TerminalInputLabel>()
        starts.forEach(g::addStartVertex)
        fun edge(from: Int, label: String, to: Int) = g.addEdge(from, TerminalInputLabel(Term(label)), to)
        entry.addEdge(Term("value"), done)
        for (i in 1..64) {
            val call = RsmState(item)
            val guard = RsmState(item)
            entry.addEdge(Term("take$i"), call)
            call.addEdge(item, guard)
            guard.addEdge(Term("tag$i"), done)
            edge(i, "take$i", 0)
        }
        edge(65, "take1", 0) // another caller for the same guard
        edge(1, "take2", 0) // another guard for the same caller
        edge(0, "take1", 1) // recursion
        edge(0, "value", 100)
        edge(0, "value", 101)
        edge(0, "value", 102) // no matching tag
        edge(100, "tag1", 100)
        edge(101, "tag2", 101)
        // The intermediate caller is not a start. Its subscription must still replay existing ends.
        edge(66, "take1", 67)
        edge(67, "take1", 0)
        if (extra) {
            edge(100, "tag1", 100)
            edge(100, "tag3", 103)
        }
        return Gll.gll(first, g, reachabilityOnly = true).parse().mapTo(HashSet()) {
            val range = checkNotNull(it.inputRange)
            range.from to range.to
        }
    }

    private val expected = setOf(0 to 100, 0 to 101, 0 to 102, 1 to 100, 1 to 101, 2 to 101, 65 to 100, 66 to 100)

    @Test fun directAndLateCallers() = assertEquals(expected, solve((0..66).toSet()))

    @Test fun multipleMatchesAndNonLoop() =
        assertEquals(expected + (3 to 103), solve((0..66).toSet(), extra = true))

    @Test fun selectedStarts() = assertEquals(setOf(65 to 100, 66 to 100), solve(setOf(65, 66)))
}
