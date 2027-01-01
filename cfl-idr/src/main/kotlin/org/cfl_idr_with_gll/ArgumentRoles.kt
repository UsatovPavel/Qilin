package org.cfl_idr_with_gll

import org.cfl_idr_with_gll.models.SppfEdge
import org.ucfs.input.InputGraph
import org.ucfs.input.TerminalInputLabel
import org.ucfs.rsm.symbol.ITerminal
import org.ucfs.rsm.symbol.Term

private typealias RoleGraph = InputGraph<Int, TerminalInputLabel>
private typealias RoleArc = SppfEdge<Int>

private class Components {
    private val parent = HashMap<Int, Int>()

    fun root(v: Int): Int {
        var current = v
        while (true) {
            val next = parent[current] ?: return current
            val ancestor = parent[next] ?: next
            parent[current] = ancestor
            current = ancestor
        }
    }

    fun join(a: Int, b: Int) {
        val x = root(a)
        val y = root(b)
        if (x != y) parent[maxOf(x, y)] = minOf(x, y)
    }
}

private data class Bracket(val edge: RoleArc, val site: String, val open: Boolean) {
    val outside get() = if (open) edge.from else edge.to
    val inside get() = if (open) edge.to else edge.from
}

private class Signs {
    var open = false
    var close = false
    val paired get() = open && close

    fun record(b: Bracket) {
        if (b.open) open = true else close = true
    }
}

/**
 * In partial PAR alpha, the ends of every balanced fragment lie in one
 * component: neutral and field steps stay inside it, and matching brackets
 * have their outer ends joined. Reset and transfers are outside that language.
 * Thus the first spurious match would have both inner ends in one component.
 * There we keep distinct paired names and never match an unpaired sign.
 */
internal class ArgumentRoles private constructor(
    val graph: RoleGraph,
    val alphabet: Int?,
    private val originals: Map<RoleArc, List<ITerminal>>
) {
    fun expand(emit: (Int, ITerminal, Int) -> Unit): (Int, ITerminal, Int) -> Unit = { from, label, to ->
        val labels = originals[RoleArc(from, label, to)]
        if (labels == null) {
            emit(from, label, to)
        } else {
            for (original in labels) emit(from, original, to)
        }
    }

    companion object {
        fun create(input: RoleGraph, dense: Boolean): ArgumentRoles? {
            if (input.javaClass != InputGraph::class.java) return null
            val components = Components()
            val brackets = ArrayList<Bracket>()
            for ((from, edges) in input.edges) for (edge in edges) {
                val label = edge.label.terminal
                val text = (label as? Term<*>)?.value as? String ?: return null
                val to = edge.targetVertex
                when {
                    text.startsWith("op--") || text.startsWith("cp--") ->
                        brackets.add(Bracket(RoleArc(from, label, to), text.substringAfter("--"), text[0] == 'o'))
                    text == "normal" || text.startsWith("ob--") || text.startsWith("cb--") ->
                        components.join(from, to)
                    text == "reset" || text == "pass" || text == "put" || text == "take" -> Unit
                    else -> return null
                }
            }
            if (brackets.isEmpty()) return null
            for (group in brackets.groupBy { it.site }.values) {
                if (group.any { it.open } && group.any { !it.open }) {
                    for (b in group) components.join(group.first().outside, b.outside)
                }
            }
            return project(input, brackets.groupBy { components.root(it.inside) }.values, dense)
        }

        private fun project(input: RoleGraph, groups: Collection<List<Bracket>>, dense: Boolean): ArgumentRoles? {
            val originals = HashMap<RoleArc, MutableList<ITerminal>>()
            var width = 2
            var count = 0
            for (group in groups) {
                val signs = HashMap<String, Signs>()
                for (b in group) signs.getOrPut(b.site) { Signs() }.record(b)
                val names = HashMap<String, Int>()
                val free = HashMap<Triple<Int, Boolean, Int>, ITerminal>()
                for (b in group) {
                    val (from, label, to) = b.edge
                    val paired = signs.getValue(b.site).paired
                    val role = when {
                        dense -> {
                            val id = if (paired) names.getOrPut(b.site) { names.size + 2 } else if (b.open) 0 else 1
                            Term((if (b.open) "op--" else "cp--") + id)
                        }
                        paired -> { label }
                        else -> { free.getOrPut(Triple(from, b.open, to)) { label } }
                    }
                    originals.getOrPut(RoleArc(from, role, to)) { ArrayList(1) }.add(label)
                    count++
                }
                width = maxOf(width, names.size + 2)
            }
            if (!dense && originals.size == count) return null
            val graph = RoleGraph()
            input.vertices.forEach(graph::addVertex)
            input.startVertices.forEach(graph::addStartVertex)
            for ((from, edges) in input.edges) for (edge in edges) {
                val name = edge.label.toString()
                if (!name.startsWith("op--") && !name.startsWith("cp--")) {
                    graph.addEdge(from, edge.label, edge.targetVertex)
                }
            }
            for ((from, label, to) in originals.keys) graph.addEdge(from, TerminalInputLabel(label), to)
            return ArgumentRoles(graph, if (dense) width else null, originals)
        }
    }
}
