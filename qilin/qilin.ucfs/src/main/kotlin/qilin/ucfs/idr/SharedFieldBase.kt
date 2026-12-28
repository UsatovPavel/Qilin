package qilin.ucfs.idr

import qilin.core.PTA
import qilin.ucfs.graph.ImportedGraph
import qilin.ucfs.idr.IdrExport.IdrEdge
import qilin.util.PTAUtils

/** Additional field paths in the same Spark scene, keeping the caller's stack intact. */
internal object SharedFieldBase {
    data class Cell(val field: String, val allocation: Int?, val kind: String)
    data class Extension(val cells: List<Cell>, val edges: List<IdrEdge>)

    private class Accesses {
        val writes = linkedSetOf<Int>()
        val reads = linkedSetOf<Int>()
    }

    fun build(pta: PTA, pag: ImportedGraph, edges: List<IdrEdge>): Extension {
        val cache = HashMap<Int, Set<Int>?>()
        return group(pag.nodes.size, edges) { base ->
            if (base !in cache) {
                val objects = pta.reachingObjects(pag.nodes[base]).toCIPointsToSet().toCollection()
                val ids = objects.filterNot { PTAUtils.isEmptyArray(it) }.mapTo(HashSet()) { pag.idOf(it) }
                // Null is unknown. A known zero-length array has no accessible elements.
                cache[base] = if (objects.isEmpty() || -1 in ids) null else ids
            }
            cache[base]
        }
    }

    fun group(first: Int, edges: List<IdrEdge>, bases: (Int) -> Set<Int>?): Extension {
        val cells = ArrayList<Cell>()
        val extra = ArrayList<IdrEdge>()
        val fields = edges.filter { it.label.startsWith("ob--") || it.label.startsWith("cb--") }
        // VF field IDs come from SparkField declarations, including their declaring classes.
        for ((field, accesses) in fields.groupBy { it.label.substringAfter("--") }) {
            val groups = LinkedHashMap<Int, Accesses>()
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
                if (ids == null) record(unknown)
                else for (id in ids) record(groups.getOrPut(id) { Accesses() })
            }
            fun connect(obj: Int?, kind: String, writes: Set<Int>, reads: Set<Int>) {
                if (writes.isEmpty() || reads.isEmpty()) return
                val h = first + cells.size
                cells.add(Cell(field, obj, kind))
                for (x in writes) extra.add(IdrEdge(x, h, "ob--$field"))
                for (y in reads) extra.add(IdrEdge(h, y, "cb--$field"))
            }
            for ((obj, group) in groups) connect(obj, "heap", group.writes, group.reads)
            // Separate helpers prevent a known write and a disjoint known read from joining.
            connect(null, "unknown-write", unknown.writes, all.reads)
            connect(null, "unknown-read", all.writes, unknown.reads)
        }
        return Extension(cells, extra)
    }
}
