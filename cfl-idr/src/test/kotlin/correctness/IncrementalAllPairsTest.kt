package correctness

import org.cfl_idr_with_gll.getMROverApprox
import org.cfl_idr_with_gll.getUnderApprox
import org.ucfs.input.InputGraph
import org.ucfs.input.TerminalInputLabel
import org.ucfs.rsm.symbol.Term
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals

class IncrementalAllPairsTest {
	@Test
	fun parityMatchesFreshParityKOneAcrossComponentSplits() {
		val random = Random(541)
		val labels = listOf("normal", "op--1", "cp--1", "ob--2", "cb--2", "op--3", "cp--3")
		repeat(36) { test ->
			val graph = InputGraph<Int, TerminalInputLabel>()
			for (i in 0..9) graph.addVertex(i)
			fun edge(a: Int, s: String, b: Int) = graph.addEdge(a, TerminalInputLabel(Term(s)), b)
			edge(0, "normal", 1)
			edge(1, "op--7", 6)
			edge(7, "cp--7", 8)
			edge(8, "normal", 9)
			repeat(14) { edge(random.nextInt(7), labels.random(random), random.nextInt(7)) }
			val under = if (test % 2 == 0) getUnderApprox(graph) else emptySet()
			val vf = test % 3 == 0
			// Same k and same languages, but parityK still runs the original full GLL on every new graph.
			val fresh = getMROverApprox(graph, "parityK", 1, under, vf)
			assertEquals(fresh, getMROverApprox(graph, "parity", 1, under, vf), "graph $test")
		}
	}
}
