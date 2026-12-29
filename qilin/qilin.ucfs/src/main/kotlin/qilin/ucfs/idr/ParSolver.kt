package qilin.ucfs.idr

/** Optional in-process PAR upper bound. The regular DOT CLI also supports under and on-demand queries. */
interface ParSolver {
    fun pointsTo(export: IdrExport): Map<Int, Set<Int>>
}

/** One final VF fact. Both ids are indices in the original PAG. */
fun interface ParSink {
    fun accept(variable: Int, obj: Int)
}

/** The final set has no duplicates. Enumeration order is unspecified. */
fun interface ParFacts {
    fun forEach(sink: ParSink)
}

/** Solvers that can expose the final pairs before building client sets. */
interface StreamingParSolver : ParSolver {
    fun solve(export: IdrExport): ParFacts

    override fun pointsTo(export: IdrExport): Map<Int, Set<Int>> {
        val raw = HashMap<Int, MutableSet<Int>>()
        solve(export).forEach { id, obj -> raw.getOrPut(id) { HashSet() }.add(obj) }
        return raw
    }
}

internal fun ParSolver.finalFacts(export: IdrExport): ParFacts {
    if (this is StreamingParSolver) return solve(export)
    val raw = pointsTo(export)
    return ParFacts { sink ->
        for ((id, objects) in raw) for (obj in objects) sink.accept(id, obj)
    }
}
