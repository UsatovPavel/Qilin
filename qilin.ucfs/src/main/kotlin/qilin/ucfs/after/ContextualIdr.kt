package qilin.ucfs.after

import qilin.core.PTA
import qilin.core.pag.AllocNode
import qilin.core.pag.ContextField
import qilin.core.pag.ContextualTransferTrace.Invocation
import qilin.core.pag.ContextualTransferTrace.Kind
import qilin.core.pag.GlobalVarNode
import qilin.core.pag.LocalVarNode
import qilin.core.pag.Node
import qilin.core.pag.VarNode

/**
 * Contextual PAR input on the completed contextual PAG. Native concrete heap fields
 * already identify the exact abstract receiver and field: the field phase follows those
 * exact transfers. Call identities come from the propagating native edge producer.
 */
object ContextualIdr {
    internal const val NORMAL = "normal"
    internal const val RESET = "contextual-call-reset"

    data class Arc(val from: Int, val label: String, val to: Int)

    class Snapshot internal constructor(
        val arcs: Set<Arc>,
        val queries: Map<Int, VarNode>,
        val objects: Map<Int, AllocNode>,
        val vertices: Array<Node>,
        val counters: Map<String, Int>,
    ) {
        fun selectedVariables(): Collection<VarNode> = queries.values
    }

    private fun isApplication(variable: VarNode): Boolean = when (val base = variable.base()) {
        is LocalVarNode -> base.method?.declaringClass?.isApplicationClass == true
        is GlobalVarNode -> base.declaringClass?.isApplicationClass == true
        else -> false
    }

    private fun method(node: Node) = ((node as? VarNode)?.base() as? LocalVarNode)?.method

    @JvmStatic
    fun export(pta: PTA, applicationOnly: Boolean): Snapshot {
        val trace = checkNotNull(pta.pag.contextualTransferTrace) { "capture was not enabled for this PTA" }
        val callIds = HashMap<Invocation, Int>()
        val arcs = LinkedHashSet<Arc>()
        val vertexIds = HashMap<Node, Int>()
        val sharedInputIds = HashMap<Node, Int>()
        var nextId = 0
        fun id(node: Node): Int = vertexIds.getOrPut(node) { nextId++ }
        fun isShared(node: Node) = node is ContextField || (node as? VarNode)?.base() is GlobalVarNode
        fun entry(node: Node): Int = if (isShared(node)) sharedInputIds.getOrPut(node) {
            val input = nextId++
            arcs.add(Arc(input, RESET, id(node)))
            input
        } else id(node)
        fun add(from: Node, label: String, to: Node) {
            arcs.add(Arc(id(from), label, entry(to)))
        }

        val callKinds = trace.calls().groupingBy { it.kind() }.eachCount()
        for (transfer in trace.calls()) {
            val ends = transfer.endpoints()
            val from = ends.from()
            val to = ends.to()
            check(from is qilin.core.pag.ValNode && to is qilin.core.pag.ValNode && to in pta.pag.simpleLookup(from)) {
                "captured call assignment missing from completed PAG"
            }
            val site = callIds.getOrPut(transfer.invocation()) { callIds.size }
            val label = if (transfer.kind() == Kind.ARGUMENT) "op--$site" else "cp--$site"
            add(from, label, to)
        }

        var fieldEdges = 0
        var contextCrossings = 0
        for ((from, destinations) in pta.pag.simple) for (to in destinations) {
            if (trace.isCallOnly(from, to)) continue
            if (from is ContextField || to is ContextField) fieldEdges++
            val fromMethod = method(from)
            val toMethod = method(to)
            val crossing = fromMethod != null && toMethod != null && fromMethod != toMethod
            if (crossing) contextCrossings++
            add(from, if (crossing) RESET else NORMAL, to)
        }

        val objects = LinkedHashMap<Int, AllocNode>()
        // Native allocation edges already seed each receiver in its selected `this` context.
        for ((obj, destinations) in pta.pag.alloc) {
            objects[id(obj)] = obj
            for (to in destinations) add(obj, NORMAL, to)
        }

        val variables = LinkedHashSet<VarNode>()
        pta.pag.contextVarNodeMap.values.forEach { variables.addAll(it.values) }
        vertexIds.keys.filterIsInstanceTo(variables)
        val queries = LinkedHashMap<Int, VarNode>()
        for (variable in variables) if (!applicationOnly || isApplication(variable)) {
            queries[id(variable)] = variable
        }
        val counters = linkedMapOf(
            "vertices" to nextId,
            "arcs" to arcs.size,
            "contextual-call-labels" to callIds.size,
            "native-call-graph-edges" to pta.cgb.callGraph.size(),
            "argument-transfers" to (callKinds[Kind.ARGUMENT] ?: 0),
            "return-transfers" to (callKinds[Kind.RETURN] ?: 0),
            "exception-transfers" to (callKinds[Kind.EXCEPTION] ?: 0),
            "allocation-seed-transfers" to pta.pag.alloc.values.sumOf { it.size },
            "materialized-field-transfers" to fieldEdges,
            "shared-storage-reset-vertices" to sharedInputIds.size,
            "other-cross-method-assignments" to contextCrossings,
            "application-query-contexts" to queries.size,
            "application-query-bases" to queries.values.map { it.base() }.toSet().size,
            "object-contexts" to objects.size,
            "object-bases" to objects.values.map { it.base() }.toSet().size,
        )
        val nodes = arrayOfNulls<Node>(nextId)
        vertexIds.forEach { (node, id) -> nodes[id] = node }
        sharedInputIds.forEach { (node, id) -> nodes[id] = node }
        return Snapshot(arcs, queries, objects, Array(nextId) { checkNotNull(nodes[it]) }, counters)
    }
}
