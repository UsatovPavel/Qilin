package org.cfl_idr_with_gll

import org.ucfs.input.InputGraph
import org.ucfs.input.TerminalInputLabel
import org.ucfs.rsm.symbol.Term

private class FieldUses {
    val writes = HashSet<Long>()
    val bases = HashSet<Int>()
    val reads = HashSet<Long>()
    val score: Long get() = (writes.size - bases.size).toLong() * reads.size
}

/** Estimate repeated reads on the first beta input. Parallel edges count once. */
internal fun sharedReadField(graph: InputGraph<Int, TerminalInputLabel>): String? {
    val fields = HashMap<String, FieldUses>()
    for ((from, edges) in graph.edges) for (edge in edges) {
        val label = (edge.label.terminal as? Term<*>)?.value as? String ?: continue
        if (!label.startsWith("ob--") && !label.startsWith("cb--")) continue
        val uses = fields.getOrPut(label.substringAfter("--")) { FieldUses() }
        val to = edge.targetVertex
        val key = (from.toLong() shl Int.SIZE_BITS) or to.toUInt().toLong()
        if (label.startsWith("ob--")) {
            uses.writes.add(key)
            uses.bases.add(to)
        } else {
            uses.reads.add(key)
        }
    }
    return fields.entries.asSequence().filter { it.value.score > 0 }
        .minWithOrNull(compareByDescending<Map.Entry<String, FieldUses>> { it.value.score }.thenBy { it.key })?.key
}
