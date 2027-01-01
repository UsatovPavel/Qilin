package org.ucfs.parser

import org.ucfs.input.ILabel
import org.ucfs.input.InputGraph
import org.ucfs.parser.context.Context
import org.ucfs.rsm.RsmEdge
import org.ucfs.rsm.RsmState
import org.ucfs.rsm.symbol.ITerminal
import org.ucfs.rsm.symbol.Nonterminal
import org.ucfs.rsm.symbol.Symbol
import org.ucfs.sppf.node.InputRange
import org.ucfs.sppf.node.LeafSppfNode
import org.ucfs.sppf.node.Range
import org.ucfs.sppf.node.RangeSppfNode
import org.ucfs.sppf.node.RsmRange
import java.util.ArrayDeque
import java.util.IdentityHashMap

/** Evaluates GLL reachability using call continuations and endpoint pairs. */
internal class CompactReachabilityParser<V, L : ILabel>(private val context: Context<V, L>) {
    private companion object { const val MIN_GUARDS = 64 }

    private class Call<V>(val start: RsmState, val origin: V) {
        val callers = HashSet<Continuation<V>>()
        val ends = HashSet<V>()
        var early: GuardedReturns<V>? = null
    }

    private data class Continuation<V>(val caller: Call<V>, val returnState: RsmState)
    private data class Descriptor<V>(val position: V, val call: Call<V>, val state: RsmState)

    private class GuardedReturns<V>(val members: Set<Continuation<V>>) {
        val byTerminal = HashMap<Symbol, MutableList<Continuation<V>>>()

        init {
            for (member in members) {
                val symbols = member.returnState.terminalEdgesStorage.mapTo(HashSet()) { it.symbol }
                for (symbol in symbols) byTerminal.getOrPut(symbol) { ArrayList() }.add(member)
            }
        }
    }

    private val input = context.input
    private val calls = HashMap<RsmState, MutableMap<V, Call<V>>>()
    private val scheduled = HashSet<Descriptor<V>>()
    private var distinctStates = true
    private val returnIds = IdentityHashMap<RsmState, Int>()
    private var profiles: ReturnProfiles<V>? = null
    private val finalPositions = if (supportsFinalPositionGrouping(context.fictiveStartState)) {
        ScheduledPositions<Call<V>, V>()
    } else null
    private val queue = ArrayDeque<Descriptor<V>>()
    private val results = HashSet<Pair<V, V>>()
    private val terminalTransitions = IdentityHashMap<RsmState, Map<Symbol, RsmEdge>>()
    private val returnLookahead = IdentityHashMap<RsmState, MutableMap<V, Boolean>>()

    fun parse(): Set<RangeSppfNode<V>> {
        for (start in input.getInputStartVertices()) call(context.fictiveStartState, start)
        if (distinctStates && finalPositions != null && input.javaClass == InputGraph::class.java) {
            profiles = ReturnProfiles.build(input, returnIds)
            indexGuardedReturns()
        }
        while (queue.isNotEmpty()) {
            val descriptor = queue.removeLast()
            if (descriptor.state.isFinal) complete(descriptor)
            followEdges(descriptor)
        }
        return ReachableRanges(results, RsmRange(context.fictiveStartState, context.fictiveFinalState))
    }

    private fun enqueue(position: V, call: Call<V>, state: RsmState) {
        val descriptor = Descriptor(position, call, state)
        val added = if (finalPositions != null && isFinalWithoutTransitions(state)) {
            finalPositions.add(call, state, position)
        } else scheduled.add(descriptor)
        if (added) queue.addLast(descriptor)
    }

    private fun isFinalWithoutTransitions(state: RsmState): Boolean =
        state.isFinal && state.terminalEdgesStorage.isEmpty() && state.nonterminalEdgesStorage.isEmpty()

    private fun supportsFinalPositionGrouping(start: RsmState): Boolean {
        val visited = IdentityHashMap<RsmState, Boolean>()
        val unique = HashSet<RsmState>()
        val finalStateGroups = HashMap<RsmState, Boolean>()
        val pending = ArrayDeque<RsmState>()
        pending.addLast(start)
        while (pending.isNotEmpty()) {
            val state = pending.removeLast()
            if (visited.put(state, true) != null) continue
            if (!unique.add(state)) distinctStates = false
            // Equal states share a descriptor key, even if they have different outgoing edges.
            if (state.isFinal) {
                val group = isFinalWithoutTransitions(state)
                val previous = finalStateGroups.putIfAbsent(state, group)
                if (previous != null && previous != group) return false
            }
            for (edge in state.terminalEdgesStorage) pending.addLast(edge.destinationState)
            for (edge in state.nonterminalEdgesStorage) {
                val nonterminal = edge.symbol as? Nonterminal ?: return false
                val entry = try {
                    nonterminal.startState
                } catch (_: UninitializedPropertyAccessException) {
                    // Leave unused incomplete rules to the original lazy traversal.
                    return false
                }
                val after = edge.destinationState
                if (!after.isFinal && after.nonterminalEdgesStorage.isEmpty() && after.terminalEdgesStorage.isNotEmpty()) {
                    returnIds.putIfAbsent(after, returnIds.size)
                }
                pending.addLast(entry)
                pending.addLast(edge.destinationState)
            }
        }
        return true
    }

