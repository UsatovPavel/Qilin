package org.cfl_idr_with_gll

import org.cfl_idr_with_gll.models.SppfEdge
import org.ucfs.input.InputGraph
import org.ucfs.input.TerminalInputLabel

private typealias OriginGraph = InputGraph<Int, TerminalInputLabel>
private typealias Inputs = Map<Int, Set<Int>>

private fun neutral(label: String) = label == "normal" || label.startsWith("op--") || label.startsWith("cp--")

// A put may reach a take only across a private hub. Never mark the hub:
// the segment grammar cannot finish, or accept a normal step, in between.
private fun privateHubs(graph: OriginGraph): Set<Int>? {
    val hubs = HashSet<Int>()
    val nonWrites = HashSet<Int>()
    val readSources = HashSet<Int>()
    for ((u, edges) in graph.edges) for (edge in edges) {
        val label = edge.label.toString()
        if (label == "put") hubs.add(edge.targetVertex) else nonWrites.add(edge.targetVertex)
        if (label == "take") readSources.add(u)
    }
    if (hubs != readSources || hubs.any { it in nonWrites || it in graph.startVertices }) return null
    if (hubs.any { u -> graph.edges[u].orEmpty().any { it.label.toString() != "take" } }) return null
    return hubs
}

// Every vertex found here has an accepted prefix with an empty field stack.
// Other paths to the same vertex can still carry unmatched fields.
private fun reachable(graph: OriginGraph): Set<Int> {
    val unused = privateHubs(graph)?.toMutableSet() ?: return emptySet()
    val live = HashSet(graph.startVertices)
    val queue = ArrayDeque(live)
    fun visit(v: Int) {
        if (live.add(v)) queue.addLast(v)
    }
    while (queue.isNotEmpty()) {
        val u = queue.removeFirst()
        for (edge in graph.edges[u].orEmpty()) {
            val label = edge.label.toString()
            if (neutral(label) || label == "reset" || label == "pass") {
                visit(edge.targetVertex)
            } else if (label == "put" && unused.remove(edge.targetVertex)) {
                for (take in graph.edges.getValue(edge.targetVertex)) visit(take.targetVertex)
            }
        }
    }
    return live
}

// Keep a vertex only if every incoming edge already has its own witness.
// In particular an unreachable alternative disqualifies the whole vertex.
private fun region(graph: OriginGraph): Inputs {
    val live = reachable(graph)
    if (live.isEmpty()) return emptyMap()
    val incoming = HashMap<Int, MutableSet<Int>>()
    val excluded = HashSet<Int>()
    for ((u, edges) in graph.edges) {
        val allowed = u in live && u !in graph.startVertices
        for (edge in edges) {
            val v = edge.targetVertex
            if (v in graph.startVertices) return emptyMap()
            if (!allowed || !neutral(edge.label.toString())) {
                excluded.add(v)
                incoming.remove(v)
            } else if (v !in excluded) {
                incoming.getOrPut(v) { HashSet(2) }.add(u)
            }
        }
    }
    return incoming
}

private class Frame(val id: Int, val next: Iterator<Int>)

private fun finishOrder(parents: Inputs): List<Int> {
    val outgoing = HashMap<Int, MutableList<Int>>()
    for ((v, incoming) in parents) for (u in incoming) {
        if (u in parents) outgoing.getOrPut(u) { ArrayList(1) }.add(v)
    }
    val order = ArrayList<Int>(parents.size)
    val stack = ArrayDeque<Frame>()
    val seen = HashSet<Int>()
    fun enter(v: Int) {
        if (seen.add(v)) stack.addLast(Frame(v, outgoing[v].orEmpty().iterator()))
    }
    for (v in parents.keys) {
        enter(v)
        while (stack.isNotEmpty()) {
            val top = stack.last()
            if (top.next.hasNext()) enter(top.next.next()) else order.add(stack.removeLast().id)
        }
    }
    return order
}

// Walk reverse edges in decreasing finish order. All predecessor components
// are complete, so their last external vertices can be unioned immediately.
private fun externalInputs(parents: Inputs, budget: Long): Inputs {
    var remaining = budget
    val result = HashMap<Int, Set<Int>>()
    val stack = ArrayDeque<Int>()
    for (v in finishOrder(parents).asReversed()) {
        if (v in result) continue
        val origins = HashSet<Int>()
        result[v] = origins
        stack.addLast(v)
        while (stack.isNotEmpty()) {
            for (u in parents.getValue(stack.removeLast())) {
                val known = result[u]
                when {
                    u !in parents -> { origins.add(u) }
                    known == null -> {
                        result[u] = origins
                        stack.addLast(u)
                    }
                    known !== origins -> { origins.addAll(known) }
                }
            }
        }
        // A chain with a fresh external input at each vertex would store
        // quadratically many memberships. Count each shared SCC set once.
        remaining -= origins.size
        if (remaining < 0) return emptyMap()
    }
    return result
}

// Origins can only grow along an internal path. At any projected exit we
// can reach the original predecessor from the same external entry, using
// only neutral edges, preserving even an unmatched field on the stack.
internal fun QueryParser.neutralOrigins(): QueryParser = QueryParser { graph, pair, emit ->
    val parents = region(graph)
    // Limit stored memberships to the number of edge endpoints.
    val budget = graph.edges.values.sumOf { it.size.toLong() } * 2
    val groups = externalInputs(parents, budget).keysByValue()
    if (groups.isEmpty()) {
        parse(graph, pair, emit)
    } else {
        val rep = HashMap<Int, Int>()
        for ((key, members) in groups) for (v in members) rep[v] = key
        val reduced = OriginGraph()
        for (v in graph.vertices) if (v !in rep || rep[v] == v) reduced.addVertex(v)
        graph.startVertices.forEach(reduced::addStartVertex)
        val exits = HashMap<SppfEdge<Int>, MutableList<Int>>()
        val internalEdges = HashSet<SppfEdge<Int>>()
        for ((u, edges) in graph.edges) for (edge in edges) {
            val v = edge.targetVertex
            val label = edge.label.terminal
            val from = rep[u] ?: u
            val to = rep[v] ?: v
            val keep = when {
                v in parents -> { internalEdges.add(SppfEdge(from, label, to)) }
                u in rep -> {
                    val origins = exits.getOrPut(SppfEdge(from, label, to)) { ArrayList(1) }
                    origins.add(u)
                    origins.size == 1
                }
                else -> { true }
            }
            if (keep) reduced.addEdge(from, edge.label, to)
        }
        parse(reduced, { from, to ->
            val members = groups[to]
            if (members == null) pair(from, to) else for (v in members) pair(from, v)
        }) { from, label, to ->
            if (to !in parents) {
                if (from in groups) {
                    for (u in exits.getValue(SppfEdge(from, label, to))) emit(u, label, to)
                } else {
                    emit(from, label, to)
                }
            }
        }
        for ((u, edges) in graph.edges) for (edge in edges) {
            if (edge.targetVertex in parents) emit(u, edge.label.terminal, edge.targetVertex)
        }
    }
}

private fun Inputs.keysByValue(): Map<Int, List<Int>> {
    val groups = HashMap<Set<Int>, MutableList<Int>>()
    for ((v, origins) in this) {
        if (origins.isNotEmpty()) groups.getOrPut(origins) { ArrayList(1) }.add(v)
    }
    val result = HashMap<Int, List<Int>>()
    for (members in groups.values) if (members.size > 1) result[members.min()] = members
    return result
}
