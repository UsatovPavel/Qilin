package org.cfl_idr_with_gll

import org.cfl_idr_with_gll.grammar.dyckAlphaGrammarKParity
import org.cfl_idr_with_gll.grammar.dyckBetaGrammar
import org.cfl_idr_with_gll.grammar.dyckBetaGrammarKParity
import org.cfl_idr_with_gll.graph.parseDyckComponent
import org.cfl_idr_with_gll.models.Path
import org.cfl_idr_with_gll.terminal.DefaultTerminalFormat
import org.ucfs.input.CallLoopInputGraph
import org.ucfs.input.InputGraph
import org.ucfs.input.TerminalInputLabel
import org.ucfs.parser.DeltaGll
import org.ucfs.rsm.symbol.ITerminal
import org.ucfs.rsm.symbol.Term
import java.util.Collections
import java.util.function.Consumer

data class QueryPhaseStats(
	val phase: String,
	val starts: Set<Int>,
	val vertices: Int,
	val logicalEdges: Long,
	val roots: Int
)

internal enum class CallBoundary { BALANCED, INITIAL_RETURNS, PARTIAL }

private typealias QueryGraph = InputGraph<Int, TerminalInputLabel>

internal fun interface QueryParser {
	fun parse(graph: QueryGraph, pair: (Int, Int) -> Unit, emit: (Int, ITerminal, Int) -> Unit)
}

internal data class QuerySummary(val paths: QueryPaths, val graph: QueryGraph, val prepared: BetaInput? = null)

/**
 * Run PAR (k = 1) with full GLL forests. Only the requested sources seed the parser.
 * Pass every successful nontrivial root's terminal edges to the next phase. Filtering
 * those witnesses by target would also remove paths ending at intermediate vertices.
 * Only the returned pairs and the reported root count are restricted to the targets.
 */
@JvmOverloads
fun getQueryMROverApproxStreaming(
	graph: InputGraph<Int, TerminalInputLabel>,
	sources: Set<Int>,
	targets: Set<Int>,
	onPhase: Consumer<QueryPhaseStats>? = null
): Set<Path<Int>> = refineQueries(graph, sources, targets, onPhase, CallBoundary.BALANCED)

/**
 * Query variant for object sources with an unknown incoming call stack.
 * Unmatched returns may precede or separate balanced fragments. Pending calls
 * must still be closed, e.g. by explicit END loops. Field matching is unchanged.
 * This assumes unrestricted incoming contexts, not arbitrary per-source masks.
 */
@JvmOverloads
fun getQueryMRWithInitialReturns(
	graph: InputGraph<Int, TerminalInputLabel>,
	sources: Set<Int>,
	targets: Set<Int>,
	onPhase: Consumer<QueryPhaseStats>? = null
): Set<Path<Int>> = refineQueries(graph, sources, targets, onPhase, CallBoundary.INITIAL_RETURNS)

/**
 * Paths can start or finish inside callees. Calls are balanced except for unmatched
 * returns at the start and pending calls at the end, with balanced segments between.
 * An explicit "reset" edge separates independent call segments. Field matching
 * and field parity span the entire path. Reaching a target alone never resets calls.
 */
@JvmOverloads
fun getQueryMRWithPartialCalls(
	graph: InputGraph<Int, TerminalInputLabel>,
	sources: Set<Int>,
	targets: Set<Int>,
	onPhase: Consumer<QueryPhaseStats>? = null
): Set<Path<Int>> = refineQueries(fieldPrefixes(graph, sources), sources, targets, onPhase, CallBoundary.PARTIAL)

