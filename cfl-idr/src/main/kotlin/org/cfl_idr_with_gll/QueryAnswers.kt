package org.cfl_idr_with_gll

import org.ucfs.parser.DeltaGll

/** Keep all reached copy representatives for support, even when no member was requested. */
internal class QueryAnswers(
    private val targets: Set<Int>,
    private val members: Map<Int, List<Int>>
) {
    private val requested = HashMap<Int, List<Int>>()
    private val answers = QueryPaths.Builder()
    val reachedCopies: Set<Int> get() = requested.keys
    var hasTarget = false
        private set

    private fun copies(to: Int): List<Int> {
        val children = members[to] ?: return emptyList()
        return requested.getOrPut(to) { children.filter { it in targets } }
    }

    fun accept(to: Int) {
        val children = copies(to)
        if (to in targets || children.isNotEmpty()) hasTarget = true
    }

    fun add(from: Int, to: Int) {
        if (to in targets) answers.add(from, to)
        for (copy in copies(to)) answers.add(from, copy)
    }

    fun finish(groups: Map<Int, List<Int>>, view: DeltaGll.PairView<Int>?): QueryPaths {
        view?.invoke(::add)
        return answers.build().withEquivalentStarts(groups)
    }
}
