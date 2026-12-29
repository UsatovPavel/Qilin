package correctness

import org.cfl_idr_with_gll.NeutralCopies
import org.cfl_idr_with_gll.QueryParser
import org.cfl_idr_with_gll.QueryPaths
import org.cfl_idr_with_gll.models.Path
import org.cfl_idr_with_gll.models.SppfEdge
import org.ucfs.input.InputGraph
import org.ucfs.input.TerminalInputLabel
import org.ucfs.rsm.symbol.Term
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull

class OriginReplayTest {
    private val normal = Term("normal")
    private val other = Term("ob--unused")
    private val input = InputGraph<Int, TerminalInputLabel>().apply {
        for (v in 0..68) addVertex(v)
        addEdge(0, TerminalInputLabel(normal), 1)
        for (v in 2..65) {
            addEdge(1, TerminalInputLabel(normal), v)
            addEdge(v, TerminalInputLabel(other), 1)
            addEdge(v, TerminalInputLabel(normal), 1)
        }
        addEdge(2, TerminalInputLabel(normal), 1)
        addEdge(2, TerminalInputLabel(normal), 66)
        addEdge(66, TerminalInputLabel(normal), 67)
    }

    @Test
    fun repeatedTerminalRestoresEachPhysicalOccurrenceOnce() {
        val copies = assertNotNull(NeutralCopies.create(input, setOf(0), false))
        val emitted = mutableListOf<SppfEdge<Int>>()
        val parser = QueryParser { _, _, emit ->
            repeat(2) { emit(1, normal, 1) }
        }
        copies.expand(parser, emptySet(), QueryPaths.Builder()) { a, t, b ->
            emitted.add(SppfEdge(a, t, b))
        }
        val expected = (2..65).flatMap { v ->
            listOf(SppfEdge(1, normal, v), SppfEdge(v, normal, 1))
        } + SppfEdge(2, normal, 1)
        assertEquals(expected.size, emitted.size)
        assertEquals(expected.groupingBy { it }.eachCount(), emitted.groupingBy { it }.eachCount())
    }

    @Test
    fun acceptedEndRestoresUnrequestedExtensionsWithoutStaleTerminalMarks() {
        val copies = assertNotNull(NeutralCopies.create(input, setOf(0), false))
        copies.expand(QueryParser { _, _, emit -> emit(1, other, 1) }, emptySet(), QueryPaths.Builder()) { _, _, _ -> }
        val emitted = mutableSetOf<SppfEdge<Int>>()
        val answers = QueryPaths.Builder()
        copies.expand(QueryParser { _, pair, _ -> pair(0, 1) }, setOf(66, 68), answers) { a, t, b ->
            emitted.add(SppfEdge(a, t, b))
        }
        assertEquals(setOf(Path(0, 66)), answers.build())
        val expected = (2..65).map { v -> SppfEdge(1, normal, v) }.toSet() +
            SppfEdge(2, normal, 66) + SppfEdge(66, normal, 67)
        assertEquals(expected, emitted)
    }

    @Test
    fun terminalMarksAreIndependentAcrossMachineWords() {
        val graph = InputGraph<Int, TerminalInputLabel>().apply {
            for (v in 0..2) addVertex(v)
            addEdge(0, TerminalInputLabel(normal), 1)
            addEdge(1, TerminalInputLabel(normal), 2)
            for (i in 0..129) addEdge(2, TerminalInputLabel(Term("ob--$i")), 1)
        }
        val copies = assertNotNull(NeutralCopies.create(graph, setOf(0), false))
        for (i in listOf(0, 64, 128)) {
            val label = Term("ob--$i")
            val emitted = mutableListOf<SppfEdge<Int>>()
            copies.expand(QueryParser { _, _, emit -> emit(1, label, 1) }, emptySet(), QueryPaths.Builder()) { a, t, b ->
                emitted.add(SppfEdge(a, t, b))
            }
            assertEquals(2, emitted.size)
            assertEquals(setOf(SppfEdge(2, label, 1), SppfEdge(1, normal, 2)), emitted.toSet())
        }
    }
}