internal fun refineQueries(
	graph: QueryGraph,
	sources: Set<Int>,
	targets: Set<Int>,
	onPhase: Consumer<QueryPhaseStats>?,
	boundary: CallBoundary,
	parse: ((QueryPhase, QueryGraph) -> QuerySummary)? = null
): Set<Path<Int>> {
	require(graph.vertices.containsAll(sources)) { "query source not in graph" }
	require(graph.vertices.containsAll(targets)) { "query target not in graph" }
	if (sources.isEmpty() || targets.isEmpty()) return emptySet()
	val calls = QueryPhase(sources, targets, true, boundary, onPhase)
	val fields = QueryPhase(sources, targets, false, boundary, onPhase)
	val stable = graph.javaClass == InputGraph::class.java && boundary == CallBoundary.PARTIAL
	var current = graph
	while (true) {
		val before = logicalEdgeCount(current)
		val alpha = parse?.invoke(calls, current) ?: if (stable) calls.prepare(current) else calls.parse(current)
		if (alpha.paths.isEmpty()) return emptySet()
		// Compare raw phase inputs, before mate filtering. On a physical
		// graph every returned edge is an input edge, duplicates removed.
		val middle = alpha.prepared?.rawSize ?: if (stable) logicalEdgeCount(alpha.graph) else -1L
		// The preceding beta retained every edge of every successful path.
		// If alpha kept its entire support, beta cannot lose or gain a path.
		// The first alpha has no preceding beta to reuse.
		if (stable && middle == before) {
			fields.confirm(alpha, middle)?.let { return it }
		}
		val beta = parse?.invoke(fields, alpha.graph) ?: alpha.prepared?.let(fields::consume) ?: fields.parse(alpha.graph)
		if (beta.paths.isEmpty()) return emptySet()
		val after = logicalEdgeCount(beta.graph)
		check(after <= before) { "query refinement introduced edges" }
		if (after == before) return alpha.paths.commonPaths(beta.paths)
		if (after == middle) {
			onPhase?.accept(stableStats("alpha", beta.graph, sources, after, alpha.paths.size))
			onPhase?.accept(stableStats("beta", beta.graph, sources, after, beta.paths.size))
			return alpha.paths.commonPaths(beta.paths)
		}
		current = beta.graph
	}
}

// A phase returning its entire input proves that the shared mate filter
// kept every edge. The preceding phase still has every successful path in
// that support and cannot gain new ones. Report skipped confirmations on
// the stable graph, whose vertices and starts may differ from earlier input.
private fun stableStats(
	name: String, graph: QueryGraph, sources: Set<Int>, edges: Long, size: Int
): QueryPhaseStats {
	val starts = sources.filterTo(HashSet()) { it in graph.vertices }
	return QueryPhaseStats(name, Collections.unmodifiableSet(starts), graph.vertices.size, edges, size)
}

// Keep only the bindings needed to read the live beta session across
// the next alpha. No phase graph, witness expansion or answer arrays.
private class BetaBindings(
	private val session: DeltaGll<Int, TerminalInputLabel>,
	private val groups: Map<Int, List<Int>>,
	private val roots: Map<Int, Int>,
	val size: Int
) {
	fun intersect(alpha: QueryPaths): QueryPaths {
		val rows = session.acceptedRows().toMutableMap()
		for ((key, duplicates) in groups) {
			val row = rows[key] ?: continue
			for (source in duplicates) rows[source] = row
		}
		return alpha.commonPaths(rows, roots)
	}
}

/**
 * One session per grammar and refinement run. Subsequent inputs are subgraphs of the
 * first phase input. With k = 1 every remaining label keeps its parity bit, so the first
 * RSM recognizes exactly the same paths on the remaining alphabet. Still repeat the
 * mate filter before updating the forest: losing one bracket can remove its partner.
 */
