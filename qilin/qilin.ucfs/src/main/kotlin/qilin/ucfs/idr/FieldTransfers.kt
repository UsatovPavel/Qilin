package qilin.ucfs.idr

import qilin.core.PTA
import qilin.util.PTAUtils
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
            val cache = HashMap<Int, Set<Int>?>()
            return group(pag.nodes.size, edges, packed) { base ->
                if (base !in cache) {
                    val objects = pta.reachingObjects(pag.nodes[base]).toCIPointsToSet().toCollection()
                    val ids = objects.filterNot { PTAUtils.isEmptyArray(it) }.mapTo(HashSet()) { pag.idOf(it) }
                    // Null means unknown. A known zero-length array has no elements.
                    cache[base] = if (objects.isEmpty() || -1 in ids) null else ids
                }
                cache[base]
            }
        }

        internal fun group(n: Int, edges: List<IdrEdge>, packed: Boolean, bases: (Int) -> Set<Int>?): FieldTransfers {
            val extra = LinkedHashSet<IdrEdge>()
            var next = n
            val products = ArrayList<Set<Int>>()
            val rows = LinkedHashMap<Int, MutableList<Int>>()
            fun register(writes: Set<Int>, reads: Set<Int>) {
                if (writes.isEmpty() || reads.isEmpty()) return
                val id = products.size
                products.add(reads)
                for (x in writes) rows.getOrPut(x) { ArrayList() }.add(id)
            }
            fun connect(writes: List<Int>, reads: Set<Int>) {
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
                    if (ids != null && ids.isEmpty()) continue
                    fun record(group: Accesses) {
                        if (store) group.writes.add(edge.src) else group.reads.add(edge.dst)
                    }
                    record(all)
                    if (ids == null) record(unknown) else for (id in ids) record(known.getOrPut(id) { Accesses() })
                }
                // A missing receiver set cannot rule out aliasing on either side.
                register(unknown.writes, all.reads)
                register(all.writes, unknown.reads)
                for (group in known.values) register(group.writes, group.reads)
            }
            // Equal product memberships imply identical successors. Partition the
            // writes once so two products cannot charge for the same pair twice.
            for ((ids, writes) in rows.entries.groupBy({ it.value }, { it.key })) {
                val reads = LinkedHashSet<Int>()
                for (id in ids) reads.addAll(products[id])
                connect(writes, reads)
            }
            return FieldTransfers(next - n, extra.toList())
        }
    }
}
