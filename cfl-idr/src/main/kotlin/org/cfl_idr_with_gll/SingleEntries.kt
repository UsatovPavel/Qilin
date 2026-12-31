package org.cfl_idr_with_gll

import org.cfl_idr_with_gll.models.SppfEdge
import org.ucfs.input.InputGraph
import org.ucfs.input.TerminalInputLabel
import org.ucfs.rsm.symbol.ITerminal
import org.ucfs.rsm.symbol.Term

private typealias EntryGraph = InputGraph<Int, TerminalInputLabel>
private typealias EntryArc = SppfEdge<Int>
private data class Entry(val parent: Int, val role: String)

// Only for explicit partial alpha after neutral copies. Members have the
// same possible prefixes, but an accepting suffix can use just one of them.
internal class SingleEntries private constructor(
    val graph: EntryGraph,
    private val members: Map<Int, List<Int>>,
    private val incoming: Map<Int, List<EntryArc>>,
    private val exits: Map<EntryArc, List<Int>>
) {
    fun expand(parser: QueryParser) = QueryParser { _, pair, emit ->
        val restored = HashSet<Int>()
        fun restore(member: Int) {
            if (!restored.add(member)) return
            for (edge in incoming.getValue(member)) emit(edge.from, edge.label, member)
        }
        parser.parse(graph, { source, end ->
            val group = members[end]
            if (group == null) {
                pair(source, end)
            } else {
                // Even an endpoint outside the client's targets is a witness.
                for (member in group) {
                    restore(member)
                    pair(source, member)
                }
            }
        }) { from, label, to ->
            // No two selected groups are adjacent. Every contributing
            // original exit thus proves its own member's incoming edge.
            if (from in members) {
                for (member in exits.getValue(EntryArc(from, label, to))) {
                    emit(member, label, to)
                    restore(member)
                }
            } else if (to !in members) {
                emit(from, label, to)
            }
        }
    }

    companion object {
        private fun role(label: ITerminal): String? {
            val name = (label as? Term<*>)?.value as? String ?: return null
            return when {
                name.startsWith("op--") || name.startsWith("cp--") -> name
                // Partial alpha with k=1 flips the same bit on every field
                // sign. The lift still reports each physical label.
                name.startsWith("ob--") || name.startsWith("cb--") -> "field"
                else -> null
            }
        }

        private fun candidates(input: EntryGraph): Map<Entry, List<Int>> {
            val unique = HashMap<Int, Entry>()
            val excluded = HashSet<Int>()
            for ((from, edges) in input.edges) for (edge in edges) {
                val to = edge.targetVertex
                if (to in input.startVertices) return emptyMap()
                if (to in excluded) continue
                val name = role(edge.label.terminal)
                if (name != null && from != to && from !in input.startVertices) {
                    val key = Entry(from, name)
                    val old = unique.putIfAbsent(to, key)
                    if (old == null || old == key) continue
                }
                unique.remove(to)
                excluded.add(to)
            }
            val groups = unique.keys.groupBy { unique.getValue(it) }.filterValues { it.size > 1 }
            val grouped = groups.values.flatten().toHashSet()
            return groups.filterKeys { it.parent !in grouped }
        }

        fun create(input: EntryGraph): SingleEntries? {
            if (input.javaClass != InputGraph::class.java) return null
            val groups = candidates(input)
            if (groups.isEmpty()) return null
            val members = HashMap<Int, List<Int>>()
            val owner = HashMap<Int, Int>()
            for (group in groups.values) {
                val root = group.min()
                members[root] = group
                for (v in group) owner[v] = root
            }
            val graph = EntryGraph()
            graph.vertices.addAll(input.vertices)
            graph.startVertices.addAll(input.startVertices)
            // Share only unchanged adjacency lists. The input is read-only.
            graph.edges.putAll(input.edges)
            val incoming = HashMap<Int, MutableList<EntryArc>>()
            val exits = HashMap<EntryArc, MutableList<Int>>()
            val added = HashSet<Int>()
            for (parent in groups.keys.mapTo(HashSet()) { it.parent }) {
                graph.edges.remove(parent)
                for (edge in input.edges.getValue(parent)) {
                    val to = edge.targetVertex
                    val root = owner[to]
                    if (root == null) {
                        graph.addEdge(parent, edge.label, to)
                    } else {
                        incoming.getOrPut(to) { ArrayList() }.add(EntryArc(parent, edge.label.terminal, to))
                        if (added.add(root)) graph.addEdge(parent, edge.label, root)
                    }
                }
            }
            for ((root, group) in members) {
                graph.edges.remove(root)
                for (member in group) {
                    if (member != root) {
                        graph.vertices.remove(member)
                        graph.edges.remove(member)
                    }
                    for (edge in input.edges[member].orEmpty()) {
                        val key = EntryArc(root, edge.label.terminal, edge.targetVertex)
                        exits.getOrPut(key) {
                            graph.addEdge(root, edge.label, edge.targetVertex)
                            ArrayList()
                        }.add(member)
                    }
                }
            }
            return SingleEntries(graph, members, incoming, exits)
        }
    }
}
