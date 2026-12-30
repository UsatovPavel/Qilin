package qilin.ucfs.idr

import java.util.Collections

private class Group(var members: Int = 0, var objects: HashSet<Int>? = null) {
    var selected: Group? = null
    var frozen: Set<Int>? = null
}

/** Transpose PAR's object rows. Only the returned sets are shared, never Qilin's mutable points-to sets. */
internal fun groupObjects(vertexCount: Int, facts: Sequence<Pair<Int, Int>>): Map<Int, Set<Int>> {
    val unseen = Group(vertexCount, HashSet())
    val groups = Array(vertexCount) { unseen }
    val touched = ArrayList<Group>()
    var current = -1

    fun finishRow() {
        for (old in touched) {
            val selected = checkNotNull(old.selected)
            val previous = checkNotNull(old.objects)
            // If all owners moved, no remaining variable can observe this update.
            val objects = if (old.members == 0) previous else HashSet(previous)
            objects.add(current)
            selected.objects = objects
            old.selected = null
        }
        touched.clear()
    }

    for ((variable, obj) in facts) {
        if (obj != current) {
            finishRow()
            current = obj
        }
        val old = groups[variable]
        if (old.objects == null) continue // Already selected in this row.
        val next = old.selected ?: Group().also {
            old.selected = it
            touched.add(old)
        }
        old.members--
        next.members++
        groups[variable] = next
    }
    finishRow()

    // QueryPaths groups by source today. If rows interleave, equal answers can
    // arise in distinct groups. Compare full contents once per finished group.
    val canonical = HashMap<Set<Int>, Set<Int>>()
    val result = HashMap<Int, Set<Int>>()
    for ((id, group) in groups.withIndex()) {
        if (group === unseen) continue
        result[id] = group.frozen ?: run {
            val objects = checkNotNull(group.objects)
            canonical.getOrPut(objects) { Collections.unmodifiableSet(objects) }.also { group.frozen = it }
        }
    }
    return result
}
