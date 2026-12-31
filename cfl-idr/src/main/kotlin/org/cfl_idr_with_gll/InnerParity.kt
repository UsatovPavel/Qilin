package org.cfl_idr_with_gll

import org.ucfs.input.InputGraph
import org.ucfs.input.TerminalInputLabel
import org.ucfs.rsm.symbol.Term

private const val BOTH = 3
private const val WORK_PER_SIGN = 16

// Real vertices are Ints. A String is a private intermediate vertex for a call ID.
private data class Step(val vertex: Any, val bit: Int)
private typealias Steps = HashMap<Any, MutableList<Step>>

private class Interval {
    val starts = HashSet<Int>()
    val ends = HashSet<Int>()
}

private fun Steps.possible(starts: Set<Int>, ends: Set<Int>, budget: Long): Int? {
    val pending = ArrayDeque<Step>()
    val seen = HashSet<Step>()
    fun visit(step: Step) {
        if (seen.add(step)) pending.add(step)
    }
    for (v in starts) visit(Step(v, 0))
    var remaining = budget
    var mask = 0
    while (pending.isNotEmpty()) {
        val (v, bit) = pending.removeLast()
        if (v is Int && v in ends) mask = mask or (1 shl bit)
        if (mask == BOTH) return BOTH
        val next = this[v].orEmpty()
        remaining -= 1L + next.size
        if (remaining < 0) return null
        for (arc in next) visit(Step(arc.vertex, bit xor arc.bit))
    }
    return mask
}

// A balanced interior cannot cross reset or a complete field transfer.
// Replace every maximal nested call by a jump of either parity. Every
// actual interior still has a walk, even after deleting edges in later phases.
internal fun innerParity(graph: InputGraph<Int, TerminalInputLabel>, budget: Int = WORK_PER_SIGN): Map<String, Int> {
    if (graph.javaClass != InputGraph::class.java) return emptyMap()
    val jumps = masks(graph, budget, true)
    val walks = masks(graph, budget, false)
    val result = HashMap<String, Int>()
    for ((id, mask) in jumps) {
        val possible = mask and (walks[id] ?: BOTH)
        if (possible == 1 || possible == 2) result[id] = possible - 1
    }
    return result
}

private fun masks(graph: InputGraph<Int, TerminalInputLabel>, budget: Int, jumps: Boolean): Map<String, Int> {
    val calls = HashMap<String, Interval>()
    val forward = Steps()
    val backward = Steps()
    fun arc(u: Any, v: Any, bit: Int) {
        forward.getOrPut(u) { ArrayList() }.add(Step(v, bit))
        backward.getOrPut(v) { ArrayList() }.add(Step(u, bit))
    }
    for ((u, edges) in graph.edges) for (edge in edges) {
        val v = edge.targetVertex
        val label = (edge.label.terminal as? Term<*>)?.value as? String ?: return emptyMap()
        when {
            label == "normal" -> { arc(u, v, 0) }
            label.startsWith("ob--") || label.startsWith("cb--") -> { arc(u, v, 1) }
            label.startsWith("op--") -> {
                val id = label.substringAfter("--")
                calls.getOrPut(id) { Interval() }.starts.add(v)
                if (jumps) arc(u, id, 0) else arc(u, v, 0)
            }
            label.startsWith("cp--") -> {
                val id = label.substringAfter("--")
                calls.getOrPut(id) { Interval() }.ends.add(u)
                if (jumps) {
                    arc(id, v, 0)
                    arc(id, v, 1)
                } else {
                    arc(u, v, 0)
                }
            }
            label == "reset" || label == "put" || label == "take" || label == "pass" -> { Unit }
            else -> { return emptyMap() }
        }
    }
    val result = HashMap<String, Int>()
    for ((id, range) in calls) {
        val starts = range.starts
        val ends = range.ends
        if (starts.isEmpty() || ends.isEmpty()) continue
        val cap = budget.toLong() * (starts.size + ends.size)
        val mask = forward.possible(starts, ends, cap) ?: backward.possible(ends, starts, cap)
        result[id] = mask ?: BOTH
    }
    return result
}
