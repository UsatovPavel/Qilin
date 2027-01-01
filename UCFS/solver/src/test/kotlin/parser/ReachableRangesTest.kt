package parser

import org.junit.jupiter.api.Test
import org.ucfs.input.InputGraph
import org.ucfs.input.TerminalInputLabel
import org.ucfs.parser.Gll
import org.ucfs.rsm.RsmState
import org.ucfs.rsm.symbol.Nonterminal
import org.ucfs.rsm.symbol.Term
import org.ucfs.sppf.node.BinarySppfNode
import org.ucfs.sppf.node.EmptyType
import org.ucfs.sppf.node.InputRange
import org.ucfs.sppf.node.LeafSppfNode
import org.ucfs.sppf.node.Range
import org.ucfs.sppf.node.RsmRange
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class ReachableRangesTest {
    private val a = Term("a")
    private val b = Term("b")
    private val rule = Nonterminal("R")
    private val entry = RsmState(rule, isStart = true, isFinal = true).also {
        rule.startState = it
        it.addEdge(a, RsmState(rule, isFinal = true))
        it.addEdge(b, RsmState(rule, isFinal = true))
    }
    private val root = Nonterminal("root")
    private val start = RsmState(root, isStart = true)
    private val end = RsmState(root, isFinal = true)
    private val scope = RsmRange(start, end)

    init {
        root.startState = start
        start.addEdge(rule, end)
    }

    private data class Vertex(val id: Int) {
        var hashes = 0
        override fun hashCode(): Int {
            hashes++
            return 0
        }
    }

    @Test
    fun absentOriginSkipsEndpointLookup() {
        val graph = InputGraph<Vertex, TerminalInputLabel>()
        graph.addStartVertex(Vertex(1))
        val ranges = Gll.gll(start, graph, reachabilityOnly = true).parse()
        assertEquals(1, ranges.size)
        val missing = Vertex(2)
        val target = Vertex(3)
        assertFalse(LeafSppfNode(InputRange(missing, target), scope, Range) in ranges)
        assertEquals(0, target.hashes)
    }

    @Test
    fun distinctRangesSurviveCollisionsSharedEndsAndRepeatedParses() {
        val graph = InputGraph<Vertex?, TerminalInputLabel>()
        val x = Vertex(1)
        val y = Vertex(2)
        graph.addStartVertex(null)
        graph.addStartVertex(x)
        graph.addEdge(null, TerminalInputLabel(a), y)
        graph.addEdge(null, TerminalInputLabel(b), y)
        graph.addEdge(x, TerminalInputLabel(a), y)
        graph.addEdge(x, TerminalInputLabel(b), null)
        val parser = Gll.gll(start, graph, reachabilityOnly = true)
        val ranges = parser.parse()
        val expected = setOf(null to null, null to y, x to x, x to y, x to null)
            .map { (u, v) -> LeafSppfNode(InputRange(u, v), scope, Range) }.toSet()
        graph.startVertices.clear()
        assertTrue(parser.parse().isEmpty())
        assertEquals(expected.size, ranges.size)
        repeat(2) {
            assertEquals(expected, ranges.toSet())
            expected.forEach { assertTrue(it in ranges) }
        }
        val span = InputRange<Vertex?>(x, y)
        assertFalse(LeafSppfNode(InputRange<Vertex?>(null, x), scope, Range) in ranges)
        assertFalse(LeafSppfNode(span, RsmRange(entry, end), Range) in ranges)
        assertFalse(LeafSppfNode(span, scope, EmptyType()) in ranges)
        assertFalse(LeafSppfNode<Vertex?>(null, scope, Range) in ranges)
        assertFalse(BinarySppfNode(span, scope, Range) in ranges)
    }
}
