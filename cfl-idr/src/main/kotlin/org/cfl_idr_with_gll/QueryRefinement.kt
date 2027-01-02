package org.cfl_idr_with_gll

import org.cfl_idr_with_gll.grammar.PartialLabels
import org.cfl_idr_with_gll.grammar.dyckAlphaGrammarKParity
import org.cfl_idr_with_gll.grammar.dyckBetaGrammar
import org.cfl_idr_with_gll.grammar.dyckBetaGrammarKParity
import org.cfl_idr_with_gll.grammar.isTransfer
import org.cfl_idr_with_gll.graph.parseDyckComponent
import org.cfl_idr_with_gll.models.Path
import org.cfl_idr_with_gll.refinement.NeutralCopies
import org.cfl_idr_with_gll.refinement.OuterPlan
import org.cfl_idr_with_gll.refinement.QueryAnswers
import org.cfl_idr_with_gll.refinement.QueryPaths
import org.cfl_idr_with_gll.refinement.fields.FieldBounds
import org.cfl_idr_with_gll.refinement.fields.fieldPrefixes
import org.cfl_idr_with_gll.refinement.fields.firstFields
import org.cfl_idr_with_gll.refinement.fields.firstParentBeta
import org.cfl_idr_with_gll.refinement.fields.lostOnlyFieldLeaf
import org.cfl_idr_with_gll.refinement.fields.prepareFields
import org.cfl_idr_with_gll.refinement.outerCore
import org.cfl_idr_with_gll.refinement.witnessGraph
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

private class PartialParser(val session: DeltaGll.AllEnds<Int, TerminalInputLabel>) :
	QueryParser by QueryParser(session::parse)

/**
 * A deferred alpha has complete witnesses immediately. Its exact rows can be
 * read through beta, until the next alpha on this session. Materialized rows
 * are independent of later parses.
 */
internal class QuerySummary(
	val graph: QueryGraph,
	val hasPaths: Boolean,
	private val result: Lazy<QueryPaths>
) {
	constructor(paths: QueryPaths, graph: QueryGraph) : this(graph, paths.isNotEmpty(), lazyOf(paths))
	val paths: QueryPaths get() = result.value
	val pending: Boolean get() = !result.isInitialized()
}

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
 * and parity survive reset. A "pass" or consecutive "put" and "take" instead
 * separates two independently valid paths. Packed transfers require a private
 * vertex per Cartesian product, outside both query sets, with no other edges.
 */
@JvmOverloads
fun getQueryMRWithPartialCalls(
	graph: InputGraph<Int, TerminalInputLabel>,
	sources: Set<Int>,
	targets: Set<Int>,
	onPhase: Consumer<QueryPhaseStats>? = null
): Set<Path<Int>> {
	val prepared = fieldPrefixes(graph, sources)
	val active = sources.isNotEmpty() && targets.isNotEmpty()
	if (onPhase == null && active &&
		prepared.vertices.containsAll(sources) && prepared.vertices.containsAll(targets)
	) {
		val core = outerCore(prepared, sources)
		if (core != null && core.size < prepared.vertices.size) {
			return OuterPlan(prepared, core).solve(sources, targets)
		}
	}
	return refineQueries(prepared, sources, targets, onPhase, CallBoundary.PARTIAL)
}

private fun defaultParser(graph: QueryGraph): (QueryPhase, QueryGraph) -> QuerySummary =
	if (graph.javaClass == InputGraph::class.java) QueryPhase::round else QueryPhase::parse

private typealias Finish = (QueryGraph, QueryPaths, QueryPaths) -> Set<Path<Int>>

internal fun refineInterior(graph: QueryGraph, sources: Set<Int>, finish: Finish): Set<Path<Int>> =
	runPhases(
		graph, sources, graph.vertices, null,
		CallBoundary.PARTIAL, defaultParser(graph), finish
	)

