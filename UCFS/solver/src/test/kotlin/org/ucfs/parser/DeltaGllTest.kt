package org.ucfs.parser

import org.junit.jupiter.api.Test
import org.ucfs.input.Edge
import org.ucfs.input.InputGraph
import org.ucfs.input.TerminalInputLabel
import org.ucfs.rsm.RsmState
import org.ucfs.rsm.symbol.ITerminal
import org.ucfs.rsm.symbol.Nonterminal
import org.ucfs.rsm.symbol.Term
import org.ucfs.sppf.node.*
import java.util.BitSet
import kotlin.random.Random
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class DeltaGllTest {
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

    private fun graph(edges: Set<Arc>): InputGraph<Int, TerminalInputLabel> {
        val graph = InputGraph<Int, TerminalInputLabel>()
        graph.addStartVertex(0)
        graph.addStartVertex(2)
        for ((u, c, v) in edges) {
            graph.addVertex(u)
            graph.addVertex(v)
            graph.addEdge(u, TerminalInputLabel(Term(c)), v)
        }
        return graph
    }

    private fun DeltaGll<Int, TerminalInputLabel>.collect(
        select: (InputRange<Int>) -> Boolean,
        emit: (Int, ITerminal, Int) -> Unit
    ) = buildSet {
        visit({ u, v -> InputRange(u, v).let { select(it) && add(it) } }, emit)
    }

    private fun compare(forest: DeltaGll<Int, TerminalInputLabel>, edges: Set<Arc>) {
        val baseline = Gll.gll(start, graph(edges)).parse()
        val actual = mutableSetOf<Arc>()
        forest.update(graph(edges))
        val roots = forest.collect({ it.from != it.to }) { u, c, v -> actual.add(Arc(u, c.toString(), v)) }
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
        assertEquals(baseline.map { it.inputRange!! }.toSet(), forest.collect({ true }) { _, _, _ -> })
    }

    @Test
    fun deletingLastBaseDisablesCyclesAndRestoringItReactivatesThem() {
        val loops = setOf(Arc(0, "a", 0), Arc(1, "b", 1))
        val x = Arc(0, "x", 1)
        val y = Arc(0, "y", 1)
        val all = loops + x + y
        val forest = DeltaGll<Int, TerminalInputLabel>(start).apply { update(graph(all)) }
        assertTrue(InputRange(0, 1) in forest.collect({ true }) { _, _, _ -> })
        for (graph in listOf(all, all - x, loops, loops + x, loops + y, emptySet(), all)) compare(forest, graph)
    }

    @Test
    fun nestedAlternativesSharedRootsAndMixedUpdatesMatchFreshGll() {
        val random = Random(501)
        repeat(15) {
            val edges = List(24) { Arc(random.nextInt(5), "abxy".random(random).toString(), random.nextInt(5)) }.toSet()
            val forest = DeltaGll<Int, TerminalInputLabel>(start)
            repeat(10) { compare(forest, edges.filter { random.nextBoolean() }.toSet()) }
            compare(forest, edges)
        }
    }

    @Test
    fun aReturnCanNeedOnlyThePrefixOrOnlyTheChild() {
        val forest = DeltaGll<Int, TerminalInputLabel>(start)
        val prefix = Arc(0, "a", 3)
        val closing = Arc(3, "b", 5)
        val direct = Arc(2, "x", 5)
        val nested = Arc(3, "x", 4)
        val otherEnd = Arc(4, "b", 6)
        val input = setOf(prefix, closing, direct, nested, otherEnd)
        forest.update(graph(input))

        fun check(from: Int, to: Int, vararg proof: Arc) {
            val wanted = InputRange(from, to)
            val edges = mutableSetOf<Arc>()
            val selected = forest.collect({ it == wanted }) { u, c, v -> edges.add(Arc(u, c.toString(), v)) }
            assertEquals(setOf(wanted), selected)
            assertEquals(proof.toSet(), edges)
        }

        check(0, 5, prefix, closing) // S in a S b takes epsilon.
        check(2, 5, direct) // The wrapper has an empty prefix.
        check(0, 0) // The empty answer still reaches the selector.
        check(0, 6, prefix, nested, otherEnd)
        val loop = Arc(3, "y", 3)
        forest.update(graph(input + loop))
        check(0, 5, prefix, loop, closing)
        forest.update(graph(input))
        check(0, 5, prefix, closing)
    }

    @Test
    fun onlyDemandedEndsOfASharedCallContributeWitnesses() {
        val arcs = buildSet {
            for (root in listOf(0, 2)) add(Arc(root, "a", 3))
            for (i in 10..200) {
                add(Arc(3, "x", i))
                add(Arc(i, "b", i + 200))
            }
        }
        val forest = DeltaGll<Int, TerminalInputLabel>(start)
        compare(forest, arcs)
        for (root in listOf(0, 2)) {
            val actual = mutableSetOf<Arc>()
            val roots = forest.collect({ it.from == root && it.to == 380 }) { u, label, v ->
                actual.add(Arc(u, label.toString(), v))
            }
            assertEquals(setOf(InputRange(root, 380)), roots)
            assertEquals(setOf(Arc(root, "a", 3), Arc(3, "x", 180), Arc(180, "b", 380)), actual)
        }
    }

    @Test
    fun inPlaceEditsInvalidateAncestorsAndReuseIndependentCalls() {
        val input = InputGraph<Int, TerminalInputLabel>()
        val x = TerminalInputLabel(Term("x"))
        input.addStartVertex(0)
        input.addStartVertex(2)
        input.addEdge(2, x, 6)
        input.addEdge(0, TerminalInputLabel(Term("a")), 3)
        input.addEdge(4, TerminalInputLabel(Term("b")), 5)
        val parser = DeltaGll<Int, TerminalInputLabel>(start)
        fun check(vararg paths: InputRange<Int>) {
            parser.update(input)
            assertEquals(paths.toSet(), parser.collect({ it.from != it.to }) { _, _, _ -> })
        }
        check(InputRange(2, 6))
        val all = parser.newCalls
        check(InputRange(2, 6))
        assertEquals(0, parser.newCalls)
        input.addEdge(3, x, 4)
        check(InputRange(2, 6), InputRange(0, 5))
        assertTrue(parser.newCalls in 1 until all)
        input.removeEdge(3, x, 4)
        check(InputRange(2, 6))
        input.startVertices.remove(2)
        check()
        input.addStartVertex(2)
        check(InputRange(2, 6))
        assertEquals(0, parser.newCalls)
    }

    @Test
    fun changingVirtualAdjacencyWithoutMutatingPhysicalLists() {
        var visible = true
        val input = object : InputGraph<Int, TerminalInputLabel>() {
            override fun getEdges(from: Int): MutableList<Edge<Int, TerminalInputLabel>> {
                if (from != 1) return super.getEdges(from)
                if (!visible) return mutableListOf()
                return mutableListOf(Edge(TerminalInputLabel(Term("b")), 2))
            }
        }
        input.addStartVertex(0)
        input.addEdge(0, TerminalInputLabel(Term("a")), 1)
        val parser = DeltaGll<Int, TerminalInputLabel>(start)
        for (on in listOf(true, false, true)) {
            visible = on
            parser.update(input)
            val actual = parser.collect({ it.from != it.to }) { _, _, _ -> }
            assertEquals(if (on) setOf(InputRange(0, 2)) else emptySet(), actual)
        }
    }

    @Test
    fun sparseHighIdsDoNotAllocateVertexSizedRows() {
        val ends = GllPositions()
        ends.add(1_000_000)
        ends.add(1_000_001)
        assertTrue(ends.bits == null)
        assertTrue(ends.contains(1_000_001))
        val mixed = GllPositions()
        repeat(128) { mixed.add(it) }
        assertTrue(mixed.bits != null)
        mixed.add(1_000_000)
        assertTrue(mixed.bits == null)
        assertTrue(mixed.intersects(ends))
        val actual = mutableSetOf<Int>()
        mixed.each { actual.add(it) }
        assertEquals((0..127).toSet() + 1_000_000, actual)
    }

    @Test
    fun bulkDeltasPreserveMembersAcrossBothDensityChanges() {
        val ends = GllPositions()
        fun include(lo: Int, hi: Int) {
            val delta = BitSet().apply { set(lo, hi) }
            ends.addDisjoint(delta, delta.cardinality())
            delta.clear()
        }
        include(1024, 1026)
        assertTrue(ends.bits == null)
        include(0, 64)
        assertTrue(ends.bits != null)
        include(100_000, 100_002)
        assertTrue(ends.bits == null)
        val actual = mutableSetOf<Int>()
        ends.each { actual.add(it) }
        assertEquals((0..63).toSet() + setOf(1024, 1025, 100_000, 100_001), actual)
    }

    @Test
    fun membershipMatchesVisitByExternalIdsAndAfterRemoval() {
        val session = DeltaGll<Int, TerminalInputLabel>(start)
        val g = graph(setOf(Arc(0, "x", -7), Arc(2, "x", Int.MAX_VALUE)))
        session.update(g)
        val before = session.acceptedRows()
        assertTrue(-7 in before.getValue(0))
        assertTrue(Int.MAX_VALUE in before.getValue(2))
        assertTrue(0 !in before.getValue(0))
        assertTrue(Int.MAX_VALUE !in before.getValue(0))
        assertTrue(11 !in before.getValue(2))
        g.startVertices.remove(2)
        session.update(g)
        assertTrue(2 !in session.acceptedRows())
        session.update(graph(setOf(Arc(0, "x", 11))))
        assertTrue(-7 !in session.acceptedRows().getValue(0))
        assertTrue(11 in session.acceptedRows().getValue(0))
        assertTrue(-7 in before.getValue(0))
        assertTrue(11 !in before.getValue(0))
    }

    @Test
    fun membershipIncludesAllEndsRegardlessOfWitnessSelection() {
        val session = DeltaGll<Int, TerminalInputLabel>(start)
        val edges = (1..80).map { Arc(0, "x", it) }.toSet()
        session.update(graph(edges))
        session.visit({ _, _ -> false }) { _, _, _ -> error("no witnesses requested") }
        val row = session.acceptedRows().getValue(0)
        for (i in 0..81) assertEquals(i in 1..80, i in row)
    }
}
