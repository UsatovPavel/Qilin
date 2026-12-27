package org.ucfs.parser

import org.ucfs.rsm.symbol.ITerminal
import org.ucfs.sppf.node.*
import java.util.IdentityHashMap

/**
 * Reuse a completed full GLL parse for subgraphs of its input, with fixed grammar and starts.
 * An update may remove or restore any original terminal edge. An edge outside the original
 * graph, a new start or a grammar change requires a new parse. Parallel copies of an equal
 * terminal have set semantics. A session is mutable and confined to one caller.
 *
 * The forest is an AND/OR circuit. Store both directions of its links and release the
 * parser, GSS and SPPF objects after construction. A repeated child of an intermediate
 * node can occur just once in the SPPF and still satisfies both operands.
 */
class IncrementalForest<V>(completed: Set<RangeSppfNode<V>>) {
    private class Leaf<V>(val id: Int, val span: InputRange<V>, val terminal: ITerminal)

    private val roots = completed.map { checkNotNull(it.inputRange) }
    private val leaves = ArrayList<Leaf<V>>()
    private val conjunction: BooleanArray
    private val productive: BooleanArray
    private val firstChild: IntArray
    private val children: IntArray
    private val firstParent: IntArray
    private val parents: IntArray

    init {
        val ids = IdentityHashMap<RangeSppfNode<V>, Int>()
        val nodes = ArrayList<RangeSppfNode<V>>()
        fun register(node: RangeSppfNode<V>) {
            if (ids.putIfAbsent(node, nodes.size) == null) nodes.add(node)
        }
        completed.forEach(::register)
        var links = 0
        var i = 0
        while (i < nodes.size) {
            val node = nodes[i]
            val type = node.type
            if (type is TerminalType<*>) leaves.add(Leaf(i, checkNotNull(node.inputRange), type.terminal))
            for (child in node.children) {
                register(child)
                links++
            }
            i++
        }
        conjunction = BooleanArray(nodes.size) { nodes[it] is BinarySppfNode }
        // Every node in a completed GLL forest has a finite derivation on the original input.
        productive = BooleanArray(nodes.size) { true }
        firstChild = IntArray(nodes.size + 1)
        firstParent = IntArray(nodes.size + 1)
        children = IntArray(links)
        parents = IntArray(links)
        var cursor = 0
        for (id in nodes.indices) {
            for (child in nodes[id].children) {
                val childId = ids.getValue(child)
                children[cursor++] = childId
                firstParent[childId + 1]++
            }
            firstChild[id + 1] = cursor
        }
        for (id in nodes.indices) firstParent[id + 1] += firstParent[id]
        val next = firstParent.copyOf()
        for (id in nodes.indices) {
            for (j in firstChild[id] until firstChild[id + 1]) parents[next[children[j]]++] = id
        }
    }

    private fun supported(id: Int): Boolean {
        val all = conjunction[id]
        for (j in firstChild[id] until firstChild[id + 1]) {
            if (productive[children[j]] != all) return !all
        }
        return all
    }

    /** Apply a complete edge membership predicate. Unaffected derivations remain live. */
    fun update(enabled: (V, ITerminal, V) -> Boolean) {
        val removed = ArrayDeque<Int>()
        val restored = ArrayDeque<Int>()
        for (leaf in leaves) {
            val live = enabled(leaf.span.from, leaf.terminal, leaf.span.to)
            if (live != productive[leaf.id]) {
                if (live) restored.add(leaf.id) else removed.add(leaf.id)
            }
        }
        // Invalidate all live ancestors, even OR nodes with another live child. Otherwise a
        // cycle could support itself after the last finite derivation has disappeared.
        for (id in removed) productive[id] = false
        var i = 0
        while (i < removed.size) {
            val id = removed[i++]
            for (j in firstParent[id] until firstParent[id + 1]) {
                val parent = parents[j]
                if (productive[parent]) {
                    productive[parent] = false
                    removed.add(parent)
                }
            }
        }
        // Re-establish the least fixed point from additions and surviving alternatives.
        for (id in restored) productive[id] = true
        for (id in removed) {
            if (supported(id)) {
                productive[id] = true
                restored.add(id)
            }
        }
        while (restored.isNotEmpty()) {
            val id = restored.removeFirst()
            for (j in firstParent[id] until firstParent[id + 1]) {
                val parent = parents[j]
                if (!productive[parent] && supported(parent)) {
                    productive[parent] = true
                    restored.add(parent)
                }
            }
        }
    }

    /** Return selected live ranges and emit the union of terminals in their live derivations. */
    fun visit(select: (InputRange<V>) -> Boolean, emit: (V, ITerminal, V) -> Unit): Set<InputRange<V>> {
        val result = HashSet<InputRange<V>>()
        val seen = BooleanArray(productive.size)
        val stack = ArrayDeque<Int>()
        fun schedule(id: Int) {
            if (productive[id] && !seen[id]) {
                seen[id] = true
                stack.add(id)
            }
        }
        for (id in roots.indices) {
            if (productive[id] && select(roots[id])) {
                result.add(roots[id])
                schedule(id)
            }
        }
        while (stack.isNotEmpty()) {
            val id = stack.removeLast()
            for (j in firstChild[id] until firstChild[id + 1]) schedule(children[j])
        }
        for (leaf in leaves) if (seen[leaf.id]) emit(leaf.span.from, leaf.terminal, leaf.span.to)
        return result
    }
}
