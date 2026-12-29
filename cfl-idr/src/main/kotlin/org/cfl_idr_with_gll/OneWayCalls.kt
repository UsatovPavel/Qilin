package org.cfl_idr_with_gll

import org.ucfs.input.InputGraph
import org.ucfs.input.TerminalInputLabel
import org.ucfs.rsm.symbol.ITerminal
import org.ucfs.rsm.symbol.Term

/**
 * In a PARTIAL alpha segment, a return before every call and a call after
 * every return are free. Mark potential partners on the original graph,
 * including adjacent brackets and paths through fields. Only reset cuts a
 * segment. Recompute the marks for each new refinement input.
 */
internal class OneWayCalls private constructor(
    private val afterCall: Set<Int>,
    private val beforeReturn: Set<Int>
) {
    fun free(from: Int, label: ITerminal, to: Int): Boolean {
        val text = (label as? Term<*>)?.value as? String ?: return false
        return when {
            text.startsWith("op--") -> to !in beforeReturn
            text.startsWith("cp--") -> from !in afterCall
            else -> false
        }
    }

    companion object {
        fun find(input: InputGraph<Int, TerminalInputLabel>): OneWayCalls? {
            val reverse = HashMap<Int, MutableList<Int>>()
            val calls = HashSet<Int>()
            val returns = HashSet<Int>()
            for ((from, edges) in input.edges) for (edge in edges) {
                val to = edge.targetVertex
                val text = (edge.label.terminal as? Term<*>)?.value as? String ?: return null
                when {
                    text == "reset" -> continue
                    text.startsWith("op--") -> calls.add(to)
                    text.startsWith("cp--") -> returns.add(from)
                    text == "normal" || text.startsWith("ob--") || text.startsWith("cb--") -> Unit
                    else -> return null
                }
                reverse.getOrPut(to) { ArrayList() }.add(from)
            }
            val reset = Term("reset")
            val forward = ArrayDeque(calls)
            while (forward.isNotEmpty()) {
                for (edge in input.edges[forward.removeFirst()].orEmpty()) {
                    if (edge.label.terminal != reset && calls.add(edge.targetVertex)) {
                        forward.addLast(edge.targetVertex)
                    }
                }
            }
            val backward = ArrayDeque(returns)
            while (backward.isNotEmpty()) {
                for (from in reverse[backward.removeFirst()].orEmpty()) {
                    if (returns.add(from)) backward.addLast(from)
                }
            }
            return OneWayCalls(calls, returns)
        }
    }
}
