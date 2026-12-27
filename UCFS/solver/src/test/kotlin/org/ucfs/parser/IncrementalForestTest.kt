package org.ucfs.parser

import org.junit.jupiter.api.Test
import org.ucfs.input.InputGraph
import org.ucfs.input.TerminalInputLabel
import org.ucfs.rsm.RsmState
import org.ucfs.rsm.symbol.Nonterminal
import org.ucfs.rsm.symbol.Term
import org.ucfs.sppf.node.*
import kotlin.random.Random
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class IncrementalForestTest {
    private data class Arc(val from: Int, val label: String, val to: Int)

    // S -> a S b | x | y | epsilon. Looping a,b can support a cycle with no finite base.
    private val start = Nonterminal("root").let { wrapper ->
        val s = Nonterminal("S")
        s.startState = RsmState(s, isStart = true, isFinal = true)
        val middle = RsmState(s)
        val tail = RsmState(s)
        val end = RsmState(s, isFinal = true)
        s.startState.addEdge(Term("a"), middle)
        middle.addEdge(s, tail)
        tail.addEdge(Term("b"), end)
        for (c in listOf("x", "y")) s.startState.addEdge(Term(c), end)
        wrapper.startState = RsmState(wrapper, isStart = true)
        wrapper.startState.addEdge(s, RsmState(wrapper, isFinal = true))
        wrapper.startState
    }

    private fun parse(edges: Set<Arc>): Set<RangeSppfNode<Int>> {
        val graph = InputGraph<Int, TerminalInputLabel>()
        graph.addStartVertex(0)
        graph.addStartVertex(2)
        for ((u, c, v) in edges) {
            graph.addVertex(u)
            graph.addVertex(v)
            graph.addEdge(u, TerminalInputLabel(Term(c)), v)
        }
        return Gll.gll(start, graph).parse()
    }

    private fun compare(forest: IncrementalForest<Int>, edges: Set<Arc>) {
        val baseline = parse(edges)
        val actual = mutableSetOf<Arc>()
        forest.update { u, c, v -> Arc(u, c.toString(), v) in edges }
        val roots = forest.visit({ it.from != it.to }) { u, c, v -> actual.add(Arc(u, c.toString(), v)) }
        val expected = baseline.map { it.inputRange!! }.filter { it.from != it.to }.toSet()
        assertEquals(expected, roots)
        val seen = mutableSetOf<RangeSppfNode<Int>>()
        val terminals = mutableSetOf<Arc>()
        fun walk(node: RangeSppfNode<Int>) {
            if (!seen.add(node)) return
            val type = node.type
            if (type is TerminalType<*>) {
                val range = node.inputRange!!
                terminals.add(Arc(range.from, type.terminal.toString(), range.to))
            }
            node.children.forEach(::walk)
        }
        baseline.filter { it.inputRange in expected }.forEach(::walk)
        assertEquals(terminals, actual)
        assertEquals(baseline.map { it.inputRange!! }.toSet(), forest.visit({ true }) { _, _, _ -> })
    }

    @Test
    fun deletingLastBaseDisablesCyclesAndRestoringItReactivatesThem() {
        val loops = setOf(Arc(0, "a", 0), Arc(1, "b", 1))
        val x = Arc(0, "x", 1)
        val y = Arc(0, "y", 1)
        val all = loops + x + y
        val forest = IncrementalForest(parse(all))
        assertTrue(InputRange(0, 1) in forest.visit({ true }) { _, _, _ -> })
        for (graph in listOf(all, all - x, loops, loops + x, loops + y, emptySet(), all)) compare(forest, graph)
    }

    @Test
    fun nestedAlternativesSharedRootsAndMixedUpdatesMatchFreshGll() {
        val random = Random(501)
        repeat(15) {
            val edges = List(24) { Arc(random.nextInt(5), "abxy".random(random).toString(), random.nextInt(5)) }.toSet()
            val forest = IncrementalForest(parse(edges))
            repeat(10) { compare(forest, edges.filter { random.nextBoolean() }.toSet()) }
            compare(forest, edges)
        }
    }
}
