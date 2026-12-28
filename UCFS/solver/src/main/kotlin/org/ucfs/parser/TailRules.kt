package org.ucfs.parser

import org.ucfs.rsm.RsmState
import org.ucfs.rsm.symbol.ITerminal
import org.ucfs.rsm.symbol.Nonterminal
import java.util.Collections
import java.util.IdentityHashMap

/** Find rules whose completions can only be forwarded unchanged to the root.
 * A single consumer with a real continuation disqualifies a rule and all
 * of its callees. Track rule entries by identity, not nonterminal names. */
internal fun tailRules(start: RsmState): Set<RsmState> {
    fun states() = Collections.newSetFromMap(IdentityHashMap<RsmState, Boolean>())
    fun RsmState.sink() = isFinal && terminalEdgesStorage.isEmpty() && nonterminalEdgesStorage.isEmpty()
    val wrapper = start.nonterminalEdgesStorage.singleOrNull() ?: return emptySet()
    if (start.isFinal || start.terminalEdgesStorage.isNotEmpty() || !wrapper.destinationState.sink()) return emptySet()
    val calls = IdentityHashMap<RsmState, MutableSet<RsmState>>()
    val blocked = ArrayDeque<RsmState>()
    val rules = ArrayDeque<RsmState>()
    rules.add(start)
    while (rules.isNotEmpty()) {
        val entry = rules.removeFirst()
        if (entry in calls) continue
        val children = states()
        calls[entry] = children
        val seen = states()
        val todo = ArrayDeque<RsmState>()
        todo.add(entry)
        while (todo.isNotEmpty()) {
            val state = todo.removeFirst()
            if (!seen.add(state)) continue
            for (edge in state.terminalEdgesStorage) todo.add(edge.destinationState)
            for (edge in state.nonterminalEdgesStorage) {
                val child = (edge.symbol as Nonterminal).startState
                if (children.add(child)) rules.add(child)
                if (!edge.destinationState.sink()) blocked.add(child)
                todo.add(edge.destinationState)
            }
        }
    }
    while (blocked.isNotEmpty()) calls.remove(blocked.removeFirst())?.let(blocked::addAll)
    if (start !in calls || (wrapper.symbol as Nonterminal).startState !in calls) return emptySet()
    return calls.keys
}

/** One nullable recursive rule. A non-tail return must inspect a terminal
 * immediately. Only positions that can supply one of these terminals need
 * to flow through final sinks before all other ends are enumerated. */
internal fun continuationLabels(start: RsmState): Set<ITerminal>? {
    fun RsmState.sink() = isFinal && terminalEdgesStorage.isEmpty() && nonterminalEdgesStorage.isEmpty()
    val wrapper = start.nonterminalEdgesStorage.singleOrNull() ?: return null
    if (start.isFinal || start.terminalEdgesStorage.isNotEmpty() || !wrapper.destinationState.sink()) return null
    val entry = (wrapper.symbol as Nonterminal).startState
    if (!entry.isFinal) return null
    val seen = Collections.newSetFromMap(IdentityHashMap<RsmState, Boolean>())
    val todo = ArrayDeque<RsmState>()
    val labels = HashSet<ITerminal>()
    todo.add(entry)
    while (todo.isNotEmpty()) {
        val state = todo.removeFirst()
        if (!seen.add(state)) continue
        for (edge in state.terminalEdgesStorage) todo.add(edge.destinationState)
        for (edge in state.nonterminalEdgesStorage) {
            if ((edge.symbol as Nonterminal).startState !== entry) return null
            val dest = edge.destinationState
            if (!dest.sink()) {
                if (dest.isFinal || dest.nonterminalEdgesStorage.isNotEmpty()) return null
                for (next in dest.terminalEdgesStorage) labels.add(next.symbol as ITerminal)
            }
            todo.add(dest)
        }
    }
    return labels
}