internal class QueryPhase(
	private val sources: Set<Int>,
	private val targets: Set<Int>,
	private val alpha: Boolean,
	private val boundary: CallBoundary,
	private val onPhase: Consumer<QueryPhaseStats>?
) {
	private var parser: QueryParser? = null
	private var fieldSession: DeltaGll<Int, TerminalInputLabel>? = null
	private var previous: BetaBindings? = null

	fun confirm(alpha: QuerySummary, edges: Long): QueryPaths? {
		val saved = previous ?: return null
		onPhase?.accept(stableStats("beta", alpha.graph, sources, edges, saved.size))
		return saved.intersect(alpha.paths)
	}

	fun parse(input: QueryGraph): QuerySummary = compute(input, null, false)

	// The fused path hands the filtered graph directly to beta. A caller
	// requesting a standalone phase via parse still gets the raw support.
	fun prepare(input: QueryGraph): QuerySummary {
		check(alpha && boundary == CallBoundary.PARTIAL && input.javaClass == InputGraph::class.java)
		return compute(input, null, true)
	}

	fun consume(input: BetaInput): QuerySummary {
		check(!alpha && boundary == CallBoundary.PARTIAL)
		return compute(input.graph, input, false)
	}

	private fun compute(input: QueryGraph, ready: BetaInput?, prepare: Boolean): QuerySummary {
		previous = null
		val (calls, fields, graph) = if (ready != null) {
			Triple(ready.calls, ready.fields, ready.graph)
		} else {
			parseDyckComponent(input, DefaultTerminalFormat, boundary)
		}
		val starts = sources.filterTo(HashSet()) { it in graph.vertices }
		if (starts.isEmpty() || targets.none { it in graph.vertices }) {
			return QuerySummary(QueryPaths.Builder().build(), InputGraph())
		}
		starts.forEach(graph::addStartVertex)
		val active = parser ?: run {
			val reset = boundary == CallBoundary.PARTIAL &&
				graph.edges.values.any { edges -> edges.any { it.label.toString() == "reset" } }
			buildParser(calls, fields, reset).also { parser = it }
		}
		val copies = if (input.javaClass == InputGraph::class.java && boundary == CallBoundary.PARTIAL) {
			NeutralCopies.create(graph, starts, !alpha, targets)
		} else {
			null
		}
		val parsed = copies?.graph ?: graph
		val groups = if (input.javaClass == InputGraph::class.java && boundary == CallBoundary.PARTIAL) {
			equivalentStarts(graph, starts)
		} else {
			emptyMap()
		}
		for (duplicates in groups.values) parsed.startVertices.removeAll(duplicates)

		val answers = QueryPaths.Builder()
		val visit: ((Int, ITerminal, Int) -> Unit) -> Unit = { record ->
			val emit: (Int, org.ucfs.rsm.symbol.ITerminal, Int) -> Unit = { from, label, to ->
				record(from, label, to)
				for (other in groups[from].orEmpty()) record(other, label, to)
			}
			if (copies != null) {
				copies.expand(active, targets, answers, emit)
			} else {
				active.parse(parsed, { from, to ->
					if (to in targets) answers.add(from, to)
				}, emit)
			}
		}
		val prepared = if (prepare) betaInput(visit) else null
		val witnesses = prepared?.graph ?: witnessGraph(graph, visit)
		val paths = answers.build().withEquivalentStarts(groups)
		if (input.javaClass == InputGraph::class.java && boundary == CallBoundary.PARTIAL) {
			fieldSession?.let {
				previous = BetaBindings(it, groups, copies?.roots.orEmpty(), paths.size)
			}
		}
		onPhase?.accept(
			QueryPhaseStats(
				if (alpha) "alpha" else "beta", Collections.unmodifiableSet(starts),
				graph.vertices.size, logicalEdgeCount(graph), paths.size
			)
		)
		return QuerySummary(paths, witnesses, prepared)
	}

	private fun buildParser(calls: List<String>, fields: List<String>, reset: Boolean): QueryParser {
		val format = DefaultTerminalFormat
		val grammar = when {
			alpha -> dyckAlphaGrammarKParity(format, calls, fields, 1, boundary, reset)
			boundary == CallBoundary.BALANCED -> dyckBetaGrammarKParity(format, calls, fields, 1)
			// Omitted boundary calls may have either parity.
			else -> dyckBetaGrammar(format, calls, fields, reset)
		}
		if (alpha && boundary == CallBoundary.PARTIAL) {
			val session = DeltaGll.AllEnds<Int, TerminalInputLabel>(grammar.rsm)
			return QueryParser(session::parse)
		}
		val session = DeltaGll<Int, TerminalInputLabel>(grammar.rsm)
		if (!alpha) fieldSession = session
		return QueryParser { graph, pair, emit ->
			session.update(graph)
			session.visit({ u, v ->
				if (u != v) pair(u, v)
				u != v
			}, emit)
		}
	}
}

private fun logicalEdgeCount(graph: QueryGraph): Long {
	var count = graph.edges.values.sumOf { it.size.toLong() }
	if (graph is CallLoopInputGraph) {
		for (vertex in graph.vertices) {
			count += graph.callSites(vertex, true).cardinality().toLong()
			count += graph.callSites(vertex, false).cardinality().toLong()
		}
	}
	return count
}

/**
 * A start with no incoming edge occurs only as the first vertex of a path.
 * Replacing its sole normal edge by another start's edge to the same vertex
 * preserves every suffix, including paths ending outside the query.
 */
internal fun equivalentStarts(graph: QueryGraph, starts: Set<Int>): Map<Int, List<Int>> {
	if (graph.javaClass != InputGraph::class.java || starts.size < 2) return emptyMap()
	val candidates = HashSet(starts)
	for (edges in graph.edges.values) {
		for (edge in edges) candidates.remove(edge.targetVertex)
	}
	val first = HashMap<Int, Int>()
	val groups = HashMap<Int, MutableList<Int>>()
	for (start in starts) {
		if (start !in candidates) continue
		val edge = graph.edges[start]?.singleOrNull()
		if (edge != null && edge.label.terminal == Term("normal")) {
			val representative = first.putIfAbsent(edge.targetVertex, start)
			if (representative != null) groups.getOrPut(representative) { ArrayList() }.add(start)
		}
	}
	return groups
}
