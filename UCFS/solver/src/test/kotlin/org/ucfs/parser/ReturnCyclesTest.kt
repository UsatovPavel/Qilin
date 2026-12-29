package org.ucfs.parser

import org.junit.jupiter.api.Test
import org.ucfs.input.InputGraph
import org.ucfs.input.TerminalInputLabel
import org.ucfs.rsm.RsmState
import org.ucfs.rsm.symbol.Nonterminal
import org.ucfs.rsm.symbol.Term
import org.ucfs.sppf.node.*
import kotlin.test.assertEquals
import kotlin.test.assertTrue

private typealias CycleGraph = InputGraph<Int, TerminalInputLabel>

class ReturnCyclesTest {
    // S = epsilon | x S | a S b S | c S d S
    private val rule = Nonterminal("S")
    private val entry = RsmState(rule, isStart = true, isFinal = true)
    private val sink = RsmState(rule, isFinal = true)
    private val start = Nonterminal("root").let { wrapper ->
        rule.startState = entry
        val last = RsmState(rule)
        last.addEdge(rule, sink)
        entry.addEdge(Term("x"), last)
        for ((open, close) in listOf("a" to "b", "c" to "d")) {
            val call = RsmState(rule)
            val check = RsmState(rule)
            entry.addEdge(Term(open), call)
            call.addEdge(rule, check)
            check.addEdge(Term(close), last)
        }
        wrapper.startState = RsmState(wrapper, isStart = true)
        wrapper.startState.addEdge(rule, RsmState(wrapper, isFinal = true))
        wrapper.startState
    }
    private val solver = DeltaGll<Int, TerminalInputLabel>(start)
    private data class Arc(val u: Int, val label: String, val v: Int)

    private fun compare(edges: List<Arc>, starts: List<Int>, selected: Set<Int>) {
        val graph = CycleGraph()
        for (u in starts) graph.addStartVertex(u)
        for ((u, c, v) in edges) {
            graph.addVertex(u)
            graph.addVertex(v)
            graph.addEdge(u, TerminalInputLabel(Term(c)), v)
        }
        solver.update(graph)
        val ordinary = Gll.gll(start, graph).parse()
        for (all in listOf(false, true)) {
            val answers = mutableSetOf<InputRange<Int>>()
            val actual = mutableSetOf<Arc>()
            solver.visit({ u, v ->
                answers.add(InputRange(u, v))
                all || v in selected
            }) { u, c, v -> actual.add(Arc(u, c.toString(), v)) }
            assertEquals(ordinary.map { it.inputRange!! }.toSet(), answers)
            val seen = mutableSetOf<RangeSppfNode<Int>>()
            val expected = mutableSetOf<Arc>()
            fun walk(node: RangeSppfNode<Int>) {
                if (!seen.add(node)) return
                val type = node.type
                if (type is TerminalType<*>) {
                    val r = node.inputRange!!
                    expected.add(Arc(r.from, type.terminal.toString(), r.to))
                }
                node.children.forEach(::walk)
            }
            ordinary.filter { all || it.inputRange!!.to in selected }.forEach(::walk)
            assertEquals(expected, actual)
        }
    }

    // Only the forward set may be shared. Keep a separate row for each proof.
    private fun sharedSinks(): Int {
        fun read(x: Any, key: String) = x.javaClass.getDeclaredField(key).let { it.isAccessible = true; it.get(x) }
        val rows = (read(solver, "calls") as List<*>).mapNotNull { map ->
            val call = (map as Map<*, *>)[entry] ?: return@mapNotNull null
            (read(call, "rows") as Map<*, *>)[sink]
        }
        assertEquals(rows.size, rows.toSet().size)
        return rows.size - rows.map { read(it, "known") }.toSet().size
    }

    @Test
    fun twoProofsAndLongBackPathSurviveDeletesAndNewRoots() {
        val left = listOf(Arc(28446, "a", 28451), Arc(28451, "b", 28453))
        val right = listOf(Arc(28446, "a", 28459), Arc(28459, "b", 28453))
        val ring = listOf(28453, 28461, 28437, 28440, 55180, 55181, 55182, 28438, 28439, 28445, 28446)
        val rest = ring.zipWithNext { x, y -> Arc(x, "x", y) } + listOf(
            Arc(0, "a", 28446), Arc(28439, "b", 1), Arc(2, "c", 28453), Arc(28437, "d", 3),
            Arc(28461, "a", 4), Arc(3, "x", 5)
        )
        val roots = listOf(0, 2, 28446)
        val selection = setOf(1, 28453)
        compare(rest + left + right, roots, selection)
        val shared = sharedSinks()
        compare(rest + left + right, roots + 28440, setOf(5))
        compare(rest + right, roots, selection)
        compare(rest, roots, selection)
        assertEquals(0, sharedSinks())
        compare(rest + left, roots, selection)
        assertTrue(shared >= 10, "Expected shared storage on the 11-member cycle, saved $shared")
    }

    @Test
    fun closedCycleHasNoSpuriousExits() {
        val ring = listOf(Arc(0, "x", 1), Arc(1, "x", 0))
        compare(ring, listOf(0), setOf(0))
        compare(ring + Arc(0, "a", 2), listOf(0, 1), setOf(2))
        compare(ring + Arc(1, "x", 3), listOf(0, 1), setOf(3))
        assertEquals(1, sharedSinks())
    }

    @Test
    fun lateSubscriberReceivesNewEndsAndBothOrigins() {
        val arcs = listOf(
            Arc(0, "x", 1), Arc(1, "x", 0), Arc(2, "a", 0),
            Arc(1, "b", 0), Arc(0, "c", 1), Arc(0, "d", 3)
        )
        compare(arcs, listOf(2), setOf(3))
        val support = mutableSetOf<Arc>()
        var found = false
        solver.visit({ u, v ->
            (u == 2 && v == 3).also { if (it) found = true }
        }) { u, c, v -> support.add(Arc(u, c.toString(), v)) }
        assertTrue(found)
        assertEquals(arcs.toSet(), support)
        assertEquals(1, sharedSinks())
    }
}