    // With S -> P and P -> terminal P guard, each matching first edge at a start
    // unconditionally creates this continuation. Register only those proven calls.
    private fun indexGuardedReturns() {
        val first = context.fictiveStartState.nonterminalEdgesStorage.singleOrNull() ?: return
        val root = (first.symbol as Nonterminal).startState
        if (root.terminalEdgesStorage.size < MIN_GUARDS) return
        val guards = HashMap<Symbol, RsmState>()
        for (edge in root.terminalEdgesStorage) {
            if (matchTerminal(root, edge.symbol as ITerminal) !== edge) continue
            val nested = edge.destinationState.nonterminalEdgesStorage.singleOrNull() ?: continue
            if ((nested.symbol as Nonterminal).startState !== root) continue
            val state = nested.destinationState
            if (!state.isFinal && state.nonterminalEdgesStorage.isEmpty() && state.terminalEdgesStorage.isNotEmpty()) {
                guards[edge.symbol] = state
            }
        }
        if (guards.size < MIN_GUARDS) return

        val starts = input.getInputStartVertices()
        val groups = HashMap<V, MutableList<Pair<V, RsmState>>>()
        for (origin in starts) for (edge in input.getEdges(origin)) {
            val guard = guards[edge.label.terminal ?: continue] ?: continue
            if (edge.targetVertex in starts) groups.getOrPut(edge.targetVertex) { ArrayList() }.add(origin to guard)
        }
        for ((target, group) in groups) {
            if (group.size < MIN_GUARDS || group.mapTo(HashSet()) { it.second }.size < MIN_GUARDS) continue
            val members = group.mapTo(HashSet()) { (origin, state) -> Continuation(call(root, origin), state) }
            call(root, target).early = GuardedReturns(members)
        }
    }

    private fun deliver(index: GuardedReturns<V>, end: V) {
        var matches: List<Continuation<V>>? = null
        for (edge in input.getEdges(end)) {
            val row = index.byTerminal[edge.label.terminal ?: continue] ?: continue
            // Multiple matching labels or non-loop edges need the ordinary existential check.
            if (matches != null || edge.targetVertex != end) {
                for ((caller, state) in index.members) resume(end, caller, state)
                return
            }
            matches = row
        }
        if (matches != null) for ((caller, state) in matches) enqueue(end, caller, state)
    }

    private fun call(start: RsmState, origin: V): Call<V> {
        val byOrigin = calls.getOrPut(start) { HashMap() }
        return byOrigin.getOrPut(origin) {
            Call(start, origin).also { enqueue(origin, it, start) }
        }
    }

    private fun complete(descriptor: Descriptor<V>) {
        val end = descriptor.position
        val call = descriptor.call
        if (call.start == context.fictiveStartState && descriptor.state == context.fictiveFinalState &&
            call.origin in input.getInputStartVertices()
        ) {
            results.add(call.origin to end)
        }
        if (call.ends.add(end)) {
            call.early?.let { deliver(it, end) }
            for ((caller, returnState) in call.callers) resume(end, caller, returnState)
        }
    }

    private fun resume(end: V, caller: Call<V>, returnState: RsmState) {
        if (canContinue(returnState, end)) enqueue(end, caller, returnState)
    }

    private fun canContinue(state: RsmState, position: V): Boolean {
        if (state.isFinal || state.nonterminalEdgesStorage.isNotEmpty()) return true
        if (state.terminalEdgesStorage.isEmpty()) return false

        profiles?.allows(state, position)?.let { return it }
        return returnLookahead.getOrPut(state) { HashMap() }.getOrPut(position) {
            input.getEdges(position).any { matchTerminal(state, it.label.terminal) != null } ||
                context.indexedTerminalEdges?.hasMatch(position, state) == true
        }
    }

    private fun matchTerminal(state: RsmState, terminal: ITerminal?): RsmEdge? {
        if (terminal == null) return null
        val transitions = terminalTransitions.getOrPut(state) {
            val index = HashMap<Symbol, RsmEdge>(state.terminalEdgesStorage.size * 2)
            for (edge in state.terminalEdgesStorage) index.putIfAbsent(edge.symbol, edge)
            index
        }
        return transitions[terminal]
    }

    private fun followEdges(descriptor: Descriptor<V>) {
        if (descriptor.state.terminalEdgesStorage.isNotEmpty()) {
            val physical = input.getEdges(descriptor.position)
            context.indexedTerminalEdges?.forEachAdditional(
                descriptor.position, descriptor.state, physical
            ) { edge, transition, _ ->
                enqueue(edge.targetVertex, descriptor.call, transition.destinationState)
            }
            for (inputEdge in physical) {
                val transition = matchTerminal(descriptor.state, inputEdge.label.terminal)
                if (transition != null) {
                    enqueue(inputEdge.targetVertex, descriptor.call, transition.destinationState)
                }
            }
        }
        for (edge in descriptor.state.nonterminalEdgesStorage) {
            val callee = call((edge.symbol as Nonterminal).startState, descriptor.position)
            val continuation = Continuation(descriptor.call, edge.destinationState)
            // The index already handled prior ends and will handle future ends.
            if (callee.early?.members?.contains(continuation) == true) continue
            if (callee.callers.add(continuation)) {
                for (end in callee.ends) resume(end, continuation.caller, continuation.returnState)
            }
        }
    }

    private class ReachableRanges<V>(
        private val pairs: Set<Pair<V, V>>,
        private val rsmRange: RsmRange
    ) : AbstractSet<RangeSppfNode<V>>() {
        override val size: Int get() = pairs.size

        override fun iterator(): Iterator<RangeSppfNode<V>> {
            val pairsIterator = pairs.iterator()
            return object : Iterator<RangeSppfNode<V>> {
                override fun hasNext(): Boolean = pairsIterator.hasNext()

                override fun next(): RangeSppfNode<V> {
                    val (from, to) = pairsIterator.next()
                    return LeafSppfNode(InputRange(from, to), rsmRange, Range)
                }
            }
        }

        override fun contains(element: RangeSppfNode<V>): Boolean {
            if (element !is LeafSppfNode || element.type != Range || element.rsmRange != rsmRange) return false
            val range = element.inputRange ?: return false
            return (range.from to range.to) in pairs
        }
    }
}
