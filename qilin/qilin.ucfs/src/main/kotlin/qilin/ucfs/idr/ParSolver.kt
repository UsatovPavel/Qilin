package qilin.ucfs.idr

/** Optional in-process PAR upper bound. The regular DOT CLI also supports under and on-demand queries. */
interface ParSolver {
    fun pointsTo(export: IdrExport, transfers: FieldTransfers = FieldTransfers.NONE): Map<Int, Set<Int>>
}
