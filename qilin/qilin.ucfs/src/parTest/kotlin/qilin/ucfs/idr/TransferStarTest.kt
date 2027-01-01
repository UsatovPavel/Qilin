package qilin.ucfs.idr

import kotlin.test.assertEquals
import kotlin.test.assertSame
import kotlin.test.assertTrue
import org.junit.Test
import org.cfl_idr_with_gll.getQueryMRWithPartialCalls
import org.ucfs.input.InputGraph
import org.ucfs.input.TerminalInputLabel
import org.ucfs.rsm.symbol.Term
import qilin.ucfs.idr.IdrExport.IdrEdge

class TransferStarTest {
    private fun pass(x: Int, y: Int) = IdrEdge(x, y, "pass")
    private val dense = (0..5).flatMap { x -> (5..10).map { y -> pass(x, y) } }
    private fun paths(edges: List<IdrEdge>): Set<Pair<Int, Int>> {
        val g = InputGraph<Int, TerminalInputLabel>()
        for (i in 0..31) g.addVertex(i)
        for ((x,y,l) in edges) g.addEdge(x, TerminalInputLabel(Term(l)), y)
        return getQueryMRWithPartialCalls(g, (0..14).toSet(), (0..14).toSet())
            .mapTo(HashSet()) { it.source to it.target }
    }

    @Test fun noSavingKeepsOriginal() {
        for (edges in listOf(emptyList(), listOf(pass(0, 1)), listOf(pass(0, 1), pass(1, 2)))) {
            assertSame(edges, TransferStar.reduce(31, edges))
        }
    }

    @Test fun pivotNeedsNoSelfLoop() {
        val original = dense - pass(5, 5)
        val reduced = TransferStar.reduce(31, original)
        assertTrue(reduced.size < original.size)
        assertTrue(pass(5, 5) !in reduced)
        assertEquals(paths(original), paths(reduced))
    }

    @Test fun preservesActualLoopAndOrdinaryEdges() {
        val other = listOf(IdrEdge(11, 0, "op--9"), IdrEdge(10, 12, "cp--9"),
            IdrEdge(13, 0, "normal"), IdrEdge(10, 14, "normal"))
        val reduced = TransferStar.reduce(31, dense + other)
        assertEquals(12 + other.size, reduced.size)
        assertTrue(IdrEdge(5, 31, "put") in reduced)
        assertTrue(IdrEdge(31, 5, "take") in reduced)
        assertTrue(reduced.containsAll(other))
        assertEquals(paths(dense + other), paths(reduced))
    }

    @Test fun coveredProductAndMixedProduct() {
        val mixed = listOf(IdrEdge(1, 21, "put"), IdrEdge(13, 21, "put"), IdrEdge(21, 8, "take"))
        val product = (0..5).map { IdrEdge(it, 20, "put") } + (5..10).map { IdrEdge(20, it, "take") }
        val original = product + mixed
        val reduced = TransferStar.reduce(31, original)
        assertTrue(reduced.containsAll(mixed))
        assertSame(original, reduced)
        assertEquals(paths(original), paths(reduced))
    }

    @Test fun cannotTransferInsideMatchedField() {
        val bracket = listOf(IdrEdge(11, 0, "ob--1"), IdrEdge(10, 12, "cb--1"))
        val original = dense + bracket
        val result = paths(TransferStar.reduce(31, original))
        assertEquals(paths(original), result)
        assertTrue(11 to 12 !in result)
    }
}
