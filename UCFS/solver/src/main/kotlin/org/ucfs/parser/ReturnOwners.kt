package org.ucfs.parser

import org.ucfs.input.ILabel
import org.ucfs.input.InputGraph
import org.ucfs.rsm.RsmState
import org.ucfs.rsm.symbol.ITerminal
import org.ucfs.rsm.symbol.Nonterminal
import java.util.Collections
import java.util.IdentityHashMap

/** Certify a closed family of rules D -> epsilon | t D | a D b D.
 * The entries may differ (e.g. to track parity). A terminal can have
 * several roles. No assumption about its name or the source language. */
private class BalancedRules {
    val entries = Collections.newSetFromMap(IdentityHashMap<RsmState, Boolean>())
    val destinations = Collections.newSetFromMap(IdentityHashMap<RsmState, Boolean>())
    val neutral = HashSet<ITerminal>()
    val opens = HashMap<ITerminal, MutableSet<ITerminal>>()

    private fun RsmState.sink() = isFinal && terminalEdgesStorage.isEmpty() && nonterminalEdgesStorage.isEmpty()
    private fun RsmState.callsOnly() = !isFinal && terminalEdgesStorage.isEmpty() && nonterminalEdgesStorage.isNotEmpty()

    fun recognize(first: RsmState): Boolean {
        val todo = ArrayDeque<RsmState>()
        todo.add(first)
        while (todo.isNotEmpty()) {
            val entry = todo.removeFirst()
            if (!entries.add(entry)) continue
            if (entry.nonterminalEdgesStorage.isNotEmpty()) return false
            for (edge in entry.terminalEdgesStorage) {
                val a = edge.symbol as ITerminal
                val next = edge.destinationState
                if (!next.callsOnly()) return false
                for (call in next.nonterminalEdgesStorage) {
                    todo.add((call.symbol as Nonterminal).startState)
                    val after = call.destinationState
                    if (after.sink()) {
                        neutral.add(a)
                        continue
                    }
                    if (after.isFinal || after.nonterminalEdgesStorage.isNotEmpty()) return false
                    val close = after.terminalEdgesStorage.singleOrNull() ?: return false
                    destinations.add(after)
                    val tail = close.destinationState
                    if (!tail.callsOnly()) return false
                    for (suffix in tail.nonterminalEdgesStorage) {
                        if (!suffix.destinationState.sink()) return false
                        todo.add((suffix.symbol as Nonterminal).startState)
                    }
                    opens.getOrPut(a) { HashSet() }.add(close.symbol as ITerminal)
                }
            }
        }
        return opens.isNotEmpty()
    }
}

/** Per physical input snapshot. Each balanced derivation projects to a path
 * of neutral steps and shortcuts from the source of a to the target of b.
 * A path from an opening's target to a closing's source is contained in the
 * intersection of the two searches and hence in a single weak component. */
internal class ReturnOwners<V, L : ILabel>(private val graph: InputGraph<V, L>, private val id: (V) -> Int) {
    companion object {
        const val ALL = -2
        const val NONE = -1
    }

    private class Node {
        val out = ArrayList<Node>()
        val back = ArrayList<Node>()
        var entry = false
        var forward = false
        var backward = false
        var component: MutableMap<ITerminal, Int>? = null
        fun connect(other: Node) {
            out.add(other)
            other.back.add(this)
        }
    }

    private val byEntry = HashMap<V, Map<ITerminal, Int>>()
    private val checked = IdentityHashMap<RsmState, Boolean>()
    private var balanced: BalancedRules? = null

    fun only(entry: RsmState, dest: RsmState, p: V): Int {
        if (dest.isFinal || dest.nonterminalEdgesStorage.isNotEmpty()) return ALL
        val close = dest.terminalEdgesStorage.singleOrNull()?.symbol as? ITerminal ?: return ALL
        if (balanced == null && entry !in checked) {
            val rules = BalancedRules()
            if (rules.recognize(entry)) {
                build(rules)
                for (e in rules.entries) checked[e] = true
                balanced = rules
            } else checked[entry] = false
        }
        if (checked[entry] != true) return ALL
        val group = byEntry[p] ?: return ALL
        // The destination may be outside the certified family.
        if (balanced?.destinations?.contains(dest) != true) return ALL
        return group[close] ?: NONE
    }

    private val closers = HashSet<ITerminal>()

    private fun build(rules: BalancedRules) {
        // One auxiliary node per close avoids enumerating the cross product.
        val hubs = HashMap<ITerminal, Node>()
        for (ends in rules.opens.values) for (end in ends) hubs.getOrPut(end) { Node() }
        closers.addAll(hubs.keys)
        val nodes = HashMap<V, Node>()
        fun node(v: V) = nodes.getOrPut(v) { Node() }
        val todo = ArrayDeque<Node>()
        for ((u, edges) in graph.edges) for (edge in edges) {
            val t = edge.label.terminal ?: continue
            val v = edge.targetVertex
            if (t in rules.neutral) node(u).connect(node(v))
            rules.opens[t]?.let { ends ->
                node(v).entry = true
                for (end in ends) node(u).connect(hubs.getValue(end))
            }
            hubs[t]?.let { hub ->
                hub.connect(node(v))
                val q = node(u)
                if (!q.backward) { q.backward = true; todo.add(q) }
            }
        }
        while (todo.isNotEmpty()) {
            for (n in todo.removeFirst().back) if (!n.backward) { n.backward = true; todo.add(n) }
        }
        for (n in nodes.values) if (n.entry && n.backward) { n.forward = true; todo.add(n) }
        while (todo.isNotEmpty()) {
            for (n in todo.removeFirst().out) if (n.backward && !n.forward) { n.forward = true; todo.add(n) }
        }
        for (start in nodes.values) {
            if (!start.forward || start.component != null) continue
            val group = HashMap<ITerminal, Int>()
            fun include(n: Node) {
                if (n.forward && n.component == null) { n.component = group; todo.add(n) }
            }
            include(start)
            while (todo.isNotEmpty()) {
                val current = todo.removeFirst()
                current.out.forEach(::include)
                current.back.forEach(::include)
            }
        }
        for ((v, n) in nodes) if (n.entry) byEntry[v] = n.component.orEmpty()
        for ((q, edges) in graph.edges) {
            val group = nodes[q]?.component ?: continue
            for (edge in edges) {
                val t = edge.label.terminal ?: continue
                if (t !in closers) continue
                val old = group[t]
                group[t] = if (old == null || old == id(q)) id(q) else ALL
            }
        }
    }
}