internal fun refineQueries(
	graph: QueryGraph,
	sources: Set<Int>,
	targets: Set<Int>,
	onPhase: Consumer<QueryPhaseStats>?,
	boundary: CallBoundary,
	parse: (QueryPhase, QueryGraph) -> QuerySummary = defaultParser(graph)
): Set<Path<Int>> = runPhases(graph, sources, targets, onPhase, boundary, parse, null)

private fun runPhases(
	graph: QueryGraph,
	sources: Set<Int>,
	targets: Set<Int>,
	onPhase: Consumer<QueryPhaseStats>?,
	boundary: CallBoundary,
	parse: (QueryPhase, QueryGraph) -> QuerySummary,
	finish: Finish?
): Set<Path<Int>> {
	fun noPaths(): Set<Path<Int>> {
		if (finish == null) return emptySet()
		val empty = QueryPaths.Builder().build()
		return finish(InputGraph(), empty, empty)
	}
	require(graph.vertices.containsAll(sources)) { "query source not in graph" }
	require(graph.vertices.containsAll(targets)) { "query target not in graph" }
	if (sources.isEmpty() || targets.isEmpty()) return emptySet()
	val calls = QueryPhase(sources, targets, true, boundary, onPhase)
	val fields = QueryPhase(sources, targets, false, boundary, onPhase)
	val stable = graph.javaClass == InputGraph::class.java && boundary == CallBoundary.PARTIAL
	var savedBeta: QueryPaths? = null
	var current = if (finish == null) graph else fields.prepareInterior(graph)
	while (true) {
		val before = logicalEdgeCount(current)
		val alpha = parse(calls, current)
		if (!alpha.hasPaths) return noPaths()
		// Compare raw phase inputs, before mate filtering. On a physical
		// graph every returned edge is an input edge, duplicates removed.
		val middle = if (stable) logicalEdgeCount(alpha.graph) else -1L
		// The preceding beta retained every edge of every successful path.
		// If alpha kept its entire support, beta cannot lose or gain a path.
		// The first alpha has no preceding beta to reuse.
		if (stable && middle == before) {
			if (finish != null && savedBeta != null) return finish(alpha.graph, alpha.paths, savedBeta)
			fields.confirm(alpha, middle)?.let { return it }
		}
		savedBeta = null
		val beta = parse(fields, alpha.graph)
		if (beta.paths.isEmpty()) return noPaths()
		val after = logicalEdgeCount(beta.graph)
		check(after <= before) { "query refinement introduced edges" }
		if (after == before) return finish?.invoke(beta.graph, alpha.paths, beta.paths) ?: alpha.paths.commonPaths(beta.paths)
		if (after == middle) {
			onPhase?.accept(stableStats("alpha", beta.graph, sources, after, alpha.paths.size))
			onPhase?.accept(stableStats("beta", beta.graph, sources, after, beta.paths.size))
			return finish?.invoke(beta.graph, alpha.paths, beta.paths) ?: alpha.paths.commonPaths(beta.paths)
		}
		if (finish != null && stable && lostOnlyFieldLeaf(alpha, beta.graph, sources, middle - after)) {
			return finish(beta.graph, alpha.paths, beta.paths)
		}
		if (finish != null) savedBeta = beta.paths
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
	private var grouped: QueryPaths? = null
	private var bounds: FieldBounds? = null

	fun prepareInterior(graph: QueryGraph): QueryGraph {
		val (input, upper) = prepareFields(graph, sources)
		bounds = upper
		return input
	}

	fun confirm(alpha: QuerySummary, edges: Long): QueryPaths? {
		grouped?.let {
			onPhase?.accept(stableStats("beta", alpha.graph, sources, edges, it.size))
			return alpha.paths.commonPaths(it)
		}
		val saved = previous ?: return null
		onPhase?.accept(stableStats("beta", alpha.graph, sources, edges, saved.size))
		return saved.intersect(alpha.paths)
	}

	// End membership is enough to detect an empty answer only when no
	// source can also be the destination of a nontrivial path.
	fun round(input: QueryGraph): QuerySummary {
		bounds?.let { upper ->
			bounds = null
			firstParentBeta(input, sources, targets, upper)?.let { return it }
		}
		if (!alpha || onPhase != null || boundary != CallBoundary.PARTIAL) return parse(input)
		if (input.javaClass != InputGraph::class.java) return parse(input)
		if (input.edges.values.any { edges -> edges.any { it.targetVertex in sources } }) return parse(input)
		return parseInput(input, false, true)
	}

	fun parse(input: QueryGraph): QuerySummary =
		parseInput(input, !alpha && boundary == CallBoundary.PARTIAL && input.javaClass == InputGraph::class.java)

	fun parsePlain(input: QueryGraph): QuerySummary = parseInput(input, false)

	private fun parseInput(input: QueryGraph, groupFields: Boolean, union: Boolean = false): QuerySummary {
		previous = null
		grouped = null
		val (calls, fields, graph) = parseDyckComponent(input, DefaultTerminalFormat, boundary)
		val starts = sources.filterTo(HashSet()) { it in graph.vertices }
		if (starts.isEmpty() || targets.none { it in graph.vertices }) {
			return QuerySummary(QueryPaths.Builder().build(), InputGraph())
		}
		if (groupFields) {
			firstFields(graph, starts, targets)?.let {
				// Group IDs and memberships can change on each beta. Only
				// the restored original IDs are valid for confirmation.
				grouped = it.paths
				onPhase?.accept(stableStats("beta", graph, sources, logicalEdgeCount(graph), it.paths.size))
				return it
			}
		}
		starts.forEach(graph::addStartVertex)
		val active = parser ?: run {
			buildParser(calls, fields, partialLabels(graph)).also { parser = it }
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

		val answers = copies?.answers(targets) ?: QueryAnswers(targets)
		var view: DeltaGll.PairView<Int>? = null
		fun visit(emit: (Int, ITerminal, Int) -> Unit) {
			if (union && active is PartialParser) {
				view = active.session.parseUnion(parsed, answers::accept, emit)
			}
			if (view == null) active.parse(parsed, answers::add, emit)
		}
		val witnesses = witnessGraph(graph) { record ->
			val emit: (Int, org.ucfs.rsm.symbol.ITerminal, Int) -> Unit = { from, label, to ->
				record(from, label, to)
				for (other in groups[from].orEmpty()) record(other, label, to)
			}
			if (copies != null) copies.expand(answers, emit, ::visit) else visit(emit)
		}
		val remaining = view
		if (remaining != null) {
			return QuerySummary(witnesses, answers.hasTarget, lazy(LazyThreadSafetyMode.NONE) {
				answers.finish(groups, remaining)
			})
		}
		val paths = answers.finish(groups, null)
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
		return QuerySummary(paths, witnesses)
	}

	private fun partialLabels(graph: QueryGraph): PartialLabels {
		if (boundary != CallBoundary.PARTIAL) return PartialLabels()
		var reset = false
		var transfer = false
		for (edges in graph.edges.values) for (edge in edges) {
			val label = edge.label.toString()
			if (label == "reset") reset = true
			if (isTransfer(label)) transfer = true
			if (reset && transfer) return PartialLabels(reset, transfer)
		}
		return PartialLabels(reset, transfer)
	}

	private fun buildParser(calls: List<String>, fields: List<String>, labels: PartialLabels): QueryParser {
		val format = DefaultTerminalFormat
		val grammar = when {
			alpha -> dyckAlphaGrammarKParity(format, calls, fields, 1, boundary, labels)
			boundary == CallBoundary.BALANCED -> dyckBetaGrammarKParity(format, calls, fields, 1)
			// Omitted boundary calls may have either parity.
			else -> dyckBetaGrammar(format, calls, fields, labels)
		}
		if (alpha && boundary == CallBoundary.PARTIAL) {
			val session = DeltaGll.AllEnds<Int, TerminalInputLabel>(grammar.rsm)
			return PartialParser(session)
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
