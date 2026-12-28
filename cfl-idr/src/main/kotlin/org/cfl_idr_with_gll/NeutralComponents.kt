package org.cfl_idr_with_gll

import org.ucfs.input.InputGraph
import org.ucfs.input.TerminalInputLabel
import org.ucfs.rsm.symbol.Term

/**
 * Partial beta ignores calls. In alpha, calls are never neutral.
 * Between two vertices in a neutral SCC we can therefore insert a path
 * in either direction when lifting an edge or expanding an accepted end.
 * Recompute the partition after every change, including deletions.
 */
internal fun neutralComponents(
    graph: InputGraph<Int, TerminalInputLabel>,
    starts: Set<Int>,
    copies: Map<Int, Int>,
    incoming: Set<Int>,
    callsNeutral: Boolean
): Map<Int, Int> {
    val index = HashMap<Int, Int>()
    for (v in graph.vertices) if (v !in starts && v !in copies) index[v] = index.size
    val ids = IntArray(index.size)
    for ((v, i) in index) ids[i] = v
    // Partial beta needs one layer. Alpha needs a layer per field parity.
    val layers = if (callsNeutral) 1 else 2
    val scc = Components(layers * index.size, layers * graph.edges.values.sumOf { it.size })
    for ((v, edges) in graph.edges) {
        val u = index[copies[v] ?: v] ?: continue
        for (edge in edges) {
            val w = edge.targetVertex
            if (w in incoming) continue
            val to = index[w] ?: continue
            if (callsNeutral) {
                if (u != to && NeutralCopies.neutral(edge.label.terminal, true)) scc.edge(u, to)
            } else {
                val name = (edge.label.terminal as? Term<*>)?.value as? String
                val flip = when {
                    name == "normal" -> 0
                    name?.startsWith("ob--") == true || name?.startsWith("cb--") == true -> 1
                    else -> null
                }
                if (flip != null) {
                    scc.edge(2 * u, 2 * to + flip)
                    scc.edge(2 * u + 1, 2 * to + (1 - flip))
                }
            }
        }
    }
    val result = HashMap<Int, Int>()
    val component = scc.partition()
    val minimum = IntArray(component.size) { Int.MAX_VALUE }
    for (i in ids.indices) {
        val c = component[layers * i]
        minimum[c] = minOf(minimum[c], ids[i])
    }
    for (i in ids.indices) {
        val root = minimum[component[layers * i]]
        if (ids[i] != root) result[ids[i]] = root
    }
    return result
}

// Iterative Kosaraju on dense local IDs. Both traversals can be as deep as
// the input graph. Original vertex IDs may be negative or widely separated.
private class Components(private val n: Int, capacity: Int) {
    private val head = IntArray(n) { -1 }
    private val back = IntArray(n) { -1 }
    private val next = IntArray(capacity)
    private val prev = IntArray(capacity)
    private val source = IntArray(capacity)
    private val target = IntArray(capacity)
    private var size = 0

    fun edge(u: Int, v: Int) {
        source[size] = u
        target[size] = v
        next[size] = head[u]
        prev[size] = back[v]
        head[u] = size
        back[v] = size++
    }

    fun partition(): IntArray {
        val stack = IntArray(n)
        val seen = BooleanArray(n)
        val order = IntArray(n)
        var finished = 0
        for (root in 0 until n) {
            if (seen[root]) continue
            var top = 0
            stack[0] = root
            seen[root] = true
            while (top >= 0) {
                val u = stack[top]
                val e = head[u]
                if (e < 0) {
                    order[finished++] = u
                    top--
                } else {
                    head[u] = next[e]
                    val v = target[e]
                    if (!seen[v]) {
                        seen[v] = true
                        stack[++top] = v
                    }
                }
            }
        }
        val component = IntArray(n) { -1 }
        for (i in order.indices.reversed()) {
            val root = order[i]
            if (component[root] >= 0) continue
            var top = 0
            stack[0] = root
            component[root] = root
            while (top >= 0) {
                var e = back[stack[top--]]
                while (e >= 0) {
                    val v = source[e]
                    if (component[v] < 0) {
                        component[v] = root
                        stack[++top] = v
                    }
                    e = prev[e]
                }
            }
        }
        return component
    }
}
