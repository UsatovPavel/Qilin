package org.cfl_idr_with_gll.refinement

import org.ucfs.parser.DeltaGll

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
