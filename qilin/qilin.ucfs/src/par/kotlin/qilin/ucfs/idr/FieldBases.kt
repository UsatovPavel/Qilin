package qilin.ucfs.idr

import qilin.ucfs.idr.IdrExport.IdrEdge

/**
 * Keep the original value-flow edges. To relate two bases of the same field,
 * trace the store base back to an allocation and follow any of its bindings
 * forward to the read base. Only the original vertices are query endpoints.
 *
 * The second copy of each variable is a backward position. The second copy
 * of an allocation is its private junction, so no path enters an object root.
 */
internal object FieldBases {
    fun expand(n: Int, objects: Set<Int>, edges: List<IdrEdge>): List<IdrEdge> {
        val out = LinkedHashSet(edges)
        for ((u, v, label) in edges) {
            when {
                label == "normal" -> {
                    out.add(IdrEdge(n + v, n + u, label))
                    if (u in objects) out.add(IdrEdge(n + u, v, label))
                }
                label.startsWith("op--") -> out.add(IdrEdge(n + v, n + u, "cp--" + label.drop(4)))
                label.startsWith("cp--") -> out.add(IdrEdge(n + v, n + u, "op--" + label.drop(4)))
                label.startsWith("ob--") -> {
                    out.add(IdrEdge(u, n + v, label))
                    out.add(IdrEdge(v, n + u, "cb--reverse-" + label.drop(4)))
                }
                label.startsWith("cb--") ->
                    out.add(IdrEdge(n + v, n + u, "ob--reverse-" + label.drop(4)))
                else -> error("Unknown VF edge label: $label")
            }
        }
        return out.toList()
    }
}
