package org.cfl_idr_with_gll

import java.util.BitSet

/** Only free prefixes share sources. The GLL input and the original witness
 * edges still distinguish every vertex, field name and transfer. */
internal class PrefixComponents(private val next: Map<Int, List<Int>>) {
    private class Component {
        val sources = BitSet()
        var lastParent: Component? = null
    }

    private class Vertex(val id: Int, val index: Int, val edges: List<Int>) {
        var low = index
        var cursor = 0
        var component: Component? = null
    }

    private val seen = HashMap<Int, Vertex>()
    private val pending = ArrayDeque<Vertex>()
    private val stack = ArrayDeque<Vertex>()
    private val finished = ArrayList<Vertex>()

    private fun discover(id: Int) {
        val vertex = Vertex(id, seen.size, next[id].orEmpty())
        seen[id] = vertex
        stack.addLast(vertex)
        pending.addLast(vertex)
    }

    // Iterative Tarjan. Each pop writes a contiguous component, sinks first.
    private fun visit(root: Int) {
        discover(root)
        while (stack.isNotEmpty()) {
            val u = stack.last()
            if (u.cursor < u.edges.size) {
                val id = u.edges[u.cursor++]
                val v = seen[id]
                if (v == null) {
                    discover(id)
                } else if (v.component == null) {
                    u.low = minOf(u.low, v.index)
                }
            } else {
                stack.removeLast()
                stack.lastOrNull()?.let { it.low = minOf(it.low, u.low) }
                if (u.low == u.index) finish(u)
            }
        }
    }

    private fun finish(root: Vertex) {
        val component = Component()
        do {
            val member = pending.removeLast()
            member.component = component
            finished.add(member)
        } while (member !== root)
    }

    fun propagate(ids: IntArray, columns: MutableMap<Int, BitSet>) {
        for ((bit, id) in ids.withIndex()) {
            if (id !in seen) visit(id)
            seen.getValue(id).component!!.sources.set(bit)
        }
        // All predecessors have contributed before we read a component.
        // Contiguous members let us skip parallel arcs with a single stamp.
        for (u in finished.asReversed()) {
            val parent = u.component!!
            columns[u.id] = parent.sources
            for (id in u.edges) {
                val child = seen.getValue(id).component!!
                if (child !== parent && child.lastParent !== parent) {
                    child.sources.or(parent.sources)
                    child.lastParent = parent
                }
            }
        }
    }
}
