package correctness

import org.cfl_idr_with_gll.*
import org.cfl_idr_with_gll.grammar.*
import org.cfl_idr_with_gll.graph.parseDyckComponent
import org.cfl_idr_with_gll.models.Path
import org.cfl_idr_with_gll.terminal.DefaultTerminalFormat
import org.ucfs.input.CallLoopInputGraph
import org.ucfs.input.InputGraph
import org.ucfs.input.TerminalInputLabel
import org.ucfs.parser.Gll
import org.ucfs.rsm.symbol.Term
import java.util.BitSet
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

private typealias Graph = InputGraph<Int, TerminalInputLabel>

class IncrementalQueryTest {
	private val sources = setOf(0, 1)
	private val targets = setOf(3, 4)

	private fun snapshot(graph: Graph) = buildSet {
		for (u in graph.vertices) {
			add("v $u")
			for (e in graph.getEdges(u)) add("$u ${e.label} ${e.targetVertex}")
			if (graph is CallLoopInputGraph) {
				for (open in listOf(true, false)) {
					add("mask $u $open ${graph.callSites(u, open)}")
				}
			}
		}
	}

	private data class ReferenceSummary(val paths: Set<Path<Int>>, val graph: Graph)

	@Test
	fun phaseSnapshotsRetainDistinctPairsAcrossTheFullIntRange() {
		val input = listOf(
			Path(Int.MIN_VALUE, 0), Path(-1, Int.MAX_VALUE), Path(-1, 0),
			Path(-1, Int.MIN_VALUE), Path(2, 1), Path(2, 1), Path(2, 0)
		)
		fun snapshot(pairs: List<Path<Int>>) = QueryPaths.Builder().apply {
			for (p in pairs) add(p.source, p.target)
		}.build()
		val left = snapshot(input)
		val right = input.drop(2) + Path(2, Int.MAX_VALUE)
		assertEquals(input.toSet(), left)
		assertEquals(left, input.toSet())
		assertEquals(input.toSet().hashCode(), left.hashCode())
		val untyped: Set<Any?> = left
		assertTrue(Path<Any?>(2, null) !in untyped)
		assertTrue(Path<Any>(2, "1") !in untyped)
		assertTrue(Path(2L, 1L) !in untyped)
		assertEquals(input.toSet(), left.toList().toSet())
		assertEquals(input.toSet() intersect right.toSet(), left.commonPaths(snapshot(right)))
		assertTrue(left.commonPaths(snapshot(emptyList())).isEmpty())
		assertEquals(input.toSet(), left)
	}

	// Reference: rebuild the alphabet, grammar and GLL from scratch, including for the last pass.
	private fun reference(input: Graph, alpha: Boolean, mode: CallBoundary): ReferenceSummary {
		val format = DefaultTerminalFormat
		val (calls, fields, graph) = parseDyckComponent(input, format, mode)
		val starts = sources intersect graph.vertices
		if (starts.isEmpty() || targets.none { it in graph.vertices }) return ReferenceSummary(emptySet(), Graph())
		starts.forEach(graph::addStartVertex)
		val grammar = when {
			alpha -> dyckAlphaGrammarKParity(format, calls, fields, 1, mode)
			mode == CallBoundary.BALANCED -> dyckBetaGrammarKParity(format, calls, fields, 1)
			else -> dyckBetaGrammar(format, calls, fields)
		}
		val roots = Gll.gll(grammar.rsm, graph).parse()
		val pairs = extractNonTrivialPaths(roots).filterTo(HashSet()) { it.target in targets }
		return ReferenceSummary(pairs, extractWitnessGraph(roots, graph))
	}

	private fun checkGraph(initial: Graph, mode: CallBoundary): Int {
		val alpha = QueryPhase(sources, targets, true, mode, null)
		val beta = QueryPhase(sources, targets, false, mode, null)
		var current = initial
		var calls = 0
		var expected: Set<Path<Int>> = emptySet()
		loop@ while (true) {
			val before = snapshot(current)
			var left = emptySet<Path<Int>>()
			for (phase in listOf(alpha, beta)) {
				val ref = reference(current, phase === alpha, mode)
				val got = phase.parse(current)
				calls++
				assertEquals(ref.paths, got.paths)
				assertEquals(snapshot(ref.graph), snapshot(got.graph))
				if (ref.paths.isEmpty()) break@loop
				if (phase === alpha) left = ref.paths
				if (phase === beta && before == snapshot(ref.graph)) {
					expected = left intersect ref.paths
					break@loop
				}
				current = ref.graph
			}
		}
		val actual = when (mode) {
			CallBoundary.BALANCED -> getQueryMROverApproxStreaming(initial, sources, targets)
			CallBoundary.INITIAL_RETURNS -> getQueryMRWithInitialReturns(initial, sources, targets)
			CallBoundary.PARTIAL -> getQueryMRWithPartialCalls(initial, sources, targets)
		}
		assertEquals(expected, actual)
		return calls
	}

	@Test
	fun everyPhaseMatchesFreshParseIncludingBothLoopOrigins() {
		val random = Random(501)
		val labels = listOf("normal", "op--1", "cp--1", "op--2", "cp--2", "ob--1", "cb--1", "ob--2", "cb--2")
		for (mode in CallBoundary.values()) {
			var repeated = 0
			repeat(36) { case ->
				val graph = if (case % 2 == 0) CallLoopInputGraph() else Graph()
				for (i in 0..5) graph.addVertex(i)
				fun edge(a: Int, s: String, b: Int) = graph.addEdge(a, TerminalInputLabel(Term(s)), b)
				edge(0, "normal", 3)
				edge(0, "op--1", 0)
				edge(0, "cp--1", 4)
				edge(5, "normal", 5)
				if (graph is CallLoopInputGraph) {
					graph.addCallLoops(0, true, BitSet().apply { set(1, 3) })
					graph.addCallLoops(4, false, BitSet().apply { set(1) })
				}
				repeat(12) { edge(random.nextInt(5), labels.random(random), random.nextInt(5)) }
				val original = snapshot(graph)
				if (checkGraph(graph, mode) >= 4) repeated++
				assertEquals(original, snapshot(graph))
			}
			assertTrue(repeated > 0)
		}
	}
}
