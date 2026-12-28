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

internal data class QuerySummary(val paths: QueryPaths, val graph: QueryGraph)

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
 * Targets can also be intermediate vertices. Reaching one never clears the stack.
 */
@JvmOverloads
fun getQueryMRWithPartialCalls(
	graph: InputGraph<Int, TerminalInputLabel>,
	sources: Set<Int>,
	targets: Set<Int>,
	onPhase: Consumer<QueryPhaseStats>? = null
): Set<Path<Int>> = refineQueries(graph, sources, targets, onPhase, CallBoundary.PARTIAL)

private fun refineQueries(
	graph: QueryGraph,
	sources: Set<Int>,
	targets: Set<Int>,
	onPhase: Consumer<QueryPhaseStats>?,
	boundary: CallBoundary
): Set<Path<Int>> {
	require(graph.vertices.containsAll(sources)) { "query source not in graph" }
	require(graph.vertices.containsAll(targets)) { "query target not in graph" }
	if (sources.isEmpty() || targets.isEmpty()) return emptySet()
	val calls = QueryPhase(sources, targets, true, boundary, onPhase)
	val fields = QueryPhase(sources, targets, false, boundary, onPhase)
	var current = graph
	while (true) {
		val before = logicalEdgeCount(current)
		val alpha = calls.parse(current)
		if (alpha.paths.isEmpty()) return emptySet()
		val beta = fields.parse(alpha.graph)
		if (beta.paths.isEmpty()) return emptySet()
		// Each phase retains a subset of the input edges, including each mask bit.
		val after = logicalEdgeCount(beta.graph)
		check(after <= before) { "query refinement introduced edges" }
		if (after == before) return alpha.paths.commonPaths(beta.paths)
		current = beta.graph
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
	private var parser: DeltaGll<Int, TerminalInputLabel>? = null
	private var callIds = emptySet<String>()
	private var fieldIds = emptySet<String>()
	private var pairedIds = emptySet<String>()

	fun parse(input: QueryGraph): QuerySummary {
		val (calls, fields, graph) = parseDyckComponent(input, DefaultTerminalFormat, boundary)
		val starts = sources.filterTo(HashSet()) { it in graph.vertices }
		if (starts.isEmpty() || targets.none { it in graph.vertices }) {
			return QuerySummary(QueryPaths.Builder().build(), InputGraph())
		}
		starts.forEach(graph::addStartVertex)
		val ordinary = input.javaClass == InputGraph::class.java && boundary == CallBoundary.PARTIAL
		val paired = if (alpha && ordinary) pairedCalls(graph, calls) else calls
		val active = session(calls, fields, paired)
		val copies = if (ordinary) {
			NeutralCopies.create(graph, starts, !alpha)
		} else {
			null
		}
		val parsed = copies?.graph ?: graph
		val groups = if (ordinary) {
			equivalentStarts(graph, starts)
		} else {
			emptyMap()
		}
		for (duplicates in groups.values) parsed.startVertices.removeAll(duplicates)
		active.update(parsed)

		val answers = QueryPaths.Builder()
		val witnesses = witnessGraph(graph) { record ->
			val emit: (Int, org.ucfs.rsm.symbol.ITerminal, Int) -> Unit = { from, label, to ->
				record(from, label, to)
				for (other in groups[from].orEmpty()) record(other, label, to)
			}
			if (copies != null) {
				copies.expand(active, targets, answers, emit)
			} else {
				active.visit({ from, to ->
					val keep = from != to && from in starts
					if (keep && to in targets) answers.add(from, to)
					keep
				}, emit)
			}
		}
		val paths = answers.build().withEquivalentStarts(groups)
		onPhase?.accept(
			QueryPhaseStats(
				if (alpha) "alpha" else "beta", Collections.unmodifiableSet(starts),
				graph.vertices.size, logicalEdgeCount(graph), paths.size
			)
		)
		return QuerySummary(paths, witnesses)
	}

	private fun session(calls: List<String>, fields: List<String>, paired: List<String>): DeltaGll<Int, TerminalInputLabel> {
		// Deletions can only disable existing productions. A new physical
		// mate may instead enable a production without changing the alphabet.
		val cached = parser
		if (cached != null && callIds.containsAll(calls) && fieldIds.containsAll(fields) && pairedIds.containsAll(paired)) {
			return cached
		}
		val format = DefaultTerminalFormat
		val grammar = when {
			alpha -> dyckAlphaGrammarKParity(format, calls, fields, 1, boundary, paired)
			boundary == CallBoundary.BALANCED -> dyckBetaGrammarKParity(format, calls, fields, 1)
			// Omitted boundary calls may have either parity.
			else -> dyckBetaGrammar(format, calls, fields)
		}
		val next = DeltaGll<Int, TerminalInputLabel>(grammar.rsm)
		callIds = calls.toHashSet()
		fieldIds = fields.toHashSet()
		pairedIds = if (paired === calls) callIds else paired.toHashSet()
		parser = next
		return next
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

/** Synthetic alphabet mates cannot provide the two real edges of a matched call. */
internal fun pairedCalls(graph: QueryGraph, calls: List<String>): List<String> {
	if (graph.javaClass != InputGraph::class.java || calls.isEmpty()) return calls
	val physical = HashSet<String>()
	for (edges in graph.edges.values) {
		for (edge in edges) physical.add(edge.label.toString())
	}
	return calls.filter { id -> "op--$id" in physical && "cp--$id" in physical }
}
