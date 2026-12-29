package org.cfl_idr_with_gll

import org.cfl_idr_with_gll.terminal.DefaultTerminalFormat
import org.ucfs.input.InputGraph
import org.ucfs.input.TerminalInputLabel

/**
 * Necessary first step of D1 in single-bit partial alpha. The ordinary alphabet
 * includes synthetic mates, so collect return names from physical edges instead.
 * When there are no call sites D may consume reset. Skip the filter in that case.
 */
internal class OddRows {
    private val returns = HashSet<String>()
    private var hasCalls = false
    private var supported = true

    fun record(label: String) {
        when {
            label.startsWith("cp--") -> {
                hasCalls = true
                returns.add(label)
            }
            label.startsWith("op--") -> { hasCalls = true }
            label == "reset" || label == "normal" -> { return }
            label.startsWith("ob--") || label.startsWith("cb--") -> { return }
            else -> { supported = false }
        }
    }

    private fun possibleFirst(label: String): Boolean = when {
        label.startsWith("op--") -> DefaultTerminalFormat.matchingLabel(label) in returns
        label.startsWith("cp--") || label == "reset" -> false
        else -> true
    }

    // Always use the current adjacency after folding and moving assignments.
    fun possible(graph: InputGraph<Int, TerminalInputLabel>, singleOnly: Boolean = false): Set<Int>? {
        if (!supported || !hasCalls || graph.javaClass != InputGraph::class.java) return null
        val result = HashSet<Int>()
        for ((from, edges) in graph.edges) {
            if ((singleOnly && edges.size > 1) || edges.any { possibleFirst(it.label.toString()) }) {
                result.add(from)
            }
        }
        return result
    }
}
