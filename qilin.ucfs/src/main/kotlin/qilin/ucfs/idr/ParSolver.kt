package qilin.ucfs.idr

/** Optional in-process PAR upper bound. The regular DOT CLI also supports under and on-demand queries. */
interface ParSolver {
    fun pointsTo(export: IdrExport): Map<Int, Set<Int>>
}
