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

	@Test
	fun expandAllCopyOriginsBeforeTheNextPhase() {
		val graph = Graph()
		for (v in 0..15) graph.addVertex(v)
		fun edge(a: Int, s: String, b: Int) = graph.addEdge(a, TerminalInputLabel(Term(s)), b)
		edge(0, "normal", 2)
		edge(2, "normal", 3)
		edge(2, "normal", 5)
		edge(3, "normal", 2)
		edge(5, "normal", 6)
		edge(2, "ob--1", 7)
		edge(7, "normal", 8)
		edge(7, "normal", 9)
		edge(8, "cb--1", 4)
		edge(7, "cb--1", 4)
		edge(6, "normal", 10)
		edge(1, "normal", 10)
		edge(11, "normal", 12)
		edge(12, "normal", 11)
		edge(13, "normal", 13)
		edge(4, "op--9", 14)
		edge(14, "cp--9", 15)
		val copy = NeutralCopies.create(graph, sources, false)!!
		assertEquals(setOf(3, 5, 6, 8, 9, 12), graph.vertices - copy.graph.vertices)
		val fields = NeutralCopies.create(graph, sources, true)!!
		assertEquals(setOf(14, 15), copy.graph.vertices - fields.graph.vertices)
		for (mode in CallBoundary.values()) checkGraph(graph, mode)
		val phase = QueryPhase(sources, targets, false, CallBoundary.PARTIAL, null)
		val support = snapshot(phase.parse(graph).graph)
		assertTrue("7 normal 8" in support && "7 normal 9" !in support)
		assertTrue("8 cb--1 4" in support && "7 cb--1 4" in support)
		assertTrue("5 normal 6" in support)
		checkGraph(graph, CallBoundary.PARTIAL)
	}

	@Test
	fun betaRestoresEveryLabelAndSplitsWhenTheReturnDisappears() {
		val graph = Graph()
		for (v in 0..8) graph.addVertex(v)
		fun edge(a: Int, s: String, b: Int) = graph.addEdge(a, TerminalInputLabel(Term(s)), b)
		edge(0, "normal", 2)
		edge(1, "normal", 2)
		edge(2, "op--9", 3)
		edge(3, "cp--8", 2)
		edge(2, "ob--1", 2)
		edge(3, "ob--1", 2)
		edge(2, "cb--1", 3)
		edge(2, "normal", 5)
		edge(5, "normal", 6)
		edge(3, "normal", 4)
		edge(4, "normal", 4)
		edge(7, "ob--2", 8)
		edge(8, "cb--2", 7)
		val projection = NeutralCopies.create(graph, sources, true)!!.graph
		assertTrue(3 !in projection.vertices && 2 in projection.vertices)
		assertTrue(7 in projection.vertices && 8 in projection.vertices)
		val labels = projection.getEdges(2).filter { it.targetVertex == 2 }.map { it.label.toString() }
		assertEquals(listOf("cb--1", "cp--8", "ob--1", "op--9"), labels.sorted())
		val stats = mutableListOf<QueryPhaseStats>()
		val phase = QueryPhase(sources, targets, false, CallBoundary.PARTIAL) { stats.add(it) }
		repeat(3) { step ->
			val ref = reference(graph, false, CallBoundary.PARTIAL)
			val actual = phase.parse(graph)
			assertEquals(ref.paths, actual.paths)
			assertEquals(snapshot(ref.graph), snapshot(actual.graph))
			assertTrue("5 normal 6" in snapshot(actual.graph))
			assertTrue("3 ob--1 2" in snapshot(actual.graph))
			assertEquals(graph.edges.values.sumOf { it.size.toLong() }, stats.last().logicalEdges)
			assertEquals(graph.vertices.size, stats.last().vertices)
			checkGraph(graph, CallBoundary.PARTIAL)
			if (step == 0) {
				graph.edges.getValue(3).removeAll { it.targetVertex == 2 && it.label.toString() == "cp--8" }
				assertTrue(3 in NeutralCopies.create(graph, sources, true)!!.graph.vertices)
			} else if (step == 1) {
				edge(3, "cp--8", 2)
			}
		}
	}

	@Test
	fun keepSourcesAndNonPhysicalInputsSeparate() {
		val graph = Graph()
		for (v in 0..4) graph.addVertex(v)
		for (u in 0..4) {
			graph.addEdge(u, TerminalInputLabel(Term("normal")), (u + 1) % 5)
			graph.addEdge(u, TerminalInputLabel(Term("normal")), u)
		}
		assertEquals(null, NeutralCopies.create(graph, sources, true))
		assertEquals(null, NeutralCopies.create(CallLoopInputGraph(), sources, true))
		checkGraph(graph, CallBoundary.PARTIAL)
	}

	@Test
	fun compareChangingCopyForestsToTheOriginalGraph() {
		val random = Random(5010)
		val labels = listOf("normal", "normal", "op--1", "cp--1", "ob--1", "cb--1")
		repeat(100) {
			val graph = Graph()
			for (i in 0..12) graph.addVertex(i)
			for (i in 2..12) graph.addEdge(random.nextInt(i), TerminalInputLabel(Term(labels.random(random))), i)
			repeat(6) { graph.addEdge(random.nextInt(13), TerminalInputLabel(Term(labels.random(random))), random.nextInt(13)) }
			checkGraph(graph, CallBoundary.PARTIAL)
		}
	}

	@Test
	fun restoreGroupedStartsAndTheirUnrequestedFirstEdges() {
		val graph = Graph()
		for (v in 0..10) graph.addVertex(v)
		fun edge(a: Int, s: String, b: Int) = graph.addEdge(a, TerminalInputLabel(Term(s)), b)
		edge(0, "normal", 2)
		edge(1, "normal", 2)
		edge(5, "normal", 2)
		edge(6, "op--9", 2)
		edge(7, "normal", 2)
		edge(7, "normal", 8)
		edge(8, "normal", 5)
		edge(2, "normal", 9)
		edge(9, "normal", 3)
		val all = setOf(0, 1, 5, 6, 7)
		assertEquals(mapOf(0 to listOf(1)), equivalentStarts(graph, all))
		val stats = mutableListOf<QueryPhaseStats>()
		val alpha = QueryPhase(all, setOf(3), true, CallBoundary.PARTIAL) { stats.add(it) }
		val first = alpha.parse(graph)
		assertEquals(all.map { Path(it, 3) }.toSet(), first.paths)
		assertEquals(all, stats.single().starts)
		assertEquals(5, stats.single().roots)
		assertTrue("1 normal 2" in snapshot(first.graph))
		checkGraph(graph, CallBoundary.PARTIAL)
		val noTargets = QueryPhase(sources, setOf(6), true, CallBoundary.PARTIAL, null).parse(graph)
		assertTrue(noTargets.paths.isEmpty())
		assertTrue("0 normal 2" in snapshot(noTargets.graph) && "1 normal 2" in snapshot(noTargets.graph))
		val masked = CallLoopInputGraph()
		masked.addEdge(0, TerminalInputLabel(Term("normal")), 2)
		masked.addEdge(1, TerminalInputLabel(Term("normal")), 2)
		assertTrue(equivalentStarts(masked, sources).isEmpty())
	}

	@Test
	fun removedIncomingEdgesCanEnableNewSourceGroups() {
		val graph = Graph()
		for (v in 0..6) graph.addVertex(v)
		for (v in sources) graph.addEdge(v, TerminalInputLabel(Term("normal")), 2)
		graph.addEdge(2, TerminalInputLabel(Term("normal")), 3)
		graph.addEdge(6, TerminalInputLabel(Term("normal")), 1)
		val phase = QueryPhase(sources, targets, true, CallBoundary.PARTIAL, null)
		assertTrue(equivalentStarts(graph, sources).isEmpty())
		val first = phase.parse(graph)
		assertEquals(1, equivalentStarts(first.graph, sources).size)
		val again = phase.parse(first.graph)
		assertEquals(first.paths, again.paths)
		assertEquals(snapshot(first.graph), snapshot(again.graph))
	}

	@Test
	fun repeatedConsumersExpandTheSamePhysicalLoopOnlyOnce() {
		val graph = Graph()
		for (v in 0..5) graph.addVertex(v)
		fun edge(a: Int, s: String, b: Int) = graph.addEdge(a, TerminalInputLabel(Term(s)), b)
		edge(0, "ob--1", 2)
		edge(1, "ob--1", 2)
		for (v in 2..5) {
			edge(v, "normal", if (v == 5) 2 else v + 1)
			edge(v, "cb--1", v)
		}
		val projection = NeutralCopies.create(graph, sources, true)!!
		val consumers = QueryParser { _, _, emit ->
			repeat(8) { emit(2, Term("cb--1"), 2) }
		}
		repeat(2) {
			val seen = mutableListOf<Int>()
			projection.expand(consumers, targets, QueryPaths.Builder()) { a, _, b ->
				assertEquals(a, b)
				seen.add(a)
			}
			assertEquals((2..5).toList(), seen.sorted())
		}
		checkGraph(graph, CallBoundary.PARTIAL)
	}

	@Test
	fun alphaSharesNormalCyclesButChecksInternalCallsAndFieldParity() {
		val graph = Graph()
		for (v in 0..8) graph.addVertex(v)
		fun edge(a: Int, s: String, b: Int) = graph.addEdge(a, TerminalInputLabel(Term(s)), b)
		edge(0, "normal", 2)
		edge(1, "normal", 2)
		edge(2, "normal", 3)
		edge(3, "normal", 2)
		edge(3, "op--9", 2)
		edge(3, "cp--9", 3)
		edge(2, "ob--1", 4)
		edge(4, "cb--1", 2)
		edge(2, "op--9", 5)
		edge(5, "cp--8", 2)
		edge(5, "cp--8", 6)
		edge(4, "normal", 7)
		edge(7, "ob--1", 8)
		val projection = NeutralCopies.create(graph, sources, false)!!.graph
		assertTrue(2 in projection.vertices && 3 !in projection.vertices)
		assertTrue(4 in projection.vertices && 5 in projection.vertices)
		val phase = QueryPhase(sources, targets, true, CallBoundary.PARTIAL, null)
		for (step in 0..1) {
			val actual = phase.parse(graph)
			val ref = reference(graph, true, CallBoundary.PARTIAL)
			assertEquals(ref.paths, actual.paths)
			assertEquals(snapshot(ref.graph), snapshot(actual.graph))
			assertTrue(actual.paths.none { it.target == 4 })
			assertTrue("5 cp--8 6" !in snapshot(actual.graph))
			checkGraph(graph, CallBoundary.PARTIAL)
			if (step == 0) graph.edges.getValue(3).removeAll { it.label.toString() == "normal" }
		}
	}

	@Test
	fun alphaMergesOnlyMutuallyEvenFieldPaths() {
		val graph = Graph()
		for (v in 0..4) graph.addVertex(v)
		fun edge(a: Int, s: String, b: Int) = graph.addEdge(a, TerminalInputLabel(Term(s)), b)
		edge(0, "normal", 2)
		edge(1, "normal", 2)
		edge(2, "ob--1", 3)
		edge(3, "cb--1", 4)
		edge(4, "ob--1", 3)
		edge(3, "cb--1", 2)
		val projection = NeutralCopies.create(graph, sources, false)!!.graph
		assertEquals(setOf(0, 1, 2, 3), projection.vertices)
		val phase = QueryPhase(sources, targets, true, CallBoundary.PARTIAL, null)
		for (step in 0..1) {
			val actual = phase.parse(graph)
			val ref = reference(graph, true, CallBoundary.PARTIAL)
			assertEquals(ref.paths, actual.paths)
			assertEquals(snapshot(ref.graph), snapshot(actual.graph))
			assertTrue(actual.paths.none { it.target == 3 })
			checkGraph(graph, CallBoundary.PARTIAL)
			if (step == 0) graph.edges.getValue(4).clear()
		}
	}
}
