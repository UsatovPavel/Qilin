package org.cfl_idr_with_gll

import org.ucfs.input.TerminalInputLabel
import org.ucfs.parser.DeltaGll

/** Each accepted pair is visited once. Its copy family and its start group
 * are disjoint from the other families and groups in this phase. */
internal class QueryCollector(
    private val targets: Set<Int>,
    private val groups: Map<Int, List<Int>>,
    indexed: Boolean
) {
    private val paths = if (indexed) null else QueryPaths.Builder()
    private var count = 0L

    fun record(from: Int, to: Int, requestedCopies: List<Int>) {
        val requested = to in targets
        if (paths == null) {
            val width = requestedCopies.size.toLong() + if (requested) 1 else 0
            count += width * (1L + groups[from].orEmpty().size)
        } else {
            if (requested) paths.add(from, to)
            for (end in requestedCopies) paths.add(from, end)
        }
    }

    fun finish(
        graph: QueryGraph,
        session: DeltaGll<Int, TerminalInputLabel>?,
        copies: NeutralCopies?
    ): QuerySummary {
        if (paths != null) return QuerySummary(paths.build().withEquivalentStarts(groups), graph)
        val rows = checkNotNull(session).acceptedRows().toMutableMap()
        for ((key, duplicates) in groups) {
            val row = rows[key] ?: continue
            for (source in duplicates) rows[source] = row
        }
        val index = QueryMembership(rows, copies?.roots.orEmpty())
        return QuerySummary(graph, count.coerceAtMost(Int.MAX_VALUE.toLong()).toInt(), index)
    }
}

internal class QueryMembership(
    val rows: Map<Int, DeltaGll.AcceptedRow<Int>>,
    val roots: Map<Int, Int>
)

internal class QuerySummary private constructor(
    val graph: QueryGraph,
    val size: Int,
    private val snapshot: QueryPaths?,
    private val membership: QueryMembership?
) {
    constructor(paths: QueryPaths, graph: QueryGraph) : this(graph, paths.size, paths, null)
    constructor(graph: QueryGraph, size: Int, index: QueryMembership) : this(graph, size, null, index)

    val indexed: Boolean get() = membership != null
    val paths: QueryPaths get() = checkNotNull(snapshot)

    /** Both phases of a refinement share the same target mask. */
    fun intersect(alpha: QueryPaths): QueryPaths =
        if (membership == null) alpha.commonPaths(paths) else alpha.commonPaths(membership)
}
