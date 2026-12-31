package org.cfl_idr_with_gll

import org.cfl_idr_with_gll.grammar.isTransfer
import org.ucfs.input.InputGraph
import org.ucfs.input.TerminalInputLabel
import org.ucfs.parser.DeltaGll
import org.ucfs.rsm.symbol.Term

/** Record reached copy groups even when none of their members is a target. */
internal class QueryAnswers(
    private val targets: Set<Int>,
    private val members: Map<Int, List<Int>> = emptyMap()
) {
    private val requested = HashMap<Int, List<Int>>()
    private val answers = QueryPaths.Builder(ColumnHistory.forTargets(targets))
    val reachedCopies: Set<Int> get() = requested.keys
    var hasTarget = false
        private set

    private fun group(to: Int): List<Int>? {
        val children = members[to] ?: return null
        return requested.getOrPut(to) {
            buildList {
                if (to in targets) add(to)
                children.filterTo(this) { it in targets }
            }
        }
    }

    fun accept(to: Int) {
        val copies = group(to)
        if (to in targets || !copies.isNullOrEmpty()) hasTarget = true
    }

    fun add(from: Int, to: Int) {
        val copies = group(to)
        if (copies != null) {
            answers.addGroup(from, copies)
        } else if (to in targets) {
            answers.add(from, to)
        }
    }

    fun finish(groups: Map<Int, List<Int>>, view: DeltaGll.PairView<Int>?): QueryPaths {
        view?.invoke(::add)
        return answers.build(groups)
    }
}

/** On the restored physical support a field without its mate is certain
 * to disappear in beta. Calls may be free, so never use them as a proof. */
internal fun losesField(graph: InputGraph<Int, TerminalInputLabel>): Boolean {
    if (graph.javaClass != InputGraph::class.java) return false
    val opens = HashSet<String>()
    val closes = HashSet<String>()
    for (edges in graph.edges.values) for (edge in edges) {
        val label = (edge.label.terminal as? Term<*>)?.value as? String ?: return false
        when {
            label == "normal" || label == "reset" || isTransfer(label) -> Unit
            label.length <= "ob--".length -> return false
            label.startsWith("ob--") -> opens.add(label.substringAfter("--"))
            label.startsWith("cb--") -> closes.add(label.substringAfter("--"))
            label.startsWith("op--") || label.startsWith("cp--") -> Unit
            else -> return false
        }
    }
    return opens != closes
}
