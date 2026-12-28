package qilin.ucfs.idr

import qilin.core.PTA
import qilin.ucfs.graph.ImportedGraph
import qilin.ucfs.idr.IdrExport.IdrEdge

/** Extra edges only. Each helper belongs to one complete product and is never queried. */
class FieldTransfers private constructor(val helpers: Int, val edges: List<IdrEdge>) {
    private class Accesses {
        val writes = linkedSetOf<Int>()
        val reads = linkedSetOf<Int>()
    }

    companion object {
        val NONE = FieldTransfers(0, emptyList())

        fun build(pta: PTA, pag: ImportedGraph, edges: List<IdrEdge>, packed: Boolean): FieldTransfers {
            val cache = HashMap<Int, Set<Int>>()
            return group(pag.nodes.size, edges, packed) { base ->
                cache.getOrPut(base) {
                    val objects = pta.reachingObjects(pag.nodes[base]).toCIPointsToSet().toCollection()
                    val ids = objects.mapTo(HashSet()) { pag.idOf(it) }
                    if (-1 in ids) emptySet() else ids
                }
            }
        }

        internal fun group(n: Int, edges: List<IdrEdge>, packed: Boolean, bases: (Int) -> Set<Int>): FieldTransfers {
            val extra = LinkedHashSet<IdrEdge>()
            var next = n
            fun connect(writes: Set<Int>, reads: Set<Int>) {
                if (writes.isEmpty() || reads.isEmpty()) return
                if (packed && writes.size.toLong() * reads.size > writes.size.toLong() + reads.size) {
                    val helper = next++
                    for (x in writes) extra.add(IdrEdge(x, helper, "put"))
                    for (y in reads) extra.add(IdrEdge(helper, y, "take"))
                } else {
                    for (x in writes) for (y in reads) extra.add(IdrEdge(x, y, "pass"))
                }
            }
            // Field IDs identify declarations, including the declaring class.
            val fields = edges.filter { it.label.startsWith("ob--") || it.label.startsWith("cb--") }
            for (accesses in fields.groupBy { it.label.substringAfter("--") }.values) {
                val known = HashMap<Int, Accesses>()
                val unknown = Accesses()
                val all = Accesses()
                for (edge in accesses) {
                    val store = edge.label.startsWith("ob--")
                    val ids = bases(if (store) edge.dst else edge.src)
                    fun record(group: Accesses) {
                        if (store) group.writes.add(edge.src) else group.reads.add(edge.dst)
                    }
                    record(all)
                    if (ids.isEmpty()) record(unknown)
                    for (id in ids) record(known.getOrPut(id) { Accesses() })
                }
                // A missing receiver set cannot rule out aliasing on either side.
                connect(unknown.writes, all.reads)
                connect(all.writes, unknown.reads)
                for (group in known.values) connect(group.writes, group.reads)
            }
            return FieldTransfers(next - n, extra.toList())
        }
    }
}
