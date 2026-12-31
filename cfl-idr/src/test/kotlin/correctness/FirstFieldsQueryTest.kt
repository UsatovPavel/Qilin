package correctness

import org.cfl_idr_with_gll.*
import org.cfl_idr_with_gll.models.Path
import org.ucfs.input.InputGraph
import org.ucfs.input.TerminalInputLabel
import org.ucfs.rsm.symbol.Term
import java.util.BitSet
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull

private typealias FieldsGraph = InputGraph<Int, TerminalInputLabel>

class FirstFieldsQueryTest {
    private fun FieldsGraph.link(x: Int, label: String, y: Int) {
        addVertex(x)
        addVertex(y)
        addEdge(x, TerminalInputLabel(Term(label)), y)
    }

    private fun edges(g: FieldsGraph) = g.edges.flatMap { (x, list) ->
        list.map { Triple(x, it.label.toString(), it.targetVertex) }
    }.toSet()

    private fun solve(g: FieldsGraph, starts: Set<Int>, ends: Set<Int>): QuerySummary {
        val before = edges(g)
        val result = assertNotNull(firstFields(g, starts, ends))
        assertEquals(before, edges(g))
        return result
    }

    @Test
    fun firstWriteIsStillNeededWhenNoNewPairIsAdded() {
        val g = FieldsGraph()
        g.link(0, "normal", 1)
        g.link(0, "normal", 3)
        g.link(1, "ob--f", 2)
        g.link(2, "cb--f", 3)
        val result = solve(g, setOf(0), setOf(3))
        assertEquals(setOf(Path(0, 3)), result.paths)
        assertEquals(edges(g), edges(result.graph))
    }

    @Test
    fun restoreEveryPrefixAndKeepDistinctNamesAndBases() {
        val g = FieldsGraph()
        g.link(-1, "normal", 1)
        g.link(-2, "op--9", 2)
        g.link(1, "ob--f", 3)
        g.link(2, "ob--f", 3)
        g.link(3, "cb--f", 4)
        g.link(5, "ob--g", 3)
        g.link(3, "cb--g", 6)
        g.link(7, "ob--f", 8)
        g.link(8, "cb--f", 9)
        val starts = linkedSetOf(7, -1, 5, -2)
        val result = solve(g, starts, setOf(4, 6, 9))
        val expected = setOf(Path(-1, 4), Path(-2, 4), Path(5, 6), Path(7, 9))
        assertEquals(expected, result.paths)
        assertEquals(edges(g), edges(result.graph))
        val index = mapOf(-1 to 5, -2 to 9, 5 to 2, 7 to 0)
        assertEquals(listOf(5, 9), result.paths.sourceMasks(index).getValue(4).stream().toArray().toList())
    }

    @Test
    fun secondFieldCanBeTheFirstToLeaveTheFreeRegion() {
        val g = FieldsGraph()
        g.link(0, "ob--f", 1)
        g.link(1, "cb--f", 2)
        g.link(0, "reset", 2)
        g.link(2, "ob--g", 3)
        g.link(3, "cb--g", 4)
        g.link(4, "normal", 5)
        val result = solve(g, setOf(0), setOf(5))
        assertEquals(setOf(Path(0, 5)), result.paths)
        assertEquals(edges(g), edges(result.graph))
    }

    @Test
    fun supportOmitsDanglingTransfersAndUnmatchedWrites() {
        val g = FieldsGraph()
        g.link(0, "put", 1)
        g.link(1, "take", 2)
        g.link(2, "pass", 3)
        val supported = edges(g)
        g.link(3, "put", 4)
        g.link(3, "ob--f", 5)
        g.link(6, "cb--f", 7)
        val result = solve(g, setOf(0), g.vertices)
        assertEquals(setOf(Path(0, 2), Path(0, 3)), result.paths)
        assertEquals(supported, edges(result.graph))
    }

    @Test
    fun deletingTheFreeAlternativeChangesTheGroupButNotTheAnswer() {
        val g = FieldsGraph()
        g.link(0, "normal", 1)
        g.link(0, "normal", 3)
        g.link(1, "ob--f", 2)
        g.link(2, "cb--f", 3)
        g.link(3, "normal", 4)
        g.link(-1, "normal", 4)
        val starts = setOf(-1, 0)
        val targets = setOf(3, 4)
        val phase = QueryPhase(starts, targets, false, CallBoundary.PARTIAL, null)
        val expected = setOf(Path(0, 3), Path(0, 4), Path(-1, 4))
        fun verify() {
            val result = phase.parse(g)
            assertEquals(expected, result.paths)
            assertEquals(edges(g), edges(result.graph))
            assertEquals(expected, assertNotNull(phase.confirm(result, edges(g).size.toLong())))
        }
        verify()
        g.edges.getValue(0).removeAll { it.targetVertex == 3 }
        verify()
        g.edges.remove(2)
        val last = phase.parse(g)
        assertEquals(setOf(Path(-1, 4)), last.paths)
        assertEquals(last.paths, phase.confirm(last, 2))
    }

    @Test
    fun incomingStartAndNonPrivateTransferStayOnTheOrdinaryPath() {
        val g = FieldsGraph()
        g.link(0, "normal", 1)
        assertNull(firstFields(g, setOf(1), setOf(0)))
        g.link(1, "take", 2)
        assertNull(firstFields(g, setOf(0), setOf(2)))
    }

    @Test
    fun freeCycleKeepsEveryPhysicalWitnessAndOnlyCompleteTransfers() {
        val g = FieldsGraph()
        g.link(0, "normal", 2)
        g.link(-1, "cp--9", 3)
        g.link(2, "reset", 3)
        g.link(3, "pass", 4)
        g.link(4, "op--9", 2)
        g.link(3, "put", 5)
        g.link(5, "take", 6)
        g.link(4, "normal", 6)
        g.link(6, "ob--f", 7)
        g.link(7, "cb--f", 8)
        val expected = edges(g)
        g.link(8, "put", 9)
        val result = solve(g, setOf(0, -1), g.vertices)
        val ends = setOf(2, 3, 4, 6, 8)
        assertEquals(ends.flatMap { listOf(Path(0, it), Path(-1, it)) }.toSet(), result.paths)
        assertEquals(expected, edges(result.graph))
    }

    @Test
    fun equalFreeMasksCanReceiveDifferentFieldAnswers() {
        val g = FieldsGraph()
        g.link(0, "normal", 2)
        g.link(0, "normal", 3)
        g.link(-1, "ob--f", 4)
        g.link(4, "cb--f", 2)
        g.link(-2, "ob--f", 5)
        g.link(5, "cb--f", 3)
        val expected = edges(g)
        g.link(4, "pass", 5)
        val result = solve(g, setOf(0, -1, -2), setOf(2, 3))
        assertEquals(setOf(Path(0, 2), Path(0, 3), Path(-1, 2), Path(-2, 3)), result.paths)
        assertEquals(expected, edges(result.graph))
    }

    @Test
    fun deepReachableChainSharesOnlyItsFinalCycle() {
        val depth = 50_000
        val next = (0 until depth).associateWith { listOf(it + 1) }.toMutableMap()
        next[depth] = listOf(depth - 1)
        next[-1] = listOf(-1)
        val columns = HashMap<Int, BitSet>()
        PrefixComponents(next).propagate(intArrayOf(0), columns)
        assertEquals(depth + 1, columns.size)
        assertEquals(BitSet().apply { set(0) }, columns[depth])
        kotlin.test.assertSame(columns[depth], columns[depth - 1])
        kotlin.test.assertNotSame(columns[depth], columns[depth - 2])
    }
}
