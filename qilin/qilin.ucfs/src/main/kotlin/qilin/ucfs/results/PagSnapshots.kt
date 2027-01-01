package qilin.ucfs.results

import qilin.core.sets.DoublePointsToSet
import qilin.core.sets.HybridPointsToSet
import java.util.BitSet

/** Scoped to one import, with one PAG numbering and one empty context. */
internal class PagSnapshots {
    private val saved = HashMap<BitSet, HybridPointsToSet>()

    fun install(target: DoublePointsToSet, objects: Set<Int>, number: (Int) -> Int) {
        // Several variable IDs may resolve to the same target. Such updates must union.
        val key = if (target.isEmpty && objects.size > 16) {
            BitSet().apply { for (obj in objects) set(obj) }
        } else null
        if (key != null) {
            saved[key]?.let {
                it.copyIntoEmpty(target.oldSet)
                return
            }
        }
        for (obj in objects) target.add(number(obj))
        target.flushNew()
        if (key != null && target.oldSet.size() > 16) {
            // A later alias may mutate this target, so retain an independent snapshot.
            val snapshot = HybridPointsToSet()
            target.oldSet.copyIntoEmpty(snapshot)
            saved[key] = snapshot
        }
    }
}
